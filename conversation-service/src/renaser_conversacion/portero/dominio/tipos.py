"""Tipos puros del motor de reglas del portero (spec 014). Sin base, sin red, sin reloj propio."""

from dataclasses import dataclass, field
from datetime import datetime
from typing import Any, Literal

TipoEvento = Literal[
    "COMENTARIO",
    "MENSAJE",
    "BOTON",
    "MENCION_HISTORIA",
    "RESPUESTA_HISTORIA",
]
Alcance = Literal["PUBLICACION", "TODAS", "PROXIMO", "ANUNCIO"]


@dataclass(frozen=True)
class EventoRegla:
    """Lo que el motor necesita saber de un evento normalizado (los comentarios no llegan al bot)."""

    tipo: TipoEvento
    cuenta_id: str
    red: str
    id_externo: str  # comentario_id o mid; es la semilla de todo lo reproducible
    persona: str
    ocurrio_en: datetime
    texto: str = ""
    publicacion: str | None = None
    publicacion_original: str | None = None  # anuncios: `original_media_id`
    primer_mensaje: bool = False
    ref: str | None = None
    payload: str | None = None
    ya_recibio: frozenset[str] = frozenset()  # códigos de campaña que la persona ya recibió


@dataclass(frozen=True)
class Regla:
    id: str
    disparador: str
    alcance: Alcance = "TODAS"
    cuenta_id: str | None = None  # None = todas las cuentas
    publicacion_externa: str | None = None
    parametros: dict[str, Any] = field(default_factory=dict)
    acciones: tuple[dict[str, Any], ...] = ()
    prioridad: int = 100  # menor número gana
    campana_codigo: str | None = None
    # CUENTA = la campaña de la cuenta donde actúa; EXPLICITA = `campana_codigo`; NINGUNA (spec 016).
    campana_modo: str = "EXPLICITA"
    etiqueta: str | None = None
    variaciones: tuple[str, ...] = ()
    activa: bool = True
    vigente_desde: datetime | None = None
    vigente_hasta: datetime | None = None
    version: int = 1


@dataclass(frozen=True)
class Evaluacion:
    coincide: bool
    motivo: str  # frase corta y llana: se muestra en el Registro
    detalle: dict[str, Any] = field(default_factory=dict)


@dataclass(frozen=True)
class Efecto:
    """Una cosa que debe ocurrir. El motor no envía nada: solo describe; quien ejecuta es el portero."""

    tipo: Literal[
        "RESPUESTA_PUBLICA",
        "MENSAJE_PRIVADO",
        "DM",
        "ETIQUETA",
        "DERIVAR_HUMANO",
        "RECURSO",
        "RECORRIDO",
        "GRUPO",
        "IGNORADO",
    ]
    clave: str  # idempotente por (interacción, acción)
    datos: dict[str, Any] = field(default_factory=dict)


@dataclass(frozen=True)
class ContextoAccion:
    evento: EventoRegla
    regla: Regla
    clave_base: str  # identifica la interacción; la clave de cada efecto la extiende
    indice: int  # posición de la acción en la regla
