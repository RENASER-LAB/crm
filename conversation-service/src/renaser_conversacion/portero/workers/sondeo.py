"""Sondeo de reserva por cuenta: cubre los webhooks que Meta nunca entrega (OpenReply `comment-reconciler`).

Se activa por cuenta (`sondeo=true`) y se apaga solo mientras el webhook funcione (hay eventos recientes y
está
suscrito): menos llamadas, menos riesgo de bloqueo. Mira solo las últimas 72 h, un tope de comentarios
nuevos por
barrido y solo guarda eventos: la deduplicación por id los une con los del webhook (un comentario, un efecto).
"""

from __future__ import annotations

import logging
from datetime import UTC, datetime, timedelta

from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.portero import datos
from renaser_conversacion.portero.ajustes import AjustesPortero
from renaser_conversacion.portero.canales.registro import RegistroCanales
from renaser_conversacion.portero.workers.latido import Latidos

log = logging.getLogger(__name__)
VENTANA = timedelta(hours=72)
SILENCIO_WEBHOOK = timedelta(minutes=30)
TOPE_POR_BARRIDO = 30
RECIENTES = 5


class Sondeo:
    def __init__(
        self, almacen: Almacen, canales: RegistroCanales, ajustes: AjustesPortero, latidos: Latidos
    ) -> None:
        self.almacen, self.canales, self.aj, self.latidos = almacen, canales, ajustes, latidos

    def necesita(self, fila: dict, ahora: datetime) -> bool:
        if not fila["sondeo"] or fila["estado"] != "ACTIVA":
            return False
        ultimo = fila["ultimo_evento_en"]
        webhook_vivo = (
            bool(fila["webhook_suscrito"]) and ultimo is not None and ahora - ultimo < SILENCIO_WEBHOOK
        )
        return not webhook_vivo

    def pasar(self) -> int:
        ahora = datetime.now(UTC)
        nuevos = 0
        with self.almacen.conexion() as conn:
            filas = [f for f in datos.listar_cuentas(conn) if self.necesita(f, ahora)]
        for fila in filas:
            nuevos += self._barrer(fila, ahora)
        self.latidos.late("sondeo")
        return nuevos

    def _barrer(self, fila: dict, ahora: datetime) -> int:
        canal = self.canales.de(fila["red"])
        if canal is None or not hasattr(canal, "sondear_comentarios"):
            return 0
        cuenta = datos.a_cuenta_red(fila, self.aj.clave_transito.get_secret_value())
        if not cuenta.credencial:
            return 0
        with self.almacen.conexion() as conn:
            reglas = conn.execute(
                """SELECT alcance, publicacion_externa FROM portero_regla
                WHERE activa AND (cuenta_id=%s OR cuenta_id IS NULL)""",
                (fila["id"],),
            ).fetchall()
        publicaciones = {r["publicacion_externa"] for r in reglas if r["alcance"] == "PUBLICACION"}
        publicaciones.discard(None)
        try:
            if any(r["alcance"] in ("TODAS", "PROXIMO", "ANUNCIO") for r in reglas):
                publicaciones |= set(canal.publicaciones_recientes(cuenta, RECIENTES))
            eventos = canal.sondear_comentarios(
                cuenta, sorted(publicaciones), ahora - VENTANA, TOPE_POR_BARRIDO
            )
        except Exception as exc:
            log.warning("sondeo de %s lanzó %s", fila["red"], type(exc).__name__)
            return 0
        nuevos = 0
        with self.almacen.conexion() as conn:
            for ev in eventos:
                nuevos += datos.guardar_evento(conn, fila["id"], ev, del_webhook=False)
        return nuevos
