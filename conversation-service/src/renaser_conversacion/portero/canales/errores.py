"""Tabla de clasificación de errores de Meta como dato (research R8; igual para Instagram y Messenger).

Principio (OpenReply `delivery-errors.ts`): solo un rechazo explícito prueba que NO se entregó. Todo lo
demás (código 1, 2, 5xx, red, tiempo, respuesta rara, código desconocido) es `INCIERTO` y no se reintenta:
preferimos un mensaje perdido a uno duplicado.
"""

from __future__ import annotations

from collections.abc import Mapping
from dataclasses import dataclass
from datetime import timedelta
from typing import Any

from renaser_conversacion.portero.canales.puerto import EfectoCuenta, EstadoResultado, Resultado

ESPERAS_MIN = (30, 60, 120)  # 1.º, 2.º y 3.er reintento
TOPE_INTENTOS = 3
MOTIVO_TOPE = "saltado: cupo"


@dataclass(frozen=True, slots=True)
class ReglaError:
    codigo: int
    subcodigo: int | None  # None = cualquier subcódigo
    estado: EstadoResultado
    efecto: EfectoCuenta
    motivo: str  # en llano, para el registro del equipo
    boton_a_texto: bool = False  # con botón: reintentar una vez como texto con enlace


_RD = EstadoResultado.RECHAZADO_DEFINITIVO
_RI = EstadoResultado.REINTENTABLE
_IN = EstadoResultado.INCIERTO
_NA = EfectoCuenta.NINGUNO
_RC = EfectoCuenta.REQUIERE_RECONEXION
_FR = EfectoCuenta.FRENO

# Orden importa: las reglas con subcódigo van antes que las del mismo código sin subcódigo.
TABLA_ERRORES: tuple[ReglaError, ...] = (
    # Token / sesión: la cuenta debe reconectarse; la cola se conserva.
    ReglaError(190, None, _RD, _RC, "El token de la cuenta venció o fue revocado: hay que reconectarla"),
    ReglaError(102, None, _RD, _RC, "La sesión de la cuenta ya no es válida: hay que reconectarla"),
    # Ventana y destinatario.
    ReglaError(100, 2534014, _RD, _NA, "Fuera de la ventana de mensajería: ya no se puede escribir"),
    ReglaError(100, 33, _RD, _NA, "El comentario ya no existe (borrado o no accesible)"),
    ReglaError(100, 2018278, _RD, _NA, "Fuera de la ventana de mensajería: ya no se puede escribir"),
    ReglaError(100, None, _RD, _NA, "Meta rechazó el parámetro o el botón del mensaje", boton_a_texto=True),
    ReglaError(10, None, _RD, _NA, "Falta el permiso necesario en la cuenta"),
    ReglaError(200, None, _RD, _NA, "Falta el permiso necesario en la cuenta"),
    ReglaError(551, None, _RD, _NA, "La persona no está disponible para recibir mensajes"),
    # Límites y bloqueos temporales: reintento escalonado y freno de la cuenta. Nunca insistir.
    ReglaError(4, None, _RI, _FR, "Límite de llamadas de la app: se espera y se frena la cuenta"),
    ReglaError(17, None, _RI, _FR, "Límite de llamadas de la cuenta: se espera y se frena la cuenta"),
    ReglaError(32, None, _RI, _FR, "Límite de páginas: se espera y se frena la cuenta"),
    ReglaError(613, None, _RI, _FR, "Límite de ritmo: se espera y se frena la cuenta"),
    ReglaError(368, None, _RI, _FR, "Bloqueo temporal por actividad: se frena la cuenta"),
    # Dudosos: Meta pudo haber entregado. No reintentar.
    ReglaError(
        1, None, _IN, _NA, "Error desconocido de Meta: puede haberse entregado; mira el mensaje directo"
    ),
    ReglaError(
        2, None, _IN, _NA, "Servicio de Meta no disponible: puede haberse entregado; mira el mensaje directo"
    ),
)

_INDICE: dict[tuple[int, int | None], ReglaError] = {(r.codigo, r.subcodigo): r for r in TABLA_ERRORES}

MOTIVO_INCIERTO = (
    "Respuesta no confirmada (red, tiempo o error del servidor): no se reintenta; mira el mensaje directo"
)


def buscar(codigo: int | None, subcodigo: int | None = None) -> ReglaError | None:
    if codigo is None:
        return None
    return _INDICE.get((codigo, subcodigo)) or _INDICE.get((codigo, None))


def espera_para(intento: int) -> timedelta:
    """Espera creciente: intento 1 -> 30 min, 2 -> 1 h, 3 -> 2 h."""
    return timedelta(minutes=ESPERAS_MIN[min(max(intento, 1), len(ESPERAS_MIN)) - 1])


def clasificar(
    codigo: int | None = None,
    subcodigo: int | None = None,
    *,
    http: int | None = None,
    con_boton: bool = False,
    intento: int = 1,
) -> Resultado:
    """Convierte un error de Meta en un `Resultado`.

    `codigo` es `error.code` del cuerpo de Meta (None si no hubo cuerpo útil: red, tiempo, respuesta rara).
    `intento` cuenta los envíos ya hechos para esa pierna (se lleva en la base, tope 3).
    """
    regla = buscar(codigo, subcodigo)
    if regla is None:
        return Resultado.incierto(MOTIVO_INCIERTO)
    if regla.estado == EstadoResultado.REINTENTABLE:
        if intento > TOPE_INTENTOS:
            return Resultado.rechazado(MOTIVO_TOPE, regla.efecto)
        return Resultado.reintentable(regla.motivo, espera_para(intento), regla.efecto)
    if regla.estado == EstadoResultado.RECHAZADO_DEFINITIVO:
        return Resultado.rechazado(regla.motivo, regla.efecto, como_texto=regla.boton_a_texto and con_boton)
    return Resultado.incierto(regla.motivo)


def clasificar_respuesta(
    estado_http: int | None, cuerpo: Mapping[str, Any] | None, *, con_boton: bool = False, intento: int = 1
) -> Resultado:
    """Clasifica una respuesta HTTP de Graph. Una 2xx con `message_id`/`id` es entregado."""
    cuerpo = cuerpo if isinstance(cuerpo, Mapping) else None
    error = cuerpo.get("error") if cuerpo else None
    if isinstance(error, Mapping):
        codigo = error.get("code")
        sub = error.get("error_subcode")
        return clasificar(
            codigo if isinstance(codigo, int) else None,
            sub if isinstance(sub, int) else None,
            http=estado_http,
            con_boton=con_boton,
            intento=intento,
        )
    if estado_http is not None and 200 <= estado_http < 300 and cuerpo:
        id_externo = cuerpo.get("message_id") or cuerpo.get("id")
        if isinstance(id_externo, str) and id_externo:
            return Resultado.entregado(id_externo)
    return Resultado.incierto(MOTIVO_INCIERTO)
