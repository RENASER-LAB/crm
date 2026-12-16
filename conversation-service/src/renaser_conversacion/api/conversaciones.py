import re
from typing import Annotated, Literal
from urllib.parse import quote

from fastapi import APIRouter, Path, Query, Request, Response
from pydantic import BaseModel, Field
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.acceso import principal
from renaser_conversacion.dominio.atencion import Atencion
from renaser_conversacion.dominio.bandeja import Bandeja
from renaser_conversacion.dominio.contratos import (
    ComandoAtencion,
    EstadoAtencion,
    IdNuevo,
    MensajeListado,
    ResultadoEnvio,
    ResumenConversacion,
    SolicitudEnvio,
)
from renaser_conversacion.dominio.medio_consola import CABECERAS_SEGURAS, MedioDeConsola

router = APIRouter(prefix="/v1")
Estado = Literal["AUTOMATICA", "PENDIENTE_HUMANO", "TOMADA", "CERRADA"]
Limite = Annotated[int, Query(ge=1, le=100)]
Cursor = Annotated[str | None, Query(max_length=2048)]
IdConversacion = Annotated[IdNuevo, Path(alias="id")]
IdMensaje = Annotated[IdNuevo, Path(alias="mensaje_id")]


class CuentaListado(BaseModel):
    account_id: IdNuevo
    ambito: str
    proveedor: str
    cuenta_externa: str
    phase: Literal["LEGADO", "SOMBRA", "PREPARADO", "NUEVO", "RETORNO"]
    paused: bool
    revision: int = Field(ge=1)
    usuario: str | None = None


class PaginaCuentas(BaseModel):
    items: list[CuentaListado]
    next_cursor: str | None = None


class PaginaConversaciones(BaseModel):
    items: list[ResumenConversacion]
    next_cursor: str | None = None
    total: int | None = Field(
        default=None, ge=0, description="Conversaciones de esta vista (con el filtro de estado)."
    )
    total_en_todas: int | None = Field(
        default=None, ge=0, description="Las mismas sin filtro de estado: lo que hay en «Todas»."
    )


class PaginaMensajes(BaseModel):
    items: list[MensajeListado]
    next_cursor: str | None = None


@router.get("/cuentas", response_model=PaginaCuentas)
async def cuentas(request: Request):
    actor = await principal(request)
    return await run_in_threadpool(Bandeja(request.app.state.almacen).cuentas, actor)


@router.get("/conversaciones", response_model=PaginaConversaciones)
async def conversaciones(
    request: Request,
    account_id: IdNuevo,
    limit: Limite = 50,
    cursor: Cursor = None,
    state: Estado | None = None,
    search: Annotated[str | None, Query(max_length=100)] = None,
    pending: bool | None = None,
    postulantes: Annotated[
        Literal["excluir", "solo"],
        Query(
            description="Postulantes de EX: `excluir` los oculta salvo que esperen a una persona; "
            "`solo` muestra únicamente sus conversaciones."
        ),
    ] = "excluir",
    canal: Annotated[
        str | None,
        Query(
            pattern="^(todos|whatsapp|instagram|messenger|tiktok)$",
            description="Sin él, solo la cuenta pedida. `todos` o un canal: las cuentas del mismo ámbito.",
        ),
    ] = None,
    cuenta_red: Annotated[
        IdNuevo | None,
        Query(
            description="Con `canal`: solo esa cuenta de red (Instagram o Facebook), no todas las del canal."
        ),
    ] = None,
):
    actor = await principal(request)
    return await run_in_threadpool(
        Bandeja(request.app.state.almacen).conversaciones,
        actor,
        account_id,
        limit,
        cursor,
        state,
        search,
        pending,
        postulantes,
        canal,
        cuenta_red,
    )


@router.get("/conversaciones/{id}/mensajes", response_model=PaginaMensajes)
async def mensajes(
    request: Request, conversation_id: IdConversacion, limit: Limite = 100, cursor: Cursor = None
):
    actor = await principal(request)
    return await run_in_threadpool(
        Bandeja(request.app.state.almacen).mensajes, actor, conversation_id, limit, cursor
    )


def _disposicion(nombre: str | None, inline: bool) -> str:
    """`inline` o `attachment` con `filename="…"`: nombre sin comillas ni saltos de línea, más su UTF-8."""
    limpio = re.sub(r'[\x00-\x1f\x7f"\\/]', "_", nombre or "").strip()[:200] or "archivo"
    ascii_ = limpio.encode("ascii", "replace").decode().replace("?", "_")
    modo = "inline" if inline else "attachment"
    return f"{modo}; filename=\"{ascii_}\"; filename*=UTF-8''{quote(limpio, safe='')}"


@router.get(
    "/conversaciones/{id}/mensajes/{mensaje_id}/medio",
    response_class=Response,
    responses={200: {"content": {"application/octet-stream": {}}, "description": "Los bytes del archivo"}},
)
async def medio(request: Request, conversation_id: IdConversacion, mensaje_id: IdMensaje):
    """El archivo (imagen, video, audio, sticker o documento) que mandó la persona en un mensaje ENTRANTE de
    esta conversación, para verlo en la consola (spec 048). Se baja en el momento: de Meta o, si el número es
    de YCloud, de su enlace (spec 051). Se guarda unos minutos en memoria y no expone el token, la clave ni
    la URL del proveedor. 404 `medio_no_disponible`, 413 `medio_excedido`, 503 si el canal no está
    configurado."""
    actor = await principal(request)
    servicio = MedioDeConsola(
        request.app.state.almacen,
        request.app.state.canal_medios,
        request.app.state.cache_medios,
        request.app.state.ycloud_medios,
    )
    archivo = await servicio.obtener(actor, conversation_id, mensaje_id, run_in_threadpool)
    cabeceras = dict(CABECERAS_SEGURAS)
    if archivo.nombre or not archivo.inline:
        cabeceras["Content-Disposition"] = _disposicion(archivo.nombre, archivo.inline)
    return Response(archivo.datos, media_type=archivo.mime_seguro, headers=cabeceras)


@router.post(
    "/conversaciones/{id}/atencion",
    response_model=EstadoAtencion,
    responses={202: {"model": EstadoAtencion}},
)
async def atencion(
    request: Request, response: Response, conversation_id: IdConversacion, body: ComandoAtencion
):
    """TOMAR, DEVOLVER o CERRAR. Al TOMAR con la ventana de 24 h abierta llegan `subject_ref` y
    `authorization_ref` para responder. Con la ventana cerrada solo llegan si la persona pidió hablar con
    alguien (la conversación esperaba a una persona, o este mismo responsable la tomó desde ahí): autorizan
    únicamente plantillas aprobadas de servicio, por 24 h desde esa toma (spec 011). `window_until` puede
    estar en el pasado y aun así venir `authorization_ref`."""
    actor = await principal(request, escritura=True)
    result = await run_in_threadpool(
        Atencion(request.app.state.almacen).comando,
        actor,
        conversation_id,
        body,
        request.headers.get("Idempotency-Key", ""),
    )
    if result.state == "PENDIENTE_HUMANO":
        response.status_code = 202
    return result


@router.post("/conversaciones/{id}/mensajes", response_model=ResultadoEnvio, status_code=202)
async def enviar(request: Request, conversation_id: IdConversacion, body: SolicitudEnvio):
    actor = await principal(request, escritura=True)
    return await run_in_threadpool(
        Bandeja(request.app.state.almacen).enviar,
        actor,
        conversation_id,
        body,
        request.headers.get("Idempotency-Key", ""),
    )
