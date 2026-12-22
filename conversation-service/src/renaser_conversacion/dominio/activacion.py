"""Cuándo habla el bot en un número que solo atiende eventos (22 dic 2026).

El 969 tiene coexistencia: es el WhatsApp de Kelin y le escriben sus clientes. Primero, el número debe tener
un evento publicado en el CRM; si no tiene, el bot no actúa. Con evento, entra si el mensaje es de eventos
(una palabra clave del número o el nombre del evento, la frase o el código de una campaña), si la persona
toca un botón de un mensaje del bot, o si la conversación con el bot sigue abierta. Lo demás no se contesta.
Desde ahí el flujo es el de siempre: vende el evento o reconoce a quien ya está inscrito.
"""

import re
from datetime import timedelta

from renaser_conversacion.dominio.frases import normalizar
from renaser_conversacion.dominio.modelos import ahora

# La conversación con el bot sigue abierta si su último mensaje fue hace menos de esto («¿Arequipa o Lima?»).
CONVERSACION_ABIERTA = timedelta(minutes=30)
# Una captura de pago llega más tarde: imagen o documento hasta dos días después de hablar con el bot.
CAPTURA_DESPUES = timedelta(hours=48)
RESPUESTAS_A_BOTONES = ("interactive", "button")
ADJUNTOS_DE_PAGO = ("image", "document")


def _eventos(turno: dict) -> list[dict]:
    """Los eventos que este número tiene publicados (el catálogo ya viene recortado al número)."""
    return [
        (p.get("contenido") or {}).get("facts") or {}
        for p in turno.get("publicaciones", [])
        if (p.get("contenido") or {}).get("type") == "EVENTO"
    ]


def _nombres(eventos: list[dict]) -> list[str]:
    """El nombre de cada evento y sus partes («RENASER EXPERIENCE: Riqueza con Propósito» da las dos)."""
    partes = []
    for evento in eventos:
        nombre = evento.get("nombre") or ""
        partes += [nombre, *re.split(r"[:·|–—-]", nombre)]
    return [n for n in (normalizar(p) for p in partes) if len(n) >= 4]


def _ultima_del_bot(turno: dict):
    return max(
        (
            m["occurred_at"]
            for m in turno.get("historial", [])
            if m["direccion"] == "SALIENTE" and not (m.get("contenido") or {}).get("eco")
        ),
        default=None,
    )


def activado(turno: dict, momento=None) -> bool:
    """`True` si el bot debe atender este turno. Un número sin palabras de activación atiende todo."""
    palabras = [normalizar(p) for p in turno.get("cuenta_palabras_activacion") or [] if normalizar(p)]
    if not palabras:
        return True
    eventos = _eventos(turno)
    if not eventos:
        return False  # sin evento registrado en el CRM no hay nada que vender: el bot no actúa
    palabras += _nombres(eventos)
    if turno.get("codigos"):
        return True
    entradas = turno.get("entradas", [])
    if any(e.get("tipo") in RESPUESTAS_A_BOTONES for e in entradas):
        return True
    momento = momento or ahora()
    ultima = _ultima_del_bot(turno)
    if ultima is not None and momento - ultima <= CONVERSACION_ABIERTA:
        return True
    if (
        ultima is not None
        and momento - ultima <= CAPTURA_DESPUES
        and any(e.get("tipo") in ADJUNTOS_DE_PAGO for e in entradas)
    ):
        return True
    texto = normalizar(" ".join(e.get("texto") or "" for e in entradas))
    return any(p in texto for p in palabras)
