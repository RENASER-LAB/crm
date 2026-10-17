"""/agent/corregir-flyer: el chat del flyer (specs/003, historia 7, T063). Todo con un modelo falso:
sin red, sin clave, sin gastar créditos."""
import asyncio
from pathlib import Path

import pytest
import yaml
from httpx import ASGITransport, AsyncClient
from langchain_core.messages import AIMessage, HumanMessage

from event_agent.agents.corregir_flyer import CorregirFlyerDeps, build_corregir_flyer_graph
from event_agent.agents.corregir_flyer.corrector import CorreccionModelo, CorrectorFlyerApagado
from event_agent.agents.redactar_flyer.modelo import FlyerModelo
from event_agent.agents.redactar_flyer.redactor import SalidaSinEstructura, Tokens
from event_agent.api.app import create_app
from event_agent.schemas import CorregirFlyerRequest, CorregirFlyerResult
from event_agent.settings import Settings

pytestmark = pytest.mark.anyio

CONTRATO = Path(__file__).resolve().parents[2] / "contracts" / "openapi-agent.yaml"
FRAGMENTOS = [
    path
    for estado in ("", "Draft", "Ready", "Done")
    if (path := Path(__file__).resolve().parents[2] / "specs" / estado
        / "003-flyers-de-campana/contracts/agent-corregir-flyer.yaml").is_file()
]
assert len(FRAGMENTOS) == 1, "Debe existir una sola versión del contrato de la spec 003"
FRAGMENTO = FRAGMENTOS[0]
RUTA = "/agent/corregir-flyer"


@pytest.fixture
def anyio_backend():
    return "asyncio"


