"""Revisar landing (/agent/revisar-landing): guardarraíl literal, mapeo, presupuesto y «nunca 500».

Todo con un revisor falso: sin red, sin clave, sin LLM real.
"""
import asyncio
from pathlib import Path

import pytest
import yaml
from httpx import ASGITransport, AsyncClient

from event_agent.agents.revisar_landing import RevisarLandingDeps, build_revisar_landing_graph, guards
from event_agent.agents.revisar_landing.prompts import SYSTEM, render_peticion
from event_agent.agents.revisar_landing.revisor import RevisionModelo, RevisorApagado
from event_agent.api.app import create_app
from event_agent.schemas import HallazgoLanding, MapeoOpcion, RevisarLandingRequest, RevisarLandingResult
from event_agent.settings import Settings

pytestmark = pytest.mark.anyio

CONTRATO = Path(__file__).resolve().parents[2] / "contracts" / "openapi-agent.yaml"

D1 = "33333333-3333-3333-3333-333333333331"
D2 = "33333333-3333-3333-3333-333333333332"
AJENO = "99999999-9999-9999-9999-999999999999"

PEDIDO = {
    "evento": {
        "nombre": "Dirige tu Vida AQP",
        "sede": "Hotel Costa",
        "direccion": "Av. Ejército 101, Yanahuara",
        "zona": "America/Lima",
        "dias": [
            {"id": D1, "fecha": "2026-10-15", "diaSemana": "jueves", "inicio": "19:00", "fin": "22:00"},
            {"id": D2, "fecha": "2026-10-17", "inicio": "09:00", "fin": None},  # sin diaSemana: se calcula
        ],
    },
    "fragmentos": [
        {"ref": "h1", "texto": "Dirige tu Vida llega a Arequipa"},
        {"ref": "p3", "texto": "Jueves 15 de noviembre,\n   7:00 p. m. en el Hotel Costa"},
        {"ref": "p4", "texto": "Sábado 17 de octubre a las 10:00"},
        {"ref": "p5", "texto": "Viernes 16"},
    ],
    "opciones": ["Jueves 15 · 7 pm", "Sábado 17 · 9 am"],
    "yaDetectados": ["Viernes 16"],
}


def _h(fragmento, tipo="MES_INCORRECTO", severidad="BLOQUEANTE"):
    return HallazgoLanding(tipo=tipo, severidad=severidad, fragmento=fragmento,
                           esperado="15 de octubre", sugerencia="Cambia noviembre por octubre")


def _req(**cambios) -> RevisarLandingRequest:
    return RevisarLandingRequest.model_validate({**PEDIDO, **cambios})


class RevisorFalso:
    def __init__(self, revision: RevisionModelo | None = None, falla: Exception | None = None, demora_s: float = 0):
        self.revision = revision or RevisionModelo(
            hallazgos=[_h("15 de noviembre")],
            mapeo=[MapeoOpcion(etiqueta="Jueves 15 · 7 pm", diaEventoId=D1, confianza=0.95),
                   MapeoOpcion(etiqueta="Sábado 17 · 9 am", diaEventoId=D2, confianza=0.9)],
        )
        self.falla, self.demora_s = falla, demora_s
        self.llamadas: list[RevisarLandingRequest] = []

    async def revisar(self, req):
        self.llamadas.append(req)
        if self.demora_s:
            await asyncio.sleep(self.demora_s)
        if self.falla:
            raise self.falla
        return self.revision


class GrafoQueRevienta:
    async def ainvoke(self, *a, **k):
        raise RuntimeError("boom")


def _app(revisor=None, *, budget: float = 45.0, grafo=None):
    settings = Settings(AGENT_VAULT_PATH="../vault", AGENT_REVISION_BUDGET_S=budget)
    grafo = grafo or build_revisar_landing_graph(RevisarLandingDeps(revisor or RevisorFalso()))
    return create_app(settings, revisar_landing=grafo)


