"""Lectura de números en un texto de IA, común a los guardarraíles (analista de proyecto, análisis de contenido).
Funciones puras: sin red, sin disco, sin modelo. Se movió tal cual de `analisis_proyecto/guards.py`."""
from __future__ import annotations

import re

_SEP = "   .,"
# «1,200.50», «1.200,50», «1 200.00», «1200», «12.5»: los miles con punto, coma o espacio; el decimal, el último.
_RE_NUMERO = re.compile(rf"\d{{1,3}}(?:[{_SEP}]\d{{3}})+(?:[.,]\d+)?|\d+(?:[.,]\d+)?")
_RE_VINETA_NUMERADA = re.compile(r"^[ \t]*\d{1,2}[.)][ \t]", re.MULTILINE)

Interpretacion = list[tuple[float, int]]  # (valor, decimales escritos)


def _interpretaciones(token: str) -> list[Interpretacion]:
    """Las lecturas posibles de un número escrito: «1,200» es 1200 o 1.2; «1 200» es 1200 o 1 y 200."""
    if token.isdigit():
        return [[(float(token), 0)]]
    partes = re.split(f"[{_SEP}]", token)
    seps = re.findall(f"[{_SEP}]", token)
    ultimo, cola = seps[-1], partes[-1]
    if ultimo in ".," and len(cola) != 3:  # decimal: lo anterior son miles
        return [[(float("".join(partes[:-1]) + "." + cola), len(cola))]]
    miles = [(float("".join(partes)), 0)]
    if len(seps) == 1 and ultimo in ".,":  # «1.200» ¿1200 o 1.2?
        return [miles, [(float(f"{partes[0]}.{cola}"), len(cola))]]
    if all(s in "   " for s in seps):  # «1 200» ¿1200 o dos números?
        return [miles, [(float(p), 0) for p in partes]]
    return [miles]


def _coincide(escrito: float, decimales: int, permitido: float) -> bool:
    if abs(escrito - permitido) < 1e-9:
        return True
    # Una cifra con decimales puede escribirse redondeada («33.3» por 33.333): un entero no.
    return (not float(permitido).is_integer()) and abs(escrito - permitido) <= 0.5 * 10 ** (-decimales) + 1e-9


def _tokens(texto: str) -> list[str]:
    return _RE_NUMERO.findall(_RE_VINETA_NUMERADA.sub("", texto))


def _vale(token: str, permitidos: set[float]) -> bool:
    return any(all(any(_coincide(v, d, p) for p in permitidos) for v, d in lectura)
               for lectura in _interpretaciones(token))


def numeros_no_permitidos(texto: str, permitidos: set[float]) -> list[str]:
    """Los números escritos en `texto` que no coinciden con ninguno de `permitidos`."""
    return [t.strip() for t in _tokens(texto) if not _vale(t, permitidos)]


# Datos de contacto en un texto de IA: un correo o algo que parece un teléfono.
RE_CORREO = re.compile(r"\S+@\S+\.\S+")
RE_TELEFONO = re.compile(r"\+?\d[\d\s().-]{7,}\d")