BASE = dict(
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
CORTO = {**BASE, "titular": "Resuelves todo", "titular_acento": "menos lo tuyo"}
LARGO = {**BASE, "titular": "Llevas muchos años resolviendo", "titular_acento": "lo de todos menos lo tuyo"}

PETICION = {
    "angulo": "ESPEJO",
    "contenido": {
        "antetitulo": "SESIÓN PRIVADA", "titular": "Resuelves lo de todos", "titularAcento": "y lo tuyo espera",
        "bajada": "Una tarde para mirar tus prioridades con calma.", "pregunta": None, "etiquetas": ["MENTE", "RUMBO"],
        "puntos": ["Tus prioridades, claras y por escrito"], "accion": "RESERVA TU LUGAR", "pie": None, "notaMargen": None,
    },
    "fotoIdeal": "Retrato de medio cuerpo, mirando a cámara, con luz natural.",
    "instruccion": "Haz el titular más corto",
    "evento": {"nombre": "Dirige tu Vida", "info": ["Dura cuatro horas."]},
    "dias": [{"fecha": "2026-10-10", "inicio": "17:00", "sede": "Auditorio Umacollo"}],
    "marca": {"nombre": "RENASER"},
    "ponente": "Ana Torres",
    "titularMaxPalabras": 8,
}


def cambio(flyer: dict, respuesta: str = "Acorté el titular.") -> dict:
    return {"tipo": "CAMBIO", "respuesta": respuesta, "flyer": flyer}


class CorrectorFalso:
    """Devuelve, en orden, cada salida de la lista (un dict, o una excepción para lanzarla)."""

    def __init__(self, *salidas, tokens=Tokens(1000, 600, 300), demora_s: float = 0):
        self.salidas, self.tokens, self.demora_s = list(salidas), tokens, demora_s
        self.llamadas: list[list] = []

    async def corregir(self, mensajes):
        self.llamadas.append(list(mensajes))
        if self.demora_s:
            await asyncio.sleep(self.demora_s)
        s = self.salidas[min(len(self.llamadas), len(self.salidas)) - 1]
        if isinstance(s, Exception):
            raise s
        flyer = s.get("flyer")
        return CorreccionModelo(tipo=s["tipo"], respuesta=s["respuesta"],
                                flyer=FlyerModelo(**flyer) if flyer else None), self.tokens


def _app(corrector, budget: float = 45.0):
    settings = Settings(AGENT_FLYER_BUDGET_S=budget, AGENT_VAULT_PATH="../vault")
    grafo = build_corregir_flyer_graph(CorregirFlyerDeps(corrector, "deepseek-flash"))
    return create_app(settings, corregir_flyer=grafo)


async def _post(app, body=PETICION):
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://t") as c:
            return await c.post(RUTA, json=body)


# ------------------------------------------------------------------ contrato --

def test_peticion_y_resultado_espejo_del_yaml_y_del_fragmento_de_la_spec():
    for archivo in (CONTRATO, FRAGMENTO):
        post = yaml.safe_load(archivo.read_text())["paths"][RUTA]["post"]
        pedido = post["requestBody"]["content"]["application/json"]["schema"]
        respuesta = post["responses"]["200"]["content"]["application/json"]["schema"]
        assert set(pedido["properties"]) == set(CorregirFlyerRequest.model_fields), archivo
        assert set(respuesta["properties"]) == set(CorregirFlyerResult.model_fields), archivo
        assert respuesta["properties"]["tipo"]["enum"] == ["CAMBIO", "RESPUESTA", "NO_PERMITIDO"]
        contenido = CorregirFlyerResult.model_fields["contenido"].annotation.__args__[0]
        assert set(respuesta["properties"]["contenido"]["properties"]) == set(contenido.model_fields)


# ------------------------------------------------------------------- tipos --

async def test_un_cambio_sale_con_su_contenido_su_respuesta_y_el_uso():
    corrector = CorrectorFalso(cambio(CORTO))
    body = (await _post(_app(corrector))).json()

    assert body["disponible"] is True and body["tipo"] == "CAMBIO"
    assert body["respuesta"] == "Acorté el titular."
    assert body["contenido"]["titular"] == "Resuelves todo" and body["contenido"]["titularAcento"] == "menos lo tuyo"
    assert body["contenido"]["bajada"] == PETICION["contenido"]["bajada"]
    assert body["fotoIdeal"].startswith("Retrato") and body["titularSobra"] is None
    assert body["uso"] == {"modelo": "deepseek-flash", "tokensEntrada": 1000, "tokensEntradaCache": 600, "tokensSalida": 300}
    peticion = corrector.llamadas[0][1].content
    assert "<instruccion>\nHaz el titular más corto\n</instruccion>" in peticion
    assert '"titular_acento": "y lo tuyo espera"' in peticion and "Dura cuatro horas." in peticion
    assert "ÁNGULO DE ESTA VERSIÓN (no cambia): El espejo" in peticion


async def test_una_pregunta_se_contesta_sin_contenido():
    body = (await _post(_app(CorrectorFalso({"tipo": "RESPUESTA", "respuesta": "Está claro y directo."})),
                        {**PETICION, "instruccion": "¿Qué te parece?"})).json()
    assert body["disponible"] is True and body["tipo"] == "RESPUESTA"
    assert body["respuesta"] == "Está claro y directo." and body["contenido"] is None
    assert body["uso"]["tokensEntrada"] == 1000


async def test_lo_que_no_se_cambia_aqui_es_no_permitido_con_su_explicacion():
    salida = {"tipo": "NO_PERMITIDO", "respuesta": "Los cupos se cambian en la pantalla del flyer.",
              "flyer": CORTO}
    body = (await _post(_app(CorrectorFalso(salida)), {**PETICION, "instruccion": "Pon que quedan 10 cupos"})).json()
    assert body["disponible"] is True and body["tipo"] == "NO_PERMITIDO"
    assert body["respuesta"] == "Los cupos se cambian en la pantalla del flyer."
    # Aunque el modelo mande un flyer, sin CAMBIO no sale contenido.
    assert body["contenido"] is None


@pytest.mark.parametrize("instruccion, codigo", [
    ("Pon la fecha: sábado 17 de octubre", "Las fechas y las horas"),
    ("Agrega que empieza a las 5 pm", "Las fechas y las horas"),
    ("Pon el WhatsApp 987 654 321 en el pie", "no lleva teléfonos"),
    ("Agrega www.renaser.pe", "no lleva teléfonos"),
    ("Que diga que es en el Auditorio Umacollo", "La sede la pinta el sistema"),
])
async def test_una_fecha_un_contacto_o_la_sede_pedidos_son_no_permitido_sin_llamar_al_modelo(instruccion, codigo):
    corrector = CorrectorFalso(cambio(CORTO))
    body = (await _post(_app(corrector), {**PETICION, "instruccion": instruccion})).json()
    assert body["disponible"] is True and body["tipo"] == "NO_PERMITIDO"
    assert codigo in body["respuesta"] and "Sí puedo cambiar el texto" in body["respuesta"]
    assert body["contenido"] is None and body["uso"] is None
    assert corrector.llamadas == []


# ---------------------------------------------------------------- barreras --

async def test_un_cambio_que_mete_una_fecha_vuelve_al_modelo_y_acaba_en_no_permitido():
    con_fecha = cambio({**CORTO, "bajada": "Te esperamos el sábado 17 de octubre."})
    corrector = CorrectorFalso(con_fecha, {"tipo": "NO_PERMITIDO", "respuesta": "La fecha la pone el sistema."})
    body = (await _post(_app(corrector), {**PETICION, "instruccion": "Di cuándo es"})).json()

    assert body["tipo"] == "NO_PERMITIDO" and body["respuesta"] == "La fecha la pone el sistema."
    pedido = corrector.llamadas[1][-1]
    assert isinstance(corrector.llamadas[1][-2], AIMessage) and isinstance(pedido, HumanMessage)
    assert "Quita las fechas y horas" in pedido.content and "responde con tipo NO_PERMITIDO" in pedido.content
    assert body["uso"]["tokensEntrada"] == 2000


async def test_si_insiste_solo_con_lo_prohibido_sale_no_permitido_con_la_explicacion_fija_y_el_uso():
    malo = cambio({**CORTO, "pie": "Llama al 987 654 321"})
    corrector = CorrectorFalso(malo, malo, malo)
    body = (await _post(_app(corrector), {**PETICION, "instruccion": "Pon un número para llamar"})).json()

    assert len(corrector.llamadas) == 3
    assert body["disponible"] is True and body["tipo"] == "NO_PERMITIDO"
    assert "no lleva teléfonos" in body["respuesta"] and body["contenido"] is None
    assert body["uso"]["tokensEntrada"] == 3000


async def test_las_guardas_del_redactor_corrigen_en_el_reintento():
    corrector = CorrectorFalso(cambio({**CORTO, "bajada": "Una tarde para ti, te esperamos!"}), cambio(CORTO))
    body = (await _post(_app(corrector))).json()
    assert body["disponible"] is True and body["tipo"] == "CAMBIO"
    assert "signos de exclamación" in corrector.llamadas[1][-1].content


async def test_si_queda_otra_falta_no_esta_disponible_pero_el_uso_va():
    malo = cambio({**CORTO, "bajada": "Una tarde para ti, te esperamos!"})
    body = (await _post(_app(CorrectorFalso(malo, malo, malo)))).json()
    assert body["disponible"] is False and body["motivo"] == "barreras:exclamacion"
    assert body["contenido"] is None and body["uso"]["tokensEntrada"] == 3000


async def test_un_cambio_que_deja_el_flyer_igual_vuelve_al_modelo():
    corrector = CorrectorFalso(cambio(BASE), cambio(CORTO))
    body = (await _post(_app(corrector))).json()
    assert body["tipo"] == "CAMBIO" and body["contenido"]["titular"] == "Resuelves todo"
    assert "El flyer quedó igual" in corrector.llamadas[1][-1].content


async def test_sin_respuesta_o_sin_flyer_vuelve_al_modelo():
    corrector = CorrectorFalso({"tipo": "CAMBIO", "respuesta": "  ", "flyer": None}, cambio(CORTO))
    body = (await _post(_app(corrector))).json()
    assert body["tipo"] == "CAMBIO"
    pedido = corrector.llamadas[1][-1].content
    assert "Falta la respuesta" in pedido and "va el flyer completo" in pedido


async def test_el_titular_largo_se_acorta_y_tras_dos_intentos_sale_con_titular_sobra():
    medio = {**BASE, "titular": "Llevas años resolviendo", "titular_acento": "lo de todos menos lo tuyo"}
    corrector = CorrectorFalso(cambio(LARGO), cambio(medio), cambio(LARGO))
    body = (await _post(_app(corrector), {**PETICION, "instruccion": "Hazlo más personal"})).json()

    assert len(corrector.llamadas) == 3
    assert "10 palabras y el techo es 8" in corrector.llamadas[1][-1].content
    assert body["disponible"] is True and body["tipo"] == "CAMBIO"
    assert body["titularSobra"] == 1 and body["contenido"]["titular"] == "Llevas años resolviendo"


async def test_salida_sin_estructura_cuenta_como_intento_y_sus_tokens_se_suman():
    corrector = CorrectorFalso(SalidaSinEstructura("json roto", Tokens(500, 0, 50)), cambio(CORTO))
    body = (await _post(_app(corrector))).json()
    assert body["tipo"] == "CAMBIO"
    assert body["uso"]["tokensEntrada"] == 1500 and body["uso"]["tokensSalida"] == 350


# ------------------------------------------------------------ nunca un 500 --

async def test_nunca_500_tiempo_agotado_modelo_caido_o_apagado():
    agotado = (await _post(_app(CorrectorFalso(cambio(CORTO), demora_s=2), budget=0.2))).json()
    assert agotado["disponible"] is False and agotado["motivo"] == "tiempo_agotado" and agotado["uso"] is None

    caido = (await _post(_app(CorrectorFalso(RuntimeError("boom"))))).json()
    assert caido["disponible"] is False and caido["motivo"] == "modelo_no_disponible"
    assert caido["uso"]["modelo"] == "deepseek-flash" and caido["uso"]["tokensEntrada"] is None

    apagado = (await _post(_app(CorrectorFlyerApagado("falta DEEPSEEK_API_KEY")))).json()
    assert apagado["disponible"] is False and apagado["motivo"] == "modelo_apagado" and apagado["uso"] is None


async def test_sin_nombre_de_evento_no_llama_al_modelo():
    corrector = CorrectorFalso(cambio(CORTO))
    body = (await _post(_app(corrector), {**PETICION, "evento": {"nombre": " ", "info": []}})).json()
    assert body["disponible"] is False and body["motivo"] == "sin_evento" and body["uso"] is None
    assert corrector.llamadas == []


@pytest.mark.parametrize("cambios", [
    {"instruccion": ""},
    {"instruccion": "x" * 501},
    {"titularMaxPalabras": 1},
    {"contenido": {**PETICION["contenido"], "titular": "x" * 46}},
])
async def test_peticion_invalida_es_422(cambios):
    app = _app(CorrectorFalso(cambio(CORTO)))
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://t") as c:
            r = await c.post(RUTA, json={**PETICION, **cambios})
    assert r.status_code == 422
