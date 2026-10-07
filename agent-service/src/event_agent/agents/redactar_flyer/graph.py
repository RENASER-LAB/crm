"""Redactar flyer: el contenido de un flyer de campaña (specs/003-flyers-de-campana).

    START → entrada ─(bloqueo)→ END                    (disponible=false, sin llamar)
                    └→ redactar → END                  (hasta 1 + 2 llamadas)

`redactar` pide el flyer y lo pasa por las barreras. Lo que falla, y el titular que pasa del
techo, vuelven al modelo como pedido de corrección: hasta dos reintentos en total, compartidos
(entrevista de T020). Si al final solo sobra titular, sale la mejor propuesta con `titularSobra`;
si queda otra falta, disponible=false. El uso es la suma de todas las llamadas y va siempre que
se llamó al modelo, también sin texto, porque se pagó (FR-031). Sin checkpointer.
"""
from __future__ import annotations

import logging
from dataclasses import dataclass
from typing import Any, TypedDict

from langchain_core.messages import AIMessage, BaseMessage, HumanMessage, SystemMessage
from langgraph.graph import END, START, StateGraph
from langgraph.graph.state import CompiledStateGraph

from event_agent.agents.redactar_flyer import guards
from event_agent.agents.redactar_flyer.modelo import FlyerModelo
from event_agent.agents.redactar_flyer.prompts import SYSTEM, render_correccion, render_peticion
from event_agent.agents.redactar_flyer.redactor import RedactorApagado, RedactorFlyer, SalidaSinEstructura, Tokens
from event_agent.schemas import RedactarFlyerRequest, RedactarFlyerResult, UsoFlyer

log = logging.getLogger(__name__)

MAX_REINTENTOS = 2


class EstadoRedactarFlyer(TypedDict, total=False):
    peticion: dict[str, Any]
    bloqueo: str | None
    resultado: dict[str, Any]


@dataclass(frozen=True)
class RedactarFlyerDeps:
    redactor: RedactorFlyer
    nombre_modelo: str = "desconocido"
    """Sin el proveedor («deepseek-flash»): la clave de su tarifa en el CRM."""


def build_redactar_flyer_graph(deps: RedactarFlyerDeps) -> CompiledStateGraph:
    req_de = RedactarFlyerRequest.model_validate

    def uso(tokens: Tokens) -> UsoFlyer:
        return UsoFlyer(modelo=deps.nombre_modelo, tokensEntrada=tokens.entrada, tokensEntradaCache=tokens.cache,
                        tokensSalida=tokens.salida)

    def entrada(state: EstadoRedactarFlyer) -> dict:
        bloqueo = guards.entrada(req_de(state["peticion"]))
        if bloqueo:
            return {"bloqueo": bloqueo, "resultado": RedactarFlyerResult.no_disponible(bloqueo).model_dump()}
        return {"bloqueo": None}

    async def redactar(state: EstadoRedactarFlyer) -> dict:
        req = req_de(state["peticion"])
        mensajes: list[BaseMessage] = [SystemMessage(content=SYSTEM), HumanMessage(content=render_peticion(req))]
        gastado = Tokens.cero()
        mejor: tuple[FlyerModelo, int] | None = None
        ultimas: list[guards.Falla] = []
        for intento in range(1 + MAX_REINTENTOS):
            try:
                propuesta, tokens = await deps.redactor.redactar(mensajes)
            except SalidaSinEstructura as exc:
                gastado = gastado.mas(exc.tokens)
                log.warning("redactar_flyer: intento %d sin estructura (%s)", intento + 1, exc)
                ultimas = [guards.Falla("sin_estructura", "La respuesta no tenía el formato pedido.")]
                continue
            except RedactorApagado as exc:  # sin clave: no se llamó a nadie
                log.warning("redactar_flyer: %s", exc)
                return {"resultado": RedactarFlyerResult.no_disponible("modelo_apagado").model_dump()}
            except Exception as exc:  # modelo caído o lento: la llamada pudo cobrarse, sin saber cuánto
                log.warning("redactar_flyer: el modelo falló (%s: %s)", type(exc).__name__, exc)
                return {"resultado": RedactarFlyerResult.no_disponible(
                    "modelo_no_disponible", uso(gastado.mas(Tokens.desconocidos()))).model_dump()}
            gastado = gastado.mas(tokens)
            ultimas = guards.revisar(propuesta, req)
            sobra = guards.palabras_titular(propuesta) - req.titularMaxPalabras
            if not ultimas and (mejor is None or sobra < mejor[1]):
                mejor = (propuesta, sobra)
            if not ultimas and sobra <= 0:
                break
            pedidos = [f.mensaje for f in ultimas]
            if sobra > 0:
                pedidos.append(f"El titular entero (titular y titular_acento juntos) tiene "
                               f"{guards.palabras_titular(propuesta)} palabras y el techo es {req.titularMaxPalabras}: "
                               "acórtalo sin perder la idea.")
            mensajes = [*mensajes, AIMessage(content=propuesta.model_dump_json()),
                        HumanMessage(content=render_correccion(pedidos))]

        if mejor is None:
            codigos = ",".join(dict.fromkeys(f.codigo for f in ultimas)) or "sin_propuesta"
            return {"resultado": RedactarFlyerResult.no_disponible(f"barreras:{codigos}", uso(gastado)).model_dump()}
        propuesta, sobra = mejor
        return {"resultado": RedactarFlyerResult(
            disponible=True,
            contenido=guards.contenido(propuesta),
            fotoIdeal=guards.limpio(propuesta.foto_ideal),
            sinCaso=guards.sin_caso(propuesta, req),
            titularSobra=sobra if sobra > 0 else None,
            uso=uso(gastado),
        ).model_dump()}

    b = StateGraph(EstadoRedactarFlyer)
    b.add_node("entrada", entrada)
    b.add_node("redactar", redactar)
    b.add_edge(START, "entrada")
    b.add_conditional_edges("entrada", lambda s: END if s.get("bloqueo") else "redactar", ["redactar", END])
    b.add_edge("redactar", END)
    return b.compile(name="redactar_flyer")
