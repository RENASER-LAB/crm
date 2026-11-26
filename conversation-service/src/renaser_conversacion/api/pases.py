"""El pase a una persona en la API de la Bandeja (spec 042, FR-05): solo lectura, con el permiso de leer."""

from typing import Annotated

from fastapi import APIRouter, Path, Request
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.acceso import principal
from renaser_conversacion.dominio.contratos import IdNuevo, PaseDeConversacion
from renaser_conversacion.infraestructura.pases import pases

router = APIRouter(prefix="/v1")


def _leer(almacen, actor, conversation_id) -> PaseDeConversacion:
    with almacen.conexion() as conn:
        return pases().de_conversacion(conn, actor, conversation_id)


@router.get("/conversaciones/{id}/pase", response_model=PaseDeConversacion)
async def pase(request: Request, conversation_id: Annotated[IdNuevo, Path(alias="id")]):
    """El pase vigente de la conversación: motivo, resumen de 3 líneas y estado de las alertas.
    404 si no espera a nadie."""
    actor = await principal(request)
    return await run_in_threadpool(_leer, request.app.state.almacen, actor, conversation_id)
