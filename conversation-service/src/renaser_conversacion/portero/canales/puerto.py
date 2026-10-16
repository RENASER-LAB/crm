"""Puerto `Canal` del portero y sus tipos (contracts/canales.md).

Puro: sin red, sin base. Cada red (Instagram, Messenger, TikTok) implementa `Canal`; el motor del portero
solo conoce este puerto. Los resultados de envío son honestos: solo `RECHAZADO_DEFINITIVO` prueba que no se
entregó; ante la duda es `INCIERTO` y no se reintenta.
"""

from __future__ import annotations

from collections.abc import Mapping
from dataclasses import dataclass, field
from datetime import datetime, timedelta
from enum import StrEnum
from typing import Any, Protocol, runtime_checkable

REDES = ("instagram", "messenger", "tiktok")


class TipoEvento(StrEnum):
    COMENTARIO = "COMENTARIO"
    MENSAJE = "MENSAJE"
    BOTON = "BOTON"
    LEIDO = "LEIDO"
    MENCION = "MENCION"


class EstadoResultado(StrEnum):
    ENTREGADO = "ENTREGADO"
    RECHAZADO_DEFINITIVO = "RECHAZADO_DEFINITIVO"
    REINTENTABLE = "REINTENTABLE"
    INCIERTO = "INCIERTO"


class EfectoCuenta(StrEnum):
    """Lo que un resultado le hace a la cuenta (freno o reconexión)."""

    NINGUNO = "NINGUNO"
    REQUIERE_RECONEXION = "REQUIERE_RECONEXION"
    FRENO = "FRENO"


@dataclass(frozen=True, slots=True)
class Persona:
    id_externo: str
    usuario: str | None = None  # nunca nombre real


@dataclass(frozen=True, slots=True)
class EventoEntrante:
    """Evento ya normalizado. `evento_id` = `<red>:<cuenta_externa>:<id_proveedor>`."""

    evento_id: str
    red: str
    cuenta_externa: str
    tipo: TipoEvento
    ocurrio_en: datetime
    persona: Persona | None = None
    texto: str | None = None
    # COMENTARIO
    comentario_id: str | None = None
    publicacion: str | None = None
    publicacion_origen: str | None = None  # `original_media_id` de anuncios
    comentario_padre_id: str | None = None
    # MENSAJE / BOTON
    mensaje_id: str | None = None
    payload: str | None = None
    adjuntos: tuple[Mapping[str, Any], ...] = ()
    respuesta_a_historia: str | None = None
    mencion_historia: str | None = None
    ref: str | None = None
    # LEIDO
    marca: str | None = None

    @property
    def id_proveedor(self) -> str:
        return self.evento_id.split(":", 2)[2]


def evento_id(red: str, cuenta_externa: str, id_proveedor: str) -> str:
    return f"{red}:{cuenta_externa}:{id_proveedor}"


@dataclass(frozen=True, slots=True)
class CuentaRed:
    id: str
    red: str
    id_externo: str
    usuario: str | None = None
    credencial: str = field(default="", repr=False)  # nunca a logs
    id_pagina: str = ""  # Instagram con Facebook Login: la Página vinculada (a ella se escribe)
    activa: bool = True
    limites: Mapping[str, int] = field(default_factory=dict)


@dataclass(frozen=True, slots=True)
class Boton:
    titulo: str
    url: str | None = None
    payload: str | None = None


@dataclass(frozen=True, slots=True)
class Contenido:
    texto: str
    botones: tuple[Boton, ...] = ()


@dataclass(frozen=True, slots=True)
class Destino:
    """A quién va: una persona (DM) o un comentario (respuesta privada)."""

    persona_id: str | None = None
    comentario_id: str | None = None


@dataclass(frozen=True, slots=True)
class ContextoEnvio:
    envio_id: str
    ventana: str | None = None  # PRIVADA_7D | MENSAJERIA_24H
    prioridad: int = 5


@dataclass(frozen=True, slots=True)
class Resultado:
    estado: EstadoResultado
    id_externo: str | None = None
    motivo: str | None = None
    despues: timedelta | None = None
    efecto: EfectoCuenta = EfectoCuenta.NINGUNO
    como_texto: bool = False  # el botón fue rechazado: reintentar una vez como texto con enlace

    @classmethod
    def entregado(cls, id_externo: str) -> Resultado:
        return cls(EstadoResultado.ENTREGADO, id_externo=id_externo)

    @classmethod
    def rechazado(
        cls, motivo: str, efecto: EfectoCuenta = EfectoCuenta.NINGUNO, como_texto: bool = False
    ) -> Resultado:
        return cls(EstadoResultado.RECHAZADO_DEFINITIVO, motivo=motivo, efecto=efecto, como_texto=como_texto)

    @classmethod
    def reintentable(
        cls, motivo: str, despues: timedelta, efecto: EfectoCuenta = EfectoCuenta.FRENO
    ) -> Resultado:
        return cls(EstadoResultado.REINTENTABLE, motivo=motivo, despues=despues, efecto=efecto)

    @classmethod
    def incierto(cls, motivo: str) -> Resultado:
        return cls(EstadoResultado.INCIERTO, motivo=motivo)


@dataclass(frozen=True, slots=True)
class Capacidades:
    comentarios_webhook: bool = False
    respuesta_publica: bool = False
    respuesta_privada: bool = False
    dm_a_quien_escribio: bool = False
    dm_entrante: bool = False
    botones_max: int = 0
    titulo_boton_max: int = 0
    ventana_mensaje_h: int = 0
    ventana_privada_dias: int = 0
    verifica_seguidor: bool = False
    sondeo: bool = False
    historias: bool = False


@dataclass(frozen=True, slots=True)
class Salud:
    """Estado de una cuenta para el panel de salud (sin secretos)."""

    ok: bool
    token_vence_en: datetime | None = None
    webhook_suscrito: bool | None = None
    ultimo_error: str | None = None
    detalle: str | None = None


@dataclass(frozen=True, slots=True)
class Credencial:
    token: str = field(repr=False)
    vence_en: datetime | None = None


@runtime_checkable
class Canal(Protocol):
    red: str

    def verificar(self, cabeceras: Mapping[str, str], cuerpo: bytes) -> bool: ...

    def normalizar(self, carga: Mapping[str, Any]) -> list[EventoEntrante]: ...

    def enviar(
        self, cuenta: CuentaRed, destino: Destino, contenido: Contenido, contexto: ContextoEnvio
    ) -> Resultado: ...

    def responder_comentario(self, cuenta: CuentaRed, comentario_id: str, texto: str) -> Resultado: ...

    def capacidades(self, cuenta: CuentaRed) -> Capacidades: ...

    def salud(self, cuenta: CuentaRed) -> Salud: ...

    def renovar(self, cuenta: CuentaRed) -> Credencial | None: ...
