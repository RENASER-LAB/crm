"""/agent/seguimiento (spec 031): etiquetas con frase real, ajuste con tope, no contacto, ya pagó, otro evento,
contrato y nunca 500. Todo con proveedores falsos: sin red, sin Codex y sin clave."""
from __future__ import annotations

import copy
import json
import logging
from pathlib import Path

import pytest
import yaml
from httpx import ASGITransport, AsyncClient

from event_agent.agents.seguimiento import SeguimientoDeps, build_seguimiento_graph, guards
from event_agent.agents.seguimiento.prompts import SYSTEM, render_peticion
from event_agent.api.app import create_app
from event_agent.proveedores import ErrorIA, Motivo, Proveedor, RespuestaIA
from event_agent.proveedores.falso import ProveedorFalso
from event_agent.schemas import EtiquetaSeguimiento, MotivoSeguimiento, SeguimientoRequest, SeguimientoResult
from event_agent.settings import Settings

pytestmark = pytest.mark.anyio

CONTRATO = Path(__file__).resolve().parents[2] / "contracts" / "openapi-agent.yaml"
RUTA = "/agent/seguimiento"
OTRO = "5c1d2e3f-0a1b-4c2d-8e3f-4a5b6c7d8e9f"


@pytest.fixture
def anyio_backend():
    return "asyncio"


PETICION = {
    "casoId": "7b0f9f1e-5a8e-4c43-9d77-0a6f6f3a2b11",
    "marca": {"id": "0b1f2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d", "nombre": "Escuela Renaser"},
    "evento": {"id": "1a1f2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d", "nombre": "Dirige tu Vida", "acceso": "PAGO",
               "precio": "S/ 30.00", "dia": "sáb 15/11 18:00"},
    "interesado": {"nombre": "María", "etapa": "DIA", "respuestaBot": "SI"},
    "puntajeBase": 55,
    "senales": {"pagoPendiente": False, "asistioAntes": False, "cuposQueQuedan": 12},
    "conversacion": [
        {"direccion": "SALIENTE", "texto": "Hola María, ¿vienes al taller? Cuesta S/ 30.00."},
        {"direccion": "ENTRANTE", "texto": "Hola, ¿cuánto cuesta y dónde es? Me animo a ir"},
        {"direccion": "ENTRANTE", "texto": "Ya pagué por Yape hace un rato"},
    ],
    "ventanaAbierta": True,
    "otrosEventos": [{"id": OTRO, "nombre": "Taller de Liderazgo", "dia": "dom 16/11 10:00", "precio": "S/ 45.00"}],
    "comentario": None,
    "instrucciones": {"texto": "Tono cálido, breve.", "version": "v1"},
}


def peticion(**cambios) -> dict:
    p = copy.deepcopy(PETICION)
    p.update(cambios)
    return p


def req(p: dict) -> SeguimientoRequest:
    return SeguimientoRequest.model_validate(p)


def modelo(etiquetas=None, ajuste=None, borrador="Hola María, el taller es el sábado 15/11 a las 18:00 y cuesta S/ 30.00.",
           evento_id=None) -> str:
    return json.dumps({"etiquetas": etiquetas or [], "ajuste": ajuste, "borrador": borrador, "eventoOfrecidoId": evento_id})


class Proveedor_:
    """Un proveedor que devuelve lo que le pidan, o falla."""

    def __init__(self, texto: str = "", error: Exception | None = None, **resp):
        self.texto, self.error, self.resp = texto or modelo(), error, resp
        self.llamadas: list[tuple[str, str]] = []

    async def generar(self, sistema, usuario, *, timeout_s):
        self.llamadas.append((sistema, usuario))
        if self.error:
            raise self.error
        return RespuestaIA(self.texto, **{"proveedor": Proveedor.SUSCRIPCION, "modelo": "gpt-6.1-sol", "esfuerzo": "xhigh",
                                          "tokens_entrada": 900, "tokens_salida": 300, "costo_usd": 0.0, **self.resp})


