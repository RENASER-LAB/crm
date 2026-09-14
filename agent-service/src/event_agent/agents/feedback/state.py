from __future__ import annotations

from typing import Any, TypedDict


class FeedbackInput(TypedDict):
    evento_slug: str
    respuestas: list[dict[str, Any]]


class FeedbackOutput(TypedDict):
    resumen_md: str
    temas: list[dict[str, Any]]
    escrito_en: str | None


class FeedbackState(TypedDict, total=False):
    evento_slug: str
    respuestas: list[dict[str, Any]]
    estadisticas: dict[str, Any]       # determinista: n, promedio, distribución
    analisis: dict[str, Any] | None    # del modelo: temas + prosa (None si falló)
    resumen_md: str
    temas: list[dict[str, Any]]
    escrito_en: str | None
