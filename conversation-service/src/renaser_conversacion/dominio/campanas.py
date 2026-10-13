"""Enlace de campaña `(c:<código>)` en el texto de la persona (PAR-06).

Mismo contrato que `OrigenDelContacto.CODIGO` del CRM
(`specs/001-campanas-landing-html/contracts/bot-texto-campana.md`): ocho caracteres base32 sin
i, l, o ni u. El `:` impide confundirlo con el `(slug)` de un evento.

El código es metadato del enlace, no lo que la persona dijo: se conserva como atribución y se le
quita al texto que leen el modelo y los validadores.
"""

import re

from renaser_conversacion.dominio.contratos import AtribucionCRM, SobreIntegracion, SujetoCanal
from renaser_conversacion.dominio.modelos import ahora, digest, nuevo_id

CODIGO = re.compile(r"\(c:([0-9a-hjkmnp-tv-z]{8})\)", re.IGNORECASE)
_CON_ESPACIO = re.compile(r"\s*" + CODIGO.pattern, re.IGNORECASE)


def codigo_en(texto: str | None) -> str | None:
    """El primer código del texto, en minúsculas; None si no trae ninguno."""
    m = CODIGO.search(texto or "")
    return m.group(1).lower() if m else None


def sin_codigo(texto: str) -> str:
    return _CON_ESPACIO.sub("", texto).strip() if CODIGO.search(texto) else texto


TIPO, ENTIDAD, ORIGEN = "atribucion.campana", "atribucion", "conversation-service"


def registrar_atribucion(conn, almacen, cuenta: dict, convo: dict, mensaje: dict) -> bool:
    """Guarda el código del mensaje y encola su entrega al CRM en la misma transacción del ingreso.

    Idempotente por mensaje: un webhook repetido no llega aquí (inbox) y, si llegara, el UNIQUE
    del mensaje no deja otra fila. Devuelve True si el mensaje traía un código.
    """
    # Import tardío: la cola depende del almacén, que llama aquí durante el ingreso.
    from renaser_conversacion.workers.cola import ColaIntegracion

    codigo = codigo_en(mensaje["texto"]) if mensaje["tipo"] == "text" else None
    if not codigo:
        return False
    aid = nuevo_id()
    nueva = conn.execute(
        """INSERT INTO atribucion_campana(id,ambito,conversacion_id,mensaje_id,codigo)
        VALUES(%s,%s,%s,%s,%s) ON CONFLICT(mensaje_id) DO NOTHING RETURNING id""",
        (aid, cuenta["ambito"], convo["id"], mensaje["id"], codigo),
    ).fetchone()
    if not nueva:
        return True
    payload = AtribucionCRM(
        subject_ref=SujetoCanal(
            account_id=cuenta["id"],
            conversation_id=convo["id"],
            interlocutor=mensaje["interlocutor"],
            message_id=mensaje["id"],
            provider_message_id=mensaje["provider_message_id"],
            occurred_at=mensaje["occurred_at"],
            evidence_hash=mensaje["payload_hash"],
        ),
        atribucion_id=aid,
        codigo=codigo,
        canal="WHATSAPP",
    ).model_dump(mode="json")
    sobre = SobreIntegracion(
        schema_version=1,
        event_id=nuevo_id(),
        type=TIPO,
        origin=ORIGEN,
        occurred_at=ahora(),
        ambito=cuenta["ambito"],
        entity_type=ENTIDAD,
        entity_id=aid,
        entity_version=1,
        correlation_id=nuevo_id(),
        payload=payload,
        payload_hash=digest(payload),
    )
    ColaIntegracion(almacen).encolar(sobre, conn=conn)
    return True
