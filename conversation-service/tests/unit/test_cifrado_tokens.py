"""Cifrado de los tokens de cada número (spec 025, R9)."""

import base64
import os

import pytest
from pydantic import SecretStr

from renaser_conversacion.infraestructura.cifrado import ErrorCifrado, cifrar, descifrar, token_de_cuenta
from renaser_conversacion.settings import Settings

CLAVE = base64.b64encode(os.urandom(32)).decode()


def test_ida_y_vuelta_con_nonce_distinto():
    a, b = cifrar(CLAVE, "EAAB-token-secreto"), cifrar(CLAVE, "EAAB-token-secreto")
    assert a != b and b"EAAB" not in a
    assert descifrar(CLAVE, a) == descifrar(CLAVE, b) == "EAAB-token-secreto"


def test_clave_erronea_no_descifra_ni_filtra_el_dato():
    cifrado = cifrar(CLAVE, "EAAB-token-secreto")
    otra = base64.b64encode(os.urandom(32)).decode()
    with pytest.raises(ErrorCifrado) as exc:
        descifrar(otra, cifrado)
    assert "EAAB" not in str(exc.value)


@pytest.mark.parametrize("clave", ["", "no-es-base64!", base64.b64encode(b"corta").decode()])
def test_la_clave_debe_ser_de_32_bytes(clave):
    with pytest.raises(ErrorCifrado):
        cifrar(clave, "x")


def test_dato_danado_o_corto():
    with pytest.raises(ErrorCifrado):
        descifrar(CLAVE, b"corto")
    cifrado = bytearray(cifrar(CLAVE, "token"))
    cifrado[-1] ^= 1
    with pytest.raises(ErrorCifrado):
        descifrar(CLAVE, bytes(cifrado))


def test_el_token_de_la_cuenta_es_el_propio_o_el_global():
    ajustes = Settings(_env_file=None, clave_tokens=SecretStr(CLAVE))
    propio = {"token_cifrado": cifrar(CLAVE, "token-propio")}
    assert token_de_cuenta(propio, ajustes) == "token-propio"
    assert token_de_cuenta({"token_cifrado": None}, ajustes) is None
    # Con el propio ilegible NO se cae al global (sería el de otro portafolio).
    roto = {"token_cifrado": cifrar(base64.b64encode(os.urandom(32)).decode(), "x")}
    with pytest.raises(ErrorCifrado):
        token_de_cuenta(roto, ajustes)


def test_la_clave_de_los_ajustes_se_valida():
    with pytest.raises(ValueError, match="CLAVE_TOKENS"):
        Settings(_env_file=None, clave_tokens=SecretStr("no-vale"))
