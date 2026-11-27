"""G9 (spec 044, FR-36 a FR-38): de 1 a 3 redacciones por mensaje; la misma persona recibe siempre la misma."""

import pytest

from renaser_conversacion.dominio.variantes import (
    MAXIMO_VARIANTES,
    indice_de_variante,
    marcadores,
    redactar,
    variantes_validas,
)

# Vectores fijos: el CRM (shared/Variantes.java) debe repetirlos tal cual (prueba de paridad).
VECTORES_3 = {
    "persona-1": 1,
    "persona-2": 2,
    "51999999001": 0,
    "lead:abc|saludo": 2,
    "a": 1,
    "": 1,
    "ñandú": 1,
}


@pytest.mark.parametrize(("semilla", "esperado"), VECTORES_3.items())
def test_vectores_fijos_para_la_paridad_con_el_crm(semilla, esperado):
    assert indice_de_variante(3, semilla) == esperado


def test_la_misma_semilla_da_siempre_la_misma_variante():
    textos = ["uno", "dos", "tres"]
    assert {redactar(textos, "persona-9") for _ in range(50)} == {redactar(textos, "persona-9")}


def test_tres_mil_semillas_reparten_entre_30_y_37_por_ciento():
    conteo = [0, 0, 0]
    for i in range(3000):
        conteo[indice_de_variante(3, f"persona-{i}")] += 1
    assert all(900 <= c <= 1110 for c in conteo), conteo


def test_una_sola_redaccion_no_reparte_nada():
    assert indice_de_variante(1, "x") == 0
    assert redactar(["única"], "x") == "única"


def test_redactar_rellena_los_hechos_igual_en_todas_las_variantes():
    textos = ["Hola {nombre}, el {dia} a las {hora}.", "{nombre}, te esperamos el {dia} a las {hora}."]
    hechos = {"nombre": "Rosa", "dia": "sábado", "hora": "7 p. m."}
    for semilla in ("a", "b", "c", "d", "e", "f"):
        salida = redactar(textos, semilla, **hechos)
        assert all(v in salida for v in hechos.values())


def test_los_marcadores_se_leen_del_texto():
    assert marcadores("Hola {nombre}, {dia} {nombre}") == {"nombre", "dia"}


def test_variantes_con_hechos_distintos_no_son_validas():
    assert variantes_validas(["Hola {nombre} {dia}", "Buenas {nombre} {dia}"])
    assert not variantes_validas(["Hola {nombre} {dia}", "Buenas {nombre}"])


def test_de_una_a_tres_redacciones_y_ninguna_vacia():
    assert not variantes_validas([])
    assert not variantes_validas(["a", "b", "c", "d"])
    assert not variantes_validas(["a", " "])
    assert MAXIMO_VARIANTES == 3
