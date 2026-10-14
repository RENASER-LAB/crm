from fastapi import APIRouter, Request
from pydantic import BaseModel
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.acceso import principal
from renaser_conversacion.dominio.contratos import IdNuevo
from renaser_conversacion.infraestructura.consola import quien_soy

router = APIRouter(prefix="/v1")


class ConsolaDelEquipo(BaseModel):
    operador_id: IdNuevo
    account_id: IdNuevo
    nombre: str


@router.get("/consola", response_model=ConsolaDelEquipo)
async def consola(request: Request):
    """El operador «consola» y la cuenta en cuyo nombre actúa la credencial de servicio del CRM (spec 011)."""
    actor = await principal(request)
    return await run_in_threadpool(quien_soy, request.app.state.almacen, actor)
