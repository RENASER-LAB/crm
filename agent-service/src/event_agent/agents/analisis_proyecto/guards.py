"""Guardarraíl del Analista de Proyecto. Funciones puras: sin red, sin disco, sin modelo.

Defensa en profundidad: el Validador de Spring igual revisa cada número del texto. Aquí se corta antes
(no se guarda ni se paga otra vuelta) si el texto trae un número que no está en `cifras`/`desglose`,
si pasa del límite o si, en un proyecto GRATIS, habla de ingresos.
"""
from __future__ import annotations

import logging
import re

from event_agent.proveedores.base import RespuestaIA
from event_agent.schemas import (
    LIMITE_ANALISIS,
    AccesoProyecto,
    AnalisisProyectoRequest,
    AnalisisProyectoResult,
    MotivoAnalisis,
)

log = logging.getLogger(__name__)

_SEP = "   .,"
# «1,200.50», «1.200,50», «1 200.00», «1200», «12.5»: los miles con punto, coma o espacio; el decimal, el último.
_RE_NUMERO = re.compile(rf"\d{{1,3}}(?:[{_SEP}]\d{{3}})+(?:[.,]\d+)?|\d+(?:[.,]\d+)?")
_RE_VINETA_NUMERADA = re.compile(r"^[ \t]*\d{1,2}[.)][ \t]", re.MULTILINE)
_RE_INGRESOS = re.compile(r"\bingresos?\b|\bS/|\bsoles\b|\bPEN\b|\brecaud|\bfactur|\bventas?\b", re.IGNORECASE)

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


def numeros_permitidos(req: AnalisisProyectoRequest) -> set[float]:
    """Lo que el texto puede citar: las cifras, el desglose, las fechas del período y los números del nombre."""
    ok: set[float] = set()
    ok.update(req.cifras.values())
    for fila in req.desglose:
        ok.update(fila.cifras.values())
    for d in (req.periodo.desde, req.periodo.hasta):
        ok.update((d.day, d.month, d.year))
    ok.update(float(n) for n in re.findall(r"\d+", req.alcance.nombre))
    return ok


def _tokens(texto: str) -> list[str]:
    return _RE_NUMERO.findall(_RE_VINETA_NUMERADA.sub("", texto))


def _vale(token: str, permitidos: set[float]) -> bool:
    return any(all(any(_coincide(v, d, p) for p in permitidos) for v, d in lectura)
               for lectura in _interpretaciones(token))


def numeros_inventados(texto: str, req: AnalisisProyectoRequest) -> list[str]:
    permitidos = numeros_permitidos(req)
    return [t.strip() for t in _tokens(texto) if not _vale(t, permitidos)]


def cifras_citadas(texto: str, req: AnalisisProyectoRequest) -> list[str]:
    """Nombres de `cifras` cuyo valor aparece escrito en el texto."""
    lecturas = [lectura for t in _tokens(texto) for lectura in _interpretaciones(t)]
    return [nombre for nombre, valor in req.cifras.items()
            if any(_coincide(v, d, valor) for lectura in lecturas for v, d in lectura)]


def salida(respuesta: RespuestaIA, req: AnalisisProyectoRequest) -> AnalisisProyectoResult:
    """El texto del modelo → el resultado del contrato. Si no cumple, disponible=false con `salida_invalida`
    (pero con el uso: esa llamada se pagó o gastó cupo del plan)."""
    uso = dict(modelo=respuesta.modelo, esfuerzo=respuesta.esfuerzo, tokensEntrada=respuesta.tokens_entrada,
               tokensSalida=respuesta.tokens_salida, costoUsd=respuesta.costo_usd)
    texto = respuesta.texto.strip()
    problema = _problema(texto, req)
    if problema:
        log.warning("analisis_proyecto: salida inválida (%s)", problema)  # sin el texto
        return AnalisisProyectoResult.no_disponible(MotivoAnalisis.salida_invalida, **uso)
    return AnalisisProyectoResult(
        disponible=True, texto=texto, cifrasCitadas=cifras_citadas(texto, req),
        proveedor=respuesta.proveedor.value, motivo=respuesta.motivo.value if respuesta.motivo else None, **uso)


def _problema(texto: str, req: AnalisisProyectoRequest) -> str | None:
    if not texto:
        return "texto vacío"
    if len(texto) > LIMITE_ANALISIS:
        return f"texto de {len(texto)} caracteres (máximo {LIMITE_ANALISIS})"
    if req.acceso is AccesoProyecto.GRATIS and _RE_INGRESOS.search(texto):
        return "habla de ingresos en un proyecto gratuito"
    inventados = numeros_inventados(texto, req)
    if inventados:
        return f"números que no están en las cifras: {', '.join(inventados[:5])}"
    return None

