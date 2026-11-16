"""Marcar un número como YCloud: alta idempotente, sin tocar a los números de Meta."""

import pytest

from renaser_conversacion.dominio.modelos import ErrorDominio
from renaser_conversacion.dominio.numeros import dar_de_alta_ycloud


def test_alta_nueva_y_repetida(almacen, cuenta):
    uno = dar_de_alta_ycloud(almacen, cuenta["ambito"], "+51 969 485 100", "Kelin Merma")
    assert (uno["cuenta_externa"], uno["via"], uno["estado"], uno["fase"]) == (
        "51969485100",
        "ycloud",
        "ACTIVO",
        "NUEVO",
    )
    otro = dar_de_alta_ycloud(almacen, cuenta["ambito"], "51969485100")
    assert otro["id"] == uno["id"]
    with almacen.conexion() as conn:
        vias = {f["cuenta_externa"]: f["via"] for f in conn.execute("SELECT * FROM cuenta_canal").fetchall()}
    assert vias == {"111": "meta", "51969485100": "ycloud"}


def test_cuenta_existente_pasa_a_ycloud_y_la_de_otro_ambito_no(almacen, cuenta):
    existente = almacen.crear_cuenta(cuenta["ambito"], "51969485100", "NUEVO")
    assert dar_de_alta_ycloud(almacen, cuenta["ambito"], "51969485100")["id"] == existente["id"]
    with pytest.raises(ErrorDominio) as exc:
        dar_de_alta_ycloud(almacen, "otro-ambito", "51969485100")
    assert exc.value.code == "numero_de_otro_ambito"


def test_numero_invalido(almacen, cuenta):
    with pytest.raises(ErrorDominio):
        dar_de_alta_ycloud(almacen, cuenta["ambito"], "123")
