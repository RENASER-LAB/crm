"""La API: salud, contrato HTTP y que las rutas del bot de Spring ya no existen.

`/agent/invoke` (grafo chatbot) y `/agent/responder-con-contexto` eran del bot de Spring y se
quitaron con él (docs/limpieza-bot-antiguo.md): las conversaciones las atiende conversation-service.
"""
import pytest
from httpx import ASGITransport, AsyncClient

from event_agent.api.app import create_app
from event_agent.settings import Settings

pytestmark = pytest.mark.anyio


@pytest.fixture
def anyio_backend():
    return "asyncio"


def _app():
    # Sin clave: cada grafo se arma «apagado», como en un arranque sin modelo.
    return create_app(Settings(DEEPSEEK_API_KEY=None, AGENT_VAULT_PATH="../vault"))


async def _pedir(app, metodo: str, ruta: str, body=None):
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://t") as c:
            return await c.request(metodo, ruta, json=body)


async def test_health():
    r = await _pedir(_app(), "GET", "/health")
    body = r.json()
    assert r.status_code == 200 and body["status"] == "ok"
    assert body["modelo_disponible"] == "falta DEEPSEEK_API_KEY"
    assert "memoria" not in body  # la memoria por hilo era del chatbot


@pytest.mark.parametrize("ruta", ["/agent/invoke", "/agent/responder-con-contexto"])
async def test_las_rutas_del_bot_de_spring_ya_no_existen(ruta):
    r = await _pedir(_app(), "POST", ruta, {"thread_id": "x", "mensaje": "hola", "contexto": {}})
    assert r.status_code == 404


async def test_request_invalido_es_422():
    r = await _pedir(_app(), "POST", "/agent/redactar-mensaje", {"tipo": "RECORDATORIO"})
    assert r.status_code == 422
