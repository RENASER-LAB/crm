"""Consulta de los números de WhatsApp que le escribieron al bot (spec 024). Solo lectura.

Solo SQL. Recibe la conexión de quien la llama; `dominio/contactos.py` conserva las reglas (cuentas del
ámbito, paginación y forma de salida).
"""


def numeros_con_mensajes(conn, cuentas: list, desde, telefono, limite: int) -> list[dict]:
    """Un renglón por número con al menos un mensaje ENTRANTE, por `ultima_vez` descendente y teléfono."""
    return conn.execute(
        """WITH base AS (
                    SELECT i.interlocutor, i.evidencia->>'nombre' AS nombre_perfil, c.id AS conversacion_id,
                    (SELECT max(m.occurred_at) FROM mensaje m
                     WHERE m.conversacion_id=c.id AND m.direccion='ENTRANTE') AS ultima
                    FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
                    JOIN cuenta_canal a ON a.id=c.cuenta_id
                    WHERE c.cuenta_id=ANY(%s::uuid[]) AND a.proveedor='whatsapp' AND NOT c.postulante
                ), por_numero AS (
                    SELECT interlocutor, max(ultima) AS ultima_vez,
                    (array_agg(nombre_perfil ORDER BY ultima DESC)
                        FILTER (WHERE nombre_perfil IS NOT NULL))[1] AS nombre_perfil,
                    array_agg(conversacion_id) AS conversaciones
                    FROM base WHERE ultima IS NOT NULL GROUP BY interlocutor
                )
                SELECT p.interlocutor, p.ultima_vez, p.nombre_perfil,
                (SELECT o.valor FROM observacion o WHERE o.conversacion_id=ANY(p.conversaciones)
                 AND o.campo='nombre' ORDER BY o.created_at DESC, o.id DESC LIMIT 1) AS nombre_chat
                FROM por_numero p
                WHERE (%s::timestamptz IS NULL OR p.ultima_vez<%s OR (p.ultima_vez=%s AND p.interlocutor>%s))
                ORDER BY p.ultima_vez DESC, p.interlocutor LIMIT %s""",
        (cuentas, desde, desde, desde, telefono, limite),
    ).fetchall()
