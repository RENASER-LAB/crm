"""La conversación sigue viva: las respuestas normales del bot terminan en una pregunta corta,
salvo en el handoff, la baja, un evento que ya pasó o cuando la persona se despide."""
import pytest

from event_agent.agents.chatbot import responses
from event_agent.schemas import Intencion
from tests.conftest import CONTEXTO_DEMO, invocar

pytestmark = pytest.mark.anyio


@pytest.fixture
def anyio_backend():
    return "asyncio"


def _ultima_linea(texto: str) -> str:
    return texto.strip().splitlines()[-1]


@pytest.mark.parametrize("mensaje", ["¿dónde es?", "¿a qué hora empieza?", "confirmo", "estuvo genial el taller"])
async def test_respuestas_normales_terminan_en_pregunta(grafo, mensaje):
    r = await invocar(grafo, mensaje)
    assert r["handoff"] is False
    assert _ultima_linea(r["respuesta"]).endswith("?")


async def test_horario_ofrece_la_ubicacion(grafo):
    r = await invocar(grafo, "¿a qué hora empieza?")
    assert _ultima_linea(r["respuesta"]) == "¿Te paso también la ubicación?"


async def test_handoff_no_lleva_pregunta(grafo):
    r = await invocar(grafo, "¿me recomiendas un restaurante?")
    assert r["handoff"] is True and r["respuesta"] == ""


async def test_la_baja_no_lleva_pregunta(grafo):
    r = await invocar(grafo, "quiero la baja")
    assert r["intencion"] == "SOLICITAR_BAJA"
    assert not r["respuesta"].rstrip().endswith("?")


async def test_quien_se_despide_no_recibe_otra_pregunta(grafo):
    r = await invocar(grafo, "gracias")
    assert r["handoff"] is False
    assert "?" not in r["respuesta"]
    assert r["respuesta"].startswith("¡De nada, María!")


async def test_evento_pasado_no_ofrece_ubicacion(grafo):
    ctx = {**CONTEXTO_DEMO, "dias": [{"id": "D1", "fecha": "2026-01-10", "inicio": "10:00", "fin": "12:00"}]}
    r = await invocar(grafo, "¿dónde es?", contexto=ctx)
    assert "¿Te paso" not in r["respuesta"]


@pytest.mark.parametrize("mensaje,cierra", [
    ("gracias", True), ("Muchas gracias!!", True), ("ok, chau", True), ("listo, nos vemos 👍", True),
    ("👍", True), ("¿dónde es?", False), ("gracias, ¿y a qué hora es?", False), ("estuvo genial", False),
    ("ok pero no puedo ir", False),
])
def test_es_cierre(mensaje, cierra):
    assert responses.es_cierre(mensaje) is cierra


def test_no_duplica_si_ya_pregunta():
    texto = "¿Qué días vendrás?"
    assert responses.con_seguimiento(texto, Intencion.CONSULTAR_HORARIO, "¿cuándo?") == texto
