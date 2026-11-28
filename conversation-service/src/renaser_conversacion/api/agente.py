"""API del agente con IA para la consola y el CRM (spec 041, FR-53, FR-69, FR-70).

Solo lectura y sin textos de mensajes ni teléfonos: lo que el agente HIZO (herramienta, estado, motivo), su
estado por número y sus mediciones. Mismos permisos y mismo cursor que `/v1/historial`: `chat:read` para
las acciones y el estado, `metrics:read` para las mediciones.
"""

from datetime import datetime
from typing import Annotated, Literal

from fastapi import APIRouter, Query, Request
from pydantic import BaseModel
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.acceso import principal
from renaser_conversacion.dominio.bandeja import Bandeja
from renaser_conversacion.dominio.contratos import IdNuevo
from renaser_conversacion.dominio.historial import MAX_CUENTAS
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, digest
from renaser_conversacion.infraestructura.autenticacion import Autenticacion

router = APIRouter(prefix="/v1/agente")


class AccionDelAgente(BaseModel):
    action_id: IdNuevo
    account_id: IdNuevo
    conversation_id: IdNuevo
    tool: str
    status: Literal["EJECUTADA", "RECHAZADA", "PENDIENTE"]
    reason: str | None = None
    params: dict
    occurred_at: datetime


class PaginaAcciones(BaseModel):
    items: list[AccionDelAgente]
    next_cursor: str | None = None


class UltimaMedicion(BaseModel):
    result: Literal["MODELO", "RESPALDO", "DESCARTADO"]
    reason: str | None = None
    occurred_at: datetime


class NumeroConAgente(BaseModel):
    account_id: IdNuevo
    agent_enabled: bool
    wait_seconds: int
    daily_limit: int
    last: UltimaMedicion | None = None


class EstadoDelAgente(BaseModel):
    mode: Literal["apagado", "real", "falso"]
    accounts: list[NumeroConAgente]


class MedicionesDelAgente(BaseModel):
    account_id: IdNuevo
    since: datetime
    until: datetime
    turns: int
    model: int
    fallback: int
    discarded: int
    fallback_pct: float
    saturated_pct: float
    p50_ms: int | None = None
    p95_ms: int | None = None
    reasons: dict[str, int]


def _ambito(conn, cuenta_id) -> str:
    fila = conn.execute("SELECT ambito FROM cuenta_canal WHERE id=%s", (cuenta_id,)).fetchone()
    if not fila:
        raise ErrorDominio("cuenta_no_disponible", "Cuenta no disponible", 404)
    return fila["ambito"]


def acciones(
    almacen, actor: dict, interlocutor: str, cuentas: list, desde, hasta, limite: int, cursor
) -> dict:
    cuentas = list(dict.fromkeys(cuentas))
    if not 1 <= len(cuentas) <= MAX_CUENTAS:
        raise ErrorDominio("cuentas_invalidas", f"Indique de 1 a {MAX_CUENTAS} cuentas", 422)
    bandeja = Bandeja(almacen)
    contexto = digest(
        {
            "actor": str(actor["id"]),
            "tipo": "agente_acciones",
            "persona": interlocutor,
            "cuentas": sorted(str(c) for c in cuentas),
            "desde": str(desde),
            "hasta": str(hasta),
        }
    )
    posicion = bandeja._posicion(cursor, contexto)
    if posicion is not None and not (isinstance(posicion, list) and len(posicion) == 2):
        raise ErrorDominio("cursor_invalido", "Cursor inválido", 422)
    with almacen.conexion() as conn:
        ambito = _ambito(conn, cuentas[0])
        for cuenta_id in cuentas:
            # Una cuenta ajena o sin permiso es 404, como en el historial: no se revela que existe.
            if _ambito(conn, cuenta_id) != ambito:
                raise ErrorDominio("cuenta_no_disponible", "Cuenta no disponible", 404)
            Autenticacion.vigente(conn, actor, "chat:read", cuenta_id, ambito)
        filas = conn.execute(
            """SELECT a.id,a.cuenta_id,a.conversacion_id,a.herramienta,a.estado,a.motivo,a.parametros,
            a.created_at FROM agente_accion a JOIN conversacion c ON c.id=a.conversacion_id
            JOIN identidad_canal i ON i.id=c.identidad_id
            WHERE a.ambito=%s AND a.cuenta_id=ANY(%s) AND i.interlocutor=%s
            AND (%s::timestamptz IS NULL OR a.created_at>=%s) AND (%s::timestamptz IS NULL OR a.created_at<%s)
            AND (%s::timestamptz IS NULL OR (a.created_at,a.id::text)<(%s::timestamptz,%s::text))
            ORDER BY a.created_at DESC,a.id::text DESC LIMIT %s""",
            (
                ambito,
                cuentas,
                interlocutor,
                desde,
                desde,
                hasta,
                hasta,
                *([posicion[0], posicion[0], posicion[1]] if posicion else [None] * 3),
                limite + 1,
            ),
        ).fetchall()
    pagina, siguiente = filas[:limite], None
    if len(filas) > limite:
        u = pagina[-1]
        siguiente = bandeja._cursor(contexto, [u["created_at"].isoformat(), str(u["id"])])
    return {
        "items": [
            {
                "action_id": f["id"],
                "account_id": f["cuenta_id"],
                "conversation_id": f["conversacion_id"],
                "tool": f["herramienta"],
                "status": f["estado"],
                "reason": f["motivo"],
                "params": f["parametros"],
                "occurred_at": f["created_at"],
            }
            for f in reversed(pagina)
        ],
        "next_cursor": siguiente,
    }


