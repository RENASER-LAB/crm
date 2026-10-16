"""La Bandeja con conversaciones importadas de Meta (PR #28): nombre, estado «Importada» y ventana de 24 h.

1. El nombre: del historial (`participants.name`) y, en vivo, de la User Profile API; sin correos.
2. Una conversación traída de Meta y sin tráfico en vivo no «la atiende el bot»: se ve importada.
3. Un mensaje importado de hace menos de 24 h abre la ventana HUMANA (el equipo responde a mano), pero el bot
   nunca: ni turno, ni `ultima_entrada`, ni `procesada_hasta`.
"""

from datetime import UTC, datetime, timedelta

import httpx
import pytest
from fastapi.testclient import TestClient
from portero_util import ajustes, crear_cuenta
from redes_util import IG, INTERLOCUTOR, PERSONA, cabeceras, cuenta_instagram, filas, mensaje, token_servicio

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.modelos import ahora, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.portero import datos
from renaser_conversacion.portero.canales.historia import nombre_publico
from renaser_conversacion.portero.canales.instagram import MetaInstagram
from renaser_conversacion.portero.canales.messenger import MetaMessenger
from renaser_conversacion.portero.canales.puerto import (
    CuentaRed,
    EventoEntrante,
    Persona,
    TipoEvento,
    evento_id,
)
from renaser_conversacion.portero.canales.registro import RegistroCanales
from renaser_conversacion.portero.workers.bot import BotFalso
from renaser_conversacion.portero.workers.eventos import Procesador
from renaser_conversacion.portero.workers.perfiles import Perfiles
from renaser_conversacion.workers.cola import Cola
from renaser_conversacion.workers.envios import Despachador


def hace(**kw) -> datetime:
    return datetime.now(UTC) - timedelta(**kw)


@pytest.fixture
def ig(almacen):
    return cuenta_instagram(almacen)


@pytest.fixture
def cliente(almacen, cuenta, ig):
    Autenticacion(almacen).alta_operador(
        cuenta["ambito"],
        "rosa-importada",
        "solo-pruebas-12345678",
        ["chat:read", "chat:assign", "chat:send"],
        [cuenta["id"], ig["id"]],
    )
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        r = client.post("/v1/sesion", json={"login": "rosa-importada", "password": "solo-pruebas-12345678"})
        assert r.status_code == 200
        client.headers["X-CSRF-Token"] = r.json()["csrf_token"]
        yield client


@pytest.fixture
def servicio(almacen, ig):
    return token_servicio(almacen, ig)


def importar(cliente, servicio, mensajes, persona=PERSONA, **datos_persona):
    cuerpo = {
        "red": "INSTAGRAM",
        "cuenta_externa": IG,
        "conversaciones": [
            {
                "persona": {"id_externo": persona, **datos_persona},
                "mensajes": [
                    {"mensaje_id": mid, "de": de, "texto": texto, "ocurrio_en": cuando.isoformat()}
                    for mid, de, texto, cuando in mensajes
                ],
            }
        ],
    }
    r = cliente.post("/v1/redes/historial", json=cuerpo, headers=cabeceras(servicio))
    assert r.status_code == 200, r.text
    return r.json()


def lista(cliente, cuenta, **params):
    r = cliente.get("/v1/conversaciones", params={"account_id": str(cuenta["id"]), "canal": "todos"} | params)
    assert r.status_code == 200, r.text
    return r.json()


def tomar(cliente, item):
    return cliente.post(
        f"/v1/conversaciones/{item['conversation_id']}/atencion",
        json={"action": "TOMAR", "expected_revision": item["revision"]},
        headers={"Idempotency-Key": str(nuevo_id())},
    )


def solicitud(item, t, texto="Hola, te respondemos desde la consola"):
    return {
        "request_id": str(nuevo_id()),
        "account_id": item["account_id"],
        "origin": "MANUAL",
        "conversation_id": item["conversation_id"],
        "subject_ref": t["subject_ref"],
        "authorization_ref": t["authorization_ref"],
        "content": {"type": "text", "body": texto},
        "valid_until": (ahora() + timedelta(minutes=5)).isoformat(),
        "correlation_id": str(nuevo_id()),
        "expected_revision": t["revision"],
    }


# ============================================================================== 1. nombre de la persona


