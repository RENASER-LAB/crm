"""/agent/coach/calificar (spec 043, A-01): los 8 criterios de juicio, el momento clave y hasta 3 mejoras.

Todo con proveedores falsos: sin red, sin Codex y sin clave. Sin texto de mensajes en los registros."""
from __future__ import annotations

import json
import logging
from pathlib import Path

import pytest
import yaml

from event_agent.agents.coach import CRITERIOS_DE_JUICIO, CoachDeps, build_calificar_graph
from event_agent.agents.coach.schemas import CoachCalificarRequest, CoachCalificarResult
from event_agent.proveedores import ErrorIA, Motivo, Proveedor, RespuestaIA

from .ayuda_conversacion import TOKEN, ajustes, servicio

pytestmark = pytest.mark.anyio

RUTA = "/agent/coach/calificar"
CONTRATO = Path(__file__).resolve().parents[2] / "contracts" / "openapi-agent.yaml"
PETICION = {"turnos": [
    {"rol": "persona", "texto": "Hola, quiero info del taller del sábado"},
    {"rol": "bot", "texto": "¡Hola! Es el sábado a las 6 p. m. y cuesta S/ 30.00. ¿Te inscribo?"},
]}


@pytest.fixture
def anyio_backend():
    return "asyncio"


class Guion:
    """Un proveedor que devuelve (o lanza) lo que se le diga y cuenta las llamadas."""

    def __init__(self, salida: object = None, error: ErrorIA | None = None):
        self.salida, self.error, self.llamadas = salida, error, []

    async def generar(self, sistema: str, usuario: str, *, timeout_s: float) -> RespuestaIA:
        self.llamadas.append((sistema, usuario))
        if self.error:
            raise self.error
        texto = self.salida if isinstance(self.salida, str) else json.dumps(self.salida, ensure_ascii=False)
        return RespuestaIA(texto=texto, proveedor=Proveedor.SUSCRIPCION, modelo="gpt-x", tokens_entrada=10, tokens_salida=5)


def buena(**cambios) -> dict:
    base = {"criterios": {c: 2 for c in CRITERIOS_DE_JUICIO}, "momento_clave": "Cuando ofreció inscribirlo",
            "mejoras": ["Ofrece un botón", "Pregunta por la ciudad", "Recuerda el cupo"]}
    return base | cambios


async def correr(proveedor, peticion=PETICION) -> CoachCalificarResult:
    grafo = build_calificar_graph(CoachDeps(proveedor, timeout_s=5))
    salida = await grafo.ainvoke({"peticion": peticion})
    return CoachCalificarResult.model_validate(salida["resultado"])


async def test_devuelve_los_8_criterios_el_momento_clave_y_hasta_3_mejoras():
    r = await correr(Guion(buena()))
    assert r.disponible and r.proveedor == "SUSCRIPCION" and r.modelo == "gpt-x"
    assert set(r.criterios) == set(CRITERIOS_DE_JUICIO) and len(CRITERIOS_DE_JUICIO) == 8
    assert r.momento_clave == "Cuando ofreció inscribirlo" and len(r.mejoras) == 3
    assert (r.tokens_entrada, r.tokens_salida) == (10, 5)


async def test_mas_de_3_mejoras_se_recortan_a_3():
    r = await correr(Guion(buena(mejoras=["a", "b", "c", "d", "e"])))
    assert r.mejoras == ["a", "b", "c"]


@pytest.mark.parametrize("criterios", [
    {c: 3 for c in CRITERIOS_DE_JUICIO},
    {c: -1 for c in CRITERIOS_DE_JUICIO},
    {c: "2" for c in CRITERIOS_DE_JUICIO},
    {c: 2 for c in CRITERIOS_DE_JUICIO[:-1]},  # falta uno
])
async def test_criterio_fuera_de_rango_o_faltante_es_salida_invalida(criterios):
    r = await correr(Guion(buena(criterios=criterios)))
    assert not r.disponible and r.motivo == "salida_invalida" and r.criterios == {}


@pytest.mark.parametrize("texto", ["no es json", "[]", '{"criterios": 5}'])
async def test_salida_que_no_se_puede_leer(texto):
    r = await correr(Guion(texto))
    assert not r.disponible and r.motivo == "salida_invalida"


