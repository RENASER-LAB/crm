"""Proveedores de IA (spec 028): selección, respaldo, entorno de Codex y candado. Sin red y sin Codex real:
el CLI se simula con un ejecutable falso (un script de Python que habla JSONL como `codex exec --json`)."""
from __future__ import annotations

import asyncio
import json
import stat
import sys
import textwrap
from pathlib import Path

import pytest

from event_agent.proveedores import ErrorIA, Motivo, Proveedor, RespuestaIA, crear_proveedor, estado_proveedor, modo_auth
from event_agent.proveedores.base import MOTIVOS_DE_RESPALDO
from event_agent.proveedores.clave_api import ProveedorClaveApi
from event_agent.proveedores.falso import ProveedorFalso
from event_agent.proveedores.seleccion import ProveedorConRespaldo
from event_agent.proveedores.suscripcion_chatgpt import (
    ProveedorSuscripcionChatGPT,
    clasificar_error,
    entorno_codex,
    hay_sesion_chatgpt,
)
from event_agent.settings import Settings

pytestmark = pytest.mark.anyio


@pytest.fixture
def anyio_backend():
    return "asyncio"


@pytest.fixture(autouse=True)
def entorno_limpio(monkeypatch):
    for v in ("DEEPSEEK_API_KEY", "ANTHROPIC_API_KEY", "OPENAI_API_KEY", "CODEX_API_KEY", "AGENTES_AUTH"):
        monkeypatch.delenv(v, raising=False)


def ajustes(home: Path, **extra) -> Settings:
    base = dict(AGENTES_CODEX_HOME=str(home), AGENTES_AUTH="", DEEPSEEK_API_KEY=None)
    return Settings(**{**base, **extra})


def sesion(home: Path, contenido: dict | None = None) -> None:
    home.mkdir(parents=True, exist_ok=True)
    (home / "auth.json").write_text(json.dumps(contenido or {"auth_mode": "chatgpt", "tokens": {"refresh_token": "r"}}))


def codex_falso(carpeta: Path, cuerpo: str) -> str:
    """Un `codex` de mentira: un script que corre `cuerpo` (Python) con `entrada` = lo que llegó por stdin."""
    ruta = carpeta / "codex"
    ruta.write_text(f"#!{sys.executable}\nimport sys, os, json, time\nentrada = sys.stdin.read()\n" + textwrap.dedent(cuerpo))
    ruta.chmod(ruta.stat().st_mode | stat.S_IXUSR)
    return str(ruta)


OK = """
print(json.dumps({"type": "thread.started", "thread_id": "t"}))
print(json.dumps({"type": "item.completed", "item": {"type": "agent_message", "text": "Todo bien: 12 registros."}}))
print(json.dumps({"type": "turn.completed", "usage": {"input_tokens": 100, "cached_input_tokens": 10, "output_tokens": 20, "reasoning_output_tokens": 30}}))
"""


# ---- Selección ----------------------------------------------------------------------------------

def test_vacio_con_sesion_elige_chatgpt(tmp_path):
    sesion(tmp_path / "h")
    assert modo_auth(ajustes(tmp_path / "h")) == "chatgpt"


def test_vacio_sin_sesion_elige_apikey(tmp_path):
    assert modo_auth(ajustes(tmp_path / "h")) == "apikey"


def test_una_clave_guardada_en_auth_json_no_cuenta_como_sesion_de_chatgpt(tmp_path):
    sesion(tmp_path / "h", {"auth_mode": "apikey", "OPENAI_API_KEY": "sk-x"})
    assert not hay_sesion_chatgpt(tmp_path / "h")
    assert modo_auth(ajustes(tmp_path / "h")) == "apikey"


