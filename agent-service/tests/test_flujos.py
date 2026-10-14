"""Flujos sugeridos (/agent/bot/flujos).

Todo con modelos falsos: sin red, sin clave, sin LLM real. La respuesta con contexto
(/agent/responder-con-contexto) era del bot de Spring y se quitó con él (docs/limpieza-bot-antiguo.md).
"""
from pathlib import Path

import pytest
import yaml
from httpx import ASGITransport, AsyncClient

from event_agent.agents.asistente_equipo import AsistenteEquipoDeps, build_flujos_graph
from event_agent.agents.asistente_equipo.redactor import FlujoModelo, FlujosModelo, RedactorApagado
from event_agent.api.app import create_app
from event_agent.schemas import RedactarFlujosResult
from event_agent.settings import Settings

pytestmark = pytest.mark.anyio

CONTRATO = Path(__file__).resolve().parents[2] / "contracts" / "openapi-agent.yaml"


@pytest.fixture
def anyio_backend():
    return "asyncio"


# ------------------------------------------------------------------ dobles --

class RedactorFlujosFalso:
    def __init__(self, flujos: FlujosModelo | None = None, falla: Exception | None = None):
        self.flujos = flujos or FlujosModelo(flujos=[
            FlujoModelo(clave="PRECIO", disparadores=["¿Cuánto cuesta?", "precio", "PRECIO"],
                        pasos=["💰 La entrada a Dirige tu Vida cuesta S/ 120.", "💳 Puedes pagar con Yape al 987 654 321."]),
            FlujoModelo(clave="LLEGAR", disparadores=["como llego"],
                        pasos=["📍 Es en Hotel Costa. Te esperamos el 20 de octubre a las 9:00."]),
            FlujoModelo(clave="INVENTADO", pasos=["no lo pidieron"]),
        ])
        self.falla = falla
        self.llamadas: list[object] = []

    async def resumir(self, req):  # pragma: no cover - no se usa aquí
        raise NotImplementedError

    async def redactar(self, req):  # pragma: no cover
        raise NotImplementedError

    async def redactar_flujos(self, req):
        self.llamadas.append(req)
        if self.falla:
            raise self.falla
        return self.flujos


def _app(*, redactor=None):
    settings = Settings(AGENT_VAULT_PATH="../vault")
    kwargs = {}
    if redactor is not None:
        kwargs["flujos"] = build_flujos_graph(AsistenteEquipoDeps(redactor))
    return create_app(settings, **kwargs)


async def _post(app, ruta, body):
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://t") as c:
            return await c.post(ruta, json=body)


PEDIDO_FLUJOS = {
    "evento": {"nombre": "Dirige tu Vida", "fecha": "2026-10-20 09:00–18:00", "sede": "Hotel Costa", "direccion": None},
    "descripcion": "Un taller para ordenar tus metas.",
    "flujos": [
        {"clave": "PRECIO", "titulo": "💰 Precio y pago", "objetivo": "Contar el precio y cómo pagar",
         "pasos": [{"objetivo": "el precio"}, {"objetivo": "los medios de pago"}]},
        {"clave": "LLEGAR", "titulo": "📍 Cómo llegar", "objetivo": "Dónde es",
         "pasos": [{"objetivo": "la dirección"}]},
        {"clave": "QUE_ES", "titulo": "🎯 ¿De qué trata?", "objetivo": "De qué trata",
         "pasos": [{"objetivo": "la descripción"}]},
    ],
}

# ------------------------------------------------------------------ contrato --

def _yaml():
    return yaml.safe_load(CONTRATO.read_text())


def test_rutas_de_la_consola_en_el_contrato():
    rutas = set(_yaml()["paths"])
    assert {"/agent/bot/redactar", "/agent/bot/flujos"} <= rutas


def test_resultados_son_espejo_del_yaml():
    s = _yaml()["components"]["schemas"]
    assert set(s["RedactarFlujosResult"]["properties"]) == set(RedactarFlujosResult.model_fields)


# ------------------------------------------------------------ flujos: API --

async def test_flujos_devuelve_solo_los_pedidos_y_completos():
    redactor = RedactorFlujosFalso()
    r = await _post(_app(redactor=redactor), "/agent/bot/flujos", PEDIDO_FLUJOS)
    assert r.status_code == 200
    body = RedactarFlujosResult.model_validate(r.json())
    claves = [f.clave for f in body.flujos]
    assert claves == ["PRECIO", "LLEGAR"]          # INVENTADO no se pidió; QUE_ES no vino
    precio = body.flujos[0]
    assert len(precio.pasos) == 2
    assert precio.disparadores == ["cuánto cuesta", "precio"]
    assert redactor.llamadas[0].evento.sede == "Hotel Costa"


async def test_flujos_no_inventan_precios_ni_telefonos():
    body = (await _post(_app(redactor=RedactorFlujosFalso()), "/agent/bot/flujos", PEDIDO_FLUJOS)).json()
    precio, llegar = body["flujos"]
    assert "120" not in precio["pasos"][0] and "[COMPLETAR precio]" in precio["pasos"][0]
    assert "987" not in precio["pasos"][1] and "[COMPLETAR teléfono]" in precio["pasos"][1]
    # Lo que sí está en el evento se queda.
    assert "20 de octubre" in llegar["pasos"][0] and "9:00" in llegar["pasos"][0]


async def test_flujos_recortan_cada_paso():
    largo = FlujosModelo(flujos=[FlujoModelo(clave="LLEGAR", pasos=["Hotel Costa. " * 100])])
    body = (await _post(_app(redactor=RedactorFlujosFalso(largo)), "/agent/bot/flujos", PEDIDO_FLUJOS)).json()
    assert len(body["flujos"][0]["pasos"][0]) <= 600


async def test_flujos_sin_ninguno_completo_es_503():
    pobre = FlujosModelo(flujos=[FlujoModelo(clave="PRECIO", pasos=["solo uno"])])  # pedía 2 pasos
    r = await _post(_app(redactor=RedactorFlujosFalso(pobre)), "/agent/bot/flujos", PEDIDO_FLUJOS)
    assert r.status_code == 503


async def test_flujos_sin_nombre_de_evento_es_422_sin_llamar_al_modelo():
    redactor = RedactorFlujosFalso()
    pedido = {**PEDIDO_FLUJOS, "evento": {"nombre": "  "}}
    r = await _post(_app(redactor=redactor), "/agent/bot/flujos", pedido)
    assert r.status_code == 422 and r.json() == {"detail": "evento_sin_nombre"}
    assert redactor.llamadas == []


async def test_flujos_modelo_caido_o_sin_clave_es_503():
    assert (await _post(_app(redactor=RedactorFlujosFalso(falla=RuntimeError("x"))), "/agent/bot/flujos", PEDIDO_FLUJOS)).status_code == 503
    assert (await _post(_app(redactor=RedactorApagado("sin clave")), "/agent/bot/flujos", PEDIDO_FLUJOS)).status_code == 503
