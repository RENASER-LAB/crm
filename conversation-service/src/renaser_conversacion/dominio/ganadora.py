"""La conversación ganadora como borrador para el segundo cerebro (spec 043, FR-07). Pura.

Una conversación con ≥ 90 y sin veto se PROPONE: nunca entra sola. El borrador lleva el texto ya limpio (sin
teléfonos, documentos ni correos) y una huella estable: la misma conversación da siempre la misma, así que
repetir el cálculo no la duplica.
"""

import hashlib
from collections.abc import Iterable
from dataclasses import dataclass

from renaser_conversacion.dominio.conversacion_limpia import TurnoLimpio, limpiar_conversacion
from renaser_conversacion.dominio.scorecard import Puntaje


@dataclass(frozen=True)
class BorradorGanadora:
    huella: str
    turnos: tuple[TurnoLimpio, ...]


def borrador_de(mensajes: Iterable[tuple[str, str | None]], puntaje: Puntaje) -> BorradorGanadora | None:
    if not puntaje.ganadora:
        return None
    limpia = limpiar_conversacion(mensajes)
    if limpia.delicado or not limpia.turnos:
        return None
    contenido = "\n".join(f"{t.rol}:{t.texto}" for t in limpia.turnos)
    return BorradorGanadora(hashlib.sha256(contenido.encode()).hexdigest()[:16], limpia.turnos)


def sin_repetidos(borradores: Iterable[BorradorGanadora]) -> list[BorradorGanadora]:
    vistos: dict[str, BorradorGanadora] = {}
    for b in borradores:
        vistos.setdefault(b.huella, b)
    return list(vistos.values())
