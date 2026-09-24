"""La única pieza del asistente del equipo que llama al modelo. Salida estructurada, sin límites
duros en el esquema: si el modelo se pasa de largo, lo arregla el guard (recortar es mejor que
fallar), no un error de parseo."""
from __future__ import annotations

import asyncio
from typing import Protocol

from langchain_core.language_models import BaseChatModel
from langchain_core.messages import HumanMessage, SystemMessage
from pydantic import BaseModel, Field

from event_agent.agents.asistente_equipo.prompts import (
    SYSTEM_FLUJOS,
    SYSTEM_REDACCION,
    SYSTEM_RESUMEN,
    render_conversacion,
    render_flujos,
    render_pedido,
)
from event_agent.schemas import (
    IntencionConversacion,
    RedactarFlujosRequest,
    RedactarRespuestaRequest,
    ResumenConversacionRequest,
)


class ResumenModelo(BaseModel):
    """Lo que devuelve el modelo para una conversación. El guard lo convierte en el resultado."""

    resumen: str = Field(description="Máximo 3 oraciones cortas.")
    # Texto y no el enum: una intención fuera de la lista cae a OTRO en el guard, no tumba la llamada.
    intencion: str = Field(description="Una de: " + ", ".join(i.value for i in IntencionConversacion))
    siguientePaso: str = Field(description="Una oración: qué hace el equipo ahora.")
    borradorRespuesta: str | None = Field(default=None, description="Opcional, ≤ 400 caracteres.")


class BotonModelo(BaseModel):
    titulo: str
    accion: str


class RedaccionModelo(BaseModel):
    titulo: str
    disparadores: list[str] = Field(default_factory=list)
    texto: str
    botones: list[BotonModelo] = Field(default_factory=list)


class FlujoModelo(BaseModel):
    clave: str
    disparadores: list[str] = Field(default_factory=list)
    pasos: list[str] = Field(default_factory=list, description="Un texto por paso, en orden.")


class FlujosModelo(BaseModel):
    flujos: list[FlujoModelo] = Field(default_factory=list)


class SalidaSinEstructura(RuntimeError):
    """El modelo respondió, pero no con el esquema pedido."""


class Redactor(Protocol):
    async def resumir(self, req: ResumenConversacionRequest) -> ResumenModelo: ...

    async def redactar(self, req: RedactarRespuestaRequest) -> RedaccionModelo: ...

    async def redactar_flujos(self, req: RedactarFlujosRequest) -> FlujosModelo: ...


class RedactorLLM:
    def __init__(self, modelo: BaseChatModel, timeout_s: float) -> None:
        self._resumen = modelo.with_structured_output(ResumenModelo, include_raw=True)
        self._redaccion = modelo.with_structured_output(RedaccionModelo, include_raw=True)
        self._flujos = modelo.with_structured_output(FlujosModelo, include_raw=True)
        self._timeout_s = timeout_s

    async def resumir(self, req: ResumenConversacionRequest) -> ResumenModelo:
        return await self._llamar(self._resumen, SYSTEM_RESUMEN, render_conversacion(req))

    async def redactar(self, req: RedactarRespuestaRequest) -> RedaccionModelo:
        return await self._llamar(self._redaccion, SYSTEM_REDACCION, render_pedido(req))

    async def redactar_flujos(self, req: RedactarFlujosRequest) -> FlujosModelo:
        return await self._llamar(self._flujos, SYSTEM_FLUJOS, render_flujos(req))

    async def _llamar(self, runnable, system: str, humano: str):
        mensajes = [SystemMessage(content=system), HumanMessage(content=humano)]
        salida = await asyncio.wait_for(runnable.ainvoke(mensajes), timeout=self._timeout_s)
        if salida.get("parsed") is None:
            raise SalidaSinEstructura(str(salida.get("parsing_error") or "sin salida estructurada"))
        return salida["parsed"]


class RedactorApagado:
    """Sin clave del proveedor: la ruta responde 503 y la consola lo dice con palabras."""

    def __init__(self, motivo: str) -> None:
        self.motivo = motivo

    async def resumir(self, req: ResumenConversacionRequest) -> ResumenModelo:
        raise RuntimeError(f"asistente del equipo apagado: {self.motivo}")

    async def redactar(self, req: RedactarRespuestaRequest) -> RedaccionModelo:
        raise RuntimeError(f"asistente del equipo apagado: {self.motivo}")

    async def redactar_flujos(self, req: RedactarFlujosRequest) -> FlujosModelo:
        raise RuntimeError(f"asistente del equipo apagado: {self.motivo}")
