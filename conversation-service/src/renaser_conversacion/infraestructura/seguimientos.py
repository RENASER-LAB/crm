"""Almacén de las tareas de seguimiento (`tarea_seguimiento`, `comando_seguimiento`).

Solo SQL. Cada función recibe la conexión de quien la llama: la transacción la abre y la cierra
`dominio/seguimiento.py`, que conserva las reglas (transiciones, idempotencia, permisos).
"""

from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.modelos import nuevo_id


def comando_por_clave(conn, ambito: str, clave: str) -> dict | None:
    return conn.execute(
        "SELECT * FROM comando_seguimiento WHERE ambito=%s AND clave=%s", (ambito, clave)
    ).fetchone()


def registrar_comando(
    conn, ambito: str, tarea_id, actor: str, clave: str, huella: str, resultado: dict
) -> dict | None:
    """`None` si la clave ya la tenía otro comando."""
    return conn.execute(
        """INSERT INTO comando_seguimiento(id,ambito,tarea_id,actor,clave,payload_hash,resultado)
            VALUES(%s,%s,%s,%s,%s,%s,%s) ON CONFLICT(ambito,clave) DO NOTHING RETURNING id""",
        (nuevo_id(), ambito, tarea_id, actor, clave, huella, Jsonb(resultado)),
    ).fetchone()


def tarea_por_operacion(conn, ambito: str, source_operation_id) -> dict | None:
    return conn.execute(
        "SELECT * FROM tarea_seguimiento WHERE ambito=%s AND source_operation_id=%s",
        (ambito, source_operation_id),
    ).fetchone()


def persona_suprimida(conn, ambito: str, interlocutor: str) -> bool:
    return (
        conn.execute(
            "SELECT 1 FROM supresion WHERE ambito=%s AND interlocutor=%s", (ambito, interlocutor)
        ).fetchone()
        is not None
    )


def insertar_tarea(
    conn,
    ambito: str,
    conversacion_id,
    source_operation_id,
    responsable,
    vencimiento,
    estado: str,
    evidencia: dict,
    huella: str,
    actor: str,
) -> dict | None:
    """`None` si otra petición ya creó la tarea de esa operación origen."""
    return conn.execute(
        """INSERT INTO tarea_seguimiento(id,ambito,conversacion_id,contacto_crm,
                    source_operation_id,responsable,vencimiento,estado,evidencia,payload_hash,actor)
                    VALUES(%s,%s,%s,NULL,%s,%s,%s,%s,%s,%s,%s)
                    ON CONFLICT(ambito,source_operation_id) DO NOTHING RETURNING *""",
        (
            nuevo_id(),
            ambito,
            conversacion_id,
            source_operation_id,
            responsable,
            vencimiento,
            estado,
            Jsonb(evidencia),
            huella,
            actor,
        ),
    ).fetchone()


def tarea_por_id(conn, tarea_id, bloquear: bool = False) -> dict | None:
    return conn.execute(
        "SELECT * FROM tarea_seguimiento WHERE id=%s" + (" FOR UPDATE" if bloquear else ""), (tarea_id,)
    ).fetchone()


def actualizar_tarea(conn, tarea_id, estado: str, responsable, vencimiento) -> dict:
    """Sube `revision` de la tarea."""
    return conn.execute(
        """UPDATE tarea_seguimiento SET estado=%s,responsable=%s,vencimiento=%s,revision=revision+1
                WHERE id=%s RETURNING *""",
        (estado, responsable, vencimiento, tarea_id),
    ).fetchone()


def cuenta(conn, cuenta_id) -> dict | None:
    return conn.execute("SELECT * FROM cuenta_canal WHERE id=%s", (cuenta_id,)).fetchone()


def pagina(
    conn, cuenta_id, ambito: str, conversacion_id, abiertos: bool, anterior, limite: int
) -> list[dict]:
    """Hasta `limite` tareas de la cuenta por (vencimiento, id), desde `anterior` = (vence, id) si hay."""
    return conn.execute(
        """SELECT t.* FROM tarea_seguimiento t JOIN conversacion c ON c.id=t.conversacion_id
                WHERE c.cuenta_id=%s AND t.ambito=%s
                AND (%s::uuid IS NULL OR t.conversacion_id=%s::uuid)
                AND (NOT %s OR t.estado IN ('PENDIENTE','ASIGNADA'))
                AND (%s::timestamptz IS NULL OR (t.vencimiento,t.id)>(%s::timestamptz,%s::uuid))
                ORDER BY t.vencimiento,t.id LIMIT %s""",
        (
            cuenta_id,
            ambito,
            conversacion_id,
            conversacion_id,
            abiertos,
            anterior and anterior[0],
            anterior and anterior[0],
            anterior and anterior[1],
            limite,
        ),
    ).fetchall()
