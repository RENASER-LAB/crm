"""Entrega recuperable del testimonio al CRM (spec 044, G7 y G8). Solo orquesta.

Mismo ciclo que `Experimentos`: reclamar con un plazo corto, llamar al CRM fuera de toda transacción con
una clave estable, reintentar con espera creciente si cae y no reintentar un rechazo definitivo. Las
entregas de un mismo pedido salen en orden (el CRM crea el testimonio con el resumen). El teléfono viaja
solo en esa llamada.
"""

import asyncio
import logging
from datetime import datetime, timedelta

from renaser_conversacion.dominio.modelos import ErrorDominio, ahora
from renaser_conversacion.infraestructura.testimonios import TestimoniosPostgres
from renaser_conversacion.workers.sincronizacion import Sincronizacion

PLAZO_DE_RECLAMO = timedelta(minutes=1)
logger = logging.getLogger("renaser.testimonios")


def clave_de(fila: dict) -> str:
    return f"testimonio:{fila['pedido_id']}:{fila['tipo']}"


class EntregaTestimonios:
    def __init__(self, almacen, crm=None, reloj=ahora):
        self.almacen, self.crm, self.reloj = almacen, crm, reloj
        self.sql = TestimoniosPostgres()

    async def una_vez(self) -> bool:
        if self.almacen.settings.testimonios_modo == "apagado" or self.crm is None:
            return False
        t = self.reloj()
        fila = await asyncio.to_thread(self._reclamar, t)
        if fila is None:
            return False
        entrega, siguiente, crm_id = "ENVIADA", None, None
        try:
            crm_id = await self.crm.registrar(
                {"tipo": fila["tipo"], "pedido": str(fila["pedido_id"]), **fila["carga"]}, clave_de(fila)
            )
        except ErrorDominio as error:
            logger.warning("testimonio %s: el CRM respondió %s", fila["id"], error.code)
            if error.retryable:
                entrega, siguiente = None, t + timedelta(seconds=Sincronizacion._demora(fila["intentos"] + 1))
            else:
                entrega = "RECHAZADA"
        await asyncio.to_thread(self._cerrar, fila, entrega, siguiente, crm_id)
        return True

    def _reclamar(self, t: datetime):
        with self.almacen.conexion() as conn:
            return self.sql.reclamar_entrega(conn, t, PLAZO_DE_RECLAMO)

    def _cerrar(self, fila: dict, entrega, siguiente, crm_id) -> None:
        with self.almacen.conexion() as conn:
            self.sql.cerrar_entrega(conn, fila, entrega, siguiente)
            if (
                crm_id and fila["tipo"] == "RESUMEN"
            ):  # el video se sube al testimonio que el CRM acaba de crear
                conn.execute(
                    "UPDATE testimonio_pedido SET crm_id=%s WHERE id=%s AND crm_id IS NULL",
                    (crm_id, fila["pedido_id"]),
                )
