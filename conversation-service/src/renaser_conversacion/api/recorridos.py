"""Recorridos por campaña de una conversación, para depurar desde la consola (spec 012), y los flujos del
recorrido que el panel simula, ejecuta y revisa (spec 039, R4)."""

from datetime import datetime
from typing import Annotated, Literal
from uuid import UUID

from fastapi import APIRouter, Header, Query, Request
from pydantic import BaseModel, ConfigDict, Field
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.acceso import principal
from renaser_conversacion.dominio.atencion import cargar_conversacion
from renaser_conversacion.dominio.contratos import IdNuevo, RecorridoConversacion
from renaser_conversacion.dominio.flujos_recorrido import FlujosRecorrido
from renaser_conversacion.dominio.publicaciones import vigente_en_ambito

router = APIRouter(prefix="/v1")


class ListaRecorridos(BaseModel):
    items: list[RecorridoConversacion]


def _listar(almacen, actor, conversation_id) -> ListaRecorridos:
    with almacen.conexion() as conn:
        cargar_conversacion(conn, actor, conversation_id, "chat:read")
        filas = conn.execute(
            "SELECT * FROM recorrido WHERE conversacion_id=%s ORDER BY created_at, id", (conversation_id,)
        ).fetchall()
    return ListaRecorridos(
        items=[
            RecorridoConversacion(
                recorrido_id=f["id"],
                conversation_id=f["conversacion_id"],
                campana_id=f["campana_id"],
                version=f["version"],
                paso=f["paso"],
                estado_canonico=f["estado_canonico"],
                abierto=f["abierto"],
                motivo_cierre=f["motivo_cierre"],
                datos=f["datos"],
                actualizado_en=f["actualizado_en"],
            )
            for f in filas
        ]
    )


@router.get("/recorridos", response_model=ListaRecorridos)
async def recorridos(request: Request, conversation_id: IdNuevo):
    """Los recorridos por campaña de una conversación (uno abierto como máximo), del más antiguo al más
    reciente. Scope `chat:read`."""
    actor = await principal(request)
    return await run_in_threadpool(_listar, request.app.state.almacen, actor, conversation_id)


# ---- Flujos del recorrido (spec 039, R4) ------------------------------------------------------------------
TipoPasoFlujo = Literal[
    "ESPERAR",
    "CONDICION",
    "ENVIAR_TEXTO",
    "ENVIAR_PLANTILLA",
    "ENVIAR_PASO",
    "ENVIAR_BIENVENIDA",
    "MARCAR_ETAPA",
]


class PasoSimulado(BaseModel):
    paso: int = Field(description="Posición del paso en el flujo, contando acciones y condiciones.")
    tipo: TipoPasoFlujo
    rama: Literal["si", "no"] | None = Field(
        description="La rama de una condición a la que pertenece, si es de una."
    )
    en_minutos: int = Field(description="Minutos desde el arranque del flujo hasta este paso.")
    descripcion: str
    resumen: str | None = Field(description="El texto o la plantilla, ya con los datos de la campaña.")
    estado: Literal["SALDRIA", "OMITIDO"]
    motivo: str | None = Field(description="Por qué se omitiría, si se omite.")


class SimulacionFlujo(BaseModel):
    flujo: str
    nombre: str
    activo: bool
    pasos: list[PasoSimulado]


class EjecucionFlujo(BaseModel):
    recorrido_id: UUID
    persona: str = Field(description="El teléfono enmascarado: nunca completo.")
    paso: int
    descripcion: str
    estado: Literal["PENDIENTE", "ENVIADO", "CANCELADO", "OMITIDO", "EVALUADO"]
    motivo: str | None
    hora: datetime = Field(description="Cuándo toca o tocó el paso.")
    prueba: bool


class PaginaEjecuciones(BaseModel):
    items: list[EjecucionFlujo]
    siguiente: int | None = Field(description="El número de la página siguiente; nulo si no hay más.")


class PersonaDelRecorrido(BaseModel):
    recorrido_id: UUID
    nombre: str | None
    telefono_enmascarado: str = Field(description="Nunca el teléfono completo.")


