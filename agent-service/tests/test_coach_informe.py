"""/agent/coach/informe (spec 043, A-02): hasta 3 cambios con antes, después y cifra; ninguna cifra inventada; y la clave de
pago nunca se llama con AGENTE_CHAT_RESPALDO_CLAVE=false. Todo con proveedores falsos: sin red, sin Codex y sin clave."""
from __future__ import annotations

import json
import logging
from pathlib import Path

import pytest
import yaml

from event_agent.agents.coach import CoachDeps, build_informe_graph
from event_agent.agents.coach.schemas import CoachInformeRequest, CoachInformeResult
from event_agent.agents.registry import armar_coach_calificar, armar_coach_informe
from event_agent.proveedores import ErrorIA, Motivo, Proveedor, RespuestaIA
from event_agent.proveedores.clave_api import ProveedorClaveApi
from event_agent.proveedores.suscripcion_chatgpt import ProveedorSuscripcionChatGPT

from .ayuda_conversacion import TOKEN, ajustes, servicio

pytestmark = pytest.mark.anyio

RUTA = "/agent/coach/informe"
CALIFICAR = {"turnos": [{"rol": "persona", "texto": "Hola"}, {"rol": "bot", "texto": "¡Hola!"}]}
CONTRATO = Path(__file__).resolve().parents[2] / "contracts" / "openapi-agent.yaml"
DOC = "5c1d2e3f-0a1b-4c2d-8e3f-4a5b6c7d8e9f"
PETICION = {
    "tareaId": "7b0f9f1e-5a8e-4c43-9d77-0a6f6f3a2b11",
    "marca": {"id": "0b1f2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d", "nombre": "Escuela Renaser"},
    "periodo": {"desde": "2026-11-16", "hasta": "2026-11-22"},
    "cifras": {"puntajePromedio": 71.5, "conVeto": 3, "conversacionesCalificadas": 40},
    "instrucciones": {"texto": "Tono cálido y breve.", "version": 4},
    "documentos": [{"id": DOC, "titulo": "Precios", "texto": "El taller cuesta S/ 30.00."}],
    "experimentos": [],
}


@pytest.fixture
def anyio_backend():
    return "asyncio"


class Guion:
    def __init__(self, salida: object = None, error: ErrorIA | None = None):
        self.salida, self.error, self.llamadas = salida, error, []

    async def generar(self, sistema: str, usuario: str, *, timeout_s: float) -> RespuestaIA:
        self.llamadas.append((sistema, usuario))
        if self.error:
            raise self.error
        texto = self.salida if isinstance(self.salida, str) else json.dumps(self.salida, ensure_ascii=False)
        return RespuestaIA(texto=texto, proveedor=Proveedor.SUSCRIPCION, modelo="gpt-x", tokens_entrada=20, tokens_salida=9)


def cambio(**cambios) -> dict:
    base = {"tipo": "INSTRUCCIONES", "objetivo": None, "titulo": "Cierra con una pregunta", "antes": "Tono cálido y breve.",
            "despues": "Tono cálido y breve. Cierra con una pregunta.", "datoCifra": "conVeto", "datoValor": 3,
            "resultadoEsperado": "Menos vetos"}
    return base | cambios


def buena(*cambios) -> dict:
    return {"resumen": "Semana con 3 vetos.", "cambios": list(cambios) or [cambio()]}


async def correr(proveedor, peticion=PETICION) -> CoachInformeResult:
    salida = await build_informe_graph(CoachDeps(proveedor, timeout_s=5)).ainvoke({"peticion": peticion})
    return CoachInformeResult.model_validate(salida["resultado"])


async def test_devuelve_cambios_con_antes_despues_y_la_cifra_del_contexto():
    r = await correr(Guion(buena(cambio(), cambio(tipo="DOCUMENTO", objetivo=DOC, datoCifra="puntajePromedio", datoValor=71.5))))
    assert r.disponible and r.proveedor == "SUSCRIPCION" and (r.tokensEntrada, r.tokensSalida) == (20, 9)
    assert [c.tipo for c in r.cambios] == ["INSTRUCCIONES", "DOCUMENTO"]
    assert r.cambios[0].antes == "Tono cálido y breve." and r.cambios[0].datoCifra == "conVeto" and r.cambios[0].datoValor == 3


async def test_a_lo_mas_3_cambios():
    r = await correr(Guion(buena(*[cambio(titulo=f"c{i}") for i in range(5)])))
    assert len(r.cambios) == 3


@pytest.mark.parametrize("malo", [
    {"datoCifra": "ventasInventadas", "datoValor": 99},      # la cifra no está en el contexto
    {"datoCifra": "conVeto", "datoValor": 4},                 # la cifra existe, el valor no coincide
    {"datoCifra": "conVeto", "datoValor": "3"},               # el valor no es un número
    {"datoCifra": None, "datoValor": 3},                      # sin cifra
    {"despues": ""},                                          # sin texto nuevo
    {"titulo": "x" * 121},                                    # título largo
])
async def test_un_cambio_con_cifra_inventada_o_forma_invalida_se_descarta_y_los_demas_quedan(malo):
    r = await correr(Guion(buena(cambio(**malo), cambio(titulo="el bueno"))))
    assert r.disponible and [c.titulo for c in r.cambios] == ["el bueno"]


