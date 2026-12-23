"""Números de WhatsApp del bot (spec 025). El token nunca sale por estas rutas."""

from datetime import datetime
from typing import Annotated, Literal
from uuid import UUID

from fastapi import APIRouter, Header, Request
from pydantic import BaseModel, ConfigDict, Field, field_validator
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.acceso import principal
from renaser_conversacion.dominio.modelos import ErrorDominio
from renaser_conversacion.dominio.numeros import Numeros

router = APIRouter(prefix="/v1")

Proposito = Literal["VENTAS", "EVENTOS", "SEGUIMIENTO", "SOPORTE"]


class ArchivoDelAsistente(BaseModel):
    """Referencia a un archivo del almacén del CRM. El bot no guarda bytes ni los envía (spec 038, D-09)."""

    model_config = ConfigDict(extra="forbid")
    clave: str = Field(min_length=1, max_length=512)
    nombre: str = Field(min_length=1, max_length=200)
    mime: str = Field(min_length=1, max_length=100)
    bytes: int = Field(ge=0, le=64 * 1024 * 1024)


class NotaDeVoz(ArchivoDelAsistente):
    id: str = Field(min_length=1, max_length=64)
    etiqueta: str | None = Field(default=None, min_length=1, max_length=60)


class Numero(BaseModel):
    id: UUID
    phone_number_id: str | None = None
    nombre: str | None
    numero_visible: str | None
    proposito: Proposito
    bienvenida: str | None = None
    guia: str | None = None
    asistente_nombre: str | None = None
    asistente_tono: str | None = None
    asistente_foto: ArchivoDelAsistente | None = None
    asistente_notas_voz: list[NotaDeVoz] = Field(default_factory=list, max_length=5)
    agente_ia: bool = False
    agente_espera_s: int = 8
    agente_tope_dia: int = 20
    agente_instrucciones: str | None = None
    primera_espera_s: int = 0
    cierre: str | None = None
    palabras_activacion: list[str] = Field(default_factory=list, max_length=50)
    pausa_celular_min: int | None = None
    espera_humano_s: int = 0
    espera_seguimiento_s: int = 0
    estado: Literal["POR_CONECTAR", "ACTIVO", "PAUSADO", "DESCONECTADO"]
    principal: bool
    coexistencia: bool
    ultimo_aviso: datetime | None = None
    revision: int


class PaginaNumeros(BaseModel):
    items: list[Numero]


class Conexion(BaseModel):
    model_config = ConfigDict(extra="forbid")
    code: str = Field(min_length=8, max_length=1024)
    waba_id: str = Field(pattern=r"^[0-9]{5,20}$")
    phone_number_id: str | None = Field(
        default=None,
        pattern=r"^[0-9]{5,20}$",
        description="Opcional; si la WABA tiene varios números, cuál conectar.",
    )


class CambioNumero(BaseModel):
    model_config = ConfigDict(extra="forbid")
    nombre: str | None = Field(default=None, min_length=1, max_length=60)
    numero_visible: str | None = Field(default=None, pattern=r"^[1-9][0-9]{7,14}$")
    proposito: Proposito | Literal["MARCA"] | None = Field(
        default=None, description="`MARCA` es el nombre anterior de `VENTAS`: se acepta y se guarda `VENTAS`."
    )
    bienvenida: str | None = Field(default=None, max_length=600)
    guia: str | None = Field(default=None, max_length=4000)
    asistente_nombre: str | None = Field(default=None, min_length=1, max_length=40)
    asistente_tono: str | None = Field(default=None, min_length=1, max_length=60)
    asistente_foto: ArchivoDelAsistente | None = None
    asistente_notas_voz: list[NotaDeVoz] | None = Field(default=None, max_length=5)
    agente_ia: bool | None = Field(
        default=None, description="Enciende o apaga el agente con IA de este número."
    )
    agente_espera_s: int | None = Field(default=None, ge=3, le=15)
    agente_tope_dia: int | None = Field(default=None, ge=1, le=100)
    agente_instrucciones: str | None = Field(default=None, max_length=3000)
    primera_espera_s: int | None = Field(
        default=None, ge=0, le=600, description="Segundos que espera el bot antes de contestar un chat nuevo."
    )
    cierre: str | None = Field(
        default=None, min_length=1, max_length=300, description="Mensaje que sigue a la primera respuesta."
    )
    palabras_activacion: list[Annotated[str, Field(min_length=2, max_length=60)]] | None = Field(
        default=None,
        max_length=50,
        description="Si tiene palabras, el bot solo responde mensajes del evento; vacía, responde todo.",
    )
    pausa_celular_min: int | None = Field(
        default=None,
        ge=1,
        le=10080,
        description="Minutos que el bot calla un chat cuando el dueño contesta desde el celular; null: 12 h.",
    )
    espera_humano_s: int | None = Field(
        default=None,
        ge=0,
        le=7200,
        description="Bot de respaldo: tiempo para que conteste la persona; 0 apaga.",
    )
    espera_seguimiento_s: int | None = Field(
        default=None,
        ge=0,
        le=3600,
        description="Bot de respaldo: espera si el bot ya conversa y nadie entró.",
    )
    estado: Literal["ACTIVO", "PAUSADO"] | None = Field(
        default=None, description="Solo pausar o reanudar; DESCONECTADO y POR_CONECTAR los fija el sistema."
    )

    @field_validator("proposito")
    @classmethod
    def _marca_es_ventas(cls, valor):
        return "VENTAS" if valor == "MARCA" else valor


