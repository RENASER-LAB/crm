"""El proveedor del chat de ventas (spec 041, A-03): sesión PROPIA con candado propio, esfuerzo propio, `timeout` sin reintento,
reintento UNA vez con la clave y con el tiempo que queda, y el entorno de Codex sin claves. Sin Codex real: el CLI es un
script de Python que habla JSONL (como en test_proveedores)."""
from __future__ import annotations

import asyncio
import json
import time
from pathlib import Path

import pytest

from event_agent.agents.conversacion.despacho import Despacho
from event_agent.agents.registry import armar_despacho_chat
from event_agent.proveedores import (
    ErrorIA,
    Motivo,
    Proveedor,
    RespuestaIA,
    crear_proveedor,
    crear_proveedor_chat,
    estado_proveedor_chat,
)
from event_agent.proveedores.base import MOTIVOS_DE_RESPALDO
from event_agent.proveedores.falso_chat import ProveedorFalsoChat
from event_agent.proveedores.seleccion import ProveedorConRespaldo, modo_auth
from event_agent.proveedores.suscripcion_chatgpt import ProveedorSuscripcionChatGPT
from event_agent.settings import Settings

from .test_proveedores import OK, codex_falso, sesion

pytestmark = pytest.mark.anyio


@pytest.fixture
def anyio_backend():
    return "asyncio"


@pytest.fixture(autouse=True)
def entorno_limpio(monkeypatch):
    for v in ("DEEPSEEK_API_KEY", "ANTHROPIC_API_KEY", "OPENAI_API_KEY", "CODEX_API_KEY", "AGENTES_AUTH", "AGENTE_TOKEN"):
        monkeypatch.delenv(v, raising=False)


def ajustes(tmp_path: Path, **extra) -> Settings:
    base = dict(AGENTES_CODEX_HOME=str(tmp_path / "analista"), AGENTES_CHAT_CODEX_HOME=str(tmp_path / "chat"), AGENTES_AUTH="",
                DEEPSEEK_API_KEY=None)
    return Settings(_env_file=None, **{**base, **extra})


def chat_con_codex(tmp_path: Path, cuerpo: str, **kw) -> ProveedorSuscripcionChatGPT:
    sesion(tmp_path / "chat")
    return ProveedorSuscripcionChatGPT(tmp_path / "chat", "gpt-6.1-sol", "low", codex_bin=codex_falso(tmp_path, cuerpo), **kw)


# ---- Sesión, modelo y esfuerzo propios -----------------------------------------------------------------

def test_el_chat_tiene_su_sesion_su_esfuerzo_y_su_modelo(tmp_path):
    sesion(tmp_path / "chat")
    s = ajustes(tmp_path, AGENTES_ESFUERZO="xhigh", AGENTES_MODELO="modelo-analista")
    chat, analista = crear_proveedor_chat(s), crear_proveedor(s)
    principal = chat.principal
    assert principal.home == tmp_path / "chat" and principal.esfuerzo == "low" and principal.modelo == "modelo-analista"
    assert getattr(analista, "esfuerzo", None) != "low"
    assert ajustes(tmp_path, AGENTES_CHAT_MODELO="modelo-chat", AGENTES_CHAT_ESFUERZO="minimal").agentes_chat_modelo == "modelo-chat"
    p2 = crear_proveedor_chat(ajustes(tmp_path, AGENTES_CHAT_MODELO="modelo-chat", AGENTES_CHAT_ESFUERZO="medium")).principal
    assert p2.modelo == "modelo-chat" and p2.esfuerzo == "medium"


def test_el_esfuerzo_del_chat_es_low_por_defecto_y_configurable(tmp_path):
    assert ajustes(tmp_path).agentes_chat_esfuerzo == "low"
    with pytest.raises(ValueError):
        crear_proveedor_chat(ajustes(tmp_path, AGENTES_AUTH="chatgpt", AGENTES_CHAT_ESFUERZO="rapidisimo"))


def test_el_modo_vacio_mira_la_sesion_del_chat_no_la_del_analista(tmp_path):
    sesion(tmp_path / "analista")  # solo el analista tiene sesión
    assert modo_auth(ajustes(tmp_path), tmp_path / "chat") == "apikey"
    sesion(tmp_path / "chat")
    assert modo_auth(ajustes(tmp_path), tmp_path / "chat") == "chatgpt"
    assert estado_proveedor_chat(ajustes(tmp_path))["sesion_chatgpt"] == "sí"


def test_estado_del_chat_sin_secretos(tmp_path):
    s = ajustes(tmp_path, DEEPSEEK_API_KEY="sk-secreto-deepseek", AGENTE_TOKEN="token-secreto")
    assert "secreto" not in json.dumps(estado_proveedor_chat(s))