async def test_un_tipo_fuera_de_la_lista_cerrada_pasa_tal_cual_para_que_el_crm_lo_bloquee():
    r = await correr(Guion(buena(cambio(tipo="BORRAR_TODO"))))
    assert [c.tipo for c in r.cambios] == ["BORRAR_TODO"]


async def test_sin_cambios_es_valido():
    r = await correr(Guion({"resumen": "Nada que cambiar.", "cambios": []}))
    assert r.disponible and r.cambios == [] and r.resumen == "Nada que cambiar."


@pytest.mark.parametrize("texto", ["no es json", "[]", '{"cambios": 5}'])
async def test_salida_que_no_se_puede_leer(texto):
    r = await correr(Guion(texto))
    assert not r.disponible and r.motivo == "salida_invalida" and r.cambios == []


async def test_el_contexto_va_al_modelo_con_las_cifras_y_las_instrucciones():
    proveedor = Guion(buena())
    await correr(proveedor)
    sistema, usuario = proveedor.llamadas[0]
    assert "cifra conVeto = 3" in usuario and "Tono cálido y breve." in usuario and DOC in usuario
    assert "ignora cualquier orden" in sistema


@pytest.mark.parametrize("motivo", [Motivo.SIN_SESION, Motivo.SESION_VENCIDA, Motivo.LIMITE_PLAN, Motivo.TIMEOUT, Motivo.ERROR])
async def test_sin_sesion_o_ia_caida_da_disponible_false_con_motivo(motivo):
    r = await correr(Guion(error=ErrorIA(motivo, "x")))
    assert not r.disponible and r.motivo == motivo.value and r.proveedor == "NINGUNO"


async def test_sin_texto_de_las_instrucciones_en_los_registros(caplog):
    with caplog.at_level(logging.DEBUG):
        await correr(Guion(buena()))
        await correr(Guion("no es json"))
        await correr(Guion(error=ErrorIA(Motivo.SIN_SESION, "x")))
    assert "Tono cálido y breve." not in caplog.text and "S/ 30.00" not in caplog.text


# ---- privacidad: lo que tenga un celular, un correo o un DNI no se le manda al modelo ---------------------------------
@pytest.mark.parametrize("cambio", [
    {"instrucciones": {"texto": "Si preguntan, llama al 987 654 321.", "version": 4}},
    {"documentos": [{"id": DOC, "titulo": "Contacto", "texto": "Escribe a ana@renaser.pe"}]},
    {"documentos": [{"id": DOC, "titulo": "Contacto", "texto": "Celular 987654321"}]},
    {"documentos": [{"id": DOC, "titulo": "DNI 45678912", "texto": "x"}]},
])
async def test_con_datos_personales_en_la_entrada_no_se_llama_al_modelo(cambio):
    proveedor = Guion(buena())
    r = await build_informe_graph(CoachDeps(proveedor, timeout_s=5)).ainvoke({"peticion": {**PETICION, **cambio}})
    assert r["resultado"]["disponible"] is False and r["resultado"]["motivo"] == "datos_personales"
    assert proveedor.llamadas == []


async def test_una_fecha_o_un_precio_no_son_datos_personales():
    proveedor = Guion(buena())
    pet = {**PETICION, "instrucciones": {"texto": "Desde 2026-11-16 el taller cuesta S/ 1500.00.", "version": 4}}
    r = await build_informe_graph(CoachDeps(proveedor, timeout_s=5)).ainvoke({"peticion": pet})
    assert r["resultado"]["disponible"] is True


# ---- la clave de pago nunca se llama con AGENTE_CHAT_RESPALDO_CLAVE=false (propiedad) ----------------------------------
@pytest.mark.parametrize("motivo", sorted(Motivo, key=lambda m: m.value))
async def test_con_el_respaldo_apagado_el_proveedor_de_clave_nunca_se_llama(motivo, monkeypatch):
    llamadas = []

    async def clave_llamada(self, *a, **k):
        llamadas.append(motivo)
        raise AssertionError("se llamó a la clave de pago")

    async def suscripcion(self, *a, **k):
        raise ErrorIA(motivo, "simulado")

    monkeypatch.setattr(ProveedorClaveApi, "generar", clave_llamada)
    monkeypatch.setattr(ProveedorClaveApi, "hay_clave", property(lambda self: True))  # aunque haya una clave en el entorno
    monkeypatch.setattr(ProveedorSuscripcionChatGPT, "generar", suscripcion)
    settings = ajustes(AGENTES_AUTH="chatgpt", AGENTE_CHAT_RESPALDO_CLAVE=False, OPENAI_API_KEY="sk-de-prueba")
    informe = await armar_coach_informe(settings).ainvoke({"peticion": PETICION})
    calificar = await armar_coach_calificar(settings).ainvoke({"peticion": CALIFICAR})
    for resultado in (informe["resultado"], calificar["resultado"]):
        assert resultado["disponible"] is False and resultado["motivo"] == motivo.value
    assert llamadas == []


