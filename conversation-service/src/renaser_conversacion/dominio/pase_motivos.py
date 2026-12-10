"""Por qué una conversación pasa a una persona: la lista cerrada del resumen y la consola (spec 042)."""

from typing import NamedTuple


class Motivo(NamedTuple):
    texto: str  # cómo se lee en español
    siguiente: str  # qué conviene hacer primero


# Quien contesta al recordatorio de EX: ese pase no vuelve solo al bot (`Cola.devolver_sin_atender`).
INVITACION_EX = "invitacion_ex"

MOTIVOS: dict[str, Motivo] = {
    "pago": Motivo("un pago", "revisar el pago y responderle"),
    "captura_pago": Motivo("una captura de pago", "validar la captura en Pagos por validar"),
    "delicado": Motivo("un tema personal delicado", "leer la conversación y responder con cuidado"),
    "precio_programa": Motivo("el precio de un programa", "darle el precio y la propuesta"),
    "molestia": Motivo("una molestia", "escucharla y resolver"),
    "reclamo": Motivo("un reclamo", "escucharla y resolver"),
    "sin_dato": Motivo("una duda que el bot no sabe", "responderle con el dato que falta"),
    "pidio_persona": Motivo("pedir hablar con una persona", "tomar la conversación y atenderla"),
    "menu_pide_persona": Motivo("pedir hablar con una persona", "tomar la conversación y atenderla"),
    "tope_diario": Motivo("el tope diario del asistente", "continuar la conversación a mano"),
    "cita_sin_horarios": Motivo("una cita sin horarios libres", "ofrecerle un horario a mano"),
    "regla_dm": Motivo("una regla de mensajes directos", "leer su mensaje y responder"),
    "respaldo": Motivo("algo que el asistente no pudo resolver", "leer la conversación y responder"),
    # Contestó al WhatsApp `continuar_postulacion` de EX (invitados de Drive): el bot general no sabe de eso.
    INVITACION_EX: Motivo("una respuesta a la invitación a postular", "leer su respuesta y contestarle"),
    "otro": Motivo("una consulta que requiere a una persona", "leer la conversación y responder"),
}

_EXACTOS = {
    "accion_persona": "menu_pide_persona",
    "accion_reclamo": "reclamo",
    "cita:sin_horarios": "cita_sin_horarios",
    "recorrido_derivar": "menu_pide_persona",
    "postulante_pide_persona": "menu_pide_persona",
    "sin_fuente_verificable": "sin_dato",
    "fallo_modelo_o_validacion": "respaldo",
}
_PREFIJOS = (
    ("cita:pago_antes", "pago"),
    ("recorrido_cobro", "pago"),
    ("pago_", "pago"),
    ("red_generico_", "sin_dato"),
    ("cita:", "cita_sin_horarios"),
)


def clasificar(motivo: str | None) -> str:
    """El motivo de la lista cerrada para el crudo con que un módulo derivó. Lo desconocido es `otro`."""
    crudo = (motivo or "").strip()
    if crudo.startswith("agente_pase:"):
        clave = crudo.removeprefix("agente_pase:")
        return clave if clave in MOTIVOS else "respaldo"
    if crudo in MOTIVOS:
        return crudo
    if crudo in _EXACTOS:
        return _EXACTOS[crudo]
    return next((clave for prefijo, clave in _PREFIJOS if crudo.startswith(prefijo)), "otro")