async def _post(app, body=PEDIDO):
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://t") as c:
            return await c.post("/agent/revisar-landing", json=body)


NO_DISPONIBLE = {"disponible": False, "hallazgos": [], "mapeo": []}


# ------------------------------------------------------------------ guards --

def test_filtrar_literal_descarta_fragmentos_inventados():
    req = _req()
    hallazgos = [
        _h("15 de noviembre"),                          # literal
        _h("noviembre,  7:00 p. m."),                   # literal salvo espacios (el original tiene \n)
        _h("Jueves 15 de octubre"),                     # corregido por el modelo: no está en el texto
        _h("Martes 20 de diciembre"),                   # inventado
        _h("   "),                                      # vacío
    ]
    assert [h.fragmento for h in guards.filtrar_literal(hallazgos, req.fragmentos)] == [
        "15 de noviembre", "noviembre,  7:00 p. m."]


def test_ya_detectados_y_duplicados_se_descartan():
    hallazgos = [_h("Viernes 16", tipo="DIA_SEMANA_INCORRECTO"), _h("15 de noviembre"), _h("15 de  noviembre")]
    assert [h.fragmento for h in guards.sin_ya_detectados(hallazgos, ["viernes 16"])] == ["15 de noviembre"]


def test_validar_mapeo_descarta_ids_y_etiquetas_ajenos():
    mapeo = [
        MapeoOpcion(etiqueta="Jueves 15 · 7 pm", diaEventoId=AJENO, confianza=0.9),     # id ajeno
        MapeoOpcion(etiqueta="Domingo 18", diaEventoId=D1, confianza=0.9),              # etiqueta inventada
        MapeoOpcion(etiqueta="Sábado  17 · 9 am", diaEventoId=D2, confianza=0.8),       # espacios: vale
        MapeoOpcion(etiqueta="Sábado 17 · 9 am", diaEventoId=D1, confianza=0.5),        # repetida
        MapeoOpcion(etiqueta="Jueves 15 · 7 pm", diaEventoId=None, confianza=0.4),      # null: vale
    ]
    assert [m.model_dump() for m in guards.validar_mapeo(mapeo, _req())] == [
        {"etiqueta": "Sábado 17 · 9 am", "diaEventoId": D2, "confianza": 0.8},
        {"etiqueta": "Jueves 15 · 7 pm", "diaEventoId": None, "confianza": 0.4},
    ]


def test_prompt_lleva_evento_texto_opciones_y_ya_detectados():
    texto = render_peticion(_req())
    assert f"Día id={D1}: jueves 15 de octubre de 2026 (2026-10-15), de 19:00 a 22:00" in texto
    assert f"Día id={D2}: sábado 17 de octubre" in texto               # día de la semana calculado
    assert "Sede: Hotel Costa" in texto and "Av. Ejército 101, Yanahuara" in texto
    assert "[p3] Jueves 15 de noviembre, 7:00 p. m. en el Hotel Costa" in texto
    assert "- Jueves 15 · 7 pm" in texto
    assert "<ya_detectados>\n- Viernes 16\n</ya_detectados>" in texto
    assert "COPIA LITERAL" in SYSTEM and "ya_detectados" in SYSTEM and "19:00" in SYSTEM


# --------------------------------------------------------------------- API --

async def test_respuesta_valida_contra_el_esquema():
    revisor = RevisorFalso()
    r = await _post(_app(revisor))
    assert r.status_code == 200
    body = r.json()
    RevisarLandingResult.model_validate(body)
    assert set(body) == {"disponible", "hallazgos", "mapeo", "motivo"}
    assert body["disponible"] is True and body["motivo"] is None
    assert body["hallazgos"] == [{"tipo": "MES_INCORRECTO", "severidad": "BLOQUEANTE", "fragmento": "15 de noviembre",
                                  "esperado": "15 de octubre", "sugerencia": "Cambia noviembre por octubre"}]
    assert {m["etiqueta"]: m["diaEventoId"] for m in body["mapeo"]} == {"Jueves 15 · 7 pm": D1, "Sábado 17 · 9 am": D2}
    assert len(revisor.llamadas) == 1