def cliente(proveedor):
    settings = Settings(AGENTES_TIMEOUT_S=60, AGENT_VAULT_PATH="../vault", DEEPSEEK_API_KEY=None, AGENTES_AUTH="falso")
    grafo = build_seguimiento_graph(SeguimientoDeps(proveedor, timeout_s=58))
    app = create_app(settings, seguimiento=grafo)
    return AsyncClient(transport=ASGITransport(app=app), base_url="http://t"), app


async def llamar(proveedor, cuerpo: dict | None = None):
    c, app = cliente(proveedor)
    async with app.router.lifespan_context(app), c:
        return await c.post(RUTA, json=cuerpo if cuerpo is not None else PETICION)


# ---- Etiquetas y frases reales ------------------------------------------------------------------

async def test_etiquetas_validas_con_frase_real_sin_importar_mayusculas_ni_tildes():
    texto = modelo(etiquetas=[{"etiqueta": "duda_precio", "frase": "¿CUÁNTO cuesta"},
                              {"etiqueta": "pide_fecha_o_lugar", "frase": "dónde es"},
                              {"etiqueta": "quiere_pagar", "frase": "me animo a ir"}],
                   ajuste={"puntos": 8, "motivo": "Quiere ir", "frase": "Me ANIMO a ir"})
    r = await llamar(Proveedor_(texto))
    b = r.json()
    assert r.status_code == 200 and b["disponible"] is True and b["accion"] == "ESCRIBIR" and b["motivo"] is None
    assert [e["etiqueta"] for e in b["etiquetas"]] == ["duda_precio", "pide_fecha_o_lugar", "quiere_pagar"]
    assert b["ajuste"] == {"puntos": 8, "motivo": "Quiere ir", "frase": "Me ANIMO a ir"}
    assert b["proveedor"] == "SUSCRIPCION" and (b["tokensEntrada"], b["tokensSalida"]) == (900, 300)


async def test_una_frase_inventada_se_descarta():
    texto = modelo(etiquetas=[{"etiqueta": "molesto", "frase": "estoy harta de ustedes"},
                              {"etiqueta": "duda_precio", "frase": "cuánto cuesta"}],
                   ajuste={"puntos": -5, "motivo": "Molesta", "frase": "no quiero nada"})
    b = (await llamar(Proveedor_(texto))).json()
    assert b["disponible"] is True
    assert [e["etiqueta"] for e in b["etiquetas"]] == ["duda_precio"]
    assert b["ajuste"] is None


async def test_la_frase_en_un_mensaje_saliente_no_vale():
    # «Cuesta S/ 30.00» lo dijo el bot, no la persona.
    texto = modelo(etiquetas=[{"etiqueta": "duda_precio", "frase": "Cuesta S/ 30.00"}])
    b = (await llamar(Proveedor_(texto))).json()
    assert b["etiquetas"] == []


async def test_etiqueta_fuera_de_la_lista_y_repetidas():
    texto = modelo(etiquetas=[{"etiqueta": "feliz", "frase": "me animo a ir"},
                              {"etiqueta": "quiere_pagar", "frase": "me animo"},
                              {"etiqueta": "quiere_pagar", "frase": "ir"}])
    b = (await llamar(Proveedor_(texto))).json()
    assert [e["etiqueta"] for e in b["etiquetas"]] == ["quiere_pagar"]


# ---- Ajuste ------------------------------------------------------------------------------------------

@pytest.mark.parametrize("puntos", [11, -11, 40])
async def test_ajuste_fuera_de_tope_es_null(puntos):
    texto = modelo(ajuste={"puntos": puntos, "motivo": "x", "frase": "me animo a ir"})
    b = (await llamar(Proveedor_(texto))).json()
    assert b["disponible"] is True and b["ajuste"] is None


@pytest.mark.parametrize("puntos", [10, -10, 0])
async def test_ajuste_en_el_limite_se_acepta(puntos):
    texto = modelo(ajuste={"puntos": puntos, "motivo": "x", "frase": "me animo a ir"})
    assert (await llamar(Proveedor_(texto))).json()["ajuste"]["puntos"] == puntos


async def test_ajuste_sin_motivo_es_null():
    texto = modelo(ajuste={"puntos": 3, "motivo": " ", "frase": "me animo a ir"})
    assert (await llamar(Proveedor_(texto))).json()["ajuste"] is None


