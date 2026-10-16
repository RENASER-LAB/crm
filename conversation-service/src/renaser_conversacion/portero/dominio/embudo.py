"""Embudo por publicación (spec 014 R12, fase 3). Puro: cuenta PERSONAS únicas por etapa, no comentarios.

Etapas (las que lee el CRM): el portero ve las cuatro primeras; el CRM suma `INSCRIPCION` y `ASISTENCIA`
por el contacto vinculado. La primera es la interacción que coincidió con una regla (un comentario o, en las
reglas de DM, un mensaje, una mención o una respuesta a historia).
El portero guarda agregados diarios por `(fecha, cuenta, publicación, regla, etapa)` en `portero_embudo_dia`.
"""

from collections import defaultdict
from collections.abc import Iterable
from dataclasses import dataclass
from datetime import date

ETAPAS = (
    "COMENTARIO",  # 1
    "RESPUESTA_PUBLICA",  # 2 (solo comentarios)
    "DM",  # 3
    "WHATSAPP",  # 4: la persona confirmó su vínculo con un WhatsApp
    "INSCRIPCION",  # 5 (CRM)
    "ASISTENCIA",  # 6 (CRM)
)


@dataclass(frozen=True)
class Hecho:
    """Lo que le pasó a una persona con una regla en una publicación, un día."""

    fecha: date
    cuenta: str
    publicacion: str
    regla: str
    persona: str
    etapa: str


def etapas_de_interaccion(resultado: str, pierna_publica: str, pierna_privada: str) -> list[str]:
    """Etapas que alcanza una interacción con lo ya decidido (las de después las agregan otros hechos).

    Solo cuenta lo que de verdad salió: una pierna PENDIENTE, SALTADA, FALLIDA o INCIERTA no es entrega."""
    if resultado not in ("COINCIDIO", "DERIVADO"):
        return []
    etapas = ["COMENTARIO"]
    if pierna_publica == "ENVIADA":
        etapas.append("RESPUESTA_PUBLICA")
    if pierna_privada == "ENVIADA":
        etapas.append("DM")
    return etapas


def agregar(hechos: Iterable[Hecho]) -> dict[tuple[date, str, str, str, str], int]:
    """Personas únicas por `(fecha, cuenta, publicación, regla, etapa)`: repetir un hecho no suma."""
    personas: dict[tuple[date, str, str, str, str], set[str]] = defaultdict(set)
    for h in hechos:
        if h.etapa not in ETAPAS:
            raise ValueError(f"Etapa desconocida: {h.etapa}")
        personas[(h.fecha, h.cuenta, h.publicacion, h.regla, h.etapa)].add(h.persona)
    return {k: len(v) for k, v in personas.items()}


def porcentajes(conteos: dict[str, int]) -> dict[str, float | None]:
    """Cada etapa como porcentaje de la primera. Sin nadie en la primera, no hay porcentaje (None)."""
    base = conteos.get(ETAPAS[0], 0)
    return {e: (round(100 * conteos[e] / base, 1) if base and e in conteos else None) for e in ETAPAS}
