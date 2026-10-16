import asyncio
import os

from renaser_conversacion.agentes.validadores import RESPALDO
from renaser_conversacion.dominio import captacion, grupos, menu
from renaser_conversacion.dominio.modelos import Propuesta
from renaser_conversacion.dominio.presupuesto import SIN_PROVEEDOR
from renaser_conversacion.dominio.recorridos import Recorridos
from renaser_conversacion.dominio.vinculo_red import Vinculos, emitir_token
from renaser_conversacion.infraestructura.medios import DETALLES, propuesta_por_medios
from renaser_conversacion.portero.dominio import vinculo
from renaser_conversacion.workers.cola import Cola

CONTINUA_POR_WHATSAPP = (
    "Para inscribirte necesito tu número de WhatsApp. Escríbenos desde este enlace y seguimos allá, "
    "con tu inscripción y tu QR:\n{enlace}"
)


class Turnos:
    def __init__(self, almacen, coordinador, herramientas=None, postulantes=None, recorridos=None):
        self.cola = Cola(almacen)
        self.coordinador = coordinador
        self.herramientas = herramientas
        # Paso de postulantes de EX (spec 007); None con CONVERSATION_EX_MODE=disabled.
        self.postulantes = postulantes
        # Recorridos por campaña (spec 012): sin ninguno publicado no hacen nada y todo sigue igual.
        self.recorridos = recorridos or Recorridos(almacen, herramientas, coordinador)
        # Grupos de WhatsApp por zona (spec 013): el enlace lo elige el código, nunca la IA.
        self.grupos = grupos.Grupos(almacen)
        # Confirmación del vínculo con una red (spec 014): va antes que todo lo demás.
        self.vinculos = Vinculos(almacen)

    def continuar_por_whatsapp(self, turno: dict) -> Propuesta:
        """Lo que exige teléfono (inscripción, QR) no se hace en una red: se pasa a WhatsApp con un código de
        un solo uso `(r:…)`. Solo si la persona lo escribe desde su WhatsApp queda vinculada (FR-026)."""
        numero = os.environ.get("CONVERSATION_WHATSAPP_NUMERO", "").strip()
        with self.cola.almacen.conexion() as conn:
            token = emitir_token(conn, turno["cuenta_id"], turno["interlocutor"]) if numero else None
            fila = conn.execute(
                """SELECT codigo FROM atribucion_campana WHERE conversacion_id=%s
                ORDER BY created_at DESC LIMIT 1""",
                (turno["id"],),
            ).fetchone()
        if not numero or not token:
            return Propuesta(
                respuesta="Para inscribirte te escribe una persona del equipo por aquí.",
                derivar=True,
                motivo="red_sin_puente_whatsapp",
            )
        enlace = vinculo.enlace_whatsapp(
            numero, token, "Hola, quiero inscribirme", fila["codigo"] if fila else None
        )
        return Propuesta(
            respuesta=CONTINUA_POR_WHATSAPP.format(enlace=enlace), motivo="red_continua_por_whatsapp"
        )

    async def una_vez(self) -> bool:
        turno = await asyncio.to_thread(self.cola.tomar)
        if not turno:
            return False
        # Instagram/Messenger (spec 014): sin teléfono no hay inscripción, recorridos de campaña ni EX.
        red = turno.get("proveedor", "whatsapp") != "whatsapp"
        # Solo se comparte contexto de esta conversación; nunca leases o credenciales.
        contexto = {k: turno[k] for k in ("historial", "entradas", "publicaciones", "interlocutor")}
        # Adjuntos no procesables y audio incierto se resuelven antes de herramientas y modelo.
        propuesta, modelo, consumo = propuesta_por_medios(turno["entradas"]), "medios-v1", SIN_PROVEEDOR
        medio = next((e["medio"] for e in reversed(turno["entradas"]) if e.get("medio")), None)
        if propuesta and propuesta.derivar and medio and medio["tipo"] in ("audio", "sticker"):
            # Una nota de voz o un sticker no son motivo para pasar a una persona; imágenes y
            # documentos sí (suelen ser comprobantes de pago que alguien del equipo revisa).
            detalle = DETALLES.get(medio.get("motivo") or "", "")
            propuesta = menu.medio_sin_texto(medio["tipo"], propuesta.motivo, detalle)
        efectos = None
        if not propuesta:
            # Confirmar un vínculo de red (o avisar que se deshizo) antes que cualquier otro flujo.
            propuesta = await asyncio.to_thread(self.vinculos.responder, turno)
            modelo = "vinculo-red-v1" if propuesta else modelo
        if not propuesta and self.postulantes and not red:
            # Postulantes de EX: antes de redes, menú, inscripción e IA (el título de una vacante
            # podría contener el slug de un evento). Texto fijo, sin IA ni CRM.
            resultado = await self.postulantes.atender(turno)
            if resultado:
                (propuesta, efectos), modelo = resultado, self.postulantes.MODELO
        if not propuesta:
            # La respuesta a «¿de qué ciudad eres?» o «¿qué grupo te paso?»: antes que los recorridos,
            # para que un
            # botón de grupo no lo tome otro flujo.
            propuesta = await asyncio.to_thread(self.grupos.responder, turno)
            modelo = grupos.MODELO if propuesta else modelo
        if not propuesta and not red:
            # La conversación que el CRM aprobó para la campaña: antes de la captación y el menú, que
            # siguen siendo lo de quien no tiene recorrido (o cuyo texto ninguna opción cubre).
            resultado = await self.recorridos.atender(turno)
            if resultado:
                propuesta, modelo = resultado, self.recorridos.MODELO
        if not propuesta:
            # Mudanza, «quiero unirme al grupo», «reenvíame el enlace» y la bienvenida de una campaña
            # con grupo.
            propuesta = await asyncio.to_thread(self.grupos.atender, turno)
            modelo = grupos.MODELO if propuesta else modelo
        if not propuesta:
            # Quien llega desde una publicación en redes: saludo, nombre, ciudad y grupo (el de su ciudad).
            selector = grupos.SelectorPerezoso(self.grupos, turno)
            propuesta = await asyncio.to_thread(captacion.atender, turno, selector)
            modelo = captacion.MODELO if propuesta else modelo
        if not propuesta:
            # Un saludo o una respuesta al menú: opciones y seguimiento, no «te escribe el equipo».
            propuesta = menu.atender(turno, con_inscripcion=self.herramientas is not None or red)
            modelo = menu.MODELO if propuesta else modelo
        if not propuesta and red and turno.get("intencion") == "inscribir":
            propuesta, modelo = await asyncio.to_thread(self.continuar_por_whatsapp, turno), "red-whatsapp-v1"
        if not propuesta and self.herramientas and not red:
            propuesta, modelo = await self.herramientas.atender_turno(turno), "determinista-comercial-v1"
        if not propuesta:
            modelo = self.coordinador.nombre
            medir = getattr(self.coordinador, "responder_medido", None)
            if medir:
                referencia = (
                    f"turno:{turno['id']}:{turno['ultima_entrada_secuencia']}:{turno['worker_token']}"
                )
                propuesta, consumo = await medir(contexto, ambito=turno["ambito"], referencia=referencia)
            else:
                propuesta, consumo = await self.coordinador.responder(contexto), None
            # El modelo entendió la intención; el texto de cada acción lo pone el código.
            resuelta = menu.por_accion(propuesta, turno, con_inscripcion=self.herramientas is not None or red)
            if resuelta is None and turno.get("intencion") == "inscribir" and red:
                resuelta = await asyncio.to_thread(self.continuar_por_whatsapp, turno)
            elif resuelta is None and turno.get("intencion") == "inscribir" and self.herramientas:
                resuelta = await self.herramientas.atender_turno(turno)
            propuesta = resuelta or propuesta
        if propuesta.derivar and propuesta.respuesta == RESPALDO:
            # Sin un dato confirmado el bot no se calla ni pasa solo a una persona: ofrece el menú,
            # y «🙋 Una persona» si la persona lo quiere. El motivo original queda anotado.
            propuesta = menu.no_lo_se(propuesta.motivo)
        await asyncio.to_thread(self.cola.completar, turno, propuesta, modelo, consumo, efectos)
        return True
