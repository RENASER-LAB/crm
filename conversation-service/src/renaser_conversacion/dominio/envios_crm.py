"""Envíos solicitados por el CRM Java (fases SOMBRA/NUEVO): única autoridad de envío por número.

Las referencias del CRM (subject_ref, authorization_ref, conversation_id, expected_revision) son
identificadores estables derivados en Java, no evidencia del canal. Aquí se resuelve la identidad
y la conversación por (cuenta, interlocutor), se emite o busca la autorización local y se aplica la
misma política común que a cualquier otro origen antes de aceptar el envío en el outbox.
"""

from datetime import timedelta

from psycopg import errors
from psycopg.types.json import Jsonb

from renaser_conversacion.dominio import calendario
from renaser_conversacion.dominio.atencion import auditar
from renaser_conversacion.dominio.contratos import CabeceraImagen, ResultadoEnvio, SolicitudEnvio
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, digest, nuevo_id
from renaser_conversacion.dominio.politica import decision_calendario, rechazar
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.postgres import bloquear_sujeto

MODOS = (None, "SOMBRA")
# La imagen dura lo que el envío puede seguir pendiente, más margen para conciliar un INCIERTO.
VIGENCIA_CABECERA = timedelta(hours=24)
FINALIDADES = {
    "RESPUESTA": "SERVICIO",
    "MANUAL": "SERVICIO",
    "AGENDA": "TRAMITE",
    "INSCRIPCION": "TRAMITE",
    "CAMPANA": "CAMPANA",
}


def configuracion_calendario(conn, cuenta_id) -> calendario.Configuracion:
    """Horario y topes de la cuenta; sin fila, los valores por defecto."""
    f = conn.execute("SELECT * FROM calendario_contacto WHERE cuenta_id=%s", (cuenta_id,)).fetchone()
    if not f:
        return calendario.Configuracion()
    return calendario.Configuracion(
        zona=f["zona"],
        hora_inicio=f["hora_inicio"],
        hora_fin=f["hora_fin"],
        tope_comercial_dia=f["tope_comercial_dia"],
        tope_comercial_semana=f["tope_comercial_semana"],
        tope_transaccional_dia=f["tope_transaccional_dia"],
    )


def conteos_calendario(conn, config, cuenta_id, interlocutor, t) -> calendario.Conteos:
    """Envíos proactivos permitidos de la persona (todas las campañas) en el día y la semana locales."""
    f = conn.execute(
        """SELECT
        count(*) FILTER (WHERE clase='COMERCIAL' AND en>=%(dia)s) AS comercial_dia,
        count(*) FILTER (WHERE clase='COMERCIAL') AS comercial_semana,
        count(*) FILTER (WHERE clase='TRANSACCIONAL' AND en>=%(dia)s) AS transaccional_dia
        FROM calendario_decision WHERE cuenta_id=%(c)s AND interlocutor=%(i)s
        AND decision='PERMITIDO' AND en>=%(semana)s""",
        {
            "c": cuenta_id,
            "i": interlocutor,
            "dia": calendario.inicio_dia(config, t),
            "semana": calendario.inicio_semana(config, t),
        },
    ).fetchone()
    return calendario.Conteos(f["comercial_dia"], f["comercial_semana"], f["transaccional_dia"])


def resultado(row, retry_after=None) -> ResultadoEnvio:
    return ResultadoEnvio(
        retry_after=retry_after,
        envio_id=row["id"],
        execution=row["estado"],
        delivery=row["delivery"],
        provider_id=row["provider_id"],
        reason=row["motivo"],
        revision=row["revision"],
    )


