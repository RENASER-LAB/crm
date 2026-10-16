"""Q1 de punta a punta entre el portero y el bot REAL (sin red): webhook, reglas, DISPARO, envío y acuse.

Une los dos frentes: el catálogo crea la `cuenta_canal` y la credencial del portero; el bot acepta
el DISPARO, decide y delega el envío al portero; el portero lo ejecuta con un Instagram falso y acusa al bot.
"""

import json
import time

import httpx
import pytest
from fastapi.testclient import TestClient
from portero_util import SECRETO, SERVICIO, ajustes, app_portero, firmado
from test_portero_catalogo import CLAVE, CRM, IG, TOKEN_CRM, cuenta_json, regla_json  # noqa: E402

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.infraestructura.remoto import RemotoHTTP
from renaser_conversacion.portero.canales.registro import RegistroCanales
from renaser_conversacion.portero.catalogo import Catalogo
from renaser_conversacion.portero.workers.bot import ClienteBotHttp
from renaser_conversacion.portero.workers.envios import Despachador
from renaser_conversacion.portero.workers.eventos import Procesador
from renaser_conversacion.workers.envios import Despachador as DespachadorBot

TOKEN_BOT = "token-del-portero-para-el-bot"


@pytest.fixture
def mundo(almacen):
    almacen.crear_cuenta("renaser-demo", "111", "NUEVO")  # la cuenta de WhatsApp: fija el ámbito del bot
    crm = CRM()
    crm.catalogo |= {
        "cuentas": [
            cuenta_json(proposito={"tipo": "EVENTO", "valido": True, "campana": {"codigo": "k3m9x2ab"}})
        ],
        "reglas": [
            regla_json(
                acciones=[
                    {"accion": "RESPONDER_PUBLICO"},
                    {
                        "accion": "ENVIAR_DM",
                        "texto": "Aquí tienes el catálogo",
                        "botones": [{"titulo": "Recibir catálogo", "payload": "cat:ver"}],
                    },
                    {"accion": "ETIQUETAR"},
                ]
            )
        ],
    }
    Catalogo(
        almacen,
        "https://crm.invalido",
        TOKEN_CRM,
        CLAVE,
        cliente=httpx.Client(transport=httpx.MockTransport(crm)),
        bot_token=TOKEN_BOT,
    ).sincronizar()
    bot = TestClient(crear_app(almacen.settings, almacen))
    portero_app, _ = app_portero(almacen)
    portero = TestClient(portero_app, headers={"Authorization": f"Bearer {SERVICIO}"})
    canales = RegistroCanales.falsos()
    cliente_bot = ClienteBotHttp("http://bot", TOKEN_BOT, bot)
    remoto = RemotoHTTP("http://portero", SERVICIO)
    remoto._http = portero
    return almacen, bot, portero_app, portero, canales, cliente_bot, remoto


def comentario_meta(cid="c1", texto="CATÁLOGO!!", persona="9001"):
    return {
        "object": "instagram",
        "entry": [
            {
                "id": IG,
                "time": int(time.time()) - 5,
                "changes": [
                    {
                        "field": "comments",
                        "value": {
                            "from": {"id": persona, "username": "rosa_ig"},
                            "media": {"id": "reel1"},
                            "id": cid,
                            "text": texto,
                        },
                    }
                ],
            }
        ],
    }


def sql(almacen, texto):
    with almacen.conexion() as conn:
        return conn.execute(texto).fetchall()


def test_catalogo_deja_lista_la_cuenta_para_el_bot(mundo):
    almacen = mundo[0]
    [wa, ig] = sorted(sql(almacen, "SELECT * FROM cuenta_canal"), key=lambda c: c["proveedor"] != "whatsapp")
    assert ig["proveedor"] == "instagram" and ig["fase"] == "NUEVO" and ig["ambito"] == wa["ambito"]
    [cred] = sql(almacen, "SELECT * FROM credencial_servicio")
    assert (
        cred["scopes"] == ["channel:send"]
        and cred["cuentas"] == [ig["id"]]
        and TOKEN_BOT not in str(dict(cred))
    )


