"""Respuestas de WhatsApp Flows (`interactive.nfm_reply`) en el recorrido nuevo (PAR-04).

Las encuestas (`feedback_evento`) y la elección de días (`seleccion_dias`) vuelven como un
`response_json` con `flow_token = "<nombreFlow>:<asistenteId>"`. El servicio no decide nada con
ellas: las conserva con el mensaje y las entrega al CRM (`flujo.respondido`), que valida que el
asistente sea de ese teléfono y aplica el mismo efecto que el bot heredado.

Para el modelo una respuesta de Flow no es texto: no se le muestra el JSON crudo ni dispara un
turno propio.
"""

import json

from psycopg.types.json import Jsonb
from pydantic import TypeAdapter, ValidationError

from renaser_conversacion.dominio.contratos import (
    DatosFlujo,
    FlujoCRM,
    SobreIntegracion,
    SujetoCanal,
    TokenFlujo,
)
from renaser_conversacion.dominio.modelos import ahora, digest, nuevo_id

TIPO, ENTIDAD, ORIGEN = "flujo.respondido", "flujo", "conversation-service"
MAX_RESPUESTA = 16 * 1024
# Lo único que ve el modelo de un mensaje de Flow.
CONTENIDO_NEUTRO = {"type": "interactive", "interactive": {"type": "nfm_reply"}}
_TOKEN, _DATOS = TypeAdapter(TokenFlujo), TypeAdapter(DatosFlujo)


def es_formulario(tipo: str, contenido: dict | None) -> bool:
    return tipo == "interactive" and ((contenido or {}).get("interactive") or {}).get("type") == "nfm_reply"


def respuesta(contenido: dict) -> tuple[str, dict] | None:
    """(flow_token, datos) acotados, o None si la respuesta no cumple el contrato."""
    crudo = ((contenido.get("interactive") or {}).get("nfm_reply") or {}).get("response_json")
    if not isinstance(crudo, str) or len(crudo) > MAX_RESPUESTA:
        return None
    try:
        datos = json.loads(crudo)
    except ValueError:
        return None
    if not isinstance(datos, dict):
        return None
    token = datos.pop("flow_token", None)
    try:
        _TOKEN.validate_python(token)
        _DATOS.validate_python(datos)
    except ValidationError:
        return None
    return token, datos


def registrar_flujo(conn, almacen, cuenta: dict, convo: dict, mensaje: dict) -> bool:
    """Guarda la respuesta y encola su entrega al CRM en la misma transacción del ingreso.

    Idempotente por mensaje (UNIQUE). Devuelve True si el mensaje era una respuesta de Flow
    válida.
    """
    # Import tardío: la cola depende del almacén, que llama aquí durante el ingreso.
    from renaser_conversacion.workers.cola import ColaIntegracion

    if not es_formulario(mensaje["tipo"], mensaje["contenido"]):
        return False
    leida = respuesta(mensaje["contenido"])
    if leida is None:
        return False
    token, datos = leida
    fid = nuevo_id()
    nueva = conn.execute(
        """INSERT INTO flujo_respuesta(id,ambito,conversacion_id,mensaje_id,flow_token,datos)
        VALUES(%s,%s,%s,%s,%s,%s) ON CONFLICT(mensaje_id) DO NOTHING RETURNING id""",
        (fid, cuenta["ambito"], convo["id"], mensaje["id"], token, Jsonb(datos)),
    ).fetchone()
    if not nueva:
        return True
    payload = FlujoCRM(
        subject_ref=SujetoCanal(
            account_id=cuenta["id"],
            conversation_id=convo["id"],
            interlocutor=mensaje["interlocutor"],
            message_id=mensaje["id"],
            provider_message_id=mensaje["provider_message_id"],
            occurred_at=mensaje["occurred_at"],
            evidence_hash=mensaje["payload_hash"],
        ),
        flujo_id=fid,
        flow_token=token,
        datos=datos,
    ).model_dump(mode="json")
    sobre = SobreIntegracion(
        schema_version=1,
        event_id=nuevo_id(),
        type=TIPO,
        origin=ORIGEN,
        occurred_at=ahora(),
        ambito=cuenta["ambito"],
        entity_type=ENTIDAD,
        entity_id=fid,
        entity_version=1,
        correlation_id=nuevo_id(),
        payload=payload,
        payload_hash=digest(payload),
    )
    ColaIntegracion(almacen).encolar(sobre, conn=conn)
    return True
