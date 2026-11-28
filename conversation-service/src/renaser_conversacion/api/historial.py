"""Historial único por persona y marca (spec 040, C8, FR-45).

El CRM arma `cuentas` con los números de la marca."""

from datetime import datetime
from typing import Annotated, Literal

from fastapi import APIRouter, Query, Request
from pydantic import BaseModel
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.acceso import principal
from renaser_conversacion.dominio.contratos import IdNuevo
from renaser_conversacion.dominio.historial import Historial
from renaser_conversacion.dominio.modelos import ErrorDominio

router = APIRouter(prefix="/v1")


class MensajeDeHistorial(BaseModel):
    message_id: IdNuevo
    account_id: IdNuevo
    conversation_id: IdNuevo
    direction: Literal["ENTRANTE", "SALIENTE"]
    type: str
    text: str
    template: str | None = None
    occurred_at: datetime


class PaginaHistorial(BaseModel):
    items: list[MensajeDeHistorial]
    next_cursor: str | None = None


@router.get("/historial", response_model=PaginaHistorial)
async def historial(
    request: Request,
    interlocutor: Annotated[str, Query(pattern=r"^[0-9]{5,20}$")],
    cuentas: Annotated[
        list[IdNuevo], Query(description="Las cuentas (números) de la marca; repetir el parámetro.")
    ],
    limit: Annotated[int, Query(ge=1, le=100)] = 50,
    cursor: Annotated[str | None, Query(max_length=2048)] = None,
):
    """Los mensajes de la persona en esas cuentas, juntos y rotulados (scope `chat:read` en cada una)."""
    actor = await principal(request)
    if not cuentas:
        raise ErrorDominio("cuentas_invalidas", "Indique las cuentas", 422)
    almacen = request.app.state.almacen
    ambito = await run_in_threadpool(_ambito, almacen, cuentas[0])
    return await run_in_threadpool(
        Historial(almacen).de_persona, actor, ambito, interlocutor, cuentas, limit, cursor
    )


def _ambito(almacen, cuenta_id) -> str:
    with almacen.conexion() as conn:
        fila = conn.execute("SELECT ambito FROM cuenta_canal WHERE id=%s", (cuenta_id,)).fetchone()
    if not fila:
        raise ErrorDominio("cuenta_no_disponible", "Cuenta no disponible", 404)
    return fila["ambito"]
