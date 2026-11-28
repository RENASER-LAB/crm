"""Burbujas del agente con IA (spec 041, R13, FR-21 a FR-24, FR-26).

El modelo devuelve textos; el CÓDIGO los parte y recorta: una línea tiene hasta 100 caracteres, una burbuja
hasta 3 líneas y 300 caracteres, y una respuesta hasta 5 burbujas. Las listas con viñetas pasan a frases.
Cada burbuja sale a su hora (`no_antes_de`), con una pausa de 2 a 6 s proporcional a su largo. Sin red ni
base: se prueba sola.
"""

import random
import re
from datetime import datetime, timedelta

MAX_LINEA = 100
MAX_LINEAS = 3
MAX_CARACTERES = 300
MAX_BURBUJAS = 5
PAUSA_MIN_S = 2.0
PAUSA_MAX_S = 6.0
VARIACION = 0.15

_VINETA = re.compile(r"^\s*(?:[-*•·–—▪●◦]+|\d{1,2}[.)])\s+")
_NEGRITA = re.compile(r"(\*\*|__|~~)")
_ENCABEZADO = re.compile(r"^\s*#{1,6}\s+")
_ESPACIOS = re.compile(r"[ \t ]+")


def _sin_formato(texto: str) -> str:
    """Quita negritas y encabezados; una viñeta se vuelve una frase (sin marca, con su punto final)."""
    lineas = []
    for cruda in (texto or "").replace("\r", "").split("\n"):
        linea = _ENCABEZADO.sub("", _NEGRITA.sub("", cruda))
        era_vineta = bool(_VINETA.match(linea))
        linea = _ESPACIOS.sub(" ", _VINETA.sub("", linea)).strip().strip("*_")
        if not linea:
            continue
        if era_vineta and linea[-1] not in ".!?:;…":
            linea += "."
        lineas.append(linea)
    return "\n".join(lineas)


def _partir_linea(linea: str) -> list[str]:
    """Una línea de hasta 100 caracteres: si es más larga, se parte en el espacio más cercano."""
    partes = []
    while len(linea) > MAX_LINEA:
        corte = linea.rfind(" ", 0, MAX_LINEA + 1)
        if corte < MAX_LINEA // 3:  # sin un espacio razonable: palabra interminable, corte duro
            corte = MAX_LINEA
        partes.append(linea[:corte].strip())
        linea = linea[corte:].strip()
    if linea:
        partes.append(linea)
    return [p for p in partes if p]


def _agrupar(lineas: list[str]) -> list[str]:
    """Junta líneas en burbujas de hasta 3 líneas y 300 caracteres (con los saltos)."""
    burbujas: list[list[str]] = []
    for linea in lineas:
        actual = burbujas[-1] if burbujas else None
        if (
            actual is not None
            and len(actual) < MAX_LINEAS
            and len("\n".join([*actual, linea])) <= MAX_CARACTERES
        ):
            actual.append(linea)
        else:
            burbujas.append([linea])
    return ["\n".join(b) for b in burbujas]


def partir(textos: list[str], maximo: int = MAX_BURBUJAS) -> tuple[list[str], bool]:
    """`(burbujas, recortado)`: respeta el corte que hizo el modelo entre sus burbujas y parte cada una con
    las reglas de arriba. Pasadas `maximo`, el resto no se envía (`recortado` es True)."""
    resultado: list[str] = []
    for texto in textos:
        lineas = [parte for linea in _sin_formato(texto).split("\n") for parte in _partir_linea(linea)]
        resultado.extend(_agrupar(lineas))
    return resultado[:maximo], len(resultado) > maximo


def pausa(
    burbuja: str, azar: random.Random, minimo: float = PAUSA_MIN_S, maximo: float = PAUSA_MAX_S
) -> float:
    """`2 + 0,04 × caracteres`, con variación de ±15 %, dentro de [minimo, maximo]."""
    base = 2 + 0.04 * len(burbuja)
    variada = base * (1 + azar.uniform(-VARIACION, VARIACION))
    return round(min(maximo, max(minimo, variada)), 3)


def horarios(
    burbujas: list[str],
    desde: datetime,
    azar: random.Random | None = None,
    minimo: float = PAUSA_MIN_S,
    maximo: float = PAUSA_MAX_S,
) -> list[datetime]:
    """La hora de salida de cada burbuja: la primera espera su pausa desde que llegó la respuesta del modelo
    (nunca menos de `minimo`); cada una de las demás, su pausa después de la anterior."""
    azar = azar or random.Random()
    momento, salida = desde, []
    for burbuja in burbujas:
        momento = momento + timedelta(seconds=pausa(burbuja, azar, minimo, maximo))
        salida.append(momento)
    return salida
