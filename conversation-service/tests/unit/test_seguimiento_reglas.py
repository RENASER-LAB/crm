"""Reglas puras del seguimiento: no tocan la base (spec 027, frente C)."""

import pytest

from renaser_conversacion.dominio import seguimiento
from renaser_conversacion.dominio.modelos import ErrorDominio


@pytest.mark.parametrize("clave", ["", "x" * 257])
def test_clave_de_idempotencia_vacia_o_larga_se_rechaza(clave):
    with pytest.raises(ErrorDominio) as error:
        seguimiento._clave(clave)
    assert error.value.code == "clave_invalida"
    assert error.value.status == 422


def test_clave_de_idempotencia_valida_pasa():
    seguimiento._clave("x" * 256)


def test_solo_los_abiertos_tienen_transiciones_y_todos_pueden_cancelarse():
    assert set(seguimiento.TRANSICIONES) == set(seguimiento.ABIERTOS)
    for destinos in seguimiento.TRANSICIONES.values():
        assert "CANCELADA" in destinos


def test_resolver_exige_pasar_antes_por_asignada():
    assert "RESUELTA" in seguimiento.TRANSICIONES["ASIGNADA"]
    assert "RESUELTA" not in seguimiento.TRANSICIONES["PENDIENTE"]
