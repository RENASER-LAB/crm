"""Rutas HTTP. Capa delgada: validar → invocar grafo → responder. Nunca un 500 hacia Spring."""
from __future__ import annotations

import asyncio
import logging
import time

from fastapi import APIRouter, Request
from fastapi.responses import JSONResponse
from pydantic import BaseModel

from event_agent.schemas import (
    AgentRequest,
    AgentResult,
    CorregirFlyerRequest,
    CorregirFlyerResult,
    FeedbackRequest,
    FeedbackResult,
    RedactarFlujosRequest,
    RedactarFlyerRequest,
    RedactarFlyerResult,
    RedactarFlujosResult,
    RedactarMensajeRequest,
    RedactarMensajeResult,
    RedactarRespuestaRequest,
    RedactarRespuestaResult,
    ResumenConversacionRequest,
    ResponderConContextoRequest,
    ResponderConContextoResult,
    RevisarLandingRequest,
    RevisarLandingResult,
    ResumenConversacionResult,
)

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


@router.post("/agent/responder-con-contexto", response_model=ResponderConContextoResult)
async def responder_con_contexto(req: ResponderConContextoRequest, request: Request) -> ResponderConContextoResult:
    """El último intento antes de pasar al equipo: solo con los datos del evento que manda Spring.
    Mismas reglas que /agent/invoke: presupuesto < 5 s y, pase lo que pase, 200 (handoff si falla)."""
    settings, grafo = request.app.state.settings, request.app.state.con_contexto
    inicio = time.perf_counter()
    motivo = None
    try:
        salida = await asyncio.wait_for(
            grafo.ainvoke({"peticion": req.model_dump(mode="json")},
                          config={"run_name": "con_contexto", "tags": ["con_contexto", req.contexto.evento.slug or "sin-slug"]}),
            timeout=settings.agent_budget_s,
        )
        resultado = ResponderConContextoResult.model_validate(salida["resultado"])
        motivo = salida.get("motivo")
    except TimeoutError:
        log.warning("con_contexto: presupuesto de %.1fs agotado", settings.agent_budget_s)
        resultado, motivo = ResponderConContextoResult.no_se(), "timeout"
    except Exception:
        log.exception("con_contexto: el grafo falló")
        resultado, motivo = ResponderConContextoResult.no_se(), "error"
    log.info("con_contexto → handoff=%s motivo=%s en %.0f ms", resultado.handoff, motivo,
             (time.perf_counter() - inicio) * 1000)
    return resultado


@router.post("/agent/redactar-mensaje", response_model=RedactarMensajeResult)
async def redactar_mensaje(req: RedactarMensajeRequest, request: Request) -> RedactarMensajeResult:
    """Un recordatorio o la encuesta como texto libre (la ventana de 24 h de la persona está
    abierta). Presupuesto corto: Spring corta a ~4 s. Pase lo que pase, 200: si falla o el texto no
    cumple, disponible=false y Spring manda su texto de respaldo con los mismos datos."""
    settings, grafo = request.app.state.settings, request.app.state.redactar_mensaje
    inicio = time.perf_counter()
    # Sin datos personales en la traza: solo el tipo.
    config = {"run_name": "redactar_mensaje", "tags": ["redactar_mensaje", req.tipo.value]}
    try:
        salida = await asyncio.wait_for(
            grafo.ainvoke({"peticion": req.model_dump(mode="json")}, config=config),
            timeout=settings.mensaje_budget_s,
        )
        resultado = RedactarMensajeResult.model_validate(salida["resultado"])
    except TimeoutError:
        log.warning("redactar_mensaje: presupuesto de %.1fs agotado", settings.mensaje_budget_s)
        resultado = RedactarMensajeResult.no_disponible("timeout")
    except Exception:
        log.exception("redactar_mensaje: el grafo falló")
        resultado = RedactarMensajeResult.no_disponible("error")
    log.info("redactar_mensaje %s → disponible=%s motivo=%s en %.0f ms", req.tipo.value, resultado.disponible,
             resultado.motivo, (time.perf_counter() - inicio) * 1000)
    return resultado