def test_el_nombre_del_historial_llega_a_la_lista_y_nunca_un_correo(almacen, cliente, cuenta, servicio):
    importar(
        cliente, servicio, [("h1", "PERSONA", "hola", hace(hours=2))], usuario="rosa_ig", nombre="Rosa Quispe"
    )
    [item] = lista(cliente, cuenta)["items"]
    assert item["nombre"] == "Rosa Quispe" and item["usuario"] == "rosa_ig"
    # Lo que parece un correo o un enlace no se guarda.
    importar(
        cliente, servicio, [("h7", "PERSONA", "hola", hace(hours=2))], persona="777", nombre="rosa@correo.com"
    )
    importar(
        cliente, servicio, [("x1", "PERSONA", "hola", hace(hours=2))], persona="888", nombre="https://x.y/z"
    )
    por = {i["interlocutor"]: i["nombre"] for i in lista(cliente, cuenta)["items"]}
    assert por == {INTERLOCUTOR: "Rosa Quispe", "instagram:777": None, "instagram:888": None}
    for identidad in filas(almacen, "identidad_canal"):
        assert "@correo" not in str(identidad["evidencia"])


def test_el_nombre_publico_se_limpia():
    assert nombre_publico("  Rosa   Quispe ") == "Rosa Quispe"
    assert nombre_publico("rosa@correo.com") is None
    assert nombre_publico("ver http://malo.pe") is None
    assert nombre_publico("A" * 200) == "A" * 80
    assert nombre_publico(None) is None and nombre_publico(5) is None and nombre_publico("  ") is None


def test_un_mensaje_en_vivo_con_nombre_lo_guarda_y_un_reintento_con_otro_no_choca(
    almacen, cliente, cuenta, ig, servicio
):
    e = mensaje("instagram:17841400000001:m1", "hola")
    e["persona"]["nombre"] = "Rosa Quispe"
    r = cliente.post("/v1/redes/eventos", json=e, headers=cabeceras(servicio, e["evento_id"]))
    assert r.status_code == 200 and r.json()["aceptados"] == 1
    # El mismo evento reintentado sin nombre (o con otro) es un duplicado, no un conflicto.
    e2 = {**e, "persona": {k: v for k, v in e["persona"].items() if k != "nombre"}}
    r = cliente.post("/v1/redes/eventos", json=e2, headers=cabeceras(servicio, e["evento_id"]))
    assert r.status_code == 200 and r.json()["duplicados"] == 1
    [item] = lista(cliente, cuenta)["items"]
    assert item["nombre"] == "Rosa Quispe"
    # El nombre vive en la identidad, no repetido en el contenido del mensaje.
    [m] = filas(almacen, "mensaje")
    assert "nombre" not in m["contenido"]["persona"]


def _sesion_meta(cuenta, respuesta):
    pedidas = []

    def responder(req):
        pedidas.append(req)
        return httpx.Response(200, json=respuesta) if isinstance(respuesta, dict) else respuesta

    return httpx.Client(transport=httpx.MockTransport(responder)), pedidas


def test_la_api_de_perfil_de_messenger_pide_solo_nombre_y_apellido():
    cliente, pedidas = _sesion_meta(None, {"first_name": "Rosa", "last_name": "Quispe", "email": "r@x.com"})
    canal = MetaMessenger(cliente=cliente)
    cuenta = CuentaRed(id="c", red="messenger", id_externo="1055", credencial="EAAtoken-secreto")
    assert canal.perfil_persona(cuenta, "PSID1") == "Rosa Quispe"
    [req] = pedidas
    assert req.method == "GET" and req.url.path.endswith("/PSID1")
    assert req.url.params["fields"] == "first_name,last_name"  # nunca email ni foto
    assert (
        "EAAtoken-secreto" not in str(req.url) and req.headers["Authorization"] == "Bearer EAAtoken-secreto"
    )


def test_la_api_de_perfil_de_instagram_y_los_fallos_dan_none():
    cliente, pedidas = _sesion_meta(None, {"username": "rosa_ig", "name": "Rosa Q"})
    cuenta = CuentaRed(id="c", red="instagram", id_externo=IG, credencial="t")
    assert MetaInstagram(cliente=cliente).perfil_persona(cuenta, "IGSID1") == "Rosa Q"
    assert pedidas[0].url.params["fields"] == "username,name"
    for malo in ({}, {"error": {"code": 100}}, {"name": "a@b.com"}):
        c, _ = _sesion_meta(None, malo)
        assert MetaInstagram(cliente=c).perfil_persona(cuenta, "IGSID1") is None
    c, _ = _sesion_meta(None, httpx.Response(403, json={"error": {"code": 200}}))
    assert MetaInstagram(cliente=c).perfil_persona(cuenta, "IGSID1") is None


