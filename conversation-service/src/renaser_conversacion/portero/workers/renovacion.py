"""Renovación del token (Instagram: `ig_refresh_token`) con margen de 10 días.

El CRM es el dueño de las credenciales (research R6): por defecto esta renovación está APAGADA
(`PORTERO_RENOVAR_TOKEN=false`) y el portero solo vigila el vencimiento. Si se enciende, el token nuevo se
guarda
cifrado en la copia local; el CRM debe conocer el cambio por su propio trabajo diario, así que úsese solo
si el
CRM no renueva. Un token vencido no se renueva: la cuenta pasa a `REQUIERE_RECONEXION`.
"""

from __future__ import annotations

import logging
from datetime import UTC, datetime, timedelta

from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.portero import cifrado, datos
from renaser_conversacion.portero.ajustes import AjustesPortero
from renaser_conversacion.portero.canales.registro import RegistroCanales
from renaser_conversacion.portero.workers.latido import Latidos

log = logging.getLogger(__name__)
MARGEN = timedelta(days=10)
MINIMO_VIDA = timedelta(hours=24)  # Meta exige al menos 24 h de vida para renovar


class Renovador:
    def __init__(
        self, almacen: Almacen, canales: RegistroCanales, ajustes: AjustesPortero, latidos: Latidos
    ) -> None:
        self.almacen, self.canales, self.aj, self.latidos = almacen, canales, ajustes, latidos

    def pasar(self) -> int:
        renovadas = 0
        if self.aj.renovar_en_portero:
            ahora = datetime.now(UTC)
            with self.almacen.conexion() as conn:
                filas = conn.execute(
                    """SELECT * FROM portero_cuenta WHERE vence_en IS NOT NULL AND vence_en <= %s
                    AND estado IN ('ACTIVA','LIMITADA')""",
                    (ahora + MARGEN,),
                ).fetchall()
            for fila in filas:
                renovadas += self._renovar(fila, ahora)
        self.latidos.late("renovacion")
        return renovadas

    def _renovar(self, fila: dict, ahora: datetime) -> int:
        canal = self.canales.de(fila["red"])
        clave = self.aj.clave_transito.get_secret_value()
        if fila["vence_en"] <= ahora:
            self._marcar(fila, "Token vencido: hay que reconectar la cuenta", "REQUIERE_RECONEXION")
            return 0
        if fila["vence_en"] - ahora < MINIMO_VIDA or canal is None or not clave:
            return 0
        try:
            nueva = canal.renovar(datos.a_cuenta_red(fila, clave))
        except Exception as exc:
            log.warning("renovación de %s lanzó %s", fila["red"], type(exc).__name__)
            nueva = None
        if nueva is None or nueva.vence_en is None:
            self._marcar(fila, "No se pudo renovar el token a tiempo", None)
            return 0
        with self.almacen.conexion() as conn:
            conn.execute(
                "UPDATE portero_cuenta SET credencial_cifrada=%s, vence_en=%s WHERE id=%s",
                (cifrado.cifrar(clave, nueva.token), nueva.vence_en, fila["id"]),
            )
        return 1

    def _marcar(self, fila: dict, motivo: str, estado: str | None) -> None:
        with self.almacen.conexion() as conn:
            datos.registrar_error_cuenta(conn, fila["id"], motivo, estado)