# ---- Ya pagué, no me escriban, otro evento -------------------------------------------------------------

async def test_ya_pague_con_pago_pendiente_da_el_borrador_fijo():
    p = peticion(senales={"pagoPendiente": True, "asistioAntes": False, "cuposQueQuedan": 3})
    texto = modelo(etiquetas=[{"etiqueta": "dice_que_ya_pago", "frase": "Ya pagué por Yape"}],
                   borrador="Hola María, aprovecha el otro taller de S/ 99.00 https://x.pe")
    b = (await llamar(Proveedor_(texto), p)).json()
    assert b["disponible"] is True and b["borrador"] == "¡Gracias, María! Estamos validando tu pago y te confirmamos apenas se refleje."
    assert b["eventoOfrecidoId"] is None
    assert "S/" not in b["borrador"] and "http" not in b["borrador"]


async def test_ya_pague_sin_pago_pendiente_sigue_el_borrador_normal():
    texto = modelo(etiquetas=[{"etiqueta": "dice_que_ya_pago", "frase": "ya pagué"}], borrador="Hola María, revisamos tu pago y te avisamos.")
    b = (await llamar(Proveedor_(texto))).json()
    assert b["borrador"] == "Hola María, revisamos tu pago y te avisamos."


async def test_no_me_escriban_deja_el_borrador_en_null():
    p = peticion(conversacion=[{"direccion": "ENTRANTE", "texto": "Por favor no me escriban más"}])
    texto = modelo(etiquetas=[{"etiqueta": "pidio_no_contacto", "frase": "no me escriban más"}], borrador="Hola, vuelve pronto")
    b = (await llamar(Proveedor_(texto), p)).json()
    assert b["disponible"] is True and b["borrador"] is None and b["accion"] == "ESCRIBIR" and b["eventoOfrecidoId"] is None
    assert b["etiquetas"][0]["etiqueta"] == "pidio_no_contacto"


async def test_no_contacto_con_frase_inventada_no_apaga_el_borrador():
    texto = modelo(etiquetas=[{"etiqueta": "pidio_no_contacto", "frase": "no me escriban más"}])
    b = (await llamar(Proveedor_(texto))).json()
    assert b["etiquetas"] == [] and b["borrador"]


async def test_otro_evento_solo_de_la_lista():
    p = peticion(conversacion=[{"direccion": "ENTRANTE", "texto": "Mejor quiero el taller de liderazgo"}])
    ok = modelo(etiquetas=[{"etiqueta": "interes_otro_evento", "frase": "el taller de liderazgo"}],
                borrador="Hola María, el Taller de Liderazgo es el dom 16/11 10:00 y cuesta S/ 45.00.", evento_id=OTRO)
    b = (await llamar(Proveedor_(ok), p)).json()
    assert b["disponible"] is True and b["eventoOfrecidoId"] == OTRO and "S/ 45.00" in b["borrador"]
    inventado = modelo(etiquetas=[{"etiqueta": "interes_otro_evento", "frase": "el taller de liderazgo"}],
                       borrador="Hola María, te ofrezco otro.", evento_id="aaaaaaaa-0a1b-4c2d-8e3f-4a5b6c7d8e9f")
    b = (await llamar(Proveedor_(inventado), p)).json()
    assert (b["disponible"], b["motivo"]) == (False, "salida_invalida")


async def test_ofrecer_evento_sin_la_etiqueta_es_invalido():
    b = (await llamar(Proveedor_(modelo(evento_id=OTRO)))).json()
    assert (b["disponible"], b["motivo"]) == (False, "salida_invalida")


# ---- Guardarraíles del borrador -----------------------------------------------------------------------

@pytest.mark.parametrize("borrador", [
    "Escríbenos al 987654321 para ayudarte",
    "Llama al +51 987 654 321",
    "Escríbenos a ayuda@renaser.pe",
    "Mira https://renaser.pe/pago",
    "Cuesta S/ 20.00 nada más",           # precio que no está en el pedido
    "a" * 901,
    "   ",
])
async def test_borrador_invalido_da_salida_invalida_con_el_uso(borrador):
    b = (await llamar(Proveedor_(modelo(borrador=borrador)))).json()
    assert (b["disponible"], b["motivo"], b["proveedor"]) == (False, "salida_invalida", "NINGUNO")
    assert b["borrador"] is None and b["etiquetas"] == [] and b["tokensEntrada"] == 900


