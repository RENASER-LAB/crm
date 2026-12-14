"""Qué proveedor usa el servicio y el respaldo con la clave de API.

AGENTES_AUTH=chatgpt|apikey|falso. Vacío: `chatgpt` si hay una sesión de ChatGPT en
AGENTES_CODEX_HOME/auth.json (mismo criterio que `haySesionChatGPT` del generador); si no, `apikey`.

Respaldo: en modo `chatgpt`, si la suscripción falla por «sin sesión», «sesión vencida» o «límite del
plan» y hay clave de API, se reintenta UNA vez con la clave. La respuesta dice qué proveedor respondió
de verdad y, en `motivo`, por qué se usó el respaldo. Cualquier otro error NO gasta la clave.
"""
from __future__ import annotations

import dataclasses
import logging
import time
from pathlib import Path

from collections.abc import Sequence

from event_agent.proveedores.base import MOTIVOS_DE_RESPALDO, ErrorIA, Motivo, ProveedorIA, ProveedorIAConImagenes, RespuestaIA
from event_agent.proveedores.clave_api import ProveedorClaveApi
from event_agent.proveedores.falso import ProveedorFalso
from event_agent.proveedores.falso_chat import ProveedorFalsoChat
from event_agent.proveedores.falso_coach import ProveedorFalsoCoach
from event_agent.proveedores.falso_contenido import ProveedorFalsoContenido
from event_agent.proveedores.imagenes import ImagenIA
from event_agent.proveedores.suscripcion_chatgpt import ProveedorSuscripcionChatGPT, hay_sesion_chatgpt
from event_agent.settings import Settings

log = logging.getLogger(__name__)

MODOS = ("chatgpt", "apikey", "falso")


def modo_auth(settings: Settings, home: Path | None = None) -> str:
    """`home` = la carpeta de sesión que se mira (la del chat de ventas es otra que la del analista)."""
    v = settings.agentes_auth.strip().lower()
    if v in MODOS:
        return v
    return "chatgpt" if hay_sesion_chatgpt(home or settings.agentes_codex_home) else "apikey"


class ProveedorConRespaldo:
    """La suscripción y, si falla por sin sesión, sesión vencida, límite del plan o modelo no disponible, UNA vez la clave de
    API con el TIEMPO que queda del tope (no el tope entero). Un `timeout` no reintenta. Lo usan el analista y el chat."""

    MIN_REINTENTO_S = 1.5

    def __init__(self, principal: ProveedorIA, respaldo: ProveedorClaveApi | None, *, reloj=time.monotonic) -> None:
        self.principal, self.respaldo, self._reloj = principal, respaldo, reloj

    async def generar(self, sistema: str, usuario: str, *, timeout_s: float) -> RespuestaIA:
        inicio = self._reloj()
        try:
            return await self.principal.generar(sistema, usuario, timeout_s=timeout_s)
        except ErrorIA as err:
            if self.respaldo is None or err.motivo not in MOTIVOS_DE_RESPALDO or not self.respaldo.hay_clave:
                raise
            restante = timeout_s - (self._reloj() - inicio)
            if restante < self.MIN_REINTENTO_S:
                raise ErrorIA(Motivo.TIMEOUT, "no quedó tiempo para el respaldo con la clave") from err
            log.warning("la suscripción falló (%s): se prueba una vez con la clave de API", err.motivo.value)
            respuesta = await self.respaldo.generar(sistema, usuario, timeout_s=restante)
            return dataclasses.replace(respuesta, motivo=err.motivo)


def crear_suscripcion(settings: Settings) -> ProveedorSuscripcionChatGPT | None:
    """La suscripción de los reportes (su sesión y su candado de «un Codex a la vez»), o None si AGENTES_AUTH no es `chatgpt`.
    Quien la comparte (reportes y análisis de contenido) debe recibir ESTA misma instancia."""
    if modo_auth(settings) != "chatgpt":
        return None
    return ProveedorSuscripcionChatGPT(
        settings.agentes_codex_home, settings.agentes_modelo, settings.agentes_esfuerzo,
        codex_bin=settings.agentes_codex_bin)


def crear_proveedor(settings: Settings, suscripcion: ProveedorSuscripcionChatGPT | None = None) -> ProveedorIA:
    modo = modo_auth(settings)
    if modo == "falso":
        return ProveedorFalso()
    clave = ProveedorClaveApi(settings)
    if modo == "apikey":
        return clave
    return ProveedorConRespaldo(suscripcion or crear_suscripcion(settings), clave)


class ProveedorSinSuscripcion:
    """El análisis de contenido con AGENTES_AUTH=apikey: esta ruta NUNCA usa la clave pagada, así que no hay con qué pensar."""

    async def generar(self, sistema: str, usuario: str, *, timeout_s: float,
                      imagenes: Sequence[ImagenIA] | None = None) -> RespuestaIA:
        raise ErrorIA(Motivo.SIN_SESION, "AGENTES_AUTH=apikey: el análisis de contenido solo usa la suscripción de ChatGPT")


