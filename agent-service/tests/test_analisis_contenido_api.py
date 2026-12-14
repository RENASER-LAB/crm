"""/agent/analisis-contenido (spec 050): ruta, grafo, imágenes, proveedor sin clave pagada, 200 siempre y logs sin datos.
Todo con proveedores falsos o un Codex de mentira: sin red, sin la sesión real y sin gastar ninguna clave."""
from __future__ import annotations

import asyncio
import base64
import copy
import json
import logging
import stat
import sys
import textwrap
from pathlib import Path

import pytest
from httpx import ASGITransport, AsyncClient

from event_agent.agents import registry
from event_agent.agents.analisis_contenido import AnalisisContenidoDeps, build_analisis_contenido_graph
from event_agent.api.app import create_app
from event_agent.proveedores import ErrorIA, Motivo, Proveedor, RespuestaIA, crear_proveedor, crear_proveedor_contenido, crear_suscripcion
from event_agent.proveedores.clave_api import ProveedorClaveApi
from event_agent.proveedores.falso_contenido import MARCA_NUMERO_INVENTADO, ProveedorFalsoContenido
from event_agent.proveedores.seleccion import ProveedorConRespaldo
from event_agent.proveedores.suscripcion_chatgpt import ProveedorSuscripcionChatGPT
from event_agent.settings import Settings
from tests.test_analisis_contenido_guards import BUENA, PETICION

pytestmark = pytest.mark.anyio
RUTA = "/agent/analisis-contenido"
PNG = b"\x89PNG\r\n\x1a\n" + b"\0" * 20


@pytest.fixture
def anyio_backend():
    return "asyncio"


@pytest.fixture(autouse=True)
def entorno_limpio(monkeypatch):
    for v in ("DEEPSEEK_API_KEY", "ANTHROPIC_API_KEY", "OPENAI_API_KEY", "CODEX_API_KEY", "AGENTES_AUTH"):
        monkeypatch.delenv(v, raising=False)


def peticion(**cambios) -> dict:
    p = copy.deepcopy(PETICION)
    p.update(cambios)
    return p


def con_imagen(p: dict, i: int, tipo="image/png", datos=PNG) -> dict:
    p["publicaciones"][i]["imagen"] = {"tipo": tipo, "base64": base64.b64encode(datos).decode()}
    return p


class Grabador:
    """Un proveedor que anota lo que recibe y responde con `texto`."""

    def __init__(self, texto: str | None = None, error: Exception | None = None):
        self.texto, self.error, self.llamadas = texto or json.dumps(BUENA), error, []

    async def generar(self, sistema, usuario, *, timeout_s, imagenes=None):
        self.llamadas.append({"sistema": sistema, "usuario": usuario, "imagenes": list(imagenes or []), "timeout": timeout_s})
        if self.error:
            raise self.error
        return RespuestaIA(texto=self.texto, proveedor=Proveedor.SUSCRIPCION, modelo="m", esfuerzo="xhigh", tokens_entrada=1, tokens_salida=2)


def app_con(proveedor, **ajustes):
    s = Settings(AGENTES_AUTH="falso", DEEPSEEK_API_KEY=None, **ajustes)
    grafo = build_analisis_contenido_graph(AnalisisContenidoDeps(proveedor, timeout_s=5))
    return create_app(s, analisis_contenido=grafo), s


async def llamar(app, cuerpo):
    async with app.router.lifespan_context(app):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://t") as c:
            return await c.post(RUTA, json=cuerpo)


# ---- Contrato -------------------------------------------------------------------------------------
async def test_responde_la_forma_del_contrato():
    r = await llamar(app_con(Grabador())[0], con_imagen(peticion(), 0))
    assert r.status_code == 200
    j = r.json()
    assert set(j) == {"disponible", "motivo", "mejores", "peores", "acciones", "suposiciones", "imagenesVistas", "proveedor",
                      "modelo", "esfuerzo", "tokensEntrada", "tokensSalida"}
    assert j["disponible"] and j["motivo"] is None and j["proveedor"] == "SUSCRIPCION" and j["imagenesVistas"] == 1
    assert j["mejores"][0] == {"texto": BUENA["mejores"][0]["texto"], "refs": ["P1"]}