async def test_borrador_con_el_precio_del_evento_y_900_caracteres_pasa():
    b = (await llamar(Proveedor_(modelo(borrador="Cuesta S/ 30.00. " + "a" * 883)))).json()
    assert b["disponible"] is True and len(b["borrador"]) == 900


@pytest.mark.parametrize("texto", ["no es json", "[1, 2]", "{}"])
async def test_salida_que_no_se_puede_leer(texto):
    b = (await llamar(Proveedor_(texto))).json()
    assert (b["disponible"], b["motivo"]) == (False, "salida_invalida")


def test_json_dentro_de_cercas_de_codigo_se_lee():
    r = guards.salida(RespuestaIA("```json\n" + modelo() + "\n```", proveedor=Proveedor.SUSCRIPCION), req(PETICION))
    assert r.disponible is True


# ---- IA caída ----------------------------------------------------------------------------------------

@pytest.mark.parametrize("motivo,esperado", [
    (Motivo.SIN_SESION, "sin_sesion"), (Motivo.SESION_VENCIDA, "sesion_vencida"), (Motivo.LIMITE_PLAN, "limite_plan"),
    (Motivo.SIN_CLAVE, "sin_clave"), (Motivo.TIMEOUT, "timeout"), (Motivo.ERROR, "error"),
    (Motivo.MODELO_NO_DISPONIBLE, "error"),
])
async def test_ia_caida_da_disponible_false_con_motivo(motivo, esperado):
    r = await llamar(Proveedor_(error=ErrorIA(motivo, "detalle")))
    b = r.json()
    assert r.status_code == 200 and b["disponible"] is False and b["motivo"] == esperado
    assert b["proveedor"] == "NINGUNO" and b["etiquetas"] == [] and b["borrador"] is None and b["ajuste"] is None


async def test_un_proveedor_que_revienta_no_da_500():
    r = await llamar(Proveedor_(error=RuntimeError("boom")))
    assert r.status_code == 200 and r.json()["motivo"] == "error"


async def test_entrada_invalida_es_422():
    muchos = [{"direccion": "ENTRANTE", "texto": "hola"}] * 31
    assert (await llamar(Proveedor_(), peticion(conversacion=muchos))).status_code == 422
    assert (await llamar(Proveedor_(), peticion(puntajeBase=101))).status_code == 422
    assert (await llamar(Proveedor_(), peticion(interesado={"nombre": "A", "etapa": "XX", "respuestaBot": "SI"}))).status_code == 422


# ---- Prompt, privacidad y falso -----------------------------------------------------------------------

async def test_el_prompt_lleva_la_conversacion_el_evento_y_el_comentario():
    p = Proveedor_()
    await llamar(p, peticion(comentario="Ofrécele otro día", ventanaAbierta=False))
    sistema, usuario = p.llamadas[0]
    assert "Ofrécele otro día" in usuario and "[ENTRANTE] Ya pagué por Yape" in usuario and "Dirige tu Vida" in usuario
    assert "Taller de Liderazgo" in usuario and "Tono cálido, breve." in usuario and '"ventanaAbierta": false' in usuario
    assert "seguimiento_interes" in sistema and all(e.value in sistema for e in EtiquetaSeguimiento)


async def test_no_se_loguea_texto_ni_nombres(caplog):
    caplog.set_level(logging.DEBUG)
    await llamar(Proveedor_(modelo(borrador="a" * 901)))
    await llamar(Proveedor_(error=ErrorIA(Motivo.ERROR, "x")))
    log = caplog.text
    assert "María" not in log and "Ya pagué" not in log and "Dirige tu Vida" not in log and "Escuela Renaser" not in log


