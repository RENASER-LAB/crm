"""Ofrecimiento a quien dejó sus datos en la landing (spec 026). Solo la ruta: autentica, valida y llama
al dominio."""

from fastapi import APIRouter, Request
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.acceso import principal
from renaser_conversacion.dominio.contratos import ResultadoInteres, SolicitudInteres
from renaser_conversacion.dominio.interes_envio import Interes

router = APIRouter(prefix="/v1")


@router.post("/interes", response_model=ResultadoInteres)
async def ofrecer_interes(request: Request, body: SolicitudInteres):
    """El CRM pide ofrecer los eventos que una persona dejó a medias. El bot decide: plantilla comercial
    (con el calendario de contacto y sus topes), mensaje normal dentro de la ventana de 24 h, o nada.
    `Idempotency-Key` es el `interes_mensaje_id`; repetir la petición devuelve lo ya decidido."""
    actor = await principal(request, escritura=True)
    return await run_in_threadpool(
        Interes(request.app.state.almacen).recibir, actor, body, request.headers.get("Idempotency-Key", "")
    )