async def test_un_reporte_en_curso_no_bloquea_al_chat(tmp_path):
    """El candado es de la instancia: la del analista (sesión aparte) ocupada no hace esperar a la del chat."""
    analista = ProveedorSuscripcionChatGPT(tmp_path / "analista", "m", "xhigh", codex_bin="no-se-usa")
    chat = chat_con_codex(tmp_path, OK)
    assert analista._candado is not chat._candado
    async with analista._candado:  # un reporte de 15 minutos corriendo
        inicio = time.perf_counter()
        r = await asyncio.wait_for(chat.generar("s", "u", timeout_s=20), timeout=5)
    assert r.proveedor is Proveedor.SUSCRIPCION and time.perf_counter() - inicio < 5


async def test_el_chat_pasa_el_esfuerzo_y_su_sesion_a_codex(tmp_path):
    volcado = tmp_path / "args.json"
    cuerpo = f"open({str(volcado)!r}, 'w').write(json.dumps({{'args': sys.argv[1:], 'home': os.environ['CODEX_HOME']}}))\n" + OK
    await chat_con_codex(tmp_path, cuerpo).generar("s", "u", timeout_s=20)
    visto = json.loads(volcado.read_text())
    assert 'model_reasoning_effort="low"' in visto["args"] and visto["home"] == str(tmp_path / "chat")
    assert "--ephemeral" in visto["args"] and "read-only" in visto["args"]


async def test_a_codex_nunca_le_llega_una_clave_ni_el_token_del_servicio(tmp_path, monkeypatch):
    for k, v in {"OPENAI_API_KEY": "sk-a", "CODEX_API_KEY": "sk-b", "DEEPSEEK_API_KEY": "sk-c", "AGENTE_TOKEN": "tok-bot"}.items():
        monkeypatch.setenv(k, v)
    volcado = tmp_path / "env.json"
    await chat_con_codex(tmp_path, f"open({str(volcado)!r}, 'w').write(json.dumps(dict(os.environ)))\n" + OK).generar("s", "u", timeout_s=20)
    env = json.dumps(json.loads(volcado.read_text()))
    assert not any(valor in env for valor in ("sk-a", "sk-b", "sk-c", "tok-bot")) and "AGENTE_TOKEN" not in env


# ---- Respaldo con la clave ------------------------------------------------------------------------------

class Principal:
    def __init__(self, error: ErrorIA | None = None, demora_s: float = 0.0):
        self.error, self.demora_s = error, demora_s
        self.llamadas = 0

    async def generar(self, sistema, usuario, *, timeout_s):
        self.llamadas += 1
        await asyncio.sleep(self.demora_s)
        if self.error:
            raise self.error
        return RespuestaIA(texto="ok", proveedor=Proveedor.SUSCRIPCION)


class Clave:
    def __init__(self, hay_clave: bool = True):
        self.hay_clave, self.timeouts = hay_clave, []

    async def generar(self, sistema, usuario, *, timeout_s):
        self.timeouts.append(timeout_s)
        return RespuestaIA(texto="de la clave", proveedor=Proveedor.CLAVE_API)


@pytest.mark.parametrize("motivo", sorted(MOTIVOS_DE_RESPALDO, key=lambda m: m.value))
async def test_sin_sesion_vencida_limite_o_modelo_reintenta_una_vez_con_la_clave(motivo):
    principal, clave = Principal(ErrorIA(motivo, "x")), Clave()
    r = await ProveedorConRespaldo(principal, clave).generar("s", "u", timeout_s=18)
    assert r.proveedor is Proveedor.CLAVE_API and r.motivo is motivo and principal.llamadas == 1 and len(clave.timeouts) == 1


async def test_la_clave_recibe_el_tiempo_que_queda_no_el_tope_entero():
    principal, clave = Principal(ErrorIA(Motivo.SESION_VENCIDA, "x"), demora_s=0.4), Clave()
    await ProveedorConRespaldo(principal, clave).generar("s", "u", timeout_s=18)
    assert clave.timeouts[0] < 17.7 and clave.timeouts[0] > 17.0


async def test_si_no_queda_tiempo_no_se_reintenta_y_es_timeout():
    principal, clave = Principal(ErrorIA(Motivo.LIMITE_PLAN, "x"), demora_s=0.3), Clave()
    with pytest.raises(ErrorIA) as e:
        await ProveedorConRespaldo(principal, clave).generar("s", "u", timeout_s=1.0)
    assert e.value.motivo is Motivo.TIMEOUT and clave.timeouts == []


@pytest.mark.parametrize("motivo", [Motivo.TIMEOUT, Motivo.ERROR, Motivo.SALIDA_INVALIDA, Motivo.SATURADO])
async def test_timeout_y_demas_no_reintentan_ni_gastan_la_clave(motivo):
    clave = Clave()
    with pytest.raises(ErrorIA) as e:
        await ProveedorConRespaldo(Principal(ErrorIA(motivo, "x")), clave).generar("s", "u", timeout_s=18)
    assert e.value.motivo is motivo and clave.timeouts == []