async def test_el_proveedor_falso_da_un_borrador_que_pasa_el_guardarrail():
    r = req(PETICION)
    graph = build_seguimiento_graph(SeguimientoDeps(ProveedorFalso(), 5))
    salida = await graph.ainvoke({"peticion": r.model_dump(mode="json")})
    res = SeguimientoResult.model_validate(salida["resultado"])
    # El falso es determinista: etiquetas con la frase literal de los mensajes de la persona (sirve para las e2e).
    assert res.disponible and res.proveedor == "FALSO" and "María" in res.borrador
    assert {(e.etiqueta, e.frase) for e in res.etiquetas} == {
        ("duda_precio", "cuánto cuesta"), ("pide_fecha_o_lugar", "dónde es"), ("dice_que_ya_pago", "Ya pagué")}
    assert guards.problema_borrador(res.borrador, r) is None
    corta = req(peticion(ventanaAbierta=False))
    salida = await graph.ainvoke({"peticion": corta.model_dump(mode="json")})
    assert len(salida["resultado"]["borrador"]) < len(res.borrador)


async def test_el_falso_no_contacto_sin_borrador_y_ya_pague_con_texto_fijo():
    graph = build_seguimiento_graph(SeguimientoDeps(ProveedorFalso(), 5))
    no = req(peticion(conversacion=[{"direccion": "ENTRANTE", "texto": "Por favor no me escriban más"}]))
    salida = await graph.ainvoke({"peticion": no.model_dump(mode="json")})
    res = SeguimientoResult.model_validate(salida["resultado"])
    assert [e.etiqueta for e in res.etiquetas] == ["pidio_no_contacto"] and res.borrador is None
    pago = req(peticion(senales={"pagoPendiente": True, "asistioAntes": False, "cuposQueQuedan": None},
                        conversacion=[{"direccion": "ENTRANTE", "texto": "ya pagué por Yape"}]))
    salida = await graph.ainvoke({"peticion": pago.model_dump(mode="json")})
    res = SeguimientoResult.model_validate(salida["resultado"])
    assert res.borrador == "¡Gracias, María! Estamos validando tu pago y te confirmamos apenas se refleje."


def test_normalizar_y_prompt():
    assert guards.normalizar("  Ya  PAGUÉ ") == "ya pague"
    assert "Seguimiento" in SYSTEM and "Ya pagué" in render_peticion(req(PETICION))


# ---- El esquema es espejo del contrato ----------------------------------------------------------------

def _yaml():
    return yaml.safe_load(CONTRATO.read_text())


def test_el_contrato_ya_describe_la_ruta():
    assert RUTA in _yaml()["paths"]


def test_la_peticion_es_espejo_del_yaml():
    c = _yaml()["components"]["schemas"]["SeguimientoRequest"]
    m = SeguimientoRequest.model_json_schema()
    assert set(m["properties"]) == set(c["properties"]) and set(m["required"]) == set(c["required"])
    assert m["properties"]["conversacion"]["maxItems"] == c["properties"]["conversacion"]["maxItems"] == 30
    assert m["properties"]["puntajeBase"]["maximum"] == c["properties"]["puntajeBase"]["maximum"]
    assert m["$defs"]["EtapaSeguimiento"]["enum"] == c["properties"]["interesado"]["properties"]["etapa"]["enum"]
    assert m["$defs"]["RespuestaBotSeguimiento"]["enum"] == c["properties"]["interesado"]["properties"]["respuestaBot"]["enum"]
    assert m["$defs"]["AccesoEvento"]["enum"] == c["properties"]["evento"]["properties"]["acceso"]["enum"]


def test_el_resultado_es_espejo_del_yaml():
    esquemas = _yaml()["components"]["schemas"]
    c = esquemas["SeguimientoResult"]
    m = SeguimientoResult.model_json_schema()
    assert set(m["properties"]) == set(c["properties"]) and set(m["required"]) == set(c["required"])
    assert [e.value for e in MotivoSeguimiento] == [x for x in c["properties"]["motivo"]["enum"] if x]
    assert [e.value for e in EtiquetaSeguimiento] == esquemas["EtiquetaSeguimiento"]["enum"]
    assert len(esquemas["EtiquetaSeguimiento"]["enum"]) == 10
