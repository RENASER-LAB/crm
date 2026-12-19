"""El texto de una conversación listo para calificar (spec 043, FR-05). Función pura.

Quita teléfonos, documentos, tarjetas y correos; acota los turnos y los caracteres; y avisa si la persona
escribió de un tema delicado (en ese caso no entrega texto: se califica solo con reglas).
`pase_resumen` usa la misma limpieza de una línea (`limpiar_texto`): un solo lugar.
"""

import re
from collections.abc import Iterable
from dataclasses import dataclass

from renaser_conversacion.dominio.agente_guardas import es_delicado

MAX_TURNOS = 40
MAX_CARACTERES = 6000
MAX_CARACTERES_TURNO = 500

ROLES = {"ENTRANTE": "persona", "SALIENTE": "bot"}  # los mensajes guardados dicen su dirección
_CIFRAS = re.compile(r"\+?\d[\d\s().-]{4,}\d")  # teléfono, DNI, tarjeta
_ENLACE = re.compile(r"(?i)\b(?:https?://|www\.)\S+")
_CORREO = re.compile(r"\S+@\S+")


def limpiar_texto(texto: str | None) -> str:
    """Una sola línea, sin teléfono, documento, tarjeta ni correo."""
    sin_enlaces = _ENLACE.sub(" ", texto or "")
    return " ".join(_CORREO.sub(" ", _CIFRAS.sub(" ", sin_enlaces)).split())


@dataclass(frozen=True)
class TurnoLimpio:
    rol: str  # «persona» o «bot»
    texto: str


@dataclass(frozen=True)
class ConversacionLimpia:
    turnos: tuple[TurnoLimpio, ...]
    delicado: bool

    @property
    def hay_dialogo(self) -> bool:
        """Al ocultar un enlace o un identificador puede desaparecer una intervención completa."""
        pregunta = False
        for turno in self.turnos:
            if turno.rol == "persona":
                pregunta = True
            elif pregunta and turno.rol == "bot":
                return True
        return False


def limpiar_conversacion(mensajes: Iterable[tuple[str, str | None]]) -> ConversacionLimpia:
    """`mensajes`: pares (rol o dirección, texto) en orden. Se queda con el final, que es lo que más pesa."""
    crudos = [(rol, texto) for rol, texto in mensajes if texto]
    if any(es_delicado(texto) for _, texto in crudos):
        return ConversacionLimpia((), True)
    turnos = [
        TurnoLimpio(ROLES.get(rol, rol), limpiar_texto(texto)[:MAX_CARACTERES_TURNO]) for rol, texto in crudos
    ]
    turnos = [t for t in turnos if t.texto][-MAX_TURNOS:]
    while sum(len(t.texto) for t in turnos) > MAX_CARACTERES:
        turnos.pop(0)
    return ConversacionLimpia(tuple(turnos), False)