def estado(almacen, actor: dict) -> dict:
    with almacen.conexion() as conn:
        propias = [
            f
            for f in conn.execute(
                """SELECT id,ambito,agente_ia,agente_espera_s,agente_tope_dia FROM cuenta_canal
                WHERE proveedor='whatsapp' ORDER BY created_at"""
            ).fetchall()
            if _con_permiso(conn, actor, "chat:read", f)
        ]
        numeros = []
        for f in propias:
            ultima = conn.execute(
                """SELECT resultado,motivo,created_at FROM agente_medicion WHERE cuenta_id=%s
                ORDER BY created_at DESC LIMIT 1""",
                (f["id"],),
            ).fetchone()
            numeros.append(
                {
                    "account_id": f["id"],
                    "agent_enabled": f["agente_ia"],
                    "wait_seconds": f["agente_espera_s"],
                    "daily_limit": f["agente_tope_dia"],
                    "last": {
                        "result": ultima["resultado"],
                        "reason": ultima["motivo"],
                        "occurred_at": ultima["created_at"],
                    }
                    if ultima
                    else None,
                }
            )
    return {"mode": almacen.settings.agente_modo, "accounts": numeros}


def _ultima(fila: dict | None) -> dict | None:
    if not fila:
        return None
    return {"result": fila["resultado"], "reason": fila["motivo"], "occurred_at": fila["created_at"]}


def _con_permiso(conn, actor: dict, scope: str, cuenta: dict) -> bool:
    try:
        Autenticacion.vigente(conn, actor, scope, cuenta["id"], cuenta["ambito"])
    except ErrorDominio:
        return False
    return True


def mediciones(almacen, actor: dict, cuenta_id, desde, hasta) -> dict:
    hasta = hasta or ahora()
    desde = desde or hasta.replace(hour=0, minute=0, second=0, microsecond=0)
    if desde >= hasta:
        raise ErrorDominio("periodo_invalido", "Periodo inválido", 422)
    with almacen.conexion() as conn:
        ambito = _ambito(conn, cuenta_id)
        Autenticacion.vigente(conn, actor, "metrics:read", cuenta_id, ambito)
        p = {"c": cuenta_id, "d": desde, "h": hasta}
        res = conn.execute(
            """SELECT count(*) FILTER (WHERE resultado='MODELO') AS modelo,
            count(*) FILTER (WHERE resultado='RESPALDO') AS respaldo,
            count(*) FILTER (WHERE resultado='DESCARTADO') AS descartado,
            count(*) FILTER (WHERE resultado='RESPALDO' AND motivo='saturado') AS saturado,
            percentile_disc(0.5) WITHIN GROUP (ORDER BY ms_total)
              FILTER (WHERE resultado<>'DESCARTADO') AS p50,
            percentile_disc(0.95) WITHIN GROUP (ORDER BY ms_total)
              FILTER (WHERE resultado<>'DESCARTADO') AS p95
            FROM agente_medicion WHERE cuenta_id=%(c)s AND created_at>=%(d)s AND created_at<%(h)s""",
            p,
        ).fetchone()
        motivos = conn.execute(
            """SELECT motivo,count(*) AS n FROM agente_medicion WHERE cuenta_id=%(c)s AND created_at>=%(d)s
            AND created_at<%(h)s AND resultado='RESPALDO' AND motivo IS NOT NULL GROUP BY motivo""",
            p,
        ).fetchall()
    turnos = res["modelo"] + res["respaldo"]
    return {
        "account_id": cuenta_id,
        "since": desde,
        "until": hasta,
        "turns": turnos,
        "model": res["modelo"],
        "fallback": res["respaldo"],
        "discarded": res["descartado"],
        "fallback_pct": round(100 * res["respaldo"] / turnos, 1) if turnos else 0.0,
        "saturated_pct": round(100 * res["saturado"] / turnos, 1) if turnos else 0.0,
        "p50_ms": res["p50"],
        "p95_ms": res["p95"],
        "reasons": {m["motivo"]: m["n"] for m in motivos},
    }


@router.get("/acciones", response_model=PaginaAcciones)
async def lo_que_hizo_el_agente(
    request: Request,
    interlocutor: Annotated[str, Query(pattern=r"^[0-9]{5,20}$")],
    cuentas: Annotated[list[IdNuevo], Query(description="Los números de la marca; repetir el parámetro.")],
    desde: datetime | None = None,
    hasta: datetime | None = None,
    limit: Annotated[int, Query(ge=1, le=100)] = 50,
    cursor: Annotated[str | None, Query(max_length=2048)] = None,
):
    actor = await principal(request)
    return await run_in_threadpool(
        acciones, request.app.state.almacen, actor, interlocutor, cuentas, desde, hasta, limit, cursor
    )


@router.get("/estado", response_model=EstadoDelAgente)
async def estado_del_agente(request: Request):
    actor = await principal(request)
    return await run_in_threadpool(estado, request.app.state.almacen, actor)


@router.get("/mediciones", response_model=MedicionesDelAgente)
async def mediciones_del_agente(
    request: Request, account_id: IdNuevo, desde: datetime | None = None, hasta: datetime | None = None
):
    actor = await principal(request)
    return await run_in_threadpool(mediciones, request.app.state.almacen, actor, account_id, desde, hasta)
