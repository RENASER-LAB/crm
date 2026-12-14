"""Rutas HTTP. Capa delgada: validar → invocar grafo → responder. Nunca un 500 hacia Spring.

`/agent/invoke` y `/agent/responder-con-contexto` eran del bot de Spring (grafos `chatbot` y
`con_contexto`) y se quitaron con él: docs/limpieza-bot-antiguo.md.
"""
from __future__ import annotations

import asyncio
import hmac
import logging
import time

from fastapi import APIRouter, Depends, Header, HTTPException, Request
from fastapi.responses import JSONResponse
from pydantic import BaseModel

from event_agent.agents.coach.schemas import (
    CoachCalificarRequest,
    CoachCalificarResult,
    CoachInformeRequest,
    CoachInformeResult,
)
from event_agent.agents.conversacion.schemas import ConversacionRequest, ConversacionResult
from event_agent.schemas import (
    AnalisisContenidoRequest,
    AnalisisContenidoResult,
    AnalisisProyectoRequest,
    AnalisisProyectoResult,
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
    RevisarLandingRequest,
    RevisarLandingResult,
    ResumenConversacionResult,
    SeguimientoRequest,
    SeguimientoResult,
)

log = logging.getLogger(__name__)
router = APIRouter()


@router.get("/health")
async def health(request: Request) -> dict:
    info = dict(request.app.state.info)
    chat = info.pop("agente_chat_base", {})
    despacho = request.app.state.despacho_chat
    # Sin secretos: modo, si está listo, la cola y el promedio de servicio (spec 041, FR-48).
    return {"status": "ok", **info, "agente_chat": {**chat, **(despacho.estado() if despacho else {})}}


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


@router.post("/agent/analisis-proyecto", response_model=AnalisisProyectoResult,
             responses={422: {"description": "Entrada inválida (sin cifras, período al revés)"}})
async def analisis_proyecto(req: AnalisisProyectoRequest, request: Request) -> AnalisisProyectoResult:
    """El reporte semanal de un alcance, redactado sobre cifras que YA calculó Spring (spec 028). Puede tardar
    minutos (suscripción de ChatGPT con esfuerzo alto): Spring lo llama desde un trabajo en segundo plano con su
    propio timeout; aquí manda AGENTES_TIMEOUT_S. Pase lo que pase con el modelo, 200: disponible=false con el
    motivo. 422 solo lo da FastAPI si la entrada no vale."""
    settings, grafo = request.app.state.settings, request.app.state.analisis_proyecto
    inicio = time.perf_counter()
    # Sin cifras ni nombres en la traza: solo el tipo de alcance y el acceso.
    config = {"run_name": "analisis_proyecto", "tags": ["analisis_proyecto", req.alcance.tipo.value, req.acceso.value]}
    try:
        salida = await asyncio.wait_for(
            grafo.ainvoke({"peticion": req.model_dump(mode="json")}, config=config),
            timeout=settings.agentes_timeout_s,
        )
        resultado = AnalisisProyectoResult.model_validate(salida["resultado"])
    except TimeoutError:
        log.warning("analisis_proyecto: tope de %.0fs agotado", settings.agentes_timeout_s)
        resultado = AnalisisProyectoResult.no_disponible("timeout")
    except Exception:
        log.exception("analisis_proyecto: el grafo falló")
        resultado = AnalisisProyectoResult.no_disponible("error")
    log.info("analisis_proyecto %s %s → disponible=%s proveedor=%s motivo=%s en %.0f ms", req.alcance.tipo.value,
             req.acceso.value, resultado.disponible, resultado.proveedor, resultado.motivo,
             (time.perf_counter() - inicio) * 1000)
    return resultado


@router.post("/agent/analisis-contenido", response_model=AnalisisContenidoResult,
             responses={422: {"description": "Entrada inválida (sin publicaciones, más de 6, refs repetidas, período al revés)"}})
