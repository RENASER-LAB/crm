"""Para qué fue un envío y a qué responde la persona (spec 044, D-05). Cerrado: no se adivina por el texto.

El CRM (lección, pedido de resumen) y el publicador dicen el propósito al pedir el envío; el bot lo guarda en
`envio.proposito` y, cuando la persona escribe, lee el último pedido que sigue abierto.
"""

from renaser_conversacion.dominio.gestos import sin_respuesta_sql

PROPOSITOS = ("LECCION", "PEDIDO_RESUMEN", "PEDIDO_PERMISO", "PEDIDO_VIDEO", "PUBLICACION_GRUPO")
MAXIMO_REFERENCIA = 64
_ENVIADO = ("PENDIENTE", "DESPACHANDO", "ACEPTADO", "INCIERTO")


def es_proposito(valor: str | None) -> bool:
    return valor is None or valor in PROPOSITOS


def pedido_abierto(conn, conversacion_id, antes_de: int | None = None) -> dict | None:
    """El último envío con propósito de esa conversación si la persona no ha escrito después; si no, None.

    `antes_de`: una secuencia; solo cuenta lo anterior a ella (el turno que está leyendo el primer mensaje
    con que la persona contesta no se cuenta como «ya contestó»)."""
    envio = conn.execute(
        """SELECT e.id, e.proposito, e.proposito_ref, m.secuencia
        FROM envio e JOIN mensaje m ON m.id=e.mensaje_id
        WHERE e.conversacion_id=%s AND e.proposito IS NOT NULL AND e.estado = ANY(%s)
        AND (%s::bigint IS NULL OR m.secuencia < %s::bigint)
        ORDER BY m.secuencia DESC LIMIT 1""",
        (conversacion_id, list(_ENVIADO), antes_de, antes_de),
    ).fetchone()
    if envio is None:
        return None
    # Una reacción o un sticker no es contestar el pedido.
    respondio = conn.execute(
        """SELECT 1 FROM mensaje m WHERE m.conversacion_id=%s AND m.direccion='ENTRANTE' AND m.secuencia>%s
        AND (%s::bigint IS NULL OR m.secuencia < %s::bigint) AND NOT """
        + sin_respuesta_sql("m")
        + " LIMIT 1",
        (conversacion_id, envio["secuencia"], antes_de, antes_de),
    ).fetchone()
    return None if respondio else envio
