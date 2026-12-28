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
    CambioMarcas,
    ComandoAtencion,
    ConsultaVigentes,
    ConversacionesVigentes,
    EstadoAtencion,
    IdNuevo,
    MarcasConversacion,
    MensajeListado,
    NoLeidasDeCuenta,
    PermisoDeArchivos,
    ResultadoEnvio,
    ResumenConversacion,
    SeguirSinEsperar,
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
    no_leidas_por_cuenta: list[NoLeidasDeCuenta] = Field(
        default_factory=list,
        description="Globos de los números: conversaciones sin leer ni archivar, con cualquier filtro.",
    )
    archivadas_total: int | None = Field(
        default=None, ge=0, description="Conversaciones archivadas de la cuenta elegida o de todas."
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
        Literal["excluir", "solo", "todos"],
        Query(
            description="Postulantes de EX: `excluir` los oculta salvo que esperen a una persona; "
            "`solo` muestra únicamente sus conversaciones; `todos` no los distingue."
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
    no_leidas: Annotated[bool, Query(description="Solo las que faltan leer (spec 052).")] = False,
    archivadas: Annotated[
        bool | None, Query(description="Solo las archivadas o solo las que no; sin él, todas.")
    ] = None,
    telefonos: Annotated[
        str | None,
        Query(
            pattern="^[0-9]{5,20}(,[0-9]{5,20})*$",
            max_length=2100,
            description="Con `search`: teléfonos separados por comas que quien llama ya sabe que coinciden "
            "(sus contactos con ese nombre).",
        ),
    ] = None,
):
    """Primero las fijadas y después por último mensaje. `search` sin letras busca un teléfono; con letras, en
    el nombre, el usuario y, desde 3 letras, en los mensajes, sin distinguir tildes ni mayúsculas."""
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
        no_leidas,
        archivadas,
        telefonos.split(",") if telefonos else None,
    )


@router.patch("/conversaciones/{id}/marcas", response_model=MarcasConversacion)
async def marcas(request: Request, conversation_id: IdConversacion, body: CambioMarcas):
    """Marcar como leída o no leída, archivar o fijar (spec 052). Es común al equipo y no sube la
    revisión de la conversación ni cambia lo que hace el bot. Un mensaje nuevo de la persona la desarchiva."""
    actor = await principal(request, escritura=True)
    return await run_in_threadpool(Bandeja(request.app.state.almacen).marcar, actor, conversation_id, body)


@router.get("/conversaciones/{id}/mensajes", response_model=PaginaMensajes)
async def mensajes(
    request: Request, conversation_id: IdConversacion, limit: Limite = 100, cursor: Cursor = None
):
    actor = await principal(request)
    return await run_in_threadpool(
        Bandeja(request.app.state.almacen).mensajes, actor, conversation_id, limit, cursor
    )


@router.get("/conversaciones/{id}/archivos", response_model=PermisoDeArchivos)
async def permiso_de_archivos(request: Request, conversation_id: IdConversacion):
    """Si ahora se le puede mandar un archivo a esta persona (spec 053): solo WhatsApp, con la ventana de 24 h
    abierta y sin baja. El CRM lo pregunta antes de aceptar la subida."""
    actor = await principal(request)
    return await run_in_threadpool(
        Bandeja(request.app.state.almacen).permiso_de_archivos, actor, conversation_id
    )


@router.post("/conversaciones/vigentes", response_model=ConversacionesVigentes)
async def vigentes(request: Request, body: ConsultaVigentes):
    """De las conversaciones consultadas, las que siguen en el historial (spec 053). El CRM borra los archivos
    que mandó a las que ya no están."""
    actor = await principal(request, escritura=True)
    return await run_in_threadpool(Bandeja(request.app.state.almacen).vigentes, actor, body.ids)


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
    if archivo.clase:
        # El CRM solo guarda stickers en su colección. Sin esta cabecera sabe que el bot es el anterior.
        cabeceras["X-Medio-Clase"] = archivo.clase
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
    `authorization_ref` para responder. Con la ventana cerrada, si la persona escribió alguna vez, también
    llegan, pero autorizan únicamente plantillas aprobadas de servicio, por 24 h (specs 011 y 052): nunca
    texto libre ni campañas, y una baja lo impide. `window_until` puede estar en el pasado y aun así venir
    `authorization_ref`."""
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


@router.post("/conversaciones/{id}/mensajes/{mensaje_id}/seguir", response_model=ResultadoEnvio)
async def seguir_sin_esperar(
    request: Request, conversation_id: IdConversacion, mensaje_id: IdMensaje, body: SeguirSinEsperar
):
    """Dejar de esperar la confirmación de un mensaje del equipo que lleva 2 minutos sin saberse si salió
    (`dudoso_desde`, spec 053). No lo vuelve a mandar: deja salir lo que espera detrás y permite devolver el
    chat al bot. Solo quien atiende el chat; queda en la auditoría. Si WhatsApp avisa después, el estado del
    mensaje se corrige. Repetirlo no cambia nada."""
    actor = await principal(request, escritura=True)
    envio = await run_in_threadpool(
        Atencion(request.app.state.almacen).seguir_sin_esperar,
        actor,
        conversation_id,
        mensaje_id,
        body.operador_id,
    )
    return Bandeja.resultado(envio)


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
