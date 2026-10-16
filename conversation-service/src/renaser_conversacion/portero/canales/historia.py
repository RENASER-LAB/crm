"""Lectura del historial reciente de una cuenta (Conversations API de Meta): tipos y errores en llano.

Solo LEE. Nada de lo que sale de aquí es un evento: no pasa por `portero_evento`, no toca reglas, envíos,
cupos, embudo ni el vínculo con WhatsApp. El importador (`workers/historial.py`) lo entrega al bot como
historia marcada «importada».

Documentación (verificada el 16/10/2026):
- https://developers.facebook.com/documentation/business-messaging/messenger-platform/conversations
  (`GET /{page-id}/conversations?platform=instagram|messenger`; solo se pueden leer los 20 mensajes más
  recientes de cada conversación; las de la carpeta «Solicitudes» inactivas 30 días no se devuelven).
- https://developers.facebook.com/docs/graph-api/reference/page/conversations/ (permisos, `platform`,
  errores 100/190/200/230/368/613/80006).
- https://developers.facebook.com/docs/instagram-platform/instagram-api-with-instagram-login/conversations-api
  (mismos límites; sus campos `from`/`to` traen `username` e `id`).
"""

from __future__ import annotations

from collections.abc import Mapping
from dataclasses import dataclass
from datetime import datetime
from typing import Any

# Conversaciones y mensajes que se piden (acotados a lo que Meta deja leer).
MAX_CONVERSACIONES = 20
MAX_MENSAJES = 20
DIAS_ATRAS = 30
MAX_PAGINAS = 3

PERMISOS = {
    "instagram": "instagram_manage_messages (y instagram_basic, pages_manage_metadata)",
    "messenger": "pages_messaging (y pages_read_engagement, pages_manage_metadata)",
}
AVISO_ACCESO_INSTAGRAM = (
    "En Instagram, entra a Configuración > Mensajes y respuestas a historias > Controles de mensajes > "
    "Herramientas conectadas y activa «Permitir acceso a los mensajes»."
)
RITMO = {4, 17, 32, 613, 80006}
SUBCODIGOS_TOKEN = {458, 460, 463, 467}


def nombre_publico(valor: object) -> str | None:
    """El nombre visible de una persona tal como lo da Meta, o None. NUNCA un correo ni un enlace: lo que
    contenga «@» o «://» se descarta entero. Sin caracteres de control; hasta 80 caracteres."""
    if not isinstance(valor, str):
        return None
    limpio = " ".join("".join(ch if ch.isprintable() else " " for ch in valor).split())
    if not limpio or "@" in limpio or "://" in limpio:
        return None
    return limpio[:80]


@dataclass(frozen=True, slots=True)
class MensajeHistoria:
    id: str
    de: str  # PERSONA | CUENTA
    texto: str | None
    ocurrio_en: datetime


@dataclass(frozen=True, slots=True)
class ConversacionHistoria:
    persona_id: str
    usuario: str | None  # el usuario público (Instagram)
    actualizada_en: datetime
    mensajes: tuple[MensajeHistoria, ...]
    nombre: str | None = None  # el nombre público que Meta da en `participants` (Messenger); nunca el correo


class ErrorHistoria(Exception):  # noqa: N818 - nombre del dominio
    """Un fallo al leer el historial, ya en palabras de la consola. Nunca lleva texto de Meta ni un token."""

    def __init__(self, codigo: str, aviso: str, *, transitorio: bool = False) -> None:
        super().__init__(codigo)
        self.codigo = codigo
        self.aviso = aviso
        self.transitorio = transitorio


def traducir_error(red: str, http: int | None, cuerpo: Mapping[str, Any] | None) -> ErrorHistoria:
    """El error de Meta (o de la red) como aviso en lenguaje simple."""
    error = cuerpo.get("error") if isinstance(cuerpo, Mapping) else None
    if not isinstance(error, Mapping):
        return ErrorHistoria(
            "sin_respuesta",
            "No se pudo hablar con Meta. Se puede volver a intentar en unos minutos.",
            transitorio=True,
        )
    codigo, sub = error.get("code"), error.get("error_subcode")
    permisos = PERMISOS.get(red, "los permisos de mensajería")
    if codigo in (190, 102) or sub in SUBCODIGOS_TOKEN:
        return ErrorHistoria(
            "reconectar",
            "El permiso de la cuenta venció o se revocó. Reconecta la cuenta para traer sus conversaciones.",
        )
    if codigo in (10, 200, 299) or (isinstance(codigo, int) and 200 <= codigo < 300):
        return ErrorHistoria(
            "permiso",
            f"A la cuenta le falta un permiso para leer mensajes: {permisos}. "
            "Revisa los permisos de la app y de la cuenta en Meta.",
        )
    if codigo == 230:
        return ErrorHistoria(
            "permiso", "Meta no deja leer mensajes con ese acceso. Revisa los permisos de la app."
        )
    if codigo in RITMO:
        return ErrorHistoria(
            "ritmo",
            "Meta pide esperar un rato (límite de llamadas). Vuelve a intentarlo en unos minutos.",
            transitorio=True,
        )
    if codigo == 368:
        return ErrorHistoria(
            "bloqueo",
            "Meta frenó temporalmente la cuenta. Vuelve a intentarlo más tarde.",
            transitorio=True,
        )
    if codigo in (1, 2) or (http is not None and http >= 500):
        return ErrorHistoria(
            "meta_caido",
            "Meta tuvo un problema al responder. Vuelve a intentarlo en unos minutos.",
            transitorio=True,
        )
    if codigo == 100:
        aviso = (
            "Meta no dejó leer las conversaciones de esta cuenta. Revisa que sea una cuenta profesional "
            "vinculada a la Página y que la app tenga permiso de mensajes."
        )
        if red == "instagram":
            aviso += " " + AVISO_ACCESO_INSTAGRAM
        return ErrorHistoria("sin_acceso", aviso)
    return ErrorHistoria(
        "meta_error", f"Meta respondió con un error que no reconocemos (código {codigo}). No se guardó nada."
    )