def test_el_participante_de_messenger_trae_su_nombre_y_se_descarta_su_correo():
    ahora_ = datetime(2026, 10, 16, 12, 0, tzinfo=UTC)
    fecha = (ahora_ - timedelta(hours=2)).strftime("%Y-%m-%dT%H:%M:%S+0000")
    pagina = "1055550000000009"
    crudo = {
        "data": [
            {
                "id": "t_1",
                "updated_time": fecha,
                "participants": {
                    "data": [
                        {"id": "PSID1", "name": "Rosa Quispe", "email": "PSID1@facebook.com"},
                        {"id": pagina, "name": "Escuela Renaser"},
                    ]
                },
                "messages": {
                    "data": [{"id": "m1", "message": "Hola", "from": {"id": "PSID1"}, "created_time": fecha}]
                },
            }
        ]
    }
    c, _ = _sesion_meta(None, crudo)
    canal = MetaMessenger(cliente=c, reloj=lambda: ahora_)
    [conv] = canal.conversaciones_recientes(
        CuentaRed(id="c", red="messenger", id_externo=pagina, credencial="t")
    )
    assert conv.nombre == "Rosa Quispe" and "@" not in repr(conv)


def test_en_vivo_el_portero_pide_el_perfil_una_vez_y_se_lo_entrega_al_bot(almacen):
    cuenta = crear_cuenta(almacen, "instagram", IG, canal=True, proposito="EVENTO", campana="k3m9x2ab")
    canales = RegistroCanales.falsos()
    canal = canales.de("instagram")
    canal.perfiles = {"9001": "Rosa Quispe"}
    bot = BotFalso()
    p = Procesador(almacen, bot, ajustes(), perfiles=Perfiles(almacen, canales, ajustes()))

    def llega(mid):
        with almacen.conexion() as conn:
            datos.guardar_evento(
                conn,
                cuenta,
                EventoEntrante(
                    evento_id=evento_id("instagram", IG, mid),
                    red="instagram",
                    cuenta_externa=IG,
                    tipo=TipoEvento.MENSAJE,
                    ocurrio_en=datetime.now(UTC),
                    persona=Persona("9001", "rosa_ig"),
                    texto="hola",
                    mensaje_id=mid,
                ),
            )
        assert p.pasar() == 1

    llega("m1")
    llega("m2")
    assert [e["persona"].get("nombre") for e in bot.eventos] == [
        "Rosa Quispe",
        None,
    ]  # el segundo, de la caché
    assert canal.consultas_perfil == 1
    [perfil] = filas(almacen, "portero_perfil", orden="consultado_en")
    assert perfil["estado"] == "OK" and "Rosa" not in str(perfil)  # la caché no guarda el nombre


def test_si_meta_no_da_el_perfil_el_evento_sigue_igual_y_se_reintenta_al_dia_siguiente(almacen):
    cuenta = crear_cuenta(almacen, "instagram", IG, canal=True, proposito="EVENTO", campana="k3m9x2ab")
    canales = RegistroCanales.falsos()
    canal = canales.de("instagram")
    canal.perfiles = {}  # Meta no lo da
    reloj = [datetime.now(UTC)]
    perfiles = Perfiles(almacen, canales, ajustes(), reloj=lambda: reloj[0])
    fila = {**_fila_de(almacen, cuenta)}
    assert perfiles.nombre(fila, "9001") is None and perfiles.nombre(fila, "9001") is None
    assert canal.consultas_perfil == 1  # no insiste
    reloj[0] += timedelta(days=1, minutes=1)
    canal.perfiles = {"9001": "Rosa"}
    assert perfiles.nombre(fila, "9001") == "Rosa"
    assert canal.consultas_perfil == 2


def _fila_de(almacen, cuenta_id):
    with almacen.conexion() as conn:
        return datos.cuenta_por_id(conn, cuenta_id)


# ============================================================================== 2. estado «Importada»


def test_lo_importado_sin_trafico_en_vivo_se_ve_importada_y_no_cuenta_como_del_bot(
    almacen, cliente, cuenta, servicio
):
    importar(cliente, servicio, [("h1", "PERSONA", "hola", hace(hours=2))])
    [item] = lista(cliente, cuenta)["items"]
    assert item["state"] == "AUTOMATICA" and item["importada"] is True
    # «Las atiende el bot» (AUTOMATICA) y «Esperan a una persona» no la cuentan; «Todas» sí.
    bot = lista(cliente, cuenta, state="AUTOMATICA")
    assert bot["items"] == [] and bot["total"] == 0 and bot["total_en_todas"] == 1
    esperan = lista(cliente, cuenta, pending="true")
    assert esperan["items"] == [] and esperan["total_en_todas"] == 1
    assert lista(cliente, cuenta)["total"] == 1


def test_con_trafico_en_vivo_ya_no_es_importada_y_si_la_atiende_el_bot(
    almacen, cliente, cuenta, ig, servicio
):
    e = mensaje("instagram:17841400000001:m1", "hola")
    assert (
        cliente.post("/v1/redes/eventos", json=e, headers=cabeceras(servicio, e["evento_id"])).status_code
        == 200
    )
    [item] = lista(cliente, cuenta, state="AUTOMATICA")["items"]
    assert item["importada"] is False


