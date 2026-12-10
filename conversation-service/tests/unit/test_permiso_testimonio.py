"""G7 (spec 044, FR-29): reconocer el permiso con una tabla cerrada de frases; ante la duda, se repregunta."""

import pytest

from renaser_conversacion.dominio.permiso_testimonio import (
    ANONIMO,
    CON_NOMBRE,
    DUDOSO,
    ID_ANONIMO,
    ID_CON_NOMBRE,
    ID_SIN_PERMISO,
    SIN_PERMISO,
    reconocer,
)


@pytest.mark.parametrize(
    "texto",
    [
        "sí, con mi nombre",
        "Si con mi nombre",
        "SÍ, CON MI NOMBRE!!",
        "claro, con mi nombre",
        "sí, pueden usar mi nombre",
        "con mi nombre está bien",
        "si autorizo, con mi nombre y todo",
    ],
)
def test_con_nombre(texto):
    assert reconocer(texto) == CON_NOMBRE


@pytest.mark.parametrize(
    "texto",
    [
        "anónimo",
        "Anonimo por favor",
        "sí, pero anónimo",
        "sin nombre",
        "sí, sin mi nombre",
        "no pongan mi nombre",
        "que no salga mi nombre",
    ],
)
def test_anonimo(texto):
    assert reconocer(texto) == ANONIMO


@pytest.mark.parametrize(
    "texto",
    ["no", "No.", "mejor no", "no, gracias", "prefiero que no", "no quiero", "no autorizo", "NO GRACIAS"],
)
def test_sin_permiso(texto):
    assert reconocer(texto) == SIN_PERMISO


@pytest.mark.parametrize(
    "texto",
    [
        "sí",
        "Si",
        "ok",
        "claro",
        "dale",
        "listo",
        "puede ser",
        "no sé",
        "sí con mi nombre pero sin la foto",
        "¿para qué lo van a usar?",
        "",
        "   ",
        "cuéntame primero dónde lo van a publicar y si me van a pagar por eso "
        "porque no lo tengo claro todavía",
    ],
)
def test_dudoso(texto):
    assert reconocer(texto) == DUDOSO


def test_el_boton_gana_al_texto():
    assert reconocer("no", boton=ID_CON_NOMBRE) == CON_NOMBRE
    assert reconocer("sí, con mi nombre", boton=ID_ANONIMO) == ANONIMO
    assert reconocer("sí", boton=ID_SIN_PERMISO) == SIN_PERMISO


def test_un_boton_desconocido_no_cuenta_y_se_lee_el_texto():
    assert reconocer("anónimo", boton="otra_cosa:1") == ANONIMO


def test_nunca_otorga_permiso_por_un_texto_que_no_lo_dice():
    for texto in ("gracias", "hola", "buenas tardes", "me gustó la clase", "ok gracias", "sí gracias"):
        assert reconocer(texto) == DUDOSO
