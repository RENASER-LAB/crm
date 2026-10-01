"""/agent/redactar-mensaje: recordatorio o encuesta como texto libre. Todo con un modelo falso:
sin red, sin clave, sin gastar créditos."""
import asyncio
from pathlib import Path

import pytest
import yaml
from httpx import ASGITransport, AsyncClient

from event_agent.agents.redactar_mensaje import RedactarMensajeDeps, build_redactar_mensaje_graph
from event_agent.agents.redactar_mensaje import guards
from event_agent.agents.redactar_mensaje.prompts import render_peticion
from event_agent.agents.redactar_mensaje.redactor import MensajeModelo, RedactorMensajeApagado
from event_agent.api.app import create_app
from event_agent.schemas import (
    LIMITE_MENSAJE_LIBRE,
    RedactarMensajeRequest,
    RedactarMensajeResult,
)
from event_agent.settings import Settings

pytestmark = pytest.mark.anyio

CONTRATO = Path(__file__).resolve().parents[2] / "contracts" / "openapi-agent.yaml"
RUTA = "/agent/redactar-mensaje"


@pytest.fixture
def anyio_backend():
    return "asyncio"


BUENO = ("¡Hola, Rosa! 🙌 Ya falta poco: Dirige tu Vida es el jueves 2 de octubre a las 17:00 en "
         "Auditorio Umacollo, Av. Belaúnde 117. ¿Vienes con alguien?")

RECORDATORIO = {
    "tipo": "RECORDATORIO",
    "nombre": "Rosa Quispe",
    "evento": "Dirige tu Vida",
    "campana": "Octubre Arequipa",
    "fecha": "jueves 2 de octubre",
    "inicio": "17:00",
    "fin": "20:00",
    "sede": "Auditorio Umacollo",
    "direccion": "Av. Belaúnde 117",
    "minutosRestantes": 120,
    "tiempoRestante": "2 horas",
    "ultimosMensajes": [
        {"direccion": "ENTRANTE", "texto": "hola, ¿hay estacionamiento? mi número es 987654321"},
        {"direccion": "SALIENTE", "texto": "Sí, en el sótano."},
    ],
}
ENCUESTA = {"tipo": "ENCUESTA", "nombre": "Rosa", "evento": "Dirige tu Vida"}


class RedactorFalso:
    def __init__(self, texto: str = BUENO, falla: Exception | None = None, demora_s: float = 0):
        self.texto, self.falla, self.demora_s = texto, falla, demora_s
        self.llamadas: list[RedactarMensajeRequest] = []

    async def redactar(self, req):
        self.llamadas.append(req)
        if self.demora_s:
            await asyncio.sleep(self.demora_s)
        if self.falla:
            raise self.falla
        return MensajeModelo(texto=self.texto)


def _app(redactor, budget: float = 3.5):
    settings = Settings(AGENT_DATABASE_URL=None, AGENT_MENSAJE_BUDGET_S=budget, AGENT_VAULT_PATH="../vault")
    return create_app(settings, redactar_mensaje=build_redactar_mensaje_graph(RedactarMensajeDeps(redactor)))


async def _post(app, body):
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://t") as c:
            return await c.post(RUTA, json=body)


# ------------------------------------------------------------------ contrato --

def test_ruta_y_resultado_espejo_del_yaml():
    contrato = yaml.safe_load(CONTRATO.read_text())
    assert RUTA in contrato["paths"]
    s = contrato["components"]["schemas"]
    assert set(s["RedactarMensajeResult"]["properties"]) == set(RedactarMensajeResult.model_fields)
    assert set(s["RedactarMensajeResult"]["required"]) == set(RedactarMensajeResult.model_fields)
    assert set(s["RedactarMensajeRequest"]["properties"]) == set(RedactarMensajeRequest.model_fields)
    assert s["RedactarMensajeResult"]["properties"]["texto"]["maxLength"] == LIMITE_MENSAJE_LIBRE


# ------------------------------------------------------------------- camino --

async def test_texto_valido_sale():
    redactor = RedactorFalso()
    body = (await _post(_app(redactor), RECORDATORIO)).json()
    assert body == {"disponible": True, "texto": BUENO, "motivo": None}
    assert len(redactor.llamadas) == 1


async def test_markdown_se_limpia():
    body = (await _post(_app(RedactorFalso("**¡Hola!** " + BUENO)), RECORDATORIO)).json()
    assert body["disponible"] is True and "*" not in body["texto"]


@pytest.mark.parametrize("texto,motivo", [
    (BUENO.replace("17:00", "5 p. m."), "falta_inicio"),
    (BUENO.replace("jueves 2 de octubre", "este jueves"), "falta_fecha"),
    (BUENO.replace("Auditorio Umacollo", "el auditorio"), "falta_sede"),
    (BUENO.replace("¿Vienes con alguien?", "¡Te esperamos!"), "sin_pregunta_final"),
    (BUENO.replace("🙌", "🙌🎉🔥"), "demasiados_emojis"),
    (BUENO + " La entrada cuesta S/ 50. ¿Vienes?", "dato_no_respaldado"),
    (BUENO.replace("¿Vienes", "Llama al 987654321. ¿Vienes"), "dato_no_respaldado"),
    ("Texto largo. " * 60 + "¿Vienes?", "muy_largo"),
    ("", "texto_vacio"),
])
async def test_texto_que_no_cumple_no_sale(texto, motivo):
    body = (await _post(_app(RedactorFalso(texto)), RECORDATORIO)).json()
    assert body["disponible"] is False and body["texto"] == ""
    assert body["motivo"].startswith(motivo)


async def test_encuesta_no_exige_fecha():
    texto = "¡Hola, Rosa! 🙌 Gracias por venir a Dirige tu Vida. ¿Qué fue lo que más te gustó?"
    body = (await _post(_app(RedactorFalso(texto)), ENCUESTA)).json()
    assert body["disponible"] is True


async def test_recordatorio_sin_hora_no_llama_al_modelo():
    redactor = RedactorFalso()
    body = (await _post(_app(redactor), {**RECORDATORIO, "inicio": None})).json()
    assert body["disponible"] is False and redactor.llamadas == []


async def test_modelo_caido_sin_clave_o_lento_nunca_500():
    for redactor, budget in [
        (RedactorFalso(falla=RuntimeError("boom")), 3.5),
        (RedactorMensajeApagado("falta DEEPSEEK_API_KEY"), 3.5),
        (RedactorFalso(demora_s=2), 0.2),
    ]:
        r = await _post(_app(redactor, budget), RECORDATORIO)
        assert r.status_code == 200 and r.json()["disponible"] is False


async def test_peticion_invalida_es_422():
    r = await _post(_app(RedactorFalso()), {"tipo": "OTRO", "evento": "x"})
    assert r.status_code == 422


# -------------------------------------------------------------------- prompt --

def test_la_conversacion_va_como_dato_y_no_respalda_numeros():
    req = RedactarMensajeRequest.model_validate(RECORDATORIO)
    prompt = render_peticion(req)
    assert "<conversacion>" in prompt and "Persona: hola, ¿hay estacionamiento?" in prompt
    assert "Fecha: jueves 2 de octubre" in prompt and "Falta: 2 horas" in prompt
    assert "987654321" not in guards.hechos(req)


def test_termina_en_pregunta_ignora_emojis():
    assert guards.termina_en_pregunta("¿Vienes? 🙌")
    assert not guards.termina_en_pregunta("¡Te esperamos! 🙌")
