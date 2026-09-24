"""Respuesta con contexto: el último intento del bot antes de pasar la conversación al equipo.

    START → entrada ─(bloqueo)→ END            (handoff)
                    └→ modelo → salida → END   (respuesta respaldada, o handoff)

Spring solo lo llama cuando nada coincidió (ni saludo, ni palabra configurada, ni inscripción) y
el chatbot iba a pasar al equipo, y solo si el evento tiene encendido el interruptor. Responde
SOLO con los datos del evento y las respuestas configuradas que Spring manda en la petición.
Sin checkpointer: no recuerda nada entre mensajes.
"""
from __future__ import annotations

import logging
from dataclasses import dataclass
from typing import Any, TypedDict

from langgraph.graph import END, START, StateGraph
from langgraph.graph.state import CompiledStateGraph

from event_agent.agents.respuesta_con_contexto import guards
from event_agent.agents.respuesta_con_contexto.respondedor import Respondedor, RespuestaModelo
from event_agent.schemas import ResponderConContextoRequest, ResponderConContextoResult

log = logging.getLogger(__name__)


class EstadoConContexto(TypedDict, total=False):
    peticion: dict[str, Any]
    bloqueo: str | None
    motivo: str | None                 # por qué no se respondió (trazas)
    resultado: dict[str, Any]


@dataclass(frozen=True)
class ConContextoDeps:
    respondedor: Respondedor
    min_confianza: float = 0.6


def build_con_contexto_graph(deps: ConContextoDeps) -> CompiledStateGraph:
    req = ResponderConContextoRequest.model_validate

    def entrada(state: EstadoConContexto) -> dict:
        bloqueo = guards.entrada(req(state["peticion"]))
        if bloqueo:
            return {"bloqueo": bloqueo, "motivo": bloqueo,
                    "resultado": ResponderConContextoResult.no_se().model_dump()}
        return {"bloqueo": None}

    async def modelo(state: EstadoConContexto) -> dict:
        peticion = req(state["peticion"])
        try:
            borrador: RespuestaModelo = await deps.respondedor.responder(peticion)
        except Exception as exc:  # modelo caído, timeout, sin estructura: el equipo atiende
            log.warning("con_contexto: el modelo falló (%s: %s)", type(exc).__name__, exc)
            return {"motivo": "modelo_no_disponible", "resultado": ResponderConContextoResult.no_se().model_dump()}
        resultado, motivo = guards.salida(borrador, peticion, deps.min_confianza)
        return {"motivo": motivo, "resultado": resultado.model_dump()}

    b = StateGraph(EstadoConContexto)
    b.add_node("entrada", entrada)
    b.add_node("modelo", modelo)
    b.add_edge(START, "entrada")
    b.add_conditional_edges("entrada", lambda s: END if s.get("bloqueo") else "modelo", ["modelo", END])
    b.add_edge("modelo", END)
    return b.compile(name="con_contexto")
