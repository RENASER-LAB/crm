"""Guardarraíl del agente de Seguimiento. Funciones puras: sin red, sin disco, sin modelo.

Defensa en profundidad: el CRM vuelve a revisar todo. Aquí se descarta lo que no se puede respaldar:
etiquetas y ajustes cuya frase no está en un mensaje ENTRANTE, ajustes fuera del tope, borradores con
teléfonos, correos, enlaces, precios que no vienen en el pedido o más largos que el límite. No se loguea texto.
"""
from __future__ import annotations

import json
import logging
import re
import unicodedata
from typing import Any
from uuid import UUID

from event_agent.proveedores.base import RespuestaIA
from event_agent.schemas import (
    LIMITE_BORRADOR_SEGUIMIENTO,
    MAX_AJUSTE_SEGUIMIENTO,
    AjusteSeguimiento,
    DireccionMensaje,
    EtiquetaConFrase,
    EtiquetaSeguimiento,
    MotivoSeguimiento,
    SeguimientoRequest,
    SeguimientoResult,
)

log = logging.getLogger(__name__)

_RE_CORREO = re.compile(r"[\w.+-]+@[\w-]+(\.[\w-]+)+")
_RE_TELEFONO = re.compile(r"(?:\+?\d[\s().-]?){7,}")
_RE_ENLACE = re.compile(r"https?://|www\.", re.IGNORECASE)
_RE_PRECIO = re.compile(r"S/\.?\s*(\d+(?:[.,]\d+)?)")
_RE_ESPACIOS = re.compile(r"\s+")


def normalizar(texto: str) -> str:
    """Minúsculas, sin tildes y con los espacios colapsados: «Ya PAGUÉ» == «ya pague»."""
    sin_tildes = "".join(c for c in unicodedata.normalize("NFKD", texto) if not unicodedata.combining(c))
    return _RE_ESPACIOS.sub(" ", sin_tildes.casefold()).strip()


def frase_real(frase: object, req: SeguimientoRequest) -> bool:
    """La frase aparece en un mensaje ENTRANTE (no en uno saliente)."""
    if not isinstance(frase, str):
        return False
    f = normalizar(frase)
    if len(f) < 2:
        return False
    return any(f in normalizar(m.texto) for m in req.conversacion if m.direccion is DireccionMensaje.ENTRANTE)


def _numero(s: str) -> float | None:
    try:
        return float(s.replace(",", "."))
    except ValueError:
        return None


def _precios_permitidos(req: SeguimientoRequest) -> set[float]:
    precios = [req.evento.precio, *(o.precio for o in req.otrosEventos)]
    return {n for p in precios if p for m in _RE_PRECIO.findall(p) if (n := _numero(m)) is not None}


def problema_borrador(texto: str, req: SeguimientoRequest) -> str | None:
    if not texto.strip():
        return "borrador vacío"
    if len(texto) > LIMITE_BORRADOR_SEGUIMIENTO:
        return f"borrador de {len(texto)} caracteres (máximo {LIMITE_BORRADOR_SEGUIMIENTO})"
    if _RE_CORREO.search(texto):
        return "el borrador trae un correo"
    if _RE_TELEFONO.search(texto):
        return "el borrador trae un teléfono"
    if _RE_ENLACE.search(texto):
        return "el borrador trae un enlace"
    permitidos = _precios_permitidos(req)
    for m in _RE_PRECIO.findall(texto):
        n = _numero(m)
        if n is None or all(abs(n - p) > 1e-9 for p in permitidos):
            return "el borrador trae un precio que no está en el pedido"
    return None


def borrador_ya_pago(nombre: str) -> str:
    return f"¡Gracias, {nombre}! Estamos validando tu pago y te confirmamos apenas se refleje."


def _json(texto: str) -> dict[str, Any] | None:
    t = texto.strip()
    i, j = t.find("{"), t.rfind("}")
    if i < 0 or j <= i:
        return None
    try:
        d = json.loads(t[i:j + 1])
    except ValueError:
        return None
    return d if isinstance(d, dict) else None


