"""Barreras de «redactar mensaje». Funciones puras: sin red, sin disco, sin modelo.

El texto va directo a WhatsApp, así que aquí no se arregla nada que cambie el sentido: si falta la
fecha o la hora que se dio, si hay un número que no está en los datos, si es largo o si no termina
en pregunta, no se manda (disponible=false) y Spring usa su texto de respaldo. Lo único que se
limpia son los signos de markdown, que WhatsApp mostraría tal cual.
"""
from __future__ import annotations

import json
import re

from event_agent.agents.asistente_equipo.guards import sin_datos_inventados
from event_agent.agents.redactar_mensaje.redactor import MensajeModelo
from event_agent.schemas import (
    LIMITE_MENSAJE_LIBRE,
    RedactarMensajeRequest,
    RedactarMensajeResult,
    TipoMensajeLibre,
)

MAX_EMOJIS = 2

_RE_MARKDOWN = re.compile(r"[*_`#~]+")
_RE_VINETA = re.compile(r"^\s*[-•]\s+", re.MULTILINE)


def entrada(req: RedactarMensajeRequest) -> str | None:
    """Motivo para no llamar al modelo, o None."""
    if not req.evento.strip():
        return "sin_evento"
    if req.tipo is TipoMensajeLibre.RECORDATORIO and not ((req.fecha or "").strip() and (req.inicio or "").strip()):
        return "recordatorio_sin_fecha_u_hora"
    return None


def hechos(req: RedactarMensajeRequest) -> str:
    """Lo que el texto puede citar. Sin la conversación: un número que la persona escribió no
    respalda una hora ni un precio."""
    return json.dumps(req.model_dump(mode="json", exclude={"ultimosMensajes"}), ensure_ascii=False)


def es_emoji(c: str) -> bool:
    cp = ord(c)
    return cp >= 0x1F000 or 0x2600 <= cp <= 0x27BF or 0x2B00 <= cp <= 0x2BFF


def contar_emojis(texto: str) -> int:
    return sum(1 for c in texto if es_emoji(c))


def termina_en_pregunta(texto: str) -> bool:
    """El último signo (sin contar emojis, espacios ni selectores de variante) es «?»."""
    for c in reversed(texto):
        if c.isalnum() or c in "?.!":
            return c == "?"
    return False


def limpiar(texto: str) -> str:
    texto = _RE_VINETA.sub("", texto)
    texto = _RE_MARKDOWN.sub("", texto)
    return "\n".join(" ".join(linea.split()) for linea in texto.strip().splitlines()).strip()


def _contiene(texto: str, dato: str | None) -> bool:
    return not (dato or "").strip() or dato.strip().lower() in texto.lower()


def salida(modelo: MensajeModelo, req: RedactarMensajeRequest) -> RedactarMensajeResult:
    texto = limpiar(modelo.texto or "")
    if not texto:
        return RedactarMensajeResult.no_disponible("texto_vacio")
    if "[COMPLETAR" in texto.upper():
        return RedactarMensajeResult.no_disponible("marcador")
    if len(texto) > LIMITE_MENSAJE_LIBRE:
        return RedactarMensajeResult.no_disponible("muy_largo")
    if req.tipo is TipoMensajeLibre.RECORDATORIO:
        for campo in ("fecha", "inicio", "sede"):
            if not _contiene(texto, getattr(req, campo)):
                return RedactarMensajeResult.no_disponible(f"falta_{campo}")
    _, inventados = sin_datos_inventados(texto, hechos(req))
    if inventados:
        return RedactarMensajeResult.no_disponible("dato_no_respaldado:" + ",".join(inventados))
    if contar_emojis(texto) > MAX_EMOJIS:
        return RedactarMensajeResult.no_disponible("demasiados_emojis")
    if not termina_en_pregunta(texto):
        return RedactarMensajeResult.no_disponible("sin_pregunta_final")
    return RedactarMensajeResult(disponible=True, texto=texto, motivo=None)
