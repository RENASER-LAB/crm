"""Clientes por número (spec 040, C8, FR-39): el CRM empuja quién es cliente; el bot solo guarda la copia.

Pide el scope `numeros:admin` sobre el número (el mismo que ya usa el CRM para sus números). Las dos rutas son
idempotentes: repetir un cambio o una reconciliación deja todo igual.
"""

from datetime import date
from typing import Annotated, Literal

from fastapi import APIRouter, Request
from pydantic import AfterValidator, BaseModel, ConfigDict, Field
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.acceso import principal
from renaser_conversacion.dominio import clientes_numero
from renaser_conversacion.dominio.contratos import IdNuevo

router = APIRouter(prefix="/v1")

Interlocutor = Annotated[str, Field(pattern=r"^[0-9]{5,20}$")]
Programa = Annotated[str, AfterValidator(str.strip), Field(min_length=1, max_length=120)]


class Cliente(BaseModel):
    model_config = ConfigDict(extra="forbid")
    interlocutor: Interlocutor
    programa: Programa
    comprado_en: date | None = None
    # Quién lo marcó en el CRM; el bot solo lo recibe (no cambia el trato).
    origen: Literal["MANUAL", "IMPORTACION", "PAGO"] | None = None


class CambioDeCliente(Cliente):
    accion: Literal["ALTA", "BAJA"]


class Aplicar(BaseModel):
    model_config = ConfigDict(extra="forbid")
    account_id: IdNuevo
    cambios: list[CambioDeCliente] = Field(min_length=1, max_length=5000)


class ResultadoAplicar(BaseModel):
    altas: int
    actualizadas: int
    bajas: int
    sin_efecto: int


class Reconciliar(BaseModel):
    model_config = ConfigDict(extra="forbid")
    account_id: IdNuevo
    clientes: list[Cliente] = Field(max_length=50000)


class ResultadoReconciliar(BaseModel):
    total: int
    altas: int
    bajas: int


@router.post("/clientes/aplicar", response_model=ResultadoAplicar)
async def aplicar(request: Request, body: Aplicar):
    """Altas y bajas de clientes de un número, idempotentes por `(número, persona, programa)`."""
    actor = await principal(request, escritura=True)
    cambios = [c.model_dump() for c in body.cambios]
    return await run_in_threadpool(
        clientes_numero.aplicar, request.app.state.almacen, actor, body.account_id, cambios
    )


@router.post("/clientes/reconciliar", response_model=ResultadoReconciliar)
async def reconciliar(request: Request, body: Reconciliar):
    """Reemplaza la lista de clientes de ESE número por la dada y conserva cuándo se les saludó."""
    actor = await principal(request, escritura=True)
    clientes = [c.model_dump() for c in body.clientes]
    return await run_in_threadpool(
        clientes_numero.reconciliar, request.app.state.almacen, actor, body.account_id, clientes
    )
