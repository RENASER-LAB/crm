import asyncio
import os
import re

from renaser_conversacion.agentes.validadores import RESPALDO
from renaser_conversacion.dominio import asistente, captacion, grupos, menu, precio
from renaser_conversacion.dominio.activacion import activado, es_relleno
from renaser_conversacion.dominio.agente import Agente
from renaser_conversacion.dominio.campanas import campana_de_la_cuenta, recortar_a_campana
from renaser_conversacion.dominio.citas import Citas
from renaser_conversacion.dominio.clientes import Clientes
from renaser_conversacion.dominio.dialogo_testimonio import DialogoDeTestimonio
from renaser_conversacion.dominio.generico import Guias, cerebro_de, proposito_del_turno
from renaser_conversacion.dominio.interes_respuesta import RespuestaInteres
from renaser_conversacion.dominio.material import Material
from renaser_conversacion.dominio.modelos import DatoCaptado, Propuesta, ahora
from renaser_conversacion.dominio.numero_catalogo import MODELO as MODELO_REDIRECCION
from renaser_conversacion.dominio.numero_catalogo import redirigir
from renaser_conversacion.dominio.operaciones import nombre_conocido
from renaser_conversacion.dominio.pago_avisado import PagoAvisado
from renaser_conversacion.dominio.pagos_metodos import MetodosDePago, PropuestaSilenciosa, sin_afirmar_pago
from renaser_conversacion.dominio.postulantes_chat import es_faq_postulantes
from renaser_conversacion.dominio.precio import Precios
from renaser_conversacion.dominio.presupuesto import SIN_PROVEEDOR
from renaser_conversacion.dominio.recorridos import PROPOSITOS_POR_GUIA, Recorridos, boton_de
from renaser_conversacion.dominio.vinculo_red import Vinculos, emitir_token
from renaser_conversacion.infraestructura.agente_crm import CrmAgente
from renaser_conversacion.infraestructura.agente_puertos import PuertosReales
from renaser_conversacion.infraestructura.agente_registro import RegistroAgente
from renaser_conversacion.infraestructura.crm_agenda import CrmAgenda
from renaser_conversacion.infraestructura.crm_material import CrmMaterial
from renaser_conversacion.infraestructura.medios import DETALLES, propuesta_por_medios
from renaser_conversacion.portero.dominio import vinculo
from renaser_conversacion.workers.cola import Cola

MODELO_ACTIVACION = "activacion-v1"

CONTINUA_POR_WHATSAPP = (
    "Para inscribirte necesito tu número de WhatsApp. Escríbenos desde este enlace y seguimos allá, "
    "con tu inscripción y tu QR:\n{enlace}"
)


# Lo que llega sin nada que contestar. Una foto, un video, un audio o un documento siempre se atienden.
VACIOS = frozenset({"unsupported", "reaction", "unknown"})
# Un mensaje vacío que llega hasta estos segundos después de una respuesta no la repite.
VENTANA_VACIO_S = 20


def repetida(turno: dict, propuesta) -> bool:
    """La persona solo mandó algo sin nada que contestar (una reacción, un mensaje que WhatsApp no entrega)
    segundos después de que el bot le contestó: no se le repite la respuesta. Dos textos casi juntos ya los
    junta la cola en un solo turno. Un pase a una persona nunca se calla."""
    if propuesta.derivar or getattr(propuesta, "silencio", False):
        return False
    entradas = turno.get("entradas") or []
    if not entradas or any(e.get("tipo") not in VACIOS for e in entradas):
        return False
    salientes = [m for m in turno.get("historial") or [] if m.get("direccion") == "SALIENTE"]
    momento = (salientes[-1].get("created_at") or salientes[-1].get("occurred_at")) if salientes else None
    return momento is not None and (ahora() - momento).total_seconds() <= VENTANA_VACIO_S


BOTON_WHATSAPP = "\n\n👉 Seguir por WhatsApp: {enlace}"
DATO_SIN_VERIFICAR = (
    "Gracias, anoté ese dato, pero no lo uso hasta que lo confirmes. Para seguir por WhatsApp y confirmar "
    "que es tuyo, toca aquí:\n{enlace}\nNo te escribiremos a ese número hasta que lo hagas tú."
)
CORREO = re.compile(r"[\w.+-]+@[\w-]+(?:\.[\w-]+)+")
TELEFONO = re.compile(r"(?<![\w.])\+?\d(?:[\s.-]?\d){6,14}(?![\w])")


