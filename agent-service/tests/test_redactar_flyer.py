"""/agent/redactar-flyer (specs/003, T021–T023). Todo con un modelo falso: sin red, sin clave, sin
gastar créditos."""
import asyncio
from pathlib import Path

import pytest
import yaml
from httpx import ASGITransport, AsyncClient
from langchain_core.messages import AIMessage, HumanMessage

from event_agent.agents.redactar_flyer import RedactarFlyerDeps, build_redactar_flyer_graph
from event_agent.agents.redactar_flyer.modelo import FlyerModelo
from event_agent.agents.redactar_flyer.redactor import (
    RedactorFlyerApagado,
    SalidaSinEstructura,
    Tokens,
    tokens_de,
)
from event_agent.api.app import create_app
from event_agent.schemas import RedactarFlyerRequest, RedactarFlyerResult
from event_agent.settings import Settings

pytestmark = pytest.mark.anyio

CONTRATO = Path(__file__).resolve().parents[2] / "contracts" / "openapi-agent.yaml"
RUTA = "/agent/redactar-flyer"


@pytest.fixture
def anyio_backend():
    return "asyncio"


BUENO = dict(
    antetitulo="SESIÓN PRIVADA",
    titular="Resuelves lo de todos",
    titular_acento="y lo tuyo espera",
    bajada="Una tarde para mirar tus prioridades con calma.",
    pregunta=None,
    etiquetas=["MENTE", "RUMBO"],
    puntos=["Tus prioridades, claras y por escrito"],
    accion="RESERVA TU LUGAR",
    pie=None,
    nota_margen=None,
    foto_ideal="Retrato de medio cuerpo, mirando a cámara, con luz natural.",
    sin_caso=False,
)
LARGO = {**BUENO, "titular": "Llevas muchos años resolviendo", "titular_acento": "lo de todos menos lo tuyo"}

PETICION = {
    "angulo": "ESPEJO",
    "evento": {"nombre": "Dirige tu Vida", "info": ["Dura cuatro horas."]},
    "dias": [{"fecha": "2026-10-10", "inicio": "17:00", "sede": "Auditorio Umacollo"}],
    "marca": {"nombre": "RENASER"},
    "ponente": "Ana Torres",
    "titularMaxPalabras": 8,
    "anteriores": [{"titular": "Antes", "titularAcento": "y después"}],
    "noSirve": [{"titular": "Muy genérico", "titularAcento": "para todos", "motivo": "suena a anuncio"}],
}


class RedactorFalso:
    """Devuelve, en orden, cada propuesta de la lista (un dict, o una excepción para lanzarla)."""

    def __init__(self, *propuestas, tokens=Tokens(1000, 600, 300), demora_s: float = 0):
        self.propuestas, self.tokens, self.demora_s = list(propuestas), tokens, demora_s
        self.llamadas: list[list] = []

    async def redactar(self, mensajes):
        self.llamadas.append(list(mensajes))
        if self.demora_s:
            await asyncio.sleep(self.demora_s)
        p = self.propuestas[min(len(self.llamadas), len(self.propuestas)) - 1]
        if isinstance(p, Exception):
            raise p
        return FlyerModelo(**p), self.tokens


def _app(redactor, budget: float = 45.0):
    settings = Settings(AGENT_DATABASE_URL=None, AGENT_FLYER_BUDGET_S=budget, AGENT_VAULT_PATH="../vault")
    grafo = build_redactar_flyer_graph(RedactarFlyerDeps(redactor, "deepseek-flash"))
    return create_app(settings, redactar_flyer=grafo)


async def _post(app, body=PETICION):
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://t") as c:
            return await c.post(RUTA, json=body)


# ------------------------------------------------------------------ contrato --

def test_peticion_y_resultado_espejo_del_yaml():
    contrato = yaml.safe_load(CONTRATO.read_text())
    post = contrato["paths"][RUTA]["post"]
    pedido = post["requestBody"]["content"]["application/json"]["schema"]
    respuesta = post["responses"]["200"]["content"]["application/json"]["schema"]
    assert set(pedido["properties"]) == set(RedactarFlyerRequest.model_fields)
    assert set(respuesta["properties"]) == set(RedactarFlyerResult.model_fields)
    contenido = RedactarFlyerResult.model_fields["contenido"].annotation.__args__[0]
    assert set(respuesta["properties"]["contenido"]["properties"]) == set(contenido.model_fields)
    uso = RedactarFlyerResult.model_fields["uso"].annotation.__args__[0]
    assert set(respuesta["properties"]["uso"]["properties"]) == set(uso.model_fields)


# ------------------------------------------------------------------- camino --

async def test_respuesta_valida_con_los_nombres_del_contrato_y_el_uso():
    redactor = RedactorFalso(BUENO)
    body = (await _post(_app(redactor))).json()

    assert body["disponible"] is True
    assert body["contenido"]["titularAcento"] == "y lo tuyo espera"
    assert body["contenido"]["notaMargen"] is None
    assert body["fotoIdeal"].startswith("Retrato")
    assert body["sinCaso"] is False and body["titularSobra"] is None
    assert body["uso"] == {"modelo": "deepseek-flash", "tokensEntrada": 1000, "tokensEntradaCache": 600, "tokensSalida": 300}
    assert len(redactor.llamadas) == 1
    peticion = redactor.llamadas[0][1].content
    assert "Antes y después" in peticion and "suena a anuncio" in peticion and "Auditorio Umacollo" in peticion