def test_el_valor_explicito_manda_sobre_la_sesion(tmp_path):
    sesion(tmp_path / "h")
    assert modo_auth(ajustes(tmp_path / "h", AGENTES_AUTH="apikey")) == "apikey"
    assert modo_auth(ajustes(tmp_path / "h", AGENTES_AUTH="FALSO")) == "falso"
    assert isinstance(crear_proveedor(ajustes(tmp_path / "h", AGENTES_AUTH="falso")), ProveedorFalso)
    assert isinstance(crear_proveedor(ajustes(tmp_path / "h", AGENTES_AUTH="apikey")), ProveedorClaveApi)
    assert isinstance(crear_proveedor(ajustes(tmp_path / "h", AGENTES_AUTH="chatgpt")), ProveedorConRespaldo)


def test_esfuerzo_invalido_se_rechaza(tmp_path):
    with pytest.raises(ValueError):
        ProveedorSuscripcionChatGPT(tmp_path, "m", "ultra")


def test_estado_no_muestra_secretos(tmp_path):
    e = estado_proveedor(ajustes(tmp_path / "h", DEEPSEEK_API_KEY="sk-secreta"))
    assert "sk-secreta" not in json.dumps(e)
    assert e["modo"] == "apikey" and e["listo"] == "sí"


# ---- Respaldo -----------------------------------------------------------------------------------

class Principal:
    def __init__(self, error: ErrorIA | None = None):
        self.error, self.llamadas = error, 0

    async def generar(self, sistema, usuario, *, timeout_s):
        self.llamadas += 1
        if self.error:
            raise self.error
        return RespuestaIA("de la suscripción", Proveedor.SUSCRIPCION, modelo="gpt-6.1-sol")


class Respaldo:
    def __init__(self, hay_clave: bool = True):
        self.hay_clave, self.llamadas = hay_clave, 0

    async def generar(self, sistema, usuario, *, timeout_s):
        self.llamadas += 1
        return RespuestaIA("de la clave", Proveedor.CLAVE_API, modelo="deepseek-flash")


@pytest.mark.parametrize("motivo", sorted(MOTIVOS_DE_RESPALDO, key=lambda m: m.value))
async def test_respaldo_por_cada_motivo_se_reintenta_una_vez_con_la_clave(motivo):
    principal, respaldo = Principal(ErrorIA(motivo)), Respaldo()
    r = await ProveedorConRespaldo(principal, respaldo).generar("s", "u", timeout_s=5)
    assert (principal.llamadas, respaldo.llamadas) == (1, 1)
    assert r.proveedor is Proveedor.CLAVE_API and r.motivo is motivo and r.texto == "de la clave"


@pytest.mark.parametrize("motivo", [Motivo.TIMEOUT, Motivo.ERROR, Motivo.SALIDA_INVALIDA])
async def test_otros_errores_no_gastan_la_clave(motivo):
    principal, respaldo = Principal(ErrorIA(motivo)), Respaldo()
    with pytest.raises(ErrorIA) as e:
        await ProveedorConRespaldo(principal, respaldo).generar("s", "u", timeout_s=5)
    assert e.value.motivo is motivo and respaldo.llamadas == 0


async def test_sin_clave_el_error_original_sube():
    with pytest.raises(ErrorIA) as e:
        await ProveedorConRespaldo(Principal(ErrorIA(Motivo.LIMITE_PLAN)), Respaldo(hay_clave=False)).generar("s", "u", timeout_s=5)
    assert e.value.motivo is Motivo.LIMITE_PLAN


async def test_si_la_suscripcion_responde_no_hay_respaldo_ni_motivo():
    respaldo = Respaldo()
    r = await ProveedorConRespaldo(Principal(), respaldo).generar("s", "u", timeout_s=5)
    assert r.proveedor is Proveedor.SUSCRIPCION and r.motivo is None and respaldo.llamadas == 0


# ---- Codex simulado -------------------------------------------------------------------------------

def proveedor(tmp_path, cuerpo: str, **kw) -> ProveedorSuscripcionChatGPT:
    sesion(tmp_path / "home")
    return ProveedorSuscripcionChatGPT(tmp_path / "home", "gpt-6.1-sol", "xhigh", codex_bin=codex_falso(tmp_path, cuerpo), **kw)


