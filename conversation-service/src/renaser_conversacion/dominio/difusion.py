"""Caso de uso de `POST /v1/difusion` (spec 046): el CRM le pide al bot enviar una plantilla aprobada a una
persona de una difusión masiva. La IA no interviene y nunca hay mensaje interactivo: siempre plantilla.

Mismo molde que `interes_envio.Interes`: los envíos pasan por `EnviosCRM`, la puerta común (política, baja,
calendario de contacto, topes y plantilla aprobada en la cuenta de ESE número). Lo propio de la difusión es el
permiso: sin una evidencia de que la persona aceptó, no sale nada.
"""

from datetime import timedelta

from renaser_conversacion.dominio import interes
from renaser_conversacion.dominio.contratos import (
    ContenidoPlantilla,
    ResultadoDifusion,
    SolicitudDifusion,
    SolicitudEnvio,
)
from renaser_conversacion.dominio.envios_crm import EnviosCRM
from renaser_conversacion.dominio.interes_envio import (
    motivo_de_difusion,
    motivo_legible,
    solicitud_de_envio,
)
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, digest, nuevo_id
from renaser_conversacion.dominio.vinculo_red import suprimida
from renaser_conversacion.infraestructura import difusiones, ofertas_interes
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.postgres import bloquear_sujeto

# Cuánto puede esperar en la cola un envío de la difusión: pasado esto ya no se manda.
VIGENCIA_ENVIO = timedelta(hours=1)
VIGENCIA_AUTORIZACION = timedelta(days=1)


def _resultado(fila: dict) -> ResultadoDifusion:
    return ResultadoDifusion(
        resultado=fila["resultado"],
        motivo=fila["motivo"],
        envio_id=fila["envio_id"],
        retry_after=fila["reintentar_desde"],
    )


