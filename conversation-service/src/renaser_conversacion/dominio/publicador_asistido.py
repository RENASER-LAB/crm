"""El plan de niveles del publicador asistido (spec 044, G2, FR-09 y FR-10): a quién y cuándo. Función pura.

Mismo molde que `PlanDeAlertas` (042): sin reloj, sin base y sin red; recibe los tiempos y quién ya fue
resuelto y devuelve decisiones que el worker solo ejecuta. Reutiliza `Responsable`, `en_silencio` y
`programadas` de `escalamiento.py` sin modificarlos.

Niveles, contados desde la hora de la publicación: 1 entrega el mensaje a la administradora; 2 (a los
`minutos_recordatorio`) recuerda a la administradora y al segundo administrador; 3 (a los `minutos_jefe`)
avisa solo al `JEFE` de la lista del equipo (la de la 042). Si la publicación ya se marcó, no hay niveles.
"""

from dataclasses import dataclass
from datetime import datetime, timedelta, tzinfo

from renaser_conversacion.dominio.escalamiento import (
    ROL_JEFE,
    ReglaDeEscalamiento,
    Responsable,
    en_silencio,
    programadas,
)

MINUTOS_MINIMO, MINUTOS_MAXIMO = 1, 120
ATRASO_MAXIMO = timedelta(hours=3)  # pasado esto, entregar el nivel 1 ya no sirve: la hora de publicar se fue


@dataclass(frozen=True)
class ReglaDePublicacion:
    """Los minutos de la marca (por defecto 30 y 60); editables de 1 a 120 y el aviso al jefe va después."""

    activo: bool = True
    minutos_recordatorio: int = 30
    minutos_jefe: int = 60

    def __post_init__(self):
        for minutos in (self.minutos_recordatorio, self.minutos_jefe):
            if not MINUTOS_MINIMO <= minutos <= MINUTOS_MAXIMO:
                raise ValueError(f"Los minutos van de {MINUTOS_MINIMO} a {MINUTOS_MAXIMO}")
        if self.minutos_jefe <= self.minutos_recordatorio:
            raise ValueError("El aviso al jefe va después del recordatorio")


@dataclass(frozen=True)
class Administradores:
    """Quién publica en el grupo: la administradora (puesto 1) y el segundo administrador (puesto 2)."""

    administradora: Responsable | None = None
    segundo: Responsable | None = None


@dataclass(frozen=True)
class DecisionDePublicacion:
    """Un nivel: a quiénes se envía, o por qué se omite (`omitir_por`) o falla (`fallar_por`)."""

    nivel: int
    destinatarios: tuple[Responsable, ...] = ()
    omitir_por: str | None = None  # sin_admin, sin_jefe, baja, silencio
    fallar_por: str | None = None  # atraso


class PlanDePublicacion:
    @staticmethod
    def siguientes(
        *,
        vence: datetime,
        regla: ReglaDePublicacion,
        administradores: Administradores,
        equipo: list[Responsable],
        resueltos: set[int],
        bajas: set[str],
        marcada: bool,
        ahora: datetime,
        zona: tzinfo,
    ) -> list[DecisionDePublicacion]:
        """Las decisiones de los niveles vencidos que aún no se resolvieron, en orden de nivel.

        `resueltos`: niveles ya enviados, omitidos o fallidos. `bajas`: teléfonos que no reciben nada.
        `equipo`: la lista de responsables de la marca (de ahí sale el `JEFE`)."""
        if not regla.activo or marcada:
            return []
        cuando = programadas(vence, ReglaDeEscalamiento(True, regla.minutos_recordatorio, regla.minutos_jefe))
        decisiones = []
        for nivel, desde in cuando.items():
            if nivel in resueltos or desde > ahora:
                continue
            if nivel == 1 and ahora - vence > ATRASO_MAXIMO:
                decisiones.append(DecisionDePublicacion(nivel, fallar_por="atraso"))
                continue
            candidatos, falta = _candidatos(nivel, administradores, equipo)
            decisiones.append(_decidir(nivel, candidatos, falta, bajas, ahora, zona))
        return decisiones


def _candidatos(nivel: int, admins: Administradores, equipo: list[Responsable]) -> tuple[list, str]:
    """Quiénes tocan en este nivel (activos y sin repetir) y el motivo de omisión si no hay nadie."""
    if nivel == 3:
        propuestos, falta = [r for r in equipo if r.rol == ROL_JEFE][:1], "sin_jefe"
    else:
        puestos = [admins.administradora] if nivel == 1 else [admins.administradora, admins.segundo]
        propuestos, falta = puestos, "sin_admin"
    unicos: dict[str, Responsable] = {}
    for r in propuestos:
        if r is not None and r.activo:
            unicos.setdefault(r.telefono, r)
    return list(unicos.values()), falta


def _decidir(nivel, candidatos, falta, bajas, ahora, zona) -> DecisionDePublicacion:
    if not candidatos:
        return DecisionDePublicacion(nivel, omitir_por=falta)
    avisables = [r for r in candidatos if r.telefono not in bajas and not en_silencio(r, ahora, zona)]
    if avisables:
        return DecisionDePublicacion(nivel, tuple(avisables))
    motivo = "baja" if all(r.telefono in bajas for r in candidatos) else "silencio"
    return DecisionDePublicacion(nivel, omitir_por=motivo)
