"""El A/B de un paso de texto (spec 043, FR-10, FR-11). Puro.

`repartir` no tiene otro hash: envuelve `elegir_variante` (el de siempre, estable por persona; vive aquí y
el seguimiento la importa) y devuelve también el índice, que es lo que se mide. La clave del experimento
cambia si cambia un texto: otro texto es otro experimento y no se mezclan los conteos.
"""

import hashlib
from dataclasses import dataclass

VARIANTES = 2


def elegir_variante(variantes: list[str], semilla: str) -> str:
    """Estable por persona: la misma semilla da siempre la misma variante (como el portero)."""
    n = int.from_bytes(hashlib.sha256(semilla.encode()).digest()[:8], "big")
    return variantes[n % len(variantes)]


def clave_experimento(campana: str, flujo: str, paso: str, textos: list[str]) -> str:
    base = "\x1f".join([campana, flujo, paso, *textos])
    return hashlib.sha256(base.encode()).hexdigest()[:16]


def repartir(semilla: str, textos: list[str]) -> tuple[int, str]:
    """(índice, texto) de la variante de esta persona. Solo entre exactamente dos textos."""
    if len(textos) != VARIANTES:
        raise ValueError("un A/B reparte entre exactamente 2 variantes")
    indice = int(elegir_variante([str(i) for i in range(VARIANTES)], semilla))
    return indice, textos[indice]


@dataclass(frozen=True)
class EnvioAB:
    """Lo que se guarda de un envío con A/B: de qué experimento es y qué variante recibió la persona."""

    experimento: str
    variante: int
    campana_id: str
    flujo: str
    paso: str
    textos: tuple[str, ...]


def elegir_texto(
    variantes: list[str], ab: bool, semilla: str, lugar: tuple[str, str, str], interlocutor: str
) -> tuple[str, EnvioAB | None]:
    """El texto del paso para esta persona. Sin `ab`, como siempre (`semilla` de cada paso). Con `ab`, 50/50
    y estable por persona y experimento: no depende del recorrido, así que la misma persona recibe siempre la
    misma variante de este experimento. `lugar` es (campaña, flujo, paso)."""
    if not ab:
        return elegir_variante(variantes, semilla), None
    clave = clave_experimento(*lugar, variantes)
    indice, texto = repartir(f"ab:{clave}:{interlocutor}", variantes)
    return texto, EnvioAB(clave, indice, *lugar, tuple(variantes))
