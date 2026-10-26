"""Detector del día nombrado: función pura, sin base ni modelo."""

from datetime import date, datetime, timedelta
from zoneinfo import ZoneInfo

import pytest

from renaser_conversacion.dominio.dia_nombrado import dia_nombrado, etiqueta_del_dia

LIMA = ZoneInfo("America/Lima")
AHORA = datetime(2026, 10, 28, 10, 0, tzinfo=LIMA)  # miércoles
# Evento diario de 7 días: mié 28/10 a mar 03/11.
DIAS = [{"id": f"d{n}", "fecha": date(2026, 10, 28) + timedelta(days=n)} for n in range(7)]


def dia(texto, dias=DIAS, ahora=AHORA):
    return dia_nombrado(texto, dias, ahora)


@pytest.mark.parametrize(
    ("texto", "esperado"),
    [
        ("quiero ir el jueves", "d1"),
        ("Quiero ir el JUEVES", "d1"),
        ("el miércoles", "d0"),
        ("el miercoles", "d0"),
        ("los sábados", "d3"),
        ("el sabado por favor", "d3"),
        ("domingo", "d4"),
        ("hoy", "d0"),
        ("quiero ir hoy", "d0"),
        ("mañana", "d1"),
        ("manana", "d1"),
        ("mañana a las 5", "d1"),
        ("pasado mañana", "d2"),
        ("pasado manana", "d2"),
        ("el 30", "d2"),
        ("30/10", "d2"),
        ("30-10", "d2"),
        ("30/10/2026", "d2"),
        ("el 1 de noviembre", "d4"),
        ("30 de octubre", "d2"),
        ("sábado 31", "d3"),
        ("domingo 1", "d4"),
        ("el viernes 30", "d2"),
        ("jueves 29/10", "d1"),
    ],
)
def test_nombra_un_solo_dia(texto, esperado):
    assert dia(texto) == esperado


@pytest.mark.parametrize(
    "texto",
    [
        "quiero inscribirme",
        "hola",
        "somos 2 personas",
        "por la mañana",
        "en la mañana me va bien",
        "el 15",  # no es un día del evento
        "31/12",
        "30/13",
        "el sábado 1",  # sábado es el 31: no coincide
        "el jueves y el viernes",  # dos días
        "mañana o el sábado",
        "hoy y mañana",
        "el 30 o el 31",
        "a las 5",
        "el 30 a las 5pm y el 15",
    ],
)
def test_sin_dia_o_con_duda_no_devuelve_nada(texto):
    assert dia(texto) is None


def test_dia_de_semana_repetido_es_ambiguo():
    catorce = [{"id": f"d{n}", "fecha": date(2026, 10, 28) + timedelta(days=n)} for n in range(14)]
    assert dia("el jueves", catorce) is None
    assert dia("el jueves 29", catorce) == "d1"


def test_solo_cuenta_los_dias_abiertos_que_recibe():
    abiertos = DIAS[2:]  # ya cerraron mié y jue
    assert dia("el jueves", abiertos) is None
    assert dia("mañana", abiertos) is None
    assert dia("el viernes", abiertos) == "d2"


def test_dias_sin_fecha_no_se_nombran():
    assert dia("el jueves", [{"id": "x", "fecha": None}]) is None


def test_hoy_se_calcula_en_hora_de_lima():
    # 02:00 UTC del 29/10 todavía es 28/10 a las 21:00 en Lima.
    ahora_utc = datetime(2026, 10, 29, 2, 0, tzinfo=ZoneInfo("UTC"))
    assert dia("hoy", DIAS, ahora_utc) == "d0"
    assert dia("mañana", DIAS, ahora_utc) == "d1"


def test_etiqueta_con_dia_de_semana():
    assert etiqueta_del_dia(date(2026, 10, 29)) == "jue 29/10"
    assert etiqueta_del_dia(date(2026, 10, 31)) == "sáb 31/10"
