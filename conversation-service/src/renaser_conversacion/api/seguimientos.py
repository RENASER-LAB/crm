from typing import Annotated

from fastapi import APIRouter, Path, Query, Request
from pydantic import BaseModel
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.acceso import principal
from renaser_conversacion.dominio.contratos import IdNuevo, Seguimiento, SeguimientoCambio, SeguimientoNuevo
from renaser_conversacion.dominio.seguimiento import Seguimientos

router = APIRouter(prefix="/v1")


class PaginaSeguimientos(BaseModel):
    items: list[Seguimiento]
    next_cursor: str | None = None


@router.post("/seguimientos", response_model=Seguimiento, status_code=202)
async def crear(request: Request, body: SeguimientoNuevo):
    actor = await principal(request, escritura=True)
    return await run_in_threadpool(
        Seguimientos(request.app.state.almacen).crear,
        actor,
        body,
        request.headers.get("Idempotency-Key", ""),
    )


@router.get("/seguimientos", response_model=PaginaSeguimientos)
async def listar(
    request: Request,
    account_id: IdNuevo,
    limit: Annotated[int, Query(ge=1, le=100)] = 50,
    cursor: Annotated[str | None, Query(max_length=2048)] = None,
    conversation_id: Annotated[
        IdNuevo | None, Query(description="Solo los seguimientos de esta conversación.")
    ] = None,
    abiertos: Annotated[bool, Query(description="Solo los abiertos: PENDIENTE o ASIGNADA.")] = False,
):
    actor = await principal(request)
    return await run_in_threadpool(
        Seguimientos(request.app.state.almacen).listar,
        actor,
        account_id,
        limit,
        cursor,
        conversation_id,
        abiertos,
    )


@router.patch("/seguimientos/{id}", response_model=Seguimiento)
async def cambiar(request: Request, tarea_id: Annotated[IdNuevo, Path(alias="id")], body: SeguimientoCambio):
    actor = await principal(request, escritura=True)
    return await run_in_threadpool(
        Seguimientos(request.app.state.almacen).cambiar,
        actor,
        tarea_id,
        body,
        request.headers.get("Idempotency-Key", ""),
    )