class PuntoComprobacion(BaseModel):
    clave: Literal[
        "token", "app_suscrita", "conectado", "coexistencia", "calidad", "plantillas", "ultimo_aviso"
    ]
    ok: bool
    detalle: str = Field(max_length=300, description="Qué falta, en español; sin secretos.")


class ResultadoComprobacion(BaseModel):
    listo: bool = Field(description="token, app_suscrita y conectado en verde")
    puntos: list[PuntoComprobacion]


def _numeros(request: Request) -> Numeros:
    app = request.app
    return Numeros(app.state.almacen, app.state.settings, app.state.registro)


@router.get("/numeros", response_model=PaginaNumeros)
async def listar_numeros(request: Request):
    """Los números de WhatsApp de las cuentas del actor (scope `chat:read`)."""
    actor = await principal(request)
    return await run_in_threadpool(_numeros(request).listar, actor)


@router.post("/numeros/conectar", response_model=Numero, status_code=201)
async def conectar_numero(
    request: Request,
    body: Conexion,
    clave: Annotated[str | None, Header(alias="Idempotency-Key", max_length=128)] = None,
):
    """Cambia el `code` del registro integrado por el token del negocio y da de alta el número.

    Idempotente por `phone_number_id`: si el número ya existe, actualiza el token y devuelve el mismo número.
    Suscribe la app a la WABA. No llama `/register` (coexistencia). Scope `numeros:admin`."""
    actor = await principal(request, escritura=True)
    return await run_in_threadpool(_numeros(request).conectar, actor, body.model_dump(), clave or "")


@router.patch("/numeros/{numero_id}", response_model=Numero)
async def editar_numero(
    request: Request,
    numero_id: UUID,
    body: CambioNumero,
    if_match: Annotated[int | None, Header(alias="If-Match")] = None,
):
    """Edita nombre, número visible, propósito, bienvenida, guía, asistente o pausa/reanuda
    (scope `numeros:admin`).
    `If-Match` lleva la `revision` leída."""
    actor = await principal(request, escritura=True)
    if if_match is None:
        raise ErrorDominio("revision_requerida", "If-Match con la revisión del número es obligatorio", 422)
    cambios = body.model_dump(exclude_unset=True)
    if "asistente_notas_voz" in cambios and cambios["asistente_notas_voz"] is None:
        cambios["asistente_notas_voz"] = []
    if "palabras_activacion" in cambios and cambios["palabras_activacion"] is None:
        cambios["palabras_activacion"] = []
    if any(
        cambios[c] is None
        for c in (
            "nombre",
            "numero_visible",
            "proposito",
            "estado",
            "agente_ia",
            "agente_espera_s",
            "agente_tope_dia",
            "primera_espera_s",
            "palabras_activacion",
            "espera_humano_s",
            "espera_seguimiento_s",
        )
        if c in cambios
    ):
        raise ErrorDominio("peticion_invalida", "Ese campo no admite null", 422)
    return await run_in_threadpool(_numeros(request).editar, actor, numero_id, cambios, if_match)


@router.post("/numeros/{numero_id}/comprobar", response_model=ResultadoComprobacion)
async def comprobar_numero(request: Request, numero_id: UUID):
    """Revisa en Meta (solo lectura) si el número está bien conectado (scope `chat:read`)."""
    actor = await principal(request)
    return await run_in_threadpool(_numeros(request).comprobar, actor, numero_id)


class ComponentePlantilla(BaseModel):
    """Un componente tal como lo pide Graph (`BODY`, `BUTTONS`…). Se pasa a Meta sin tocarlo."""

    model_config = ConfigDict(extra="allow")
    type: str = Field(max_length=20)


class PlantillaNueva(BaseModel):
    """La plantilla en la forma de Graph (`POST /{waba}/message_templates`)."""

    model_config = ConfigDict(extra="forbid")
    name: str = Field(pattern=r"^[a-z0-9_]{1,512}$")
    language: str = Field(min_length=2, max_length=10)
    category: Literal["UTILITY", "MARKETING", "AUTHENTICATION"]
    components: list[ComponentePlantilla] = Field(min_length=1, max_length=10)


class PlantillaCreada(BaseModel):
    id: str
    status: str


@router.get("/numeros/{numero_id}/plantillas")
async def plantillas_del_numero(request: Request, numero_id: UUID):
    """Las plantillas de la cuenta de WhatsApp de este número, leídas en Meta con el token de esa cuenta
    (scope `chat:read`). `items` va como lo entrega Graph."""
    actor = await principal(request)
    return await run_in_threadpool(_numeros(request).plantillas, actor, numero_id)


@router.post("/numeros/{numero_id}/plantillas", response_model=PlantillaCreada, status_code=201)
async def crear_plantilla_del_numero(request: Request, numero_id: UUID, body: PlantillaNueva):
    """Manda una plantilla a revisión en la cuenta de WhatsApp de este número, con el token de esa cuenta
    (scope `numeros:admin`). El token nunca sale por aquí."""
    actor = await principal(request, escritura=True)
    return await run_in_threadpool(
        _numeros(request).crear_plantilla, actor, numero_id, body.model_dump(exclude_none=True)
    )
