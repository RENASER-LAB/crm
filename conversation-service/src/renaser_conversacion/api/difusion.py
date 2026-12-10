"""Difusión con plantilla (spec 046). Solo la ruta: autentica, valida y llama al dominio."""

from fastapi import APIRouter, Request
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.acceso import principal
from renaser_conversacion.dominio.contratos import ResultadoDifusion, SolicitudDifusion
from renaser_conversacion.dominio.difusion import Difusion

router = APIRouter(prefix="/v1")


@router.post("/difusion", response_model=ResultadoDifusion)
async def difundir(request: Request, body: SolicitudDifusion):
    """El CRM pide enviar una plantilla aprobada a una persona de una difusión. El bot decide: plantilla (con
    el calendario de contacto y sus topes), nada si tiene la baja, o rechazo (sin permiso, sin plantilla).
    `Idempotency-Key` es el `difusion_envio_id`; repetir la petición devuelve lo ya decidido."""
    actor = await principal(request, escritura=True)
    return await run_in_threadpool(
        Difusion(request.app.state.almacen).recibir, actor, body, request.headers.get("Idempotency-Key", "")
    )
