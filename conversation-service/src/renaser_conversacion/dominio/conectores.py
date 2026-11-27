"""Los únicos conectores de WhatsApp permitidos (spec 044, G3, FR-13 y FR-14). Puro.

Un número solo se conecta por la API oficial de Meta, directa o por un proveedor de tecnología (YCloud).
Las herramientas no oficiales (automatizan WhatsApp Web o ingeniería inversa) arriesgan el bloqueo del número:
no entran al proyecto. La lista es un dato en un solo lugar; la prueba de arquitectura la lee.
"""

import re

VIAS_PERMITIDAS = ("meta", "ycloud")

PROHIBIDOS = (
    "baileys",
    "whatsapp-web.js",
    "whatsmeow",
    "evolution",
    "venom",
    "wppconnect",
    "pywhatkit",
    "open-wa",
    "wa-automate",
    "yowsup",
    "mudslide",
)

_NOMBRES = re.compile("|".join(f"(?<![a-z0-9]){re.escape(n)}(?![a-z0-9])" for n in PROHIBIDOS))
_VIA_EN_LISTA = re.compile(r"\bvia\s+in\s*\(([^)]*)\)", re.IGNORECASE)
_VIA_COMPARADA = re.compile(r"""\bvia\s*(?:==|!=|=)\s*['"]([\w-]+)['"]""", re.IGNORECASE)
# Las vías de canal van en minúscula; el «via» en mayúscula de los postulantes (PORTAL) es otra cosa.
_VIA_CLAVE = re.compile(r"""['"]via['"]\s*:\s*['"]([a-z][a-z0-9_-]*)['"]""")
_LITERAL = re.compile(r"""['"]([\w-]+)['"]""")


def prohibidos_en(texto: str) -> list[str]:
    """Los nombres de la lista que aparecen en el texto (sin repetir, en orden de aparición)."""
    vistos: list[str] = []
    for hallazgo in _NOMBRES.findall(texto.lower()):
        if hallazgo not in vistos:
            vistos.append(hallazgo)
    return vistos


def vias_fuera_de_lista(texto: str) -> list[str]:
    """Los valores de `via` que el texto declara o compara y no están en `VIAS_PERMITIDAS`."""
    declaradas: list[str] = []
    for lista in _VIA_EN_LISTA.findall(texto):
        declaradas += _LITERAL.findall(lista)
    declaradas += _VIA_COMPARADA.findall(texto)
    declaradas += _VIA_CLAVE.findall(texto)
    return sorted({v for v in declaradas if v not in VIAS_PERMITIDAS})