def crear_proveedor_contenido(settings: Settings, suscripcion: ProveedorSuscripcionChatGPT | None = None) -> ProveedorIAConImagenes:
    """El proveedor del análisis de contenido (spec 050): la SUSCRIPCIÓN SOLA, sin `ProveedorConRespaldo`: ni por límite del plan ni
    por nada se gasta la clave de API. Con `suscripcion` (la de los reportes) comparte su candado: Codex corre de a uno por sesión.
    AGENTES_AUTH=falso → el doble de esa ruta; apikey → `sin_sesion`."""
    modo = modo_auth(settings)
    if modo == "falso":
        return ProveedorFalsoContenido()
    if modo == "apikey":
        return ProveedorSinSuscripcion()
    return suscripcion or crear_suscripcion(settings)


def estado_proveedor(settings: Settings, home: Path | None = None) -> dict[str, str]:
    """Para /health: sin secretos, solo el modo y si está listo."""
    modo = modo_auth(settings, home)
    if modo == "falso":
        return {"modo": modo, "listo": "sí"}
    clave = ProveedorClaveApi(settings).hay_clave
    if modo == "apikey":
        return {"modo": modo, "listo": "sí" if clave else "no: falta la clave de API"}
    sesion = hay_sesion_chatgpt(home or settings.agentes_codex_home)
    listo = "sí" if sesion else ("sí (con la clave de API)" if clave else "no: falta iniciar sesión con ChatGPT")
    return {"modo": modo, "listo": listo, "sesion_chatgpt": "sí" if sesion else "no",
            "respaldo_clave": "sí" if clave else "no"}


# ---- Chat de ventas (spec 041): sesión propia, esfuerzo propio, tiempo que queda ---------------------------------------

def modelo_chat(settings: Settings) -> str:
    return settings.agentes_chat_modelo.strip() or settings.agentes_modelo


class ProveedorSinSesion:
    """El chat sin sesión de ChatGPT y sin permiso para la clave: no hay con qué pensar, y lo dice (el bot cae a sus botones)."""

    async def generar(self, sistema: str, usuario: str, *, timeout_s: float) -> RespuestaIA:
        raise ErrorIA(Motivo.SIN_SESION, "no hay sesión de ChatGPT del chat y AGENTE_CHAT_RESPALDO_CLAVE=false")


def crear_proveedor_chat(settings: Settings, *, con_respaldo_clave: bool | None = None) -> ProveedorIA:
    """El proveedor del chat. En `chatgpt` va con la sesión PROPIA del chat y esfuerzo `low` (por defecto). La clave de API
    SOLO entra si `AGENTE_CHAT_RESPALDO_CLAVE=true` (decisión de Ricardo) y hay una configurada: con false no se usa aunque
    exista en el entorno, y lo que falle o sobre termina en el respaldo del bot. A Codex nunca le llega una clave."""
    modo = modo_auth(settings, settings.agentes_chat_codex_home)
    if modo == "falso":
        return ProveedorFalsoChat(settings.agentes_falso_escala)
    permitida = settings.agente_chat_respaldo_clave if con_respaldo_clave is None else con_respaldo_clave
    clave = ProveedorClaveApi(settings) if permitida else None
    if modo == "apikey":
        return clave or ProveedorSinSesion()
    suscripcion = ProveedorSuscripcionChatGPT(
        settings.agentes_chat_codex_home, modelo_chat(settings), settings.agentes_chat_esfuerzo,
        codex_bin=settings.agentes_codex_bin)
    return ProveedorConRespaldo(suscripcion, clave)


def crear_proveedor_coach(settings: Settings) -> ProveedorIA:
    """El proveedor del coach (spec 043): el del chat de ventas (misma sesión), pero SIN el respaldo con clave de pago aunque el chat
    lo tenga encendido: gastar la clave en el coach es una decisión aparte de Ricardo. No cambia AGENTES_AUTH. Con el doble del chat
    (pruebas) usa su doble propio, que contesta en el formato del coach."""
    base = crear_proveedor_chat(settings, con_respaldo_clave=False)
    return ProveedorFalsoCoach() if isinstance(base, ProveedorFalsoChat) else base


def estado_proveedor_chat(settings: Settings) -> dict[str, str]:
    """Para /health.agente_chat: el estado de siempre, mirando la sesión del chat, más su esfuerzo."""
    estado = estado_proveedor(settings, settings.agentes_chat_codex_home)
    if not settings.agente_chat_respaldo_clave:
        estado = {**estado, "respaldo_clave": "no"}
        if estado["modo"] != "falso" and estado.get("sesion_chatgpt", "no") == "no":
            estado["listo"] = "no: falta iniciar sesión con ChatGPT"
    return {**estado, "esfuerzo": settings.agentes_chat_esfuerzo} if estado["modo"] == "chatgpt" else estado
