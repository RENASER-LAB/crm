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

from event_agent.proveedores.base import MOTIVOS_DE_RESPALDO, ErrorIA, ProveedorIA, RespuestaIA
from event_agent.proveedores.clave_api import ProveedorClaveApi
from event_agent.proveedores.falso import ProveedorFalso
from event_agent.proveedores.suscripcion_chatgpt import ProveedorSuscripcionChatGPT, hay_sesion_chatgpt
from event_agent.settings import Settings

log = logging.getLogger(__name__)

MODOS = ("chatgpt", "apikey", "falso")


def modo_auth(settings: Settings) -> str:
    v = settings.agentes_auth.strip().lower()
    if v in MODOS:
        return v
    return "chatgpt" if hay_sesion_chatgpt(settings.agentes_codex_home) else "apikey"


class ProveedorConRespaldo:
    def __init__(self, principal: ProveedorIA, respaldo: ProveedorClaveApi | None) -> None:
        self._principal, self._respaldo = principal, respaldo

    async def generar(self, sistema: str, usuario: str, *, timeout_s: float) -> RespuestaIA:
        try:
            return await self._principal.generar(sistema, usuario, timeout_s=timeout_s)
        except ErrorIA as err:
            if self._respaldo is None or err.motivo not in MOTIVOS_DE_RESPALDO or not self._respaldo.hay_clave:
                raise
            log.warning("la suscripción falló (%s): se prueba una vez con la clave de API", err.motivo.value)
            respuesta = await self._respaldo.generar(sistema, usuario, timeout_s=timeout_s)
            return dataclasses.replace(respuesta, motivo=err.motivo)


def crear_proveedor(settings: Settings) -> ProveedorIA:
    modo = modo_auth(settings)
    if modo == "falso":
        return ProveedorFalso()
    clave = ProveedorClaveApi(settings)
    if modo == "apikey":
        return clave
    suscripcion = ProveedorSuscripcionChatGPT(
        settings.agentes_codex_home, settings.agentes_modelo, settings.agentes_esfuerzo,
        codex_bin=settings.agentes_codex_bin)
    return ProveedorConRespaldo(suscripcion, clave)


def estado_proveedor(settings: Settings) -> dict[str, str]:
    """Para /health: sin secretos, solo el modo y si está listo."""
    modo = modo_auth(settings)
    if modo == "falso":
        return {"modo": modo, "listo": "sí"}
    clave = ProveedorClaveApi(settings).hay_clave
    if modo == "apikey":
        return {"modo": modo, "listo": "sí" if clave else "no: falta la clave de API"}
    sesion = hay_sesion_chatgpt(settings.agentes_codex_home)
    listo = "sí" if sesion else ("sí (con la clave de API)" if clave else "no: falta iniciar sesión con ChatGPT")
    return {"modo": modo, "listo": listo, "sesion_chatgpt": "sí" if sesion else "no",
            "respaldo_clave": "sí" if clave else "no"}
