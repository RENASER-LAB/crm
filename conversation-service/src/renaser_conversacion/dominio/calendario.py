"""Calendario de contacto por persona (spec 012, FR-018..FR-021): lógica pura, sin base ni reloj.

Orden de las reglas de un envío proactivo: baja (la aplica la política antes de llamar aquí) ->
horario -> tope transaccional -> tope comercial entre todas las campañas y eventos. El tope por
evento que ya existe sigue aplicándose después, en el CRM y en la política.

Un envío «proactivo» es el que no responde a un mensaje de la persona (RESPUESTA/MANUAL no lo son).
Las decisiones salen siempre con un motivo `calendario_*`; si hay un siguiente momento permitido se
informa en `retry_after` (el CRM reprograma con él) y la decisión es REPROGRAMADO. Solo cuando el
tope es 0 (nunca se permite) la decisión es SUPRIMIDO, sin `retry_after`.
"""

from dataclasses import dataclass
from datetime import datetime, time, timedelta
from zoneinfo import ZoneInfo

TRANSACCIONAL = "TRANSACCIONAL"
COMERCIAL = "COMERCIAL"
PERMITIDO = "PERMITIDO"
REPROGRAMADO = "REPROGRAMADO"
SUPRIMIDO = "SUPRIMIDO"

MOTIVO_HORARIO = "calendario_fuera_de_horario"
MOTIVO_PERSONA = "calendario_tope_persona"
MOTIVO_TRANSACCIONAL = "calendario_tope_transaccional"

# El seguimiento a quien no responde (spec 036) y los flujos (039) son comerciales: pasan por el horario y los
# topes de Ajustes.
_CLASES = {
    "AGENDA": TRANSACCIONAL,
    "INSCRIPCION": TRANSACCIONAL,
    "CAMPANA": COMERCIAL,
    "SEGUIMIENTO": COMERCIAL,
    "FLUJO": COMERCIAL,  # spec 039: un flujo del recorrido es proactivo y comercial, como el seguimiento
}
UTC = ZoneInfo("UTC")


@dataclass(frozen=True)
class Configuracion:
    """Valores por defecto de FR-021; la cuenta los cambia desde Ajustes."""

    zona: str = "America/Lima"
    hora_inicio: time = time(8, 0)
    hora_fin: time = time(20, 0)
    tope_comercial_dia: int = 1
    tope_comercial_semana: int = 3
    tope_transaccional_dia: int = 3


@dataclass(frozen=True)
class Conteos:
    """Envíos proactivos PERMITIDOS de la persona en el día y la semana locales."""

    comercial_dia: int = 0
    comercial_semana: int = 0
    transaccional_dia: int = 0


@dataclass(frozen=True)
class Decision:
    decision: str
    motivo: str | None = None
    retry_after: datetime | None = None

    @property
    def permitido(self) -> bool:
        return self.decision == PERMITIDO


def clase(origen: str) -> str | None:
    """None = no proactivo (RESPUESTA, MANUAL, POSTULACION de EX): no pasa por el calendario."""
    return _CLASES.get(origen)


def _local(config: Configuracion, ahora: datetime) -> datetime:
    return ahora.astimezone(ZoneInfo(config.zona))


def _en_pared(config: Configuracion, fecha, hora: time) -> datetime:
    """Fecha y hora de pared en la zona, devuelta en UTC (no rompe con cambios de hora)."""
    return datetime.combine(fecha, hora, tzinfo=ZoneInfo(config.zona)).astimezone(UTC)


def inicio_dia(config: Configuracion, ahora: datetime) -> datetime:
    """Medianoche local del día de `ahora`, en UTC (para contar en calendario_decision)."""
    return _en_pared(config, _local(config, ahora).date(), time(0))


def inicio_semana(config: Configuracion, ahora: datetime) -> datetime:
    """Medianoche local del lunes de la semana de `ahora`, en UTC."""
    local = _local(config, ahora)
    return _en_pared(config, local.date() - timedelta(days=local.weekday()), time(0))


def _apertura(config: Configuracion, local: datetime, dias: int) -> datetime:
    return _en_pared(config, local.date() + timedelta(days=dias), config.hora_inicio)


def decidir(
    config: Configuracion,
    conteos: Conteos,
    ahora: datetime,
    clase_envio: str,
    transaccional_pendiente: bool = False,
) -> Decision:
    """Decide un envío proactivo de la clase dada. `ahora` debe traer zona (UTC)."""
    local = _local(config, ahora)
    hora = local.time()
    if hora < config.hora_inicio:
        return Decision(REPROGRAMADO, MOTIVO_HORARIO, _apertura(config, local, 0))
    if hora >= config.hora_fin:
        return Decision(REPROGRAMADO, MOTIVO_HORARIO, _apertura(config, local, 1))
    if clase_envio == TRANSACCIONAL:
        if config.tope_transaccional_dia <= 0:
            return Decision(SUPRIMIDO, MOTIVO_TRANSACCIONAL)
        if conteos.transaccional_dia >= config.tope_transaccional_dia:
            return Decision(REPROGRAMADO, MOTIVO_TRANSACCIONAL, _apertura(config, local, 1))
        return Decision(PERMITIDO)
    if config.tope_comercial_dia <= 0 or config.tope_comercial_semana <= 0:
        return Decision(SUPRIMIDO, MOTIVO_PERSONA)
    if conteos.comercial_semana >= config.tope_comercial_semana:
        return Decision(REPROGRAMADO, MOTIVO_PERSONA, _apertura(config, local, 7 - local.weekday()))
    # Reserva: con un transaccional pendiente hoy, un comercial no puede tomar el último cupo del día.
    reserva = 1 if transaccional_pendiente else 0
    if conteos.comercial_dia + reserva >= config.tope_comercial_dia:
        return Decision(REPROGRAMADO, MOTIVO_PERSONA, _apertura(config, local, 1))
    return Decision(PERMITIDO)
