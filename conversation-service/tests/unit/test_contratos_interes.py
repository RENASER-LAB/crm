"""El consentimiento de `POST /v1/interes` acepta solo los orígenes conocidos (spec 034)."""

import pytest
from pydantic import ValidationError

from renaser_conversacion.dominio.contratos import ConsentimientoInteres


def consentimiento(origen):
    return {"version": "v1", "texto": "Texto", "aceptado_en": "2026-11-20T15:00:00Z", "origen": origen}


@pytest.mark.parametrize("origen", ["LANDING", "ESCRIBIO_AL_NUMERO"])
def test_acepta_los_origenes_conocidos(origen):
    assert ConsentimientoInteres.model_validate(consentimiento(origen)).origen == origen


def test_rechaza_otro_origen_y_exige_texto_version_y_fecha():
    with pytest.raises(ValidationError):
        ConsentimientoInteres.model_validate(consentimiento("OTRO"))
    for campo in ("version", "texto", "aceptado_en"):
        incompleto = consentimiento("ESCRIBIO_AL_NUMERO")
        del incompleto[campo]
        with pytest.raises(ValidationError):
            ConsentimientoInteres.model_validate(incompleto)
