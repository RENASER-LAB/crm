from datetime import datetime
from typing import Annotated

from fastapi import APIRouter, Query, Request
from pydantic import BaseModel, Field
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.acceso import principal
from renaser_conversacion.dominio.contactos import Contactos
from renaser_conversacion.dominio.contratos import IdNuevo

router = APIRouter(prefix="/v1")


class ContactoBot(BaseModel):
    telefono: str = Field(pattern=r"^\+[0-9]{5,20}$", examples=["+51987654321"])
    nombre_perfil: str | None = Field(
        default=None, max_length=80, description="Nombre de perfil de WhatsApp (el último que llegó)"
    )
    nombre_chat: str | None = Field(
        default=None,
        max_length=120,
        description="Nombre que la persona dio en el chat (observación más reciente)",
    )
    ultima_vez: datetime = Field(description="Último mensaje ENTRANTE de ese número")


class PaginaContactos(BaseModel):
    items: list[ContactoBot]
    next_cursor: str | None = Field(default=None, description="null en la última página")


@router.get("/contactos", response_model=PaginaContactos)
async def contactos(
    request: Request,
    account_id: IdNuevo,
    limit: Annotated[int, Query(ge=1, le=1000)] = 1000,
    cursor: Annotated[str | None, Query(max_length=2048)] = None,
    solo_cuenta: Annotated[
        bool,
        Query(description="true = solo el número de `account_id`, sin juntar las demás cuentas (spec 025)."),
    ] = False,
):
    """Personas que le escribieron al bot por WhatsApp, una fila por número. Solo cuentas de WhatsApp del
    operador, sin postulantes; cuenta quien tiene al menos un mensaje ENTRANTE (vivo o importado)."""
    actor = await principal(request)
    return await run_in_threadpool(
        Contactos(request.app.state.almacen).listar, actor, account_id, limit, cursor, solo_cuenta
    )
