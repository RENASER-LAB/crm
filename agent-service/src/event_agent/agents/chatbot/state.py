"""Estado del grafo chatbot.

Cada nodo recibe el estado completo y devuelve SOLO las claves que cambia.
La clave `messages` usa el reducer `add_messages`: acumula en vez de reemplazar,
y con el checkpointer eso es la memoria del hilo (thread_id = evento + asistente).

Se guardan dicts (no objetos Pydantic) para que el checkpoint sea portable.
"""
from __future__ import annotations

from typing import Annotated, Any, TypedDict

from langchain_core.messages import AnyMessage
from langgraph.graph.message import add_messages


class ChatInput(TypedDict):
    """Lo que entra en cada turno (viene de AgentRequest)."""

    mensaje: str
    contexto: dict[str, Any]


class ChatOutput(TypedDict):
    """Lo que sale: AgentResult como dict."""

    resultado: dict[str, Any]


class ChatState(TypedDict, total=False):
    # entrada del turno
    mensaje: str
    contexto: dict[str, Any]
    # memoria del hilo (persiste entre turnos)
    messages: Annotated[list[AnyMessage], add_messages]
    # trabajo del turno (se resetea en input_guard)
    bloqueo: str | None          # motivo si el input_guard frenó el mensaje
    clasificacion: dict[str, Any] | None
    notas: list[str]             # textos del vault usados; el output_guard los necesita
    # salida del turno
    resultado: dict[str, Any]
