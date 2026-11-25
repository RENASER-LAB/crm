"""POST /agent/conversacion/responder (spec 041, A-01): token, entrada, 200 siempre, esquema estricto, fuentes y burbujas.
Todo con el falso del chat: sin red, sin Codex y sin clave."""
from __future__ import annotations

from pathlib import Path

import pytest
import yaml

from event_agent.agents.conversacion.schemas import (
    HERRAMIENTAS,
    ConversacionRequest,
    ConversacionResult,
    SalidaConversacion,
)
from event_agent.proveedores.base import ErrorIA, Motivo, Proveedor, RespuestaIA

from .ayuda_conversacion import TOKEN, ajustes, despacho_falso, mensajes, peticion, responder, servicio

pytestmark = pytest.mark.anyio

CONTRATO = Path(__file__).resolve().parents[2] / "contracts" / "openapi-agent.yaml"
RUTA = "/agent/conversacion/responder"


@pytest.fixture
def anyio_backend():
    return "asyncio"


class ProveedorQueDevuelve:
    """Un proveedor que devuelve un texto fijo (el que sea) o lanza un error."""

    def __init__(self, texto: str = "", error: Exception | None = None):
        self.texto, self.error = texto, error

    async def generar(self, sistema, usuario, *, timeout_s):
        if self.error:
            raise self.error
        return RespuestaIA(texto=self.texto, proveedor=Proveedor.FALSO, modelo="doble")


async def con_proveedor(proveedor, cuerpo=None):
    return await responder(cuerpo or peticion(), despacho_chat=despacho_falso_con(proveedor))


def despacho_falso_con(proveedor):
    from event_agent.agents.conversacion.despacho import Despacho

    s = ajustes()
    return Despacho(proveedor, tope_s=s.agente_chat_timeout_s, margen_s=s.agente_chat_margen_s, s_inicial_s=0.1)


# ---- Token ----------------------------------------------------------------------------------------

@pytest.mark.parametrize("token", [None, "", "otro-secreto"])
async def test_sin_token_o_con_token_malo_es_401(token):
    r = await responder(peticion(), token=token)
    assert r.status_code == 401


async def test_sin_token_ni_se_mira_la_entrada():
    # Una entrada que no vale, sin token: 401 y no 422 (no se le dice a un desconocido qué falta).
    r = await responder({"basura": 1}, token=None)
    assert r.status_code == 401


async def test_sin_agente_token_en_el_servicio_la_ruta_esta_cerrada():
    r = await responder(peticion(), token=TOKEN, settings=ajustes(AGENTE_TOKEN=""))
    assert r.status_code == 401


# ---- Entrada --------------------------------------------------------------------------------------

@pytest.mark.parametrize("cambios", [
    {"mensajes_nuevos": []},
    {"mensajes_nuevos": mensajes("")},
    {"version": 2},
    {"campo_inventado": 1},
    {"perfil": {"nombre": "A", "telefono": "51999999999"}},
    {"herramientas": ["hackear"]},
    {"limites": {"max_burbujas": 9}},
    {"historial": [{"autor": "lead", "cuando": "hoy", "texto": "x" * 4000}] * 7},
    {"cerebro": [{"id": f"d{i}", "texto": "x"} for i in range(6)]},
])
async def test_entrada_que_no_vale_es_422(cambios):
    assert (await responder(peticion(**cambios))).status_code == 422


# ---- Camino feliz y fallos: siempre 200 -------------------------------------------------------------

async def test_camino_feliz_con_el_falso():
    r = await responder(peticion())
    b = r.json()
    assert r.status_code == 200 and b["disponible"] is True and b["motivo"] is None
    assert b["proveedor"] == "FALSO" and b["salida"]["tipo"] == "informativa" and b["salida"]["fuentes"] == ["evento"]
    assert b["ms_cola"] is not None and b["ms_modelo"] is not None
    assert "Taller Demo" in b["salida"]["burbujas"][0]


@pytest.mark.parametrize("motivo", [m for m in Motivo if m is not Motivo.SIN_CLAVE])
async def test_cualquier_fallo_del_proveedor_es_200_con_motivo_cerrado(motivo):
    r = await con_proveedor(ProveedorQueDevuelve(error=ErrorIA(motivo, "detalle interno")))
    b = r.json()
    assert r.status_code == 200 and b["disponible"] is False and b["motivo"] == motivo.value and b["salida"] is None
    assert "detalle" not in r.text


async def test_un_proveedor_que_explota_es_200_con_error():
    r = await con_proveedor(ProveedorQueDevuelve(error=RuntimeError("se cayó")))
    assert r.status_code == 200 and r.json()["motivo"] == "error"


@pytest.mark.parametrize("texto", ["no es json", "[]", '{"tipo": "otra", "burbujas": ["x"]}', '{"tipo": "pase"}',
                                   '{"tipo": "pase", "burbujas": ["x"], "extra": 1}',
                                   '{"tipo": "pase", "burbujas": ["x"], "acciones": [{"herramienta": "hackear"}]}'])