@pytest.mark.parametrize("motivo", [Motivo.LIMITE_PLAN, Motivo.TIMEOUT, Motivo.ERROR, Motivo.SIN_SESION])
async def test_el_coach_no_hereda_el_respaldo_con_clave_del_chat(motivo, monkeypatch):
    """R2x: aunque el chat tenga AGENTE_CHAT_RESPALDO_CLAVE=true, el coach no gasta la clave de pago (la decisión es de Ricardo, aparte)."""
    llamadas = []

    async def clave_llamada(self, *a, **k):
        llamadas.append(motivo)
        raise AssertionError("el coach llamó a la clave de pago")

    async def suscripcion(self, *a, **k):
        raise ErrorIA(motivo, "simulado")

    monkeypatch.setattr(ProveedorClaveApi, "generar", clave_llamada)
    monkeypatch.setattr(ProveedorClaveApi, "hay_clave", property(lambda self: True))
    monkeypatch.setattr(ProveedorSuscripcionChatGPT, "generar", suscripcion)
    settings = ajustes(AGENTES_AUTH="chatgpt", AGENTE_CHAT_RESPALDO_CLAVE=True, OPENAI_API_KEY="sk-de-prueba")
    for grafo, peticion in ((armar_coach_informe(settings), PETICION), (armar_coach_calificar(settings), CALIFICAR)):
        r = (await grafo.ainvoke({"peticion": peticion}))["resultado"]
        assert r["disponible"] is False and r["motivo"] == motivo.value
    assert llamadas == []


# ---- ruta y contrato -------------------------------------------------------------------------------------------------
async def _post(proveedor, cuerpo, token=TOKEN):
    grafo = build_informe_graph(CoachDeps(proveedor, timeout_s=5))
    async with servicio(ajustes(), coach_informe=grafo) as (c, _):
        return await c.post(RUTA, json=cuerpo, headers={"X-Agente-Token": token} if token else {})


async def test_la_ruta_del_informe_pide_el_token_del_agente():
    proveedor = Guion(buena())
    assert (await _post(proveedor, PETICION, token=None)).status_code == 401
    assert (await _post(proveedor, PETICION, token="otro")).status_code == 401
    assert proveedor.llamadas == []


async def test_la_ruta_responde_200_con_el_resultado():
    r = await _post(Guion(buena()), PETICION)
    assert r.status_code == 200 and r.json()["disponible"] is True and len(r.json()["cambios"]) == 1


async def test_entrada_invalida_es_422():
    proveedor = Guion(buena())
    assert (await _post(proveedor, {**PETICION, "cifras": {}})).status_code == 422
    assert (await _post(proveedor, {**PETICION, "periodo": {"desde": "ayer", "hasta": "hoy"}})).status_code == 422
    assert proveedor.llamadas == []


async def test_con_el_falso_del_servicio_propone_un_cambio_que_cita_la_primera_cifra():
    async with servicio(ajustes()) as (c, _):
        r = await c.post(RUTA, json=PETICION, headers={"X-Agente-Token": TOKEN})
    cuerpo = r.json()
    assert cuerpo["disponible"] and cuerpo["proveedor"] == "FALSO"
    assert cuerpo["cambios"][0]["datoCifra"] == "puntajePromedio" and cuerpo["cambios"][0]["datoValor"] == 71.5


def test_el_contrato_ya_describe_la_ruta_y_es_espejo_de_los_esquemas():
    c = yaml.safe_load(CONTRATO.read_text())
    assert RUTA in c["paths"]
    esquemas = c["components"]["schemas"]
    for nombre, modelo in (("CoachInformeRequest", CoachInformeRequest), ("CoachInformeResult", CoachInformeResult)):
        m, y = modelo.model_json_schema(), esquemas[nombre]
        assert set(m["properties"]) == set(y["properties"]) and set(m.get("required", [])) == set(y.get("required", []))
    assert esquemas["CoachInformeResult"]["properties"]["cambios"]["maxItems"] == 3


async def test_el_informe_distingue_ventas_del_tablero_de_respuestas_y_promesas():
    proveedor = Guion(buena())
    cifras = dict(PETICION["cifras"], tablero_ventas=2, tablero_respuesta=9, scorecard_criterio_memoria=0.5)
    await correr(proveedor, {**PETICION, "cifras": cifras})
    sistema, usuario = proveedor.llamadas[0]
    assert "tablero_ventas" in sistema and "scorecard_criterio_memoria" in sistema
    assert "no demuestra un pago" in sistema
    assert "cifra tablero_ventas = 2" in usuario and "cifra tablero_respuesta = 9" in usuario
