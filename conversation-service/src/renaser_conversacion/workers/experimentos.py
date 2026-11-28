"""Entrega al CRM de cada envío A/B (spec 043, FR-12). Solo orquesta.

La fila de `experimento_envio` nace con el envío; aquí se entrega al CRM, que guarda la etapa de la persona en
ese momento. Mismo ciclo que las demás entregas: reclamar con un plazo corto, llamar al CRM fuera de toda
transacción con una clave de idempotencia estable (repetir es inocuo), reintentar con espera creciente si el
CRM cae y no reintentar un rechazo definitivo. El teléfono viaja solo en esa llamada y no va a los registros.
"""

import asyncio
import logging
from datetime import datetime, timedelta

from renaser_conversacion.dominio.modelos import ErrorDominio, ahora
from renaser_conversacion.workers.sincronizacion import Sincronizacion

PLAZO_DE_RECLAMO = timedelta(minutes=1)
logger = logging.getLogger("renaser.experimentos")


def clave_de(fila: dict) -> str:
    return f"experimento-envio:{fila['id']}"


def cuerpo_de(fila: dict) -> dict:
    return {
        "experimento": fila["experimento"],
        "variante": fila["variante"],
        "telefono": fila["interlocutor"],
        "enviado_en": fila["enviado_en"].isoformat(),
        "account_id": str(fila["cuenta_id"]),
        "campana_id": str(fila["campana_id"]) if fila["campana_id"] else None,
        "flujo": fila["flujo"],
        "paso": fila["paso"],
        "textos": fila["textos"],
    }


class Experimentos:
    def __init__(self, almacen, crm=None, reloj=ahora):
        self.almacen, self.crm, self.reloj = almacen, crm, reloj

    def _reclamar(self, t: datetime) -> dict | None:
        with self.almacen.conexion() as conn:
            return conn.execute(
                """UPDATE experimento_envio SET reintentar_en=%(plazo)s WHERE id=(
                SELECT id FROM experimento_envio WHERE entregado_en IS NULL AND rechazo IS NULL
                AND (reintentar_en IS NULL OR reintentar_en<=%(t)s) ORDER BY enviado_en
                LIMIT 1 FOR UPDATE SKIP LOCKED) RETURNING *""",
                {"t": t, "plazo": t + PLAZO_DE_RECLAMO},
            ).fetchone()

    def _cerrar(self, fila: dict, t: datetime, error: ErrorDominio | None) -> None:
        with self.almacen.conexion() as conn:
            if error is None:
                conn.execute("UPDATE experimento_envio SET entregado_en=%s WHERE id=%s", (t, fila["id"]))
            elif error.retryable:
                conn.execute(
                    "UPDATE experimento_envio SET intentos=intentos+1, reintentar_en=%s WHERE id=%s",
                    (t + timedelta(seconds=Sincronizacion._demora(fila["intentos"] + 1)), fila["id"]),
                )
            else:
                conn.execute("UPDATE experimento_envio SET rechazo=%s WHERE id=%s", (error.code, fila["id"]))

    async def una_vez(self) -> bool:
        if self.crm is None:  # sin CRM las filas esperan: no se reclama nada
            return False
        t = self.reloj()
        fila = await asyncio.to_thread(self._reclamar, t)
        if fila is None:
            return False
        error = None
        try:
            await self.crm.registrar_experimento_envio(cuerpo_de(fila), clave_de(fila))
        except ErrorDominio as e:
            error = e
            logger.warning("experimento %s: el CRM respondió %s", fila["id"], e.code)
        await asyncio.to_thread(self._cerrar, fila, t, error)
        return True