def test_comentario_hasta_el_acuse_con_el_bot_real(mundo, monkeypatch):
    almacen, bot, portero_app, portero, canales, cliente_bot, remoto = mundo
    # 1. Meta entrega el webhook firmado al portero
    cuerpo = json.dumps(comentario_meta()).encode()
    cliente = TestClient(portero_app)
    r = cliente.post("/webhooks/instagram", content=cuerpo, headers=firmado(cuerpo, SECRETO))
    assert r.status_code == 200 and r.json()["nuevos"] == 1
    # 2. El portero resuelve el comentario con la regla: pública en su cola, DISPARO al bot
    assert Procesador(almacen, cliente_bot, ajustes(), numero_whatsapp="51999000111").pasar() == 1
    [envio_bot] = sql(almacen, "SELECT * FROM envio")
    assert envio_bot["destino_remoto"] == "portero" and envio_bot["contexto"]["comentario_id"] == "c1"
    # 3. El bot (único emisor) delega el envío al portero
    monkeypatch.setenv("PORTERO_URL", "http://portero")
    assert DespachadorBot(almacen, MetaFake(), remoto=remoto).una_vez() is True
    assert sql(almacen, "SELECT estado FROM envio")[0]["estado"] == "DESPACHANDO"
    [pe] = sql(almacen, "SELECT * FROM portero_envio WHERE cuerpo->>'origen'='bot'")
    assert pe["clase"] == "PRIVADA" and pe["cuerpo"]["contenido"]["botones"] == [
        {"titulo": "Recibir catálogo", "payload": "cat:ver"}
    ]
    assert str(pe["id"]) == str(envio_bot["id"])
    # 4. El portero ejecuta (pública y privada) y acusa al bot
    Despachador(almacen, canales, cliente_bot, ajustes()).pasar()
    Despachador(almacen, canales, cliente_bot, ajustes()).pasar()
    enviados = canales.de("instagram").enviados
    assert [e.destino.comentario_id for e in enviados] == ["c1"]  # la privada, con el comentario
    assert enviados[0].contenido.botones[0].payload == "cat:ver"
    assert canales.de("instagram").respuestas_publicas[0][1] == "c1"
    final = sql(almacen, "SELECT estado, motivo FROM envio")[0]
    assert final["estado"] in ("ACEPTADO", "ENTREGADO"), final
    # 5. El registro de la interacción y el contacto para el CRM quedan completos
    [i] = sql(almacen, "SELECT * FROM portero_interaccion")
    assert (i["pierna_publica"], i["pierna_privada"]) == ("ENVIADA", "ENVIADA")
    [sobre] = sql(almacen, "SELECT cuerpo FROM portero_sobre WHERE cuerpo ? 'contactos'")
    assert sobre["cuerpo"]["contactos"][0]["etiqueta"] == "catalogo"


def test_un_mensaje_del_usuario_llega_al_bot_y_crea_la_conversacion(mundo):
    almacen, bot, portero_app, portero, canales, cliente_bot, remoto = mundo
    carga = {
        "object": "instagram",
        "entry": [
            {
                "id": IG,
                "messaging": [
                    {
                        "sender": {"id": "9001"},
                        "timestamp": 1760000000000,
                        "message": {"mid": "m1", "text": "hola"},
                    }
                ],
            }
        ],
    }
    cuerpo = json.dumps(carga).encode()
    TestClient(portero_app).post("/webhooks/instagram", content=cuerpo, headers=firmado(cuerpo, SECRETO))
    # el bot rechaza eventos con fecha futura (> 5 min); el de la prueba es de 2025 y es válido
    assert Procesador(almacen, cliente_bot, ajustes()).pasar() == 1
    [c] = sql(almacen, "SELECT * FROM conversacion")
    assert sql(almacen, "SELECT interlocutor FROM identidad_canal")[0]["interlocutor"] == "instagram:9001"
    assert c is not None


def test_sin_credencial_el_bot_responde_401_y_el_evento_espera(almacen):
    """Si falta o se vence la credencial del portero, el evento no se pierde: queda pendiente."""
    from portero_util import crear_cuenta

    from renaser_conversacion.portero.workers.eventos import Procesador as P

    crear_cuenta(almacen, "instagram", IG, canal=True, proposito="EVENTO", campana="k3m9x2ab")
    bot = TestClient(crear_app(almacen.settings, almacen))
    cliente_bot = ClienteBotHttp("http://bot", "token-que-no-existe", bot)
    carga = {
        "object": "instagram",
        "entry": [
            {
                "id": IG,
                "messaging": [
                    {
                        "sender": {"id": "9001"},
                        "timestamp": int(time.time() * 1000),
                        "message": {"mid": "m1", "text": "hola"},
                    }
                ],
            }
        ],
    }
    cuerpo = json.dumps(carga).encode()
    app, _ = app_portero(almacen)
    TestClient(app).post("/webhooks/instagram", content=cuerpo, headers=firmado(cuerpo, SECRETO))
    assert P(almacen, cliente_bot, ajustes()).pasar() == 0  # el bot dijo 401: el evento no se pierde
    assert sql(almacen, "SELECT estado FROM portero_evento")[0]["estado"] == "PENDIENTE"
