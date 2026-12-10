"""Contratos de `POST /v1/difusion` (spec 046): origen conocido, evidencia y variables sin vacíos."""

import pytest
from pydantic import ValidationError

from renaser_conversacion.dominio.contratos import (
    ConsentimientoDifusion,
    ResultadoDifusion,
    SolicitudDifusion,
)
from renaser_conversacion.dominio.modelos import nuevo_id


def consentimiento(origen="IMPORTADO_ACEPTO", **cambios):
    base = {
        "origen": origen,
        "texto": "Aceptó recibir mensajes de RENASER",
        "version": "excel-v1",
        "aceptado_en": "2026-12-01T15:00:00Z",
        "evidencia": {"archivo": "lista.xlsx", "fila": "7"},
    }
    return base | cambios


def solicitud(**cambios):
    base = {
        "account_id": str(nuevo_id()),
        "interlocutor": "51999999001",
        "nombre": "Ana",
        "difusion_envio_id": str(nuevo_id()),
        "plantilla": {"name": "promo_taller", "language": "es", "variables": {"1": "Ana", "2": "sábado"}},
        "consentimiento": consentimiento(),
    }
    return base | cambios


@pytest.mark.parametrize("origen", ["IMPORTADO_ACEPTO", "INSCRITO_EVENTO"])
def test_acepta_los_origenes_conocidos(origen):
    assert ConsentimientoDifusion.model_validate(consentimiento(origen)).origen == origen


def test_rechaza_un_origen_desconocido():
    for origen in ("LANDING", "ESCRIBIO_AL_NUMERO", "OTRO"):
        with pytest.raises(ValidationError):
            ConsentimientoDifusion.model_validate(consentimiento(origen))


@pytest.mark.parametrize(
    "cambio",
    [
        {"texto": ""},
        {"texto": "x" * 601},
        {"version": ""},
        {"version": "v" * 41},
        {"evidencia": {}},
        {"evidencia": {"fila": 7}},
    ],
)
def test_el_consentimiento_exige_texto_version_y_evidencia(cambio):
    with pytest.raises(ValidationError):
        ConsentimientoDifusion.model_validate(consentimiento(**cambio))


def test_la_solicitud_valida_acepta_el_cuerpo_completo():
    assert SolicitudDifusion.model_validate(solicitud()).plantilla.name == "promo_taller"


def test_ninguna_variable_de_la_plantilla_puede_ser_vacia():
    for valor in ("", "   "):
        plantilla = {"name": "promo_taller", "language": "es", "variables": {"1": "Ana", "2": valor}}
        with pytest.raises(ValidationError):
            SolicitudDifusion.model_validate(solicitud(plantilla=plantilla))


@pytest.mark.parametrize(
    "cambio", [{"interlocutor": "+51999"}, {"interlocutor": "123"}, {"nombre": ""}, {"nombre": "n" * 121}]
)
def test_la_solicitud_valida_interlocutor_y_nombre(cambio):
    with pytest.raises(ValidationError):
        SolicitudDifusion.model_validate(solicitud(**cambio))


def test_la_solicitud_exige_ids_nuevos_y_no_admite_campos_de_mas():
    with pytest.raises(ValidationError):
        SolicitudDifusion.model_validate(solicitud(difusion_envio_id="3f2504e0-4f89-11d3-9a0c-0305e82c3301"))
    with pytest.raises(ValidationError):
        SolicitudDifusion.model_validate(solicitud(eventos=[]))


def test_el_resultado_solo_admite_plantilla_suprimido_o_rechazado():
    assert ResultadoDifusion(resultado="PLANTILLA").motivo is None
    with pytest.raises(ValidationError):
        ResultadoDifusion(resultado="MENSAJE")


def test_acepta_a_la_persona_sin_nombre_en_la_lista():
    # Spec 046, A-09: el respaldo («de nuevo») ya viaja en la variable; el nombre de la persona es opcional.
    sin_campo = {k: v for k, v in solicitud().items() if k != "nombre"}
    assert SolicitudDifusion.model_validate(sin_campo).nombre is None
    assert SolicitudDifusion.model_validate(solicitud(nombre=None)).nombre is None


@pytest.mark.parametrize("categoria", ["MARKETING", "UTILITY", "AUTHENTICATION", None])
def test_la_categoria_es_opcional_y_solo_admite_las_de_meta(categoria):
    assert SolicitudDifusion.model_validate(solicitud(categoria=categoria)).categoria == categoria
    assert SolicitudDifusion.model_validate(solicitud()).categoria is None
    with pytest.raises(ValidationError):
        SolicitudDifusion.model_validate(solicitud(categoria="UTILIDAD"))
