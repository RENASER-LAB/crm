"""G6 (spec 044, D-07): lo que va entre « » tiene que ser, palabra por palabra, lo que la persona dijo."""

import random

import pytest

from renaser_conversacion.dominio.cita_verificada import MAXIMO_PALABRAS, verificar_cita

RESUMEN = (
    "La clase me ayudó a ordenar mis ventas y por primera vez entiendo cuánto gano. "
    "Mi mayor aprendizaje fue ponerle precio a mi tiempo."
)


def test_una_cita_que_es_parte_del_resumen_pasa():
    assert verificar_cita("Qué bonito: «me ayudó a ordenar mis ventas». Gracias.", RESUMEN)


def test_mayusculas_tildes_y_signos_no_importan():
    assert verificar_cita("«ME AYUDO A ORDENAR MIS VENTAS»", RESUMEN)
    assert verificar_cita("«cuanto gano»", RESUMEN)


def test_una_palabra_que_no_esta_hace_fallar_la_cita():
    assert not verificar_cita("«me ayudó a ordenar mis finanzas»", RESUMEN)
    assert not verificar_cita("Dijiste «me cambió la vida».", RESUMEN)


def test_basta_una_cita_mala_entre_varias():
    assert not verificar_cita("«mis ventas» y también «mi negocio crecerá»", RESUMEN)


def test_una_cita_de_mas_de_15_palabras_falla_aunque_sea_del_resumen():
    larga = " ".join(RESUMEN.split()[: MAXIMO_PALABRAS + 1])
    assert MAXIMO_PALABRAS == 15
    assert not verificar_cita(f"«{larga}»", RESUMEN)
    assert verificar_cita(f"«{' '.join(RESUMEN.split()[:MAXIMO_PALABRAS])}»", RESUMEN)


def test_sin_comillas_angulares_pasa():
    assert verificar_cita("Gracias por contarme cómo te fue.", RESUMEN)
    assert verificar_cita("", RESUMEN)


def test_una_comilla_sin_cerrar_falla():
    assert not verificar_cita("«me ayudó a ordenar", RESUMEN)


def test_una_cita_vacia_falla():
    assert not verificar_cita("«  »", RESUMEN)


@pytest.mark.parametrize("semilla", range(20))
def test_propiedad_todo_trozo_del_resumen_pasa_y_con_una_palabra_ajena_falla(semilla):
    azar = random.Random(semilla)
    palabras = RESUMEN.split()
    largo = azar.randint(1, MAXIMO_PALABRAS)
    inicio = azar.randint(0, len(palabras) - largo)
    trozo = palabras[inicio : inicio + largo]
    assert verificar_cita(f"Mira: «{' '.join(trozo)}».", RESUMEN)
    trozo.insert(azar.randint(0, len(trozo)), "inventadísimo")
    assert not verificar_cita(f"Mira: «{' '.join(trozo)}».", RESUMEN)