async def test_acorta_el_titular_y_suma_el_uso_de_las_dos_llamadas():
    redactor = RedactorFalso(LARGO, BUENO)
    body = (await _post(_app(redactor))).json()

    assert body["disponible"] is True and body["titularSobra"] is None
    assert body["contenido"]["titular"] == "Resuelves lo de todos"
    assert body["uso"]["tokensEntrada"] == 2000 and body["uso"]["tokensSalida"] == 600
    segunda = redactor.llamadas[1]
    assert isinstance(segunda[-2], AIMessage) and isinstance(segunda[-1], HumanMessage)
    assert "10 palabras y el techo es 8" in segunda[-1].content


async def test_tras_dos_intentos_sale_la_mejor_con_titular_sobra():
    medio = {**BUENO, "titular": "Llevas años resolviendo", "titular_acento": "lo de todos menos lo tuyo"}
    redactor = RedactorFalso(LARGO, medio, LARGO)
    body = (await _post(_app(redactor))).json()

    assert len(redactor.llamadas) == 3
    assert body["disponible"] is True
    assert body["titularSobra"] == 1
    assert body["contenido"]["titular"] == "Llevas años resolviendo"


async def test_una_falta_se_corrige_en_el_reintento():
    redactor = RedactorFalso({**BUENO, "bajada": "Una tarde para ti, te esperamos!"}, BUENO)
    body = (await _post(_app(redactor))).json()

    assert body["disponible"] is True
    assert "signos de exclamación" in redactor.llamadas[1][-1].content


async def test_si_la_falta_sigue_no_esta_disponible_pero_el_uso_va():
    malo = {**BUENO, "pie": "Llama al 987 654 321"}
    redactor = RedactorFalso(malo, malo, malo)
    body = (await _post(_app(redactor))).json()

    assert len(redactor.llamadas) == 3
    assert body["disponible"] is False and body["contenido"] is None
    assert body["motivo"] == "barreras:contacto"
    assert body["uso"]["tokensEntrada"] == 3000


async def test_salida_sin_estructura_cuenta_como_intento_y_sus_tokens_se_suman():
    redactor = RedactorFalso(SalidaSinEstructura("json roto", Tokens(500, 0, 50)), BUENO)
    body = (await _post(_app(redactor))).json()

    assert body["disponible"] is True
    assert body["uso"]["tokensEntrada"] == 1500 and body["uso"]["tokensSalida"] == 350


async def test_uso_desconocido_si_una_llamada_no_lo_informo():
    redactor = RedactorFalso(LARGO, BUENO, tokens=Tokens(1000, None, 300))
    body = (await _post(_app(redactor))).json()
    assert body["uso"]["tokensEntrada"] == 2000
    assert body["uso"]["tokensEntradaCache"] is None


async def test_el_caso_sin_informacion_marca_sin_caso():
    body = (await _post(_app(RedactorFalso(BUENO)), {**PETICION, "angulo": "CASO",
                                                      "evento": {"nombre": "Dirige tu Vida", "info": []}})).json()
    assert body["disponible"] is True and body["sinCaso"] is True


async def test_sin_nombre_de_evento_no_llama_al_modelo_ni_hay_uso():
    redactor = RedactorFalso(BUENO)
    body = (await _post(_app(redactor), {**PETICION, "evento": {"nombre": " ", "info": []}})).json()
    assert body == {"disponible": False, "motivo": "sin_evento", "contenido": None, "fotoIdeal": None,
                    "sinCaso": False, "titularSobra": None, "uso": None}
    assert redactor.llamadas == []


async def test_nunca_500_tiempo_agotado_modelo_caido_o_apagado():
    agotado = (await _post(_app(RedactorFalso(BUENO, demora_s=2), budget=0.2))).json()
    assert agotado["disponible"] is False and agotado["motivo"] == "tiempo_agotado" and agotado["uso"] is None

    caido = (await _post(_app(RedactorFalso(RuntimeError("boom"))))).json()
    assert caido["disponible"] is False and caido["motivo"] == "modelo_no_disponible"
    assert caido["uso"] == {"modelo": "deepseek-flash", "tokensEntrada": None, "tokensEntradaCache": None,
                            "tokensSalida": None}

    apagado = (await _post(_app(RedactorFlyerApagado("falta DEEPSEEK_API_KEY")))).json()
    assert apagado["disponible"] is False and apagado["motivo"] == "modelo_apagado" and apagado["uso"] is None


async def test_peticion_invalida_es_422():
    app = _app(RedactorFalso(BUENO))
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://t") as c:
            r = await c.post(RUTA, json={**PETICION, "titularMaxPalabras": 1})
    assert r.status_code == 422


# -------------------------------------------------------------------- tokens --

def test_tokens_del_mensaje_crudo():
    con_detalle = AIMessage(content="", usage_metadata={"input_tokens": 900, "output_tokens": 200, "total_tokens": 1100,
                                                        "input_token_details": {"cache_read": 512}})
    assert tokens_de(con_detalle) == Tokens(900, 512, 200)

    deepseek = AIMessage(content="", usage_metadata={"input_tokens": 900, "output_tokens": 200, "total_tokens": 1100},
                         response_metadata={"token_usage": {"prompt_cache_hit_tokens": 640}})
    assert tokens_de(deepseek) == Tokens(900, 640, 200)

    sin_cache = AIMessage(content="", usage_metadata={"input_tokens": 900, "output_tokens": 200, "total_tokens": 1100})
    assert tokens_de(sin_cache) == Tokens(900, None, 200)
    assert tokens_de(AIMessage(content="")) == Tokens(None, None, None)
    assert tokens_de(None) == Tokens(None, None, None)