async def test_json_dentro_de_cercas_de_codigo_se_lee():
    r = await correr(Guion("```json\n" + json.dumps(buena()) + "\n```"))
    assert r.disponible


@pytest.mark.parametrize("texto", [
    "Mi celular es 987654321", "Mi DNI es 45678912", "Escríbeme a ana@correo.com", "llámame al +51 987 654 321"])
async def test_la_entrada_con_telefono_dni_o_correo_se_rechaza_antes_del_modelo(texto):
    proveedor = Guion(buena())
    r = await correr(proveedor, {"turnos": [{"rol": "persona", "texto": texto}]})
    assert not r.disponible and r.motivo == "datos_personales" and proveedor.llamadas == []


async def test_los_precios_no_se_confunden_con_datos_personales():
    r = await correr(Guion(buena()), {"turnos": [{"rol": "bot", "texto": "Cuesta S/ 30.00 y hay 25 cupos"}]})
    assert r.disponible


async def test_el_texto_que_el_modelo_devuelve_se_limpia_de_datos_personales():
    r = await correr(Guion(buena(momento_clave="Dio su celular 987654321", mejoras=["Escribe a ana@correo.com"])))
    assert "987654321" not in (r.momento_clave or "") and all("@" not in m for m in r.mejoras)


@pytest.mark.parametrize("motivo", [Motivo.SIN_SESION, Motivo.SESION_VENCIDA, Motivo.LIMITE_PLAN, Motivo.TIMEOUT, Motivo.ERROR])
async def test_ia_caida_da_disponible_false_con_motivo(motivo):
    r = await correr(Guion(error=ErrorIA(motivo, "x")))
    assert not r.disponible and r.motivo == motivo.value and r.proveedor is None


async def test_un_proveedor_que_revienta_no_da_500():
    class Roto:
        async def generar(self, *a, **k):
            raise RuntimeError("boom")

    r = await correr(Roto())
    assert not r.disponible and r.motivo == "error"


async def test_sin_texto_de_mensajes_en_los_registros(caplog):
    with caplog.at_level(logging.DEBUG):
        await correr(Guion(buena(momento_clave="frase secreta del momento")))
        await correr(Guion("no es json"))
        await correr(Guion(buena()), {"turnos": [{"rol": "persona", "texto": "mi celular 987654321 hola"}]})
    assert "frase secreta" not in caplog.text and "quiero info del taller" not in caplog.text
    assert "987654321" not in caplog.text


# ---- ruta, token y contrato ---------------------------------------------------------------------------------
async def _post(proveedor, cuerpo, token=TOKEN):
    grafo = build_calificar_graph(CoachDeps(proveedor, timeout_s=5))
    async with servicio(ajustes(), coach_calificar=grafo) as (c, _):
        return await c.post(RUTA, json=cuerpo, headers={"X-Agente-Token": token} if token else {})


async def test_la_ruta_pide_el_token_del_agente():
    proveedor = Guion(buena())
    assert (await _post(proveedor, PETICION, token=None)).status_code == 401
    assert (await _post(proveedor, PETICION, token="otro")).status_code == 401
    assert proveedor.llamadas == []
    r = await _post(proveedor, PETICION)
    assert r.status_code == 200 and r.json()["disponible"] is True


async def test_entrada_invalida_es_422():
    proveedor = Guion(buena())
    assert (await _post(proveedor, {"turnos": []})).status_code == 422
    assert (await _post(proveedor, {"turnos": [{"rol": "otro", "texto": "x"}]})).status_code == 422
    assert (await _post(proveedor, {"turnos": [{"rol": "bot", "texto": "x"}] * 41})).status_code == 422


def _yaml():
    return yaml.safe_load(CONTRATO.read_text())


def test_el_contrato_ya_describe_la_ruta_y_es_espejo_de_los_esquemas():
    c = _yaml()
    assert RUTA in c["paths"]
    esquemas = c["components"]["schemas"]
    for nombre, modelo in (("CoachCalificarRequest", CoachCalificarRequest), ("CoachCalificarResult", CoachCalificarResult)):
        m, y = modelo.model_json_schema(), esquemas[nombre]
        assert set(m["properties"]) == set(y["properties"]) and set(m.get("required", [])) == set(y.get("required", []))
    assert esquemas["CoachCalificarRequest"]["properties"]["turnos"]["maxItems"] == 40
