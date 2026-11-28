"""/agent/analisis-proyecto (spec 028): contrato, guardarraíl de números, GRATIS sin ingresos, 422 y nunca 500.
Todo con proveedores falsos: sin red, sin Codex y sin clave."""
from __future__ import annotations

import asyncio
import copy
from pathlib import Path

import pytest
import yaml
from httpx import ASGITransport, AsyncClient

from event_agent.agents.analisis_proyecto import AnalisisProyectoDeps, build_analisis_proyecto_graph, guards
from event_agent.agents.analisis_proyecto.prompts import SYSTEM, render_peticion
from event_agent.api.app import create_app
from event_agent.proveedores import ErrorIA, Motivo, Proveedor, RespuestaIA
from event_agent.proveedores.falso import ProveedorFalso
from event_agent.schemas import (
    LIMITE_ANALISIS,
    AccesoProyecto,
    AnalisisProyectoRequest,
    AnalisisProyectoResult,
    MotivoAnalisis,
    ProveedorAnalisis,
    TipoAlcance,
)
from event_agent.settings import Settings

pytestmark = pytest.mark.anyio

CONTRATO = Path(__file__).resolve().parents[2] / "contracts" / "openapi-agent.yaml"
RUTA = "/agent/analisis-proyecto"


@pytest.fixture
def anyio_backend():
    return "asyncio"


PETICION = {
    "tareaId": "7b0f9f1e-5a8e-4c43-9d77-0a6f6f3a2b11",
    "alcance": {"tipo": "EVENTO", "id": "0b1f2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d", "nombre": "Dirige tu Vida"},
    "periodo": {"desde": "2026-11-02", "hasta": "2026-11-08"},
    "acceso": "PAGO",
    "cifras": {"registros": 120, "inscritos": 45, "pagados": 30, "ingresosPen": 1200.5, "conversionPct": 12.5,
               "interesados": 300},
    "desglose": [{"etiqueta": "Campaña Arequipa", "cifras": {"registros": 80, "visitasLanding": 1500}}],
    "instrucciones": {"texto": "Habla al equipo. Sé breve.", "version": "abc123"},
}


def peticion(**cambios) -> dict:
    p = copy.deepcopy(PETICION)
    p.update(cambios)
    return p


def gratis() -> dict:
    p = peticion(acceso="GRATIS")
    del p["cifras"]["ingresosPen"]
    return p


def req(p: dict) -> AnalisisProyectoRequest:
    return AnalisisProyectoRequest.model_validate(p)


BUENO = ("**Lo que pasó:** hubo 120 registros y 45 inscritos entre el 2 y el 8 de noviembre; 30 pagaron "
         "y los ingresos fueron S/ 1,200.50.\n\n**Lo que preocupa:** la conversión es 12.5 %.\n\n"
         "**Acción sugerida:** reforzar la campaña Arequipa, que trajo 80 registros.")


class Proveedor_:
    """Un proveedor falso que devuelve lo que le pidan, o falla."""

    def __init__(self, texto: str = BUENO, error: Exception | None = None, demora_s: float = 0, **resp):
        self.texto, self.error, self.demora_s, self.resp = texto, error, demora_s, resp
        self.llamadas: list[tuple[str, str]] = []

    async def generar(self, sistema, usuario, *, timeout_s):
        self.llamadas.append((sistema, usuario))
        if self.demora_s:
            await asyncio.sleep(self.demora_s)
        if self.error:
            raise self.error
        return RespuestaIA(self.texto, **{"proveedor": Proveedor.SUSCRIPCION, "modelo": "gpt-6.1-sol",
                                          "esfuerzo": "xhigh", "tokens_entrada": 900, "tokens_salida": 400,
                                          "costo_usd": 0.0, **self.resp})


def cliente(proveedor, timeout_s: float = 900):
    settings = Settings(AGENTES_TIMEOUT_S=timeout_s, AGENT_VAULT_PATH="../vault", DEEPSEEK_API_KEY=None, AGENTES_AUTH="falso")
    grafo = build_analisis_proyecto_graph(AnalisisProyectoDeps(proveedor, timeout_s=timeout_s))
    app = create_app(settings, analisis_proyecto=grafo)
    return AsyncClient(transport=ASGITransport(app=app), base_url="http://t"), app


async def llamar(proveedor, cuerpo: dict | None = None, timeout_s: float = 900):
    c, app = cliente(proveedor, timeout_s)
    async with app.router.lifespan_context(app), c:
        return await c.post(RUTA, json=cuerpo if cuerpo is not None else PETICION)


