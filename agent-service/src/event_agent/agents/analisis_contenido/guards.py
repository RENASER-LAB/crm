"""Guardarraíl del análisis de contenido (spec 050). Funciones puras: sin red, sin disco, sin modelo.

La salida del modelo se acepta solo si: es un JSON con la forma pedida, cada punto cita refs que existen, los largos
se respetan, no hay teléfonos ni correos y NINGÚN número sale de la nada: cada uno debe estar en las cifras, las
medianas, las fechas o los textos de las publicaciones que se enviaron. El CRM la vuelve a revisar.
"""
from __future__ import annotations

import json
import logging
import re

from event_agent.numeros import RE_CORREO, RE_TELEFONO, numeros_no_permitidos
from event_agent.proveedores.base import RespuestaIA
from event_agent.schemas import (
    LIMITE_PUNTO_ANALISIS,
    MAX_PUNTOS_ANALISIS,
    AnalisisContenidoRequest,
    AnalisisContenidoResult,
    MotivoAnalisis,
    PuntoAnalisis,
)

log = logging.getLogger(__name__)

_RE_REF = re.compile(r"\bP[1-6]\b")  # «P3» en el texto es una referencia, no una cifra


def numeros_permitidos(req: AnalisisContenidoRequest) -> set[float]:
    """Lo que el texto puede citar: cifras, medianas, fechas (de las publicaciones y del período) y los números que ya
    traen los textos de las publicaciones enviadas."""
    ok: set[float] = set()
    ok.update(v for v in (req.medianas.interes, req.medianas.alcance) if v is not None)
    for d in (req.desde, req.hasta):
        ok.update((d.day, d.month, d.year))
    for p in req.publicaciones:
        ok.update(v for v in p.cifras.model_dump().values() if v is not None)
        ok.update((p.fecha.day, p.fecha.month, p.fecha.year))
        ok.update(float(n) for n in re.findall(r"\d+", p.texto))
    return ok


def numeros_inventados(texto: str, req: AnalisisContenidoRequest) -> list[str]:
    return numeros_no_permitidos(_RE_REF.sub(" ", texto), numeros_permitidos(req))


def leer_json(texto: str) -> dict | None:
    """El objeto JSON de la respuesta (con o sin vallas ```), o None."""
    t = re.sub(r"^```(?:json)?\s*|\s*```$", "", texto.strip(), flags=re.IGNORECASE).strip()
    for candidato in (t, t[t.find("{"):t.rfind("}") + 1] if "{" in t else ""):
        try:
            datos = json.loads(candidato)
        except ValueError:
            continue
        if isinstance(datos, dict):
            return datos
    return None


def _texto_ok(texto: object, req: AnalisisContenidoRequest) -> str | None:
    """Por qué el texto no sirve (sin citarlo), o None si sirve."""
    if not isinstance(texto, str) or not texto.strip():
        return "texto vacío o que no es texto"
    if len(texto.strip()) > LIMITE_PUNTO_ANALISIS:
        return f"un punto de {len(texto.strip())} caracteres (máximo {LIMITE_PUNTO_ANALISIS})"
    if RE_CORREO.search(texto) or RE_TELEFONO.search(texto):
        return "trae un correo o un teléfono"
    if numeros_inventados(texto, req):
        return "trae un número que no está en los datos enviados"
    return None


def _puntos(lista: object, nombre: str, req: AnalisisContenidoRequest, *, exigir_refs: bool) -> tuple[list[PuntoAnalisis], str | None]:
    if not isinstance(lista, list):
        return [], f"{nombre} no es una lista"
    existentes = {p.ref for p in req.publicaciones}
    puntos: list[PuntoAnalisis] = []
    for item in lista[:MAX_PUNTOS_ANALISIS]:  # de más de 3 se queda con los 3 primeros
        if not isinstance(item, dict):
            return [], f"un punto de {nombre} no es un objeto"
        problema = _texto_ok(item.get("texto"), req)
        if problema:
            return [], f"{nombre}: {problema}"
        refs = item.get("refs", [])
        if not isinstance(refs, list) or any(not isinstance(r, str) or r not in existentes for r in refs):
            return [], f"{nombre}: cita una ref que no existe"
        refs = list(dict.fromkeys(refs))
        if exigir_refs and not refs:
            return [], f"{nombre}: un punto sin ref"
        puntos.append(PuntoAnalisis(texto=item["texto"].strip(), refs=refs))
    return puntos, None


def salida(respuesta: RespuestaIA, req: AnalisisContenidoRequest, imagenes_vistas: int) -> AnalisisContenidoResult:
    """El texto del modelo → el resultado del contrato. Si no cumple, `disponible=false` con `salida_invalida` (pero con el
    uso: esa llamada gastó cupo del plan). Nunca lanza."""
    uso = dict(modelo=respuesta.modelo, esfuerzo=respuesta.esfuerzo, tokensEntrada=respuesta.tokens_entrada,
               tokensSalida=respuesta.tokens_salida, imagenesVistas=imagenes_vistas)
    try:
        resultado, problema = _armar(respuesta, req, uso)
    except Exception as exc:  # un guardarraíl nunca lanza
        resultado, problema = None, f"error al revisar ({type(exc).__name__})"
    if resultado is None:
        log.warning("analisis_contenido: salida inválida (%s)", problema)  # sin el texto del modelo
        return AnalisisContenidoResult.no_disponible(MotivoAnalisis.salida_invalida, **uso)
    return resultado


def _armar(respuesta: RespuestaIA, req: AnalisisContenidoRequest, uso: dict) -> tuple[AnalisisContenidoResult | None, str | None]:
    datos = leer_json(respuesta.texto)
    if datos is None:
        return None, "no es un JSON"
    mejores, p1 = _puntos(datos.get("mejores"), "mejores", req, exigir_refs=True)
    peores, p2 = _puntos(datos.get("peores"), "peores", req, exigir_refs=True)
    acciones, p3 = _puntos(datos.get("acciones", []), "acciones", req, exigir_refs=False)
    if p1 or p2 or p3:
        return None, p1 or p2 or p3
    if not mejores and not peores:
        return None, "no dice nada de las mejores ni de las peores"
    suposiciones = datos.get("suposiciones", [])
    if not isinstance(suposiciones, list):
        return None, "suposiciones no es una lista"
    limpias: list[str] = []
    for s in suposiciones[:MAX_PUNTOS_ANALISIS]:
        problema = _texto_ok(s, req)
        if problema:
            return None, f"suposiciones: {problema}"
        limpias.append(s.strip())
    return AnalisisContenidoResult(
        disponible=True, motivo=None, mejores=mejores, peores=peores, acciones=acciones, suposiciones=limpias,
        proveedor=respuesta.proveedor.value, **uso), None