@router.post("/agent/redactar-flyer", response_model=RedactarFlyerResult)
async def redactar_flyer(req: RedactarFlyerRequest, request: Request) -> RedactarFlyerResult:
    """El contenido de un flyer de campaña. Presupuesto de 45 s (Spring espera 50). Pase lo que
    pase, 200: si se agota o falla, disponible=false con el motivo, y la consola ofrece escribir a
    mano. Si el presupuesto se agota, el uso de las llamadas hechas no se conoce: va null."""
    settings, grafo = request.app.state.settings, request.app.state.redactar_flyer
    inicio = time.perf_counter()
    # Sin datos del evento en la traza: solo el ángulo.
    config = {"run_name": "redactar_flyer", "tags": ["redactar_flyer", req.angulo.value]}
    try:
        salida = await asyncio.wait_for(
            grafo.ainvoke({"peticion": req.model_dump(mode="json")}, config=config),
            timeout=settings.flyer_budget_s,
        )
        resultado = RedactarFlyerResult.model_validate(salida["resultado"])
    except TimeoutError:
        log.warning("redactar_flyer: presupuesto de %.1fs agotado", settings.flyer_budget_s)
        resultado = RedactarFlyerResult.no_disponible("tiempo_agotado")
    except Exception:
        log.exception("redactar_flyer: el grafo falló")
        resultado = RedactarFlyerResult.no_disponible("error")
    log.info("redactar_flyer %s → disponible=%s motivo=%s en %.0f ms", req.angulo.value, resultado.disponible,
             resultado.motivo, (time.perf_counter() - inicio) * 1000)
    return resultado


@router.post("/agent/corregir-flyer", response_model=CorregirFlyerResult)
async def corregir_flyer(req: CorregirFlyerRequest, request: Request) -> CorregirFlyerResult:
    """El chat del flyer: aplica el cambio de texto que pide una persona, contesta o explica por qué
    no se puede (historia 7, T063). Presupuesto de 45 s, como redactar-flyer; Spring espera 50. Pase
    lo que pase, 200: si se agota o falla, disponible=false con el motivo, y la consola ofrece
    corregir a mano."""
    settings, grafo = request.app.state.settings, request.app.state.corregir_flyer
    inicio = time.perf_counter()
    # Ni lo que pidió la persona ni el texto del flyer van a la traza: solo el ángulo.
    config = {"run_name": "corregir_flyer", "tags": ["corregir_flyer", req.angulo.value]}
    try:
        salida = await asyncio.wait_for(
            grafo.ainvoke({"peticion": req.model_dump(mode="json")}, config=config),
            timeout=settings.flyer_budget_s,
        )
        resultado = CorregirFlyerResult.model_validate(salida["resultado"])
    except TimeoutError:
        log.warning("corregir_flyer: presupuesto de %.1fs agotado", settings.flyer_budget_s)
        resultado = CorregirFlyerResult.no_disponible("tiempo_agotado")
    except Exception:
        log.exception("corregir_flyer: el grafo falló")
        resultado = CorregirFlyerResult.no_disponible("error")
    log.info("corregir_flyer %s → disponible=%s tipo=%s motivo=%s en %.0f ms", req.angulo.value, resultado.disponible,
             resultado.tipo.value if resultado.tipo else None, resultado.motivo, (time.perf_counter() - inicio) * 1000)
    return resultado


@router.post("/agent/revisar-landing", response_model=RevisarLandingResult)
async def revisar_landing(req: RevisarLandingRequest, request: Request) -> RevisarLandingResult:
    """Compara el texto visible de una landing con el evento. Presupuesto propio (45 s, no los 4.5 s
    del bot: corre en segundo plano). Pase lo que pase, 200: si falla, disponible=false y Spring se
    queda con los hallazgos deterministas."""
    settings, grafo = request.app.state.settings, request.app.state.revisar_landing
    inicio = time.perf_counter()
    # Sin datos personales en la traza: solo el nombre del evento.
    config = {"run_name": "revisar_landing", "tags": ["revisar_landing", req.evento.nombre or "sin-nombre"]}
    try:
        salida = await asyncio.wait_for(
            grafo.ainvoke({"peticion": req.model_dump(mode="json")}, config=config),
            timeout=settings.revision_budget_s,
        )
        resultado = RevisarLandingResult.model_validate(salida["resultado"])
    except TimeoutError:
        log.warning("revisar_landing: presupuesto de %.1fs agotado", settings.revision_budget_s)
        resultado = RevisarLandingResult.no_disponible("timeout")
    except Exception:
        log.exception("revisar_landing: el grafo falló")
        resultado = RevisarLandingResult.no_disponible("error")
    log.info("revisar_landing → disponible=%s hallazgos=%d mapeo=%d motivo=%s en %.0f ms", resultado.disponible,
             len(resultado.hallazgos), len(resultado.mapeo), resultado.motivo, (time.perf_counter() - inicio) * 1000)
    return resultado


