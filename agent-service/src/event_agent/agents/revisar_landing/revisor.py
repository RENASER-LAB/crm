"""La única pieza de «revisar landing» que llama al modelo. Salida estructurada; los guards deciden."""
from __future__ import annotations

import asyncio
from typing import Protocol

from langchain_core.language_models import BaseChatModel
from langchain_core.messages import HumanMessage, SystemMessage
from pydantic import BaseModel, Field

from event_agent.agents.revisar_landing.prompts import SYSTEM, render_peticion
from event_agent.schemas import HallazgoLanding, MapeoOpcion, RevisarLandingRequest


class RevisionModelo(BaseModel):
    hallazgos: list[HallazgoLanding] = Field(default_factory=list, description="Lo que no coincide con el evento.")
    mapeo: list[MapeoOpcion] = Field(default_factory=list, description="Etiqueta del selector → id del día.")


class SalidaSinEstructura(RuntimeError):
    """El modelo respondió, pero no con el esquema pedido."""


class Revisor(Protocol):
    async def revisar(self, req: RevisarLandingRequest) -> RevisionModelo: ...


class RevisorLLM:
    def __init__(self, modelo: BaseChatModel, timeout_s: float) -> None:
        self._modelo = modelo.with_structured_output(RevisionModelo, include_raw=True)
        self._timeout_s = timeout_s

    async def revisar(self, req: RevisarLandingRequest) -> RevisionModelo:
        mensajes = [SystemMessage(content=SYSTEM), HumanMessage(content=render_peticion(req))]
        salida = await asyncio.wait_for(self._modelo.ainvoke(mensajes), timeout=self._timeout_s)
        if salida.get("parsed") is None:
            raise SalidaSinEstructura(str(salida.get("parsing_error") or "sin salida estructurada"))
        return salida["parsed"]


class RevisorApagado:
    """Sin clave del proveedor: la revisión queda NO_DISPONIBLE (solo hallazgos deterministas)."""

    def __init__(self, motivo: str) -> None:
        self.motivo = motivo

    async def revisar(self, req: RevisarLandingRequest) -> RevisionModelo:
        raise RuntimeError(f"revisar landing apagado: {self.motivo}")
