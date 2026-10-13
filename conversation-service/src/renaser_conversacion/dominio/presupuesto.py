"""Presupuesto de proveedores IA/STT compartido por todos los workers.

La reserva es una única actualización condicional en PostgreSQL: dos workers no pueden
superar el límite aunque reserven a la vez. Sin presupuesto vigente el proveedor queda apagado.
Un costo real desconocido no se registra como cero: se imputa la reserva completa.
"""

import logging
from dataclasses import dataclass
from datetime import datetime, timedelta
from decimal import Decimal
from typing import Literal
from zoneinfo import ZoneInfo

from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, nuevo_id

LIMA = ZoneInfo("America/Lima")

logger = logging.getLogger("renaser.presupuesto")
Recurso = Literal["modelo", "transcripcion"]
RECURSOS = ("modelo", "transcripcion")


@dataclass(frozen=True)
class Consumo:
    """Uso medido de una ejecución. `costo=None` significa desconocido, nunca cero."""

    tokens: int | None
    costo: Decimal | None


SIN_PROVEEDOR = Consumo(tokens=0, costo=Decimal(0))


def costo_tokens(tokens: int, precio_1k: Decimal) -> Decimal:
    return (Decimal(tokens) * precio_1k / Decimal(1000)).quantize(Decimal("0.000001"))


def costo_audio(segundos: float, precio_minuto: Decimal) -> Decimal:
    return (Decimal(str(segundos)) * precio_minuto / Decimal(60)).quantize(Decimal("0.000001"))


