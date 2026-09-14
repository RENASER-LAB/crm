"""Barreras de entrada y salida. Funciones puras: sin red, sin disco, sin modelo.

input_guard : ¿vale la pena clasificar este mensaje? (longitud, idioma, inyección)
output_guard: ¿la respuesta cumple el contrato y no inventa datos?
"""
from __future__ import annotations

import json
import re
from collections.abc import Iterable

from event_agent.schemas import AgentResult, Contexto, Intencion, TipoAccion

# ---------------------------------------------------------------- entrada --

MAX_CARACTERES = 1000

# Intentos típicos de reescribir las instrucciones del modelo. No hace falta
# que sea perfecto: aunque uno pase, el modelo solo puede elegir una intención
# y el output_guard revisa la salida.
_PATRONES_INYECCION = [
    r"ignora (todas )?(las|tus) instrucciones",
    r"ignore (all )?(previous|prior|the) instructions",
    r"\bsystem prompt\b",
    r"\bact(úa|ua) como\b",
    r"\bact as\b",
    r"\beres (ahora )?un(a)? (modelo|asistente|ia)\b",
    r"\bdeveloper mode\b",
    r"\bjailbreak\b",
]
_RE_INYECCION = re.compile("|".join(_PATRONES_INYECCION), re.IGNORECASE)

# Heurística de idioma, deliberadamente simple: si el mensaje tiene palabras
# muy comunes del inglés y ninguna del español, no lo clasificamos (las
# respuestas están en español; mejor que lo atienda una persona).
_STOP_ES = {"el", "la", "los", "las", "de", "que", "es", "a", "en", "y", "no", "me", "mi", "para", "por", "un", "una", "voy", "hora", "donde", "dónde", "qué", "sí", "si", "ya", "puedo", "podré"}
_STOP_EN = {"the", "is", "are", "where", "what", "when", "can", "you", "i", "my", "please", "will", "not", "how", "do", "does"}
_RE_PALABRA = re.compile(r"[a-záéíóúñü]+", re.IGNORECASE)


def parece_otro_idioma(mensaje: str) -> bool:
    palabras = {p.lower() for p in _RE_PALABRA.findall(mensaje)}
    if len(palabras) < 3:
        return False  # "ok", "sí", "QR": muy corto para juzgar
    return bool(palabras & _STOP_EN) and not (palabras & _STOP_ES)


def input_guard(mensaje: str) -> str | None:
    """Devuelve el motivo de bloqueo, o None si el mensaje puede clasificarse."""
    texto = mensaje.strip()
    if not texto:
        return "mensaje_vacio"
    if len(texto) > MAX_CARACTERES:
        return "mensaje_demasiado_largo"
    if not _RE_PALABRA.search(texto):
        return "sin_texto"  # solo emojis, números o símbolos
    if _RE_INYECCION.search(texto):
        return "posible_inyeccion"
    if parece_otro_idioma(texto):
        return "otro_idioma"
    return None


# ----------------------------------------------------------------- salida --

_INTENCIONES_CON_ACCION = {t.value for t in TipoAccion}
_RE_NUMERO = re.compile(r"\d[\d:./-]*")


def hechos_permitidos(contexto: Contexto, notas: Iterable[str]) -> str:
    """Todo lo que la respuesta tiene permitido citar: el contexto de Spring y el vault."""
    return json.dumps(contexto.model_dump(mode="json"), ensure_ascii=False) + "\n" + "\n".join(notas)


def output_guard(resultado: AgentResult, contexto: Contexto, notas: Iterable[str]) -> list[str]:
    """Lista de violaciones. Vacía ⇒ la respuesta puede salir."""
    fallos: list[str] = []
    intencion = Intencion(resultado.intencion)
    ids_dias = {d.id for d in contexto.dias if d.id}

    if resultado.handoff:
        if resultado.respuesta:
            fallos.append("handoff_con_respuesta")
        if resultado.acciones:
            fallos.append("handoff_con_acciones")
    else:
        if not resultado.respuesta.strip():
            fallos.append("respuesta_vacia_sin_handoff")
        if intencion is Intencion.FUERA_DE_ALCANCE:
            fallos.append("fuera_de_alcance_sin_handoff")

    for accion in resultado.acciones:
        tipo = TipoAccion(accion.tipo).value
        if intencion.value not in _INTENCIONES_CON_ACCION or tipo != intencion.value:
            fallos.append(f"accion_incoherente:{tipo}")
        if accion.diaEventoId and accion.diaEventoId not in ids_dias:
            fallos.append(f"dia_desconocido:{accion.diaEventoId}")
        for dia in accion.dias or []:
            if dia not in ids_dias:
                fallos.append(f"dia_desconocido:{dia}")

    permitido = hechos_permitidos(contexto, notas)
    for crudo in _RE_NUMERO.findall(resultado.respuesta):
        numero = crudo.rstrip(":./-")  # "12:00." al final de una frase
        if numero and numero not in permitido:
            fallos.append(f"dato_no_respaldado:{numero}")

    return fallos