def etiquetas_validas(crudas: object, req: SeguimientoRequest) -> list[EtiquetaConFrase]:
    """Solo etiquetas de la lista cerrada con frase real, sin repetir la etiqueta."""
    if not isinstance(crudas, list):
        return []
    validas: dict[str, EtiquetaConFrase] = {}
    for item in crudas:
        if not isinstance(item, dict):
            continue
        try:
            etiqueta = EtiquetaSeguimiento(item.get("etiqueta"))
        except ValueError:
            continue
        frase = item.get("frase")
        if etiqueta.value in validas or not frase_real(frase, req):
            continue
        validas[etiqueta.value] = EtiquetaConFrase(etiqueta=etiqueta, frase=frase.strip())
    return list(validas.values())


def ajuste_valido(crudo: object, req: SeguimientoRequest) -> AjusteSeguimiento | None:
    if not isinstance(crudo, dict):
        return None
    puntos, motivo, frase = crudo.get("puntos"), crudo.get("motivo"), crudo.get("frase")
    if isinstance(puntos, float) and puntos.is_integer():
        puntos = int(puntos)
    if not isinstance(puntos, int) or isinstance(puntos, bool) or abs(puntos) > MAX_AJUSTE_SEGUIMIENTO:
        return None
    if not isinstance(motivo, str) or not motivo.strip() or not frase_real(frase, req):
        return None
    return AjusteSeguimiento(puntos=puntos, motivo=motivo.strip(), frase=frase.strip())


def salida(respuesta: RespuestaIA, req: SeguimientoRequest) -> SeguimientoResult:
    """El JSON del modelo → el resultado del contrato. Si no se puede usar, disponible=false con
    `salida_invalida` (con el uso: esa llamada gastó cupo)."""
    uso = {"modelo": respuesta.modelo, "esfuerzo": respuesta.esfuerzo, "tokensEntrada": respuesta.tokens_entrada,
           "tokensSalida": respuesta.tokens_salida, "costoUsd": respuesta.costo_usd}

    def invalida(problema: str) -> SeguimientoResult:
        log.warning("seguimiento: salida inválida (%s)", problema)  # sin el texto
        return SeguimientoResult.no_disponible(MotivoSeguimiento.salida_invalida, **uso)

    datos = _json(respuesta.texto)
    if datos is None:
        return invalida("no es un JSON")
    etiquetas = etiquetas_validas(datos.get("etiquetas"), req)
    codigos = {e.etiqueta for e in etiquetas}
    ajuste = ajuste_valido(datos.get("ajuste"), req)

    borrador: str | None
    ofrecido: UUID | None = None
    if EtiquetaSeguimiento.pidio_no_contacto.value in codigos:
        borrador = None  # nunca se le escribe
    elif EtiquetaSeguimiento.dice_que_ya_pago.value in codigos and req.senales.pagoPendiente:
        borrador = borrador_ya_pago(req.interesado.nombre)  # fijo: sin oferta, precio ni enlaces
    else:
        crudo = datos.get("borrador")
        if not isinstance(crudo, str):
            return invalida("sin borrador")
        borrador = crudo.strip()
        problema = problema_borrador(borrador, req)
        if problema:
            return invalida(problema)
        id_crudo = datos.get("eventoOfrecidoId")
        if id_crudo:
            permitido = {str(o.id): o.id for o in req.otrosEventos}
            if EtiquetaSeguimiento.interes_otro_evento.value not in codigos or str(id_crudo).lower() not in permitido:
                return invalida("ofrece un evento que no está en otrosEventos")
            ofrecido = permitido[str(id_crudo).lower()]
    return SeguimientoResult(
        disponible=True, etiquetas=etiquetas, ajuste=ajuste, borrador=borrador, eventoOfrecidoId=ofrecido,
        proveedor=respuesta.proveedor.value, **uso)
