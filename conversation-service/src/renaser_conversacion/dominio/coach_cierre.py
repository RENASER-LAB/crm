"""Cuándo una conversación está cerrada para el coach (spec 043, FR-01). Función pura, con el reloj de fuera.

Un «ciclo» es lo escrito hasta una secuencia. Cierra cuando pasaron `ESPERA` sin mensajes de nadie y hubo al
menos un mensaje de la persona y una respuesta (del bot, del agente o de una persona del equipo). Si la
persona vuelve a escribir, la secuencia sube y el ciclo es otro: se califica aparte. Las conversaciones del
equipo no entran (no son leads).
"""

from dataclasses import dataclass
from datetime import datetime, timedelta

ESPERA = timedelta(hours=2)


@dataclass(frozen=True)
class EstadoDeConversacion:
    secuencia: int
    ultimo_mensaje_en: datetime | None
    mensajes_de_la_persona: int
    respuestas: int
    equipo: bool


def ciclo_cerrado(estado: EstadoDeConversacion, ahora: datetime) -> int | None:
    """La última secuencia del ciclo si ya se puede calificar; `None` si todavía no."""
    if estado.equipo or estado.ultimo_mensaje_en is None:
        return None
    if estado.mensajes_de_la_persona < 1 or estado.respuestas < 1:
        return None
    if ahora - estado.ultimo_mensaje_en < ESPERA:
        return None
    return estado.secuencia