async def analisis_contenido(req: AnalisisContenidoRequest, request: Request) -> AnalisisContenidoResult:
    """Por qué unas publicaciones de una cuenta funcionaron mejor que otras (spec 050), sobre cifras que YA calculó el CRM.
    Solo con la suscripción de ChatGPT: nunca la clave de API. Puede tardar minutos: manda AGENTES_TIMEOUT_S. Pase lo que pase con
    el modelo, 200: disponible=false con el motivo. 422 solo lo da FastAPI si la entrada no vale. Sin textos, cuentas ni
    nombres en logs ni trazas: solo la red, el formato y conteos."""
    settings, grafo = request.app.state.settings, request.app.state.analisis_contenido
    inicio = time.perf_counter()
    config = {"run_name": "analisis_contenido", "tags": ["analisis_contenido", req.red.value, req.formato.value]}
    try:
        salida = await asyncio.wait_for(
            grafo.ainvoke({"peticion": req.model_dump(mode="json")}, config=config),
            timeout=settings.agentes_timeout_s,
        )
        resultado = AnalisisContenidoResult.model_validate(salida["resultado"])
    except TimeoutError:
        log.warning("analisis_contenido: tope de %.0fs agotado", settings.agentes_timeout_s)
        resultado = AnalisisContenidoResult.no_disponible("timeout")
    except Exception as exc:  # sin traza: un mensaje de error podría traer texto del pedido
        log.warning("analisis_contenido: el grafo falló (%s)", type(exc).__name__)
        resultado = AnalisisContenidoResult.no_disponible("error")
    log.info("analisis_contenido %s %s publicaciones=%d → disponible=%s proveedor=%s motivo=%s imagenes=%d en %.0f ms",
             req.red.value, req.formato.value, len(req.publicaciones), resultado.disponible, resultado.proveedor,
             resultado.motivo, resultado.imagenesVistas, (time.perf_counter() - inicio) * 1000)
    return resultado


@router.post("/agent/seguimiento", response_model=SeguimientoResult,
             responses={422: {"description": "Entrada inválida (más de 30 mensajes, puntaje fuera de 0..100)"}})
async def seguimiento(req: SeguimientoRequest, request: Request) -> SeguimientoResult:
    """Etiquetas con frase real, ajuste de puntaje y borrador para un interesado (spec 031). Pase lo que pase con
    el modelo, 200: disponible=false con el motivo. Sin nombres ni texto de la conversación en logs ni trazas."""
    settings, grafo = request.app.state.settings, request.app.state.seguimiento
    inicio = time.perf_counter()
    config = {"run_name": "seguimiento", "tags": ["seguimiento", req.evento.acceso.value]}
    try:
        salida = await asyncio.wait_for(
            grafo.ainvoke({"peticion": req.model_dump(mode="json")}, config=config),
            timeout=settings.agentes_timeout_s,
        )
        resultado = SeguimientoResult.model_validate(salida["resultado"])
    except TimeoutError:
        log.warning("seguimiento: tope de %.0fs agotado", settings.agentes_timeout_s)
        resultado = SeguimientoResult.no_disponible("timeout")
    except Exception:
        log.exception("seguimiento: el grafo falló")
        resultado = SeguimientoResult.no_disponible("error")
    log.info("seguimiento → disponible=%s etiquetas=%d proveedor=%s motivo=%s en %.0f ms", resultado.disponible,
             len(resultado.etiquetas), resultado.proveedor, resultado.motivo, (time.perf_counter() - inicio) * 1000)
    return resultado


def exigir_token_agente(request: Request, x_agente_token: str | None = Header(default=None, alias="X-Agente-Token")) -> None:
    """El chat de ventas solo lo llama el bot, con el secreto compartido AGENTE_TOKEN. Sin AGENTE_TOKEN en el servicio la ruta
    queda cerrada (401 siempre). Corre antes de validar el cuerpo: sin token, ni siquiera se mira la entrada."""
    esperado = request.app.state.settings.agente_token
    if not esperado or not x_agente_token or not hmac.compare_digest(x_agente_token.encode(), esperado.encode()):
        raise HTTPException(status_code=401, detail="X-Agente-Token inválido")


@router.post("/agent/conversacion/responder", response_model=ConversacionResult, dependencies=[Depends(exigir_token_agente)],
             responses={401: {"description": "Falta X-Agente-Token o no vale"}, 422: {"description": "Entrada inválida"}})