# ---- Consola: ayudas de solo lectura para el equipo --------------------------
# A diferencia de /agent/invoke, aquí SÍ hay códigos de error: quien llama es una persona en la
# consola (vía Spring), no el canal de WhatsApp, y no hay «respuesta segura» que inventar.
#   422 → la entrada no vale (vacía, muy corta, intento de inyección)
#   503 → sin modelo, timeout, o el modelo no devolvió algo usable
# Nunca un 500: Spring traduce todo lo que no sea 200 a un mensaje amable.

async def _asistente(request: Request, grafo, peticion: BaseModel, nombre: str, respuesta: type[BaseModel]):
    settings = request.app.state.settings
    inicio = time.perf_counter()
    try:
        salida = await asyncio.wait_for(
            grafo.ainvoke({"peticion": peticion.model_dump(mode="json")},
                          config={"run_name": nombre, "tags": ["consola", nombre]}),
            timeout=settings.agent_consola_budget_s,
        )
    except TimeoutError:
        log.warning("%s: presupuesto de %.1fs agotado", nombre, settings.agent_consola_budget_s)
        return JSONResponse(status_code=503, content={"detail": "timeout"})
    except Exception as exc:
        log.warning("%s falló (%s: %s)", nombre, type(exc).__name__, exc)
        return JSONResponse(status_code=503, content={"detail": "modelo_no_disponible"})
    if salida.get("bloqueo"):
        log.info("%s: entrada bloqueada (%s)", nombre, salida["bloqueo"])
        return JSONResponse(status_code=422, content={"detail": salida["bloqueo"]})
    log.info("%s listo en %.0f ms", nombre, (time.perf_counter() - inicio) * 1000)
    return respuesta.model_validate(salida["resultado"])


@router.post("/agent/conversacion/resumen", response_model=ResumenConversacionResult,
             responses={422: {"description": "Entrada bloqueada"}, 503: {"description": "Modelo no disponible"}})
async def conversacion_resumen(req: ResumenConversacionRequest, request: Request):
    return await _asistente(request, request.app.state.resumen, req, "resumen", ResumenConversacionResult)


@router.post("/agent/bot/redactar", response_model=RedactarRespuestaResult,
             responses={422: {"description": "Entrada bloqueada"}, 503: {"description": "Modelo no disponible"}})
async def bot_redactar(req: RedactarRespuestaRequest, request: Request):
    return await _asistente(request, request.app.state.redaccion, req, "redaccion", RedactarRespuestaResult)


@router.post("/agent/bot/flujos", response_model=RedactarFlujosResult,
             responses={422: {"description": "Entrada bloqueada"}, 503: {"description": "Modelo no disponible"}})
async def bot_flujos(req: RedactarFlujosRequest, request: Request):
    return await _asistente(request, request.app.state.flujos, req, "flujos", RedactarFlujosResult)


@router.post("/agent/feedback/resumen", response_model=FeedbackResult)
async def feedback_resumen(req: FeedbackRequest, request: Request) -> FeedbackResult:
    grafo = request.app.state.feedback
    entrada = {"evento_slug": req.evento_slug, "respuestas": [r.model_dump() for r in req.respuestas]}
    salida = await grafo.ainvoke(entrada, config={"run_name": "feedback", "tags": ["feedback", req.evento_slug]})
    return FeedbackResult.model_validate(salida)
