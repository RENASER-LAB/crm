"""Las capturas de pago en la API para el CRM (spec 042, R22). Solo la credencial del CRM con `crm:capturas`.

El bot de botones y el agente no tienen ese permiso: no pueden listar, bajar ni resolver una captura (403).
La API no tiene reglas: delega en `RevisionDeCapturas`.
"""

from typing import Annotated, Literal

from fastapi import APIRouter, Path, Query, Request, Response
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.acceso import principal
from renaser_conversacion.dominio.captura_revision import RevisionDeCapturas
from renaser_conversacion.dominio.contratos import (
    CapturaPendiente,
    IdNuevo,
    PaginaCapturas,
    ResolverCaptura,
    ResultadoCaptura,
)
from renaser_conversacion.infraestructura.medios import almacen_privado_configurado

router = APIRouter(prefix="/v1")
IdCaptura = Annotated[IdNuevo, Path(alias="id")]


def _revision(request: Request) -> RevisionDeCapturas:
    almacen = request.app.state.almacen
    return RevisionDeCapturas(almacen, almacen_privado_configurado(almacen.settings))


@router.get("/capturas", response_model=PaginaCapturas)
async def listar(
    request: Request, estado: Literal["PENDIENTE", "VALIDADA", "RECHAZADA"] = Query("PENDIENTE")
):
    """Las capturas de pago por estado (por defecto, las pendientes), de las cuentas de la credencial."""
    actor = await principal(request)
    items = await run_in_threadpool(_revision(request).listar, actor, estado)
    return {"items": items}


@router.get("/capturas/{id}", response_model=CapturaPendiente)
async def una(request: Request, captura_id: IdCaptura):
    """Una captura con su estado; 404 si no existe."""
    actor = await principal(request)
    return await run_in_threadpool(_revision(request).una, actor, captura_id)


@router.get(
    "/capturas/{id}/archivo",
    response_class=Response,
    responses={
        200: {"content": {"image/jpeg": {}, "image/png": {}, "image/webp": {}, "application/pdf": {}}}
    },
)
async def archivo(request: Request, captura_id: IdCaptura):
    """La imagen o el PDF de la captura; 404 si no se guardó o ya se resolvió."""
    actor = await principal(request)
    datos, mime = await run_in_threadpool(_revision(request).archivo, actor, captura_id)
    return Response(datos, media_type=mime)


@router.post("/capturas/{id}/resolver", response_model=ResultadoCaptura)
async def resolver(request: Request, captura_id: IdCaptura, body: ResolverCaptura):
    """Cierra la captura (VALIDADA, RECHAZADA o SIN_CUPO: validada sin cupo, pase abierto).
    Idempotente: repetir lo mismo devuelve el mismo resultado; cambiar de idea es 409. Borra la imagen."""
    actor = await principal(request, escritura=True)
    return await run_in_threadpool(
        _revision(request).resolver,
        actor,
        captura_id,
        body.estado,
        body.por,
        body.nota,
        request.headers.get("Idempotency-Key", ""),
    )
