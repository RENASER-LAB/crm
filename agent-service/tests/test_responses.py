"""Las respuestas a acciones no prometen lo que el agente no hace.

El agente solo PROPONE la acción; hoy Spring la audita sin ejecutarla. Un texto
como "te reenviamos tu QR" deja a la persona esperando algo que nunca llega.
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
def test_las_acciones_pasan_al_equipo_sin_prometer_el_resultado(respuesta):
    assert "Le pasamos al equipo" in respuesta
    assert not any(p in respuesta.lower() for p in PROMESAS)


def test_la_baja_da_la_via_inmediata_y_no_la_deja_al_equipo():
    respuesta = responses.baja(CTX)
    assert "BAJA" in respuesta
    assert "equipo" not in respuesta