class PersonasDelRecorrido(BaseModel):
    items: list[PersonaDelRecorrido]


class EjecutarFlujo(BaseModel):
    model_config = ConfigDict(extra="forbid")
    recorrido_id: UUID = Field(
        description="La persona del recorrido a la que se le ejecuta el flujo de verdad."
    )


class FlujoEjecutado(BaseModel):
    filas: int = Field(description="Pasos programados; 0 si la misma ejecución ya se había pedido.")


def _flujos(request: Request) -> FlujosRecorrido:
    return FlujosRecorrido(request.app.state.almacen)


def _autorizar(request: Request, actor: dict, campana_id: UUID, scope: str) -> FlujosRecorrido:
    """Quien atiende desde la consola: `followup:read` para ver y simular, `followup:write` para ejecutar de verdad,
    en el ámbito de la campaña. Es lo que tiene la credencial de la consola; `knowledge:publish` es de quien publica
    el contenido (el CRM por su feed) y la consola no lo tiene."""
    flujos = _flujos(request)
    ambito = flujos.ambito_de(campana_id)
    with request.app.state.almacen.conexion() as conn:
        vigente_en_ambito(conn, actor, scope, ambito)
    return flujos


def _simular(request, actor, campana_id, flujo_id):
    return _autorizar(request, actor, campana_id, "followup:read").simular(campana_id, flujo_id)


def _ejecuciones(request, actor, campana_id, flujo_id, pagina):
    return _autorizar(request, actor, campana_id, "followup:read").ejecuciones(campana_id, flujo_id, pagina)


def _personas(request, actor, campana_id):
    return _autorizar(request, actor, campana_id, "followup:read").personas(campana_id)


def _ejecutar(request, actor, campana_id, flujo_id, recorrido_id, clave):
    return _autorizar(request, actor, campana_id, "followup:write").ejecutar(
        campana_id, flujo_id, recorrido_id, clave
    )


@router.post("/recorridos/{campana_id}/flujos/{flujo_id}/simular", response_model=SimulacionFlujo)
async def simular_flujo(request: Request, campana_id: UUID, flujo_id: str):
    """Lo que haría el flujo con una persona imaginaria, paso a paso y con las dos ramas de cada condición.
    No escribe ni envía nada. Scope `followup:read`."""
    actor = await principal(request, escritura=True)
    return await run_in_threadpool(_simular, request, actor, campana_id, flujo_id)


@router.get("/recorridos/{campana_id}/flujos/{flujo_id}/ejecuciones", response_model=PaginaEjecuciones)
async def ejecuciones_de_flujo(
    request: Request, campana_id: UUID, flujo_id: str, pagina: Annotated[int, Query(ge=1)] = 1
):
    """Los pasos del flujo por persona, con su estado y su motivo; el teléfono va enmascarado.
    Scope `followup:read`."""
    actor = await principal(request)
    return await run_in_threadpool(_ejecuciones, request, actor, campana_id, flujo_id, pagina)


@router.post(
    "/recorridos/{campana_id}/flujos/{flujo_id}/ejecutar", response_model=FlujoEjecutado, status_code=202
)
async def ejecutar_flujo(
    request: Request,
    campana_id: UUID,
    flujo_id: str,
    body: EjecutarFlujo,
    clave: Annotated[str | None, Header(alias="Idempotency-Key", max_length=128)] = None,
):
    """«Ejecutar con una persona del recorrido»: programa el flujo de verdad para esa persona, con sus mismas
    reglas por envío. 409 `flujo_apagado` si no está activo en la vigente. Scope `followup:write`."""
    actor = await principal(request, escritura=True)
    return await run_in_threadpool(_ejecutar, request, actor, campana_id, flujo_id, body.recorrido_id, clave)


@router.get("/recorridos/{campana_id}/personas", response_model=PersonasDelRecorrido)
async def personas_del_recorrido(request: Request, campana_id: UUID):
    """Las personas con recorrido abierto en la campaña, para elegir a quién ejecutar un flujo de prueba
    (teléfono enmascarado). Scope `followup:read`."""
    actor = await principal(request)
    return await run_in_threadpool(_personas, request, actor, campana_id)