# ---- Camino feliz y contrato ----------------------------------------------------------------------

async def test_camino_feliz_con_la_suscripcion():
    r = await llamar(Proveedor_())
    assert r.status_code == 200
    b = r.json()
    assert b["disponible"] is True and b["texto"] == BUENO and b["proveedor"] == "SUSCRIPCION" and b["motivo"] is None
    assert b["modelo"] == "gpt-6.1-sol" and b["esfuerzo"] == "xhigh" and (b["tokensEntrada"], b["tokensSalida"]) == (900, 400)
    assert b["costoUsd"] == 0.0
    assert set(b["cifrasCitadas"]) == {"registros", "inscritos", "pagados", "ingresosPen", "conversionPct"}


async def test_el_respaldo_se_ve_en_proveedor_y_motivo():
    r = await llamar(Proveedor_(proveedor=Proveedor.CLAVE_API, modelo="deepseek-flash", esfuerzo=None, costo_usd=None,
                                motivo=Motivo.LIMITE_PLAN))
    b = r.json()
    assert (b["disponible"], b["proveedor"], b["motivo"], b["modelo"]) == (True, "CLAVE_API", "limite_plan", "deepseek-flash")


async def test_el_prompt_lleva_las_instrucciones_las_cifras_y_el_desglose():
    p = Proveedor_()
    await llamar(p)
    sistema, usuario = p.llamadas[0]
    assert "Habla al equipo. Sé breve." in usuario and "Campaña Arequipa" in usuario and "1200.5" in usuario
    assert "2026-11-02" in usuario and "2026-11-08" in usuario and "PAGO" in usuario
    assert "NO inventes" in sistema and str(LIMITE_ANALISIS) in sistema


async def test_el_proveedor_falso_cita_solo_cifras_del_pedido():
    r = req(PETICION)
    resp = await ProveedorFalso().generar(SYSTEM, render_peticion(r), timeout_s=1)
    assert guards.numeros_inventados(resp.texto, r) == []
    graph = build_analisis_proyecto_graph(AnalisisProyectoDeps(ProveedorFalso(), 5))
    salida = await graph.ainvoke({"peticion": r.model_dump(mode="json")})
    assert salida["resultado"]["disponible"] is True
    assert (resp.proveedor, salida["resultado"]["proveedor"]) == (Proveedor.FALSO, "FALSO")  # nunca se hace pasar por la clave


# ---- Guardarraíl de números ---------------------------------------------------------------------

@pytest.mark.parametrize("texto", [
    "Hubo 120 registros.",
    "Hubo 1 200.50 de ingresos",       # S/ 1 200.50 con espacio
    "Ingresos: S/ 1,200.50.",
    "Ingresos: S/ 1.200,50.",
    "Ingresos: S/1200.5",
    "La conversión fue 12.5%.",
    "La conversión fue 12,5 %.",
    "Llegamos a 1,500 visitas y 1 500 visitas y 1500 visitas.",
    "Del 2 al 8 de noviembre de 2026 (2026-11-02).",
    "1. Revisar la campaña de 80 registros.",
])
def test_numeros_que_si_estan_en_las_cifras(texto):
    assert guards.numeros_inventados(texto, req(PETICION)) == []


@pytest.mark.parametrize("texto,inventado", [
    ("Hubo 121 registros.", "121"),
    ("Subió 15 % frente a la semana pasada.", "15"),
    ("Ingresos de S/ 1,300.00.", "1,300.00"),
    ("Fueron 5 400 personas.", "5 400"),
    ("Tuvimos 1,250 registros.", "1,250"),
])
def test_numero_inventado_se_detecta(texto, inventado):
    assert guards.numeros_inventados(texto, req(PETICION)) == [inventado]


async def test_un_numero_inventado_da_salida_invalida_con_el_uso():
    r = await llamar(Proveedor_("**Lo que pasó:** hubo 999 registros."))
    b = r.json()
    assert r.status_code == 200
    assert (b["disponible"], b["texto"], b["motivo"], b["proveedor"]) == (False, "", "salida_invalida", "NINGUNO")
    assert b["tokensEntrada"] == 900 and b["modelo"] == "gpt-6.1-sol"  # esa llamada gastó cupo: el uso se informa


