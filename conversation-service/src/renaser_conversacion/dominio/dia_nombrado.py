"""Detector del día que la persona nombró («el jueves», «mañana», «el 30», «30/10»): función pura.

Solo propone: aceptar sigue siendo pulsar un botón. Ante la duda (día inexistente, dos días, un día de
semana que se repite) no devuelve nada y el bot muestra la lista completa."""

import re
import unicodedata
from datetime import date, datetime, timedelta
from zoneinfo import ZoneInfo

LIMA = ZoneInfo("America/Lima")
SEMANA = ("lunes", "martes", "miercoles", "jueves", "viernes", "sabado", "domingo")
ABREVIADO = ("lun", "mar", "mié", "jue", "vie", "sáb", "dom")
MESES = ("enero febrero marzo abril mayo junio julio agosto septiembre octubre noviembre diciembre").split()

_DIA_SEMANA = rf"(?P<semana>{'|'.join(SEMANA)})s?"
_MES = rf"(?P<mes_nombre>{'|'.join(MESES)}|setiembre)"
# De más específico a menos: lo ya reconocido se tacha para no contarlo dos veces.
_PATRONES = (
    ("semana_numero", re.compile(rf"\b{_DIA_SEMANA}\s+(?P<numero>\d{{1,2}})\b(?!\s*[/:\-])")),
    (
        "fecha_numerica",
        re.compile(r"\b(?P<numero>\d{1,2})\s*[/\-]\s*(?P<mes>\d{1,2})(?:\s*[/\-]\s*\d{2,4})?\b"),
    ),
    ("fecha_con_mes", re.compile(rf"\b(?P<numero>\d{{1,2}})\s+de\s+{_MES}\b")),
    ("pasado_manana", re.compile(r"\bpasado\s+manana\b")),
    ("manana", re.compile(r"(?<!\bla )(?<!\besta )(?<!\bpor la )\bmanana\b(?!\s+(?:a las|desde))")),
    ("hoy", re.compile(r"\bhoy\b")),
    ("semana", re.compile(rf"\b{_DIA_SEMANA}\b")),
    ("numero_del_mes", re.compile(r"\bel\s+(?P<numero>\d{1,2})\b(?!\s*[/:\-]|\s*(?:h\b|horas|am\b|pm\b))")),
)


def sin_tildes(texto: str) -> str:
    """Minúsculas y sin tildes (la «ñ» pasa a «n»: «mañana» se compara como «manana»)."""
    descompuesto = unicodedata.normalize("NFD", texto.lower())
    return "".join(c for c in descompuesto if unicodedata.category(c) != "Mn")


def etiqueta_del_dia(fecha: date) -> str:
    """«jue 30/10», para botones y filas."""
    return f"{ABREVIADO[fecha.weekday()]} {fecha:%d/%m}"


def fecha_en_lima(momento: datetime) -> date:
    return momento.astimezone(LIMA).date()


def _coinciden(patron: str, m: re.Match, fecha: date, hoy: date) -> bool:
    if patron == "hoy":
        return fecha == hoy
    if patron == "manana":
        return fecha == hoy + timedelta(days=1)
    if patron == "pasado_manana":
        return fecha == hoy + timedelta(days=2)
    grupos = m.groupdict()
    if grupos.get("semana") and SEMANA.index(grupos["semana"]) != fecha.weekday():
        return False
    if grupos.get("numero") and int(grupos["numero"]) != fecha.day:
        return False
    if grupos.get("mes") and int(grupos["mes"]) != fecha.month:
        return False
    if grupos.get("mes_nombre"):
        nombre = grupos["mes_nombre"].replace("setiembre", "septiembre")
        if MESES.index(nombre) + 1 != fecha.month:
            return False
    return True


def dia_nombrado(texto: str, dias: list[dict], momento: datetime) -> str | None:
    """El id del único día abierto que el texto nombra; `None` si no nombra ninguno o hay duda.

    `dias`: dicts con `id` y `fecha` (`date` en hora de Lima o `None`); `momento`: el instante actual."""
    restante, hoy = sin_tildes(texto), fecha_en_lima(momento)
    candidatos = [d for d in dias if d.get("fecha")]
    elegidos: set[str] = set()
    menciones = 0
    for patron, regex in _PATRONES:
        for m in regex.finditer(restante):
            menciones += 1
            elegidos |= {d["id"] for d in candidatos if _coinciden(patron, m, d["fecha"], hoy)}
            if not any(_coinciden(patron, m, d["fecha"], hoy) for d in candidatos):
                return None
        restante = regex.sub(" ", restante)
    return next(iter(elegidos)) if menciones and len(elegidos) == 1 else None
