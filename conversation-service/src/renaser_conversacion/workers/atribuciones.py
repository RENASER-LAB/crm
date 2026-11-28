"""Entrega recuperable al CRM de hechos del canal que el CRM aplica: atribuciones de campaña
`(c:…)` (PAR-06) y respuestas de WhatsApp Flows (PAR-04).

Mismo ciclo que las observaciones: la fila y su trabajo nacen con el mensaje entrante; aquí se
vuelve a acreditar contra la base (que el mensaje exista, sea de ese interlocutor y respalde el
payload) y recién entonces se llama al CRM, fuera de cualquier lock SQL. El CRM decide el efecto;
un rechazo (código desconocido, flow_token de otra persona) es terminal y no se reintenta.
"""

import asyncio

from pydantic import ValidationError

from renaser_conversacion.dominio import campanas, flujos, interes, recorridos
from renaser_conversacion.dominio.contratos import (
    AtribucionCRM,
    FlujoCRM,
    InteresRespuestaCRM,
    RecorridoCRM,
    ResultadoAplicacion,
    SobreIntegracion,
)
from renaser_conversacion.dominio.modelos import ErrorDominio, digest
from renaser_conversacion.infraestructura.crm import ClienteCRM
from renaser_conversacion.workers.cola import ColaIntegracion
from renaser_conversacion.workers.sincronizacion import Sincronizacion


def interlocutor_de(s) -> str:
    """Las personas de redes (spec 014) se guardan como `<red>:<id>`; las de WhatsApp, su teléfono."""
    return f"{s.red.lower()}:{s.interlocutor}" if hasattr(s, "red") else s.interlocutor


class EntregaCRM:
    """Base: subclases fijan TIPO, ENTIDAD, MODELO, CAMPO, TABLA y `_respalda`."""

    ORIGEN = "conversation-service"
    TIPO = ENTIDAD = CAMPO = TABLA = ""
    MODELO = None
    # Qué columna ubica la fila de respaldo: casi siempre es la entidad del sobre; las respuestas de interés
    # tienen por entidad la oferta del CRM, así que se ubican por el id del evento.
    POR_EVENTO = False

    def __init__(self, almacen, crm=None):
        self.almacen, self.crm = almacen, crm
        self.cola = ColaIntegracion(almacen)

    def _respalda(self, row: dict, payload) -> bool:
        raise NotImplementedError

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
            payload = self.MODELO.model_validate(sobre.payload)
        except ValidationError:
            raise ErrorDominio("evento_invalido", "Evento fuera de contrato", 422) from None
        if (
            digest(sobre.model_dump(mode="json")) != trabajo["envelope_hash"]
            or sobre.type != self.TIPO
            or sobre.origin != self.ORIGEN
            or sobre.entity_type != self.ENTIDAD
            or getattr(payload, self.CAMPO) != sobre.entity_id
        ):
            raise ErrorDominio("evento_no_acreditado", "Origen o hash del evento inválidos", 422)
        s = payload.subject_ref
        donde = "x.event_id" if self.POR_EVENTO else "x.id"
        with self.almacen.conexion() as conn:
            row = conn.execute(
                f"""SELECT x.*,m.cuenta_id,m.conversacion_id AS mensaje_conversacion,m.direccion,
                m.tipo AS mensaje_tipo,m.texto,m.contenido,m.provider_message_id,m.occurred_at,
                m.payload_hash,i.interlocutor
                FROM {self.TABLA} x JOIN mensaje m ON m.id=x.mensaje_id
                JOIN conversacion c ON c.id=x.conversacion_id
                JOIN identidad_canal i ON i.id=c.identidad_id WHERE {donde}=%s""",  # noqa: S608
                (sobre.event_id if self.POR_EVENTO else sobre.entity_id,),
            ).fetchone()
        if not row or (
            row["ambito"] != sobre.ambito
            or row["direccion"] != "ENTRANTE"
            or row["cuenta_id"] != s.account_id
            or row["conversacion_id"] != s.conversation_id
            or row["mensaje_conversacion"] != s.conversation_id
            or row["mensaje_id"] != s.message_id
            or row["provider_message_id"] != s.provider_message_id
            or row["occurred_at"] != s.occurred_at
            or row["payload_hash"] != s.evidence_hash
            or row["interlocutor"] != interlocutor_de(s)
            or not self._respalda(row, payload)
        ):
            raise ErrorDominio("evento_no_acreditado", "La evidencia no corresponde al interlocutor", 422)
        return sobre

    async def una_vez(self):
        if self.crm is None:
            # Sin CRM los eventos quedan pendientes y visibles; no se reclama ningún trabajo.
            return False
        trabajo = await asyncio.to_thread(self.cola.tomar, self.TIPO, self.ORIGEN)
        if trabajo is None:
            return False
        try:
            sobre = await asyncio.to_thread(self._acreditar, trabajo)
            resultado = await self.crm.registrar_evento(sobre)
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


