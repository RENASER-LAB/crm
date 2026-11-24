"""Enlace de campaña `(c:<código>)` en el texto de la persona (PAR-06).

Mismo contrato que `OrigenDelContacto.CODIGO` del CRM
(`specs/001-campanas-landing-html/contracts/bot-texto-campana.md`): ocho caracteres base32 sin
i, l, o ni u. El `:` impide confundirlo con el `(slug)` de un evento.

El código es metadato del enlace, no lo que la persona dijo: se conserva como atribución y se le
quita al texto que leen el modelo y los validadores.
"""

import re

from renaser_conversacion.dominio.contratos import AtribucionCRM, SobreIntegracion, sujeto_de
from renaser_conversacion.dominio.modelos import ahora, digest, nuevo_id
from renaser_conversacion.portero.dominio import vinculo

CODIGO_CAMPANA = re.compile(r"[0-9a-hjkmnp-tv-z]{8}")
CODIGO = re.compile(r"\(c:([0-9a-hjkmnp-tv-z]{8})\)", re.IGNORECASE)
_CON_ESPACIO = re.compile(r"\s*" + CODIGO.pattern, re.IGNORECASE)
VINCULO = vinculo.PATRON
_CON_ESPACIO_R = re.compile(r"\s*" + VINCULO.pattern, re.IGNORECASE)


def codigo_en(texto: str | None) -> str | None:
    """El primer código del texto, en minúsculas; None si no trae ninguno."""
    m = CODIGO.search(texto or "")
    return m.group(1).lower() if m else None


def sin_codigo(texto: str) -> str:
    """Quita los códigos del enlace: `(c:…)` de campaña y `(r:…)` de vínculo con una red (spec 014)."""
    if not (CODIGO.search(texto) or VINCULO.search(texto)):
        return texto
    return _CON_ESPACIO_R.sub("", _CON_ESPACIO.sub("", texto)).strip()


def campana_de_la_cuenta(turno: dict) -> str | None:
    """La campaña de la cuenta por la que escribe la persona (spec 016): la que trae su último mensaje. Solo
    las cuentas de red con propósito `EVENTO` la traen; para WhatsApp y las demás es None."""
    if not turno.get("entradas"):
        return None
    codigo = ((turno["entradas"][-1].get("contenido") or {}).get("campana_codigo") or "").strip().lower()
    return codigo if CODIGO_CAMPANA.fullmatch(codigo) else None


def recortar_a_campana(turno: dict, codigo: str) -> dict:
    """El turno con lo publicado recortado a UNA campaña y a su evento (spec 016).

    Menú, captación, recorridos e IA parten de `turno["publicaciones"]`: recortarlo aquí es lo que garantiza
    que ninguna respuesta nombre un evento que la cuenta no promociona. Las demás publicaciones (preguntas
    frecuentes, grupos, recorridos) se conservan. Si la campaña no está publicada, no queda ningún
    evento."""
    publicaciones = turno["publicaciones"]

    def hechos(p: dict) -> dict:
        return (p.get("contenido") or {}).get("facts") or {}

    def tipo(p: dict) -> str | None:
        return (p.get("contenido") or {}).get("type")

    propia = next(
        (
            p
            for p in publicaciones
            if tipo(p) == "CAMPANA" and str(hechos(p).get("codigo") or "").lower() == codigo
        ),
        None,
    )
    evento_id = str(hechos(propia).get("evento_id")) if propia is not None else None
    quedan = [
        p
        for p in publicaciones
        if (tipo(p) != "CAMPANA" or p is propia)
        and (tipo(p) != "EVENTO" or (evento_id is not None and str(hechos(p).get("evento_id")) == evento_id))
    ]
    return {**turno, "publicaciones": quedan}


TIPO, ENTIDAD, ORIGEN = "atribucion.campana", "atribucion", "conversation-service"


def registrar_atribucion(
    conn, almacen, cuenta: dict, convo: dict, mensaje: dict, codigo_dado: str | None = None
) -> bool:
    """Guarda el código del mensaje y encola su entrega al CRM en la misma transacción del ingreso.

    Idempotente por mensaje: un webhook repetido no llega aquí (inbox) y, si llegara, el UNIQUE
    del mensaje no deja otra fila. Devuelve True si el mensaje traía un código.
    """
    # Import tardío: la cola depende del almacén, que llama aquí durante el ingreso.
    from renaser_conversacion.workers.cola import ColaIntegracion

    # Spec 014: el mismo mensaje puede traer también `(r:…)`, el código que une una red con este WhatsApp.
    if cuenta.get("proveedor", "whatsapp") == "whatsapp":
        from renaser_conversacion.dominio.vinculo_red import iniciar_vinculo

        iniciar_vinculo(conn, cuenta, mensaje)
    codigo = codigo_dado or (codigo_en(mensaje["texto"]) if mensaje["tipo"] == "text" else None)
    if not codigo and mensaje["tipo"] == "text":
        # Spec 037 (R2): sin código, manda la frase de entrada de la campaña publicada para este número, pero
        # solo en una entrada nueva: con un recorrido abierto ya está en una campaña y no se reatribuye.
        from renaser_conversacion.dominio.frases import codigo_de_entrada

        en_campana = conn.execute(
            "SELECT 1 FROM recorrido WHERE ambito=%s AND conversacion_id=%s AND abierto LIMIT 1",
            (cuenta["ambito"], convo["id"]),
        ).fetchone()
        codigo = None if en_campana else codigo_de_entrada(conn, cuenta, mensaje["texto"])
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
        subject_ref=sujeto_de(
            cuenta.get("proveedor", "whatsapp"),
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
        canal=cuenta.get("proveedor", "whatsapp").upper(),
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
