"""Almacén de los ofrecimientos de la landing (spec 026): `oferta_interes` e `interes_respuesta`.

Solo SQL. Cada función recibe la conexión de quien la llama: el ingreso, el caso de uso de `POST
/v1/interes` y el turno comparten transacciones distintas y ninguna se abre aquí.
"""

from datetime import datetime

from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.interes import Estado
from renaser_conversacion.dominio.modelos import ahora, nuevo_id
from renaser_conversacion.dominio.vinculo_red import suprimida

RECIENTE_DIAS = 7


def por_mensaje(conn, ambito: str, interes_mensaje_id) -> dict | None:
    return conn.execute(
        "SELECT * FROM oferta_interes WHERE ambito=%s AND interes_mensaje_id=%s FOR UPDATE",
        (ambito, interes_mensaje_id),
    ).fetchone()


def crear(
    conn, cuenta: dict, interlocutor: str, interes_mensaje_id, huella: str, nombre: str, eventos
) -> dict:
    return conn.execute(
        """INSERT INTO oferta_interes(id,ambito,cuenta_id,interlocutor,interes_mensaje_id,payload_hash,nombre,
        eventos) VALUES(%s,%s,%s,%s,%s,%s,%s,%s) RETURNING *""",
        (
            nuevo_id(),
            cuenta["ambito"],
            cuenta["id"],
            interlocutor,
            interes_mensaje_id,
            huella,
            nombre,
            Jsonb(eventos),
        ),
    ).fetchone()


def de_la_persona(conn, oferta_id, cuenta_id, interlocutor: str, bloquear: bool = False) -> dict | None:
    """La oferta que salió (plantilla o mensaje) a ESTA persona por ESTE número; ninguna otra."""
    return conn.execute(
        "SELECT * FROM oferta_interes WHERE id=%s AND cuenta_id=%s AND interlocutor=%s "  # noqa: S608
        "AND resultado IN ('PLANTILLA','MENSAJE')" + (" FOR UPDATE" if bloquear else ""),
        (oferta_id, cuenta_id, interlocutor),
    ).fetchone()


def reciente_de_la_conversacion(conn, conversacion_id) -> dict | None:
    """La última oferta enviada o respondida que sí le llegó, de los últimos días: contexto para el texto
    libre."""
    return conn.execute(
        f"""SELECT * FROM oferta_interes WHERE conversacion_id=%s AND estado IN ('ENVIADA','SI')
        AND resultado IN ('PLANTILLA','MENSAJE') AND created_at>now()-interval '{RECIENTE_DIAS} days'
        ORDER BY created_at DESC LIMIT 1""",  # noqa: S608
        (conversacion_id,),
    ).fetchone()


def ultima_entrada_de(conn, cuenta: dict, interlocutor: str) -> dict | None:
    """El último mensaje ENTRANTE de esta persona en ESTA cuenta (`id` y `occurred_at`); None si nunca
    escribió al número."""
    return conn.execute(
        """SELECT m.id,m.occurred_at FROM mensaje m JOIN conversacion c ON c.id=m.conversacion_id
        JOIN identidad_canal i ON i.id=c.identidad_id
        WHERE m.cuenta_id=%s AND c.cuenta_id=%s AND i.interlocutor=%s AND m.direccion='ENTRANTE'
        ORDER BY m.occurred_at DESC, m.secuencia DESC LIMIT 1""",
        (cuenta["id"], cuenta["id"], interlocutor),
    ).fetchone()


def estado_de(conn, cuenta: dict, interlocutor: str, t: datetime) -> tuple[Estado, dict | None]:
    """Lo que la decisión necesita saber, y la conversación si existe."""
    convo = conn.execute(
        """SELECT c.* FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
        WHERE c.cuenta_id=%s AND i.interlocutor=%s""",
        (cuenta["id"], interlocutor),
    ).fetchone()
    abierto = bool(
        convo
        and conn.execute(
            "SELECT 1 FROM recorrido WHERE conversacion_id=%s AND abierto LIMIT 1", (convo["id"],)
        ).fetchone()
    )
    return (
        Estado(
            suprimida=suprimida(conn, cuenta["ambito"], interlocutor),
            numero_activo=cuenta["estado"] == "ACTIVO",
            ultima_entrada=convo["ultima_entrada"] if convo else None,
            atencion=convo["atencion"] if convo else None,
            recorrido_abierto=abierto,
            celular_hasta=convo["celular_hasta"] if convo else None,
        ),
        convo,
    )


