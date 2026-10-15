from datetime import UTC, datetime, timedelta
from urllib.parse import parse_qs, urlparse

import pytest

from renaser_conversacion.dominio.campanas import codigo_en
from renaser_conversacion.portero.dominio import vinculo

AHORA = datetime(2026, 10, 15, 12, tzinfo=UTC)


def test_token_tiene_ocho_caracteres_del_alfabeto_y_no_se_repite():
    tokens = {vinculo.generar() for _ in range(200)}
    assert len(tokens) == 200
    assert all(len(t) == 8 and set(t) <= set(vinculo.ALFABETO) for t in tokens)
    assert all(vinculo.token_en(f"hola (r:{t})") == t for t in tokens)


def test_se_reconoce_el_codigo_en_el_primer_mensaje():
    assert vinculo.token_en("Hola (c:abcd2345) (R:ABCD2345)") == "abcd2345"
    assert vinculo.token_en("(r:abc)") is None
    assert vinculo.token_en("(r:abcdefghi)") is None
    assert vinculo.token_en("(r:abcdefgo)") is None  # la «o» no está en el alfabeto
    assert vinculo.token_en(None) is None
    assert vinculo.token_en("(c:abcd2345)") is None  # el de campaña no es de vínculo


def test_hash_no_depende_de_mayusculas_ni_espacios():
    assert vinculo.hash_token("ABCD2345 ") == vinculo.hash_token("abcd2345")
    assert len(vinculo.hash_token("x")) == 64


def test_vigencia_de_siete_dias_y_un_solo_uso():
    exp = vinculo.expira(AHORA)
    assert exp == AHORA + timedelta(days=7)
    assert vinculo.vigente(exp, None, AHORA + timedelta(days=6))
    assert not vinculo.vigente(exp, None, exp)
    assert not vinculo.vigente(exp, AHORA, AHORA)


def test_enlace_lleva_ambos_codigos_y_el_otro_parser_ignora_el_de_vinculo():
    url = vinculo.enlace_whatsapp("+51 999 111 222", "ABCD2345", campana_codigo="WXYZ2345")
    p = urlparse(url)
    assert p.netloc == "wa.me" and p.path == "/51999111222"
    texto = parse_qs(p.query)["text"][0]
    assert vinculo.token_en(texto) == "abcd2345" and codigo_en(texto) == "wxyz2345"
    assert vinculo.sin_token(texto) == "Hola (c:wxyz2345)"
    with pytest.raises(ValueError):
        vinculo.enlace_whatsapp("sin numero", "abcd2345")
