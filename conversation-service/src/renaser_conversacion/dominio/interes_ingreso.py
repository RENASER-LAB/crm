"""El toque de «Sí» o «Ahora no» de un ofrecimiento de la landing, al llegar (spec 026).

Corre dentro de la transacción del ingreso, igual que las atribuciones de campaña: se guarda la respuesta, un
solo evento (o la fila elegida de la lista) se atribuye a su campaña como si la persona hubiera escrito
`(c:<código>)` —por `registrar_atribucion`, con `codigo_dado`— y se encola el sobre `interes.respuesta`
hacia el CRM por la cola de integración ordenada. Qué contestar lo decide `interes_respuesta.py`.
"""

from dataclasses import dataclass

from renaser_conversacion.dominio import interes
from renaser_conversacion.dominio.contratos import InteresRespuestaCRM, SobreIntegracion, SujetoCanal
from renaser_conversacion.dominio.modelos import digest, nuevo_id
from renaser_conversacion.infraestructura import ofertas_interes


@dataclass
class Respuesta:
    oferta: dict
    respuesta: str  # SI | NO
    evento: dict | None  # el evento elegido: el único de la oferta o la fila de la lista


def elegida(oferta: dict, accion: str, posicion: int | None) -> Respuesta | None:
    eventos = oferta["eventos"]
    if accion == interes.NO:
        return Respuesta(oferta, "NO", None)
    if accion == interes.SI:
        return Respuesta(oferta, "SI", eventos[0] if len(eventos) == 1 else None)
    if posicion is None or posicion >= len(eventos):
        return None
    return Respuesta(oferta, "SI", eventos[posicion])


def leer_respuesta(conn, cuenta: dict, mensaje: dict) -> Respuesta | None:
    """La respuesta que trae un mensaje entrante, si es un toque de una oferta de ESTA persona y ESTE
    número."""
    leida = interes.leer(interes.payload_de(mensaje["tipo"], mensaje["contenido"]))
    if leida is None:
        return None
    accion, oferta_id, posicion = leida
    oferta = ofertas_interes.de_la_persona(
        conn, oferta_id, cuenta["id"], mensaje["interlocutor"], bloquear=True
    )
    return elegida(oferta, accion, posicion) if oferta else None


def registrar_respuesta(conn, almacen, cuenta: dict, convo: dict, mensaje: dict, r: Respuesta) -> None:
    """Guarda la respuesta y encola su entrega al CRM en la misma transacción del ingreso. Idempotente por
    mensaje."""
    # Import tardío: la cola depende del almacén, que llama aquí durante el ingreso.
    from renaser_conversacion.workers.cola import ColaIntegracion

    evento_id = r.evento["evento_id"] if r.evento else None
    guardada = ofertas_interes.guardar_respuesta(
        conn, cuenta, r.oferta, convo["id"], mensaje["id"], r.respuesta, evento_id
    )
    if guardada is None:
        return
    event_id, secuencia, instante = guardada
    payload = InteresRespuestaCRM(
        subject_ref=SujetoCanal(
            account_id=cuenta["id"],
            conversation_id=convo["id"],
            interlocutor=mensaje["interlocutor"],
            message_id=mensaje["id"],
            provider_message_id=mensaje["provider_message_id"],
            occurred_at=mensaje["occurred_at"],
            evidence_hash=mensaje["payload_hash"],
        ),
        interes_mensaje_id=r.oferta["interes_mensaje_id"],
        respuesta=r.respuesta,
        evento_id=evento_id,
    ).model_dump(mode="json")
    sobre = SobreIntegracion(
        schema_version=1,
        event_id=event_id,
        type=interes.TIPO,
        origin=interes.ORIGEN,
        occurred_at=instante,
        ambito=cuenta["ambito"],
        entity_type=interes.ENTIDAD,
        entity_id=r.oferta["interes_mensaje_id"],
        entity_version=secuencia,
        correlation_id=nuevo_id(),
        payload=payload,
        payload_hash=digest(payload),
    )
    ColaIntegracion(almacen).encolar(sobre, conn=conn)
