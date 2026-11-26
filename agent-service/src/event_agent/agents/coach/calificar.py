"""Calificar una conversación (spec 043, R24).

    START → leer ─(entrada inválida o con datos personales)→ END
                └→ calificar → END

`leer` valida el pedido y rechaza, antes del modelo, una conversación con teléfono, documento o correo.
`calificar` llama a la IA y aplica la guarda de la salida. Cualquier falla acaba en `disponible=false` con su
motivo cerrado: nunca una excepción. Sin texto de mensajes en los registros ni en las trazas.
"""
from __future__ import annotations

import logging
from typing import Any, TypedDict

from langgraph.graph import END, START, StateGraph
from langgraph.graph.state import CompiledStateGraph

from event_agent.agents.coach import guards
from event_agent.agents.coach.deps import CoachDeps
from event_agent.agents.coach.prompts import CALIFICAR_SISTEMA, calificar_usuario
from event_agent.agents.coach.schemas import CoachCalificarRequest, CoachCalificarResult
from event_agent.proveedores.base import ErrorIA

log = logging.getLogger(__name__)


class EstadoCalificar(TypedDict, total=False):
    peticion: dict[str, Any]
    bloqueo: str | None
    usuario: str
    resultado: dict[str, Any]


def build_calificar_graph(deps: CoachDeps) -> CompiledStateGraph:
    def leer(state: EstadoCalificar) -> dict:
        try:
            req = CoachCalificarRequest.model_validate(state["peticion"])
        except ValueError as exc:  # la ruta ya da 422; esto cubre LangGraph Studio y otros llamadores
            log.warning("coach.calificar: entrada inválida (%s)", type(exc).__name__)
            return {"bloqueo": "entrada_invalida",
                    "resultado": CoachCalificarResult.no_disponible("error").model_dump(mode="json")}
        if guards.entrada_con_datos_personales(req):
            return {"bloqueo": "datos_personales",
                    "resultado": CoachCalificarResult.no_disponible("datos_personales").model_dump(mode="json")}
        return {"bloqueo": None, "usuario": calificar_usuario(req)}

    async def calificar(state: EstadoCalificar) -> dict:
        try:
            respuesta = await deps.proveedor.generar(CALIFICAR_SISTEMA, state["usuario"], timeout_s=deps.timeout_s)
        except ErrorIA as err:
            log.warning("coach.calificar: sin respuesta (%s)", err.motivo.value)
            return {"resultado": CoachCalificarResult.no_disponible(err.motivo.value).model_dump(mode="json")}
        except Exception as exc:  # un proveedor que se porta mal no tumba al bot
            log.warning("coach.calificar: el proveedor falló (%s)", type(exc).__name__)
            return {"resultado": CoachCalificarResult.no_disponible("error").model_dump(mode="json")}
        return {"resultado": guards.calificar_salida(respuesta).model_dump(mode="json")}

    b = StateGraph(EstadoCalificar)
    b.add_node("leer", leer)
    b.add_node("calificar", calificar)
    b.add_edge(START, "leer")
    b.add_conditional_edges("leer", lambda s: END if s.get("bloqueo") else "calificar", ["calificar", END])
    b.add_edge("calificar", END)
    return b.compile(name="coach_calificar")
