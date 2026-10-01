"""La única pieza de «redactar mensaje» que llama al modelo. Salida estructurada: solo el texto.
El guard decide si se puede mandar."""
from __future__ import annotations

import asyncio
from typing import Protocol

from langchain_core.language_models import BaseChatModel
from langchain_core.messages import HumanMessage, SystemMessage
from pydantic import BaseModel, Field

from event_agent.agents.redactar_mensaje.prompts import SYSTEM, render_peticion
from event_agent.schemas import RedactarMensajeRequest


class MensajeModelo(BaseModel):
    texto: str = Field(description="El mensaje de WhatsApp, en texto plano, terminando en una pregunta.")


class SalidaSinEstructura(RuntimeError):
    """El modelo respondió, pero no con el esquema pedido."""


class RedactorMensaje(Protocol):
    async def redactar(self, req: RedactarMensajeRequest) -> MensajeModelo: ...


class RedactorMensajeLLM:
    def __init__(self, modelo: BaseChatModel, timeout_s: float) -> None:
        self._modelo = modelo.with_structured_output(MensajeModelo, include_raw=True)
        self._timeout_s = timeout_s

    async def redactar(self, req: RedactarMensajeRequest) -> MensajeModelo:
        mensajes = [SystemMessage(content=SYSTEM), HumanMessage(content=render_peticion(req))]
        salida = await asyncio.wait_for(self._modelo.ainvoke(mensajes), timeout=self._timeout_s)
        if salida.get("parsed") is None:
            raise SalidaSinEstructura(str(salida.get("parsing_error") or "sin salida estructurada"))
        return salida["parsed"]


class RedactorMensajeApagado:
    """Sin clave del proveedor: nunca redacta (Spring manda su texto de respaldo)."""

    def __init__(self, motivo: str) -> None:
        self.motivo = motivo

    async def redactar(self, req: RedactarMensajeRequest) -> MensajeModelo:
        raise RuntimeError(f"redactar mensaje apagado: {self.motivo}")
