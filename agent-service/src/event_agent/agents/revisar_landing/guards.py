"""Barreras de «revisar landing». Funciones puras: sin red, sin disco, sin modelo.

La principal: el modelo no puede inventarse un error. Todo hallazgo cuyo `fragmento` no sea
subcadena literal del texto enviado se descarta antes de responder.
"""
from __future__ import annotations

from collections.abc import Iterable, Sequence

from event_agent.schemas import FragmentoLanding, HallazgoLanding, MapeoOpcion, RevisarLandingRequest


def normalizar(texto: str) -> str:
    """Espacios, tabs y saltos de línea colapsados a un espacio; sin bordes."""
    return " ".join((texto or "").split())


def filtrar_literal(hallazgos: Iterable[HallazgoLanding], fragmentos: Sequence[FragmentoLanding]) -> list[HallazgoLanding]:
    """Solo los hallazgos cuyo fragmento aparece tal cual (salvo espacios) en algún fragmento enviado."""
    textos = [normalizar(f.texto) for f in fragmentos]
    salida = []
    for h in hallazgos:
        buscado = normalizar(h.fragmento)
        if buscado and any(buscado in t for t in textos):
            salida.append(h)
    return salida


def sin_ya_detectados(hallazgos: Iterable[HallazgoLanding], ya_detectados: Iterable[str]) -> list[HallazgoLanding]:
    """Descarta lo que la capa determinista ya reportó, y los duplicados entre sí."""
    vistos = {normalizar(y).casefold() for y in ya_detectados}
    salida = []
    for h in hallazgos:
        clave = normalizar(h.fragmento).casefold()
        if clave in vistos:
            continue
        vistos.add(clave)
        salida.append(h)
    return salida


def validar_mapeo(mapeo: Iterable[MapeoOpcion], req: RevisarLandingRequest) -> list[MapeoOpcion]:
    """Solo etiquetas que están en `opciones` (devueltas con su texto original) y ids de `evento.dias`.
    Un id ajeno descarta la entrada; null se conserva (la opción no corresponde a ningún día).
    Una entrada por etiqueta: la primera válida."""
    ids = {d.id for d in req.evento.dias}
    opciones = {normalizar(o): o for o in req.opciones}
    salida: dict[str, MapeoOpcion] = {}
    for m in mapeo:
        etiqueta = opciones.get(normalizar(m.etiqueta))
        if etiqueta is None or etiqueta in salida:
            continue
        if m.diaEventoId is not None and m.diaEventoId not in ids:
            continue
        confianza = min(max(float(m.confianza or 0.0), 0.0), 1.0)
        salida[etiqueta] = MapeoOpcion(etiqueta=etiqueta, diaEventoId=m.diaEventoId, confianza=confianza)
    return list(salida.values())


def salida(hallazgos: Iterable[HallazgoLanding], mapeo: Iterable[MapeoOpcion],
           req: RevisarLandingRequest) -> tuple[list[HallazgoLanding], list[MapeoOpcion]]:
    literales = filtrar_literal(hallazgos, req.fragmentos)
    return sin_ya_detectados(literales, req.yaDetectados), validar_mapeo(mapeo, req)
