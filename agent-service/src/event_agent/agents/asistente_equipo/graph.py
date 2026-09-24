"""Dos grafos pequeños para la consola, con la misma forma:

    START → entrada ─(bloqueo)→ END
                    └→ modelo → salida → END

- `resumen`:   hilo de WhatsApp → resumen, intención, siguiente paso y borrador.
- `redaccion`: «describe la respuesta» → título, disparadores, texto y botones del bot.
- `flujos`:    la estructura de los flujos de un evento (la arma Spring) → el texto de cada paso.

Ninguno envía nada ni guarda nada: devuelven un borrador que una persona revisa. Sin
checkpointer: cada llamada es independiente. Un fallo del modelo o una salida que ni
recortando cumple el contrato sale como excepción; la ruta la convierte en 503.
"""
from __future__ import annotations

import logging
from dataclasses import dataclass
from typing import Any, Callable, TypedDict

from langgraph.graph import END, START, StateGraph
from langgraph.graph.state import CompiledStateGraph

from event_agent.agents.asistente_equipo import guards
from event_agent.agents.asistente_equipo.redactor import FlujosModelo, RedaccionModelo, Redactor, ResumenModelo
from event_agent.schemas import RedactarFlujosRequest, RedactarRespuestaRequest, ResumenConversacionRequest

log = logging.getLogger(__name__)


class EstadoAsistente(TypedDict, total=False):
    peticion: dict[str, Any]
    bloqueo: str | None
    borrador: dict[str, Any]           # lo que devolvió el modelo, tal cual
    resultado: dict[str, Any] | None   # ya pasado por el guard: cumple el contrato
    avisos: list[str]                  # qué recortó o reemplazó el guard (trazas)


@dataclass(frozen=True)
class AsistenteEquipoDeps:
    redactor: Redactor


def _grafo(nombre: str, revisar: Callable, llamar: Callable, limpiar: Callable) -> CompiledStateGraph:
    def entrada(state: EstadoAsistente) -> dict:
        return {"bloqueo": revisar(state["peticion"])}

    async def modelo(state: EstadoAsistente) -> dict:
        return {"borrador": (await llamar(state["peticion"])).model_dump()}

    def salida(state: EstadoAsistente) -> dict:
        resultado, avisos = limpiar(state["borrador"], state["peticion"])
        if avisos:
            log.info("%s: el guard ajustó %s", nombre, avisos)
        return {"resultado": resultado.model_dump(mode="json"), "avisos": avisos}

    b = StateGraph(EstadoAsistente)
    b.add_node("entrada", entrada)
    b.add_node("modelo", modelo)
    b.add_node("salida", salida)
    b.add_edge(START, "entrada")
    b.add_conditional_edges("entrada", lambda s: END if s.get("bloqueo") else "modelo", ["modelo", END])
    b.add_edge("modelo", "salida")
    b.add_edge("salida", END)
    return b.compile(name=nombre)


def build_resumen_graph(deps: AsistenteEquipoDeps) -> CompiledStateGraph:
    req = ResumenConversacionRequest.model_validate
    return _grafo(
        "resumen",
        lambda p: guards.entrada_resumen(req(p)),
        lambda p: deps.redactor.resumir(req(p)),
        lambda borrador, p: guards.salida_resumen(ResumenModelo.model_validate(borrador), req(p)),
    )


def build_redaccion_graph(deps: AsistenteEquipoDeps) -> CompiledStateGraph:
    req = RedactarRespuestaRequest.model_validate
    return _grafo(
        "redaccion",
        lambda p: guards.entrada_redaccion(req(p)),
        lambda p: deps.redactor.redactar(req(p)),
        lambda borrador, p: guards.salida_redaccion(RedaccionModelo.model_validate(borrador), req(p)),
    )


def build_flujos_graph(deps: AsistenteEquipoDeps) -> CompiledStateGraph:
    req = RedactarFlujosRequest.model_validate
    return _grafo(
        "flujos",
        lambda p: guards.entrada_flujos(req(p)),
        lambda p: deps.redactor.redactar_flujos(req(p)),
        lambda borrador, p: guards.salida_flujos(FlujosModelo.model_validate(borrador), req(p)),
    )
