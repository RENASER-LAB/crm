"""Avisar al CRM que la persona respondió, para que entregue su lección pendiente (spec 044, G5, FR-21).

No decide nada: por cada mensaje entrante de una persona (cualquiera, también el botón «Recibir clase»)
deja una fila y la entrega al CRM una sola vez, con reintento si el CRM cae. Un fallo no frena el turno: es
otro ciclo. El cuarto del equipo no cuenta, ni las redes. Apagado por defecto (`CONVERSATION_LECCIONES_MODO`).
"""

import asyncio
import logging
from datetime import datetime, timedelta

from renaser_conversacion.dominio.gestos import sin_respuesta_sql
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora
from renaser_conversacion.workers.sincronizacion import Sincronizacion

PLAZO_DE_RECLAMO = timedelta(minutes=1)
VENTANA = timedelta(minutes=30)  # cuánto atrás se buscan mensajes sin avisar
logger = logging.getLogger("renaser.lecciones")


class AvisoDeRespuesta:
    def __init__(self, almacen, crm=None, reloj=ahora):
        self.almacen, self.crm, self.reloj = almacen, crm, reloj

    async def una_vez(self) -> bool:
        modo = self.almacen.settings.lecciones_modo
        if modo == "apagado" or self.crm is None:
            return False
        t = self.reloj()
        hubo = await asyncio.to_thread(self._registrar_nuevos, t) > 0
        while fila := await asyncio.to_thread(self._reclamar, t):
            hubo = True
            entrega, siguiente = "ENVIADA", None
            if modo == "real":
                try:
                    await self.crm.avisar_respuesta(
                        fila["cuenta_id"],
                        fila["interlocutor"],
                        fila["mensaje_id"],
                        f"leccion-respuesta:{fila['mensaje_id']}",
                    )
                except ErrorDominio as error:
                    logger.warning("lección: el CRM respondió %s al aviso", error.code)
                    if error.retryable:
                        entrega = None
                        siguiente = t + timedelta(seconds=Sincronizacion._demora(fila["intentos"] + 1))
                    else:
                        entrega = "RECHAZADA"
            await asyncio.to_thread(self._cerrar, fila, entrega, siguiente)
        return hubo

    def _registrar_nuevos(self, t: datetime) -> int:
        """Una fila por mensaje entrante de una persona (no del equipo) que aún no tiene su aviso."""
        with self.almacen.conexion() as conn:
            return len(
                conn.execute(
                    """INSERT INTO leccion_aviso(mensaje_id,ambito,cuenta_id,interlocutor)
                    SELECT m.id,m.ambito,m.cuenta_id,i.interlocutor FROM mensaje m
                    JOIN conversacion c ON c.id=m.conversacion_id
                    JOIN identidad_canal i ON i.id=c.identidad_id JOIN cuenta_canal a ON a.id=m.cuenta_id
                    WHERE m.direccion='ENTRANTE' AND NOT c.equipo AND a.proveedor='whatsapp'
                    AND NOT """
                    + sin_respuesta_sql("m")
                    + """ AND m.occurred_at>%s
                    ON CONFLICT(mensaje_id) DO NOTHING RETURNING mensaje_id""",
                    (t - VENTANA,),
                ).fetchall()
            )

    def _reclamar(self, t: datetime):
        with self.almacen.conexion() as conn:
            return conn.execute(
                """UPDATE leccion_aviso SET siguiente_en=%(plazo)s WHERE mensaje_id=(
                SELECT mensaje_id FROM leccion_aviso WHERE entrega='PENDIENTE' AND siguiente_en<=%(t)s
                ORDER BY creada_en LIMIT 1 FOR UPDATE SKIP LOCKED) RETURNING *""",
                {"t": t, "plazo": t + PLAZO_DE_RECLAMO},
            ).fetchone()

    def _cerrar(self, fila: dict, entrega: str | None, siguiente) -> None:
        with self.almacen.conexion() as conn:
            if entrega:
                conn.execute(
                    "UPDATE leccion_aviso SET entrega=%s WHERE mensaje_id=%s", (entrega, fila["mensaje_id"])
                )
            else:
                conn.execute(
                    "UPDATE leccion_aviso SET intentos=intentos+1,siguiente_en=%s WHERE mensaje_id=%s",
                    (siguiente, fila["mensaje_id"]),
                )