async def test_sin_clave_configurada_el_error_original_sube():
    for respaldo in (None, Clave(hay_clave=False)):
        with pytest.raises(ErrorIA) as e:
            await ProveedorConRespaldo(Principal(ErrorIA(Motivo.LIMITE_PLAN, "x")), respaldo).generar("s", "u", timeout_s=18)
        assert e.value.motivo is Motivo.LIMITE_PLAN


def test_saturado_es_un_motivo_nuevo_fuera_de_los_de_respaldo():
    assert Motivo.SATURADO.value == "saturado" and Motivo.SATURADO not in MOTIVOS_DE_RESPALDO


def test_sin_clave_configurada_no_hay_respaldo_y_el_exceso_termina_en_el_bot(tmp_path):
    sesion(tmp_path / "chat")
    s = ajustes(tmp_path)
    proveedor = crear_proveedor_chat(s)
    assert proveedor.respaldo is None
    d = armar_despacho_chat(s)
    assert isinstance(d, Despacho) and s.agente_chat_respaldo_saturacion == "botones"


def test_el_falso_se_elige_con_agentes_auth_falso(tmp_path):
    assert isinstance(crear_proveedor_chat(ajustes(tmp_path, AGENTES_AUTH="falso")), ProveedorFalsoChat)


async def test_codex_que_pasa_el_tope_es_timeout_y_no_reintenta(tmp_path):
    p = ProveedorConRespaldo(chat_con_codex(tmp_path, "time.sleep(30)\n"), Clave())
    inicio = time.perf_counter()
    with pytest.raises(ErrorIA) as e:
        await p.generar("s", "u", timeout_s=0.5)
    assert e.value.motivo is Motivo.TIMEOUT and time.perf_counter() - inicio < 3


# ---- AGENTE_CHAT_RESPALDO_CLAVE: la clave no se usa en el chat salvo que Ricardo la active -----------------------------

def test_por_defecto_el_chat_no_usa_la_clave_aunque_exista(tmp_path):
    sesion(tmp_path / "chat")
    s = ajustes(tmp_path, DEEPSEEK_API_KEY="sk-en-el-env")
    assert s.agente_chat_respaldo_clave is False
    assert crear_proveedor_chat(s).respaldo is None
    assert armar_despacho_chat(s)._clave is None
    assert estado_proveedor_chat(s)["respaldo_clave"] == "no"


def test_con_true_el_chat_usa_la_clave_si_hay_una(tmp_path):
    sesion(tmp_path / "chat")
    p = crear_proveedor_chat(ajustes(tmp_path, DEEPSEEK_API_KEY="sk-x", AGENTE_CHAT_RESPALDO_CLAVE="true"))
    assert p.respaldo is not None and p.respaldo.hay_clave is True
    assert estado_proveedor_chat(ajustes(tmp_path, DEEPSEEK_API_KEY="sk-x", AGENTE_CHAT_RESPALDO_CLAVE="true"))["respaldo_clave"] == "sí"


async def test_con_false_un_limite_del_plan_sube_sin_gastar_la_clave(tmp_path):
    sesion(tmp_path / "chat")
    cuerpo = "print(json.dumps({'type': 'turn.failed', 'error': {'message': 'You hit your usage limit'}}))\nsys.exit(1)\n"
    s = ajustes(tmp_path, DEEPSEEK_API_KEY="sk-x", AGENTES_CODEX_BIN=codex_falso(tmp_path, cuerpo))
    with pytest.raises(ErrorIA) as e:
        await crear_proveedor_chat(s).generar("s", "u", timeout_s=5)
    assert e.value.motivo is Motivo.LIMITE_PLAN


async def test_con_false_y_sin_sesion_no_cae_a_la_clave_y_dice_sin_sesion(tmp_path):
    s = ajustes(tmp_path, DEEPSEEK_API_KEY="sk-x")  # vacío + sin sesión del chat = antes iba a apikey
    p = crear_proveedor_chat(s)
    with pytest.raises(ErrorIA) as e:
        await p.generar("s", "u", timeout_s=5)
    assert e.value.motivo is Motivo.SIN_SESION
    assert estado_proveedor_chat(s)["listo"].startswith("no")


async def test_con_false_el_exceso_por_saturacion_no_va_a_la_clave_aunque_se_pida(tmp_path):
    sesion(tmp_path / "chat")
    s = ajustes(tmp_path, DEEPSEEK_API_KEY="sk-x", AGENTE_CHAT_RESPALDO_SATURACION="clave")
    assert armar_despacho_chat(s)._clave is None
