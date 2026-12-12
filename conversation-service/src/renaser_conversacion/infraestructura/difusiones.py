"""Almacén de los envíos de una difusión con plantilla (spec 046): `difusion_envio`.

Solo SQL. Cada función recibe la conexión de quien la llama: el caso de uso de `POST /v1/difusion` decide en
una transacción y guarda el resultado en otra, y ninguna se abre aquí.
"""

from psycopg.types.json import Jsonb


def por_clave(conn, ambito: str, difusion_envio_id) -> dict | None:
    return conn.execute(
        "SELECT * FROM difusion_envio WHERE ambito=%s AND id=%s FOR UPDATE", (ambito, difusion_envio_id)
    ).fetchone()


def crear(
    conn, cuenta: dict, interlocutor: str, difusion_envio_id, huella: str, nombre: str | None = None
) -> dict:
    return conn.execute(
        """INSERT INTO difusion_envio(id,ambito,cuenta_id,interlocutor,payload_hash,nombre)
        VALUES(%s,%s,%s,%s,%s,%s) RETURNING *""",
        (difusion_envio_id, cuenta["ambito"], cuenta["id"], interlocutor, huella, nombre),
    ).fetchone()


def preparar_envio(conn, difusion_envio_id, solicitud_id) -> None:
    """Un intento nuevo (o su reintento): borra lo anterior y anota la solicitud que va a salir."""
    conn.execute(
        """UPDATE difusion_envio SET solicitud_id=%s,resultado=NULL,motivo=NULL,envio_id=NULL,
        reintentar_desde=NULL WHERE id=%s""",
        (solicitud_id, difusion_envio_id),
    )


def cerrar(conn, difusion_envio_id, resultado: str, motivo, envio_id=None, retry_after=None) -> None:
    conn.execute(
        "UPDATE difusion_envio SET resultado=%s,motivo=%s,envio_id=%s,reintentar_desde=%s WHERE id=%s",
        (resultado, motivo, envio_id, retry_after, difusion_envio_id),
    )


def guardar_evidencia(conn, difusion_envio_id, evidencia: dict) -> None:
    conn.execute("UPDATE difusion_envio SET evidencia=%s WHERE id=%s", (Jsonb(evidencia), difusion_envio_id))


def finalidad_de_plantilla(conn, cuenta: dict, nombre: str, idioma: str) -> str | None:
    """La finalidad de la plantilla APROBADA y vigente de ESTA cuenta; None si no lo está."""
    fila = conn.execute(
        """SELECT finalidad FROM plantilla_autorizada WHERE ambito=%s AND cuenta_id=%s AND nombre=%s
        AND idioma=%s AND estado='APROBADA' AND valid_until>now()""",
        (cuenta["ambito"], cuenta["id"], nombre, idioma),
    ).fetchone()
    return fila["finalidad"] if fila else None


def autorizacion_de(
    conn, cuenta: dict, interlocutor: str, clave_id, campo: str = "difusion_envio_id"
) -> dict | None:
    """La autorización de campaña que ya se creó para ESTE envío, citada en `campo` de su evidencia (un
    reintento no crea otra)."""
    return conn.execute(
        """SELECT * FROM autorizacion_envio WHERE ambito=%s AND cuenta_id=%s AND interlocutor=%s
        AND finalidad='CAMPANA' AND estado='VIGENTE' AND valid_until>now()
        AND evidencia->>%s=%s ORDER BY created_at DESC LIMIT 1""",
        (cuenta["ambito"], cuenta["id"], interlocutor, campo, str(clave_id)),
    ).fetchone()


def es_postulante(conn, ambito: str, interlocutor: str) -> bool:
    """¿El bot conoce a esta persona como postulante de EX (vínculo, espera, postulación o recordatorio)? Una
    difusión de eventos no les escribe (spec 034 FR-002 y 046 FR-008): el CRM no los conoce, el bot sí."""
    telefono = "+" + interlocutor
    return bool(
        conn.execute(
            """SELECT EXISTS(SELECT 1 FROM vinculo_postulante WHERE ambito=%(a)s AND telefono=%(t)s)
            OR EXISTS(SELECT 1 FROM espera_postulante WHERE ambito=%(a)s AND telefono=%(t)s)
            OR EXISTS(SELECT 1 FROM postulacion_ex WHERE ambito=%(a)s AND telefono=%(t)s)
            OR EXISTS(SELECT 1 FROM recordatorio_ex WHERE ambito=%(a)s AND telefono=%(t)s) AS si""",
            {"a": ambito, "t": telefono},
        ).fetchone()["si"]
    )
