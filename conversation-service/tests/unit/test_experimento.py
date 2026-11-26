"""B-08 (spec 043, FR-11): el reparto 50/50 es estable por persona y la clave cambia si cambia un texto."""

import pytest

from renaser_conversacion.dominio.experimento import clave_experimento, repartir
from renaser_conversacion.dominio.seguimiento_recorrido import elegir_variante

TEXTOS = ["Hola, ¿te cuento del taller?", "¡Hola! Tenemos un taller para ti."]


def test_diez_mil_semillas_reparten_entre_48_y_52_por_ciento():
    cuenta = [0, 0]
    for n in range(10_000):
        cuenta[repartir(f"experimento:persona-{n}", TEXTOS)[0]] += 1
    assert all(4800 <= c <= 5200 for c in cuenta), cuenta


def test_la_misma_persona_siempre_recibe_la_misma_variante():
    for n in range(200):
        semilla = f"exp:51999{n:06d}"
        assert repartir(semilla, TEXTOS) == repartir(semilla, TEXTOS)


def test_devuelve_indice_y_texto_y_coincide_con_elegir_variante():
    for n in range(200):
        indice, texto = repartir(f"s{n}", TEXTOS)
        assert texto == TEXTOS[indice] == elegir_variante(TEXTOS, f"s{n}")


def test_con_textos_iguales_el_indice_sigue_siendo_estable():
    iguales = ["Igual", "Igual"]
    assert {repartir(f"s{n}", iguales)[0] for n in range(50)} == {0, 1}


@pytest.mark.parametrize("textos", [["uno"], ["a", "b", "c"], []])
def test_solo_se_reparte_entre_exactamente_dos(textos):
    with pytest.raises(ValueError):
        repartir("s", textos)


def test_la_clave_cambia_si_cambia_un_texto_o_el_lugar():
    base = clave_experimento("camp1", "flujo", "paso1", TEXTOS)
    assert base == clave_experimento("camp1", "flujo", "paso1", list(TEXTOS))
    assert len(base) == 16
    assert base != clave_experimento("camp1", "flujo", "paso1", [TEXTOS[0], TEXTOS[1] + "!"])
    assert base != clave_experimento("camp1", "flujo", "paso1", TEXTOS[::-1])
    assert base != clave_experimento("camp2", "flujo", "paso1", TEXTOS)
    assert base != clave_experimento("camp1", "flujo", "paso2", TEXTOS)
