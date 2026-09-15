"""Rutas HTTP. Capa delgada: validar → invocar grafo → responder. Nunca un 500 hacia Spring."""
from __future__ import annotations

import asyncio
import logging
import time

from fastapi import APIRouter, Request

from event_agent.schemas import AgentRequest, AgentResult, FeedbackRequest, FeedbackResult

log = logging.getLogger(__name__)
router = APIRouter()


@router.get("/health")
async def health(request: Request) -> dict:
    return {"status": "ok", **request.app.state.info}


@router.post("/agent/invoke", response_model=AgentResult)
async def invoke(req: AgentRequest, request: Request) -> AgentResult:
    """Spring corta a los 5 s. Aquí el presupuesto es menor y, pase lo que pase, se responde."""
    settings, grafo = request.app.state.settings, request.app.state.chatbot
    config = {
        "configurable": {"thread_id": req.thread_id},
        # Metadatos para LangSmith: se ven en cada traza. Sin datos personales.
        "run_name": "chatbot",
        "tags": ["chatbot", req.contexto.evento.slug or "sin-slug"],
        "metadata": {"evento": req.contexto.evento.slug, "asistente_id": req.contexto.asistente.id},
    }
    inicio = time.perf_counter()
    try:
        salida = await asyncio.wait_for(
            grafo.ainvoke({"mensaje": req.mensaje, "contexto": req.contexto.model_dump(mode="json")}, config=config),
            timeout=settings.agent_budget_s,
        )
        resultado = AgentResult.model_validate(salida["resultado"])
    except TimeoutError:
        log.warning("presupuesto de %.1fs agotado en %s", settings.agent_budget_s, req.thread_id)
        resultado = AgentResult.fuera_de_alcance(0.0)
    except Exception:
        log.exception("el grafo falló en %s", req.thread_id)
        resultado = AgentResult.fuera_de_alcance(0.0)
    log.info("%s → %s handoff=%s en %.0f ms", req.thread_id, resultado.intencion, resultado.handoff, (time.perf_counter() - inicio) * 1000)
    return resultado


@router.post("/agent/feedback/resumen", response_model=FeedbackResult)
async def feedback_resumen(req: FeedbackRequest, request: Request) -> FeedbackResult:
    grafo = request.app.state.feedback
    entrada = {"evento_slug": req.evento_slug, "respuestas": [r.model_dump() for r in req.respuestas]}
    salida = await grafo.ainvoke(entrada, config={"run_name": "feedback", "tags": ["feedback", req.evento_slug]})
    return FeedbackResult.model_validate(salida)