async def test_texto_demasiado_largo_o_vacio_es_salida_invalida():
    for texto in ("a" * (LIMITE_ANALISIS + 1), "   "):
        b = (await llamar(Proveedor_(texto))).json()
        assert (b["disponible"], b["motivo"]) == (False, "salida_invalida")


# ---- Pago y gratis ----------------------------------------------------------------------------

@pytest.mark.parametrize("texto", [
    "**Lo que pasó:** hubo 120 registros y los ingresos fueron buenos.",
    "**Lo que pasó:** hubo 120 registros y S/ 10.",
    "**Acción sugerida:** revisar las ventas.",
])
async def test_gratis_no_puede_hablar_de_ingresos(texto):
    b = (await llamar(Proveedor_(texto), gratis())).json()
    assert (b["disponible"], b["motivo"]) == (False, "salida_invalida")


async def test_gratis_sin_ingresos_pasa_y_el_prompt_lo_prohibe():
    p = Proveedor_("**Lo que pasó:** hubo 120 registros y 45 inscritos.\n\n**Acción sugerida:** insistir con los interesados.")
    b = (await llamar(p, gratis())).json()
    assert b["disponible"] is True
    assert "NO hables de ingresos" in p.llamadas[0][1] and "GRATUITO" in p.llamadas[0][1]


async def test_pago_puede_hablar_de_ingresos():
    b = (await llamar(Proveedor_())).json()  # BUENO habla de ingresos y de S/ 1,200.50
    assert b["disponible"] is True and "ingresosPen" in b["cifrasCitadas"]


# ---- 422 --------------------------------------------------------------------------------------------

async def test_sin_cifras_es_422():
    assert (await llamar(Proveedor_(), peticion(cifras={}))).status_code == 422


async def test_periodo_al_reves_es_422():
    assert (await llamar(Proveedor_(), peticion(periodo={"desde": "2026-11-08", "hasta": "2026-11-02"}))).status_code == 422


async def test_periodo_de_un_dia_vale():
    assert (await llamar(Proveedor_(), peticion(periodo={"desde": "2026-11-02", "hasta": "2026-11-02"}))).status_code == 200


@pytest.mark.parametrize("cambio", [{"acceso": "OTRO"}, {"tareaId": "no-es-uuid"}, {"cifras": {"x": "mucho"}}])
async def test_entrada_mal_formada_es_422(cambio):
    assert (await llamar(Proveedor_(), peticion(**cambio))).status_code == 422


async def test_la_entrada_que_no_cumple_no_llama_al_proveedor():
    p = Proveedor_()
    await llamar(p, peticion(cifras={}))
    assert p.llamadas == []


# ---- Nunca un 500 -----------------------------------------------------------------------------------

# `saturado` es solo del chat de ventas (spec 041): la cola de admisión del analista no existe.
@pytest.mark.parametrize("motivo", [m for m in Motivo if m is not Motivo.SATURADO])
async def test_cada_error_del_proveedor_es_200_con_su_motivo(motivo):
    r = await llamar(Proveedor_(error=ErrorIA(motivo, "detalle")))
    b = r.json()
    assert r.status_code == 200 and (b["disponible"], b["texto"], b["proveedor"], b["motivo"]) == (False, "", "NINGUNO", motivo.value)


async def test_un_proveedor_que_explota_es_200_error():
    r = await llamar(Proveedor_(error=RuntimeError("boom")))
    assert r.status_code == 200 and r.json()["motivo"] == "error"


async def test_el_tope_total_responde_timeout_sin_500():
    r = await llamar(Proveedor_(demora_s=5), timeout_s=0.3)
    assert r.status_code == 200 and (r.json()["disponible"], r.json()["motivo"]) == (False, "timeout")


async def test_el_grafo_que_falla_es_200_error():
    class Roto:
        async def ainvoke(self, *a, **k):
            raise RuntimeError("grafo roto")

    settings = Settings(AGENT_VAULT_PATH="../vault", DEEPSEEK_API_KEY=None, AGENTES_AUTH="falso")
    app = create_app(settings, analisis_proyecto=Roto())
    async with app.router.lifespan_context(app), AsyncClient(transport=ASGITransport(app=app), base_url="http://t") as c:
        r = await c.post(RUTA, json=PETICION)
    assert r.status_code == 200 and r.json()["motivo"] == "error"


# ---- Candado: dos tareas a la vez no corren dos Codex ----------------------------------------------

