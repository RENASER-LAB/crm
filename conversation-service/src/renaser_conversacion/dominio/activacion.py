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

# La conversación con el bot sigue abierta dos días desde su último mensaje: la respuesta a «¿Arequipa o
# Lima?», un «ya pagué» o la captura que llega al día siguiente siguen siendo del trámite del evento.
CONVERSACION_ABIERTA = timedelta(hours=48)
RESPUESTAS_A_BOTONES = ("interactive", "button")
# Un mensaje de hace más de un día ya no se contesta: era para la persona del número, no para el bot.
DEMASIADO_VIEJO = timedelta(hours=24)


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
        # Se parte por «:», «·» o «|»; nunca por guion («Co-creación» no es «creacion»).
        partes += [nombre, *re.split(r"[:·|]", nombre)]
    return [n for n in (normalizar(p) for p in partes) if len(n) >= 4]


def _kelin_al_frente(turno: dict) -> bool:
    """La última salida del chat (sin lo automático del celular) la escribió el dueño desde su celular."""
    salidas = [
        m
        for m in turno.get("historial", [])
        if m["direccion"] == "SALIENTE" and not (m.get("contenido") or {}).get("automatico")
    ]
    return bool(salidas) and bool((salidas[-1].get("contenido") or {}).get("eco"))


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
    momento = momento or ahora()
    recibidos = [e["occurred_at"] for e in turno.get("entradas", []) if e.get("occurred_at")]
    if recibidos and momento - max(recibidos) > DEMASIADO_VIEJO:
        return False
    entradas = turno.get("entradas", [])
    con_boton = any(e.get("tipo") in RESPUESTAS_A_BOTONES for e in entradas)
    if not con_boton and not any((e.get("texto") or "").strip() for e in entradas):
        return False  # un audio, una foto o un sticker sin texto los atiende la persona del número
    eventos = _eventos(turno)
    if not eventos:
        return False  # sin evento registrado en el CRM no hay nada que vender: el bot no actúa
    palabras += _nombres(eventos)
    if turno.get("codigos"):
        return True
    if con_boton:
        return True
    ultima = _ultima_del_bot(turno)
    # Si el último en escribir fue Kelin, el chat es suyo: un «ok gracias» no reabre la charla con el bot.
    if ultima is not None and momento - ultima <= CONVERSACION_ABIERTA and not _kelin_al_frente(turno):
        return True
    texto = normalizar(" ".join(e.get("texto") or "" for e in entradas))
    # Palabras completas: «vip» no activa con «vipera», ni «lima» con «clima».
    return any(re.search(rf"(?<!\w){re.escape(p)}(?!\w)", texto) for p in palabras)


# Lo que el bot no resuelve con información del evento: en un número solo de eventos se calla y lo
# atiende la persona del número (23 dic: «Te leo 🙏. Eso no lo puedo resolver…» no sale en el 969).
RELLENOS = ("menu_no_lo_se", "menu_medio_")


def es_relleno(turno: dict, propuesta) -> bool:
    """`True` si en un número solo de eventos la respuesta no es del evento: no sé, audio o pase."""
    if not turno.get("cuenta_palabras_activacion"):
        return False
    return bool(propuesta.derivar) or (propuesta.motivo or "").startswith(RELLENOS)
