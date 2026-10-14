"""Paso de postulantes del turno y entrega de las bajas a EX (spec 007).

El paso va después de audios y adjuntos y antes de todo lo demás. No escribe nada por su cuenta:
devuelve la respuesta y, aparte, los efectos del vínculo, que `Cola.completar` aplica en su misma
transacción. Si el turno se descarta, no queda nada a medias y el siguiente vuelve a vincular
(`/vinculos` es idempotente en EX).
"""

import asyncio
import logging

from psycopg.types.json import Jsonb
from pydantic import ValidationError

from renaser_conversacion.dominio import postulantes
from renaser_conversacion.dominio.contrato_ex import PeticionTelefono, RechazoVinculo
from renaser_conversacion.dominio.contratos import SobreIntegracion
from renaser_conversacion.dominio.modelos import ErrorDominio, Propuesta, digest, nuevo_id
from renaser_conversacion.workers.cola import ColaIntegracion
from renaser_conversacion.workers.sincronizacion import Sincronizacion

logger = logging.getLogger("renaser.postulantes")


def _propuesta(texto: str, motivo: str) -> Propuesta | None:
    try:
        # Sin datos ni derivación: nada va al CRM de Java y la conversación no pasa a una persona.
        return Propuesta(respuesta=texto, motivo="postulantes:" + motivo)
    except ValidationError:
        return None


def _codigo(error: Exception) -> str:
    # Una petición que no cumple el contrato (p. ej. un wamid fuera de límites) no debe tumbar el
    # turno una y otra vez: se contesta como si EX no respondiera.
    return error.code if isinstance(error, ErrorDominio) else "ex_peticion_invalida"


class PasoPostulantes:
    MODELO = postulantes.MODELO

    def __init__(self, almacen, ex):
        self.almacen, self.ex = almacen, ex

    def _estado(self, turno):
        with self.almacen.conexion() as conn:
            return postulantes.estado_turno(conn, turno)

    async def atender(self, turno: dict) -> tuple[Propuesta, postulantes.EfectosVinculo | None] | None:
        """None: el número no es de un postulante (o cede el paso) y el turno sigue como hoy."""
        if postulantes.cede(turno["entradas"]):
            return None
        estado = await asyncio.to_thread(self._estado, turno)
        if estado["campana"]:
            return None
        telefono = estado["telefono"]
        if estado["esperas"]:
            return await self._vincular(turno, telefono)
        if estado["activos"]:
            try:
                novedades = await self.ex.novedades(telefono)
            except (ErrorDominio, ValidationError) as error:
                logger.warning("EX no entregó novedades: %s", _codigo(error))
                return _propuesta(postulantes.SIN_EX, _codigo(error)), None
            motivo = "novedades" if novedades else "sin_procesos"
            texto = postulantes.novedades_texto(novedades)
            return (_propuesta(texto, motivo) or _propuesta(postulantes.SIN_EX, "respuesta_larga")), None
        if estado["terminado"]:
            # Proceso terminado hace menos de 30 días: no se consulta a EX.
            return _propuesta(postulantes.SIN_PROCESOS, "proceso_terminado"), None
        return None

    async def _vincular(self, turno, telefono):
        primera = turno["entradas"][0]
        wamid = primera["provider_message_id"]
        try:
            respuesta = await self.ex.vincular(
                telefono, wamid, primera["texto"] or "", primera["occurred_at"]
            )
        except (ErrorDominio, ValidationError) as error:
            # Se conserva la espera: el siguiente mensaje vuelve a intentar vincular.
            logger.warning("EX no vinculó: %s", _codigo(error))
            return _propuesta(postulantes.SIN_EX, _codigo(error)), None
        if isinstance(respuesta, RechazoVinculo):
            efectos = postulantes.EfectosVinculo(telefono=telefono, wamid=wamid)
            return _propuesta(respuesta.texto, "ex_" + respuesta.codigo.lower()), efectos
        propuesta = _propuesta(postulantes.bienvenida(respuesta.nombre, respuesta.novedades), "vinculo")
        if propuesta is None:
            return _propuesta(postulantes.SIN_EX, "ex_protocolo_invalido"), None
        efectos = postulantes.EfectosVinculo(
            telefono=telefono,
            wamid=wamid,
            postulaciones=tuple(dict.fromkeys(p.postulacionRef for p in respuesta.postulaciones)),
            marcar=True,
        )
        return propuesta, efectos


