"""Construcción del grafo chatbot.

    START → input_guard ─┬─(bloqueo)──────────────────────────► handoff ─┐
                         └─► clasificar → router ─┬─► conocimiento ─────┤
                                                  ├─► accion ───────────┼─► output_guard → END
                                                  ├─► feedback ─────────┤
                                                  └─► handoff ──────────┘

Añadir una intención = añadirla al enum del contrato + una fila en RUTAS
(+ su plantilla). Si falta la fila, el servicio no arranca: se detecta aquí.
"""
from __future__ import annotations

from langgraph.checkpoint.base import BaseCheckpointSaver
from langgraph.graph import END, START, StateGraph
from langgraph.graph.state import CompiledStateGraph

from event_agent.agents.chatbot.nodes import ChatbotConfig, ChatbotDeps, ChatbotNodes
from event_agent.agents.chatbot.state import ChatInput, ChatOutput, ChatState
from event_agent.schemas import Intencion

__all__ = ["ChatbotConfig", "ChatbotDeps", "build_chatbot_graph", "RUTAS"]

RUTAS: dict[Intencion, str] = {
    Intencion.CONFIRMAR_ASISTENCIA: "accion",
    Intencion.CANCELAR_ASISTENCIA: "accion",
    Intencion.REENVIAR_QR: "accion",
    Intencion.SOLICITAR_BAJA: "accion",
    Intencion.ELEGIR_DIAS: "accion",
    Intencion.CONSULTAR_HORARIO: "conocimiento",
    Intencion.CONSULTAR_UBICACION: "conocimiento",
    Intencion.SALUDO: "conocimiento",
    Intencion.DAR_FEEDBACK: "feedback",
    Intencion.FUERA_DE_ALCANCE: "handoff",
}


def despues_del_input_guard(state: ChatState) -> str:
    return "handoff" if state.get("bloqueo") else "clasificar"


def router(state: ChatState) -> str:
    return RUTAS[Intencion(state["clasificacion"]["intencion"])]


def build_chatbot_graph(deps: ChatbotDeps, checkpointer: BaseCheckpointSaver | None = None) -> CompiledStateGraph:
    faltantes = set(Intencion) - set(RUTAS)
    if faltantes:
        raise RuntimeError(f"Intenciones sin ruta en el grafo: {sorted(i.value for i in faltantes)}")

    nodos = ChatbotNodes(deps)
    b = StateGraph(ChatState, input_schema=ChatInput, output_schema=ChatOutput)

    b.add_node("input_guard", nodos.input_guard)
    b.add_node("clasificar", nodos.clasificar)
    b.add_node("conocimiento", nodos.conocimiento)
    b.add_node("accion", nodos.accion)
    b.add_node("feedback", nodos.feedback)
    b.add_node("handoff", nodos.handoff)
    b.add_node("output_guard", nodos.output_guard)

    b.add_edge(START, "input_guard")
    b.add_conditional_edges("input_guard", despues_del_input_guard, ["clasificar", "handoff"])
    b.add_conditional_edges("clasificar", router, sorted(set(RUTAS.values())))
    for nodo in ("conocimiento", "accion", "feedback", "handoff"):
        b.add_edge(nodo, "output_guard")
    b.add_edge("output_guard", END)

    return b.compile(checkpointer=checkpointer, name="chatbot")
