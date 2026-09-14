"""START → estadisticas → analizar → redactar → escribir → END"""
from __future__ import annotations

from langgraph.graph import END, START, StateGraph
from langgraph.graph.state import CompiledStateGraph

from event_agent.agents.feedback.nodes import FeedbackDeps, FeedbackNodes
from event_agent.agents.feedback.state import FeedbackInput, FeedbackOutput, FeedbackState

__all__ = ["FeedbackDeps", "build_feedback_graph"]


def build_feedback_graph(deps: FeedbackDeps) -> CompiledStateGraph:
    nodos = FeedbackNodes(deps)
    b = StateGraph(FeedbackState, input_schema=FeedbackInput, output_schema=FeedbackOutput)
    b.add_node("estadisticas", nodos.estadisticas)
    b.add_node("analizar", nodos.analizar)
    b.add_node("redactar", nodos.redactar)
    b.add_node("escribir", nodos.escribir)
    b.add_edge(START, "estadisticas")
    b.add_edge("estadisticas", "analizar")
    b.add_edge("analizar", "redactar")
    b.add_edge("redactar", "escribir")
    b.add_edge("escribir", END)
    return b.compile(name="feedback")  # sin checkpointer: cada resumen es independiente