class BajasEX:
    """Comunica a EX cada baja (`POST /bajas`) y reintenta, con la espera creciente de
    `Sincronizacion`, hasta que EX responde 2xx. No hereda de `EntregaCRM`: no exige CRM."""

    TIPO, ORIGEN, ENTIDAD = postulantes.TIPO_BAJA, postulantes.ORIGEN_BAJA, postulantes.ENTIDAD_BAJA

    def __init__(self, almacen, ex):
        self.almacen, self.ex = almacen, ex
        self.cola = ColaIntegracion(almacen)

    def _acreditar(self, trabajo) -> str:
        try:
            sobre = SobreIntegracion(
                schema_version=1,
                event_id=trabajo["event_id"],
                type=trabajo["tipo"],
                origin=trabajo["origen"],
                occurred_at=trabajo["occurred_at"],
                ambito=trabajo["ambito"],
                entity_type=trabajo["entity_type"],
                entity_id=trabajo["entidad_id"],
                entity_version=trabajo["secuencia"],
                correlation_id=trabajo["correlation_id"],
                payload=trabajo["payload"],
                payload_hash=trabajo["payload_hash"],
            )
            peticion = PeticionTelefono.model_validate(sobre.payload)
        except ValidationError:
            raise ErrorDominio("evento_invalido", "Baja fuera de contrato", 422) from None
        if (
            digest(sobre.model_dump(mode="json")) != trabajo["envelope_hash"]
            or sobre.type != self.TIPO
            or sobre.origin != self.ORIGEN
            or sobre.entity_type != self.ENTIDAD
        ):
            raise ErrorDominio("evento_no_acreditado", "Origen o hash de la baja inválidos", 422)
        return peticion.telefono

    def _registrar(self, trabajo, estado: str, resultado: dict):
        if not self.cola.completar(trabajo, estado, resultado):
            return
        with self.almacen.conexion() as conn:
            conn.execute(
                "INSERT INTO auditoria(id,ambito,actor,accion,entidad,datos) VALUES(%s,%s,%s,%s,%s,%s)",
                (
                    nuevo_id(),
                    trabajo["ambito"],
                    "bajas-ex",
                    "ex:baja_comunicada" if estado == "APLICADO" else "ex:baja_rechazada",
                    str(trabajo["entidad_id"]),
                    Jsonb({"trabajo_id": str(trabajo["id"]), "estado": estado} | resultado),
                ),
            )

    async def una_vez(self) -> bool:
        trabajo = await asyncio.to_thread(self.cola.tomar, self.TIPO, self.ORIGEN)
        if trabajo is None:
            return False
        try:
            telefono = await asyncio.to_thread(self._acreditar, trabajo)
            await self.ex.baja(telefono)
            await asyncio.to_thread(self._registrar, trabajo, "APLICADO", {"intentos": trabajo["intentos"]})
        except ErrorDominio as error:
            if error.retryable:
                demora = Sincronizacion._demora(trabajo["intentos"])
                await asyncio.to_thread(self.cola.reintentar, trabajo, demora)
            else:
                # Un 4xx distinto de 401/429 es definitivo: queda registrado para revisión, con los
                # estados terminales de Sincronizacion (409 = CONFLICTO; el resto, INTERVENCION).
                await asyncio.to_thread(
                    self._registrar,
                    trabajo,
                    Sincronizacion._terminal(error),
                    {"reason": error.code, "status": error.status},
                )
        return True