def preparar_envio(conn, oferta_id, conversacion_id, solicitud_id) -> None:
    conn.execute(
        """UPDATE oferta_interes SET conversacion_id=%s,solicitud_id=%s,resultado=NULL,motivo=NULL,
        envio_id=NULL,reintentar_desde=NULL,estado='PENDIENTE',revision=revision+1 WHERE id=%s""",
        (conversacion_id, solicitud_id, oferta_id),
    )


def cerrar(conn, oferta_id, resultado: str, motivo, envio_id=None, retry_after=None) -> None:
    conn.execute(
        """UPDATE oferta_interes SET resultado=%s,motivo=%s,envio_id=%s,reintentar_desde=%s,
        estado='NO_ENVIADA',revision=revision+1 WHERE id=%s""",
        (resultado, motivo, envio_id, retry_after, oferta_id),
    )


def marcar_enviada(conn, oferta_id, resultado: str, envio_id) -> None:
    # Si la persona ya respondió mientras tanto, su respuesta manda: no se pisa con «enviada».
    conn.execute(
        """UPDATE oferta_interes SET resultado=%s,envio_id=%s,
        estado=CASE WHEN estado='PENDIENTE' THEN 'ENVIADA' ELSE estado END,revision=revision+1 WHERE id=%s""",
        (resultado, envio_id, oferta_id),
    )


def autorizacion_vigente(conn, cuenta: dict, interlocutor: str) -> dict | None:
    return conn.execute(
        """SELECT * FROM autorizacion_envio WHERE ambito=%s AND cuenta_id=%s AND interlocutor=%s
        AND finalidad='CAMPANA' AND estado='VIGENTE' AND valid_until>now()
        ORDER BY created_at DESC LIMIT 1""",
        (cuenta["ambito"], cuenta["id"], interlocutor),
    ).fetchone()


def crear_autorizacion(conn, cuenta: dict, interlocutor: str, evidencia: dict, vence: datetime) -> dict:
    return conn.execute(
        """INSERT INTO autorizacion_envio(id,ambito,cuenta_id,interlocutor,finalidad,evidencia,valid_until)
        VALUES(%s,%s,%s,%s,'CAMPANA',%s,%s) RETURNING *""",
        (nuevo_id(), cuenta["ambito"], cuenta["id"], interlocutor, Jsonb(evidencia), vence),
    ).fetchone()


def guardar_respuesta(
    conn, cuenta: dict, oferta: dict, convo_id, mensaje_id, respuesta: str, evento_id
) -> tuple | None:
    """Inserta la respuesta (idempotente por mensaje). Devuelve `(event_id, secuencia)` del sobre, o None
    si el mensaje ya estaba registrado."""
    event_id = nuevo_id()
    nueva = conn.execute(
        """INSERT INTO interes_respuesta(id,ambito,oferta_id,conversacion_id,mensaje_id,interes_mensaje_id,
        respuesta,evento_id,event_id) VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s)
        ON CONFLICT(mensaje_id) DO NOTHING RETURNING id""",
        (
            nuevo_id(),
            cuenta["ambito"],
            oferta["id"],
            convo_id,
            mensaje_id,
            oferta["interes_mensaje_id"],
            respuesta,
            evento_id,
            event_id,
        ),
    ).fetchone()
    if not nueva:
        return None
    conn.execute(
        "UPDATE oferta_interes SET estado=%s,conversacion_id=%s,revision=revision+1 WHERE id=%s",
        (respuesta, convo_id, oferta["id"]),
    )
    n = conn.execute(
        "SELECT count(*) AS n FROM interes_respuesta WHERE oferta_id=%s", (oferta["id"],)
    ).fetchone()
    return event_id, n["n"], ahora()
