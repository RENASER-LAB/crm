"""G2 (spec 044, FR-08): reconocer el botón «Publicado» o la palabra, sin adivinar la publicación."""

from uuid import uuid4

import pytest

from renaser_conversacion.dominio.boton_publicado import (
    GRACIAS,
    MARCAR,
    VER,
    Orden,
    agradecimiento,
    reconocer,
)
from renaser_conversacion.dominio.variantes import variantes_validas

PUB = str(uuid4())


def test_el_boton_ok_marca_la_publicacion_que_trae():
    assert reconocer(boton=f"gpub:ok:{PUB}", texto="Publicado") == Orden(MARCAR, PUB)


def test_el_boton_ver_pide_el_mensaje_listo():
    assert reconocer(boton=f"gpub:ver:{PUB}", texto="Ver mensaje") == Orden(VER, PUB)


@pytest.mark.parametrize(
    "texto", ["publicado", "Listo", "LISTO!", "ya lo publiqué", "ya publiqué", "hecho", "Publicada."]
)
def test_la_palabra_marca_solo_como_respuesta_al_aviso(texto):
    assert reconocer(boton=None, texto=texto, pedido_ref=PUB) == Orden(MARCAR, PUB)
    assert reconocer(boton=None, texto=texto, pedido_ref=None) is None  # sin aviso abierto no es de esto


@pytest.mark.parametrize(
    "texto",
    ["listo para empezar", "no publiqué todavía", "¿listo?", "gracias", "", "publicado en otro grupo"],
)
def test_un_mensaje_comun_del_equipo_no_marca_nada(texto):
    assert reconocer(boton=None, texto=texto, pedido_ref=PUB) is None


@pytest.mark.parametrize(
    "boton", ["gpub:ok:", "gpub:ok:no-es-un-id", "gpub:otro:" + PUB, "leccion:ver", "grupo:ciudad:1"]
)
def test_un_boton_mal_formado_o_de_otra_cosa_se_ignora(boton):
    assert reconocer(boton=boton, texto="listo", pedido_ref=None) is None


def test_el_boton_gana_a_la_palabra_y_al_aviso_abierto():
    otra = str(uuid4())
    assert reconocer(boton=f"gpub:ok:{PUB}", texto="no", pedido_ref=otra) == Orden(MARCAR, PUB)


def test_el_agradecimiento_tiene_de_2_a_3_redacciones_y_una_por_persona():
    assert 2 <= len(GRACIAS) <= 3 and variantes_validas(list(GRACIAS))
    assert agradecimiento("Rosa", "51999111001") == agradecimiento("Rosa", "51999111001")
    assert {agradecimiento("Rosa", f"519991110{i:02d}") for i in range(40)} == {
        g.format(nombre="Rosa") for g in GRACIAS
    }
