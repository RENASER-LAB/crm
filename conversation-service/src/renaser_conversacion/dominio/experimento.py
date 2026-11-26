"""El A/B de un paso de texto (spec 043, FR-10, FR-11). Puro.

`repartir` no tiene otro hash: envuelve `elegir_variante` (el de siempre, estable por persona) para devolver
también el índice de la variante, que es lo que se mide. La clave del experimento cambia si cambia un texto:
otro texto es otro experimento y no se mezclan los conteos.
"""

import hashlib

from renaser_conversacion.dominio.seguimiento_recorrido import elegir_variante

VARIANTES = 2


def clave_experimento(campana: str, flujo: str, paso: str, textos: list[str]) -> str:
    base = "\x1f".join([campana, flujo, paso, *textos])
    return hashlib.sha256(base.encode()).hexdigest()[:16]


def repartir(semilla: str, textos: list[str]) -> tuple[int, str]:
    """(índice, texto) de la variante de esta persona. Solo entre exactamente dos textos."""
    if len(textos) != VARIANTES:
        raise ValueError("un A/B reparte entre exactamente 2 variantes")
    indice = int(elegir_variante([str(i) for i in range(VARIANTES)], semilla))
    return indice, textos[indice]
