"""La única pieza de «redactar flyer» que llama al modelo. Salida estructurada con `include_raw`
para leer también lo que gastó cada llamada (`usage_metadata`). Las barreras deciden si sirve."""
from __future__ import annotations

import asyncio
from dataclasses import dataclass
from typing import Any, Protocol

from langchain_core.language_models import BaseChatModel
from langchain_core.messages import BaseMessage

from event_agent.agents.redactar_flyer.modelo import FlyerModelo


@dataclass(frozen=True)
class Tokens:
    """Lo que gastó una o varias llamadas. Un número es None si alguna llamada no lo informó: una
    suma parcial se quedaría corta, y el CRM prefiere un costo desconocido a uno de menos."""
    entrada: int | None
    cache: int | None
    salida: int | None

    @staticmethod
    def cero() -> "Tokens":
        return Tokens(0, 0, 0)

    @staticmethod
    def desconocidos() -> "Tokens":
        return Tokens(None, None, None)

    def mas(self, otros: "Tokens") -> "Tokens":
        def suma(a: int | None, b: int | None) -> int | None:
            return None if a is None or b is None else a + b
        return Tokens(suma(self.entrada, otros.entrada), suma(self.cache, otros.cache), suma(self.salida, otros.salida))


def tokens_de(crudo: Any) -> Tokens:
    """De `usage_metadata` del mensaje crudo. La caché, de `input_token_details.cache_read` o, si
    no está, de `prompt_cache_hit_tokens` de DeepSeek. Sin uso informado, desconocidos."""
    uso = getattr(crudo, "usage_metadata", None) or {}
    entrada, salida = uso.get("input_tokens"), uso.get("output_tokens")
    cache = (uso.get("input_token_details") or {}).get("cache_read")
    if cache is None:
        token_usage = (getattr(crudo, "response_metadata", None) or {}).get("token_usage") or {}
        cache = token_usage.get("prompt_cache_hit_tokens")
    return Tokens(entrada, cache, salida)


class SalidaSinEstructura(RuntimeError):
    """El modelo respondió, pero no con el esquema pedido. La llamada se pagó: lleva sus tokens."""

    def __init__(self, mensaje: str, tokens: Tokens) -> None:
        super().__init__(mensaje)
        self.tokens = tokens


class RedactorFlyer(Protocol):
    async def redactar(self, mensajes: list[BaseMessage]) -> tuple[FlyerModelo, Tokens]: ...


class RedactorFlyerLLM:
    def __init__(self, modelo: BaseChatModel, timeout_s: float) -> None:
        self._modelo = modelo.with_structured_output(FlyerModelo, include_raw=True)
        self._timeout_s = timeout_s

    async def redactar(self, mensajes: list[BaseMessage]) -> tuple[FlyerModelo, Tokens]:
        salida = await asyncio.wait_for(self._modelo.ainvoke(mensajes), timeout=self._timeout_s)
        tokens = tokens_de(salida.get("raw"))
        if salida.get("parsed") is None:
            raise SalidaSinEstructura(str(salida.get("parsing_error") or "sin salida estructurada"), tokens)
        return salida["parsed"], tokens


class RedactorApagado(RuntimeError):
    """No hay modelo: no se llamó a nadie ni se gastó nada."""


class RedactorFlyerApagado:
    """Sin clave del proveedor: nunca redacta (la consola ofrece escribir a mano)."""

    def __init__(self, motivo: str) -> None:
        self.motivo = motivo

    async def redactar(self, mensajes: list[BaseMessage]) -> tuple[FlyerModelo, Tokens]:
        raise RedactorApagado(f"redactar flyer apagado: {self.motivo}")
