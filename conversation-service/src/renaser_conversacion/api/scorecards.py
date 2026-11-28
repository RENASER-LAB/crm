"""Las calificaciones del coach en la API (spec 043, R24). Solo lectura: delega en la lectura.

`/v1/scorecards` y la de una conversación son para la consola; `/v1/coach/resumen-semana` es para el CRM
(permiso `crm:coach`) y no trae teléfonos ni texto de mensajes.
"""

from datetime import date, timedelta
from typing import Annotated
from uuid import UUID

from fastapi import APIRouter, Path, Query, Request
from pydantic import BaseModel, Field
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.acceso import principal
from renaser_conversacion.dominio.contratos import IdNuevo
from renaser_conversacion.dominio.modelos import ahora
from renaser_conversacion.dominio.presupuesto import LIMA
from renaser_conversacion.infraestructura.scorecards_lectura import ScorecardsLectura

router = APIRouter(prefix="/v1")


class Calificacion(BaseModel):
    id: IdNuevo
    conversation_id: IdNuevo
    account_id: IdNuevo
    hasta_secuencia: int
    total: int | None = Field(description="0 a 100; nulo si ningún criterio se evaluó")
    evaluados: int = Field(ge=0, le=10, description="Cuántos de los 10 criterios se calificaron")
    criterios: dict[str, int | None]
    vetos: list[str]
    momento_clave: str | None = None
    mejoras: list[str]
    proveedor: str | None = None
    ganadora: bool
    calificada_en: str


class Promedio(BaseModel):
    calificadas: int
    total: float | None = None


class PromedioPorNumero(Promedio):
    account_id: IdNuevo


class PromedioPorSemana(Promedio):
    semana: date = Field(description="El lunes de la semana (hora de Lima)")


class PaginaCalificaciones(BaseModel):
    items: list[Calificacion]
    promedios: Promedio
    por_numero: list[PromedioPorNumero]
    por_semana: list[PromedioPorSemana]


class MejoraFrecuente(BaseModel):
    texto: str
    veces: int


class TurnoBorrador(BaseModel):
    rol: str
    texto: str


class Ganadora(BaseModel):
    id: IdNuevo
    total: int
    borrador: list[TurnoBorrador] = Field(description="Texto ya limpio: sin teléfonos, documentos ni correos")
    huella: str


class ResumenSemana(BaseModel):
    desde: date
    hasta: date
    calificadas: int
    promedio_total: float | None = None
    con_veto: int
    por_criterio: dict[str, float | None]
    vetos: dict[str, int]
    mejoras_frecuentes: list[MejoraFrecuente]
    ganadoras: list[Ganadora]


def _fila(f: dict) -> Calificacion:
    return Calificacion(
        id=f["id"],
        conversation_id=f["conversacion_id"],
        account_id=f["cuenta_id"],
        hasta_secuencia=f["hasta_secuencia"],
        total=f["puntaje_total"],
        evaluados=f["evaluados"],
        criterios=f["puntaje_por_criterio"],
        vetos=f["vetos"],
        momento_clave=f["momento_clave"],
        mejoras=f["mejoras"],
        proveedor=f["proveedor"],
        ganadora=f["ganadora"],
        calificada_en=f["calificada_en"].isoformat(),
    )


def _media(valor) -> float | None:
    return None if valor is None else round(float(valor), 1)


@router.get("/scorecards", response_model=PaginaCalificaciones)
async def lista(
    request: Request,
    account_id: IdNuevo | None = None,
    marca_id: UUID | None = None,
    semana: Annotated[date | None, Query(description="Cualquier día de la semana que se quiere ver")] = None,
    limit: Annotated[int, Query(ge=1, le=100)] = 50,
):
    """Calificaciones y promedios por número y por semana; por marca o por número."""
    actor = await principal(request)
    datos = await run_in_threadpool(
        ScorecardsLectura(request.app.state.almacen).lista, actor, account_id, marca_id, semana, limit
    )
    return PaginaCalificaciones(
        items=[_fila(f) for f in datos["items"]],
        promedios=Promedio(
            calificadas=datos["promedios"]["calificadas"], total=_media(datos["promedios"]["total"])
        ),
        por_numero=[
            PromedioPorNumero(
                account_id=f["account_id"], calificadas=f["calificadas"], total=_media(f["total"])
            )
            for f in datos["por_numero"]
        ],
        por_semana=[
            PromedioPorSemana(semana=f["semana"], calificadas=f["calificadas"], total=_media(f["total"]))
            for f in datos["por_semana"]
        ],
    )


@router.get("/conversaciones/{id}/scorecard", response_model=Calificacion)
async def de_conversacion(request: Request, conversation_id: Annotated[IdNuevo, Path(alias="id")]):
    """La última calificación de la conversación; 404 si todavía no se calificó."""
    actor = await principal(request)
    fila = await run_in_threadpool(
        ScorecardsLectura(request.app.state.almacen).de_conversacion, actor, conversation_id
    )
    return _fila(fila)


@router.get("/coach/resumen-semana", response_model=ResumenSemana)
async def resumen_semana(
    request: Request,
    marca_id: UUID | None = None,
    desde: date | None = None,
    hasta: date | None = None,
    incluir_ganadoras: Annotated[
        bool, Query(description="Agrega los borradores de conversaciones ganadoras")
    ] = False,
):
    """Los agregados de la semana para el informe del CRM, sin teléfonos ni texto de mensajes (permiso
    `crm:coach`). Sin fechas, los últimos 7 días de Lima."""
    actor = await principal(request)
    hasta = hasta or ahora().astimezone(LIMA).date()
    desde = desde or hasta - timedelta(days=6)
    r = await run_in_threadpool(
        ScorecardsLectura(request.app.state.almacen).resumen, actor, marca_id, desde, hasta, incluir_ganadoras
    )
    return ResumenSemana(
        desde=desde,
        hasta=hasta,
        calificadas=r["total"]["calificadas"],
        promedio_total=_media(r["total"]["promedio"]),
        con_veto=r["total"]["con_veto"],
        por_criterio={k: _media(v) for k, v in r["por_criterio"].items()},
        vetos=r["vetos"],
        mejoras_frecuentes=[MejoraFrecuente(texto=m["texto"], veces=m["veces"]) for m in r["mejoras"]],
        ganadoras=[
            Ganadora(
                id=f["id"],
                total=f["puntaje_total"],
                huella=b.huella,
                borrador=[TurnoBorrador(rol=t.rol, texto=t.texto) for t in b.turnos],
            )
            for f, b in r["ganadoras"]
        ],
    )
