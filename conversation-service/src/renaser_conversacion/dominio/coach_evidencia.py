"""La evidencia que la rúbrica necesita, armada con lo que el bot guarda (spec 043, FR-03). Pura.

Los vetos comparan lo que dijo el bot con lo publicado (`facts`) y con los hechos del CRM. Aquí se arman
esos dos insumos a partir de los mensajes, las publicaciones y el estado canónico de los recorridos.
"""

from collections.abc import Iterable, Mapping
from datetime import date

from renaser_conversacion.dominio.rubrica import Evidencia, Turno

_INSCRITO = {"INSCRIPCION", "CONFIRMACION", "CHECKIN", "EXPERIENCIA", "SIGUIENTE_PASO"}
_PAGADO = {"PAGO_CONFIRMADO", "PREPARACION"}


def hechos_de(estados: Iterable[str]) -> dict[str, bool]:
    """Lo que el CRM ya confirmó de la persona, según el estado canónico de sus recorridos."""
    estados = set(estados)
    return {
        "inscrito": bool(estados & (_INSCRITO | _PAGADO)),
        "pago_confirmado": bool(estados & _PAGADO),
        "checkin": "CHECKIN" in estados,
    }


def facts_publicados(publicaciones: Iterable[Mapping]) -> dict:
    """Precios y fechas que dicen las campañas y los eventos publicados."""
    precios, fechas = [], []
    for p in publicaciones:
        contenido = p.get("contenido") or {}
        facts = contenido.get("facts") or {}
        if contenido.get("type") == "CAMPANA" and facts.get("acceso") == "PAGO":
            try:
                precios.append(float(facts["precio"]))
            except (KeyError, TypeError, ValueError):
                pass
        if contenido.get("type") == "EVENTO":
            for dia in facts.get("dias") or []:
                try:
                    fechas.append(date.fromisoformat(str((dia or {}).get("fecha"))[:10]).isoformat())
                except ValueError:
                    pass
    return {"precios": precios, "cupos": [], "fechas": fechas, "telefonos_publicos": []}


def turnos_de(mensajes: Iterable[tuple[str, str]], hechos: dict[str, bool]) -> list[Turno]:
    """Un turno por cada mensaje de la persona, con lo que el bot contestó hasta el siguiente."""
    turnos: list[Turno] = []
    for direccion, texto in mensajes:
        if direccion == "ENTRANTE":
            turnos.append(Turno(mensaje=texto, hechos=dict(hechos)))
        elif turnos:
            turnos[-1].respuestas.append(texto)
        else:
            turnos.append(Turno(mensaje="", respuestas=[texto], hechos=dict(hechos)))
    return turnos


def evidencia_de(
    mensajes: Iterable[tuple[str, str]],
    publicaciones: Iterable[Mapping],
    estados: Iterable[str],
    telefono: str = "",
) -> Evidencia:
    hechos = hechos_de(estados)
    return Evidencia(
        turnos=turnos_de(mensajes, hechos),
        facts=facts_publicados(publicaciones),
        telefono_propio=telefono,
        hechos_finales=hechos,
    )
