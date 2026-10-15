import asyncio

from renaser_conversacion.agentes.validadores import RESPALDO
from renaser_conversacion.dominio import captacion, grupos, menu
from renaser_conversacion.dominio.presupuesto import SIN_PROVEEDOR
from renaser_conversacion.dominio.recorridos import Recorridos
from renaser_conversacion.infraestructura.medios import DETALLES, propuesta_por_medios
from renaser_conversacion.workers.cola import Cola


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

    async def una_vez(self) -> bool:
        turno = await asyncio.to_thread(self.cola.tomar)
        if not turno:
            return False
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
        if not propuesta and self.postulantes:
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
        if not propuesta:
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
            propuesta = menu.atender(turno, con_inscripcion=self.herramientas is not None)
            modelo = menu.MODELO if propuesta else modelo
        if not propuesta and self.herramientas:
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
            resuelta = menu.por_accion(propuesta, turno, con_inscripcion=self.herramientas is not None)
            if resuelta is None and turno.get("intencion") == "inscribir" and self.herramientas:
                resuelta = await self.herramientas.atender_turno(turno)
            propuesta = resuelta or propuesta
        if propuesta.derivar and propuesta.respuesta == RESPALDO:
            # Sin un dato confirmado el bot no se calla ni pasa solo a una persona: ofrece el menú,
            # y «🙋 Una persona» si la persona lo quiere. El motivo original queda anotado.
            propuesta = menu.no_lo_se(propuesta.motivo)
        await asyncio.to_thread(self.cola.completar, turno, propuesta, modelo, consumo, efectos)
        return True