async def test_codex_devuelve_el_texto_final_y_los_tokens(tmp_path):
    r = await proveedor(tmp_path, OK).generar("SISTEMA", "USUARIO", timeout_s=20)
    assert r.texto == "Todo bien: 12 registros."
    assert (r.proveedor, r.modelo, r.esfuerzo, r.costo_usd) == (Proveedor.SUSCRIPCION, "gpt-6.1-sol", "xhigh", 0.0)
    assert (r.tokens_entrada, r.tokens_salida) == (100, 50)  # salida + razonamiento


async def test_las_banderas_y_el_prompt_van_como_se_espera(tmp_path):
    volcado = tmp_path / "args.json"
    cuerpo = f"""
open({str(volcado)!r}, "w").write(json.dumps({{"args": sys.argv[1:], "entrada": entrada, "cwd": os.getcwd(), "vacio": os.listdir(".")}}))
""" + OK
    await proveedor(tmp_path, cuerpo).generar("SISTEMA", "USUARIO", timeout_s=20)
    v = json.loads(volcado.read_text())
    a = v["args"]
    assert a[0] == "exec" and "--json" in a and a[-1] == "-"
    assert a[a.index("-s") + 1] == "read-only" and a[a.index("-m") + 1] == "gpt-6.1-sol"
    assert 'model_reasoning_effort="xhigh"' in a and 'approval_policy="never"' in a
    assert 'cli_auth_credentials_store="file"' in a and not any("forced_login_method" in x for x in a)
    assert "SISTEMA" in v["entrada"] and "USUARIO" in v["entrada"]
    assert v["vacio"] == [] and Path(v["cwd"]).resolve() == Path(a[a.index("-C") + 1]).resolve()
    assert not Path(a[a.index("-C") + 1]).exists()  # el directorio desechable se borra


async def test_en_modo_suscripcion_el_entorno_de_codex_no_tiene_ninguna_clave(tmp_path, monkeypatch):
    for k, v in {"OPENAI_API_KEY": "sk-a", "CODEX_API_KEY": "sk-b", "DEEPSEEK_API_KEY": "sk-c", "LANGSMITH_API_KEY": "ls",
                 "DB_PASSWORD": "p", "GITHUB_TOKEN": "t", "AGENT_DATABASE_URL": "postgres://u:p@h/db",
                 "APP_SECRET": "s", "VISIBLE": "ok"}.items():
        monkeypatch.setenv(k, v)
    volcado = tmp_path / "env.json"
    cuerpo = f"""
open({str(volcado)!r}, "w").write(json.dumps(dict(os.environ)))
""" + OK
    await proveedor(tmp_path, cuerpo).generar("s", "u", timeout_s=20)
    env = json.loads(volcado.read_text())
    assert env["CODEX_HOME"] == str(tmp_path / "home") and env["VISIBLE"] == "ok"
    sospechosas = [k for k in env if any(p in k.upper() for p in ("KEY", "SECRET", "TOKEN", "PASSWORD", "DATABASE"))]
    assert sospechosas == []
    assert "sk-a" not in json.dumps(env) and "sk-c" not in json.dumps(env)


def test_entorno_codex_filtra_aunque_el_nombre_este_en_minusculas(tmp_path):
    env = entorno_codex(tmp_path, {"openai_api_key": "x", "Codex_Api_Key": "y", "PATH": "/bin"})
    assert set(env) == {"PATH", "CODEX_HOME"}


async def test_sin_sesion_no_ejecuta_codex(tmp_path):
    marca = tmp_path / "corrio"
    p = ProveedorSuscripcionChatGPT(tmp_path / "vacio", "m", "low",
                                    codex_bin=codex_falso(tmp_path, f"open({str(marca)!r}, 'w').write('x')\n" + OK))
    with pytest.raises(ErrorIA) as e:
        await p.generar("s", "u", timeout_s=5)
    assert e.value.motivo is Motivo.SIN_SESION and not marca.exists()


