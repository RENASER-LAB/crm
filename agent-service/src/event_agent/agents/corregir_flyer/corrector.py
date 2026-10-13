"""La única pieza de «corregir flyer» que llama al modelo: una salida estructurada que decide el
tipo, la respuesta para la persona y, si es un cambio, el flyer entero. Los tokens, la salida sin
estructura y el modelo apagado son los de «redactar flyer», importados y no copiados."""
from __future__ import annotations

import asyncio
from typing import Protocol

from langchain_core.language_models import BaseChatModel
from langchain_core.messages import BaseMessage
from pydantic import BaseModel, Field

from event_agent.agents.redactar_flyer.modelo import FlyerModelo
from event_agent.agents.redactar_flyer.redactor import RedactorApagado, SalidaSinEstructura, Tokens, tokens_de
from event_agent.schemas import TipoCorreccion


class CorreccionModelo(BaseModel):
    tipo: TipoCorreccion = Field(description=(
        "CAMBIO si pide cambiar el texto del flyer; RESPUESTA si no pide un cambio; NO_PERMITIDO si pide algo "
        "que el flyer no puede llevar o que no se cambia aquí."))
    respuesta: str = Field(description=(
        "Lo que lee la persona en el chat: de 1 a 3 frases, tuteando, sin signos de exclamación. Con CAMBIO, qué "
        "cambiaste; con NO_PERMITIDO, por qué no se puede y qué sí."))
    flyer: FlyerModelo | None = Field(default=None, description=(
        "Solo con CAMBIO: el flyer COMPLETO con lo pedido aplicado y todo lo demás igual, palabra por palabra. "
        "Con RESPUESTA o NO_PERMITIDO, null."))


class CorrectorFlyer(Protocol):
    async def corregir(self, mensajes: list[BaseMessage]) -> tuple[CorreccionModelo, Tokens]: ...


class CorrectorFlyerLLM:
    def __init__(self, modelo: BaseChatModel, timeout_s: float) -> None:
        self._modelo = modelo.with_structured_output(CorreccionModelo, include_raw=True)
        self._timeout_s = timeout_s

    async def corregir(self, mensajes: list[BaseMessage]) -> tuple[CorreccionModelo, Tokens]:
        salida = await asyncio.wait_for(self._modelo.ainvoke(mensajes), timeout=self._timeout_s)
        tokens = tokens_de(salida.get("raw"))
        if salida.get("parsed") is None:
            raise SalidaSinEstructura(str(salida.get("parsing_error") or "sin salida estructurada"), tokens)
        return salida["parsed"], tokens


class CorrectorFlyerApagado:
    """Sin clave del proveedor: nunca corrige (la consola ofrece corregir a mano)."""

    def __init__(self, motivo: str) -> None:
        self.motivo = motivo

    async def corregir(self, mensajes: list[BaseMessage]) -> tuple[CorreccionModelo, Tokens]:
        raise RedactorApagado(f"corregir flyer apagado: {self.motivo}")
