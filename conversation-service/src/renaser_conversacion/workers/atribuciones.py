"""Entrega recuperable de atribuciones de campaña `(c:…)` al CRM (PAR-06).

Mismo ciclo que las observaciones: la fila y su trabajo nacen con el mensaje entrante; aquí se
vuelve a acreditar contra la base (que el mensaje exista, sea de ese interlocutor y traiga ese
código) y recién entonces se llama al CRM, fuera de cualquier lock SQL. El CRM decide si el código
existe; un código desconocido vuelve RECHAZADO y no se reintenta.
"""

import asyncio

from pydantic import ValidationError

from renaser_conversacion.dominio.campanas import ENTIDAD, ORIGEN, TIPO, codigo_en
from renaser_conversacion.dominio.contratos import AtribucionCRM, ResultadoAplicacion, SobreIntegracion
from renaser_conversacion.dominio.modelos import ErrorDominio, digest
from renaser_conversacion.workers.cola import ColaIntegracion
from renaser_conversacion.workers.sincronizacion import Sincronizacion


class Atribuciones:
    TIPO, ORIGEN = TIPO, ORIGEN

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
            atribucion = AtribucionCRM.model_validate(sobre.payload)
        except ValidationError:
            raise ErrorDominio("atribucion_invalida", "Atribución fuera de contrato", 422) from None
        if (
            digest(sobre.model_dump(mode="json")) != trabajo["envelope_hash"]
            or sobre.type != TIPO
            or sobre.origin != ORIGEN
            or sobre.entity_type != ENTIDAD
            or atribucion.atribucion_id != sobre.entity_id
        ):
            raise ErrorDominio("atribucion_no_acreditada", "Origen o hash de atribución inválidos", 422)
        s = atribucion.subject_ref
        with self.almacen.conexion() as conn:
            row = conn.execute(
                """SELECT a.*,m.cuenta_id,m.conversacion_id AS mensaje_conversacion,m.direccion,
                m.tipo AS mensaje_tipo,m.texto,m.provider_message_id,m.occurred_at,m.payload_hash,
                i.interlocutor
                FROM atribucion_campana a JOIN mensaje m ON m.id=a.mensaje_id
                JOIN conversacion c ON c.id=a.conversacion_id
                JOIN identidad_canal i ON i.id=c.identidad_id WHERE a.id=%s""",
                (atribucion.atribucion_id,),
            ).fetchone()
        if not row or (
            row["ambito"] != sobre.ambito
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
            or row["codigo"] != atribucion.codigo
            or codigo_en(row["texto"]) != atribucion.codigo
        ):
            raise ErrorDominio("atribucion_no_acreditada", "La evidencia no corresponde al interlocutor", 422)
        return sobre

    async def una_vez(self):
        if self.crm is None:
            # Sin CRM las atribuciones quedan pendientes y visibles; no se reclama ningún trabajo.
            return False
        trabajo = await asyncio.to_thread(self.cola.tomar, self.TIPO, self.ORIGEN)
        if trabajo is None:
            return False
        try:
            sobre = await asyncio.to_thread(self._acreditar, trabajo)
            resultado = await self.crm.registrar_atribucion(sobre)
            resultado = ResultadoAplicacion.model_validate(resultado.model_dump(mode="json"))
            if resultado.event_id != sobre.event_id:
                raise ErrorDominio("crm_protocolo_invalido", "Resultado de otro evento", 502)
            await asyncio.to_thread(
                self.cola.completar, trabajo, resultado.estado, resultado.model_dump(mode="json")
            )
        except ErrorDominio as error:
            if error.retryable:
                demora = Sincronizacion._demora(trabajo["intentos"])
                await asyncio.to_thread(self.cola.reintentar, trabajo, demora)
            else:
                await asyncio.to_thread(
                    self.cola.completar, trabajo, Sincronizacion._terminal(error), {"reason": error.code}
                )
        except ValidationError:
            await asyncio.to_thread(
                self.cola.completar, trabajo, "INTERVENCION", {"reason": "crm_protocolo_invalido"}
            )
        return True