async def test_dos_peticiones_a_la_vez_se_atienden_de_una_en_una(tmp_path):
    """Con la suscripción real el candado vive en el proveedor (ver test_proveedores); aquí se prueba que la
    ruta, sin candado propio, lo respeta: dos peticiones concurrentes no se pisan si el proveedor las serializa."""
    activo, maximo = 0, 0
    candado = asyncio.Lock()

    class Serializado:
        async def generar(self, sistema, usuario, *, timeout_s):
            nonlocal activo, maximo
            async with candado:
                activo += 1
                maximo = max(maximo, activo)
                await asyncio.sleep(0.1)
                activo -= 1
            return RespuestaIA(BUENO, Proveedor.SUSCRIPCION)

    c, app = cliente(Serializado())
    async with app.router.lifespan_context(app), c:
        rs = await asyncio.gather(*(c.post(RUTA, json=PETICION) for _ in range(3)))
    assert all(r.json()["disponible"] for r in rs) and maximo == 1


# ---- El esquema es espejo del contrato ----------------------------------------------------------------

def _yaml():
    return yaml.safe_load(CONTRATO.read_text())


def test_el_contrato_ya_describe_la_ruta():
    assert RUTA in _yaml()["paths"]


def test_el_resultado_es_espejo_del_yaml():
    s = _yaml()["components"]["schemas"]["AnalisisProyectoResult"]
    modelo = AnalisisProyectoResult.model_json_schema()
    assert set(modelo["properties"]) == set(s["properties"])
    # En el contrato son obligatorios los seis; en Pydantic los que tienen valor por defecto no se marcan.
    assert set(modelo["required"]) <= set(s["required"]) and {"disponible", "proveedor"} <= set(modelo["required"])
    assert [e.value for e in ProveedorAnalisis] == s["properties"]["proveedor"]["enum"]
    assert [e.value for e in MotivoAnalisis] == [m for m in s["properties"]["motivo"]["enum"] if m]
    assert modelo["properties"]["texto"]["maxLength"] == s["properties"]["texto"]["maxLength"]


def test_la_peticion_es_espejo_del_yaml():
    s = _yaml()["components"]["schemas"]
    m = AnalisisProyectoRequest.model_json_schema()
    c = s["AnalisisProyectoRequest"]
    assert set(m["properties"]) == set(c["properties"]) and set(m["required"]) == set(c["required"])
    defs = m["$defs"]
    assert defs["AlcanceAnalisis"]["properties"]["nombre"]["maxLength"] == c["properties"]["alcance"]["properties"]["nombre"]["maxLength"]
    assert defs["InstruccionesAnalisis"]["properties"]["texto"]["maxLength"] == c["properties"]["instrucciones"]["properties"]["texto"]["maxLength"]
    assert defs["InstruccionesAnalisis"]["properties"]["version"]["maxLength"] == c["properties"]["instrucciones"]["properties"]["version"]["maxLength"]
    assert defs["TipoAlcance"]["enum"] == c["properties"]["alcance"]["properties"]["tipo"]["enum"]
    assert defs["AccesoProyecto"]["enum"] == c["properties"]["acceso"]["enum"]
    assert [t.value for t in TipoAlcance] == c["properties"]["alcance"]["properties"]["tipo"]["enum"]
    assert [a.value for a in AccesoProyecto] == c["properties"]["acceso"]["enum"]


# --- El proveedor falso imita un reporte que pasa el Validador del CRM (lo usa la e2e con Playwright).

async def test_falso_nombra_alcance_y_semana_y_habla_de_ingresos_en_pago():
    r = await ProveedorFalso().generar(SYSTEM, render_peticion(req(peticion())), timeout_s=5)
    assert "Semana del 2026-11-02 al 2026-11-08 de Dirige tu Vida" in r.texto
    assert "ingresos" in r.texto.lower()
    assert guards._problema(r.texto, req(peticion())) is None


async def test_falso_en_gratuito_no_habla_de_dinero():
    p = gratis()
    r = await ProveedorFalso().generar(SYSTEM, render_peticion(req(p)), timeout_s=5)
    assert "Dirige tu Vida" in r.texto
    assert "ingreso" not in r.texto.lower() and "S/" not in r.texto
    assert guards._problema(r.texto, req(p)) is None


def test_prompt_pide_nombrar_alcance_y_semana():
    assert "nombra el alcance EXACTAMENTE" in SYSTEM
    assert "«ingresos»" in render_peticion(req(peticion()))
