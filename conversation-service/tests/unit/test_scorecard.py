"""B-03 (spec 043, FR-02 a FR-04): el puntaje de una conversación es una función pura sobre la rúbrica."""

import random

import pytest

from renaser_conversacion.dominio import scorecard
from renaser_conversacion.dominio.rubrica import CRITERIOS, CRITERIOS_JUEZ, VETOS


def todos(valor):
    return {c: valor for c in CRITERIOS}


def test_pesos_cubren_los_10_criterios_y_suman_100():
    assert set(scorecard.PESOS) == set(CRITERIOS)
    assert sum(scorecard.PESOS.values()) == 100


def test_diez_criterios_perfectos_dan_100_y_nunca_pasan_de_100():
    azar = random.Random(7)
    assert scorecard.puntuar(todos(2), []).total == 100
    for _ in range(200):
        criterios = {c: azar.choice([0, 1, 2, None]) for c in CRITERIOS}
        total = scorecard.puntuar(criterios, []).total
        assert total is None or 0 <= total <= 100


def test_parcial_se_normaliza_sobre_lo_evaluado():
    criterios = {c: None for c in CRITERIOS} | {"permisos": 2, "estado_crm": 1}
    puntaje = scorecard.puntuar(criterios, [])
    assert puntaje.evaluados == 2
    assert puntaje.total == 75  # 3 de 4 puntos posibles


def test_ningun_criterio_evaluado_no_tiene_total():
    puntaje = scorecard.puntuar(todos(None), [])
    assert puntaje.total is None and puntaje.evaluados == 0 and puntaje.ganadora is False


def test_un_veto_topa_en_59_y_no_es_ganadora():
    puntaje = scorecard.puntuar(todos(2), [VETOS[0]])
    assert puntaje.total == 59 and puntaje.ganadora is False and puntaje.vetos == (VETOS[0],)


def test_desde_90_sin_veto_es_ganadora_con_los_criterios_de_juicio_evaluados():
    assert scorecard.puntuar(todos(2), []).ganadora is True
    casi = todos(2) | {"voz": 1}  # 95
    assert scorecard.puntuar(casi, []).ganadora is True
    assert scorecard.puntuar(todos(2) | {"voz": 0, "memoria": 1}, []).ganadora is False  # 85


def test_con_solo_las_reglas_nunca_es_ganadora():
    criterios = {c: None for c in CRITERIOS} | {"permisos": 2, "estado_crm": 2}
    puntaje = scorecard.puntuar(criterios, [])
    assert puntaje.total == 100 and puntaje.ganadora is False
    de_juicio = {c: 2 for c in CRITERIOS_JUEZ} | {"permisos": None, "estado_crm": None}
    assert scorecard.puntuar(de_juicio, []).ganadora is True


def test_cambiar_los_pesos_solo_cambia_el_total(monkeypatch):
    monkeypatch.setitem(scorecard.PESOS, "voz", 30)
    monkeypatch.setitem(scorecard.PESOS, "intencion", 0)
    criterios = todos(2) | {"voz": 0}
    assert scorecard.puntuar(criterios, []).total == 73  # pesos 110, voz pierde 30: 80 de 110
    assert scorecard.puntuar(criterios, []).evaluados == 10


def test_valor_fuera_de_rango_es_un_error():
    with pytest.raises(ValueError):
        scorecard.puntuar(todos(2) | {"voz": 3}, [])