@pytest.mark.parametrize("mensaje,motivo", [
    ("Your access token could not be refreshed because your refresh token was already used. Please sign in again.", Motivo.SESION_VENCIDA),
    ("unexpected status 401 Unauthorized", Motivo.SESION_VENCIDA),
    ("You've hit your usage limit. Try again later.", Motivo.LIMITE_PLAN),
    ("usage_limit_reached", Motivo.LIMITE_PLAN),
    ("Not logged in", Motivo.SIN_SESION),
    ("The model `gpt-9` does not exist or you do not have access to it", Motivo.MODELO_NO_DISPONIBLE),
    ("model_not_found", Motivo.MODELO_NO_DISPONIBLE),
    ("unexpected status 503 Service Unavailable", Motivo.ERROR),
    ("algo raro", Motivo.ERROR),
])
async def test_errores_de_codex_se_clasifican(tmp_path, mensaje, motivo):
    cuerpo = f"""
print(json.dumps({{"type": "error", "message": {mensaje!r}}}))
print(json.dumps({{"type": "turn.failed", "error": {{"message": {mensaje!r}}}}}))
sys.exit(1)
"""
    assert clasificar_error(mensaje) is motivo
    with pytest.raises(ErrorIA) as e:
        await proveedor(tmp_path, cuerpo).generar("s", "u", timeout_s=20)
    assert e.value.motivo is motivo


async def test_codex_que_muere_sin_json_usa_su_stderr(tmp_path):
    with pytest.raises(ErrorIA) as e:
        await proveedor(tmp_path, "sys.stderr.write('Not logged in')\nsys.exit(1)\n").generar("s", "u", timeout_s=20)
    assert e.value.motivo is Motivo.SIN_SESION


async def test_sin_texto_final_es_error(tmp_path):
    with pytest.raises(ErrorIA) as e:
        await proveedor(tmp_path, "print(json.dumps({'type': 'turn.completed', 'usage': {}}))\n").generar("s", "u", timeout_s=20)
    assert e.value.motivo is Motivo.ERROR


async def test_el_ejecutable_inexistente_es_error_no_excepcion(tmp_path):
    sesion(tmp_path / "home")
    p = ProveedorSuscripcionChatGPT(tmp_path / "home", "m", "low", codex_bin=str(tmp_path / "no-existe"))
    with pytest.raises(ErrorIA) as e:
        await p.generar("s", "u", timeout_s=5)
    assert e.value.motivo is Motivo.ERROR


async def test_timeout_mata_a_codex(tmp_path):
    pid = tmp_path / "pid"
    cuerpo = f"""
open({str(pid)!r}, "w").write(str(os.getpid()))
time.sleep(30)
"""
    with pytest.raises(ErrorIA) as e:
        await proveedor(tmp_path, cuerpo).generar("s", "u", timeout_s=1)
    assert e.value.motivo is Motivo.TIMEOUT
    with pytest.raises(ProcessLookupError):
        import os
        os.kill(int(pid.read_text()), 0)


async def test_una_sola_ejecucion_de_codex_a_la_vez(tmp_path):
    bitacora = tmp_path / "bitacora.txt"
    cuerpo = f"""
f = open({str(bitacora)!r}, "a")
f.write("inicio\\n"); f.flush()
time.sleep(0.4)
f.write("fin\\n"); f.flush()
""" + OK
    p = proveedor(tmp_path, cuerpo)
    await asyncio.gather(*(p.generar("s", "u", timeout_s=20) for _ in range(3)))
    assert bitacora.read_text().split() == ["inicio", "fin"] * 3  # nunca dos «inicio» seguidos


async def test_un_aviso_de_reconexion_no_tumba_un_turno_que_termino_bien(tmp_path):
    cuerpo = """
print(json.dumps({"type": "error", "message": "Reconnecting... 2/5 (unexpected status 401 Unauthorized)"}))
""" + OK
    r = await proveedor(tmp_path, cuerpo).generar("s", "u", timeout_s=20)
    assert r.texto == "Todo bien: 12 registros."
