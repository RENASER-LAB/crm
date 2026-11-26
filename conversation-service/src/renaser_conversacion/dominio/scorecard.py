"""El puntaje de una conversación sobre los 10 criterios de la rúbrica (spec 043, FR-02 a FR-04). Pura.

Cada criterio vale `PESOS[criterio]` puntos (Q-A1: 10 y 10 = 100). Lo calificado 0, 1 o 2 se escala al peso;
lo no evaluado (`None`) no cuenta ni a favor ni en contra: el total se normaliza sobre lo evaluado, igual que
`rubrica.py`. Un veto topa el total en `TOPE_CON_VETO` y descarta la conversación como ganadora (Q-A5).
"""

from collections.abc import Mapping, Sequence
from dataclasses import dataclass

from renaser_conversacion.dominio.rubrica import CRITERIOS

PESOS: dict[str, int] = {criterio: 10 for criterio in CRITERIOS}
TOPE_CON_VETO = 59
UMBRAL_GANADORA = 90
MINIMO_EVALUADOS_GANADORA = 8  # los 8 de juicio: con solo reglas no hay ganadora
MAXIMO_POR_CRITERIO = 2


@dataclass(frozen=True)
class Puntaje:
    total: int | None  # None: ningún criterio evaluado
    evaluados: int
    vetos: tuple[str, ...]
    ganadora: bool


def puntuar(criterios: Mapping[str, int | None], vetos: Sequence[str]) -> Puntaje:
    """`criterios`: 0, 1, 2 o None por criterio. Una ganadora exige al menos los 8 de juicio evaluados."""
    evaluados = {c: p for c, p in criterios.items() if c in PESOS and p is not None}
    if any(not 0 <= p <= MAXIMO_POR_CRITERIO for p in evaluados.values()):
        raise ValueError("cada criterio se califica de 0 a 2")
    vetos = tuple(vetos)
    if not evaluados:
        return Puntaje(None, 0, vetos, False)
    posible = sum(PESOS[c] for c in evaluados)
    obtenido = sum(PESOS[c] * p / MAXIMO_POR_CRITERIO for c, p in evaluados.items())
    total = round(100 * obtenido / posible) if posible else 0
    if vetos:
        total = min(total, TOPE_CON_VETO)
    ganadora = not vetos and len(evaluados) >= MINIMO_EVALUADOS_GANADORA and total >= UMBRAL_GANADORA
    return Puntaje(total, len(evaluados), vetos, ganadora)