class Atribuciones(EntregaCRM):
    TIPO, ENTIDAD, CAMPO, TABLA = campanas.TIPO, campanas.ENTIDAD, "atribucion_id", "atribucion_campana"
    MODELO = AtribucionCRM

    def _respalda(self, row, payload):
        return (
            row["mensaje_tipo"] == "text"
            and row["codigo"] == payload.codigo
            # Con código en el texto debe ser el mismo; sin código (spec 037) la atribuyó la frase de entrada.
            and campanas.codigo_en(row["texto"]) in (None, payload.codigo)
        )


class InteresRespuestas(EntregaCRM):
    """«Sí» y «Ahora no» a un ofrecimiento de la landing (spec 026) llegan al CRM en orden por oferta."""

    TIPO, ENTIDAD, CAMPO, TABLA = interes.TIPO, interes.ENTIDAD, "interes_mensaje_id", "interes_respuesta"
    MODELO = InteresRespuestaCRM
    POR_EVENTO = True

    def _respalda(self, row, payload):
        return (
            row["interes_mensaje_id"] == payload.interes_mensaje_id
            and row["respuesta"] == payload.respuesta
            and row["evento_id"] == payload.evento_id
        )


class Flujos(EntregaCRM):
    TIPO, ENTIDAD, CAMPO, TABLA = flujos.TIPO, flujos.ENTIDAD, "flujo_id", "flujo_respuesta"
    MODELO = FlujoCRM

    def _respalda(self, row, payload):
        # El payload sale del mensaje guardado, no de lo que diga la fila: se vuelve a leer.
        leida = (
            flujos.respuesta(row["contenido"])
            if flujos.es_formulario(row["mensaje_tipo"], row["contenido"])
            else None
        )
        return (
            leida == (payload.flow_token, payload.datos)
            and row["flow_token"] == payload.flow_token
            and row["datos"] == payload.datos
        )


# El cliente del CRM aplica estos eventos con el protocolo de las observaciones (reconciliar, POST
# idempotente, reconciliar): `recorrido.cambio` va a `/recorridos` (spec 012).
ClienteCRM.EVENTOS[recorridos.TIPO_SOBRE] = (
    recorridos.ENTIDAD_SOBRE,
    RecorridoCRM,
    "recorrido_id",
    "/recorridos",
)


class RecorridosCambio(EntregaCRM):
    """Cada cambio del recorrido de una persona (`recorrido_evento`) llega al CRM en orden por recorrido,
    para la ficha y el conteo por estado. El CRM solo lo proyecta: la autoridad del recorrido es el bot."""

    TIPO, ENTIDAD, CAMPO, TABLA = recorridos.TIPO_SOBRE, recorridos.ENTIDAD_SOBRE, "recorrido_id", "recorrido"
    MODELO = RecorridoCRM

    def _acreditar(self, trabajo):
        # La evidencia no es un mensaje que dé origen a la fila (el cambio puede venir de un hecho del
        # CRM): se acredita contra el evento guardado y el último mensaje de la persona.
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
            payload = RecorridoCRM.model_validate(sobre.payload)
        except ValidationError:
            raise ErrorDominio("evento_invalido", "Evento fuera de contrato", 422) from None
        if (
            digest(sobre.model_dump(mode="json")) != trabajo["envelope_hash"]
            or sobre.type != self.TIPO
            or sobre.origin != self.ORIGEN
            or sobre.entity_type != self.ENTIDAD
            or payload.recorrido_id != sobre.entity_id
        ):
            raise ErrorDominio("evento_no_acreditado", "Origen o hash del evento inválidos", 422)
        s = payload.subject_ref
        with self.almacen.conexion() as conn:
            fila = conn.execute(
                """SELECT e.secuencia,r.ambito,r.conversacion_id,r.campana_id,c.cuenta_id,i.interlocutor,
                m.direccion,m.conversacion_id AS mensaje_conversacion,m.provider_message_id,m.occurred_at,
                m.payload_hash
                FROM recorrido_evento e JOIN recorrido r ON r.id=e.recorrido_id
                JOIN conversacion c ON c.id=r.conversacion_id
                JOIN identidad_canal i ON i.id=c.identidad_id
                LEFT JOIN mensaje m ON m.id=%s
                WHERE e.id=%s AND e.recorrido_id=%s""",
                (s.message_id, sobre.event_id, payload.recorrido_id),
            ).fetchone()
        if not fila or (
            fila["secuencia"] != sobre.entity_version
            or fila["ambito"] != sobre.ambito
            or fila["conversacion_id"] != s.conversation_id
            or fila["campana_id"] != payload.campana_id
            or fila["cuenta_id"] != s.account_id
            or fila["interlocutor"] != s.interlocutor
            or fila["direccion"] != "ENTRANTE"
            or fila["mensaje_conversacion"] != s.conversation_id
            or fila["provider_message_id"] != s.provider_message_id
            or fila["occurred_at"] != s.occurred_at
            or fila["payload_hash"] != s.evidence_hash
        ):
            raise ErrorDominio("evento_no_acreditado", "La evidencia no corresponde al recorrido", 422)
        return sobre
