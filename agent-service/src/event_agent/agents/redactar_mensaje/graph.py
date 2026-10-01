"""Redactar mensaje: un recordatorio o la encuesta de la agenda como texto libre.

    START → entrada ─(bloqueo)→ END            (disponible=false)
                    └→ modelo → END            (texto validado, o disponible=false)

Spring solo lo llama con la ventana de 24 h de la persona abierta y con el interruptor
`renaser.mensajes.libres.habilitado` encendido. Si aquí algo no cumple, Spring manda su texto de
respaldo con los mismos datos; si el envío lo rechaza el gate, la plantilla de siempre.
Sin checkpointer: no recuerda nada entre mensajes.
"""
from __future__ import annotations

import logging
from dataclasses import dataclass
from typing import Any, TypedDict

from langgraph.graph import END, START, StateGraph
from langgraph.graph.state import CompiledStateGraph

from event_agent.agents.redactar_mensaje import guards
from event_agent.agents.redactar_mensaje.redactor import RedactorMensaje
from event_agent.schemas import RedactarMensajeRequest, RedactarMensajeResult

log = logging.getLogger(__name__)


class EstadoRedactarMensaje(TypedDict, total=False):
    peticion: dict[str, Any]
    bloqueo: str | None
    resultado: dict[str, Any]


@dataclass(frozen=True)
class RedactarMensajeDeps:
    redactor: RedactorMensaje


def build_redactar_mensaje_graph(deps: RedactarMensajeDeps) -> CompiledStateGraph:
    req = RedactarMensajeRequest.model_validate

    def entrada(state: EstadoRedactarMensaje) -> dict:
        bloqueo = guards.entrada(req(state["peticion"]))
        if bloqueo:
            return {"bloqueo": bloqueo, "resultado": RedactarMensajeResult.no_disponible(bloqueo).model_dump()}
        return {"bloqueo": None}

    async def modelo(state: EstadoRedactarMensaje) -> dict:
        peticion = req(state["peticion"])
        try:
            borrador = await deps.redactor.redactar(peticion)
        except Exception as exc:  # modelo caído, timeout, sin estructura: Spring usa su respaldo
            log.warning("redactar_mensaje: el modelo falló (%s: %s)", type(exc).__name__, exc)
            return {"resultado": RedactarMensajeResult.no_disponible("modelo_no_disponible").model_dump()}
        return {"resultado": guards.salida(borrador, peticion).model_dump()}

    b = StateGraph(EstadoRedactarMensaje)
    b.add_node("entrada", entrada)
    b.add_node("modelo", modelo)
    b.add_edge(START, "entrada")
    b.add_conditional_edges("entrada", lambda s: END if s.get("bloqueo") else "modelo", ["modelo", END])
    b.add_edge("modelo", END)
    return b.compile(name="redactar_mensaje")