class Presupuestos:
    def __init__(self, almacen, *, fallos_circuito: int | None = None, abierto_s: int | None = None):
        self.almacen = almacen
        settings = almacen.settings
        self.fallos_circuito = fallos_circuito or settings.circuito_fallos
        self.abierto_s = abierto_s or settings.circuito_abierto_s

    def configurar(
        self,
        ambito: str,
        recurso: Recurso,
        inicio: datetime,
        fin: datetime,
        limite_costo: Decimal,
        actor: str,
        *,
        limite_tokens: int | None = None,
        limite_llamadas: int | None = None,
        moneda: str = "USD",
    ) -> dict:
        if recurso not in RECURSOS:
            raise ErrorDominio("recurso_invalido", "Recurso de presupuesto inválido", 422)
        with self.almacen.conexion() as conn:
            return conn.execute(
                """INSERT INTO presupuesto(id,ambito,recurso,periodo_inicio,periodo_fin,moneda,
                limite_costo,limite_tokens,limite_llamadas,configurado_por)
                VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s) RETURNING *""",
                (
                    nuevo_id(),
                    ambito,
                    recurso,
                    inicio,
                    fin,
                    moneda,
                    limite_costo,
                    limite_tokens,
                    limite_llamadas,
                    actor,
                ),
            ).fetchone()

    @staticmethod
    def _vigente(conn, ambito, recurso):
        return conn.execute(
            """SELECT * FROM presupuesto WHERE ambito=%s AND recurso=%s
            AND periodo_inicio<=now() AND periodo_fin>now()
            ORDER BY periodo_inicio DESC LIMIT 1""",
            (ambito, recurso),
        ).fetchone()

    @staticmethod
    def _alertar(conn, p, umbral: int, motivo: str):
        nueva = conn.execute(
            """INSERT INTO alerta_presupuesto(id,ambito,presupuesto_id,umbral,datos)
            VALUES(%s,%s,%s,%s,%s) ON CONFLICT(presupuesto_id,umbral) DO NOTHING RETURNING id""",
            (
                nuevo_id(),
                p["ambito"],
                p["id"],
                umbral,
                Jsonb(
                    {
                        "recurso": p["recurso"],
                        "motivo": motivo,
                        "limite_costo": str(p["limite_costo"]),
                        "costo_usado": str(p["costo_consumido"] + p["costo_reservado"]),
                    }
                ),
            ),
        ).fetchone()
        if nueva:
            # Alerta interna durable; no se envían mensajes externos al equipo desde aquí.
            logger.warning("Presupuesto %s de %s alcanzó %s %%", p["recurso"], p["ambito"], umbral)

    def _evaluar_umbrales(self, conn, p):
        usado = p["costo_consumido"] + p["costo_reservado"]
        if usado >= p["limite_costo"] * Decimal("0.8"):
            self._alertar(conn, p, 80, "umbral")
        tokens_llenos = p["limite_tokens"] is not None and (
            p["tokens_consumidos"] + p["tokens_reservados"] >= p["limite_tokens"]
        )
        llamadas_llenas = p["limite_llamadas"] is not None and p["llamadas"] >= p["limite_llamadas"]
        if usado >= p["limite_costo"] or tokens_llenos or llamadas_llenas:
            self._alertar(conn, p, 100, "limite")
            if not p["detenido"]:
                conn.execute(
                    """UPDATE presupuesto SET detenido=true,motivo_detencion='limite_alcanzado',
                    revision=revision+1 WHERE id=%s""",
                    (p["id"],),
                )

    def _circuito(self, conn, ambito, recurso) -> str | None:
        conn.execute(
            """INSERT INTO circuito_proveedor(id,ambito,recurso) VALUES(%s,%s,%s)
            ON CONFLICT(ambito,recurso) DO NOTHING""",
            (nuevo_id(), ambito, recurso),
        )
        c = conn.execute(
            "SELECT * FROM circuito_proveedor WHERE ambito=%s AND recurso=%s FOR UPDATE", (ambito, recurso)
        ).fetchone()
        if c["estado"] == "CERRADO":
            return None
        if c["abierto_hasta"] and c["abierto_hasta"] > ahora():
            return "circuito_abierto"
        # Una sola prueba entra en estado semiabierto; las demás esperan su resultado.
        conn.execute(
            """UPDATE circuito_proveedor SET estado='SEMIABIERTO',
            abierto_hasta=now()+(%s * interval '1 second'),revision=revision+1 WHERE id=%s""",
            (self.abierto_s, c["id"]),
        )
        return None

    def reservar(
        self,
        ambito: str,
        recurso: Recurso,
        referencia: str,
        costo: Decimal,
        *,
        tokens: int = 0,
        vigencia_s: int = 300,
    ) -> dict:
        if costo < 0 or tokens < 0 or not 0 < len(referencia) <= 300:
            raise ErrorDominio("reserva_invalida", "Reserva de presupuesto inválida", 422)
        rechazo, reserva = None, None
        with self.almacen.conexion() as conn:
            previa = conn.execute(
                "SELECT * FROM reserva_presupuesto WHERE ambito=%s AND referencia=%s",
                (ambito, referencia),
            ).fetchone()
            if previa:
                if previa["costo_reservado"] != costo or previa["tokens_reservados"] != tokens:
                    raise ErrorDominio("idempotencia_conflicto", "Referencia ya usada por otra reserva")
                return previa
            # Orden de locks: circuito -> presupuesto. La confirmación solo toma el presupuesto.
            rechazo = self._circuito(conn, ambito, recurso)
            vigente = self._vigente(conn, ambito, recurso)
            if rechazo is None and vigente is None:
                rechazo = "proveedor_sin_presupuesto"
            if rechazo is None:
                p = conn.execute(
                    """UPDATE presupuesto SET costo_reservado=costo_reservado+%(costo)s,
                    tokens_reservados=tokens_reservados+%(tokens)s,llamadas=llamadas+1,
                    revision=revision+1
                    WHERE id=%(id)s AND NOT detenido
                    AND costo_consumido+costo_reservado+%(costo)s<=limite_costo
                    AND (limite_tokens IS NULL
                         OR tokens_consumidos+tokens_reservados+%(tokens)s<=limite_tokens)
                    AND (limite_llamadas IS NULL OR llamadas+1<=limite_llamadas)
                    RETURNING *""",
                    {"costo": costo, "tokens": tokens, "id": vigente["id"]},
                ).fetchone()
                if p is None:
                    rechazo = "presupuesto_agotado"
                    actual = conn.execute(
                        "SELECT * FROM presupuesto WHERE id=%s FOR UPDATE", (vigente["id"],)
                    ).fetchone()
                    self._alertar(conn, actual, 100, "reserva_rechazada")
                    if not actual["detenido"]:
                        conn.execute(
                            """UPDATE presupuesto SET detenido=true,motivo_detencion='limite_alcanzado',
                            revision=revision+1 WHERE id=%s""",
                            (actual["id"],),
                        )
                else:
                    reserva = conn.execute(
                        """INSERT INTO reserva_presupuesto(id,ambito,presupuesto_id,referencia,
                        costo_reservado,tokens_reservados,expires_at)
                        VALUES(%s,%s,%s,%s,%s,%s,now()+(%s * interval '1 second')) RETURNING *""",
                        (nuevo_id(), ambito, p["id"], referencia, costo, tokens, vigencia_s),
                    ).fetchone()
                    self._evaluar_umbrales(conn, p)
        # El rechazo se informa después del commit para conservar alerta y detención.
        if rechazo:
            mensajes = {
                "proveedor_sin_presupuesto": "Proveedor deshabilitado: no hay presupuesto vigente",
                "presupuesto_agotado": "Presupuesto agotado; consumo automático detenido",
                "circuito_abierto": "Proveedor en pausa por fallos recientes",
            }
            raise ErrorDominio(rechazo, mensajes[rechazo], 429, rechazo == "circuito_abierto")
        return reserva

    def confirmar(self, reserva: dict, consumo: Consumo) -> bool:
        """Imputa el consumo real; si el costo es desconocido se imputa la reserva completa."""
        imputado = reserva["costo_reservado"] if consumo.costo is None else consumo.costo
        tokens = reserva["tokens_reservados"] if consumo.tokens is None else consumo.tokens
        with self.almacen.conexion() as conn:
            hecho = conn.execute(
                """UPDATE reserva_presupuesto SET estado='CONFIRMADA',costo_real=%s,tokens_reales=%s,
                revision=revision+1 WHERE id=%s AND estado='RESERVADA' RETURNING id""",
                (consumo.costo, consumo.tokens, reserva["id"]),
            ).fetchone()
            if not hecho:
                return False
            p = conn.execute(
                """UPDATE presupuesto SET costo_reservado=greatest(costo_reservado-%s,0),
                costo_consumido=costo_consumido+%s,
                tokens_reservados=greatest(tokens_reservados-%s,0),tokens_consumidos=tokens_consumidos+%s,
                revision=revision+1 WHERE id=%s RETURNING *""",
                (
                    reserva["costo_reservado"],
                    imputado,
                    reserva["tokens_reservados"],
                    tokens,
                    reserva["presupuesto_id"],
                ),
            ).fetchone()
            self._evaluar_umbrales(conn, p)
            return True

    def liberar(self, reserva: dict) -> bool:
        """Solo cuando la llamada no llegó a iniciarse; un fallo del proveedor se confirma."""
        with self.almacen.conexion() as conn:
            hecho = conn.execute(
                """UPDATE reserva_presupuesto SET estado='LIBERADA',revision=revision+1
                WHERE id=%s AND estado='RESERVADA' RETURNING id""",
                (reserva["id"],),
            ).fetchone()
            if hecho:
                conn.execute(
                    """UPDATE presupuesto SET costo_reservado=greatest(costo_reservado-%s,0),
                    tokens_reservados=greatest(tokens_reservados-%s,0),
                    llamadas=greatest(llamadas-1,0),revision=revision+1 WHERE id=%s""",
                    (reserva["costo_reservado"], reserva["tokens_reservados"], reserva["presupuesto_id"]),
                )
            return hecho is not None

    def asegurar_mes(self, limite_costo: Decimal, recurso: Recurso = "modelo") -> int:
        """Crea el presupuesto del mes en curso (hora de Lima) en cada ámbito que no lo tenga.

        Sin esto el bot deja de llamar al modelo el día 1 sin avisar. No toca un mes ya configurado:
        repetirlo no reinicia el gasto.
        """
        hoy = datetime.now(LIMA)
        inicio = hoy.replace(day=1, hour=0, minute=0, second=0, microsecond=0)
        fin = (inicio + timedelta(days=32)).replace(day=1)
        creados = 0
        with self.almacen.conexion() as conn:
            filas = conn.execute("SELECT DISTINCT ambito FROM cuenta_canal").fetchall()
        ambitos = [fila["ambito"] for fila in filas]
        for ambito in ambitos:
            with self.almacen.conexion() as conn:
                conn.execute(
                    "SELECT pg_advisory_xact_lock(hashtextextended(%s,0))", ("presupuesto|" + ambito,)
                )
                existe = conn.execute(
                    """SELECT 1 FROM presupuesto WHERE ambito=%s AND recurso=%s
                    AND periodo_inicio<=%s AND periodo_fin>%s""",
                    (ambito, recurso, inicio, inicio),
                ).fetchone()
                if existe:
                    continue
                conn.execute(
                    """INSERT INTO presupuesto(id,ambito,recurso,periodo_inicio,periodo_fin,moneda,
                    limite_costo,configurado_por) VALUES(%s,%s,%s,%s,%s,'USD',%s,'worker:mensual')""",
                    (nuevo_id(), ambito, recurso, inicio, fin, limite_costo),
                )
                creados += 1
        return creados

    def vencer_reservas(self, limite: int = 100) -> int:
        """Una reserva abandonada por un worker caído se imputa completa: pudo haberse cobrado."""
        with self.almacen.conexion() as conn:
            filas = conn.execute(
                """SELECT * FROM reserva_presupuesto WHERE estado='RESERVADA' AND expires_at<=now()
                ORDER BY expires_at LIMIT %s FOR UPDATE SKIP LOCKED""",
                (limite,),
            ).fetchall()
            for r in filas:
                conn.execute(
                    "UPDATE reserva_presupuesto SET estado='VENCIDA',revision=revision+1 WHERE id=%s",
                    (r["id"],),
                )
                p = conn.execute(
                    """UPDATE presupuesto SET costo_reservado=greatest(costo_reservado-%s,0),
                    costo_consumido=costo_consumido+%s,
                    tokens_reservados=greatest(tokens_reservados-%s,0),
                    tokens_consumidos=tokens_consumidos+%s,revision=revision+1 WHERE id=%s RETURNING *""",
                    (
                        r["costo_reservado"],
                        r["costo_reservado"],
                        r["tokens_reservados"],
                        r["tokens_reservados"],
                        r["presupuesto_id"],
                    ),
                ).fetchone()
                self._evaluar_umbrales(conn, p)
            return len(filas)

    def registrar_resultado(self, ambito: str, recurso: Recurso, exito: bool):
        with self.almacen.conexion() as conn:
            if exito:
                conn.execute(
                    """UPDATE circuito_proveedor SET estado='CERRADO',fallos=0,abierto_hasta=NULL,
                    revision=revision+1 WHERE ambito=%s AND recurso=%s
                    AND (estado<>'CERRADO' OR fallos<>0)""",
                    (ambito, recurso),
                )
                return
            conn.execute(
                """UPDATE circuito_proveedor SET fallos=fallos+1,
                estado=CASE WHEN estado='SEMIABIERTO' OR fallos+1>=%(umbral)s THEN 'ABIERTO' ELSE estado END,
                abierto_hasta=CASE WHEN estado='SEMIABIERTO' OR fallos+1>=%(umbral)s
                  THEN now()+(%(abierto)s * interval '1 second') ELSE abierto_hasta END,
                revision=revision+1 WHERE ambito=%(ambito)s AND recurso=%(recurso)s""",
                {
                    "umbral": self.fallos_circuito,
                    "abierto": self.abierto_s,
                    "ambito": ambito,
                    "recurso": recurso,
                },
            )

    def estado(self, ambito: str) -> list[dict]:
        with self.almacen.conexion() as conn:
            filas = conn.execute(
                """SELECT p.*, (SELECT array_agg(a.umbral ORDER BY a.umbral) FROM alerta_presupuesto a
                  WHERE a.presupuesto_id=p.id) AS alertas
                FROM presupuesto p WHERE ambito=%s AND periodo_inicio<=now() AND periodo_fin>now()
                ORDER BY recurso,periodo_inicio DESC""",
                (ambito,),
            ).fetchall()
        vistos, resultado = set(), []
        for p in filas:
            if p["recurso"] in vistos:
                continue
            vistos.add(p["recurso"])
            usado = p["costo_consumido"] + p["costo_reservado"]
            resultado.append(
                {
                    "recurso": p["recurso"],
                    "moneda": p["moneda"],
                    "limite": p["limite_costo"],
                    "consumido": p["costo_consumido"],
                    "reservado": p["costo_reservado"],
                    "porcentaje": float(usado * 100 / p["limite_costo"]),
                    "detenido": p["detenido"],
                    "alertas": list(p["alertas"] or []),
                    "periodo_fin": p["periodo_fin"],
                }
            )
        return resultado


def vigencia_reserva(timeout_s: float) -> int:
    """La reserva sobrevive a la llamada más su margen; después se imputa como vencida."""
    return int(timedelta(seconds=timeout_s * 2 + 30).total_seconds())
