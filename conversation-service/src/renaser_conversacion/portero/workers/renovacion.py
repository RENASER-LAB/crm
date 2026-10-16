"""Vigilancia del vencimiento del token. El portero NO renueva tokens.

Decisión del dueño (cierre de la spec 014): el CRM es el único dueño de las credenciales. Él las renueva
(`SaludDeTokens`, Instagram: `ig_refresh_token` a ≤ 10 días de vencer, con el token de ≥ 24 h) y publica la
nueva en el catálogo cifrada, que el portero recoge en ≤ 60 s. Renovar también aquí crearía dos dueños de la
misma credencial y se pisarían. Por eso `PORTERO_RENOVAR_TOKEN` no existe: la renovación local no se puede
encender.

Lo único que hace este trabajador es una red de seguridad: si una cuenta llega a su vencimiento sin que
el CRM le haya dado una credencial nueva (CRM caído demasiado tiempo), pasa a `REQUIERE_RECONEXION` y deja de
contestar, en lugar de seguir intentando con un token muerto.
"""

from __future__ import annotations

import logging
from datetime import UTC, datetime

from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.portero import datos
from renaser_conversacion.portero.workers.latido import Latidos

log = logging.getLogger(__name__)
MOTIVO_VENCIDO = "Token vencido: hay que reconectar la cuenta"


class Renovador:
    def __init__(self, almacen: Almacen, canales=None, ajustes=None, latidos: Latidos | None = None) -> None:
        self.almacen = almacen
        self.latidos = latidos or Latidos()

    def pasar(self) -> int:
        """Marca las cuentas con el token vencido. Devuelve cuántas marcó."""
        marcadas = 0
        with self.almacen.conexion() as conn:
            filas = conn.execute(
                """SELECT id FROM portero_cuenta WHERE vence_en IS NOT NULL AND vence_en <= %s
                AND estado IN ('ACTIVA','LIMITADA')""",
                (datetime.now(UTC),),
            ).fetchall()
            for fila in filas:
                datos.registrar_error_cuenta(conn, fila["id"], MOTIVO_VENCIDO, "REQUIERE_RECONEXION")
                marcadas += 1
        self.latidos.late("renovacion")
        return marcadas
