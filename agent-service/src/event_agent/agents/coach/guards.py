"""Guardarraíles del coach. Funciones puras: sin red, sin disco, sin modelo; y sin texto de mensajes en los registros."""
from __future__ import annotations

import logging
import math
import re
from typing import Any

from event_agent.agents.coach.prompts import CRITERIOS_DE_JUICIO
from event_agent.agents.coach.schemas import (
    MAX_CAMBIOS,
    MAX_MEJORA,
    MAX_MEJORAS,
    MAX_MOMENTO_CLAVE,
    CambioPropuesto,
    CoachCalificarRequest,
    CoachCalificarResult,
    CoachInformeRequest,
    CoachInformeResult,
)
from event_agent.agents.conversacion.graph import extraer_json
from event_agent.proveedores.base import Proveedor, RespuestaIA

log = logging.getLogger(__name__)

_CIFRAS = re.compile(r"\+?\d[\d\s().-]{4,}\d")  # teléfono, DNI, tarjeta (un precio como 30.00 no llega a 6 dígitos)
_CORREO = re.compile(r"\S+@\S+")
_TOLERANCIA = 1e-6


def tiene_datos_personales(texto: str) -> bool:
    return bool(_CIFRAS.search(texto) or _CORREO.search(texto))


# Para el informe: celular (9 dígitos o más, con separadores), DNI de 8 dígitos sueltos y correos. Una fecha ISO o un precio no llegan.
_CELULAR = re.compile(r"\+?\d(?:[ .-]?\d){8,}")
_DNI = re.compile(r"(?<!\d)\d{8}(?!\d)")


def _con_celular_o_documento(texto: str) -> bool:
    return bool(_CELULAR.search(texto) or _DNI.search(texto) or _CORREO.search(texto))


def informe_con_datos_personales(req: CoachInformeRequest) -> bool:
    """Instrucciones, documentos y textos de A/B: el CRM ya los filtra, y esto lo repite aquí (defensa en profundidad)."""
    textos = [req.instrucciones.texto]
    for d in req.documentos:
        textos += [d.titulo, d.texto]
    for e in req.experimentos:
        textos += [e.textoGanador, e.textoPerdedor]
    return any(_con_celular_o_documento(t) for t in textos)


def entrada_con_datos_personales(req: CoachCalificarRequest) -> bool:
    return any(tiene_datos_personales(t.texto) for t in req.turnos)


def _limpio(texto: Any, largo: int) -> str | None:
    if not isinstance(texto, str):
        return None
    sin = " ".join(_CORREO.sub(" ", _CIFRAS.sub(" ", texto)).split())
    return sin[:largo] or None


def calificar_salida(respuesta: RespuestaIA) -> CoachCalificarResult:
    """El JSON del modelo → el resultado del contrato; si no se puede usar, `salida_invalida`."""
    def invalida(problema: str) -> CoachCalificarResult:
        log.warning("coach.calificar: salida inválida (%s)", problema)  # sin el texto
        return CoachCalificarResult.no_disponible(
            "salida_invalida", modelo=respuesta.modelo, tokens_entrada=respuesta.tokens_entrada,
            tokens_salida=respuesta.tokens_salida)

    datos = extraer_json(respuesta.texto)
    criterios = (datos or {}).get("criterios")
    if not isinstance(criterios, dict):
        return invalida("sin criterios")
    valores: dict[str, int] = {}
    for nombre in CRITERIOS_DE_JUICIO:
        v = criterios.get(nombre)
        if isinstance(v, bool) or not isinstance(v, int) or not 0 <= v <= 2:
            return invalida("criterio faltante o fuera de rango")
        valores[nombre] = v
    mejoras = [m for m in (_limpio(x, MAX_MEJORA) for x in (datos.get("mejoras") or []) if isinstance(x, str)) if m]
    return CoachCalificarResult(
        disponible=True, proveedor=respuesta.proveedor.value if respuesta.proveedor is not Proveedor.NINGUNO else None,
        modelo=respuesta.modelo, tokens_entrada=respuesta.tokens_entrada, tokens_salida=respuesta.tokens_salida,
        criterios=valores, momento_clave=_limpio(datos.get("momento_clave"), MAX_MOMENTO_CLAVE),
        mejoras=mejoras[:MAX_MEJORAS])


def _cifra_respaldada(cambio: dict, req: CoachInformeRequest) -> bool:
    nombre, valor = cambio.get("datoCifra"), cambio.get("datoValor")
    if nombre not in req.cifras or isinstance(valor, bool) or not isinstance(valor, int | float):
        return False
    return math.isclose(float(valor), req.cifras[nombre], rel_tol=_TOLERANCIA, abs_tol=_TOLERANCIA)


def informe_salida(respuesta: RespuestaIA, req: CoachInformeRequest) -> CoachInformeResult:
    """El JSON del modelo → el resultado. Un cambio con una cifra que no está en el contexto (o con otro valor) se
    descarta; el `tipo` pasa tal cual (el CRM bloquea lo que no esté en su lista cerrada)."""
    uso = {"modelo": respuesta.modelo, "tokensEntrada": respuesta.tokens_entrada, "tokensSalida": respuesta.tokens_salida,
           "costoUsd": respuesta.costo_usd}
    datos = extraer_json(respuesta.texto)
    if datos is None or not isinstance(datos.get("cambios", []), list):
        log.warning("coach.informe: salida inválida (no es un JSON)")
        return CoachInformeResult.no_disponible("salida_invalida", **uso)
    cambios: list[CambioPropuesto] = []
    descartados = 0
    for crudo in datos.get("cambios", []):
        if not isinstance(crudo, dict) or not _cifra_respaldada(crudo, req):
            descartados += 1
            continue
        try:
            cambios.append(CambioPropuesto.model_validate(crudo))
        except ValueError:
            descartados += 1
    if descartados:
        log.info("coach.informe: %d cambios descartados por cifra inventada o forma inválida", descartados)
    resumen = datos.get("resumen")
    return CoachInformeResult(
        disponible=True, resumen=resumen.strip()[:2000] if isinstance(resumen, str) and resumen.strip() else None,
        cambios=cambios[:MAX_CAMBIOS], proveedor=respuesta.proveedor.value, **uso)
