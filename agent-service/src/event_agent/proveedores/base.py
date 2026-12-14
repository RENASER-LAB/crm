"""El puerto `ProveedorIA`: lo único que los agentes saben de «con qué piensan».

Un agente le da un texto de sistema y uno de usuario y recibe el texto final. Qué hay detrás (la
suscripción de ChatGPT por Codex, una clave de API, un doble de pruebas) lo decide `seleccion.py`.
"""
from __future__ import annotations

from collections.abc import Sequence
from dataclasses import dataclass
from enum import Enum
from typing import Protocol

from event_agent.proveedores.imagenes import ImagenIA


class Proveedor(str, Enum):
    """Quién respondió de verdad (los valores del contrato: `AnalisisProyectoResult.proveedor`)."""

    SUSCRIPCION = "SUSCRIPCION"
    CLAVE_API = "CLAVE_API"
    NINGUNO = "NINGUNO"
    FALSO = "FALSO"


class Motivo(str, Enum):
    """Por qué algo falló o por qué se usó el respaldo (los valores del contrato)."""

    SIN_SESION = "sin_sesion"
    SESION_VENCIDA = "sesion_vencida"
    LIMITE_PLAN = "limite_plan"
    MODELO_NO_DISPONIBLE = "modelo_no_disponible"
    SIN_CLAVE = "sin_clave"
    TIMEOUT = "timeout"
    SALIDA_INVALIDA = "salida_invalida"
    ERROR = "error"
    # Solo del chat de ventas (spec 041): la cola de admisión no cabe en el tope. Va FUERA de MOTIVOS_DE_RESPALDO.
    SATURADO = "saturado"


# Los motivos por los que, en modo suscripción, se prueba UNA vez con la clave de API.
MOTIVOS_DE_RESPALDO = frozenset(
    {Motivo.SIN_SESION, Motivo.SESION_VENCIDA, Motivo.LIMITE_PLAN, Motivo.MODELO_NO_DISPONIBLE})


@dataclass(frozen=True)
class RespuestaIA:
    texto: str
    proveedor: Proveedor
    modelo: str | None = None
    esfuerzo: str | None = None
    tokens_entrada: int | None = None
    tokens_salida: int | None = None
    costo_usd: float | None = None
    # Solo si hubo respaldo: por qué falló la suscripción.
    motivo: Motivo | None = None


class ErrorIA(Exception):
    """El proveedor no pudo responder. `motivo` es cerrado; `detalle` es para el log (sin secretos)."""

    def __init__(self, motivo: Motivo, detalle: str = "") -> None:
        super().__init__(f"{motivo.value}: {detalle}" if detalle else motivo.value)
        self.motivo = motivo
        self.detalle = detalle


class ProveedorIA(Protocol):
    async def generar(self, sistema: str, usuario: str, *, timeout_s: float) -> RespuestaIA:
        """Devuelve el texto final o lanza `ErrorIA`. No debe lanzar otra cosa por fallos esperados."""
        ...


class ProveedorIAConImagenes(Protocol):
    """Un proveedor que también ve imágenes (spec 050). Solo la suscripción de ChatGPT y el falso de esa ruta lo cumplen:
    los demás agentes siguen con `ProveedorIA` y no cambian."""

    async def generar(self, sistema: str, usuario: str, *, timeout_s: float, imagenes: Sequence[ImagenIA] | None = None) -> RespuestaIA:
        ...