async def conversacion_responder(req: ConversacionRequest, request: Request) -> ConversacionResult:
    """Burbujas y acciones PROPUESTAS para el turno de una persona (spec 041). El bot arma el contexto y ejecuta; aquí solo se
    piensa. Pase lo que pase con el modelo, 200: disponible=false con un motivo cerrado (saturado, timeout, sin_sesion,
    sesion_vencida, limite_plan, modelo_no_disponible, salida_invalida, error o guarda:<cual>). Sin texto de mensajes en logs."""
    settings, grafo = request.app.state.settings, request.app.state.conversacion
    inicio = time.perf_counter()
    # Un colchón de 2 s sobre el tope del servicio: el despacho responde `timeout` antes; esto es la red de seguridad.
    limite = min(settings.agente_chat_timeout_s, max(req.limites.timeout_s - 1.0, 1.0)) + min(2.0, settings.agente_chat_timeout_s)
    try:
        salida = await asyncio.wait_for(
            grafo.ainvoke({"peticion": req.model_dump(mode="json")}, config={"run_name": "conversacion", "tags": ["conversacion"]}),
            timeout=limite)
        resultado = ConversacionResult.model_validate(salida["resultado"])
    except TimeoutError:
        log.warning("conversacion: tope de %.0fs agotado", limite)
        resultado = ConversacionResult.no_disponible("timeout")
    except Exception:
        log.exception("conversacion: el grafo falló")
        resultado = ConversacionResult.no_disponible("error")
    log.info("conversacion total %.0f ms", (time.perf_counter() - inicio) * 1000)
    return resultado


@router.post("/agent/coach/calificar", response_model=CoachCalificarResult, dependencies=[Depends(exigir_token_agente)],
             responses={401: {"description": "Falta X-Agente-Token o no vale"}, 422: {"description": "Entrada inválida"}})
async def coach_calificar(req: CoachCalificarRequest, request: Request) -> CoachCalificarResult:
    """Los 8 criterios de juicio (0 a 2), el momento clave y hasta 3 mejoras de una conversación ya limpia (spec 043). Solo lo
    llama el bot. Pase lo que pase con el modelo, 200: disponible=false con un motivo cerrado (datos_personales, sin_sesion,
    sesion_vencida, limite_plan, timeout, salida_invalida o error). Sin texto de mensajes en logs ni trazas."""
    settings, grafo = request.app.state.settings, request.app.state.coach_calificar
    inicio = time.perf_counter()
    limite = settings.agente_chat_timeout_s + 2.0
    try:
        salida = await asyncio.wait_for(
            grafo.ainvoke({"peticion": req.model_dump(mode="json")}, config={"run_name": "coach_calificar", "tags": ["coach"]}),
            timeout=limite)
        resultado = CoachCalificarResult.model_validate(salida["resultado"])
    except TimeoutError:
        log.warning("coach.calificar: tope de %.0fs agotado", limite)
        resultado = CoachCalificarResult.no_disponible("timeout")
    except Exception:
        log.exception("coach.calificar: el grafo falló")
        resultado = CoachCalificarResult.no_disponible("error")
    log.info("coach.calificar → disponible=%s proveedor=%s motivo=%s en %.0f ms", resultado.disponible, resultado.proveedor,
             resultado.motivo, (time.perf_counter() - inicio) * 1000)
    return resultado


@router.post("/agent/coach/informe", response_model=CoachInformeResult, dependencies=[Depends(exigir_token_agente)],
             responses={422: {"description": "Entrada inválida (sin cifras, fechas mal escritas)"}})
async def coach_informe(req: CoachInformeRequest, request: Request) -> CoachInformeResult:
    """Hasta 3 cambios exactos (antes, después y la cifra que los respalda) para una marca, sobre cifras que YA calculó el CRM
    (spec 043). Lo llama el CRM desde un trabajo en segundo plano. Pase lo que pase con el modelo, 200: disponible=false con el
    motivo. Una cifra que no está en el contexto descarta el cambio; el tipo pasa tal cual y el CRM bloquea el que no conozca."""
    settings, grafo = request.app.state.settings, request.app.state.coach_informe
    inicio = time.perf_counter()
    try:
        salida = await asyncio.wait_for(
            grafo.ainvoke({"peticion": req.model_dump(mode="json")}, config={"run_name": "coach_informe", "tags": ["coach"]}),
            timeout=settings.agentes_timeout_s)
        resultado = CoachInformeResult.model_validate(salida["resultado"])
    except TimeoutError:
        log.warning("coach.informe: tope de %.0fs agotado", settings.agentes_timeout_s)
        resultado = CoachInformeResult.no_disponible("timeout")
    except Exception:
        log.exception("coach.informe: el grafo falló")
        resultado = CoachInformeResult.no_disponible("error")
    log.info("coach.informe → disponible=%s cambios=%d proveedor=%s motivo=%s en %.0f ms", resultado.disponible,
             len(resultado.cambios), resultado.proveedor, resultado.motivo, (time.perf_counter() - inicio) * 1000)
    return resultado


# ---- Consola: ayudas de solo lectura para el equipo --------------------------
# Aquí SÍ hay códigos de error: quien llama es una persona en la consola (vía Spring), y no hay
# «respuesta segura» que inventar.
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