class Turnos:
    def __init__(
        self,
        almacen,
        coordinador,
        herramientas=None,
        postulantes=None,
        recorridos=None,
        material=None,
        citas=None,
        agente_modelo=None,
        testimonios=None,
    ):
        self.cola = Cola(almacen)
        # Spec 044: el diálogo del testimonio (resumen, permiso y video). None si no se instala.
        self.testimonios = testimonios
        self.precios = Precios(almacen)
        self.coordinador = coordinador
        self.herramientas = herramientas
        # Paso de postulantes de EX (spec 007); None con CONVERSATION_EX_MODE=disabled. Su IA (spec 014)
        # es el mismo coordinador, con sus propias instrucciones.
        self.postulantes = postulantes
        if postulantes is not None and getattr(postulantes, "coordinador", None) is None:
            postulantes.coordinador = coordinador
        # Recorridos por campaña (spec 012): sin ninguno publicado no hacen nada y todo sigue igual.
        self.recorridos = recorridos or Recorridos(almacen, herramientas, coordinador)
        self.recorridos.a_whatsapp = self.continuar_por_whatsapp
        # Grupos de WhatsApp por zona (spec 013): el enlace lo elige el código, nunca la IA.
        self.grupos = grupos.Grupos(almacen)
        # Confirmación del vínculo con una red (spec 014): va antes que todo lo demás.
        self.vinculos = Vinculos(almacen)
        # Cuentas GENERICO (spec 016): solo su guía y sus preguntas frecuentes; la IA elige, no redacta.
        self.guias = Guias(coordinador)
        # Elegir cómo pagar (spec 022): los botones «pago:…» y los datos de Yape, antes de todo lo demás y
        # sin IA.
        self.pagos = MetodosDePago(almacen, herramientas)
        # Quien avisa que pagó por un enlace de afuera: «estamos confirmando tu pago» y a una persona.
        self.pago_avisado = PagoAvisado(almacen)
        # Respuesta a un ofrecimiento de la landing (spec 026): «Sí», «Ahora no» o la fila de la lista.
        self.interes = RespuestaInteres(almacen)
        # Spec 040: material de la biblioteca, citas por chat y clientes. Sin CRM no hay enlaces ni agendas;
        # sin lo que publica la marca, ninguno hace nada y el turno sigue como siempre.
        crm = getattr(herramientas, "crm", None)
        self.material = material or Material(CrmMaterial(crm) if crm else None)
        self.citas = citas or Citas(CrmAgenda(crm) if crm else None)
        self.clientes = Clientes(almacen)
        # Spec 041: el agente con IA. Sin modelo (modo apagado) o sin CRM no existe: turno como siempre.
        self.agente = None
        if agente_modelo is not None and crm is not None:
            registro = RegistroAgente(almacen)
            crm_agente = CrmAgente(crm)
            self.agente = Agente(
                almacen.settings,
                agente_modelo,
                registro,
                crm_agente,
                PuertosReales(herramientas, self.pagos, self.grupos, self.citas, crm_agente, registro),
            )

    def _enlace_whatsapp(self, turno: dict, saludo: str = "Hola") -> str | None:
        """El enlace `wa.me` con un código de un solo uso `(r:…)` (y el `(c:…)` de la campaña, si hay)."""
        numero = os.environ.get("CONVERSATION_WHATSAPP_NUMERO", "").strip()
        with self.cola.almacen.conexion() as conn:
            token = emitir_token(conn, turno["cuenta_id"], turno["interlocutor"]) if numero else None
            fila = conn.execute(
                """SELECT codigo FROM atribucion_campana WHERE conversacion_id=%s
                ORDER BY created_at DESC LIMIT 1""",
                (turno["id"],),
            ).fetchone()
        if not numero or not token:
            return None
        return vinculo.enlace_whatsapp(numero, token, saludo, fila["codigo"] if fila else None)

    def _nombre_conocido(self, turno: dict) -> str | None:
        with self.cola.almacen.conexion() as conn:
            return nombre_conocido(conn, turno)

    @staticmethod
    def _por_guia(turno: dict) -> bool:
        """Un número de WhatsApp de VENTAS, SEGUIMIENTO o SOPORTE (spec 038), escrito sin código de campaña.
        Quien trae un código o tiene un recorrido abierto sigue el camino de siempre: los recorridos corrieron
        antes de este paso. EVENTOS no pasa por aquí: conserva su menú, su inscripción y sus recorridos."""
        return turno.get("cuenta_proposito") in PROPOSITOS_POR_GUIA and not turno.get("codigos")

    @staticmethod
    def _boton_de_recorrido(turno: dict) -> bool:
        if not turno["entradas"]:
            return False
        return boton_de(turno["entradas"][-1]).startswith(("paso:", "rec:"))

    def con_boton_whatsapp(self, turno: dict, propuesta: Propuesta) -> Propuesta:
        """En el primer mensaje a una persona nueva de una red: el botón «Seguir por WhatsApp», no pedir
        que escriba su número. Nunca se le escribe a un número que no nos escribió (consentimiento)."""
        if any(m["direccion"] == "SALIENTE" for m in turno["historial"]) or propuesta.derivar:
            return propuesta
        enlace = self._enlace_whatsapp(turno)
        if not enlace:
            return propuesta
        extra = BOTON_WHATSAPP.format(enlace=enlace)
        cambios: dict = {"respuesta": propuesta.respuesta + extra}
        contenido = getattr(propuesta, "contenido", None)
        if contenido is not None:
            if len(contenido.body) + len(extra) > 1024:
                return (
                    propuesta  # no cabe en el cuerpo del mensaje con botones: el enlace llega en el siguiente
                )
            cambios["contenido"] = contenido.model_copy(update={"body": contenido.body + extra})
        if len(cambios["respuesta"]) > 4096:
            return propuesta
        return propuesta.model_copy(update=cambios)

    def dato_sin_verificar(self, turno: dict) -> Propuesta | None:
        """Un teléfono o un correo escrito en una red es un dato NO verificado: se guarda aparte y se
        ofrece el botón para confirmarlo. No se usa, no se une ninguna ficha ni se le escribe a ese número."""
        if not turno["entradas"]:
            return None
        ultima = turno["entradas"][-1]
        texto = ultima.get("texto") or ""
        if ultima.get("tipo") != "text" or not texto:
            return None
        correo = CORREO.search(texto)
        telefono = None if correo else TELEFONO.search(texto)
        if not (correo or telefono):
            return None
        enlace = self._enlace_whatsapp(turno)
        if not enlace:
            return None
        dato = DatoCaptado(
            campo="correo_no_verificado" if correo else "telefono_no_verificado",
            valor=(correo or telefono).group(0).strip()[:256],
            evidencia=texto[:4096],
        )
        return Propuesta(
            respuesta=DATO_SIN_VERIFICAR.format(enlace=enlace), datos=[dato], motivo="red_dato_sin_verificar"
        )

    def continuar_por_whatsapp(self, turno: dict) -> Propuesta:
        """Lo que exige teléfono (inscripción, QR) no se hace en una red: se pasa a WhatsApp con un código de
        un solo uso `(r:…)`. Solo si la persona lo escribe desde su WhatsApp queda vinculada (FR-026)."""
        enlace = self._enlace_whatsapp(turno, "Hola, quiero inscribirme")
        if not enlace:
            return Propuesta(
                respuesta="Para inscribirte te escribe una persona del equipo por aquí.",
                derivar=True,
                motivo="red_sin_puente_whatsapp",
            )
        return Propuesta(
            respuesta=CONTINUA_POR_WHATSAPP.format(enlace=enlace), motivo="red_continua_por_whatsapp"
        )

    async def una_vez(self, modo: str = "general") -> bool:
        """Un turno. `modo="agente"` es el del trabajador del agente con IA (spec 041); el worker general
        solo ve los turnos del agente que su trabajador no atendió a tiempo (modo respaldo)."""
        turno = await asyncio.to_thread(self.cola.tomar, modo)
        if not turno:
            return False
        # Instagram/Messenger (spec 014): sin teléfono no hay inscripción, recorridos de campaña ni EX.
        red = turno.get("proveedor", "whatsapp") != "whatsapp"
        # Propósito EVENTO (spec 016): lo publicado se recorta a la campaña de la cuenta, para que menú,
        # captación, recorridos e IA no puedan nombrar otro evento.
        campana = campana_de_la_cuenta(turno) if red else None
        if campana:
            turno = recortar_a_campana(turno, campana)
        # Las preguntas frecuentes para postulantes de EX (spec 014) son solo de la IA de postulantes: el
        # flujo general (menú, captación, recorridos, IA general) no las ve.
        publicaciones = turno.get("publicaciones", [])
        turno["faqs_postulantes"] = [p for p in publicaciones if es_faq_postulantes(p)]
        turno["publicaciones"] = [p for p in publicaciones if not es_faq_postulantes(p)]
        # Solo se comparte contexto de esta conversación; nunca leases o credenciales.
        contexto = {k: turno[k] for k in ("historial", "entradas", "publicaciones", "interlocutor")}
        # Spec 038: la voz de la marca y el nombre y tono del asistente de este número, solo si los tiene. Son
        # datos de contexto para el coordinador; el texto que sale sigue siendo el del código.
        if turno.get("marca") and turno["marca"].get("voz"):
            contexto["marca"] = {"nombre": turno["marca"].get("nombre"), "voz": turno["marca"]["voz"]}
        if turno.get("cuenta_asistente_nombre") or turno.get("cuenta_asistente_tono"):
            contexto["asistente"] = asistente.contexto(
                {
                    "asistente_nombre": turno.get("cuenta_asistente_nombre"),
                    "asistente_tono": turno.get("cuenta_asistente_tono"),
                }
            )
        if not red and not activado(turno):
            # Número que solo habla de eventos (el 969, con coexistencia): lo demás es de su dueña.
            await asyncio.to_thread(
                self.cola.completar,
                turno,
                PropuestaSilenciosa(respuesta="-", motivo="sin_palabra_de_activacion"),
                MODELO_ACTIVACION,
            )
            return True
        if not red:
            # Quien ya dio su nombre (aquí o en otro chat con este número) no vuelve a dárselo a nadie.
            turno["nombre_conocido"] = await asyncio.to_thread(self._nombre_conocido, turno)
        # Adjuntos no procesables y audio incierto se resuelven antes de herramientas y modelo.
        # Spec 044: contestar un pedido de resumen con un audio (sin transcripción) recibe «por escrito».
        pide_resumen = bool(self.testimonios and not red and await self.testimonios.pide_resumen(turno))
        if self.testimonios and not red and await self.testimonios.espera_video(turno):
            turno["entradas"][-1].pop("medio", None)  # el video pedido no es un adjunto que derivar
        propuesta, modelo, consumo = (
            propuesta_por_medios(
                turno["entradas"], pide_resumen, f"{turno['ambito']}:{turno['interlocutor']}"
            ),
            "medios-v1",
            SIN_PROVEEDOR,
        )
        medio = next((e["medio"] for e in reversed(turno["entradas"]) if e.get("medio")), None)
        if propuesta and propuesta.derivar and medio and medio["tipo"] in ("audio", "sticker"):
            # Una nota de voz o un sticker no son motivo para pasar a una persona; imágenes y
            # documentos sí (suelen ser comprobantes de pago que alguien del equipo revisa).
            detalle = DETALLES.get(medio.get("motivo") or "", "")
            propuesta = menu.medio_sin_texto(medio["tipo"], propuesta.motivo, detalle)
        if not red:
            # Spec 022: una imagen con un pago pendiente: «estamos verificando». Nunca confirma nada.
            captura = await self.pagos.captura(turno)
            if captura is not None:
                propuesta, modelo, consumo = captura, MetodosDePago.MODELO, SIN_PROVEEDOR
            elif (avisado := await self.pago_avisado.captura(turno)) is not None:
                # Pagó por un enlace de afuera: sin orden en el CRM, una persona lo confirma a mano.
                propuesta, modelo, consumo = avisado, PagoAvisado.MODELO, SIN_PROVEEDOR
        efectos = config_version = None
        if not propuesta and self.testimonios and not red:
            # Spec 044: resumen, permiso y video de un testimonio; antes que el agente y los recorridos.
            propuesta = await self.testimonios.atender(turno)
            modelo = DialogoDeTestimonio.MODELO if propuesta else modelo
        if not propuesta and not red:
            propuesta = await asyncio.to_thread(self.interes.atender, turno)
            modelo = RespuestaInteres.MODELO if propuesta else modelo
        if not propuesta:
            # Confirmar un vínculo de red (o avisar que se deshizo) antes que cualquier otro flujo.
            propuesta = await asyncio.to_thread(self.vinculos.responder, turno)
            modelo = "vinculo-red-v1" if propuesta else modelo
        if not propuesta and not red:
            propuesta = await self.pagos.atender(turno)
            modelo = MetodosDePago.MODELO if propuesta else modelo
        if not propuesta and not red:
            propuesta = await self.recorridos.ofrecer_metodos(turno)
            modelo = Recorridos.MODELO if propuesta else modelo
        if not propuesta and not red:
            propuesta = await self.pago_avisado.texto(turno)
            modelo = PagoAvisado.MODELO if propuesta else modelo
        if not propuesta and not red:
            # Varios números (spec 025): quien escribe con el código de una campaña que este número no atiende
            # recibe el enlace al número que sí, y ningún dato del evento. Antes de captación y recorridos.
            propuesta = redirigir(turno)
            modelo = MODELO_REDIRECCION if propuesta else modelo
        if not propuesta and red and proposito_del_turno(turno):
            # La cuenta responde solo con su guía: nada de eventos, menú, captación ni IA libre.
            propuesta, modelo = await self.guias.atender(turno), Guias.MODELO
        if not propuesta and self.postulantes and not red:
            # Postulantes de EX: antes de redes, menú, inscripción e IA (el título de una vacante
            # podría contener el slug de un evento). Texto fijo, sin IA ni CRM.
            resultado = await self.postulantes.atender(turno)
            if resultado:
                # Sin respuesta pero con efectos (un botón general o una campaña): el turno sigue como hoy
                # y la conversación entra en el modo flujo normal al completarse.
                propuesta, efectos = resultado
                if propuesta:
                    modelo = getattr(resultado, "modelo", self.postulantes.MODELO)
                    consumo = getattr(resultado, "consumo", None) or consumo
                    config_version = getattr(resultado, "config_version", None)
        if not propuesta:
            # La respuesta a «¿de qué ciudad eres?» o «¿qué grupo te paso?»: antes que los recorridos,
            # para que un
            # botón de grupo no lo tome otro flujo.
            propuesta = await asyncio.to_thread(self.grupos.responder, turno)
            modelo = grupos.MODELO if propuesta else modelo
        if not propuesta and (not red or campana or self._boton_de_recorrido(turno)):
            # La conversación que el CRM aprobó para la campaña: antes de la captación y el menú, que
            # siguen siendo lo de quien no tiene recorrido (o cuyo texto ninguna opción cubre). En redes solo
            # corre con la campaña de la cuenta o con un botón de un recorrido ya abierto.
            resultado = await self.recorridos.atender(turno)
            if resultado:
                propuesta, modelo = resultado, self.recorridos.MODELO
        if not propuesta and not red and not turno.get("codigos"):
            # Spec 040: lo que la persona pidió de la biblioteca de su marca y la cita por chat. Van después
            # de la campaña, los códigos, el recorrido abierto y el pago en curso, y antes de captación,
            # menú e IA. Un código o una frase de campaña en el mensaje siguen mandando (FR-13).
            propuesta = await self.material.atender(turno)
            if propuesta:
                modelo = Material.MODELO
                turno.pop("saludo_interes", None)  # un saludo de oferta no va delante de un archivo
            else:
                propuesta = await self.citas.atender(turno)
                modelo = Citas.MODELO if propuesta else modelo
        propuesta_agente = None
        if not propuesta and not red and not turno.get("codigos") and self.agente is not None:
            # Spec 041: el agente con IA va después de captura, pagos, vínculo, grupos, recorrido, material
            # y cita, y antes de clientes, guía, captación y menú. `None` si no aplica: turno como siempre.
            propuesta_agente = (
                self.agente.por_ausencia(turno)
                if turno.get("modo_respaldo")
                else await self.agente.atender(turno)
            )
            if propuesta_agente is not None:
                propuesta, modelo = propuesta_agente, Agente.MODELO
        # Spec 040: quien es cliente de la marca de este número no recibe lo de «lead nuevo».
        lista_clientes = []
        if not propuesta and not red:
            lista_clientes = await asyncio.to_thread(self.clientes.de, turno)
        if not propuesta and not red and not lista_clientes and self._por_guia(turno):
            # Número por guía (spec 025 y 038): sin código ni recorrido abierto, responde con su guía y el
            # cerebro de su marca (la IA elige entre opciones cerradas; no redacta) y, si no sabe, deriva.
            guia = {
                "tipo": "GENERICO",
                "guia": turno.get("cuenta_guia") or "",
                "preguntas": cerebro_de(turno),
            }
            propuesta, modelo = await self.guias.atender(turno, guia), Guias.MODELO
        if not propuesta:
            # Mudanza, «quiero unirme al grupo», «reenvíame el enlace» y la bienvenida de una campaña
            # con grupo.
            propuesta = await asyncio.to_thread(self.grupos.atender, turno)
            modelo = grupos.MODELO if propuesta else modelo
        if not propuesta and lista_clientes:
            propuesta = await self.clientes.atender(turno, lista_clientes, self.guias)
            modelo = Clientes.MODELO
        if not propuesta and red:
            propuesta = await asyncio.to_thread(self.dato_sin_verificar, turno)
            modelo = "red-dato-sin-verificar-v1" if propuesta else modelo
        if not propuesta:
            # Quien llega desde una publicación en redes: saludo, nombre, ciudad y grupo (el de su ciudad).
            selector = grupos.SelectorPerezoso(self.grupos, turno)
            propuesta = await asyncio.to_thread(captacion.atender, turno, selector)
            modelo = captacion.MODELO if propuesta else modelo
        if not propuesta:
            # Un saludo o una respuesta al menú: opciones y seguimiento, no «te escribe el equipo».
            propuesta = menu.atender(turno, con_inscripcion=self.herramientas is not None or red)
            modelo = menu.MODELO if propuesta else modelo
        if not propuesta and not red:
            # «¿Cuánto cuesta?»: el precio publicado del evento, o «es gratis», con datos del CRM (spec 021).
            propuesta = await asyncio.to_thread(self.precios.atender, turno)
            modelo = precio.MODELO if propuesta else modelo
        if not propuesta and red and turno.get("intencion") == "inscribir":
            propuesta, modelo = await asyncio.to_thread(self.continuar_por_whatsapp, turno), "red-whatsapp-v1"
        if not propuesta and self.herramientas and not red:
            quiere = getattr(self.herramientas, "_quiere_inscribirse", None)
            if quiere and quiere(turno):
                propuesta = await self.pagos.ya_inscrita_con_pago_pendiente(turno)
            if propuesta:
                modelo = MetodosDePago.MODELO
            else:
                propuesta, modelo = await self.herramientas.atender_turno(turno), "determinista-comercial-v1"
        if not propuesta:
            modelo = self.coordinador.nombre
            if not red:
                contexto["eventos_ofrecidos"] = await asyncio.to_thread(self.interes.ofrecidos, turno)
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
                # Quien ya se inscribió y debe su pago no vuelve al aviso de consentimiento (spec 022).
                resuelta = await self.pagos.ya_inscrita_con_pago_pendiente(turno)
                if resuelta:
                    modelo = MetodosDePago.MODELO
                else:
                    resuelta = await self.herramientas.atender_turno(turno)
            propuesta = resuelta or propuesta
        if propuesta.derivar and propuesta.respuesta == RESPALDO:
            # Sin un dato confirmado el bot no se calla ni pasa solo a una persona: ofrece el menú,
            # y «🙋 Una persona» si la persona lo quiere. El motivo original queda anotado.
            propuesta = menu.no_lo_se(propuesta.motivo)
        # Spec 022: solo el código, con el hecho del CRM, puede decir que el pago ya llegó; la IA nunca.
        if modelo not in (Material.MODELO, Agente.MODELO):
            propuesta = sin_afirmar_pago(propuesta)
        if propuesta_agente is None:
            propuesta = self.interes.con_saludo(turno, propuesta)
        if red and not propuesta.motivo.startswith(("vinculo_", "red_")):
            propuesta = await asyncio.to_thread(self.con_boton_whatsapp, turno, propuesta)
        if not red and es_relleno(turno, propuesta):
            # Número solo de eventos (969): si no es información del evento, el bot no manda nada.
            propuesta = PropuestaSilenciosa(respuesta="-", motivo=f"solo_eventos: {propuesta.motivo}")
        if repetida(turno, propuesta):
            # Dos mensajes seguidos («Hola» y un sticker, o dos «Hola»): una sola respuesta, no dos iguales.
            propuesta = PropuestaSilenciosa(respuesta="-", motivo=f"repetida: {propuesta.motivo}")
        completado = await asyncio.to_thread(
            self.cola.completar,
            turno,
            propuesta,
            modelo,
            consumo,
            efectos,
            propuesta_agente.contexto_version if propuesta_agente else config_version,
        )
        if propuesta_agente is not None:
            await self.agente.cerrar(turno, propuesta_agente, completado)
        return True
