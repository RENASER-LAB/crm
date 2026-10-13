"""Entrega recuperable de observaciones acreditadas; nunca llama al CRM bajo locks SQL."""

import asyncio
import random

from pydantic import ValidationError

from renaser_conversacion.agentes.validadores import validar
from renaser_conversacion.dominio import captacion
from renaser_conversacion.dominio.campanas import sin_codigo
from renaser_conversacion.dominio.contratos import CapturaCRM, ResultadoAplicacion, SobreIntegracion
from renaser_conversacion.dominio.modelos import DatoCaptado, ErrorDominio, Propuesta, digest
from renaser_conversacion.workers.cola import ColaIntegracion


class Sincronizacion:
    TIPO, ORIGEN = "observacion.captada", "conversation-service"

    def __init__(self, almacen, crm=None):
        self.almacen, self.crm = almacen, crm
        self.cola = ColaIntegracion(almacen)

    def _acreditar(self, trabajo):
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
            captura = CapturaCRM.model_validate(sobre.payload)
        except ValidationError:
            raise ErrorDominio("observacion_invalida", "Observación fuera de contrato", 422) from None
        if (
            digest(sobre.model_dump(mode="json")) != trabajo["envelope_hash"]
            or sobre.type != "observacion.captada"
            or sobre.origin != "conversation-service"
            or sobre.entity_type != "observacion"
            or captura.observacion_id != sobre.entity_id
        ):
            raise ErrorDominio("observacion_no_acreditada", "Origen o hash de observación inválidos", 422)
        with self.almacen.conexion() as conn:
            row = conn.execute(
                """SELECT o.*,m.cuenta_id,m.conversacion_id AS mensaje_conversacion,m.direccion,
                m.tipo AS mensaje_tipo,m.texto,m.provider_message_id,m.occurred_at,m.payload_hash,
                i.interlocutor,c.ambito AS conversacion_ambito
                FROM observacion o JOIN mensaje m ON m.id=o.mensaje_id
                JOIN conversacion c ON c.id=o.conversacion_id
                JOIN identidad_canal i ON i.id=c.identidad_id WHERE o.id=%s""",
                (captura.observacion_id,),
            ).fetchone()
            s = captura.subject_ref
            if row and row["ambito"] == sobre.ambito and row["revision"] > sobre.entity_version:
                # Una versión posterior de la misma observación ya reemplazó este evento.
                raise ErrorDominio("evento_obsoleto", "Existe una versión posterior de la observación", 409)
            if not row or (
                row["ambito"] != sobre.ambito
                or row["conversacion_ambito"] != sobre.ambito
                or row["revision"] != sobre.entity_version
                or row["direccion"] != "ENTRANTE"
                or row["mensaje_tipo"] != "text"
                or row["cuenta_id"] != s.account_id
                or row["conversacion_id"] != s.conversation_id
                or row["mensaje_conversacion"] != s.conversation_id
                or row["mensaje_id"] != s.message_id
                or row["provider_message_id"] != s.provider_message_id
                or row["occurred_at"] != s.occurred_at
                or row["payload_hash"] != s.evidence_hash
                or row["interlocutor"] != s.interlocutor
                or row["sujeto"] != captura.sujeto
                or row["campo"] != captura.campo
                or row["valor"] != captura.valor
                or row["evidencia"] != captura.evidencia
                # La evidencia se tomó del texto sin el enlace (c:…) de campaña (workers/cola.py).
                or sin_codigo(row["texto"]) != captura.evidencia
                or float(row["confianza"]) != captura.confianza
                or row["version_base_crm"] != captura.version_base_crm
            ):
                raise ErrorDominio(
                    "observacion_no_acreditada", "La evidencia no corresponde al interlocutor", 422
                )
            # Se repite el validador determinista: una observación SQL nunca autoriza por sí sola
            # capturar datos de terceros o referencias ambiguas.
            dato = DatoCaptado(
                campo=captura.campo,
                valor=captura.valor,
                evidencia=captura.evidencia,
                confianza=captura.confianza,
            )
            if row["productor"] == captacion.MODELO:
                # La captación pregunta y la persona contesta suelto («Ana Torres», «Arequipa»): el
                # validador de propuestas del modelo pide «me llamo …» y lo rechazaría siempre.
                acreditada = captacion.dato_acreditable(dato.campo, dato.valor, sin_codigo(row["texto"]))
            else:
                aceptada = validar(
                    Propuesta(respuesta="Verificación", datos=[dato]),
                    {"entradas": [{"texto": sin_codigo(row["texto"])}], "publicaciones": []},
                )
                acreditada = aceptada.datos == [dato]
            if not acreditada:
                raise ErrorDominio("observacion_ambigua", "La observación requiere revisión humana", 422)
        return sobre

    @staticmethod
    def _demora(intentos):
        base = min(300, 2 ** min(intentos, 9))
        return base * random.SystemRandom().uniform(0.75, 1.25)

    @staticmethod
    def _terminal(error: ErrorDominio) -> str:
        """Conflictos y rechazos son terminales: se conservan para revisión, sin retry infinito."""
        if error.code == "evento_obsoleto":
            return "RECHAZADO"
        return "CONFLICTO" if error.status == 409 else "INTERVENCION"

    async def una_vez(self):
        if self.crm is None:
            # Sin CRM las capturas quedan pendientes y visibles; no se reclama ningún trabajo.
            return False
        trabajo = await asyncio.to_thread(self.cola.tomar, self.TIPO, self.ORIGEN)
        if trabajo is None:
            return False
        try:
            sobre = await asyncio.to_thread(self._acreditar, trabajo)
            resultado = await self.crm.registrar_observacion(sobre)
            resultado = ResultadoAplicacion.model_validate(resultado.model_dump(mode="json"))
            if resultado.event_id != sobre.event_id:
                raise ErrorDominio("crm_protocolo_invalido", "Resultado de otro evento", 502)
            await asyncio.to_thread(
                self.cola.completar, trabajo, resultado.estado, resultado.model_dump(mode="json")
            )
        except ErrorDominio as error:
            if error.retryable:
                await asyncio.to_thread(self.cola.reintentar, trabajo, self._demora(trabajo["intentos"]))
            else:
                await asyncio.to_thread(
                    self.cola.completar, trabajo, self._terminal(error), {"reason": error.code}
                )
        except ValidationError:
            await asyncio.to_thread(
                self.cola.completar, trabajo, "INTERVENCION", {"reason": "crm_protocolo_invalido"}
            )
        return True
