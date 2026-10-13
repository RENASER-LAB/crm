from fastapi import APIRouter, Request
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.acceso import principal
from renaser_conversacion.dominio.contratos import ResultadoAplicacion, SobreIntegracion
from renaser_conversacion.dominio.publicaciones import Publicaciones

router = APIRouter(prefix="/v1")


@router.post("/publicaciones", response_model=ResultadoAplicacion)
async def publicar(request: Request, body: SobreIntegracion):
    """Rechazo y conflicto también son resultados durables del mismo event_id."""
    actor = await principal(request, escritura=True)
    return await run_in_threadpool(
        Publicaciones(request.app.state.almacen).ingresar,
        actor,
        body,
        request.headers.get("Idempotency-Key", ""),
    )
