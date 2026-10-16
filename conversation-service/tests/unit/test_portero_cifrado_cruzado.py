"""El formato de la credencial CRM <-> portero es el mismo en Java y en Python (spec 014, cierre A.7).

AES-GCM, nonce de 12 bytes, base64, sin AAD, clave `REDES_CLAVE_TRANSITO` en base64. El vector se repite
en `CifradoTransitoTest.java` (CRM): si un lado cambia el formato, la prueba del otro lado se rompe.
"""

import base64

import pytest

from renaser_conversacion.portero import cifrado

CLAVE = base64.b64encode(b"k" * 32).decode()
CLARO = "IGAA-token-de-prueba-ñ"
VECTOR_DEL_CRM = "AAECAwQFBgcICQoLI5q1bymk6R4m9X7uAeh4Ko2L2AWxpS11a0JpcXzIfmBJVC7Nwujs"


def test_el_portero_descifra_lo_que_cifra_el_crm():
    # El CRM (Java) lo produjo con el nonce 00..0b: así llega en el catálogo.
    assert cifrado.descifrar(CLAVE, cifrado.desde_base64(VECTOR_DEL_CRM)) == CLARO


def test_mismos_bytes_con_el_mismo_nonce():
    nonce = bytes(range(12))
    assert base64.b64encode(cifrado.cifrar(CLAVE, CLARO, nonce)).decode() == VECTOR_DEL_CRM


def test_sin_prefijo_y_con_forma_nonce_cifrado_etiqueta():
    crudo = cifrado.cifrar(CLAVE, CLARO)
    assert len(crudo) == 12 + len(CLARO.encode()) + 16
    assert b":" not in base64.b64encode(crudo)


def test_un_valor_con_prefijo_o_con_aad_no_es_de_este_formato():
    with pytest.raises(cifrado.ErrorCifrado):
        cifrado.desde_base64("v1:" + VECTOR_DEL_CRM)
