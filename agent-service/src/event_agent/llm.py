"""Fábrica de modelos de lenguaje.

El resto del servicio solo conoce `BaseChatModel` (la interfaz común de
LangChain). Qué proveedor hay detrás lo decide `AGENT_LLM_MODEL`:

    deepseek:deepseek-flash     ← hoy
    anthropic:claude-opus-5     ← lo que dice docs/P4; basta cambiar la variable

Los ajustes que SÍ dependen del proveedor viven en una sola tabla aquí.
"""
from __future__ import annotations

from typing import Any

from langchain.chat_models import init_chat_model
from langchain_core.language_models import BaseChatModel

from event_agent.settings import Settings

# Ajustes por proveedor. Clasificar un mensaje de WhatsApp no necesita razonar
# largo: lo que necesita es responder en < 5 s.
_KWARGS_POR_PROVEEDOR: dict[str, dict[str, Any]] = {
    # DeepSeek activa "thinking" por defecto con effort=high (docs: guides/thinking_mode).
    # Apagado para que la clasificación sea rápida y determinista.
    "deepseek": {"extra_body": {"thinking": {"type": "disabled"}}},
    "anthropic": {},
}


def crear_modelo(settings: Settings, *, timeout_s: float | None = None, temperature: float = 0) -> BaseChatModel:
    """Un modelo determinista, con timeout corto y sin reintentos.

    Sin reintentos a propósito: un reintento duplicaría la latencia y ya estaríamos
    fuera del presupuesto. Si falla, el grafo cae a FUERA_DE_ALCANCE y Spring sigue.
    `timeout_s` permite un margen mayor a usos sin presupuesto de 5 s (feedback).
    """
    extra = _KWARGS_POR_PROVEEDOR.get(settings.llm_provider, {})
    return init_chat_model(
        settings.agent_llm_model,
        temperature=temperature,
        timeout=timeout_s if timeout_s is not None else settings.agent_llm_timeout_s,
        max_retries=0,
        **extra,
    )


_VARIABLE_CLAVE = {"deepseek": "DEEPSEEK_API_KEY", "anthropic": "ANTHROPIC_API_KEY"}


def variable_de_clave(settings: Settings) -> str:
    return _VARIABLE_CLAVE.get(settings.llm_provider, f"{settings.llm_provider.upper()}_API_KEY")
