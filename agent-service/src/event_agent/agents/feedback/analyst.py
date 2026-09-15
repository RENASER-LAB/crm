"""El analista: la pieza del agente feedback que llama al modelo. Salida estructurada."""
from __future__ import annotations

import asyncio
from typing import Protocol

from langchain_core.language_models import BaseChatModel
from langchain_core.messages import HumanMessage, SystemMessage
from pydantic import BaseModel, Field

from event_agent.agents.feedback.prompts import SYSTEM_ANALISTA, render_respuestas
from event_agent.schemas import Sentimiento


class TemaDetectado(BaseModel):
    nombre: str
    menciones: int = Field(ge=0)
    sentimiento: Sentimiento


class AnalisisFeedback(BaseModel):
    temas: list[TemaDetectado] = Field(default_factory=list)
    resumen: str = Field(description="2–4 párrafos en español para marketing.")


class Analizador(Protocol):
    async def analizar(self, estadisticas: dict, respuestas: list[dict]) -> AnalisisFeedback: ...


class AnalizadorLLM:
    def __init__(self, modelo: BaseChatModel, timeout_s: float) -> None:
        self._runnable = modelo.with_structured_output(AnalisisFeedback, include_raw=True)
        self._timeout_s = timeout_s

    async def analizar(self, estadisticas: dict, respuestas: list[dict]) -> AnalisisFeedback:
        mensajes = [
            SystemMessage(content=SYSTEM_ANALISTA),
            HumanMessage(content=render_respuestas(estadisticas, respuestas)),
        ]
        salida = await asyncio.wait_for(self._runnable.ainvoke(mensajes), timeout=self._timeout_s)
        if salida.get("parsed") is None:
            raise RuntimeError(str(salida.get("parsing_error") or "sin salida estructurada"))
        return salida["parsed"]