class Difusion:
    def __init__(self, almacen):
        self.almacen = almacen

    def recibir(self, principal: dict, body: SolicitudDifusion, clave: str) -> ResultadoDifusion:
        if not principal.get("_servicio"):
            raise ErrorDominio("credencial_servicio_requerida", "Ruta exclusiva del CRM", 403)
        if clave != str(body.difusion_envio_id):
            raise ErrorDominio("clave_invalida", "Idempotency-Key debe ser el difusion_envio_id", 422)
        # Fase A: se decide y se deja todo listo. Termina (y libera sus locks) antes de pedir el envío, que
        # toma los suyos en otra transacción.
        with self.almacen.conexion() as conn:
            previo = self._preparar(conn, principal, body)
            if isinstance(previo, ResultadoDifusion):
                return previo
            cuenta, envio, solicitud_id = previo
        # Fase B: el envío por la puerta común (idempotente por `solicitud_id`).
        resultado, _ = EnviosCRM(self.almacen).solicitar(principal, envio, str(solicitud_id), None)
        # Fase C: se guarda lo que pasó.
        with self.almacen.conexion() as conn:
            if resultado.execution == "RECHAZADO":
                motivo = motivo_legible(cuenta, resultado.reason)
                difusiones.cerrar(
                    conn,
                    body.difusion_envio_id,
                    interes.RECHAZADO,
                    motivo,
                    resultado.envio_id,
                    resultado.retry_after,
                )
                return ResultadoDifusion(
                    resultado=interes.RECHAZADO,
                    motivo=motivo,
                    envio_id=resultado.envio_id,
                    retry_after=resultado.retry_after,
                )
            difusiones.cerrar(conn, body.difusion_envio_id, interes.PLANTILLA, None, resultado.envio_id)
            return ResultadoDifusion(resultado=interes.PLANTILLA, envio_id=resultado.envio_id)

    def _preparar(self, conn, principal: dict, body: SolicitudDifusion):
        """Un resultado ya decidido, o `(cuenta, solicitud, id de la solicitud)` para enviar."""
        cuenta = conn.execute(
            "SELECT * FROM cuenta_canal WHERE id=%s AND proveedor='whatsapp'", (body.account_id,)
        ).fetchone()
        if not cuenta:
            raise ErrorDominio("cuenta_no_disponible", "Cuenta no disponible", 404)
        Autenticacion.vigente(conn, principal, "channel:send", cuenta["id"], cuenta["ambito"])
        bloquear_sujeto(conn, cuenta["ambito"], body.interlocutor)
        previo = self._registro(conn, cuenta, body)
        if previo["resultado"] is not None and not interes.reintentable(
            previo["resultado"], previo["motivo"]
        ):
            return _resultado(previo)
        if suprimida(conn, cuenta["ambito"], body.interlocutor):
            return self._cerrar(conn, body, interes.SUPRIMIDO, None)
        rechazo = motivo_de_difusion(conn, cuenta, body.interlocutor, body.consentimiento.evidencia)
        if rechazo:
            return self._cerrar(conn, body, interes.RECHAZADO, rechazo)
        c = EnviosCRM._conversacion(conn, cuenta, body.interlocutor)
        solicitud_id = nuevo_id()
        difusiones.preparar_envio(conn, body.difusion_envio_id, solicitud_id)
        finalidad = difusiones.finalidad_de_plantilla(
            conn, cuenta, body.plantilla.name, body.plantilla.language
        )
        difusiones.guardar_evidencia(conn, body.difusion_envio_id, self._evidencia(body))
        aut = self._autorizacion(conn, cuenta, body) if finalidad == "CAMPANA" else None
        return cuenta, self._solicitud(cuenta, c, body, solicitud_id, aut), solicitud_id

    @staticmethod
    def _registro(conn, cuenta: dict, body: SolicitudDifusion) -> dict:
        """El envío de esta clave, creado si es la primera vez; la misma clave con otro cuerpo o por otro
        número es un conflicto."""
        huella = digest(body.model_dump(mode="json"))
        fila = difusiones.por_clave(conn, cuenta["ambito"], body.difusion_envio_id)
        if fila is None:
            return difusiones.crear(
                conn, cuenta, body.interlocutor, body.difusion_envio_id, huella, body.nombre
            )
        if fila["payload_hash"] != huella or fila["cuenta_id"] != cuenta["id"]:
            raise ErrorDominio("idempotencia_conflicto", "Clave ya usada por otra petición")
        return fila

    @staticmethod
    def _cerrar(conn, body: SolicitudDifusion, resultado: str, motivo: str | None) -> ResultadoDifusion:
        difusiones.cerrar(conn, body.difusion_envio_id, resultado, motivo)
        return ResultadoDifusion(resultado=resultado, motivo=motivo)

    @staticmethod
    def _evidencia(body: SolicitudDifusion) -> dict:
        """El permiso de la persona tal como lo aceptó (origen, texto, versión, fecha), la evidencia del CRM,
        la categoría de la plantilla y la difusión. Se guarda siempre en el envío; con plantilla de campaña
        la cita además la autorización."""
        consentimiento = body.consentimiento
        return {
            "origen": consentimiento.origen,
            "texto": consentimiento.texto,
            "version": consentimiento.version,
            "aceptado_en": consentimiento.aceptado_en.isoformat(),
            "evidencia": consentimiento.evidencia,
            "difusion_envio_id": str(body.difusion_envio_id),
            "categoria": body.categoria,
        }

    @staticmethod
    def _autorizacion(conn, cuenta: dict, body: SolicitudDifusion) -> dict:
        """La autorización de campaña de la plantilla: cita el permiso tal como lo aceptó la persona (origen,
        texto, versión, fecha y la evidencia que manda el CRM). Un reintento reutiliza la de este envío."""
        previa = difusiones.autorizacion_de(conn, cuenta, body.interlocutor, body.difusion_envio_id)
        if previa:
            return previa
        evidencia = Difusion._evidencia(body)
        return ofertas_interes.crear_autorizacion(
            conn, cuenta, body.interlocutor, evidencia, ahora() + VIGENCIA_AUTORIZACION
        )

    @staticmethod
    def _solicitud(cuenta, c, body: SolicitudDifusion, solicitud_id, aut) -> SolicitudEnvio:
        """Con autorización de campaña la plantilla es comercial; sin ella (plantilla de trámite, o una que no
        está aprobada y la puerta común rechazará) va como trámite."""
        return solicitud_de_envio(
            cuenta,
            c,
            body.interlocutor,
            solicitud_id,
            origen="CAMPANA" if aut else "INSCRIPCION",
            proveedor_id=f"difusion:{body.difusion_envio_id}",
            evidencia={"difusion": str(body.difusion_envio_id), "solicitud": str(solicitud_id)},
            # Sin `quick_replies`: los botones de Meta, si los hay, entran como mensaje normal.
            contenido=ContenidoPlantilla(
                type="template",
                name=body.plantilla.name,
                language=body.plantilla.language,
                variables=body.plantilla.variables,
            ),
            aut=aut,
            vigencia=VIGENCIA_ENVIO,
        )
