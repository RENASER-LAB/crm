"""Analista de Proyecto: el reporte semanal de un alcance (spec 028).

    START → entrada ─(bloqueo)→ END
                    └→ analista → guardarraíl → END

Solo ve lo que le manda Spring (cifras ya calculadas e instrucciones): no consulta la base ni otros
servicios y no guarda nada. «Piensa» con un `ProveedorIA` (suscripción de ChatGPT con respaldo de clave de
API, o el falso en pruebas). Cualquier falla acaba en `disponible=false` con su motivo: nunca una excepción.
"""
from __future__ import annotations

import logging
from dataclasses import dataclass
from typing import Any, TypedDict

from langgraph.graph import END, START, StateGraph
from langgraph.graph.state import CompiledStateGraph

from event_agent.agents.analisis_proyecto import guards
from event_agent.agents.analisis_proyecto.prompts import render_peticion, sistema
from event_agent.proveedores.base import ErrorIA, ProveedorIA, RespuestaIA
from event_agent.schemas import AnalisisProyectoRequest, AnalisisProyectoResult, MotivoAnalisis

log = logging.getLogger(__name__)


class EstadoAnalisis(TypedDict, total=False):
    peticion: dict[str, Any]
    bloqueo: str | None
    respuesta: RespuestaIA
    resultado: dict[str, Any]


@dataclass(frozen=True)
class AnalisisProyectoDeps:
    proveedor: ProveedorIA
    timeout_s: float  # lo que puede tardar el proveedor (la ruta pone además el tope total)


def build_analisis_proyecto_graph(deps: AnalisisProyectoDeps) -> CompiledStateGraph:
    req = AnalisisProyectoRequest.model_validate

    def entrada(state: EstadoAnalisis) -> dict:
        try:
            req(state["peticion"])
        except ValueError as exc:  # la ruta ya da 422; esto cubre LangGraph Studio y otros llamadores
            log.warning("analisis_proyecto: entrada inválida (%s)", type(exc).__name__)
            return {"bloqueo": "entrada_invalida",
                    "resultado": AnalisisProyectoResult.no_disponible(MotivoAnalisis.error).model_dump()}
        return {"bloqueo": None}

    async def analista(state: EstadoAnalisis) -> dict:
        peticion = req(state["peticion"])
        try:
            respuesta = await deps.proveedor.generar(sistema(peticion), render_peticion(peticion), timeout_s=deps.timeout_s)
        except ErrorIA as err:
            log.warning("analisis_proyecto: sin respuesta (%s): %s", err.motivo.value, err.detalle)
            return {"resultado": AnalisisProyectoResult.no_disponible(err.motivo.value).model_dump()}
        except Exception as exc:  # un proveedor que se porta mal no tumba a Spring
            log.warning("analisis_proyecto: el proveedor falló (%s)", type(exc).__name__)
            return {"resultado": AnalisisProyectoResult.no_disponible(MotivoAnalisis.error).model_dump()}
        return {"respuesta": respuesta}

    def guardarrail(state: EstadoAnalisis) -> dict:
        if "resultado" in state:  # el analista ya dijo que no
            return {}
        return {"resultado": guards.salida(state["respuesta"], req(state["peticion"])).model_dump()}

    b = StateGraph(EstadoAnalisis)
    b.add_node("entrada", entrada)
    b.add_node("analista", analista)
    b.add_node("guardarrail", guardarrail)
    b.add_edge(START, "entrada")
    b.add_conditional_edges("entrada", lambda s: END if s.get("bloqueo") else "analista", ["analista", END])
    b.add_edge("analista", "guardarrail")
    b.add_edge("guardarrail", END)
    return b.compile(name="analisis_proyecto")
