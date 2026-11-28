"""Variantes de redacción de un mismo mensaje (spec 044, G9, FR-36 a FR-38). Puro.

De 1 a 3 redacciones por mensaje: una persona recibe siempre la misma (estable por su semilla) y personas
distintas, redacciones distintas. No tiene otro hash: envuelve `elegir_variante` (el de siempre, el del A/B
de la 043) y el CRM repite el algoritmo en `shared/Variantes.java`, con vectores fijos de paridad.
Los hechos (nombre, día, hora, enlace) van como `{marcadores}` y son los mismos en todas las redacciones.
"""

import re

from renaser_conversacion.dominio.experimento import elegir_variante

MAXIMO_VARIANTES = 3
_MARCADOR = re.compile(r"\{(\w+)\}")


def indice_de_variante(cantidad: int, semilla: str) -> int:
    """Qué redacción (0 a cantidad-1) le toca a esta semilla."""
    return int(elegir_variante([str(i) for i in range(cantidad)], semilla))


def marcadores(texto: str) -> set[str]:
    return set(_MARCADOR.findall(texto))


def variantes_validas(textos: list[str]) -> bool:
    """De 1 a 3 redacciones, ninguna vacía y con los mismos hechos en todas."""
    if not 1 <= len(textos) <= MAXIMO_VARIANTES or any(not t.strip() for t in textos):
        return False
    return len({frozenset(marcadores(t)) for t in textos}) == 1


def redactar(textos: list[str], semilla: str, **hechos: str) -> str:
    """La redacción de esta persona con los hechos puestos."""
    elegido = textos[indice_de_variante(len(textos), semilla)]
    return elegido.format(**hechos) if hechos else elegido