class EnviosCRM:
    def __init__(self, almacen):
        self.almacen = almacen

    def solicitar(
        self, principal: dict, body: SolicitudEnvio, clave: str, modo: str | None
    ) -> tuple[ResultadoEnvio, bool]:
        """Devuelve (resultado, nuevo). Un reintento idéntico devuelve el resultado guardado."""
        if not principal.get("_servicio"):
            raise ErrorDominio("credencial_servicio_requerida", "Ruta exclusiva del CRM", 403)
        if clave != str(body.request_id):
            raise ErrorDominio("clave_invalida", "Idempotency-Key debe ser el request_id", 422)
        if modo not in MODOS:
            raise ErrorDominio("modo_invalido", "X-Modo-Envio solo admite SOMBRA", 422)
        cuerpo = body.model_dump(mode="json")
        cabecera = body.content.header_image if body.content.type == "template" else None
        if cabecera is not None and not isinstance(cabecera, CabeceraImagen):
            # Un id de medio ajeno no prueba nada: el CRM adjunta la imagen misma.
            raise ErrorDominio("cabecera_invalida", "La cabecera debe traer la imagen", 422)
        if cabecera is not None:
            # La huella no incluye los bytes: es la misma entrada aunque el CRM vuelva a dibujar el QR,
            # y el reintento recibe el resultado guardado en lugar de un conflicto.
            del cuerpo["content"]["header_image"]
        huella = digest({"body": cuerpo, "modo": modo})
        llave = "crm:" + clave
        interlocutor = body.subject_ref.interlocutor
        with self.almacen.conexion() as conn:
            cuenta = conn.execute("SELECT * FROM cuenta_canal WHERE id=%s", (body.account_id,)).fetchone()
            if not cuenta:
                raise ErrorDominio("cuenta_no_disponible", "Cuenta no disponible", 404)
            Autenticacion.vigente(conn, principal, "channel:send", cuenta["id"], cuenta["ambito"])
            ambito = cuenta["ambito"]
            # Orden común: sujeto -> cuenta -> conversación -> envío.
            bloquear_sujeto(conn, ambito, interlocutor)
            cuenta = conn.execute(
                "SELECT * FROM cuenta_canal WHERE id=%s FOR UPDATE", (cuenta["id"],)
            ).fetchone()
            previo = conn.execute(
                "SELECT * FROM envio WHERE ambito=%s AND idempotency_key=%s", (ambito, llave)
            ).fetchone()
            if previo:
                if previo["payload_hash"] != huella:
                    raise ErrorDominio("idempotencia_conflicto", "Clave ya usada por otra petición")
                reintento = conn.execute(
                    "SELECT retry_after FROM calendario_decision WHERE envio_id=%s", (previo["id"],)
                ).fetchone()
                return resultado(previo, reintento["retry_after"] if reintento else None), False
            c = self._conversacion(conn, cuenta, interlocutor)
            aut, motivo_aut = self._autorizacion(conn, principal, cuenta, c, body, modo)
            plantilla = None
            contenido = body.content.model_dump(mode="json")
            medio_id = None
            if cabecera is not None:
                # El contenido persistido referencia el medio privado; los bytes no viajan en el JSON.
                medio_id = nuevo_id()
                contenido["header_image"] = {"private_media_id": str(medio_id), "sha256": cabecera.sha256}
            if body.content.type == "template":
                plantilla = conn.execute(
                    """SELECT * FROM plantilla_autorizada WHERE ambito=%s AND cuenta_id=%s
                    AND nombre=%s AND idioma=%s FOR SHARE""",
                    (ambito, cuenta["id"], body.content.name, body.content.language),
                ).fetchone()
            suprimido = bool(
                conn.execute(
                    "SELECT 1 FROM supresion WHERE ambito=%s AND interlocutor=%s", (ambito, interlocutor)
                ).fetchone()
            )
            enviados = conn.execute(
                """SELECT count(*) AS n FROM envio WHERE conversacion_id=%s
                AND estado IN ('PENDIENTE','DESPACHANDO','ACEPTADO','INCIERTO') AND origen<>'MANUAL'
                AND created_at>now()-interval '1 hour'""",
                (c["id"],),
            ).fetchone()["n"]
            # La revisión esperada es la propia; el 0 del CRM no es evidencia de contexto.
            revision = c["revision"] + 1
            t = ahora()
            config = configuracion_calendario(conn, cuenta["id"])
            pendiente = bool(
                conn.execute(
                    """SELECT 1 FROM envio WHERE conversacion_id=%s AND estado='PENDIENTE'
                    AND origen IN ('AGENDA','INSCRIPCION') LIMIT 1""",
                    (c["id"],),
                ).fetchone()
            )
            contexto = c | {
                "revision": revision,
                # En SOMBRA el dueño real es el legado: se evalúa como si el número fuera NUEVO para
                # que la decisión registrada sea comparable (con la fase real siempre sería otro_dueno).
                "fase": "NUEVO" if modo == "SOMBRA" else cuenta["fase"],
                "bot_pausado": cuenta["bot_pausado"],
                "suprimido": suprimido,
                "origen": body.origin,
                "expected_revision": revision,
                "operador_envio": None,
                "valid_until": body.valid_until,
                "envios_hora": enviados,
                "limite": self.almacen.settings.response_limit,
                "derivacion": False,
                "contenido": contenido,
                "autorizacion_ref": {"id": str(aut["id"]), "revision": aut["revision"]} if aut else None,
                "autorizacion_local": aut,
                "plantilla_local": plantilla,
                "calendario": config,
                "conteos": conteos_calendario(conn, config, cuenta["id"], interlocutor, t),
                "transaccional_pendiente": pendiente,
            }
            razon = motivo_aut or rechazar(contexto, t)
            # Solo cuenta lo que de verdad sale: un permitido que otra regla rechaza no gasta el cupo.
            decision = None if motivo_aut or modo == "SOMBRA" else decision_calendario(contexto, t)
            if decision is not None and decision.permitido and razon:
                decision = None
            elif decision is not None and not decision.permitido and razon != decision.motivo:
                decision = None
            if not razon and body.content.type == "image":
                razon = "medio_no_disponible"  # El CRM no tiene medios privados de este servicio.
                if decision is not None and decision.permitido:
                    decision = None
            # SOMBRA: se persiste y se compara la decisión, pero jamás se despacha.
            estado, motivo = (
                ("RECHAZADO", "modo_sombra")
                if modo == "SOMBRA"
                else ("RECHAZADO", razon)
                if razon
                else ("PENDIENTE", None)
            )
            message_id, envio_id = nuevo_id(), nuevo_id()
            conn.execute(
                """INSERT INTO mensaje(id,ambito,cuenta_id,conversacion_id,secuencia,direccion,tipo,texto,
                contenido,payload_hash,occurred_at) VALUES(%s,%s,%s,%s,%s,'SALIENTE',%s,%s,%s,%s,%s)""",
                (
                    message_id,
                    ambito,
                    cuenta["id"],
                    c["id"],
                    c["secuencia"] + 1,
                    body.content.type,
                    contenido.get("body", contenido.get("caption", "")),
                    Jsonb(contenido),
                    digest(contenido),
                    ahora(),
                ),
            )
            conn.execute(
                "UPDATE conversacion SET secuencia=secuencia+1,revision=%s WHERE id=%s", (revision, c["id"])
            )
            # Un envío del CRM no invalida los del CRM ya en cola (la agenda manda entrada, ubicación y
            # encuesta seguidas). Solo avanzan los ligados al contexto vigente: una entrada nueva de la
            # persona o un cambio de atención siguen invalidándolos, igual que en la bandeja.
            conn.execute(
                """UPDATE envio SET expected_revision=%s,revision=revision+1
                WHERE conversacion_id=%s AND estado='PENDIENTE' AND idempotency_key LIKE 'crm:%%'
                AND expected_revision=%s""",
                (revision, c["id"], c["revision"]),
            )
            try:
                with conn.transaction():
                    row = conn.execute(
                        """INSERT INTO envio(id,ambito,cuenta_id,conversacion_id,mensaje_id,idempotency_key,
                        payload_hash,origen,contenido,autorizacion,expected_revision,valid_until,estado,motivo,
                        proposito,proposito_ref)
                        VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s) RETURNING *""",
                        (
                            envio_id,
                            ambito,
                            cuenta["id"],
                            c["id"],
                            message_id,
                            llave,
                            huella,
                            body.origin,
                            Jsonb(contenido),
                            Jsonb({"id": str(aut["id"]), "revision": aut["revision"]} if aut else {}),
                            revision,
                            body.valid_until,
                            estado,
                            motivo,
                            body.purpose,
                            body.purpose_ref,
                        ),
                    ).fetchone()
            except errors.UniqueViolation:
                # Misma clave para otro interlocutor: no compartió lock, no es la misma petición.
                raise ErrorDominio("idempotencia_conflicto", "Clave ya usada por otra petición") from None
            if decision is not None:
                conn.execute(
                    """INSERT INTO calendario_decision(id,cuenta_id,interlocutor,envio_id,campana_id,clase,
                    decision,motivo,retry_after,en) VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s)""",
                    (
                        nuevo_id(),
                        cuenta["id"],
                        interlocutor,
                        envio_id,
                        body.campaign_id,
                        calendario.clase(body.origin),
                        decision.decision,
                        decision.motivo,
                        decision.retry_after,
                        t,
                    ),
                )
            if medio_id and estado == "PENDIENTE":
                # Solo se guarda la imagen de lo que va a salir; en SOMBRA o rechazado no queda copia.
                conn.execute(
                    """INSERT INTO medio_saliente(id,ambito,conversacion_id,envio_id,tipo,mime,contenido,
                    sha256,expires_at) VALUES(%s,%s,%s,%s,'cabecera_plantilla',%s,%s,%s,%s)""",
                    (
                        medio_id,
                        ambito,
                        c["id"],
                        envio_id,
                        cabecera.mime,
                        cabecera.datos(),
                        cabecera.sha256,
                        max(body.valid_until, ahora()) + VIGENCIA_CABECERA,
                    ),
                )
            auditar(
                conn,
                c,
                "servicio:" + str(principal["id"]),
                "envio:crm" + (":sombra" if modo else ""),
                {
                    "envio_id": str(envio_id),
                    "request_id": str(body.request_id),
                    "correlation_id": str(body.correlation_id),
                    "origen": body.origin,
                    "estado": estado,
                    # En SOMBRA se registra qué habría decidido la política para comparar con el legado.
                    "decision_politica": razon or "despacharia",
                    "referencias_crm": {
                        "conversation_id": str(body.conversation_id),
                        "message_id": str(body.subject_ref.message_id),
                        "provider_message_id": body.subject_ref.provider_message_id,
                        "authorization_ref": body.authorization_ref.model_dump(mode="json"),
                        "expected_revision": body.expected_revision,
                    },
                },
            )
            return resultado(row, decision.retry_after if decision else None), True

    @staticmethod
    def _conversacion(conn, cuenta, interlocutor):
        conn.execute(
            """INSERT INTO identidad_canal(id,ambito,cuenta_id,interlocutor)
            VALUES(%s,%s,%s,%s) ON CONFLICT(ambito,cuenta_id,interlocutor) DO NOTHING""",
            (nuevo_id(), cuenta["ambito"], cuenta["id"], interlocutor),
        )
        identidad = conn.execute(
            "SELECT * FROM identidad_canal WHERE ambito=%s AND cuenta_id=%s AND interlocutor=%s",
            (cuenta["ambito"], cuenta["id"], interlocutor),
        ).fetchone()
        conn.execute(
            """INSERT INTO conversacion(id,ambito,cuenta_id,identidad_id) VALUES(%s,%s,%s,%s)
            ON CONFLICT(ambito,cuenta_id,identidad_id) DO NOTHING""",
            (nuevo_id(), cuenta["ambito"], cuenta["id"], identidad["id"]),
        )
        return conn.execute(
            """SELECT c.*,i.interlocutor FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
            WHERE c.identidad_id=%s FOR UPDATE OF c""",
            (identidad["id"],),
        ).fetchone()

    @staticmethod
    def _autorizacion(conn, principal, cuenta, c, body, modo):
        """CAMPANA exige consentimiento local vigente; servicio/trámite los acredita la credencial del CRM."""
        finalidad = FINALIDADES[body.origin]
        if finalidad == "CAMPANA":
            aut = conn.execute(
                """SELECT * FROM autorizacion_envio WHERE ambito=%s AND cuenta_id=%s AND interlocutor=%s
                AND finalidad='CAMPANA' AND estado='VIGENTE' AND valid_until>now()
                ORDER BY created_at DESC LIMIT 1 FOR SHARE""",
                (cuenta["ambito"], cuenta["id"], c["interlocutor"]),
            ).fetchone()
            return aut, None if aut else "sin_consentimiento_campana"
        if body.origin == "MANUAL":
            # El envío manual exige un operador responsable de la bandeja; el CRM no lo acredita.
            return None, "operador_no_responsable"
        evidencia = {
            "texto": "Solicitud acreditada por la credencial de servicio del CRM",
            "version": "crm-envios-v1",
            "origen": "CRM",
            "request_id": str(body.request_id),
            "credencial_id": str(principal["id"]),
            "referencia_crm": body.authorization_ref.model_dump(mode="json"),
            "modo": modo or "NUEVO",
        }
        return (
            conn.execute(
                """INSERT INTO autorizacion_envio(id,ambito,cuenta_id,interlocutor,finalidad,evidencia,
                valid_until)
                VALUES(%s,%s,%s,%s,%s,%s,%s) RETURNING *""",
                (
                    nuevo_id(),
                    cuenta["ambito"],
                    cuenta["id"],
                    c["interlocutor"],
                    finalidad,
                    Jsonb(evidencia),
                    max(body.valid_until, ahora()),
                ),
            ).fetchone(),
            None,
        )
