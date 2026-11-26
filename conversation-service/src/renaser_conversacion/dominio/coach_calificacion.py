"""La calificación de un ciclo: reglas siempre, modelo solo si lo hay (spec 043, FR-02 a FR-05). Pura.

Las reglas son los 4 vetos de la rúbrica; los 8 criterios de juicio solo salen de un modelo que respondió.
Sin modelo, o con un tema delicado, el resultado es parcial y su proveedor es `REGLAS`.
"""

from dataclasses import dataclass

from renaser_conversacion.dominio import rubrica
from renaser_conversacion.dominio.conversacion_limpia import limpiar_texto
from renaser_conversacion.dominio.scorecard import Puntaje, puntuar

MAX_MEJORAS = 3
MAX_MOMENTO_CLAVE = 300
MAX_MEJORA = 200
VERSION_RUBRICA = "012-v1"


@dataclass(frozen=True)
class Calificado:
    criterios: dict[str, int | None]
    puntaje: Puntaje
    proveedor: str
    momento_clave: str | None
    mejoras: tuple[str, ...]


def _texto(valor, largo: int) -> str | None:
    limpio = limpiar_texto(valor if isinstance(valor, str) else None)
    return limpio[:largo] or None


def calificar_ciclo(evidencia: rubrica.Evidencia, respuesta=None) -> Calificado:
    """`respuesta`: la del modelo (`disponible`, `criterios`, …) o `None` si no se le preguntó."""
    vetos = tuple(sorted({v.nombre for v in rubrica.evaluar_vetos(evidencia)}))
    usa_modelo = bool(respuesta and respuesta.disponible)
    criterios: dict[str, int | None] = dict.fromkeys(rubrica.CRITERIOS)
    if usa_modelo:
        for criterio in rubrica.CRITERIOS_JUEZ:
            valor = respuesta.criterios.get(criterio)
            criterios[criterio] = valor if valor in (0, 1, 2) else None
    mejoras = tuple(
        m for m in (_texto(x, MAX_MEJORA) for x in (respuesta.mejoras if usa_modelo else ())) if m
    )
    return Calificado(
        criterios=criterios,
        puntaje=puntuar(criterios, vetos),
        proveedor=respuesta.proveedor if usa_modelo else "REGLAS",
        momento_clave=_texto(respuesta.momento_clave, MAX_MOMENTO_CLAVE) if usa_modelo else None,
        mejoras=mejoras[:MAX_MEJORAS],
    )
