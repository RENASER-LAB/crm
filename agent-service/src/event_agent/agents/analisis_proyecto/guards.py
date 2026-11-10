"""Guardarraíl del Analista de Proyecto. Funciones puras: sin red, sin disco, sin modelo.

Defensa en profundidad: el Validador de Spring igual revisa cada número del texto. Aquí se corta antes
(no se guarda ni se paga otra vuelta) si el texto trae un número que no está en `cifras`/`desglose`,
si pasa del límite o si, en un proyecto GRATIS, habla de ingresos.
"""
from __future__ import annotations

import json
import logging
import re

from pydantic import ValidationError

from event_agent.agents.analisis_proyecto.prompts import MARCA_PROPUESTAS_FIN, MARCA_PROPUESTAS_INICIO
from event_agent.proveedores.base import RespuestaIA
from event_agent.schemas import (
    LIMITE_ANALISIS,
    AccesoProyecto,
    AnalisisProyectoRequest,
    AnalisisProyectoResult,
    MotivoAnalisis,
    PropuestaDeMejora,
    TipoPropuesta,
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


_RE_CORREO = re.compile(r"\S+@\S+\.\S+")
_RE_TELEFONO = re.compile(r"\+?\d[\d\s().-]{7,}\d")
_TIPOS = {t.value for t in TipoPropuesta}


def separar_propuestas(texto: str) -> tuple[str, str | None]:
    """(reporte, bloque): el reporte es lo de antes de `<<PROPUESTAS_JSON>>`; el bloque, lo de adentro (o None)."""
    i = texto.find(MARCA_PROPUESTAS_INICIO)
    if i < 0:
        return texto, None
    resto = texto[i + len(MARCA_PROPUESTAS_INICIO):]
    j = resto.find(MARCA_PROPUESTAS_FIN)
    return texto[:i], (resto if j < 0 else resto[:j])


def _json_del_bloque(bloque: str) -> list | None:
    t = bloque.strip()
    t = re.sub(r"^```(?:json)?\s*|\s*```$", "", t, flags=re.IGNORECASE).strip()
    try:
        datos = json.loads(t)
    except ValueError:
        return None
    return datos if isinstance(datos, list) else None


def _texto_limpio(texto: object, req: AnalisisProyectoRequest) -> bool:
    return (isinstance(texto, str) and bool(texto.strip()) and not numeros_inventados(texto, req)
            and not _RE_CORREO.search(texto) and not _RE_TELEFONO.search(texto))


def _propuesta_valida(item: object, req: AnalisisProyectoRequest) -> PropuestaDeMejora | None:
    if not isinstance(item, dict) or item.get("tipo") not in _TIPOS:
        return None
    dato = item.get("dato")
    if not isinstance(dato, dict) or not isinstance(dato.get("cifra"), str) or dato["cifra"] not in req.cifras:
        return None
    valor = dato.get("valor")
    if isinstance(valor, bool) or not isinstance(valor, (int, float)) or abs(valor - req.cifras[dato["cifra"]]) > 1e-6:
        return None
    if not _texto_limpio(item.get("cambio"), req) or not _texto_limpio(item.get("resultadoEsperado"), req):
        return None
    objetivo = item.get("cifraObjetivo")
    if not isinstance(objetivo, str) or objetivo not in req.cifras:
        objetivo = None
    try:
        return PropuestaDeMejora(tipo=item["tipo"], cambio=item["cambio"].strip(), dato=dato | {"valor": float(valor)},
                                 cifraObjetivo=objetivo, resultadoEsperado=item["resultadoEsperado"].strip())
    except (ValidationError, TypeError, ValueError):
        return None


def propuestas_validas(bloque: str | None, req: AnalisisProyectoRequest) -> list[PropuestaDeMejora]:
    """Las propuestas del bloque que cumplen las reglas; nunca lanza. Si no se puede leer, lista vacía."""
    if bloque is None or req.maxPropuestas <= 0:
        return []
    try:
        datos = _json_del_bloque(bloque)
        if datos is None:
            log.warning("analisis_proyecto: bloque de propuestas ilegible")
            return []
        validas = [p for p in (_propuesta_valida(d, req) for d in datos) if p is not None]
        log.info("analisis_proyecto: propuestas %d de %d válidas", len(validas), len(datos))
        return validas[:req.maxPropuestas]
    except Exception as exc:  # un guardarraíl nunca lanza
        log.warning("analisis_proyecto: error al revisar propuestas (%s)", type(exc).__name__)
        return []


def salida(respuesta: RespuestaIA, req: AnalisisProyectoRequest) -> AnalisisProyectoResult:
    """El texto del modelo → el resultado del contrato. Si no cumple, disponible=false con `salida_invalida`
    (pero con el uso: esa llamada se pagó o gastó cupo del plan)."""
    uso = dict(modelo=respuesta.modelo, esfuerzo=respuesta.esfuerzo, tokensEntrada=respuesta.tokens_entrada,
               tokensSalida=respuesta.tokens_salida, costoUsd=respuesta.costo_usd)
    texto, bloque = separar_propuestas(respuesta.texto)
    texto = texto.strip()
    problema = _problema(texto, req)
    if problema:
        log.warning("analisis_proyecto: salida inválida (%s)", problema)  # sin el texto
        return AnalisisProyectoResult.no_disponible(MotivoAnalisis.salida_invalida, **uso)
    return AnalisisProyectoResult(
        disponible=True, texto=texto, cifrasCitadas=cifras_citadas(texto, req),
        proveedor=respuesta.proveedor.value, motivo=respuesta.motivo.value if respuesta.motivo else None,
        propuestas=propuestas_validas(bloque, req), **uso)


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

