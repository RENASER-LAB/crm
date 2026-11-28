"""El modelo del agente (spec 041): el cliente HTTP del servicio de modelos y un falso en proceso.

El servicio solo PIENSA: devuelve burbujas y acciones propuestas. Pase lo que pase, responde 200 con
`disponible=false` y un motivo cerrado; aquí cualquier fallo de red, de formato o de contrato se vuelve ese
mismo caso para que el bot caiga al respaldo (FR-45). Sin texto de mensajes en los registros.
"""

import logging

import httpx
from pydantic import ValidationError

from renaser_conversacion.dominio.agente_salida import RespuestaModelo, SalidaAgente

logger = logging.getLogger("renaser.agente")


def no_disponible(motivo: str) -> RespuestaModelo:
    return RespuestaModelo(disponible=False, motivo=motivo)


class ClienteAgente:
    def __init__(self, url: str, token: str, http: httpx.AsyncClient | None = None):
        self.url = url.rstrip("/")
        self.token = token
        self.http = http or httpx.AsyncClient()

    async def responder(self, peticion: dict, timeout_s: float) -> RespuestaModelo:
        try:
            r = await self.http.post(
                f"{self.url}/agent/conversacion/responder",
                json=peticion,
                headers={"X-Agente-Token": self.token},
                timeout=timeout_s,
            )
        except httpx.TimeoutException:
            return no_disponible("timeout")
        except httpx.HTTPError:
            return no_disponible("error")
        if r.status_code != 200:
            logger.warning("agente: el servicio respondió %s", r.status_code)
            return no_disponible("error")
        try:
            return RespuestaModelo.model_validate(r.json())
        except (ValueError, ValidationError):
            return no_disponible("salida_invalida")

    async def cerrar(self) -> None:
        await self.http.aclose()


class ModeloFalso:
    """Modelo en proceso (`CONVERSATION_AGENTE_MODO=falso`): sin red ni costo. `guion(peticion)` devuelve la
    `RespuestaModelo` (o la `SalidaAgente`) a ensayar; sin guion contesta algo breve con el perfil."""

    def __init__(self, guion=None):
        self.guion = guion
        self.peticiones: list[dict] = []

    async def responder(self, peticion: dict, timeout_s: float) -> RespuestaModelo:
        self.peticiones.append(peticion)
        resultado = self.guion(peticion) if self.guion else self._por_defecto(peticion)
        if hasattr(resultado, "__await__"):
            resultado = await resultado
        if isinstance(resultado, SalidaAgente):
            return RespuestaModelo(disponible=True, proveedor="FALSO", modelo="falso", salida=resultado)
        return resultado

    @staticmethod
    def _por_defecto(peticion: dict) -> RespuestaModelo:
        perfil = peticion.get("perfil") or {}
        nombre = perfil.get("nombre")
        texto = f"Hola{' ' + nombre if nombre else ''} 😊 ¿en qué te puedo ayudar?"
        return RespuestaModelo(
            disponible=True,
            proveedor="FALSO",
            modelo="falso",
            salida=SalidaAgente(tipo="conversacional", burbujas=[texto]),
        )


def modelo_configurado(settings):
    """El modelo del agente según el modo; `None` si está apagado."""
    if settings.agente_modo == "real":
        return ClienteAgente(settings.agente_url, settings.agente_token.get_secret_value())
    if settings.agente_modo == "falso":
        return ModeloFalso()
    return None
