"""Qué evento nombra un texto («el de finanzas», «al retiro»): función pura, sin modelo (spec 021).

Lo usan los recorridos (para no responder sobre otro evento), el precio y la oferta de inscripción."""

import re

from renaser_conversacion.dominio.dia_nombrado import sin_tildes

# Palabras de un nombre de evento que no lo distinguen de otros: no bastan solas para nombrarlo.
GENERICAS = frozenset(
    {"evento", "eventos", "taller", "talleres", "sesion", "curso", "charla", "seminario", "renaser"}
)
PALABRA = re.compile(r"[a-z0-9]+")


def eventos_nombrados(publicaciones: list[dict], texto: str) -> set[str]:
    """Los eventos publicados que el texto nombra: con el nombre completo («…al evento Mujeres que Crean
    Imperios») o con una palabra que solo está en el nombre de ese evento («al evento de mujeres»).
    Sin tildes ni mayúsculas; palabras de menos de 5 letras o genéricas no cuentan."""
    limpio = " ".join(sin_tildes(texto).split())
    palabras_texto = set(PALABRA.findall(limpio))
    eventos = {}
    for p in publicaciones:
        contenido = p.get("contenido") or {}
        facts = contenido.get("facts") or {}
        if contenido.get("type") == "EVENTO" and facts.get("evento_id"):
            nombre = " ".join(sin_tildes(facts.get("nombre") or "").split())
            eventos[str(facts["evento_id"])] = nombre.strip(" .")
    palabras = {
        e: {w for w in PALABRA.findall(n) if len(w) >= 5 and w not in GENERICAS} for e, n in eventos.items()
    }
    nombrados = set()
    for evento_id, nombre in eventos.items():
        otras = set().union(*(w for e, w in palabras.items() if e != evento_id))
        propias = palabras[evento_id] - otras
        if (len(nombre) >= 6 and nombre in limpio) or propias & palabras_texto:
            nombrados.add(evento_id)
    return nombrados
