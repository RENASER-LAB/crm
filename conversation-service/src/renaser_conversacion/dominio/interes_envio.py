"""Caso de uso de `POST /v1/interes` (spec 026): aplica la decisión de `interes.py` cuando el CRM le pide
al bot ofrecer los eventos que una persona dejó a medias en la landing. La IA no interviene.

Los envíos pasan por `EnviosCRM`, la misma puerta de los envíos del CRM: política común, calendario de
contacto y topes, y plantilla aprobada en la cuenta de ESE número. Nada sale por otro número.
"""

from datetime import timedelta

from renaser_conversacion.dominio import interes, interes_textos
from renaser_conversacion.dominio.contratos import (
    ORIGENES_DE_DIFUSION,
    AutorizacionRef,
    ContenidoInteractivo,
    ContenidoPlantilla,
    ResultadoInteres,
    SolicitudEnvio,
    SolicitudInteres,
    SujetoCanal,
)
from renaser_conversacion.dominio.envios_crm import EnviosCRM
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, digest, nuevo_id
from renaser_conversacion.infraestructura import difusiones, ofertas_interes
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.postgres import bloquear_sujeto

FALTA_PLANTILLA = "Falta la plantilla en la cuenta de {nombre}"
# Cuánto puede esperar en la cola un ofrecimiento: pasado esto ya no se manda.
VIGENCIA_PLANTILLA = timedelta(hours=1)
VIGENCIA_MENSAJE = timedelta(minutes=30)
VIGENCIA_AUTORIZACION = timedelta(days=1)
ESCRIBIO_AL_NUMERO = "ESCRIBIO_AL_NUMERO"
SIN_PERMISO = "sin_permiso"
POSTULANTE = "postulante"
NUNCA_ESCRIBIO = "nunca_escribio"


def _resultado(oferta: dict) -> ResultadoInteres:
    return ResultadoInteres(
        resultado=oferta["resultado"],
        motivo=oferta["motivo"],
        envio_id=oferta["envio_id"],
        retry_after=oferta["reintentar_desde"],
    )


def motivo_legible(cuenta: dict, razon: str | None) -> str | None:
    """«Falta la plantilla en la cuenta de X» (spec 025) en lugar del código interno."""
    if razon == "plantilla_no_aprobada":
        return FALTA_PLANTILLA.format(nombre=cuenta["nombre"] or cuenta["cuenta_externa"])
    return razon


def contenido_de(rama: str, body: SolicitudInteres, oferta_id):
    """La plantilla con los payloads de sus botones, o el mismo ofrecimiento como mensaje interactivo."""
    botones = interes_textos.botones(oferta_id, len(body.eventos) == 1 and body.eventos[0].etapa == "DIA")
    if rama == interes.PLANTILLA:
        return ContenidoPlantilla(
            type="template",
            name=body.plantilla.name,
            language=body.plantilla.language,
            variables=body.plantilla.variables,
            quick_replies=[b.id for b in botones],
        )
    return ContenidoInteractivo(type="interactive", body=body.texto_normal, buttons=botones)


def evidencia_valida(evidencia: dict[str, str] | None) -> bool:
    """Hay evidencia y ninguno de sus datos está en blanco: es lo único que separa un envío masivo de un envío
    sin permiso. El contrato ya exige que no sea vacía; aquí se comprueba otra vez."""
    return bool(evidencia) and all(str(valor).strip() for valor in evidencia.values())


def motivo_de_difusion(conn, cuenta: dict, interlocutor: str, evidencia: dict[str, str] | None) -> str | None:
    """Por qué una difusión no le escribe a esta persona sin ni mirar el calendario: es postulante o no hay
    evidencia de permiso. None si puede seguir. Lo comparten `Difusion` y `/v1/interes` con permiso de
    difusión."""
    if difusiones.es_postulante(conn, cuenta["ambito"], interlocutor):
        return POSTULANTE
    return None if evidencia_valida(evidencia) else SIN_PERMISO


