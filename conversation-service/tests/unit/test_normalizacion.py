import unicodedata

import pytest

from renaser_conversacion.portero.dominio.normalizacion import coincide, coincidencia, normalizar

CAT = ["catálogo"]


@pytest.mark.parametrize(
    ("texto", "esperado"),
    [
        ("CATÁLOGO", True),
        ("catalogo", True),
        ("Catálogo 🙏", True),
        ("¡¡catalogo!! 🙏🙏", True),
        ("  quiero   el   CATALOGO  por favor ", True),
        ("catalogos", False),  # palabra exacta: no es la misma palabra
        ("el catalogo-nuevo", True),  # el guion separa palabras
        ("catálogo", True),
        ("cata logo", False),
        ("", False),
        ("🙏🙏", False),
    ],
)
def test_tabla_fr013_palabra_exacta(texto, esperado):
    assert coincide(texto, CAT) is esperado


def test_exclusion_no_quiero_catalogo():
    r = coincidencia("no quiero catálogo", CAT, excluir=["no quiero"])
    assert not r.coincide and r.palabra == "catálogo" and r.excluida_por == "no quiero"
    assert coincide("quiero catálogo", CAT, excluir=["no quiero"])


def test_modo_contiene_acepta_plural_y_parte_de_palabra():
    assert coincide("catalogos", CAT, "CONTIENE")
    assert coincide("mi catalogo.", CAT, "CONTIENE")
    assert not coincide("catal", CAT, "CONTIENE")


def test_modo_frase_exige_orden_y_cercania():
    assert coincide("Quiero MÁS información hoy", ["más información"], "FRASE")
    assert not coincide("información más", ["más información"], "FRASE")
    assert coincide("más y más información", ["más información"], "FRASE")
    assert not coincide("más de la información", ["más información"], "FRASE")


def test_palabra_exacta_con_varias_palabras_acepta_cualquier_orden():
    assert coincide("información más", ["más información"], "PALABRA_EXACTA")


def test_varias_palabras_es_cualquiera_y_devuelve_la_primera():
    r = coincidencia("quiero precio y catalogo", ["inscripcion", "catálogo", "precio"])
    assert r.coincide and r.palabra == "catálogo"


@pytest.mark.parametrize(
    ("texto", "palabra", "esperado"),
    [
        ("1OO", "100", True),  # O por cero en palabra numérica
        ("100", "1OO", True),
        ("quiero 2O25", "2025", True),
        ("no", "n0", False),  # sin dígitos propios no se pliega
        ("o", "0", False),  # «o» suelto no tiene dígitos: no es numérico
    ],
)
def test_o_por_cero_solo_en_numericas(texto, palabra, esperado):
    assert coincide(texto, [palabra]) is esperado


def test_ene_y_tildes_latinas_se_pliegan_pero_otros_alfabetos_no():
    assert normalizar("Año ÑANDÚ") == "ano nandu"
    assert normalizar("Привет, МИР") == "привет мир"  # el cirílico conserva sus letras
    assert coincide("ПРИВЕТ", ["привет"])
    assert not coincide("привет", ["privet"])


def test_nfd_y_nfc_son_lo_mismo():
    nfd = unicodedata.normalize("NFD", "Catálogo")
    nfc = unicodedata.normalize("NFC", "Catálogo")
    assert nfd != nfc
    assert coincide(nfd, CAT) and coincide(nfc, CAT)
    assert normalizar(nfd) == normalizar(nfc) == "catalogo"


def test_emoji_compuesto_no_deja_basura():
    assert normalizar("catálogo 👩🏽‍💻 ❤️") == "catalogo"


def test_sin_palabras_o_modo_invalido():
    assert not coincide("catalogo", [])
    assert not coincide("catalogo", ["🙏"])
    with pytest.raises(ValueError):
        coincide("catalogo", CAT, "REGEX")
