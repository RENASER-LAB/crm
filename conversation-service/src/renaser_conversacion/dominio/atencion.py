"""Toma humana durable, con el mismo orden de locks que la entrada y el despachador."""

from datetime import timedelta

from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.contratos import AutorizacionRef, EstadoAtencion, sujeto_de
from renaser_conversacion.dominio.envio_dudoso import ESPERA, LIBERADO, frena
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, digest, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.pases import pases
from renaser_conversacion.infraestructura.postgres import bloquear_sujeto

# Por qué se responde a mano. `SOLICITADA`: la ventana está abierta o la persona pidió hablar con alguien.
# `CONTINUADA` (spec 052): pasaron las 24 h y el equipo retoma, con una plantilla de servicio, la consulta de
# quien ya escribió. Se guarda distinto para que la evidencia no diga que la persona lo pidió.
SOLICITADA = "atencion_humana_solicitada"
CONTINUADA = "continuacion_de_consulta"
PROPOSITOS = (SOLICITADA, CONTINUADA)


def cargar_conversacion(conn, principal, conversation_id, scope, *, bloquear=False):
    c = conn.execute(
        """SELECT c.*,i.interlocutor FROM conversacion c
        JOIN identidad_canal i ON i.id=c.identidad_id WHERE c.id=%s""",
        (conversation_id,),
    ).fetchone()
    if not c:
        raise ErrorDominio("conversacion_no_disponible", "Conversación no disponible", 404)
    Autenticacion.vigente(conn, principal, scope, c["cuenta_id"], c["ambito"])
    if bloquear:
        bloquear_sujeto(conn, c["ambito"], c["interlocutor"])
        conn.execute("SELECT 1 FROM cuenta_canal WHERE id=%s FOR UPDATE", (c["cuenta_id"],))
        c = conn.execute(
            """SELECT c.*,i.interlocutor FROM conversacion c
            JOIN identidad_canal i ON i.id=c.identidad_id WHERE c.id=%s FOR UPDATE OF c""",
            (conversation_id,),
        ).fetchone()
    return c


def inicio_ventana_humana(c):
    """La fecha del último mensaje real de la persona (en vivo o importado), o None si nunca escribió."""
    fechas = [f for f in (c["ultima_entrada"], c.get("ultima_persona")) if f]
    return max(fechas) if fechas else None


def ventana_humana(c):
    """Hasta cuándo la persona deja que el EQUIPO le responda a mano: 24 h desde su último mensaje real,
    en vivo o importado de Meta (`ultima_persona`). Es solo para la Bandeja: el bot sigue usando
    `ultima_entrada`, que lo importado nunca mueve, así que el bot nunca escribe por uno importado."""
    inicio = inicio_ventana_humana(c)
    return inicio + timedelta(hours=24) if inicio else None


def sujeto(conn, c):
    # Acredita a quién se responde a mano: el último mensaje de la persona, también el importado (su fecha es
    # la real de Meta). Ningún turno del bot lee esta consulta.
    m = conn.execute(
        """SELECT * FROM mensaje WHERE conversacion_id=%s AND direccion='ENTRANTE'
        ORDER BY secuencia DESC LIMIT 1""",
        (c["id"],),
    ).fetchone()
    if not m:
        return None
    proveedor = conn.execute("SELECT proveedor FROM cuenta_canal WHERE id=%s", (c["cuenta_id"],)).fetchone()
    return sujeto_de(
        proveedor["proveedor"],
        account_id=c["cuenta_id"],
        conversation_id=c["id"],
        interlocutor=c["interlocutor"],
        message_id=m["id"],
        provider_message_id=m["provider_message_id"],
        occurred_at=m["occurred_at"],
        evidence_hash=m["payload_hash"],
    )


def _es_whatsapp(conn, c):
    """Las plantillas solo existen en WhatsApp: en una red, pasadas las 24 h no hay nada que autorizar."""
    fila = conn.execute("SELECT proveedor FROM cuenta_canal WHERE id=%s", (c["cuenta_id"],)).fetchone()
    return fila["proveedor"] == "whatsapp"


def _vigencia_solicitada(conn, c, operador_id):
    """Hasta cuándo vale, con la ventana de 24 h cerrada, la petición de la persona de hablar con alguien.

    La conversación esperaba a una persona (PENDIENTE_HUMANO) o ya la tenía este mismo responsable y llegó a
    TOMADA desde PENDIENTE_HUMANO. Vale 24 h desde esa toma; refrescarla no la alarga. None si no lo pidió.
    """
    if c["atencion"] == "PENDIENTE_HUMANO":
        return ahora() + timedelta(hours=24)
    if c["atencion"] != "TOMADA" or c["operador_id"] != operador_id:
        return None
    toma = conn.execute(
        """SELECT created_at,datos->>'anterior' AS anterior FROM auditoria
        WHERE ambito=%s AND entidad=%s AND accion='atencion:tomar'
        AND datos->>'estado'='TOMADA' AND datos->>'anterior'<>'TOMADA'
        ORDER BY created_at DESC LIMIT 1""",
        (c["ambito"], str(c["id"])),
    ).fetchone()
    if not toma or toma["anterior"] != "PENDIENTE_HUMANO":
        return None
    vigencia = toma["created_at"] + timedelta(hours=24)
    return vigencia if vigencia > ahora() else None


