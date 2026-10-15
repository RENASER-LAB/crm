"""Instagram en la cadena de turnos del bot (spec 014): misma conversación, otro canal."""

from urllib.parse import parse_qs, urlparse

import pytest
from conftest import entrada
from fastapi.testclient import TestClient
from redes_util import INTERLOCUTOR, cabeceras, cuenta_instagram, disparo, filas, mensaje, token_servicio
from test_inscripcion_automatica import SinModelo, publicar

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.api.app import crear_app
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.infraestructura.remoto import PorteroFalso
from renaser_conversacion.portero.dominio import vinculo
from renaser_conversacion.workers.envios import Despachador
from renaser_conversacion.workers.turnos import Turnos


@pytest.fixture
def ig(almacen):
    return cuenta_instagram(almacen)


@pytest.fixture
def api(almacen, ig):
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        yield client


@pytest.fixture
def token(almacen, ig):
    return token_servicio(almacen, ig)


def recibir(api, token, evento):
    r = api.post("/v1/redes/eventos", json=evento, headers=cabeceras(token, evento["evento_id"]))
    assert r.status_code == 200, r.text
    return r.json()


def saliente(almacen):
    return [e for e in filas(almacen, "envio")][-1]


async def test_dm_se_responde_con_envio_remoto_y_botones_de_red(almacen, api, token):
    recibir(api, token, mensaje("instagram:17841400000001:m1", "hola"))
    assert await Turnos(almacen, Coordinador(almacen.settings)).una_vez()
    envio = saliente(almacen)
    assert envio["destino_remoto"] == "portero" and envio["origen"] == "RESPUESTA"
    botones = envio["contenido"].get("buttons") or []
    assert envio["contenido"]["type"] in ("text", "interactive")
    assert len(botones) <= 3 and all(len(b["title"]) <= 20 for b in botones)
    [aut] = filas(almacen, "autorizacion_envio")
    assert aut["evidencia"]["origen"] == "INSTAGRAM" and aut["interlocutor"] == INTERLOCUTOR
    # El despachador entrega la respuesta al portero: la persona abrió la ventana de 24 h.
    portero = PorteroFalso()
    Despachador(almacen, MetaFake(), portero).una_vez()
    assert portero.recibidos and portero.recibidos[0]["persona"] == "9001"


async def test_whatsapp_no_cambia_junto_a_instagram(almacen, api, token, cuenta):
    almacen.ingresar([entrada("w1", "hola")])
    recibir(api, token, mensaje("instagram:17841400000001:m1", "hola"))
    turnos = Turnos(almacen, Coordinador(almacen.settings))
    assert await turnos.una_vez() and await turnos.una_vez()
    destinos = sorted(str(e["destino_remoto"]) for e in filas(almacen, "envio"))
    assert destinos == ["None", "portero"]
    portero = PorteroFalso()
    meta = MetaFake()
    d = Despachador(almacen, meta, portero)
    d.una_vez()
    d.una_vez()
    assert len(meta.enviados) == 1 and len(portero.recibidos) == 1


async def test_inscripcion_en_red_continua_por_whatsapp_con_codigo_de_un_solo_uso(
    almacen, api, token, ig, monkeypatch
):
    monkeypatch.setenv("CONVERSATION_WHATSAPP_NUMERO", "+51 999 000 111")
    publicar(almacen, ig)
    recibir(api, token, mensaje("instagram:17841400000001:m1", "quiero inscribirme (c:7k2m9qxa)"))
    modelo = SinModelo()
    assert await Turnos(almacen, modelo).una_vez() is True
    envio = saliente(almacen)
    assert modelo.llamadas == 1  # el modelo solo entendió la intención; el enlace lo arma el código
    texto = envio["contenido"]["body"]
    url = next(p for p in texto.split() if p.startswith("https://wa.me/"))
    pedido = parse_qs(urlparse(url).query)["text"][0]
    assert vinculo.token_en(pedido) and "(c:7k2m9qxa)" in pedido
    assert urlparse(url).path == "/51999000111"
    [tk] = filas(almacen, "portero_vinculo_token", "expira_en")
    assert tk["token_hash"] == vinculo.hash_token(vinculo.token_en(pedido)) and tk["usado_en"] is None


async def test_sin_numero_de_whatsapp_pasa_a_una_persona(almacen, api, token, ig, monkeypatch):
    monkeypatch.delenv("CONVERSATION_WHATSAPP_NUMERO", raising=False)
    publicar(almacen, ig)
    recibir(api, token, mensaje("instagram:17841400000001:m1", "quiero inscribirme"))
    assert await Turnos(almacen, SinModelo()).una_vez()
    [convo] = filas(almacen, "conversacion")
    assert convo["atencion"] == "PENDIENTE_HUMANO"


async def test_baja_en_instagram_suprime_y_no_responde(almacen, api, token, ig):
    recibir(api, token, mensaje("instagram:17841400000001:m1", "baja"))
    [s] = filas(almacen, "supresion")
    assert s["interlocutor"] == INTERLOCUTOR and s["procedencia"] == "instagram"
    assert not await Turnos(almacen, Coordinador(almacen.settings)).una_vez()
    # Una persona dada de baja tampoco abre conversación por un comentario nuevo.
    r = recibir(api, token, disparo(evento_id="instagram:17841400000001:c9", comentario="c9"))
    assert r == {"aceptados": 0, "duplicados": 0}


async def test_captacion_y_grupos_siguen_en_el_bot_para_redes(almacen, api, token):
    recibir(api, token, mensaje("instagram:17841400000001:m1", "Me llamo Rosa"))
    assert await Turnos(almacen, Coordinador(almacen.settings)).una_vez()
    [o] = filas(almacen, "observacion")
    assert o["valor"] == "Rosa"
    # Lo captado de una persona sin contacto en el CRM se queda en el bot (no hay sobre al CRM).
    assert filas(almacen, "trabajo_integracion") == []


async def test_codigo_de_campana_escrito_en_dm_viaja_con_el_sujeto_de_red(almacen, api, token):
    recibir(api, token, mensaje("instagram:17841400000001:m2", "Hola (c:7k2m9qxa)"))
    [t] = filas(almacen, "trabajo_integracion")
    sujeto = t["payload"]["subject_ref"]
    assert t["payload"]["canal"] == "INSTAGRAM" and sujeto["red"] == "INSTAGRAM"
    assert sujeto["interlocutor"] == "9001"
