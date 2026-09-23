"""Las respuestas a acciones acusan recibo sin prometer el resultado.

El agente solo PROPONE la acción y P2 puede rechazarla. Un texto como "te
reenviamos tu QR" deja esperando a quien no tiene entrada que reenviar.
"""
from __future__ import annotations

import pytest

from event_agent.agents.chatbot import responses
from event_agent.schemas import Contexto
from tests.conftest import CONTEXTO_DEMO

CTX = Contexto.model_validate(CONTEXTO_DEMO)

PROMESAS = ("te reenviamos", "procesamos", "registramos", "quedó", "listo")


@pytest.mark.parametrize(
    "respuesta",
    [
        responses.confirmar(CTX),
        responses.cancelar(CTX),
        responses.reenviar_qr(CTX),
        responses.dias_elegidos(CTX, ["D1"]),
    ],
)
def test_las_acciones_acusan_recibo_sin_prometer_el_resultado(respuesta):
    assert not any(p in respuesta.lower() for p in PROMESAS)


def test_el_reenvio_de_la_entrada_dice_su_condicion():
    assert "Si tu inscripción" in responses.reenviar_qr(CTX)


def test_la_baja_da_la_via_inmediata():
    assert "responde solo con la palabra BAJA" in responses.baja(CTX)


@pytest.mark.parametrize("respuesta", [
    responses.confirmar(CTX), responses.cancelar(CTX), responses.reenviar_qr(CTX),
    responses.baja(CTX), responses.dias_elegidos(CTX, ["D1"]), responses.gracias_feedback(CTX),
])
def test_cada_signo_que_abre_se_cierra(respuesta):
    assert respuesta.count("¡") == respuesta.count("!")
    assert respuesta.count("¿") == respuesta.count("?")
