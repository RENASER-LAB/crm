"""La API con grafos de doble: contrato HTTP, presupuesto y 'nunca un 500'."""
import asyncio

import pytest
from httpx import ASGITransport, AsyncClient
from langgraph.checkpoint.memory import InMemorySaver

from event_agent.agents.chatbot import ChatbotDeps, build_chatbot_graph
from event_agent.api.app import create_app
from event_agent.settings import Settings
from tests.conftest import CONTEXTO_DEMO, ClasificadorFalso, VaultEnMemoria, HOY

pytestmark = pytest.mark.anyio


@pytest.fixture
def anyio_backend():
    return "asyncio"


class ClasificadorLento(ClasificadorFalso):
    async def clasificar(self, *a, **k):
        await asyncio.sleep(5)
        return await super().clasificar(*a, **k)


def _app(clasificador, budget=4.5):
    settings = Settings(AGENT_DATABASE_URL=None, AGENT_BUDGET_S=budget, AGENT_VAULT_PATH="../vault")
    grafo = build_chatbot_graph(ChatbotDeps(clasificador, VaultEnMemoria(), hoy=lambda: HOY),
                                checkpointer=InMemorySaver())
    return create_app(settings, chatbot=grafo)


async def _post(app, body):
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://t") as c:
            return await c.post("/agent/invoke", json=body)


REQ = {"thread_id": "evento-E1-asistente-A1", "mensaje": "¿dónde es?", "contexto": CONTEXTO_DEMO}


async def test_invoke_responde_el_contrato():
    r = await _post(_app(ClasificadorFalso()), REQ)
    assert r.status_code == 200
    body = r.json()
    assert set(body) == {"intencion", "respuesta", "acciones", "handoff", "confianza"}
    assert body["intencion"] == "CONSULTAR_UBICACION" and "Sala de reuniones" in body["respuesta"]


async def test_invoke_respeta_el_presupuesto():
    r = await _post(_app(ClasificadorLento(), budget=0.3), REQ)
    assert r.status_code == 200
    assert r.json() == {"intencion": "FUERA_DE_ALCANCE", "respuesta": "", "acciones": [], "handoff": True, "confianza": 0.0}


async def test_request_invalido_es_422():
    r = await _post(_app(ClasificadorFalso()), {"thread_id": "x", "mensaje": "hola"})
    assert r.status_code == 422


async def test_health():
    app = _app(ClasificadorFalso())
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://t") as c:
            r = await c.get("/health")
    assert r.status_code == 200 and r.json()["status"] == "ok" and r.json()["memoria"] == "memoria"
