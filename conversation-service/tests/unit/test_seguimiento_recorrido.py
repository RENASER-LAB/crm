"""Spec 036 (R5–R9): las reglas puras del seguimiento a quien no responde."""

import pytest
from pydantic import ValidationError

from renaser_conversacion.dominio.contratos import DefinicionRecorrido, PasoSeguimiento, SeguimientoRecorrido
from renaser_conversacion.dominio.experimento import elegir_variante
from renaser_conversacion.dominio.seguimiento_recorrido import (
    poner_nombre,
    primer_nombre,
    seguimiento_de,
)

TEXTO = {"tras_minutos": 15, "tipo": "TEXTO", "variantes": ["a"]}
PLANTILLA = {"tras_minutos": 2880, "tipo": "PLANTILLA", "plantilla": "invitacion_evento"}


def test_la_variante_es_estable_por_persona_y_reparte_entre_personas():
    variantes = ["uno", "dos", "tres"]
    assert elegir_variante(variantes, "s:51999") == elegir_variante(variantes, "s:51999")
    elegidas = {elegir_variante(variantes, f"s:5199900{n}") for n in range(40)}
    assert elegidas == set(variantes)


def test_el_nombre_se_llena_y_sin_nombre_se_quita_con_su_coma():
    assert primer_nombre("Rosa María Pérez") == "Rosa"
    assert primer_nombre(None) == ""
    assert poner_nombre("{nombre}, ¿te llegaron bien los detalles?", "Rosa") == (
        "Rosa, ¿te llegaron bien los detalles?"
    )
    assert poner_nombre("{nombre}, ¿te llegaron bien los detalles?", "") == "¿Te llegaron bien los detalles?"


def test_el_contrato_exige_tiempos_crecientes_y_pasos_coherentes():
    ok = SeguimientoRecorrido.model_validate({"activo": True, "pasos": [TEXTO, PLANTILLA]})
    assert [p.tras_minutos for p in ok.pasos] == [15, 2880]
    for mal in (
        {"tras_minutos": 14, "tipo": "TEXTO", "variantes": ["a"]},  # antes de 15 min
        {"tras_minutos": 10081, "tipo": "TEXTO", "variantes": ["a"]},  # después de 7 días
        {"tras_minutos": 15, "tipo": "TEXTO", "variantes": []},  # sin variantes
        {"tras_minutos": 15, "tipo": "TEXTO", "variantes": ["a"] * 4},  # más de 3
        {"tras_minutos": 15, "tipo": "PLANTILLA"},  # sin plantilla
        {"tras_minutos": 15, "tipo": "PLANTILLA", "plantilla": "x", "variantes": ["a"]},
    ):
        with pytest.raises(ValidationError):
            PasoSeguimiento.model_validate(mal)
    with pytest.raises(ValidationError):
        SeguimientoRecorrido.model_validate({"pasos": [PLANTILLA, TEXTO]})  # no crecen
    with pytest.raises(ValidationError):
        SeguimientoRecorrido.model_validate({"pasos": [{**TEXTO, "tras_minutos": 15 + n} for n in range(6)]})


def test_apagado_o_ausente_no_programa_nada():
    assert seguimiento_de(None) is None
    assert seguimiento_de({}) is None
    assert seguimiento_de({"seguimiento": {"activo": False, "pasos": [TEXTO]}}) is None
    assert seguimiento_de({"seguimiento": {"activo": True, "pasos": []}}) is None
    assert seguimiento_de({"seguimiento": {"activo": True, "pasos": [{"tipo": "TEXTO"}]}}) is None
    assert seguimiento_de({"seguimiento": {"activo": True, "pasos": [TEXTO]}}) is not None


def test_la_definicion_acepta_el_seguimiento_y_sigue_valiendo_sin_el():
    from recorridos_util import gratuita

    sin = DefinicionRecorrido.model_validate(gratuita())
    assert sin.seguimiento is None
    con = DefinicionRecorrido.model_validate(
        gratuita() | {"seguimiento": {"activo": True, "pasos": [TEXTO, PLANTILLA]}}
    )
    assert con.seguimiento.activo and len(con.seguimiento.pasos) == 2