async def test_salida_que_no_valida_es_salida_invalida(texto):
    b = (await con_proveedor(ProveedorQueDevuelve(texto))).json()
    assert b["disponible"] is False and b["motivo"] == "salida_invalida"


async def test_json_dentro_de_un_bloque_de_codigo_se_acepta():
    texto = '```json\n{"tipo": "conversacional", "burbujas": ["Hola Lucía"]}\n```'
    b = (await con_proveedor(ProveedorQueDevuelve(texto))).json()
    assert b["disponible"] is True and b["salida"]["burbujas"] == ["Hola Lucía"]


async def test_fuentes_fuera_del_contexto_es_salida_invalida():
    b = (await responder(peticion(mensajes_nuevos=mensajes("[[fuente-ajena]]")))).json()
    assert b["disponible"] is False and b["motivo"] == "salida_invalida"


async def test_una_herramienta_que_no_se_ofrecio_es_salida_invalida():
    cuerpo = peticion(mensajes_nuevos=mensajes("[[herramienta-no-ofrecida]]"))  # detener_mensajes no está en HERRAMIENTAS
    b = (await responder(cuerpo)).json()
    assert b["motivo"] == "salida_invalida"


async def test_nueve_burbujas_es_invalido_y_mas_de_lo_pedido_tambien():
    nueve = '{"tipo": "conversacional", "burbujas": ["a","b","c","d","e","f","g","h","i"]}'
    assert (await con_proveedor(ProveedorQueDevuelve(nueve))).json()["motivo"] == "salida_invalida"
    seis = '{"tipo": "conversacional", "burbujas": ["a","b","c","d","e","f"]}'  # el bot pidió 5
    assert (await con_proveedor(ProveedorQueDevuelve(seis))).json()["motivo"] == "salida_invalida"
    ocho_permitidas = peticion(limites={"timeout_s": 20, "max_burbujas": 8})
    ocho = '{"tipo": "conversacional", "burbujas": ["a","b","c","d","e","f","g","h"]}'
    assert (await con_proveedor(ProveedorQueDevuelve(ocho), ocho_permitidas)).json()["disponible"] is True


async def test_el_modelo_estricto_rechaza_campos_de_mas():
    with pytest.raises(ValueError):
        SalidaConversacion.model_validate({"tipo": "pase", "burbujas": ["x"], "otro": 1})
    with pytest.raises(ValueError):
        ConversacionRequest.model_validate({**peticion(), "otro": 1})
    with pytest.raises(ValueError):
        ConversacionResult.model_validate({"disponible": False, "motivo": "error", "otro": 1})


async def test_el_texto_de_los_mensajes_no_va_a_los_logs(caplog):
    caplog.set_level("DEBUG")
    await responder(peticion(mensajes_nuevos=mensajes("secreto-del-lead-123 [[evento]]")))
    assert "secreto-del-lead-123" not in caplog.text


async def test_health_informa_el_chat_sin_secretos():
    async with servicio() as (c, _):
        b = (await c.get("/health")).json()
    chat = b["agente_chat"]
    assert chat["modo"] == "falso" and chat["listo"] == "sí" and {"cola", "en_curso", "s_promedio_ms"} <= set(chat)
    assert TOKEN not in str(b)


# ---- El contrato ------------------------------------------------------------------------------------

def _yaml():
    return yaml.safe_load(CONTRATO.read_text())


def test_el_contrato_describe_la_ruta_con_su_token():
    ruta = _yaml()["paths"][RUTA]["post"]
    assert ruta["security"] == [{"agenteToken": []}] and {"200", "401", "422"} <= set(ruta["responses"])
    assert _yaml()["components"]["securitySchemes"]["agenteToken"]["name"] == "X-Agente-Token"


def test_la_peticion_es_espejo_del_yaml():
    c = _yaml()["components"]["schemas"]["ConversacionRequest"]
    m = ConversacionRequest.model_json_schema()
    assert set(m["properties"]) == set(c["properties"]) and set(m["required"]) == set(c["required"])
    assert c["additionalProperties"] is False and m["additionalProperties"] is False
    assert m["properties"]["cerebro"]["maxItems"] == c["properties"]["cerebro"]["maxItems"] == 5
    assert m["properties"]["historial"]["maxItems"] == c["properties"]["historial"]["maxItems"]
    assert m["properties"]["mensajes_nuevos"]["maxItems"] == c["properties"]["mensajes_nuevos"]["maxItems"]
    assert m["properties"]["limites"]["$ref"] and c["properties"]["limites"]["properties"]["max_burbujas"]["maximum"] == 8


def test_el_resultado_y_las_herramientas_son_espejo_del_yaml():
    esquemas = _yaml()["components"]["schemas"]
    r, m = esquemas["ConversacionResult"], ConversacionResult.model_json_schema()
    assert set(m["properties"]) == set(r["properties"])
    assert set(esquemas["HerramientaConversacion"]["enum"]) == set(HERRAMIENTAS)
    salida = SalidaConversacion.model_json_schema()
    assert set(salida["properties"]) == set(r["properties"]["salida"]["properties"])
    assert salida["properties"]["burbujas"]["maxItems"] == r["properties"]["salida"]["properties"]["burbujas"]["maxItems"] == 8
