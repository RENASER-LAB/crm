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

    Sin reintentos a propósito: un reintento duplicaría la latencia y cada uso tiene su
    presupuesto. Si falla, el grafo responde «no disponible» y Spring sigue con su respaldo.
    `timeout_s` fija el margen de cada uso; sin él, AGENT_LLM_TIMEOUT_S.
    """
    extra = dict(_KWARGS_POR_PROVEEDOR.get(settings.llm_provider, {}))
    clave = clave_de_proveedor(settings)
    if clave:
        # Explícita: así el SDK no depende de que la variable esté en os.environ.
        extra["api_key"] = clave
    return init_chat_model(
        settings.agent_llm_model,
        temperature=temperature,
        timeout=timeout_s if timeout_s is not None else settings.agent_llm_timeout_s,
        max_retries=0,
        **extra,
    )


_VARIABLE_CLAVE = {"deepseek": "DEEPSEEK_API_KEY", "anthropic": "ANTHROPIC_API_KEY"}


def variable_de_clave(settings: Settings) -> str:
    """El nombre de la variable que hace falta. Solo para mensajes ("falta X")."""
    return _VARIABLE_CLAVE.get(settings.llm_provider, f"{settings.llm_provider.upper()}_API_KEY")


def clave_de_proveedor(settings: Settings) -> str | None:
    """El valor de la clave del proveedor activo, o None si no está configurada.

    Sale de `Settings`, o sea del entorno real O del .env, con la misma prioridad
    que el resto de la configuración. Un proveedor sin campo declarado da None.
    """
    return getattr(settings, variable_de_clave(settings).lower(), None)


def problema_con_la_clave(settings: Settings) -> str | None:
    """None si la clave sirve; si no, el motivo legible (para /health y logs).

    No basta con que la variable no esté vacía. Una clave pegada desde un chat
    puede llegar enmascarada con `•`: tiene la longitud correcta, pero el SDK
    muere al meterla en la cabecera `Authorization`, y el síntoma es que todo
    sale FUERA_DE_ALCANCE con /health diciendo que el modelo está disponible.
    """
    variable = variable_de_clave(settings)
    clave = clave_de_proveedor(settings)
    if not clave:
        return f"falta {variable}"
    if not clave.isascii():
        return f"{variable} tiene caracteres no ASCII (¿se pegó enmascarada?)"
    if clave != clave.strip():
        return f"{variable} tiene espacios o saltos de línea en los bordes"
    return None