@pytest.mark.parametrize("cambio", [{"publicaciones": []}, {"red": "X"}, {"desde": "2027-01-01"}, {"explicacionId": "no"}])
async def test_422_solo_si_la_entrada_no_vale(cambio):
    assert (await llamar(app_con(Grabador())[0], peticion(**cambio))).status_code == 422


# ---- Imágenes -------------------------------------------------------------------------------------
async def test_las_imagenes_buenas_llegan_al_proveedor_y_las_malas_se_descartan():
    g = Grabador()
    p = con_imagen(peticion(), 0)
    p["publicaciones"][1]["imagen"] = {"tipo": "image/png", "base64": base64.b64encode(b"no soy un png").decode()}
    j = (await llamar(app_con(g)[0], p)).json()
    assert j["disponible"] and j["imagenesVistas"] == 1
    assert [i.datos for i in g.llamadas[0]["imagenes"]] == [PNG]
    assert "en este orden: P1" in g.llamadas[0]["usuario"]


async def test_sin_imagenes_buenas_el_analisis_sigue_y_lo_dice():
    g = Grabador()
    p = peticion()
    p["publicaciones"][0]["imagen"] = {"tipo": "image/gif", "base64": "R0lGOA=="}
    p["publicaciones"][1]["imagen"] = {"tipo": None, "base64": None}
    j = (await llamar(app_con(g)[0], p)).json()
    assert j["disponible"] and j["imagenesVistas"] == 0 and g.llamadas[0]["imagenes"] == []
    assert "No hay imágenes" in g.llamadas[0]["usuario"]


# ---- Siempre 200 ----------------------------------------------------------------------------------
@pytest.mark.parametrize("motivo", [Motivo.SIN_SESION, Motivo.SESION_VENCIDA, Motivo.LIMITE_PLAN, Motivo.TIMEOUT, Motivo.ERROR,
                                    Motivo.MODELO_NO_DISPONIBLE])
async def test_si_el_proveedor_falla_200_con_su_motivo(motivo):
    r = await llamar(app_con(Grabador(error=ErrorIA(motivo, "detalle")))[0], peticion())
    assert r.status_code == 200
    assert (r.json()["disponible"], r.json()["motivo"], r.json()["proveedor"]) == (False, motivo.value, "NINGUNO")


async def test_un_motivo_que_el_contrato_no_conoce_es_error():
    j = (await llamar(app_con(Grabador(error=ErrorIA(Motivo.SATURADO)))[0], peticion())).json()
    assert (j["disponible"], j["motivo"]) == (False, "error")


async def test_un_proveedor_que_revienta_no_da_500():
    r = await llamar(app_con(Grabador(error=RuntimeError("boom")))[0], peticion())
    assert r.status_code == 200 and r.json()["motivo"] == "error"


async def test_salida_invalida_trae_el_uso():
    j = (await llamar(app_con(Grabador(texto="no es json"))[0], con_imagen(peticion(), 0))).json()
    assert (j["disponible"], j["motivo"], j["tokensSalida"], j["imagenesVistas"]) == (False, "salida_invalida", 2, 1)


async def test_el_tope_de_tiempo_da_timeout():
    class Lento:
        async def generar(self, *a, **k):
            await asyncio.sleep(5)

    app, _ = app_con(Lento(), AGENTES_TIMEOUT_S=0.1)
    j = (await llamar(app, peticion())).json()
    assert (j["disponible"], j["motivo"]) == (False, "timeout")