def auditar(conn, c, actor, accion, datos):
    conn.execute(
        "INSERT INTO auditoria(id,ambito,actor,accion,entidad,datos) VALUES(%s,%s,%s,%s,%s,%s)",
        (nuevo_id(), c["ambito"], str(actor), accion, str(c["id"]), Jsonb(datos)),
    )


class Atencion:
    def __init__(self, almacen):
        self.almacen = almacen

    def comando(self, principal, conversation_id, body, clave):
        if not clave or len(clave) > 256:
            raise ErrorDominio("clave_invalida", "Clave de idempotencia requerida", 422)
        with self.almacen.conexion() as conn:
            c = cargar_conversacion(conn, principal, conversation_id, "chat:assign", bloquear=True)
            operador_id = body.operador_id or principal["id"]
            if principal.get("_servicio"):
                if body.operador_id is None:
                    raise ErrorDominio("responsable_requerido", "El servicio debe indicar responsable", 422)
                Autenticacion.vigente(conn, {"id": operador_id}, "chat:assign", c["cuenta_id"], c["ambito"])
            elif operador_id != principal["id"]:
                raise ErrorDominio("responsable_ajeno", "No puede actuar como otro operador", 403)
            huella = digest({"conversation_id": str(conversation_id), "body": body.model_dump(mode="json")})
            nuevo = conn.execute(
                """INSERT INTO comando_atencion(id,ambito,cuenta_id,conversacion_id,actor,clave,payload_hash)
                VALUES(%s,%s,%s,%s,%s,%s,%s) ON CONFLICT(ambito,clave) DO NOTHING RETURNING id""",
                (nuevo_id(), c["ambito"], c["cuenta_id"], c["id"], principal["id"], clave, huella),
            ).fetchone()
            if not nuevo:
                previo = conn.execute(
                    "SELECT * FROM comando_atencion WHERE ambito=%s AND clave=%s", (c["ambito"], clave)
                ).fetchone()
                if previo["payload_hash"] != huella or previo["actor"] != principal["id"]:
                    raise ErrorDominio("idempotencia_conflicto", "Clave ya usada por otra petición")
                return EstadoAtencion.model_validate(previo["resultado"])
            if c["revision"] != body.expected_revision:
                raise ErrorDominio("revision_obsoleta", "La conversación cambió; actualice la bandeja")
            if c["operador_id"] is not None and c["operador_id"] != operador_id:
                raise ErrorDominio("responsable_ajeno", "Otro operador tiene esta conversación")
            en_vuelo = conn.execute(
                f"SELECT 1 FROM envio WHERE conversacion_id=%s AND {frena()} LIMIT 1", (c["id"],)
            ).fetchone()
            en_vuelo = (
                en_vuelo
                or conn.execute(
                    """SELECT 1 FROM solicitud_negocio WHERE conversacion_id=%s
                AND estado='PENDIENTE' AND worker_token IS NOT NULL AND lease_until>now() LIMIT 1""",
                    (c["id"],),
                ).fetchone()
            )
            if body.action == "TOMAR":
                # Refrescar la propia toma no cancela mensajes manuales ya aceptados en la cola.
                estado = (
                    "TOMADA" if c["atencion"] == "TOMADA" else ("PENDIENTE_HUMANO" if en_vuelo else "TOMADA")
                )
            else:
                # Devolver un chat que el dueño atendió desde su celular (spec 025) no necesita responsable:
                # nadie lo había tomado en la consola, solo calla el bot por el eco.
                desde_celular = (
                    body.action == "DEVOLVER"
                    and c["atencion"] == "AUTOMATICA"
                    and c["operador_id"] is None
                    and c["celular_hasta"] is not None
                )
                if c["operador_id"] != operador_id and not desde_celular:
                    raise ErrorDominio("responsable_requerido", "Primero tome la conversación")
                if en_vuelo:
                    raise ErrorDominio("despacho_pendiente", "Debe conciliar el envío en curso")
                estado = "AUTOMATICA" if body.action == "DEVOLVER" else "CERRADA"
            responsable = None if estado == "AUTOMATICA" else operador_id
            if body.action == "TOMAR" and c["atencion"] == "TOMADA":
                actualizado = c
            else:
                conn.execute(
                    """UPDATE envio SET estado='RECHAZADO',motivo='atencion_humana',revision=revision+1
                    WHERE conversacion_id=%s AND estado='PENDIENTE'""",
                    (c["id"],),
                )
                actualizado = conn.execute(
                    """UPDATE conversacion SET atencion=%s,operador_id=%s,revision=revision+1,
                    worker_token=NULL,lease_until=NULL,procesada_hasta=ultima_entrada_secuencia,
                    celular_hasta=CASE WHEN %s THEN NULL ELSE celular_hasta END
                    WHERE id=%s RETURNING *""",
                    (estado, responsable, body.action == "DEVOLVER", c["id"]),
                ).fetchone()
            if estado == "TOMADA":
                pases().atender(conn, c, operador_id)
            elif estado != "PENDIENTE_HUMANO":
                pases().cerrar(conn, c, str(operador_id))
            ventana = ventana_humana(c)
            result = EstadoAtencion(
                conversation_id=c["id"],
                state=estado,
                revision=actualizado["revision"],
                operador_id=responsable,
                window_until=ventana,
            )
            vigencia, solo_plantilla, proposito = None, False, SOLICITADA
            if estado == "TOMADA" and ventana and ventana > ahora():
                vigencia = ventana
            elif estado == "TOMADA":
                # Ventana cerrada (spec 011, R3): solo plantillas aprobadas de servicio (la política rechaza
                # el texto libre y las campañas, y la baja se comprueba al enviar). Si la persona no lo pidió,
                # el equipo puede continuar la consulta de quien ya escribió (spec 052): sin ningún mensaje
                # suyo no hay sujeto y no se autoriza nada.
                vigencia, solo_plantilla = _vigencia_solicitada(conn, c, operador_id), True
                if not vigencia and _es_whatsapp(conn, c):
                    vigencia, proposito = ahora() + timedelta(hours=24), CONTINUADA
            acreditado = sujeto(conn, c) if vigencia else None
            if acreditado:
                grant_id = nuevo_id()
                evidencia = {
                    "message_id": str(acreditado.message_id),
                    "origen": "WHATSAPP",
                    "proposito": proposito,
                }
                if solo_plantilla:
                    evidencia["solo_plantilla"] = True
                conn.execute(
                    """INSERT INTO autorizacion_envio(id,ambito,cuenta_id,interlocutor,finalidad,
                    evidencia,valid_until) VALUES(%s,%s,%s,%s,'SERVICIO',%s,%s)""",
                    (grant_id, c["ambito"], c["cuenta_id"], c["interlocutor"], Jsonb(evidencia), vigencia),
                )
                result.subject_ref = acreditado
                result.authorization_ref = AutorizacionRef(id=grant_id, revision=1)
            auditar(
                conn,
                c,
                principal["id"],
                "atencion:" + body.action.lower(),
                {
                    "anterior": c["atencion"],
                    "estado": estado,
                    "revision": result.revision,
                    "operador_id": str(responsable) if responsable else None,
                },
            )
            conn.execute(
                "UPDATE comando_atencion SET resultado=%s,revision=revision+1 WHERE id=%s",
                (Jsonb(result.model_dump(mode="json")), nuevo["id"]),
            )
            return result

    def seguir_sin_esperar(self, actor, conversation_id, mensaje_id, operador_id):
        """Deja de esperar la confirmación de un envío del equipo. No manda ni repite nada: libera la cola del
        chat. Repetirlo, o pedirlo cuando ya llegó la confirmación, no cambia nada. Devuelve el envío."""
        with self.almacen.conexion() as conn:
            c = cargar_conversacion(conn, actor, conversation_id, "chat:send", bloquear=True)
            responsable = operador_id or actor["id"]
            if actor.get("_servicio"):
                if operador_id is None:
                    raise ErrorDominio("responsable_requerido", "El servicio debe indicar responsable", 422)
                Autenticacion.vigente(conn, {"id": operador_id}, "chat:send", c["cuenta_id"], c["ambito"])
            elif responsable != actor["id"]:
                raise ErrorDominio("responsable_ajeno", "No puede actuar como otro operador", 403)
            if c["operador_id"] is None:
                raise ErrorDominio("operador_no_responsable", "Primero tome la conversación", 403)
            if c["operador_id"] != responsable:
                raise ErrorDominio("responsable_ajeno", "Otro operador tiene esta conversación", 403)
            envio = conn.execute(
                "SELECT * FROM envio WHERE mensaje_id=%s AND conversacion_id=%s FOR UPDATE",
                (mensaje_id, c["id"]),
            ).fetchone()
            if not envio:
                raise ErrorDominio("envio_no_disponible", "Envío no disponible", 404)
            if envio["origen"] != "MANUAL":
                raise ErrorDominio("envio_no_manual", "Solo se puede con lo que mandó el equipo")
            if envio["estado"] != "INCIERTO" or envio["motivo"] == LIBERADO:
                if envio["estado"] in ("PENDIENTE", "DESPACHANDO"):
                    raise ErrorDominio("envio_reciente", "Todavía está saliendo; espere un momento")
                return envio
            desde = envio["lease_until"] or envio["created_at"]
            if ahora() - desde < ESPERA:
                raise ErrorDominio("envio_reciente", "Todavía puede llegar la confirmación; espere")
            liberado = conn.execute(
                "UPDATE envio SET motivo=%s,lease_until=now(),revision=revision+1 WHERE id=%s RETURNING *",
                (LIBERADO, envio["id"]),
            ).fetchone()
            auditar(
                conn,
                c,
                actor["id"],
                "mensaje:seguir_sin_esperar",
                {
                    "envio_id": str(envio["id"]),
                    "message_id": str(mensaje_id),
                    "operador_id": str(responsable),
                    "motivo_anterior": envio["motivo"],
                    "dudoso_desde": desde.isoformat(),
                },
            )
            return liberado
