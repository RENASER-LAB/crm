"""El informe semanal del coach (spec 043, R26).

    START → leer ─(entrada inválida)→ END
              └→ proponer → END

`leer` valida el pedido (cifras ya calculadas por el CRM) y arma el prompt; `proponer` llama a la IA y descarta todo
cambio cuya cifra no esté en el contexto. No consulta la base ni guarda nada: el CRM valida, aprueba y aplica.
Cualquier falla acaba en `disponible=false` con su motivo: nunca una excepción. Sin texto de instrucciones en los registros.
"""
from __future__ import annotations

import logging
from typing import Any, TypedDict

from langgraph.graph import END, START, StateGraph
from langgraph.graph.state import CompiledStateGraph

from event_agent.agents.coach import guards
from event_agent.agents.coach.deps import CoachDeps
from event_agent.agents.coach.prompts import INFORME_SISTEMA, informe_usuario
from event_agent.agents.coach.schemas import CoachInformeRequest, CoachInformeResult
from event_agent.proveedores.base import ErrorIA

log = logging.getLogger(__name__)


class EstadoInforme(TypedDict, total=False):
    peticion: dict[str, Any]
    bloqueo: str | None
    usuario: str
    resultado: dict[str, Any]


def build_informe_graph(deps: CoachDeps) -> CompiledStateGraph:
    def leer(state: EstadoInforme) -> dict:
        try:
            req = CoachInformeRequest.model_validate(state["peticion"])
        except ValueError as exc:  # la ruta ya da 422; esto cubre LangGraph Studio y otros llamadores
            log.warning("coach.informe: entrada inválida (%s)", type(exc).__name__)
            return {"bloqueo": "entrada_invalida",
                    "resultado": CoachInformeResult.no_disponible("error").model_dump(mode="json")}
        if guards.informe_con_datos_personales(req):
            return {"bloqueo": "datos_personales",
                    "resultado": CoachInformeResult.no_disponible("datos_personales").model_dump(mode="json")}
        return {"bloqueo": None, "usuario": informe_usuario(req)}

    async def proponer(state: EstadoInforme) -> dict:
        req = CoachInformeRequest.model_validate(state["peticion"])
        try:
            respuesta = await deps.proveedor.generar(INFORME_SISTEMA, state["usuario"], timeout_s=deps.timeout_s)
        except ErrorIA as err:
            log.warning("coach.informe: sin respuesta (%s)", err.motivo.value)
            return {"resultado": CoachInformeResult.no_disponible(err.motivo.value).model_dump(mode="json")}
        except Exception as exc:  # un proveedor que se porta mal no tumba al CRM
            log.warning("coach.informe: el proveedor falló (%s)", type(exc).__name__)
            return {"resultado": CoachInformeResult.no_disponible("error").model_dump(mode="json")}
        return {"resultado": guards.informe_salida(respuesta, req).model_dump(mode="json")}

    b = StateGraph(EstadoInforme)
    b.add_node("leer", leer)
    b.add_node("proponer", proponer)
    b.add_edge(START, "leer")
    b.add_conditional_edges("leer", lambda s: END if s.get("bloqueo") else "proponer", ["proponer", END])
    b.add_edge("proponer", END)
    return b.compile(name="coach_informe")
