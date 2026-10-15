"""Calendario de contacto (spec 012, T028): horario y topes de la cuenta, y las decisiones por persona.

Leer pide `chat:read`; cambiar pide el scope `policy:write`, Idempotency-Key y la revisión esperada.
"""

import base64
from datetime import datetime
from typing import Annotated
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from fastapi import APIRouter, Body, Query, Request
from psycopg.types.json import Jsonb
from pydantic import BaseModel, ValidationError
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.acceso import principal
from renaser_conversacion.dominio.atencion import cargar_conversacion
from renaser_conversacion.dominio.contratos import (
    CalendarioContacto,
    CambioCalendario,
    DecisionCalendario,
    IdNuevo,
)
from renaser_conversacion.dominio.modelos import ErrorDominio, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion

router = APIRouter(prefix="/v1")

CAMPOS = (
    "zona",
    "hora_inicio",
    "hora_fin",
    "tope_comercial_dia",
    "tope_comercial_semana",
    "tope_transaccional_dia",
)


class PaginaDecisiones(BaseModel):
    items: list[DecisionCalendario]
    next_cursor: str | None = None


def _cuenta(conn, actor, account_id, scope):
    cuenta = conn.execute("SELECT * FROM cuenta_canal WHERE id=%s", (account_id,)).fetchone()
    if not cuenta:
        raise ErrorDominio("cuenta_no_disponible", "Cuenta no disponible", 404)
    Autenticacion.vigente(conn, actor, scope, account_id, cuenta["ambito"])
    return cuenta


def _vista(account_id, f) -> CalendarioContacto:
    return CalendarioContacto(
        account_id=account_id,
        zona=f["zona"],
        hora_inicio=f["hora_inicio"],
        hora_fin=f["hora_fin"],
        tope_comercial_dia=f["tope_comercial_dia"],
        tope_comercial_semana=f["tope_comercial_semana"],
        tope_transaccional_dia=f["tope_transaccional_dia"],
        revision=f["revision"],
        actualizado_por=f["actualizado_por"],
        actualizado_en=f["actualizado_en"],
    )


def _leer(almacen, actor, account_id) -> CalendarioContacto:
    with almacen.conexion() as conn:
        _cuenta(conn, actor, account_id, "chat:read")
        # Sin fila se muestran los valores por defecto (la tabla los define); revisión 0 = «aún no guardado».
        f = conn.execute("SELECT * FROM calendario_contacto WHERE cuenta_id=%s", (account_id,)).fetchone()
        if f:
            return _vista(account_id, f)
        return CalendarioContacto(
            account_id=account_id,
            zona="America/Lima",
            hora_inicio="08:00",
            hora_fin="20:00",
            tope_comercial_dia=1,
            tope_comercial_semana=3,
            tope_transaccional_dia=3,
            revision=1,
        )


def _cambiar(almacen, actor, body: CambioCalendario, clave: str) -> CalendarioContacto:
    if not clave or len(clave) > 256:
        raise ErrorDominio("clave_invalida", "Idempotency-Key requerida", 422)
    try:
        ZoneInfo(body.zona)
    except (ZoneInfoNotFoundError, ValueError, OSError):
        raise ErrorDominio("zona_invalida", "Zona horaria desconocida", 422) from None
    with almacen.conexion() as conn:
        cuenta = _cuenta(conn, actor, body.account_id, "policy:write")
        conn.execute("SELECT 1 FROM cuenta_canal WHERE id=%s FOR UPDATE", (cuenta["id"],))
        f = conn.execute(
            "SELECT * FROM calendario_contacto WHERE cuenta_id=%s FOR UPDATE", (cuenta["id"],)
        ).fetchone()
        revision = f["revision"] if f else 1
        quien = (
            "servicio:" + str(actor["id"])
            if actor.get("_servicio")
            else str(actor.get("login") or actor["id"])
        )
        if f and body.expected_revision == revision - 1 and f["actualizado_por"] == quien:
            # Reintento de un cambio ya aplicado: mismo resultado, sin una revisión más.
            if all(f[k] == getattr(body, k) for k in CAMPOS):
                return _vista(cuenta["id"], f)
        if body.expected_revision != revision:
            raise ErrorDominio("revision_obsoleta", "El calendario cambió; vuelva a leerlo", 409)
        valores = [getattr(body, k) for k in CAMPOS]
        if f:
            f = conn.execute(
                """UPDATE calendario_contacto SET zona=%s,hora_inicio=%s,hora_fin=%s,tope_comercial_dia=%s,
                tope_comercial_semana=%s,tope_transaccional_dia=%s,revision=revision+1,actualizado_por=%s,
                actualizado_en=now() WHERE cuenta_id=%s RETURNING *""",
                (*valores, quien, cuenta["id"]),
            ).fetchone()
        else:
            f = conn.execute(
                """INSERT INTO calendario_contacto(cuenta_id,zona,hora_inicio,hora_fin,tope_comercial_dia,
                tope_comercial_semana,tope_transaccional_dia,revision,actualizado_por)
                VALUES(%s,%s,%s,%s,%s,%s,%s,2,%s) RETURNING *""",
                (cuenta["id"], *valores, quien),
            ).fetchone()
        conn.execute(
            "INSERT INTO auditoria(id,ambito,actor,accion,entidad,datos) VALUES(%s,%s,%s,%s,%s,%s)",
            (
                nuevo_id(),
                cuenta["ambito"],
                quien,
                "calendario:cambio",
                str(cuenta["id"]),
                Jsonb({k: str(getattr(body, k)) for k in CAMPOS} | {"revision": f["revision"]}),
            ),
        )
        return _vista(cuenta["id"], f)


