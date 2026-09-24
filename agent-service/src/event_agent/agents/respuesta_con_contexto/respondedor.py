"""La única pieza de «respuesta con contexto» que llama al modelo. Salida estructurada: el modelo
dice si PUEDE responder con los datos que recibió, y solo entonces el texto. El guard decide."""
from __future__ import annotations

import asyncio
from typing import Protocol

from langchain_core.language_models import BaseChatModel
from langchain_core.messages import HumanMessage, SystemMessage
from pydantic import BaseModel, Field

from event_agent.agents.respuesta_con_contexto.prompts import SYSTEM, render_peticion
from event_agent.schemas import ResponderConContextoRequest


class RespuestaModelo(BaseModel):
    puede_responder: bool = Field(description="true solo si la respuesta está en los datos recibidos.")
    respuesta: str = Field(default="", description="El mensaje para WhatsApp; vacío si no puede responder.")
    confianza: float = Field(default=0.0, description="0 a 1: qué tan seguro está de que los datos lo respaldan.")


class SalidaSinEstructura(RuntimeError):
    """El modelo respondió, pero no con el esquema pedido."""


class Respondedor(Protocol):
    async def responder(self, req: ResponderConContextoRequest) -> RespuestaModelo: ...


class RespondedorLLM:
    def __init__(self, modelo: BaseChatModel, timeout_s: float) -> None:
        self._modelo = modelo.with_structured_output(RespuestaModelo, include_raw=True)
        self._timeout_s = timeout_s

    async def responder(self, req: ResponderConContextoRequest) -> RespuestaModelo:
        mensajes = [SystemMessage(content=SYSTEM), HumanMessage(content=render_peticion(req))]
        salida = await asyncio.wait_for(self._modelo.ainvoke(mensajes), timeout=self._timeout_s)
        if salida.get("parsed") is None:
            raise SalidaSinEstructura(str(salida.get("parsing_error") or "sin salida estructurada"))
        return salida["parsed"]


class RespondedorApagado:
    """Sin clave del proveedor: siempre handoff (Spring manda el texto de respaldo de siempre)."""

    def __init__(self, motivo: str) -> None:
        self.motivo = motivo

    async def responder(self, req: ResponderConContextoRequest) -> RespuestaModelo:
        raise RuntimeError(f"respuesta con contexto apagada: {self.motivo}")
