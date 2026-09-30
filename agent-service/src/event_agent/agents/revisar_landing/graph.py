"""Revisar landing: el texto visible de una landing contra los datos del evento en el CRM.

    START → revisar → END

Un solo nodo: el modelo propone hallazgos y el mapeo opción → día; los guards descartan todo lo
que no se pueda respaldar (fragmento no literal, id o etiqueta ajenos, ya reportado). Sin
checkpointer. Si el modelo falla, disponible=false: Spring se queda con la capa determinista.
"""
from __future__ import annotations

import logging
from dataclasses import dataclass
from typing import Any, TypedDict

from langgraph.graph import END, START, StateGraph
from langgraph.graph.state import CompiledStateGraph

from event_agent.agents.revisar_landing import guards
from event_agent.agents.revisar_landing.revisor import Revisor
from event_agent.schemas import RevisarLandingRequest, RevisarLandingResult

log = logging.getLogger(__name__)


class EstadoRevision(TypedDict, total=False):
    peticion: dict[str, Any]
    descartados: int                 # hallazgos que el guard tiró (trazas)
    resultado: dict[str, Any]


@dataclass(frozen=True)
class RevisarLandingDeps:
    revisor: Revisor


def build_revisar_landing_graph(deps: RevisarLandingDeps) -> CompiledStateGraph:
    async def revisar(state: EstadoRevision) -> dict:
        peticion = RevisarLandingRequest.model_validate(state["peticion"])
        if not peticion.fragmentos and not peticion.opciones:
            return {"descartados": 0, "resultado": RevisarLandingResult(disponible=True).model_dump()}
        try:
            borrador = await deps.revisor.revisar(peticion)
        except Exception as exc:  # modelo caído, timeout, sin estructura
            log.warning("revisar_landing: el modelo falló (%s: %s)", type(exc).__name__, exc)
            return {"resultado": RevisarLandingResult.no_disponible("modelo_no_disponible").model_dump()}
        hallazgos, mapeo = guards.salida(borrador.hallazgos, borrador.mapeo, peticion)
        descartados = len(borrador.hallazgos) - len(hallazgos)
        if descartados:
            log.info("revisar_landing: %d hallazgo(s) descartado(s) por el guard", descartados)
        resultado = RevisarLandingResult(disponible=True, hallazgos=hallazgos, mapeo=mapeo)
        return {"descartados": descartados, "resultado": resultado.model_dump()}

    b = StateGraph(EstadoRevision)
    b.add_node("revisar", revisar)
    b.add_edge(START, "revisar")
    b.add_edge("revisar", END)
    return b.compile(name="revisar_landing")