def _cursor(en: datetime, id_) -> str:
    return base64.urlsafe_b64encode(f"{en.isoformat()}|{id_}".encode()).decode()


def _desde(cursor: str) -> tuple[datetime, str]:
    try:
        en, id_ = base64.urlsafe_b64decode(cursor.encode()).decode().split("|")
        return datetime.fromisoformat(en), str(id_)
    except (ValueError, UnicodeDecodeError):
        raise ErrorDominio("cursor_invalido", "Cursor inválido", 422) from None


def _decisiones(almacen, actor, account_id, conversation_id, limit, cursor) -> PaginaDecisiones:
    with almacen.conexion() as conn:
        c = cargar_conversacion(conn, actor, conversation_id, "chat:read")
        if c["cuenta_id"] != account_id:
            raise ErrorDominio("conversacion_no_disponible", "Conversación no disponible", 404)
        parametros: list = [c["cuenta_id"], c["interlocutor"]]
        filtro = ""
        if cursor:
            en, id_ = _desde(cursor)
            filtro = "AND (en,id)<(%s,%s)"
            parametros += [en, id_]
        filas = conn.execute(
            f"""SELECT * FROM calendario_decision WHERE cuenta_id=%s AND interlocutor=%s {filtro}
            ORDER BY en DESC, id DESC LIMIT %s""",  # noqa: S608 - el filtro es fijo, los valores van ligados
            (*parametros, limit + 1),
        ).fetchall()
    siguiente = _cursor(filas[limit - 1]["en"], filas[limit - 1]["id"]) if len(filas) > limit else None
    return PaginaDecisiones(
        items=[
            DecisionCalendario(
                decision_id=f["id"],
                account_id=f["cuenta_id"],
                interlocutor=f["interlocutor"],
                clase=f["clase"],
                decision=f["decision"],
                motivo=f["motivo"],
                envio_id=f["envio_id"],
                recorrido_id=f["recorrido_id"],
                campaign_id=f["campana_id"],
                retry_after=f["retry_after"],
                en=f["en"],
            )
            for f in filas[:limit]
        ],
        next_cursor=siguiente,
    )


@router.get("/calendario", response_model=CalendarioContacto)
async def leer(request: Request, account_id: IdNuevo):
    """Horario y topes vigentes de la cuenta (revisión 1 = por defecto). Scope `chat:read`."""
    actor = await principal(request)
    return await run_in_threadpool(_leer, request.app.state.almacen, actor, account_id)


@router.put("/calendario", response_model=CalendarioContacto)
async def cambiar(request: Request, account_id: IdNuevo, body: Annotated[dict, Body()]):
    """Reemplaza horario y topes de `?account_id=`. Scope `policy:write`, Idempotency-Key y
    `expected_revision` en el cuerpo (el `account_id` del cuerpo es opcional, pero no puede contradecir
    al de la ruta); 409 si la revisión cambió."""
    actor = await principal(request, escritura=True)
    if str(body.setdefault("account_id", str(account_id))) != str(account_id):
        raise ErrorDominio("cuenta_incoherente", "account_id del cuerpo distinto del de la ruta", 422)
    try:
        body = CambioCalendario.model_validate(body)
    except ValidationError as e:
        raise ErrorDominio("peticion_invalida", str(e.errors()[0]["msg"]), 422) from None
    return await run_in_threadpool(
        _cambiar, request.app.state.almacen, actor, body, request.headers.get("Idempotency-Key", "")
    )


@router.get("/calendario/decisiones", response_model=PaginaDecisiones)
async def decisiones(
    request: Request,
    account_id: IdNuevo,
    conversation_id: IdNuevo,
    limit: Annotated[int, Query(ge=1, le=100)] = 50,
    cursor: Annotated[str | None, Query(max_length=2048)] = None,
):
    """Envíos proactivos de la persona de la conversación y qué decidió el calendario (el más reciente
    primero). Scope `chat:read`."""
    actor = await principal(request)
    return await run_in_threadpool(
        _decisiones, request.app.state.almacen, actor, account_id, conversation_id, limit, cursor
    )
