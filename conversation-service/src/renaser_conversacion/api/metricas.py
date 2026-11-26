"""Métricas autorizadas por cuenta.

Reglas: una conversión confirmada proviene solo de un resultado APLICADA del CRM con registro_id;
un pendiente nunca cuenta como conversión. Un costo desconocido no se suma como cero: se informa
como `unknown_cost_executions` y `total_cost` queda nulo. Los mensajes, envíos y ejecuciones de las
conversaciones de postulantes de EX (`conversacion.postulante`, spec 007) no cuentan.
"""

from datetime import timedelta
from decimal import Decimal
from typing import Annotated

from fastapi import APIRouter, Query, Request
from pydantic import AwareDatetime
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.acceso import principal
from renaser_conversacion.dominio.contratos import IdNuevo, Metricas
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora
from renaser_conversacion.dominio.presupuesto import Presupuestos
from renaser_conversacion.infraestructura.autenticacion import Autenticacion

router = APIRouter(prefix="/v1")
MAX_PERIODO = timedelta(days=366)


def _uno(conn, sql, params) -> dict:
    return conn.execute(sql, params).fetchone()


def calcular(almacen, actor: dict, account_id, desde=None, hasta=None) -> Metricas:
    hasta = hasta or ahora()
    desde = desde or hasta - timedelta(days=30)
    if desde >= hasta or hasta - desde > MAX_PERIODO:
        raise ErrorDominio("periodo_invalido", "Periodo inválido o mayor a 366 días", 422)
    p = {"cuenta": account_id, "desde": desde, "hasta": hasta}
    with almacen.conexion() as conn:
        cuenta = conn.execute("SELECT * FROM cuenta_canal WHERE id=%s", (account_id,)).fetchone()
        if not cuenta:
            raise ErrorDominio("cuenta_no_disponible", "Cuenta no disponible", 404)
        # Se revalida el rol vigente aunque la lectura no modifique datos.
        Autenticacion.vigente(conn, actor, "metrics:read", account_id, cuenta["ambito"])
        conversaciones = _uno(
            conn,
            """SELECT count(DISTINCT m.conversacion_id) AS n FROM mensaje m
            JOIN conversacion c ON c.id=m.conversacion_id WHERE m.cuenta_id=%(cuenta)s
            AND NOT c.postulante AND NOT c.equipo AND m.direccion='ENTRANTE' AND m.procedencia='VIVO'
            AND m.created_at>=%(desde)s AND m.created_at<%(hasta)s""",
            p,
        )["n"]
        capturas = _uno(
            conn,
            """SELECT count(*) AS n FROM observacion o JOIN conversacion c ON c.id=o.conversacion_id
            WHERE c.cuenta_id=%(cuenta)s AND o.created_at>=%(desde)s AND o.created_at<%(hasta)s""",
            p,
        )["n"]
        confirmadas = {
            r["tipo"]: r["n"]
            for r in conn.execute(
                """SELECT s.tipo,count(*) AS n FROM solicitud_negocio s
                JOIN conversacion c ON c.id=s.conversacion_id
                WHERE c.cuenta_id=%(cuenta)s AND s.estado='APLICADA'
                AND s.resultado->'crm_ids'->>'registro_id' IS NOT NULL
                AND s.created_at>=%(desde)s AND s.created_at<%(hasta)s GROUP BY s.tipo""",
                p,
            ).fetchall()
        }
        # Pendientes: estado actual, no limitado al periodo.
        pendientes = _uno(
            conn,
            """SELECT
              (SELECT count(*) FROM conversacion WHERE cuenta_id=%(cuenta)s
                AND atencion='PENDIENTE_HUMANO' AND NOT postulante AND NOT equipo) AS human,
              (SELECT count(*) FROM solicitud_negocio s JOIN conversacion c ON c.id=s.conversacion_id
                WHERE c.cuenta_id=%(cuenta)s AND s.estado='PENDIENTE') AS business_operations,
              (SELECT count(*) FROM trabajo_integracion t JOIN observacion o ON o.id=t.entidad_id
                JOIN conversacion c ON c.id=o.conversacion_id WHERE c.cuenta_id=%(cuenta)s
                AND t.entity_type='observacion' AND t.estado IN ('PENDIENTE','PROCESANDO'))
                AS capture_sync,
              (SELECT count(*) FROM medio m JOIN conversacion c ON c.id=m.conversacion_id
                WHERE c.cuenta_id=%(cuenta)s AND m.estado IN ('PENDIENTE','PROCESANDO')) AS media""",
            p,
        )
        envios = _uno(
            conn,
            """SELECT count(*) FILTER (WHERE e.derivacion) AS derivadas,
              count(*) FILTER (WHERE e.estado='RECHAZADO' OR e.delivery='failed') AS fallidos,
              count(*) FILTER (WHERE e.estado='INCIERTO') AS inciertos
            FROM envio e JOIN conversacion c ON c.id=e.conversacion_id WHERE e.cuenta_id=%(cuenta)s
            AND NOT c.postulante AND NOT c.equipo AND e.created_at>=%(desde)s AND e.created_at<%(hasta)s""",
            p,
        )
        latencia = _uno(
            conn,
            """SELECT count(*) AS n, percentile_cont(0.5) WITHIN GROUP (ORDER BY ms) AS p50,
              percentile_cont(0.95) WITHIN GROUP (ORDER BY ms) AS p95 FROM (
              SELECT extract(epoch FROM e.created_at-ent.created_at)*1000 AS ms
              FROM envio e JOIN mensaje s ON s.id=e.mensaje_id
              JOIN conversacion cv ON cv.id=e.conversacion_id AND NOT cv.postulante AND NOT cv.equipo
              CROSS JOIN LATERAL (SELECT m.created_at FROM mensaje m
                WHERE m.conversacion_id=e.conversacion_id AND m.direccion='ENTRANTE' AND m.procedencia='VIVO'
                AND m.secuencia<s.secuencia ORDER BY m.secuencia DESC LIMIT 1) ent
              WHERE e.cuenta_id=%(cuenta)s AND e.origen='RESPUESTA'
              AND e.created_at>=%(desde)s AND e.created_at<%(hasta)s) x""",
            p,
        )
        ejecuciones = conn.execute(
            """SELECT modelo,count(*) AS n,coalesce(sum(costo),0) AS conocido,
              count(*) FILTER (WHERE costo IS NULL) AS desconocidas
            FROM ejecucion_ia ei JOIN conversacion c ON c.id=ei.conversacion_id
            WHERE c.cuenta_id=%(cuenta)s AND NOT c.postulante AND NOT c.equipo
            AND ei.created_at>=%(desde)s AND ei.created_at<%(hasta)s
            GROUP BY modelo""",
            p,
        ).fetchall()
        transcripciones = _uno(
            conn,
            """SELECT count(*) AS n,coalesce(sum(m.costo),0) AS conocido,
              count(*) FILTER (WHERE m.costo IS NULL) AS desconocidas
            FROM medio m JOIN conversacion c ON c.id=m.conversacion_id
            WHERE c.cuenta_id=%(cuenta)s AND m.transcriptor IS NOT NULL
            AND m.procesado_at>=%(desde)s AND m.procesado_at<%(hasta)s""",
            p,
        )
    presupuestos = Presupuestos(almacen).estado(cuenta["ambito"])
    conocido = sum((e["conocido"] for e in ejecuciones), Decimal(0)) + transcripciones["conocido"]
    desconocidas = sum(e["desconocidas"] for e in ejecuciones) + transcripciones["desconocidas"]
    por_modelo = {e["modelo"]: e["n"] for e in ejecuciones}
    if transcripciones["n"]:
        por_modelo["transcripcion"] = transcripciones["n"]
    return Metricas(
        account_id=account_id,
        period_from=desde,
        period_to=hasta,
        as_of=ahora(),
        conversations=conversaciones,
        captured=capturas,
        confirmed_conversions=confirmadas.get("INSCRIBIR", 0),
        confirmed_operations=confirmadas,
        pending=sum(pendientes.values()),
        pending_detail=pendientes,
        derived_to_human=envios["derivadas"],
        failed_sends=envios["fallidos"],
        uncertain_sends=envios["inciertos"],
        latency={
            "samples": latencia["n"],
            "p50_ms": round(latencia["p50"]) if latencia["p50"] is not None else None,
            "p95_ms": round(latencia["p95"]) if latencia["p95"] is not None else None,
        },
        known_cost=float(conocido),
        unknown_cost_executions=desconocidas,
        total_cost=None if desconocidas else float(conocido),
        executions_by_model=por_modelo,
        budgets=[
            {
                "resource": b["recurso"],
                "currency": b["moneda"],
                "limit": float(b["limite"]),
                "used": float(b["consumido"] + b["reservado"]),
                "percent": round(b["porcentaje"], 2),
                "stopped": b["detenido"],
                "alerts": b["alertas"],
            }
            for b in presupuestos
        ],
    )


@router.get("/metricas", response_model=Metricas)
async def metricas(
    request: Request,
    account_id: IdNuevo,
    desde: Annotated[AwareDatetime | None, Query()] = None,
    hasta: Annotated[AwareDatetime | None, Query()] = None,
):
    actor = await principal(request)
    return await run_in_threadpool(calcular, request.app.state.almacen, actor, account_id, desde, hasta)
