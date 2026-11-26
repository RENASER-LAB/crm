"""El plan de alertas de un pase sin atender (spec 042, R20): a quién y cuándo. Función pura.

Sin reloj, sin base y sin red: recibe los tiempos y quién ya fue avisado, y devuelve decisiones. El worker de
alertas solo las ejecuta.
"""

from dataclasses import dataclass
from datetime import datetime, time, timedelta, tzinfo

ROL_JEFE = "JEFE"


@dataclass(frozen=True)
class Responsable:
    nombre: str
    telefono: str
    rol: str = "RESPONSABLE"
    silencio_desde: str | None = None  # 'HH:MM' en la zona de la marca; sin silencio si falta alguno
    silencio_hasta: str | None = None
    activo: bool = True


@dataclass(frozen=True)
class ReglaDeEscalamiento:
    activo: bool
    minutos_siguiente: int
    minutos_jefe: int


@dataclass(frozen=True)
class Decision:
    nivel: int
    responsable: Responsable | None = None
    omitir_por: str | None = None  # por qué no se envía: baja, silencio, sin_siguiente, sin_jefe, ya_avisado


def programadas(abierto_en: datetime, regla: ReglaDeEscalamiento) -> dict[int, datetime]:
    """Cuándo toca cada nivel: al abrir, a los minutos del siguiente y a los del jefe (FR-09)."""
    return {
        1: abierto_en,
        2: abierto_en + timedelta(minutes=regla.minutos_siguiente),
        3: abierto_en + timedelta(minutes=regla.minutos_jefe),
    }


def _hora(texto: str) -> time:
    horas, minutos = texto.split(":")
    return time(int(horas), int(minutos))


def en_silencio(responsable: Responsable, ahora: datetime, zona: tzinfo) -> bool:
    """Si ahora cae en el silencio del responsable (A-04); la ventana puede cruzar la medianoche."""
    if not (responsable.silencio_desde and responsable.silencio_hasta):
        return False
    desde, hasta, local = (
        _hora(responsable.silencio_desde),
        _hora(responsable.silencio_hasta),
        ahora.astimezone(zona).time(),
    )
    return desde <= local < hasta if desde <= hasta else local >= desde or local < hasta


class PlanDeAlertas:
    @staticmethod
    def siguientes(
        *,
        abierto_en: datetime,
        regla: ReglaDeEscalamiento,
        responsables: list[Responsable],
        resueltos: set[int],
        avisados: set[str],
        bajas: set[str],
        ahora: datetime,
        zona: tzinfo,
    ) -> list[Decision]:
        """Las decisiones de los niveles vencidos que aún no se resolvieron, en orden de nivel.

        `resueltos`: niveles ya enviados, omitidos o fallidos. `avisados`: teléfonos que ya recibieron una
        alerta de este pase. `bajas`: teléfonos que no reciben nada (FR-12)."""
        if not regla.activo:
            return []
        activos = [r for r in responsables if r.activo]
        avisados = set(avisados)
        decisiones = []
        for nivel, cuando in programadas(abierto_en, regla).items():
            if nivel in resueltos or cuando > ahora:
                continue
            decision = _decidir(nivel, activos, avisados, bajas, ahora, zona)
            if decision.responsable:
                avisados.add(decision.responsable.telefono)
            decisiones.append(decision)
        return decisiones


def _candidato(nivel: int, activos: list[Responsable]) -> tuple[Responsable | None, str]:
    """Quién tocaría y qué motivo de omisión si no hay nadie: el 1.º, el 2.º o el jefe de la lista."""
    if nivel == 3:
        return next((r for r in activos if r.rol == ROL_JEFE), None), "sin_jefe"
    puesto = nivel - 1
    return (activos[puesto] if puesto < len(activos) else None), (
        "sin_responsables" if nivel == 1 else "sin_siguiente"
    )


def _decidir(nivel, activos, avisados, bajas, ahora, zona) -> Decision:
    responsable, falta = _candidato(nivel, activos)
    if responsable is None:
        return Decision(nivel, omitir_por=falta)
    if responsable.telefono in bajas:
        return Decision(nivel, omitir_por="baja")
    if responsable.telefono in avisados:
        return Decision(nivel, omitir_por="ya_avisado")
    if en_silencio(responsable, ahora, zona):
        return Decision(nivel, omitir_por="silencio")
    return Decision(nivel, responsable)
