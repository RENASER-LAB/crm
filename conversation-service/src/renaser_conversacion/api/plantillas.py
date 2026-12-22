from fastapi import APIRouter, Request
from pydantic import BaseModel
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.acceso import principal
from renaser_conversacion.dominio.contratos import IdNuevo, PlantillaDisponible
from renaser_conversacion.dominio.plantillas import Plantillas

router = APIRouter(prefix="/v1")


class PaginaPlantillas(BaseModel):
    items: list[PlantillaDisponible]


@router.get("/plantillas", response_model=PaginaPlantillas)
async def plantillas_disponibles(request: Request, account_id: IdNuevo):
    """Plantillas aprobadas y vigentes, de servicio o de utilidad (TRAMITE), de la cuenta (`chat:read`)."""
    actor = await principal(request)
    return await run_in_threadpool(Plantillas(request.app.state.almacen).disponibles, actor, account_id)
