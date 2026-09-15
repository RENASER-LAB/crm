"""Nodos del agente feedback: estadísticas (determinista) → analizar (modelo) → redactar → escribir."""
from __future__ import annotations

import logging
from collections import Counter
from dataclasses import dataclass
from datetime import date

from event_agent.agents.feedback.analyst import Analizador
from event_agent.agents.feedback.state import FeedbackState
from event_agent.knowledge import AlmacenResumenes

log = logging.getLogger(__name__)


@dataclass(frozen=True)
class FeedbackDeps:
    analizador: Analizador
    almacen: AlmacenResumenes
    hoy: type[date] = date  # inyectable en tests para fijar la fecha


class FeedbackNodes:
    def __init__(self, deps: FeedbackDeps) -> None:
        self.deps = deps

    def estadisticas(self, state: FeedbackState) -> dict:
        calif = [r["calificacion"] for r in state["respuestas"] if r.get("calificacion") is not None]
        promedio = round(sum(calif) / len(calif), 2) if calif else None
        distribucion = {str(k): v for k, v in sorted(Counter(calif).items())}
        return {"estadisticas": {"n": len(state["respuestas"]), "promedio": promedio, "distribucion": distribucion}}

    async def analizar(self, state: FeedbackState) -> dict:
        if not state["respuestas"]:
            return {"analisis": None}
        try:
            a = await self.deps.analizador.analizar(state["estadisticas"], state["respuestas"])
            return {"analisis": a.model_dump(mode="json")}
        except Exception as exc:  # la nota se escribe igual, sin temas ni prosa
            log.warning("analista falló (%s): resumen sin análisis", type(exc).__name__)
            return {"analisis": None}

    def redactar(self, state: FeedbackState) -> dict:
        est, analisis = state["estadisticas"], state.get("analisis")
        temas = analisis["temas"] if analisis else []
        prosa = analisis["resumen"] if analisis else "_Sin análisis automático disponible para esta corrida._"
        fecha = self.deps.hoy.today().isoformat()
        tabla = ["| Tema | Menciones | Sentimiento |", "|---|---|---|"] + [
            f"| {t['nombre']} | {t['menciones']} | {t['sentimiento']} |" for t in temas
        ]
        md = "\n".join([
            "---",
            f"evento: {state['evento_slug']}",
            f"fecha: {fecha}",
            f"respuestas: {est['n']}",
            f"promedio: {est['promedio'] if est['promedio'] is not None else 'null'}",
            "---",
            f"# Resumen de opiniones — {state['evento_slug']} ({fecha})",
            "",
            prosa.strip(),
            "",
            "## Temas",
            "",
            *(tabla if temas else ["_Sin temas detectados._"]),
            "",
        ])
        return {"resumen_md": md, "temas": temas}

    def escribir(self, state: FeedbackState) -> dict:
        nombre = f"{self.deps.hoy.today().isoformat()}.md"
        try:
            return {"escrito_en": self.deps.almacen.escribir_resumen(state["evento_slug"], nombre, state["resumen_md"])}
        except Exception:
            log.warning("no se pudo escribir el resumen en el vault", exc_info=True)
            return {"escrito_en": None}
