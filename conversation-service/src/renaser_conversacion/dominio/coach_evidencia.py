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


def _oferta(publicaciones: list[dict], mensaje: dict) -> dict:
    """Nunca justificar lo dicho con otro evento o una revisión publicada después."""
    vigentes = [p for p in publicaciones if p["published_at"] <= mensaje["occurred_at"]]
    campanas = [
        p
        for p in vigentes
        if p["contenido"].get("type") == "CAMPANA"
        and not (p["contenido"].get("facts") or {}).get("variante_id")
    ]
    if cid := mensaje["campana_id"]:
        campanas = [p for p in campanas if (p["contenido"].get("facts") or {}).get("campana_id") == str(cid)]
    if len(campanas) != 1:
        return facts_publicados([])
    evento = (campanas[0]["contenido"].get("facts") or {}).get("evento_id")
    eventos = [
        p
        for p in vigentes
        if evento
        and p["contenido"].get("type") == "EVENTO"
        and (p["contenido"].get("facts") or {}).get("evento_id") == evento
    ]
    return facts_publicados(campanas + eventos)


def turnos_de(mensajes: Iterable[dict], publicaciones: list[dict]) -> list[Turno]:
    """Separar dos respuestas seguidas si entre ellas cambió el precio o se confirmó el pago."""
    turnos: list[Turno] = []
    for m in mensajes:
        if m["direccion"] == "ENTRANTE":
            turnos.append(Turno(mensaje=m["texto"]))
            continue
        hechos = hechos_de([m["estado"]] if m["estado"] else [])
        oferta = _oferta(publicaciones, m)
        previo = turnos[-1] if turnos else None
        if not previo or (previo.respuestas and (previo.hechos != hechos or previo.publicacion != oferta)):
            turnos.append(Turno(mensaje=""))
        turno = turnos[-1]
        turno.hechos, turno.publicacion = hechos, oferta
        turno.respuestas.append(m["texto"])
    return turnos


def evidencia_de(mensajes: list[dict], publicaciones: list[dict], telefono: str = "") -> Evidencia:
    return Evidencia(turnos=turnos_de(mensajes, publicaciones), telefono_propio=telefono)
