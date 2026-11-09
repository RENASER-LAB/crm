"""Almacén del conocimiento publicado (`publicacion`, `evento_recibido`, `recorrido_version`, `auditoria`).

Solo SQL. Cada función recibe la conexión de quien la llama: la transacción la abre y la cierra
`dominio/publicaciones.py`, que conserva las reglas (revisiones, conflictos, idempotencia).
"""

from uuid import UUID

from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.modelos import nuevo_id


def credencial_servicio_vigente(conn, credencial_id) -> dict | None:
    return conn.execute(
        """SELECT id,ambito,scopes FROM credencial_servicio
            WHERE id=%s AND NOT revocada AND expires_at>now() FOR SHARE""",
        (credencial_id,),
    ).fetchone()


def operador_activo(conn, operador_id) -> dict | None:
    return conn.execute(
        "SELECT id,ambito,login,scopes FROM operador WHERE id=%s AND activo FOR SHARE",
        (operador_id,),
    ).fetchone()


def sesion_vigente(conn, token_hash, operador_id) -> bool:
    return (
        conn.execute(
            """SELECT 1 FROM sesion WHERE token_hash=%s AND operador_id=%s
                AND NOT revocada AND expires_at>now() FOR SHARE""",
            (token_hash, operador_id),
        ).fetchone()
        is not None
    )


def bloquear_entidad(conn, clave: str) -> None:
    conn.execute("SELECT pg_advisory_xact_lock(hashtextextended(%s,0))", (clave,))


def evento_previo(conn, ambito: str, event_id) -> dict | None:
    return conn.execute(
        "SELECT * FROM evento_recibido WHERE ambito=%s AND event_id=%s", (ambito, event_id)
    ).fetchone()


def registrar_evento(
    conn, ambito: str, event_id, tipo: str, origen: str, actor: str, huella: str, resultado: dict
) -> None:
    """Puede lanzar `UniqueViolation`: quien llama decide qué significa."""
    conn.execute(
        """INSERT INTO evento_recibido(id,ambito,event_id,tipo,origen,actor,
                        envelope_hash,resultado) VALUES(%s,%s,%s,%s,%s,%s,%s,%s)""",
        (nuevo_id(), ambito, event_id, tipo, origen, actor, huella, Jsonb(resultado)),
    )


def auditar(conn, ambito: str, actor: str, accion: str, entidad: str, datos: dict) -> None:
    conn.execute(
        "INSERT INTO auditoria(id,ambito,actor,accion,entidad,datos) VALUES(%s,%s,%s,%s,%s,%s)",
        (nuevo_id(), ambito, actor, accion, entidad, Jsonb(datos)),
    )


def revisiones(conn, ambito: str, fuente: str, entidad_externa: str) -> list[dict]:
    """Las revisiones de la entidad, de la más nueva a la más vieja."""
    return conn.execute(
        """SELECT revision,retirada,entidad_id,contenido_hash FROM publicacion
            WHERE ambito=%s AND fuente=%s AND entidad_externa=%s ORDER BY revision DESC""",
        (ambito, fuente, entidad_externa),
    ).fetchall()


def insertar(
    conn,
    ambito: str,
    fuente: str,
    entidad_externa: str,
    revision: int,
    contenido: dict,
    published_at,
    valid_until,
    retirada: bool,
    approved_by,
    event_id,
    entidad_id,
    actor: str,
    contenido_hash: str,
) -> None:
    conn.execute(
        """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,contenido,published_at,
            valid_until,retirada,approved_by,event_id,entidad_id,actor,contenido_hash)
            VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s)""",
        (
            nuevo_id(),
            ambito,
            fuente,
            entidad_externa,
            revision,
            Jsonb(contenido),
            published_at,
            valid_until,
            retirada,
            approved_by,
            event_id,
            entidad_id,
            actor,
            contenido_hash,
        ),
    )


def huella_de_version(conn, campana_id: UUID, version: int) -> dict | None:
    return conn.execute(
        "SELECT huella FROM recorrido_version WHERE campana_id=%s AND version=%s", (campana_id, version)
    ).fetchone()


def desmarcar_vigentes(conn, campana_id: UUID) -> None:
    conn.execute("UPDATE recorrido_version SET vigente=false WHERE campana_id=%s AND vigente", (campana_id,))


def desmarcar_otras_vigentes(conn, campana_id: UUID, version: int) -> None:
    conn.execute(
        "UPDATE recorrido_version SET vigente=false WHERE campana_id=%s AND vigente AND version<>%s",
        (campana_id, version),
    )


def guardar_version(
    conn,
    campana_id: UUID,
    version: int,
    ambito: str,
    codigo: str,
    tipo: str,
    huella: str,
    definicion: dict,
) -> None:
    conn.execute(
        """INSERT INTO recorrido_version(campana_id,version,ambito,codigo,tipo,huella,definicion,vigente)
            VALUES(%s,%s,%s,%s,%s,%s,%s,true)
            ON CONFLICT(campana_id,version) DO UPDATE SET vigente=true""",
        (campana_id, version, ambito, codigo, tipo, huella, Jsonb(definicion)),
    )