def test_tomada_por_una_persona_se_ve_tomada_aunque_sea_importada(almacen, cliente, cuenta, servicio):
    importar(cliente, servicio, [("h1", "PERSONA", "hola", hace(hours=2))])
    [item] = lista(cliente, cuenta)["items"]
    assert tomar(cliente, item).status_code == 200
    [item] = lista(cliente, cuenta, state="TOMADA")["items"]
    assert item["state"] == "TOMADA" and item["importada"] is False


# ============================================================================== 3. ventana humana de 24 h


def test_un_mensaje_importado_de_hace_13_minutos_abre_la_ventana_humana_pero_no_la_del_bot(
    almacen, cliente, cuenta, servicio
):
    cuando = hace(minutes=13)
    importar(cliente, servicio, [("h1", "PERSONA", "hola", cuando)])
    [item] = lista(cliente, cuenta)["items"]
    esperada = cuando + timedelta(hours=24)
    assert abs(datetime.fromisoformat(item["window_until"]) - esperada) < timedelta(seconds=1)
    # La ventana del BOT sigue cerrada y no hay nada pendiente para él.
    [c] = filas(almacen, "conversacion")
    assert c["ultima_entrada"] is None and c["ultima_entrada_secuencia"] == 0 == c["procesada_hasta"]
    assert c["ultima_persona"] is not None


def test_el_equipo_puede_responder_a_mano_a_un_mensaje_importado_reciente_y_el_bot_no_se_entera(
    almacen, cliente, cuenta, servicio
):
    importar(cliente, servicio, [("h1", "PERSONA", "hola", hace(minutes=13))])
    [item] = lista(cliente, cuenta)["items"]
    r = tomar(cliente, item)
    assert r.status_code == 200, r.text
    t = r.json()
    assert t["subject_ref"] and t["authorization_ref"]  # la persona escribió hace menos de 24 h
    envio = cliente.post(
        f"/v1/conversaciones/{item['conversation_id']}/mensajes",
        json=solicitud(item, t),
        headers={"Idempotency-Key": str(nuevo_id())},
    )
    assert envio.status_code == 202, envio.text
    [c] = filas(almacen, "conversacion")
    assert c["ultima_entrada"] is None and c["ultima_entrada_secuencia"] == 0 == c["procesada_hasta"]
    assert Cola(almacen).tomar() is None  # el bot no abre ningún turno
    [e] = filas(almacen, "envio")
    assert e["origen"] == "MANUAL" and e["destino_remoto"] == "portero"  # lo ejecuta el portero
    # El despachador lo juzga con la misma ventana humana y se lo pasa al portero.
    entregados = []

    class Remoto:
        plazo_acuse_s = 60

        def enviar(self, envio):
            entregados.append(envio)

    assert Despachador(almacen, object(), remoto=Remoto()).una_vez() is True
    [salida] = entregados
    assert salida["interlocutor"] == INTERLOCUTOR and salida["contexto"]["ventana"] == "MENSAJERIA_24H"
    assert filas(almacen, "envio")[0]["estado"] == "DESPACHANDO"
    assert c["ultima_entrada"] is None  # sigue sin ventana para el bot


def test_pasadas_24_horas_del_mensaje_importado_no_se_puede_responder(almacen, cliente, cuenta, servicio):
    importar(cliente, servicio, [("h1", "PERSONA", "hola", hace(hours=30))])
    [item] = lista(cliente, cuenta)["items"]
    assert datetime.fromisoformat(item["window_until"]) < datetime.now(UTC)
    t = tomar(cliente, item).json()
    assert t.get("subject_ref") is None and t.get("authorization_ref") is None


def test_solo_cuenta_lo_que_escribio_la_persona_no_lo_que_respondio_la_cuenta(
    almacen, cliente, cuenta, servicio
):
    importar(
        cliente,
        servicio,
        [("h1", "PERSONA", "hola", hace(hours=30)), ("h2", "CUENTA", "te respondimos", hace(minutes=5))],
    )
    [item] = lista(cliente, cuenta)["items"]
    assert datetime.fromisoformat(item["window_until"]) < datetime.now(UTC)


def test_la_ventana_usa_el_mensaje_mas_reciente_sea_en_vivo_o_importado(
    almacen, cliente, cuenta, ig, servicio
):
    importar(cliente, servicio, [("h1", "PERSONA", "hola", hace(hours=30))])
    [antes] = lista(cliente, cuenta)["items"]
    assert datetime.fromisoformat(antes["window_until"]) < datetime.now(UTC)
    e = mensaje("instagram:17841400000001:m9", "sigo aquí")
    assert (
        cliente.post("/v1/redes/eventos", json=e, headers=cabeceras(servicio, e["evento_id"])).status_code
        == 200
    )
    [despues] = lista(cliente, cuenta)["items"]
    assert datetime.fromisoformat(despues["window_until"]) > datetime.now(UTC) + timedelta(hours=23)