async def test_guardarrail_en_la_ruta_fragmento_inventado_y_id_ajeno_se_descartan():
    revision = RevisionModelo(
        hallazgos=[_h("15 de noviembre"), _h("Jueves 15 de octubre", tipo="OTRO"),
                   _h("Viernes 16", tipo="DIA_SEMANA_INCORRECTO"),
                   _h("10:00", tipo="HORA_DISTINTA", severidad="AVISO")],
        mapeo=[MapeoOpcion(etiqueta="Jueves 15 · 7 pm", diaEventoId=AJENO, confianza=0.99),
               MapeoOpcion(etiqueta="Sábado 17 · 9 am", diaEventoId=D2, confianza=1.0)],
    )
    body = (await _post(_app(RevisorFalso(revision)))).json()
    assert [h["fragmento"] for h in body["hallazgos"]] == ["15 de noviembre", "10:00"]
    assert body["mapeo"] == [{"etiqueta": "Sábado 17 · 9 am", "diaEventoId": D2, "confianza": 1.0}]


async def test_timeout_es_no_disponible():
    r = await _post(_app(RevisorFalso(demora_s=2), budget=0.2))
    assert r.status_code == 200
    assert r.json() == {**NO_DISPONIBLE, "motivo": "timeout"}


@pytest.mark.parametrize("revisor", [RevisorFalso(falla=RuntimeError("boom")), RevisorApagado("falta DEEPSEEK_API_KEY")])
async def test_modelo_caido_o_sin_clave_es_no_disponible_con_200(revisor):
    r = await _post(_app(revisor))
    assert r.status_code == 200
    assert r.json() == {**NO_DISPONIBLE, "motivo": "modelo_no_disponible"}


async def test_error_del_grafo_es_200_nunca_500():
    r = await _post(_app(grafo=GrafoQueRevienta()))
    assert r.status_code == 200
    assert r.json() == {**NO_DISPONIBLE, "motivo": "error"}


async def test_sin_texto_ni_opciones_no_llama_al_modelo():
    revisor = RevisorFalso()
    body = (await _post(_app(revisor), {**PEDIDO, "fragmentos": [], "opciones": []})).json()
    assert body == {"disponible": True, "hallazgos": [], "mapeo": [], "motivo": None}
    assert revisor.llamadas == []


async def test_peticion_invalida_es_422():
    r = await _post(_app(), {"evento": PEDIDO["evento"]})
    assert r.status_code == 422
    r = await _post(_app(), {**PEDIDO, "fragmentos": [{"ref": "x", "texto": "a" * 601}]})
    assert r.status_code == 422


def test_presupuesto_propio_independiente_del_bot():
    # El presupuesto de 4,5 s del bot (AGENT_BUDGET_S) se fue con el grafo chatbot.
    s = Settings()
    assert s.revision_budget_s == 45.0 and not hasattr(s, "agent_budget_s")


# ---------------------------------------------------------------- contrato --

def test_ruta_y_esquemas_espejo_del_yaml():
    d = yaml.safe_load(CONTRATO.read_text())
    assert "/agent/revisar-landing" in d["paths"]
    s = d["components"]["schemas"]
    assert set(s["RevisarLandingResult"]["properties"]) == set(RevisarLandingResult.model_fields)
    assert set(s["RevisarLandingRequest"]["properties"]) == set(RevisarLandingRequest.model_fields)
    hallazgo = s["RevisarLandingResult"]["properties"]["hallazgos"]["items"]["properties"]
    assert set(hallazgo) == set(HallazgoLanding.model_fields)
    assert set(hallazgo["tipo"]["enum"]) == {"MES_INCORRECTO", "HORA_DISTINTA", "SEDE_DISTINTA",
                                             "FECHA_FUERA_DEL_EVENTO", "DIA_SEMANA_INCORRECTO", "OTRO"}
