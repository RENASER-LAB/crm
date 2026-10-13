"""Conocimiento del CRM: lee su feed de publicaciones y lo ingresa como conocimiento publicado.

El CRM resuelve qué eventos y campañas están vigentes (con días, sede y consentimiento) y lo expone
por cursor; aquí cada elemento entra por el mismo camino que una publicación de la bandeja
(Publicaciones.ingresar), con una credencial de servicio propia `knowledge:publish`.

Los IDs del sobre salen de la propia publicación (fuente, entidad, revisión), así que releer el feed
desde el principio tras un reinicio repite los mismos eventos y la deduplicación los ignora: el
cursor puede vivir en memoria.
"""

import asyncio
import hashlib
import logging
import time
from datetime import datetime
from uuid import UUID

from pydantic import ValidationError

from renaser_conversacion.dominio.contratos import SobreIntegracion
from renaser_conversacion.dominio.modelos import ErrorDominio, digest
from renaser_conversacion.dominio.publicaciones import TIPO, Publicaciones
from renaser_conversacion.infraestructura.autenticacion import Autenticacion

logger = logging.getLogger("renaser.worker.conocimiento")


def id_estable(*partes: str, ms: int) -> UUID:
    """UUIDv7 determinista: misma entrada, mismo ID (48 bits de tiempo y el resto del sha256)."""
    h = hashlib.sha256("|".join(partes).encode()).digest()
    rand_a = int.from_bytes(h[0:2], "big") & 0x0FFF
    rand_b = int.from_bytes(h[2:10], "big") & ((1 << 62) - 1)
    return UUID(int=(ms & ((1 << 48) - 1)) << 80 | 0x7 << 76 | rand_a << 64 | 0b10 << 62 | rand_b)


class ConocimientoCRM:
    INTERVALO_S = 60
    REINTENTO_S = 10

    def __init__(self, almacen, crm, cuentas):
        self.almacen = almacen
        self.crm = crm
        self.cuentas = sorted(cuentas)
        self.publicaciones = Publicaciones(almacen)
        self.cursores: dict[UUID, str | None] = {}
        self.principales: dict[str, dict] = {}
        self.proxima = 0.0

    def _ambito(self, cuenta: UUID) -> str | None:
        with self.almacen.conexion() as conn:
            row = conn.execute("SELECT ambito FROM cuenta_canal WHERE id=%s", (cuenta,)).fetchone()
        return row["ambito"] if row else None

    def _principal(self, ambito: str, cuenta: UUID) -> dict:
        if ambito not in self.principales:
            autenticacion = Autenticacion(self.almacen)
            token = autenticacion.alta_servicio(ambito, ["knowledge:publish"], [cuenta])
            self.principales[ambito] = autenticacion.servicio(token)
        return self.principales[ambito]

    @staticmethod
    def sobre(ambito: str, item: dict) -> SobreIntegracion:
        publicada = datetime.fromisoformat(str(item["published_at"]).replace("Z", "+00:00"))
        ms = int(publicada.timestamp() * 1000)
        entidad = (ambito, str(item["source"]), str(item["external_entity"]))
        revision = str(item["revision"])
        return SobreIntegracion(
            schema_version=1,
            event_id=id_estable("evento", *entidad, revision, ms=ms),
            type=TIPO,
            origin=item["source"],
            occurred_at=publicada,
            ambito=ambito,
            entity_type="publicacion",
            entity_id=id_estable("entidad", *entidad, ms=0),
            entity_version=item["revision"],
            correlation_id=id_estable("correlacion", *entidad, revision, ms=ms),
            payload=item,
            payload_hash=digest(item),
        )

    def _ingresar(self, ambito: str, cuenta: UUID, item: dict) -> None:
        try:
            sobre = self.sobre(ambito, item)
            self.publicaciones.ingresar(self._principal(ambito, cuenta), sobre, str(sobre.event_id))
        except ErrorDominio as error:
            if error.code == "acceso_revocado":
                # La credencial interna caducó (30 días): se crea otra en la próxima vuelta.
                self.principales.pop(ambito, None)
                raise
            logger.warning(
                "conocimiento.publicacion_rechazada entidad=%s motivo=%s",
                item.get("external_entity"),
                error.code,
            )
        except (ValidationError, KeyError, ValueError, TypeError):
            logger.warning(
                "conocimiento.publicacion_fuera_de_contrato entidad=%s", item.get("external_entity")
            )

    async def una_vez(self) -> bool:
        if time.monotonic() < self.proxima:
            return False
        self.proxima = time.monotonic() + self.INTERVALO_S
        hubo = False
        for cuenta in self.cuentas:
            try:
                ambito = await asyncio.to_thread(self._ambito, cuenta)
                if not ambito:
                    continue
                while True:
                    anterior = self.cursores.get(cuenta)
                    datos = await self.crm.feed_publicaciones(cuenta, anterior)
                    for item in datos["items"]:
                        await asyncio.to_thread(self._ingresar, ambito, cuenta, item)
                        hubo = True
                    self.cursores[cuenta] = datos["next_cursor"]
                    if not datos["items"] or datos["next_cursor"] in (None, anterior):
                        break
            except ErrorDominio as error:
                # El CRM caído o una credencial vencida no frenan la conversación. Se reintenta pronto:
                # tras un reinicio del CRM, un minuto sin conocimiento deriva a una persona lo que el
                # bot sí sabría contestar.
                logger.warning("conocimiento.feed_no_disponible cuenta=%s motivo=%s", cuenta, error.code)
                self.proxima = min(self.proxima, time.monotonic() + self.REINTENTO_S)
        return hubo
