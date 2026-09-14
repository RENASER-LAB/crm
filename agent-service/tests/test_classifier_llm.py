"""ClasificadorLLM con un modelo falso que 'llama a la función' como lo haría DeepSeek."""
from typing import Any

import pytest
from langchain_core.language_models.fake_chat_models import GenericFakeChatModel
from langchain_core.messages import AIMessage

from event_agent.agents.chatbot.classifier import ClasificacionInvalida, ClasificadorLLM
from event_agent.schemas import Contexto, Intencion
from tests.conftest import CONTEXTO_DEMO

pytestmark = pytest.mark.anyio


@pytest.fixture
def anyio_backend():
    return "asyncio"


class ModeloConTools(GenericFakeChatModel):
    """GenericFakeChatModel no soporta bind_tools; aquí basta con ignorarlas."""

    def bind_tools(self, tools: Any, **kwargs: Any):
        return self


def _modelo(args: dict) -> ModeloConTools:
    tool_call = {"name": "Clasificacion", "args": args, "id": "call_1", "type": "tool_call"}
    return ModeloConTools(messages=iter([AIMessage(content="", tool_calls=[tool_call])]))


async def test_parsea_el_tool_call_del_modelo():
    modelo = _modelo({"intencion": "CANCELAR_ASISTENCIA", "confianza": 0.93, "dias_elegidos": [], "motivo": "no irá"})
    c = await ClasificadorLLM(modelo, timeout_s=2).clasificar("ya no voy", Contexto.model_validate(CONTEXTO_DEMO), [])
    assert c.intencion is Intencion.CANCELAR_ASISTENCIA and c.confianza == 0.93


async def test_salida_invalida_del_modelo_es_error_controlado():
    modelo = _modelo({"intencion": "OTROS", "confianza": 0.9})  # "OTROS" no existe en el enum
    with pytest.raises(ClasificacionInvalida):
        await ClasificadorLLM(modelo, timeout_s=2).clasificar("hola", Contexto.model_validate(CONTEXTO_DEMO), [])
