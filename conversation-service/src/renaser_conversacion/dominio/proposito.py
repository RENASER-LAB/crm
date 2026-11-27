"""Para qué fue un envío y a qué responde la persona (spec 044, D-05). Cerrado: no se adivina por el texto.

El CRM (lección, pedido de resumen) y el publicador dicen el propósito al pedir el envío; el bot lo guarda en
`envio.proposito` y, cuando la persona escribe, lee el último pedido que sigue abierto.
"""

PROPOSITOS = ("LECCION", "PEDIDO_RESUMEN", "PEDIDO_PERMISO", "PEDIDO_VIDEO", "PUBLICACION_GRUPO")
MAXIMO_REFERENCIA = 64
_ENVIADO = ("PENDIENTE", "DESPACHANDO", "ACEPTADO", "INCIERTO")


def es_proposito(valor: str | None) -> bool:
    return valor is None or valor in PROPOSITOS


def pedido_abierto(conn, conversacion_id) -> dict | None:
    """El último envío con propósito de esa conversación si la persona no ha escrito después; si no, None."""
    envio = conn.execute(
        """SELECT e.id, e.proposito, e.proposito_ref, m.secuencia
        FROM envio e JOIN mensaje m ON m.id=e.mensaje_id
        WHERE e.conversacion_id=%s AND e.proposito IS NOT NULL AND e.estado = ANY(%s)
        ORDER BY m.secuencia DESC LIMIT 1""",
        (conversacion_id, list(_ENVIADO)),
    ).fetchone()
    if envio is None:
        return None
    respondio = conn.execute(
        "SELECT 1 FROM mensaje WHERE conversacion_id=%s AND direccion='ENTRANTE' AND secuencia>%s LIMIT 1",
        (conversacion_id, envio["secuencia"]),
    ).fetchone()
    return None if respondio else envio
