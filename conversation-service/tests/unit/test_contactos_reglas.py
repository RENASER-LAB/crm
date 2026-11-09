"""Forma del renglón de contactos: regla pura, sin base (spec 027, frente C)."""

from datetime import UTC, datetime

from renaser_conversacion.dominio.contactos import _item

VEZ = datetime(2026, 11, 1, 12, 0, tzinfo=UTC)


def _fila(**cambios):
    base = {
        "interlocutor": "51999000111",
        "nombre_perfil": "Ana",
        "nombre_chat": "Ana Ruiz",
        "ultima_vez": VEZ,
    }
    return base | cambios


def test_el_telefono_sale_en_e164():
    assert _item(_fila())["telefono"] == "+51999000111"


def test_el_nombre_del_chat_se_acota_a_120_caracteres():
    assert _item(_fila(nombre_chat="x" * 300))["nombre_chat"] == "x" * 120


def test_el_nombre_del_chat_vacio_sale_nulo():
    assert _item(_fila(nombre_chat=""))["nombre_chat"] is None
    assert _item(_fila(nombre_chat=None))["nombre_chat"] is None
