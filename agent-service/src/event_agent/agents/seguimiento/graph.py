"""Seguimiento de interesados (spec 031).

    START → leer_conversacion ─(entrada inválida)→ END
                              └→ redactar → END

`leer_conversacion` valida el pedido y arma el prompt; `redactar` llama a la IA y aplica los guardarraíles
(frases reales, tope del ajuste, no contacto, ya pagó, otro evento). Solo ve lo que manda Spring: no consulta
la base ni guarda nada. Cualquier falla acaba en `disponible=false` con su motivo: nunca una excepción.
"""
from __future__ import annotations

import logging
from dataclasses import dataclass
from typing import Any, TypedDict

from langgraph.graph import END, START, StateGraph
from langgraph.graph.state import CompiledStateGraph

from event_agent.agents.seguimiento import guards
from event_agent.agents.seguimiento.prompts import render_peticion, sistema
from event_agent.proveedores.base import ErrorIA, ProveedorIA
from event_agent.schemas import MotivoSeguimiento, SeguimientoRequest, SeguimientoResult

log = logging.getLogger(__name__)


class EstadoSeguimiento(TypedDict, total=False):
    peticion: dict[str, Any]
    bloqueo: str | None
    sistema: str
    usuario: str
    resultado: dict[str, Any]


@dataclass(frozen=True)
class SeguimientoDeps:
    proveedor: ProveedorIA
    timeout_s: float


def build_seguimiento_graph(deps: SeguimientoDeps) -> CompiledStateGraph:
    req = SeguimientoRequest.model_validate

    def leer_conversacion(state: EstadoSeguimiento) -> dict:
        try:
            peticion = req(state["peticion"])
        except ValueError as exc:  # la ruta ya da 422; esto cubre LangGraph Studio y otros llamadores
            log.warning("seguimiento: entrada inválida (%s)", type(exc).__name__)
            return {"bloqueo": "entrada_invalida",
                    "resultado": SeguimientoResult.no_disponible(MotivoSeguimiento.error).model_dump(mode="json")}
        return {"bloqueo": None, "sistema": sistema(peticion), "usuario": render_peticion(peticion)}

    async def redactar(state: EstadoSeguimiento) -> dict:
        peticion = req(state["peticion"])
        try:
            respuesta = await deps.proveedor.generar(state["sistema"], state["usuario"], timeout_s=deps.timeout_s)
        except ErrorIA as err:
            log.warning("seguimiento: sin respuesta (%s)", err.motivo.value)
            return {"resultado": SeguimientoResult.no_disponible(err.motivo.value).model_dump(mode="json")}
        except Exception as exc:  # un proveedor que se porta mal no tumba a Spring
            log.warning("seguimiento: el proveedor falló (%s)", type(exc).__name__)
            return {"resultado": SeguimientoResult.no_disponible(MotivoSeguimiento.error).model_dump(mode="json")}
        return {"resultado": guards.salida(respuesta, peticion).model_dump(mode="json")}

    b = StateGraph(EstadoSeguimiento)
    b.add_node("leer_conversacion", leer_conversacion)
    b.add_node("redactar", redactar)
    b.add_edge(START, "leer_conversacion")
    b.add_conditional_edges("leer_conversacion", lambda s: END if s.get("bloqueo") else "redactar", ["redactar", END])
    b.add_edge("redactar", END)
    return b.compile(name="seguimiento")
