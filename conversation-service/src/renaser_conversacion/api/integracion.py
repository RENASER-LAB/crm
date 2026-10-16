"""Rutas que consume el CRM Java como cliente de servicio (no la bandeja)."""

from typing import Annotated, Literal

from fastapi import APIRouter, Header, Request, Response
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.acceso import principal
from renaser_conversacion.api.esquemas import Ingreso
from renaser_conversacion.dominio.contratos import (
    AcuseRemoto,
    EventoRed,
    HistorialRed,
    ResultadoAcuse,
    ResultadoEnvio,
    ResultadoHistorial,
    SolicitudEnvio,
)
from renaser_conversacion.dominio.envios_crm import EnviosCRM
from renaser_conversacion.dominio.redes import AcusesRemotos, ImportacionHistorial, IngresoRedes

router = APIRouter(prefix="/v1")


@router.post(
    "/envios",
    response_model=ResultadoEnvio,
    status_code=202,
    responses={200: {"model": ResultadoEnvio, "description": "Reintento: resultado ya guardado"}},
)
async def enviar(
    request: Request,
    response: Response,
    body: SolicitudEnvio,
    modo: Annotated[Literal["SOMBRA"] | None, Header(alias="X-Modo-Envio")] = None,
):
    """Encola por la política común. `X-Modo-Envio: SOMBRA` persiste y compara, nunca despacha."""
    actor = await principal(request, escritura=True)
    result, nuevo = await run_in_threadpool(
        EnviosCRM(request.app.state.almacen).solicitar,
        actor,
        body,
        request.headers.get("Idempotency-Key", ""),
        modo,
    )
    if not nuevo:
        response.status_code = 200
    return result


@router.post("/redes/eventos", response_model=Ingreso)
async def evento_de_red(
    request: Request,
    body: EventoRed,
    clave: Annotated[str | None, Header(alias="Idempotency-Key")] = None,
):
    """El portero entrega lo que abre o continúa una conversación en una red (mensaje, botón o disparo de
    comentario). Idempotente por `evento_id`; los comentarios y menciones los resuelve el portero."""
    actor = await principal(request, escritura=True)
    return await run_in_threadpool(IngresoRedes(request.app.state.almacen).recibir, actor, body, clave)


@router.post("/redes/historial", response_model=ResultadoHistorial)
async def historial_de_red(request: Request, body: HistorialRed):
    """El portero entrega la historia reciente de una cuenta de red (Conversations API de Meta). Solo para
    verla en la Bandeja: no abre turnos, no dispara reglas ni envíos. Idempotente por id de mensaje."""
    actor = await principal(request, escritura=True)
    return await run_in_threadpool(ImportacionHistorial(request.app.state.almacen).importar, actor, body)


@router.post("/acuses", response_model=ResultadoAcuse)
async def acuse_de_envio(request: Request, body: AcuseRemoto):
    """El portero informa cómo terminó un envío que el bot le delegó. Repetirlo no cambia el resultado."""
    actor = await principal(request, escritura=True)
    return await run_in_threadpool(AcusesRemotos(request.app.state.almacen).aplicar, actor, body)