# ---- Falso de punta a punta -------------------------------------------------------------------------
async def test_con_el_falso_todo_el_camino_funciona_y_la_marca_provoca_el_bloqueo():
    app = create_app(Settings(AGENTES_AUTH="falso", DEEPSEEK_API_KEY=None))
    ok = (await llamar(app, peticion())).json()
    assert ok["disponible"] and ok["proveedor"] == "FALSO" and ok["mejores"][0]["refs"] == ["P1"]
    p = peticion()
    p["publicaciones"][0]["texto"] += f" {MARCA_NUMERO_INVENTADO}"
    malo = (await llamar(create_app(Settings(AGENTES_AUTH="falso", DEEPSEEK_API_KEY=None)), p)).json()
    assert (malo["disponible"], malo["motivo"]) == (False, "salida_invalida")


# ---- Logs sin datos --------------------------------------------------------------------------------
async def test_los_logs_no_llevan_textos_ni_cuentas(caplog):
    caplog.set_level(logging.DEBUG)
    p = peticion(cuenta="@cuenta_secreta")
    p["publicaciones"][0]["texto"] = "TEXTO-SECRETO-DE-LA-PUBLICACION"
    for proveedor in (Grabador(), Grabador(texto="MODELO-DICE-ALGO-RARO"), Grabador(error=ErrorIA(Motivo.ERROR, "TEXTO-SECRETO-DE-LA-PUBLICACION")),
                      Grabador(error=RuntimeError("TEXTO-SECRETO-DE-LA-PUBLICACION"))):
        await llamar(app_con(proveedor)[0], p)
    registro = "\n".join(r.getMessage() + str(r.exc_info) for r in caplog.records)
    assert "analisis_contenido" in registro
    for secreto in ("TEXTO-SECRETO", "cuenta_secreta", "MODELO-DICE", "Último cupo"):
        assert secreto not in registro


# ---- NUNCA la clave pagada --------------------------------------------------------------------------
def codex_que(carpeta: Path, cuerpo: str) -> str:
    ruta = carpeta / "codex"
    ruta.write_text(f"#!{sys.executable}\nimport sys, json\nsys.stdin.read()\n" + textwrap.dedent(cuerpo))
    ruta.chmod(ruta.stat().st_mode | stat.S_IXUSR)
    return str(ruta)


def ajustes(tmp_path: Path, auth: str, **extra) -> Settings:
    home = tmp_path / "home"
    home.mkdir(exist_ok=True)
    (home / "auth.json").write_text(json.dumps({"auth_mode": "chatgpt", "tokens": {"refresh_token": "r"}}))
    return Settings(AGENTES_AUTH=auth, AGENTES_CODEX_HOME=str(home), AGENTES_CODEX_BIN=extra.pop("bin", "codex"), **extra)


def usar_la_clave_es_un_error(monkeypatch):
    async def prohibido(*a, **k):
        raise AssertionError("se usó la clave de API pagada")

    monkeypatch.setattr(ProveedorClaveApi, "generar", prohibido)


async def test_con_apikey_responde_sin_sesion_y_no_gasta_la_clave(monkeypatch):
    usar_la_clave_es_un_error(monkeypatch)
    s = Settings(AGENTES_AUTH="apikey", DEEPSEEK_API_KEY="sk-de-pago")
    j = (await llamar(create_app(s), peticion())).json()
    assert (j["disponible"], j["motivo"], j["proveedor"]) == (False, "sin_sesion", "NINGUNO")


@pytest.mark.parametrize("fallo,motivo", [("You've hit your usage limit", "limite_plan"), ("refresh token could not be refreshed", "sesion_vencida"),
                                          ("model does not exist", "modelo_no_disponible")])
async def test_si_la_suscripcion_falla_aunque_haya_clave_no_se_usa(tmp_path, monkeypatch, fallo, motivo):
    usar_la_clave_es_un_error(monkeypatch)
    codex = codex_que(tmp_path, f"print(json.dumps({{'type': 'turn.failed', 'error': {{'message': {fallo!r}}}}}))\nsys.exit(1)\n")
    s = ajustes(tmp_path, "chatgpt", bin=codex, DEEPSEEK_API_KEY="sk-de-pago", OPENAI_API_KEY="sk-otra")
    proveedor = crear_proveedor_contenido(s)
    assert isinstance(proveedor, ProveedorSuscripcionChatGPT) and not isinstance(proveedor, ProveedorConRespaldo)
    j = (await llamar(app_con(proveedor)[0], peticion())).json()
    assert (j["disponible"], j["motivo"], j["proveedor"]) == (False, motivo, "NINGUNO")