def solicitud_de_envio(
    cuenta, c, interlocutor, solicitud_id, *, origen, proveedor_id, evidencia, contenido, aut, vigencia
) -> SolicitudEnvio:
    """La solicitud que pasa por `EnviosCRM` (la puerta común): la usan el ofrecimiento de la landing y la
    difusión con plantilla. Sin `aut` (servicio o trámite) la acredita la credencial del CRM."""
    t = ahora()
    return SolicitudEnvio(
        request_id=solicitud_id,
        account_id=cuenta["id"],
        origin=origen,
        subject_ref=SujetoCanal(
            account_id=cuenta["id"],
            interlocutor=interlocutor,
            conversation_id=c["id"],
            message_id=nuevo_id(),
            provider_message_id=proveedor_id,
            occurred_at=t,
            evidence_hash=digest(evidencia),
        ),
        content=contenido,
        authorization_ref=AutorizacionRef(
            id=aut["id"] if aut else nuevo_id(), revision=aut["revision"] if aut else 1
        ),
        valid_until=t + vigencia,
        correlation_id=nuevo_id(),
        conversation_id=c["id"],
        expected_revision=0,
    )


class Interes:
    def __init__(self, almacen):
        self.almacen = almacen

    def recibir(self, principal: dict, body: SolicitudInteres, clave: str) -> ResultadoInteres:
        if not principal.get("_servicio"):
            raise ErrorDominio("credencial_servicio_requerida", "Ruta exclusiva del CRM", 403)
        if clave != str(body.interes_mensaje_id):
            raise ErrorDominio("clave_invalida", "Idempotency-Key debe ser el interes_mensaje_id", 422)
        # Fase A: se decide y se deja todo listo. Termina (y libera sus locks) antes de pedir el envío, que
        # toma los suyos en otra transacción.
        with self.almacen.conexion() as conn:
            previo = self._preparar(conn, principal, body)
            if isinstance(previo, ResultadoInteres):
                return previo
            cuenta, oferta, rama, envio, solicitud_id = previo
        # Fase B: el envío por la puerta común (idempotente por `solicitud_id`).
        resultado, _ = EnviosCRM(self.almacen).solicitar(principal, envio, str(solicitud_id), None)
        # Fase C: se guarda lo que pasó.
        with self.almacen.conexion() as conn:
            if resultado.execution == "RECHAZADO":
                motivo = motivo_legible(cuenta, resultado.reason)
                ofertas_interes.cerrar(
                    conn, oferta["id"], interes.RECHAZADO, motivo, resultado.envio_id, resultado.retry_after
                )
                return ResultadoInteres(
                    resultado=interes.RECHAZADO,
                    motivo=motivo,
                    envio_id=resultado.envio_id,
                    retry_after=resultado.retry_after,
                )
            ofertas_interes.marcar_enviada(conn, oferta["id"], rama, resultado.envio_id)
            return ResultadoInteres(resultado=rama, envio_id=resultado.envio_id)

    def _preparar(self, conn, principal: dict, body: SolicitudInteres):
        """Un resultado ya decidido, o `(cuenta, oferta, rama, solicitud, id de la solicitud)` para enviar."""
        cuenta = conn.execute(
            "SELECT * FROM cuenta_canal WHERE id=%s AND proveedor='whatsapp'", (body.account_id,)
        ).fetchone()
        if not cuenta:
            raise ErrorDominio("cuenta_no_disponible", "Cuenta no disponible", 404)
        Autenticacion.vigente(conn, principal, "channel:send", cuenta["id"], cuenta["ambito"])
        bloquear_sujeto(conn, cuenta["ambito"], body.interlocutor)
        huella = digest(body.model_dump(mode="json"))
        oferta = ofertas_interes.por_mensaje(conn, cuenta["ambito"], body.interes_mensaje_id)
        if oferta:
            if oferta["payload_hash"] != huella or oferta["cuenta_id"] != cuenta["id"]:
                raise ErrorDominio("idempotencia_conflicto", "Clave ya usada por otra petición")
            if oferta["resultado"] is not None and not interes.reintentable(
                oferta["resultado"], oferta["motivo"]
            ):
                return _resultado(oferta)
        else:
            oferta = ofertas_interes.crear(
                conn,
                cuenta,
                body.interlocutor,
                body.interes_mensaje_id,
                huella,
                body.nombre,
                [e.model_dump(mode="json") for e in body.eventos],
            )
        if body.consentimiento.origen in ORIGENES_DE_DIFUSION:
            rechazo = motivo_de_difusion(conn, cuenta, body.interlocutor, body.consentimiento.evidencia)
            if rechazo:
                ofertas_interes.cerrar(conn, oferta["id"], interes.RECHAZADO, rechazo)
                return ResultadoInteres(resultado=interes.RECHAZADO, motivo=rechazo)
        entrada = None
        if body.consentimiento.origen == ESCRIBIO_AL_NUMERO:
            # Spec 034: solo se invita a quien ya escribió a ESTE número; si no, no hay evidencia posible.
            entrada = ofertas_interes.ultima_entrada_de(conn, cuenta, body.interlocutor)
            if not entrada:
                ofertas_interes.cerrar(conn, oferta["id"], interes.RECHAZADO, NUNCA_ESCRIBIO)
                return ResultadoInteres(resultado=interes.RECHAZADO, motivo=NUNCA_ESCRIBIO)
        t = ahora()
        estado, _ = ofertas_interes.estado_de(conn, cuenta, body.interlocutor, t)
        decision = interes.decidir(estado, t)
        if decision.resultado not in (interes.PLANTILLA, interes.MENSAJE):
            ofertas_interes.cerrar(conn, oferta["id"], decision.resultado, decision.motivo)
            return ResultadoInteres(resultado=decision.resultado, motivo=decision.motivo)
        c = EnviosCRM._conversacion(conn, cuenta, body.interlocutor)
        solicitud_id = nuevo_id()
        ofertas_interes.preparar_envio(conn, oferta["id"], c["id"], solicitud_id)
        aut = (
            self._autorizacion(conn, cuenta, body, oferta, entrada)
            if decision.resultado == interes.PLANTILLA
            else None
        )
        envio = self._solicitud(cuenta, c, body, oferta["id"], solicitud_id, decision.resultado, aut)
        return cuenta, oferta, decision.resultado, envio, solicitud_id

    @staticmethod
    def _autorizacion(conn, cuenta: dict, body: SolicitudInteres, oferta: dict, entrada: dict | None) -> dict:
        """La autorización de campaña de la plantilla: si la persona ya tiene una vigente se usa; si no, la
        evidencia es la casilla de la landing tal como la aceptó (texto, versión y fecha que manda el CRM). Si
        la persona escribió al número (spec 034), además cita su último mensaje entrante."""
        consentimiento = body.consentimiento
        de_difusion = consentimiento.origen in ORIGENES_DE_DIFUSION
        # Con el permiso de una difusión la autorización debe citar SU evidencia: solo se reutiliza la que
        # ya se creó para este mismo mensaje.
        if de_difusion:
            vigente = difusiones.autorizacion_de(
                conn, cuenta, body.interlocutor, body.interes_mensaje_id, "interes_mensaje_id"
            )
        else:
            vigente = ofertas_interes.autorizacion_vigente(conn, cuenta, body.interlocutor)
        if vigente:
            return vigente
        evidencia = {
            "texto": consentimiento.texto,
            "version": consentimiento.version,
            "aceptado_en": consentimiento.aceptado_en.isoformat(),
            "origen": consentimiento.origen,
            "interes_mensaje_id": str(body.interes_mensaje_id),
            "oferta_id": str(oferta["id"]),
        }
        if de_difusion:
            evidencia["evidencia"] = consentimiento.evidencia
        if entrada:
            evidencia["ultima_entrada"] = entrada["occurred_at"].isoformat()
            evidencia["mensaje_id"] = str(entrada["id"])
        return ofertas_interes.crear_autorizacion(
            conn, cuenta, body.interlocutor, evidencia, ahora() + VIGENCIA_AUTORIZACION
        )

    @staticmethod
    def _solicitud(cuenta, c, body, oferta_id, solicitud_id, rama, aut) -> SolicitudEnvio:
        plantilla = rama == interes.PLANTILLA
        return solicitud_de_envio(
            cuenta,
            c,
            body.interlocutor,
            solicitud_id,
            origen="CAMPANA" if plantilla else "RESPUESTA",
            proveedor_id=f"interes:{oferta_id}",
            evidencia={"interes": str(body.interes_mensaje_id), "solicitud": str(solicitud_id)},
            contenido=contenido_de(rama, body, oferta_id),
            aut=aut,
            vigencia=VIGENCIA_PLANTILLA if plantilla else VIGENCIA_MENSAJE,
        )
