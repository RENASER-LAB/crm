"""El clasificador: la ÚNICA pieza del chatbot que llama a un modelo de lenguaje.

Devuelve `Clasificacion` (salida estructurada) y nada más. El modelo nunca
redacta texto para WhatsApp; eso lo hacen las plantillas en responses.py.
"""
from __future__ import annotations

import asyncio
from collections.abc import Sequence
from typing import Protocol

from langchain_core.language_models import BaseChatModel
from langchain_core.messages import BaseMessage, HumanMessage, SystemMessage
from pydantic import BaseModel, Field

from event_agent.agents.chatbot.prompts import SYSTEM_CLASIFICADOR, render_turno
from event_agent.schemas import Contexto, Intencion


class Clasificacion(BaseModel):
    """Lo único que el modelo devuelve. Nada de aquí va al usuario."""

    intencion: Intencion
    confianza: float = Field(ge=0, le=1, description="0–1. Menos de 0.6 significa que adivinas.")
    dias_elegidos: list[str] = Field(
        default_factory=list,
        description="Solo para ELEGIR_DIAS: ids de días tomados del contexto.",
    )
    motivo: str = Field(default="", description="Máximo 15 palabras, para trazas.")


class ClasificacionInvalida(RuntimeError):
    """El modelo respondió, pero no con el esquema pedido."""


class Clasificador(Protocol):
    async def clasificar(
        self, mensaje: str, contexto: Contexto, historial: Sequence[BaseMessage]
    ) -> Clasificacion: ...


class ClasificadorLLM:
    def __init__(self, modelo: BaseChatModel, timeout_s: float) -> None:
        # include_raw=True: un JSON malformado no lanza dentro de LangChain,
        # vuelve como parsing_error y lo convertimos en nuestra excepción.
        self._runnable = modelo.with_structured_output(Clasificacion, include_raw=True)
        self._timeout_s = timeout_s

    async def clasificar(
        self, mensaje: str, contexto: Contexto, historial: Sequence[BaseMessage]
    ) -> Clasificacion:
        mensajes: list[BaseMessage] = [
            SystemMessage(content=SYSTEM_CLASIFICADOR),
            *historial,
            HumanMessage(content=render_turno(mensaje, contexto)),
        ]
        salida = await asyncio.wait_for(self._runnable.ainvoke(mensajes), timeout=self._timeout_s)
        parsed = salida.get("parsed")
        if parsed is None:
            raise ClasificacionInvalida(str(salida.get("parsing_error") or "sin salida estructurada"))
        return parsed


class ClasificadorApagado:
    """Sin modelo configurado (sin clave). Siempre falla ⇒ el grafo responde FUERA_DE_ALCANCE.

    Es el comportamiento de "Hora 0": el servicio responde con la respuesta fija
    mientras no haya modelo, y P1 ya puede integrarse.
    """

    def __init__(self, motivo: str) -> None:
        self.motivo = motivo

    async def clasificar(self, mensaje: str, contexto: Contexto, historial: Sequence[BaseMessage]) -> Clasificacion:
        raise RuntimeError(f"clasificador apagado: {self.motivo}")
