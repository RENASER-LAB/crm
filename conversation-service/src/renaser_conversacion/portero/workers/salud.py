"""Salud por cuenta: panel (lectura) y verificación periódica del token y del webhook.

El panel no tiene secretos: token (días), webhook suscrito, último evento, cola, cupo, último error y el
latido de
los trabajadores. El verificador llama a `Canal.salud` (una llamada ligera) cada hora y antes de cada ráfaga.
"""

from __future__ import annotations

import logging
from collections import Counter
from datetime import UTC, datetime, timedelta

from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.portero import datos
from renaser_conversacion.portero.ajustes import AjustesPortero
from renaser_conversacion.portero.canales.meta import DETALLE_RECONEXION
from renaser_conversacion.portero.canales.registro import RegistroCanales
from renaser_conversacion.portero.workers import cupos
from renaser_conversacion.portero.workers.latido import Latidos

log = logging.getLogger(__name__)
DIAS_AVISO_TOKEN = 10


CLAVE_CRM = {"PRIVADA": "privada_h", "DM": "dm_h", "PUBLICA": "publica_h"}


def _latido(latidos: Latidos | None) -> str | None:
    if latidos is None:
        return None
    ultimos = [v["ultimo"] for v in latidos.instantanea().values() if v.get("ultimo")]
    return max(ultimos) if ultimos else None


def _iso(f: datetime | None) -> str | None:
    return f.isoformat() if f else None


def _historial(fila: dict) -> dict | None:
    """Última importación de conversaciones: nunca se importó (None) o cómo salió, con su aviso en llano."""
    estado = fila.get("historial_estado")
    if estado is None:
        return None
    r = fila.get("historial_resumen") or {}
    return {
        "estado": estado,
        "en": _iso(fila.get("historial_en")),
        "conversaciones": r.get("conversaciones", 0),
        "mensajes": r.get("mensajes_nuevos", 0),
        "aviso": r.get("aviso"),
    }


def instantanea_cuenta(conn, fila: dict, latidos: Latidos | None = None, freno_minutos: int = 60) -> dict:
    cola = {
        r["estado"]: r["n"]
        for r in conn.execute(
            "SELECT estado, count(*) AS n FROM portero_envio WHERE cuenta_id=%s GROUP BY estado",
            (fila["id"],),
        ).fetchall()
    }
    uso = cupos.uso_actual(conn, fila["id"])
    vence = fila.get("vence_en")
    dias = None
    if vence:
        dias = (vence - datetime.now(UTC)).total_seconds() / 86400
    return {
        "red": fila["red"],
        "id_externo": fila["id_externo"],
        "usuario": fila["usuario"],
        "estado": fila["estado"],
        "activa": fila["estado"] == "ACTIVA",
        "modo_prueba": fila["modo_prueba"],
        "token_vence_en": _iso(vence),
        "token_dias": None if dias is None else round(dias, 1),
        "token_por_vencer": dias is not None and dias <= DIAS_AVISO_TOKEN,
        "webhook_suscrito": fila["webhook_suscrito"],
        "ultimo_evento_en": _iso(fila["ultimo_evento_en"]),
        "cola": cola.get("PENDIENTE", 0) + cola.get("DESPACHANDO", 0),
        "cola_detalle": {
            "pendientes": cola.get("PENDIENTE", 0),
            "despachando": cola.get("DESPACHANDO", 0),
            "inciertos": cola.get("INCIERTO", 0),
        },
        "cupo": uso,
        "cupo_usado": {CLAVE_CRM[c]: v["usados"] for c, v in uso.items()},
        "latido_en": _latido(latidos),
        "ultimo_error": fila["ultimo_error"],
        "ultimo_error_en": _iso(fila["ultimo_error_en"]),
        "sondeo": fila["sondeo"],
        "historial": _historial(fila),
        # Una cuenta frenada (LIMITADA) vuelve sola cuando pasa el freno: la consola muestra a qué hora.
        "reanuda_en": _iso(fila["ultimo_error_en"] + timedelta(minutes=freno_minutos))
        if fila["estado"] == "LIMITADA" and fila["ultimo_error_en"]
        else None,
    }


def panel(conn, latidos: Latidos, contadores: Counter | None = None) -> dict:
    cuentas = [instantanea_cuenta(conn, f, latidos) for f in datos.listar_cuentas(conn)]
    return {
        "cuentas": cuentas,
        "latidos": latidos.instantanea(),
        "eventos": datos.contar_pendientes(conn),
        "contadores": dict(contadores or {}),
        "ok": all(c["activa"] or c["estado"] == "PAUSADA" for c in cuentas)
        and all(v["ok"] for v in latidos.instantanea().values()),
    }


class Verificador:
    def __init__(
        self, almacen: Almacen, canales: RegistroCanales, ajustes: AjustesPortero, latidos: Latidos
    ) -> None:
        self.almacen, self.canales, self.aj, self.latidos = almacen, canales, ajustes, latidos

    def pasar(self, cuenta_id=None) -> int:
        with self.almacen.conexion() as conn:
            filas = [f for f in datos.listar_cuentas(conn) if f["estado"] in ("ACTIVA", "LIMITADA")]
        if cuenta_id is not None:
            filas = [f for f in filas if f["id"] == cuenta_id]
        for fila in filas:
            self._verificar(fila)
        self.latidos.late("salud")
        return len(filas)

    def _verificar(self, fila: dict) -> None:
        canal = self.canales.de(fila["red"])
        if canal is None:
            return
        cuenta = datos.a_cuenta_red(fila, self.aj.clave_transito.get_secret_value())
        vencida = fila["vence_en"] is not None and fila["vence_en"] <= datetime.now(UTC)
        if vencida:
            self._guardar(fila, None, "Token vencido: hay que reconectar la cuenta", reconectar=True)
            return
        if not cuenta.credencial:
            self._guardar(
                fila, None, "Sin credencial utilizable: hay que reconectar la cuenta", reconectar=True
            )
            return
        try:
            s = canal.salud(cuenta)
        except Exception as exc:
            log.warning("salud de %s lanzó %s", fila["red"], type(exc).__name__)
            self._guardar(fila, None, "No se pudo consultar a Meta", reconectar=False)
            return
        if s.ok:
            self._guardar(fila, s.webhook_suscrito, None, reconectar=False)
        else:
            self._guardar(
                fila, s.webhook_suscrito, s.ultimo_error, reconectar=s.detalle == DETALLE_RECONEXION
            )

    def _guardar(self, fila: dict, webhook: bool | None, error: str | None, *, reconectar: bool) -> None:
        with self.almacen.conexion() as conn:
            if webhook is not None:
                conn.execute(
                    "UPDATE portero_cuenta SET webhook_suscrito=%s WHERE id=%s", (webhook, fila["id"])
                )
            if error:
                datos.registrar_error_cuenta(
                    conn, fila["id"], error, "REQUIERE_RECONEXION" if reconectar else None
                )


def vencen_pronto(conn, dias: int = DIAS_AVISO_TOKEN) -> list[dict]:
    return conn.execute(
        "SELECT * FROM portero_cuenta WHERE vence_en IS NOT NULL AND vence_en <= %s AND estado <> 'PAUSADA'",
        (datetime.now(UTC) + timedelta(days=dias),),
    ).fetchall()
