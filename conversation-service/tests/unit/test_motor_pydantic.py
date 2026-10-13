"""El camino del modelo real (agent.run → uso → tokens) con el doble de PydanticAI.

El modelo falso del servicio no pasa por aquí: el error `'RunUsage' object is not callable` sólo
apareció en la evaluación real con DeepSeek (2026-10-02).
"""

import asyncio

from pydantic_ai.models.test import TestModel

from renaser_conversacion.agentes.coordinador import MotorPydantic
from renaser_conversacion.settings import Settings


def test_proponer_con_uso_devuelve_propuesta_y_tokens():
    motor = MotorPydantic(
        TestModel(custom_output_args={"respuesta": "Hola", "datos": [], "fuentes": []}),
        Settings(_env_file=None, environment="test"),
    )
    propuesta, tokens = asyncio.run(
        motor.proponer_con_uso({"entradas": [{"texto": "hola"}], "publicaciones": []})
    )
    assert propuesta.respuesta == "Hola"
    assert isinstance(tokens, int) and tokens > 0
