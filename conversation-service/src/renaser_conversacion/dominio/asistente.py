"""El asistente de cada número (spec 038, C3): su nombre se escribe `{asistente}` y se resuelve al despachar.

Función pura, sin SQL. Solo toca los textos que el bot o el equipo escriben; jamás una plantilla de Meta (sus
variables las fija Meta), ni enlaces, ni ids de botón. Un contenido sin la variable queda idéntico."""

import copy

VARIABLE = "{asistente}"
NOMBRE_POR_DEFECTO = "el asistente"


def nombre_de(cuenta: dict) -> str:
    return (cuenta.get("asistente_nombre") or "").strip() or NOMBRE_POR_DEFECTO


def contexto(cuenta: dict) -> dict:
    """Lo que el coordinador sabe del asistente de este número: datos, nunca órdenes."""
    return {"nombre": nombre_de(cuenta), "tono": (cuenta.get("asistente_tono") or "").strip() or None}


def reemplazar(texto: str, cuenta: dict) -> str:
    return (
        texto.replace(VARIABLE, nombre_de(cuenta)) if isinstance(texto, str) and VARIABLE in texto else texto
    )


# Topes de WhatsApp: un nombre largo no debe hacer que Meta rechace el mensaje
# (título de botón 20, de fila 24, descripción de fila 72, texto del botón de la lista 20).
TOPES = {
    ("buttons", "title"): 20,
    ("rows", "title"): 24,
    ("rows", "description"): 72,
    ("", "button_text"): 20,
}


def _con_tope(original: str, cuenta: dict, tope: int | None) -> str:
    nuevo = reemplazar(original, cuenta)
    if tope is None or nuevo == original or len(nuevo) <= tope:
        return nuevo
    return nuevo[: tope - 1].rstrip() + "…"


def _fila(fila: dict, cuenta: dict, lista: str) -> dict:
    return {
        k: _con_tope(v, cuenta, TOPES.get((lista, k))) if k in ("title", "description") else v
        for k, v in fila.items()
    }


def aplicar(contenido: dict, cuenta: dict) -> dict:
    """El contenido con `{asistente}` resuelto en sus textos. Es el mismo objeto si nada cambia."""
    tipo = contenido.get("type")
    if tipo == "template":
        return contenido
    campos = {
        "text": ("body",),
        "interactive": ("body", "button_text"),
        "media": ("caption",),
        "image": ("caption",),
    }
    nuevo = None
    for campo in campos.get(tipo, ()):
        valor = contenido.get(campo)
        if isinstance(valor, str) and VARIABLE in valor:
            nuevo = nuevo or copy.deepcopy(contenido)
            nuevo[campo] = _con_tope(valor, cuenta, TOPES.get(("", campo)))
    if tipo == "interactive":
        for lista in ("buttons", "rows"):
            filas = contenido.get(lista)
            if filas and any(
                VARIABLE in str(f.get("title", "")) + str(f.get("description", "")) for f in filas
            ):
                nuevo = nuevo or copy.deepcopy(contenido)
                nuevo[lista] = [_fila(f, cuenta, lista) for f in filas]
    return contenido if nuevo is None else nuevo
