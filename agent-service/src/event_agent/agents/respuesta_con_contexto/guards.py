"""Barreras de «respuesta con contexto». Funciones puras: sin red, sin disco, sin modelo.

A diferencia del asistente del equipo (que cambia lo no respaldado por `[COMPLETAR …]` para que
una persona lo llene), aquí el texto va directo a WhatsApp: cualquier dato no respaldado, un
marcador o una respuesta vacía significan **no responder** (handoff). Recortar sí se permite.
"""
from __future__ import annotations

import json
import re

from event_agent.agents.asistente_equipo.guards import limitar, sin_datos_inventados
from event_agent.agents.chatbot.guards import input_guard
from event_agent.agents.respuesta_con_contexto.respondedor import RespuestaModelo
from event_agent.schemas import (
    LIMITE_RESPUESTA_CONTEXTO,
    ResponderConContextoRequest,
    ResponderConContextoResult,
)

# Quien pide una persona o tiene un problema no se atiende con IA: se pasa al equipo.
_RE_PIDE_PERSONA = re.compile(
    r"\b(hablar con (alguien|una persona|un humano|un asesor|una asesora)|asesor[a]?|humano|reclamo|queja"
    r"|devoluci[oó]n|reembolso|me cobraron|no me lleg[oó])\b",
    re.IGNORECASE,
)


def entrada(req: ResponderConContextoRequest) -> str | None:
    """Motivo para no llamar al modelo, o None."""
    motivo = input_guard(req.mensaje)
    if motivo:
        return motivo
    if _RE_PIDE_PERSONA.search(req.mensaje):
        return "pide_persona"
    if not (req.contexto.evento.nombre or "").strip():
        return "sin_evento"
    return None


def _sin_ids(valor):
    """Los ids (UUID) están llenos de dígitos: si quedaran en los hechos, casi cualquier número
    inventado parecería respaldado."""
    if isinstance(valor, dict):
        return {k: _sin_ids(v) for k, v in valor.items() if k != "id"}
    if isinstance(valor, list):
        return [_sin_ids(v) for v in valor if not isinstance(v, str) or not re.fullmatch(r"[0-9a-fA-F-]{32,36}", v)]
    return valor


def hechos(req: ResponderConContextoRequest) -> str:
    """Todo lo que la respuesta puede citar: el contexto de Spring y las respuestas del equipo."""
    return json.dumps(
        _sin_ids({"contexto": req.contexto.model_dump(mode="json"), "respuestas": [r.model_dump() for r in req.respuestas]}),
        ensure_ascii=False,
    )


def salida(modelo: RespuestaModelo, req: ResponderConContextoRequest, min_confianza: float) -> tuple[ResponderConContextoResult, str | None]:
    """El resultado y, si no se responde, el motivo (para trazas)."""
    confianza = min(max(float(modelo.confianza or 0.0), 0.0), 1.0)
    if not modelo.puede_responder:
        return ResponderConContextoResult.no_se(confianza), "el_modelo_no_sabe"
    if confianza < min_confianza:
        return ResponderConContextoResult.no_se(confianza), "baja_confianza"
    texto = (modelo.respuesta or "").strip()
    if not texto:
        return ResponderConContextoResult.no_se(confianza), "respuesta_vacia"
    if "[COMPLETAR" in texto.upper():
        return ResponderConContextoResult.no_se(confianza), "marcador"
    _, inventados = sin_datos_inventados(texto, hechos(req))
    if inventados:
        return ResponderConContextoResult.no_se(confianza), "dato_no_respaldado:" + ",".join(inventados)
    texto = limitar(texto, LIMITE_RESPUESTA_CONTEXTO)
    return ResponderConContextoResult(respuesta=texto, handoff=False, confianza=confianza), None
