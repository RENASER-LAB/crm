"""Agente conversacional de ventas (spec 041): el servicio solo piensa.

    START → preparar ─(entrada inválida)→ END
                      └→ responder → END

`preparar` arma el prompt (con una marca interna de control nueva en cada turno) y `responder` pasa por el despacho (admisión,
cola, pausa por límite), valida el JSON contra el esquema y el contexto, y aplica las guardas de código. Todo fallo acaba en
`disponible=false` con un motivo cerrado: nunca una excepción. No loguea el texto de los mensajes (solo tipo, largos, motivo y
tiempos), como `seguimiento`.
"""
from __future__ import annotations

import json
import logging
import re
from dataclasses import dataclass
from typing import Any, TypedDict

from langgraph.graph import END, START, StateGraph
from langgraph.graph.state import CompiledStateGraph
from pydantic import ValidationError

from event_agent.agents.conversacion import guards
from event_agent.agents.conversacion.despacho import Despacho
from event_agent.agents.conversacion.prompts import nuevo_canario, sistema, usuario
from event_agent.agents.conversacion.schemas import ConversacionRequest, ConversacionResult, SalidaConversacion
from event_agent.proveedores.base import ErrorIA, Motivo

log = logging.getLogger(__name__)


class EstadoConversacion(TypedDict, total=False):
    peticion: dict[str, Any]
    bloqueo: str | None
    canario: str
    sistema: str
    usuario: str
    resultado: dict[str, Any]


@dataclass(frozen=True)
class ConversacionDeps:
    despacho: Despacho
    timeout_s: float  # tope de una llamada (AGENTE_CHAT_TIMEOUT_S); el del pedido, si es menor, manda


def extraer_json(texto: str) -> dict | None:
    """El objeto JSON de la respuesta del modelo, con o sin bloque de código. None si no hay uno."""
    t = texto.strip()
    t = re.sub(r"^```(?:json)?\s*|\s*```$", "", t)
    for candidato in (t, t[t.find("{"):t.rfind("}") + 1] if "{" in t and "}" in t else ""):
        try:
            valor = json.loads(candidato)
        except ValueError:
            continue
        if isinstance(valor, dict):
            return valor
    return None


def build_conversacion_graph(deps: ConversacionDeps) -> CompiledStateGraph:
    def preparar(state: EstadoConversacion) -> dict:
        try:
            req = ConversacionRequest.model_validate(state["peticion"])
        except ValueError as exc:  # la ruta ya da 422; esto cubre LangGraph Studio y otros llamadores
            log.warning("conversacion: entrada inválida (%s)", type(exc).__name__)
            return {"bloqueo": "entrada_invalida", "resultado": ConversacionResult.no_disponible("error").model_dump(mode="json")}
        canario = nuevo_canario()
        return {"bloqueo": None, "canario": canario, "sistema": sistema(req, canario), "usuario": usuario(req)}

    async def responder(state: EstadoConversacion) -> dict:
        req = ConversacionRequest.model_validate(state["peticion"])
        tope = min(deps.timeout_s, max(req.limites.timeout_s - 1.0, 1.0))
        try:
            hecho = await deps.despacho.ejecutar(state["sistema"], state["usuario"], tope_s=tope)
        except ErrorIA as err:
            log.info("conversacion: sin respuesta (%s)", err.motivo.value)
            return {"resultado": ConversacionResult.no_disponible(err.motivo.value).model_dump(mode="json")}
        except Exception as exc:  # un proveedor que se porta mal no tumba al bot
            log.warning("conversacion: el proveedor falló (%s)", type(exc).__name__)
            return {"resultado": ConversacionResult.no_disponible(Motivo.ERROR.value).model_dump(mode="json")}
        r = hecho.respuesta
        medidas = {"proveedor": r.proveedor.value if r.proveedor.value != "NINGUNO" else None, "modelo": r.modelo,
                   "ms_cola": hecho.ms_cola, "ms_modelo": hecho.ms_modelo, "tokens_entrada": r.tokens_entrada,
                   "tokens_salida": r.tokens_salida}
        resultado = _validar(r.texto, req, state["canario"], medidas)
        log.info("conversacion → disponible=%s tipo=%s motivo=%s proveedor=%s cola=%d ms modelo=%d ms",
                 resultado.disponible, resultado.salida.tipo if resultado.salida else None, resultado.motivo,
                 resultado.proveedor, hecho.ms_cola, hecho.ms_modelo)
        return {"resultado": resultado.model_dump(mode="json")}

    b = StateGraph(EstadoConversacion)
    b.add_node("preparar", preparar)
    b.add_node("responder", responder)
    b.add_edge(START, "preparar")
    b.add_conditional_edges("preparar", lambda s: END if s.get("bloqueo") else "responder", ["responder", END])
    b.add_edge("responder", END)
    return b.compile(name="conversacion")


def _validar(texto: str, req: ConversacionRequest, canario: str, medidas: dict) -> ConversacionResult:
    """JSON → esquema → contexto → guardas. Una salida que no valida es `salida_invalida` (no se reintenta: no hay tiempo)."""
    datos = extraer_json(texto)
    if datos is None:
        return ConversacionResult.no_disponible("salida_invalida", **medidas)
    try:
        salida = SalidaConversacion.model_validate(datos)
    except ValidationError:
        return ConversacionResult.no_disponible("salida_invalida", **medidas)
    if salida.problema_con(req):
        return ConversacionResult.no_disponible("salida_invalida", **medidas)
    guarda = guards.revisar(salida, req, canario)
    if guarda:
        return ConversacionResult.no_disponible(f"guarda:{guarda}", **medidas)
    return ConversacionResult(disponible=True, motivo=None, salida=salida, **medidas)
