"""Rutas que consume el CRM Java como cliente de servicio (no la bandeja)."""

from typing import Annotated, Literal

from fastapi import APIRouter, Header, Request, Response
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.acceso import principal
from renaser_conversacion.dominio.contratos import ResultadoEnvio, SolicitudEnvio
from renaser_conversacion.dominio.envios_crm import EnviosCRM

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
