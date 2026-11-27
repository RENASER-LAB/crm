"""«Publicado»: lo que toca o escribe una administradora al avisar que ya publicó (spec 044, G2, FR-08). Puro.

Una tabla de frases, no un modelo. El botón trae el id de la publicación (`gpub:ok:<id>`, `gpub:ver:<id>`);
la palabra («publicado», «listo») solo vale como respuesta al aviso de una publicación, así que no se
adivina a cuál se refiere ni se toma un «listo» cualquiera del equipo.
"""

import re
from dataclasses import dataclass

from renaser_conversacion.dominio.grupos import normalizar
from renaser_conversacion.dominio.variantes import redactar

MARCAR, VER = "MARCAR", "VER"
_BOTON = re.compile(r"^gpub:(ok|ver):([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})$")
_PALABRAS = frozenset(
    {
        "publicado",
        "publicada",
        "listo",
        "lista",
        "ya publique",
        "ya lo publique",
        "ya la publique",
        "hecho",
        "ya esta",
    }
)
GRACIAS = (
    "¡Gracias, {nombre}! 🙌 Quedó marcado como publicado.",
    "Listo, {nombre}, gracias por publicarlo. 😊 Ya lo marqué.",
    "¡Perfecto, {nombre}! Anoté que ya se publicó. Gracias. 🙌",
)


@dataclass(frozen=True)
class Orden:
    accion: str  # MARCAR o VER
    publicacion_id: str


def boton_de(contenido: dict | None) -> str | None:
    """El id del botón tocado: el de un mensaje interactivo o el payload de un botón de plantilla."""
    contenido = contenido or {}
    interactivo = contenido.get("interactive") or {}
    respuesta = interactivo.get("button_reply") or interactivo.get("list_reply") or {}
    return respuesta.get("id") or (contenido.get("button") or {}).get("payload") or None


def reconocer(*, boton: str | None, texto: str, pedido_ref: str | None = None) -> Orden | None:
    """La orden del botón o de la palabra; `pedido_ref` es la publicación del último aviso sin contestar."""
    if boton and boton.startswith("gpub:"):
        encontrado = _BOTON.match(boton)
        return (
            Orden(MARCAR if encontrado.group(1) == "ok" else VER, encontrado.group(2)) if encontrado else None
        )
    if pedido_ref and "?" not in texto and normalizar(texto) in _PALABRAS:
        return Orden(MARCAR, pedido_ref)
    return None


def agradecimiento(nombre: str, telefono: str) -> str:
    """El «gracias» de cuando se marca como publicado: una redacción estable por persona."""
    return redactar(list(GRACIAS), telefono, nombre=nombre)
