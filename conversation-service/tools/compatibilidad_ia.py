"""Prueba local reproducible de PydanticAI: sin red, claves ni consumo de proveedor."""

import asyncio
import importlib.metadata
import json

from pydantic import BaseModel, Field
from pydantic_ai import Agent
from pydantic_ai.exceptions import UsageLimitExceeded
from pydantic_ai.models.function import FunctionModel
from pydantic_ai.models.test import TestModel
from pydantic_ai.usage import UsageLimits


class Salida(BaseModel):
    respuesta: str = Field(min_length=1)
    derivar: bool = False


async def ejecutar():
    agente = Agent(TestModel(custom_output_args={"respuesta": "Respuesta de prueba"}), output_type=Salida)
    resultado = await agente.run("Consulta ficticia", usage_limits=UsageLimits(request_limit=1))
    assert resultado.output.respuesta == "Respuesta de prueba"
    try:
        await agente.run("No debe ejecutarse", usage_limits=UsageLimits(request_limit=0))
    except UsageLimitExceeded:
        limite = True
    else:
        raise AssertionError("No respetó el límite de llamadas")

    async def lento(messages, info):
        await asyncio.sleep(1)
        raise AssertionError("El timeout debió cancelar la ejecución")

    try:
        async with asyncio.timeout(0.01):
            await Agent(FunctionModel(lento), output_type=Salida).run("Timeout")
    except TimeoutError:
        timeout = True
    else:
        raise AssertionError("No respetó timeout")
    return {
        "python": "3.12",
        "versions": {
            k: importlib.metadata.version(k) for k in ("pydantic-ai-slim", "fastapi", "pydantic", "psycopg")
        },
        "structured_output": True,
        "request_limit": limite,
        "timeout": timeout,
        "provider": "TestModel / FunctionModel (dobles locales)",
        "real_model_evaluated": False,
    }


if __name__ == "__main__":
    print(json.dumps(asyncio.run(ejecutar()), ensure_ascii=False, indent=2))