async def test_la_suscripcion_responde_de_punta_a_punta_con_imagenes_y_sin_clave(tmp_path, monkeypatch):
    usar_la_clave_es_un_error(monkeypatch)
    volcado = tmp_path / "v.json"
    cuerpo = (f"open({str(volcado)!r}, 'w').write(json.dumps(sys.argv[1:]))\n"
              f"print(json.dumps({{'type': 'item.completed', 'item': {{'type': 'agent_message', 'text': {json.dumps(BUENA)!r}}}}}))\n"
              "print(json.dumps({'type': 'turn.completed', 'usage': {'input_tokens': 5, 'output_tokens': 7}}))\n")
    s = ajustes(tmp_path, "chatgpt", bin=codex_que(tmp_path, cuerpo), DEEPSEEK_API_KEY="sk-de-pago")
    j = (await llamar(app_con(crear_proveedor_contenido(s))[0], con_imagen(peticion(), 0))).json()
    assert j["disponible"] and j["proveedor"] == "SUSCRIPCION" and j["imagenesVistas"] == 1 and j["tokensSalida"] == 7
    args = json.loads(volcado.read_text())
    assert args[-1] == "-" and len([a for a in args if a.startswith("--image=")]) == 1


# ---- La misma suscripción que los reportes ------------------------------------------------------------
def test_el_contenido_y_los_reportes_comparten_la_misma_suscripcion(tmp_path):
    s = ajustes(tmp_path, "chatgpt", DEEPSEEK_API_KEY="sk-x")
    susc = crear_suscripcion(s)
    assert crear_proveedor_contenido(s, susc) is susc
    reportes = crear_proveedor(s, susc)
    assert isinstance(reportes, ProveedorConRespaldo) and reportes.principal is susc


async def test_create_app_arma_las_dos_rutas_con_la_misma_instancia(tmp_path, monkeypatch):
    s = ajustes(tmp_path, "chatgpt")
    vistos = {}
    for nombre, destino in (("build_analisis_proyecto_graph", "proyecto"), ("build_analisis_contenido_graph", "contenido")):
        monkeypatch.setattr(registry, nombre, lambda deps, d=destino: vistos.setdefault(d, deps.proveedor) and object())
    app = create_app(s)
    async with app.router.lifespan_context(app):
        pass
    assert vistos["contenido"] is vistos["proyecto"].principal and isinstance(vistos["contenido"], ProveedorSuscripcionChatGPT)


async def test_con_un_candado_compartido_codex_corre_de_a_uno(tmp_path):
    bitacora = tmp_path / "b.txt"
    cuerpo = (f"f = open({str(bitacora)!r}, 'a')\nf.write('inicio\\n'); f.flush()\nimport time; time.sleep(0.3)\nf.write('fin\\n'); f.flush()\n"
              f"print(json.dumps({{'type': 'item.completed', 'item': {{'type': 'agent_message', 'text': {json.dumps(BUENA)!r}}}}}))\n")
    s = ajustes(tmp_path, "chatgpt", bin=codex_que(tmp_path, cuerpo))
    susc = crear_suscripcion(s)
    contenido = build_analisis_contenido_graph(AnalisisContenidoDeps(crear_proveedor_contenido(s, susc), timeout_s=20))
    reportes = crear_proveedor(s, susc)
    await asyncio.gather(
        contenido.ainvoke({"peticion": json.loads(json.dumps(peticion()))}),
        reportes.generar("s", "u", timeout_s=20),
        reportes.generar("s", "u", timeout_s=20))
    assert bitacora.read_text().split() == ["inicio", "fin"] * 3


async def test_el_falso_de_la_ruta_es_el_de_agentes_auth_falso():
    assert isinstance(crear_proveedor_contenido(Settings(AGENTES_AUTH="falso")), ProveedorFalsoContenido)
