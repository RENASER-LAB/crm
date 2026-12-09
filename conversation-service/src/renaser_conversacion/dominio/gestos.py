"""Lo que la persona manda sin decir nada: reacciones, stickers y emojis sueltos. Sin dependencias, para que
lo importen la política, los recorridos y los propósitos sin ciclos."""

# Una reacción o un sticker no piden respuesta: el bot no abre un turno por ellos (sí abren la ventana).
SIN_RESPUESTA = frozenset({"reaction", "sticker"})


def es_gesto(tipo: str, texto: str | None) -> bool:
    """Reacción, sticker o un texto sin letras ni números (emojis sueltos, «👍», «🙏🏼»): no es una respuesta.
    Un «?» sí lo es (la persona pregunta algo). Para el SQL, la misma regla está en `GESTO_SQL`."""
    if tipo in SIN_RESPUESTA:
        return True
    return tipo == "text" and not any(c.isalnum() or c == "?" for c in texto or "")


def sin_respuesta_sql(alias: str) -> str:
    """SQL: el mensaje `alias` es una reacción o un sticker (`SIN_RESPUESTA`). No cuenta como «la persona
    respondió» en ningún sitio: seguimientos, flujos de recorrido, pedidos con propósito, lecciones."""
    return f"{alias}.tipo IN ({','.join(repr(t) for t in sorted(SIN_RESPUESTA))})"


# `es_gesto` para un alias `m` de la tabla `mensaje`.
GESTO_SQL = f"({sin_respuesta_sql('m')} OR (m.tipo='text' AND coalesce(m.texto,'') !~ '[[:alnum:]?]'))"
