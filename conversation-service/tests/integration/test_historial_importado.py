"""Historial importado de redes (spec 014): los DMs recientes se VEN en la Bandeja, y nada más.

Meta falso y bot real (sin red). REGLA CRÍTICA que se prueba: lo importado es solo historia. Con la cuenta
encendida y una regla que coincidiría con el texto, la importación deja cero envíos, cero decisiones, cero
interacciones y el cupo en cero; el bot no abre turno; no es un evento nuevo.
"""

import ast
from datetime import UTC, datetime, timedelta
from pathlib import Path

import pytest
from conftest import entrada
from fastapi.testclient import TestClient
from portero_util import SERVICIO, app_portero, crear_cuenta, crear_regla_generica
from redes_util import IG, INTERLOCUTOR, PERSONA, cabeceras, cuenta_instagram, filas, mensaje, token_servicio

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.modelos import nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.portero import datos
from renaser_conversacion.portero.canales.historia import (
    ConversacionHistoria,
    ErrorHistoria,
    MensajeHistoria,
)
from renaser_conversacion.portero.canales.puerto import EventoEntrante, Persona, TipoEvento, evento_id
from renaser_conversacion.portero.canales.registro import RegistroCanales
from renaser_conversacion.portero.workers import cupos, historial
from renaser_conversacion.portero.workers.bot import BotFalso, ClienteBotHttp
from renaser_conversacion.portero.workers.eventos import Procesador
from renaser_conversacion.workers.cola import Cola
from renaser_conversacion.workers.turnos import Turnos

TOKEN_META = "EAAtoken-de-pagina-que-nunca-se-ve"
TOKEN_BOT = "token-del-portero-para-el-bot"


def en(**atras) -> datetime:
    return datetime.now(UTC) - timedelta(**atras)


def entrega(mensajes, persona=PERSONA, usuario="rosa_ig", cuenta=IG, red="INSTAGRAM"):
    """El cuerpo de `POST /v1/redes/historial`."""
    return {
        "red": red,
        "cuenta_externa": cuenta,
        "conversaciones": [
            {
                "persona": {"id_externo": persona, **({"usuario": usuario} if usuario else {})},
                "mensajes": [
                    {"mensaje_id": mid, "de": de, "texto": texto, "ocurrio_en": cuando.isoformat()}
                    for mid, de, texto, cuando in mensajes
                ],
            }
        ],
    }


def charla():
    return [
        ("h1", "PERSONA", "Hola, ¿tienen el catálogo?", en(days=3, hours=2)),
        ("h2", "CUENTA", "Claro, te lo enviamos", en(days=3, hours=1)),
        ("h3", "PERSONA", "Gracias", en(days=2)),
    ]


# ---------------------------------------------------------------------------------------------- el bot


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


def importar(api, token, cuerpo):
    r = api.post("/v1/redes/historial", json=cuerpo, headers=cabeceras(token))
    assert r.status_code == 200, r.text
    return r.json()


def mensajes_de(almacen, **where):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM mensaje ORDER BY secuencia").fetchall()


def test_guarda_la_historia_en_orden_marcada_y_con_su_fecha_original(almacen, api, token):
    r = importar(api, token, entrega(charla()))
    assert r == {
        "conversaciones": 1,
        "mensajes_nuevos": 3,
        "mensajes_repetidos": 0,
        "omitidas_con_trafico": 0,
        "descartados": 0,
    }
    ms = mensajes_de(almacen)
    assert [m["texto"] for m in ms] == ["Hola, ¿tienen el catálogo?", "Claro, te lo enviamos", "Gracias"]
    assert [m["direccion"] for m in ms] == ["ENTRANTE", "SALIENTE", "ENTRANTE"]
    assert all(m["procedencia"] == "IMPORTADO" and m["contenido"]["importado"] for m in ms)
    assert [m["secuencia"] for m in ms] == [1, 2, 3]
    assert ms[0]["occurred_at"] < ms[1]["occurred_at"] < ms[2]["occurred_at"]
    assert ms[0]["occurred_at"] < en(days=3)  # su fecha original, no la de hoy
    assert ms[0]["provider_message_id"] == f"instagram:{IG}:h1"
    [identidad] = [i for i in filas(almacen, "identidad_canal") if i["interlocutor"] == INTERLOCUTOR]
    assert identidad["evidencia"]["usuario"] == "rosa_ig"


async def test_solo_historia_no_abre_turno_ni_envio_ni_ventana_ni_atribucion(almacen, api, token):
    importar(api, token, entrega(charla()))
    [c] = filas(almacen, "conversacion")
    assert c["ultima_entrada"] is None  # no abre la ventana de 24 h
    assert c["ultima_entrada_secuencia"] == 0 == c["procesada_hasta"]  # nada pendiente para el bot
    assert c["atencion"] == "AUTOMATICA"
    assert Cola(almacen).tomar() is None
    assert not await Turnos(almacen, Coordinador(almacen.settings)).una_vez()
    for tabla in ("envio", "autorizacion_envio", "atribucion_campana", "supresion", "observacion", "medio"):
        assert filas(almacen, tabla) == [], tabla


def test_un_stop_importado_no_da_de_baja_a_nadie(almacen, api, token):
    importar(api, token, entrega([("h1", "PERSONA", "STOP", en(days=1))]))
    assert filas(almacen, "supresion") == []


def test_es_idempotente_por_id_de_mensaje(almacen, api, token):
    importar(api, token, entrega(charla()))
    antes = mensajes_de(almacen)
    r = importar(api, token, entrega(charla()))
    assert r["mensajes_nuevos"] == 0 and r["mensajes_repetidos"] == 3 and r["conversaciones"] == 0
    assert mensajes_de(almacen) == antes
    assert len(filas(almacen, "conversacion")) == 1


def test_una_segunda_importacion_agrega_solo_lo_posterior_y_en_orden(almacen, api, token):
    importar(api, token, entrega(charla()))
    mas = [*charla(), ("h4", "CUENTA", "¿Algo más?", en(days=1)), ("h0", "PERSONA", "viejo", en(days=9))]
    r = importar(api, token, entrega(mas))
    assert r["mensajes_nuevos"] == 1 and r["descartados"] == 1
    assert [m["texto"] for m in mensajes_de(almacen)][-1] == "¿Algo más?"
    assert [m["secuencia"] for m in mensajes_de(almacen)] == [1, 2, 3, 4]


def test_si_luego_llega_por_webhook_un_mensaje_ya_importado_no_se_duplica(almacen, api, token):
    importar(api, token, entrega([("m1", "PERSONA", "hola desde antes", en(days=1))]))
    e = mensaje(f"instagram:{IG}:m1", "otro texto que Meta entrega distinto")
    r = api.post("/v1/redes/eventos", json=e, headers=cabeceras(token, e["evento_id"]))
    assert r.status_code == 200 and r.json() == {"aceptados": 0, "duplicados": 1}
    [m] = mensajes_de(almacen)
    assert m["procedencia"] == "IMPORTADO" and m["texto"] == "hola desde antes"


async def test_un_mensaje_nuevo_en_vivo_se_atiende_y_solo_ese(almacen, api, token):
    importar(api, token, entrega(charla()))
    e = mensaje(f"instagram:{IG}:vivo1", "hola, soy yo otra vez")
    assert api.post("/v1/redes/eventos", json=e, headers=cabeceras(token, e["evento_id"])).status_code == 200
    turno = Cola(almacen).tomar()
    assert turno is not None
    assert [m["texto"] for m in turno["entradas"]] == ["hola, soy yo otra vez"]
    assert all(m["procedencia"] == "VIVO" for m in turno["historial"])  # el bot no lee la historia importada


def test_una_conversacion_con_trafico_en_vivo_no_se_toca_para_no_desordenarla(almacen, api, token):
    e = mensaje(f"instagram:{IG}:vivo1", "hola en vivo")
    api.post("/v1/redes/eventos", json=e, headers=cabeceras(token, e["evento_id"]))
    r = importar(api, token, entrega(charla()))
    assert r["omitidas_con_trafico"] == 1 and r["mensajes_nuevos"] == 0
    assert [m["procedencia"] for m in mensajes_de(almacen)] == ["VIVO"]


def test_no_reimporta_a_quien_pidio_borrar_sus_datos(almacen, api, token, ig):
    import hashlib

    sujeto = hashlib.sha256(f"{ig['ambito']}:{INTERLOCUTOR}".encode()).hexdigest()
    with almacen.conexion() as conn:
        conn.execute(
            "INSERT INTO tombstone(id,ambito,sujeto,revision,sistemas_pendientes,eliminado_at) "
            "VALUES(%s,%s,%s,1,'[]'::jsonb,now())",
            (nuevo_id(), ig["ambito"], sujeto),
        )
    r = importar(api, token, entrega(charla()))
    assert r["mensajes_nuevos"] == 0 and r["descartados"] == 3
    assert mensajes_de(almacen) == []


def test_mensaje_sin_texto_se_guarda_como_adjunto_sin_inventar_texto(almacen, api, token):
    cuerpo = entrega([("h1", "PERSONA", None, en(days=1))])
    importar(api, token, cuerpo)
    [m] = mensajes_de(almacen)
    assert m["texto"] == "" and m["tipo"] == "unsupported" and m["contenido"]["importado"] is True


def test_exige_credencial_de_la_cuenta_y_contrato_estricto(almacen, api, token, ig):
    assert api.post("/v1/redes/historial", json=entrega(charla())).status_code == 401
    otra = Autenticacion(almacen).alta_servicio(ig["ambito"], ["channel:read"], [ig["id"]])
    assert api.post("/v1/redes/historial", json=entrega(charla()), headers=cabeceras(otra)).status_code == 403
    ajena = entrega(charla(), cuenta="999999")
    assert api.post("/v1/redes/historial", json=ajena, headers=cabeceras(token)).status_code == 403
    raro = entrega(charla()) | {"extra": 1}
    assert api.post("/v1/redes/historial", json=raro, headers=cabeceras(token)).status_code == 422
    largo = entrega(charla())
    largo["conversaciones"][0]["mensajes"][0]["mensaje_id"] = "con espacio"
    assert api.post("/v1/redes/historial", json=largo, headers=cabeceras(token)).status_code == 422


def test_la_bandeja_la_muestra_con_canal_usuario_orden_y_quien_escribio(almacen, ig, cuenta):
    Autenticacion(almacen).alta_operador(
        cuenta["ambito"],
        "rosa-historia",
        "solo-pruebas-12345678",
        ["chat:read", "chat:assign", "chat:send"],
        [cuenta["id"], ig["id"]],
    )
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        r = client.post("/v1/sesion", json={"login": "rosa-historia", "password": "solo-pruebas-12345678"})
        client.headers["X-CSRF-Token"] = r.json()["csrf_token"]
        tk = token_servicio(almacen, ig)
        importar(client, tk, entrega(charla()))
        lista = client.get(
            "/v1/conversaciones", params={"account_id": str(cuenta["id"]), "canal": "instagram"}
        )
        [item] = lista.json()["items"]
        assert item["canal"] == "instagram" and item["usuario"] == "rosa_ig"
        assert item["interlocutor"] == INTERLOCUTOR and item["last_activity"] is not None
        # La ventana humana sale de la fecha REAL del último mensaje de la persona (hace 2 días: cerrada).
        assert item["window_until"] is not None and item["window_until"] < datetime.now(UTC).isoformat()
        assert item["importada"] is True
        ms = client.get(f"/v1/conversaciones/{item['conversation_id']}/mensajes").json()["items"]
        assert [m["direction"] for m in ms] == ["ENTRANTE", "SALIENTE", "ENTRANTE"]
        assert [m["sequence"] for m in ms] == [1, 2, 3]
        assert all(m["content"]["importado"] is True for m in ms)
        assert [m["content"]["body"] for m in ms][0] == "Hola, ¿tienen el catálogo?"
        assert ms[0]["occurred_at"] < ms[2]["occurred_at"]


# ----------------------------------------------------------------------------------- el portero


class BotRegistrado(TestClient):
    """El bot real; anota a qué rutas le habla el portero."""

    rutas: list

    def request(self, method, url, **kw):
        self.rutas.append((method, str(url).split("http://bot")[-1].split("?")[0]))
        return super().request(method, url, **kw)


@pytest.fixture
def mundo(almacen):
    almacen.crear_cuenta("renaser-demo", "111", "NUEVO")
    portero_id = crear_cuenta(almacen, "instagram", IG, canal=True, token=TOKEN_META)
    with almacen.conexion() as conn:
        canal_id = conn.execute("SELECT id FROM cuenta_canal WHERE proveedor='instagram'").fetchone()["id"]
        conn.execute(
            "UPDATE portero_cuenta SET id_pagina='1055550000000009', webhook_suscrito=true WHERE id=%s",
            (portero_id,),
        )
    cuenta_canal = {"id": canal_id, "ambito": "renaser-demo"}
    bot = BotRegistrado(crear_app(almacen.settings, almacen))
    bot.rutas = []
    cliente_bot = ClienteBotHttp(
        "http://bot",
        Autenticacion(almacen).alta_servicio("renaser-demo", ["channel:send"], [cuenta_canal["id"]]),
        bot,
    )
    canales = RegistroCanales.falsos()
    app, _ = app_portero(almacen, canales, bot=cliente_bot)
    portero = TestClient(app, headers={"Authorization": f"Bearer {SERVICIO}"})
    canales.de("instagram").historia = [
        ConversacionHistoria(
            PERSONA,
            "rosa_ig",
            en(days=2),
            tuple(MensajeHistoria(i, de, t, c) for i, de, t, c in charla()),
        )
    ]
    return almacen, portero_id, portero, canales.de("instagram"), bot, cliente_bot, app


def contar(almacen, tabla):
    with almacen.conexion() as conn:
        return conn.execute(f"SELECT count(*) AS n FROM {tabla}").fetchone()["n"]  # noqa: S608


CUENTA_RUTA = f"/interno/v1/cuentas/cuenta:instagram:{IG}/importar-recientes"


def cuerpo_de(r):
    assert r.status_code == 200, r.text
    return r.json()


def test_el_endpoint_importa_y_deja_la_historia_en_el_bot(mundo):
    almacen, _, portero, _, bot, _, _ = mundo
    r = cuerpo_de(portero.post(CUENTA_RUTA))
    assert r["estado"] == "OK" and r["conversaciones"] == 1 and r["mensajes_nuevos"] == 3
    assert [m["procedencia"] for m in mensajes_de(almacen)] == ["IMPORTADO"] * 3
    assert bot.rutas == [("POST", "/v1/redes/historial")]  # al bot solo le entrega historia
    assert TOKEN_META not in str(r)


def test_lo_importado_nunca_dispara_reglas_bot_envios_cupo_ni_embudo(mundo):
    """Cuenta ENCENDIDA y reglas que coincidirían con lo importado: cero decisiones y cero envíos."""
    almacen, portero_id, portero, canal, bot, cliente_bot, app = mundo
    with almacen.conexion() as conn:
        conn.execute("UPDATE portero_cuenta SET estado='ACTIVA'")
    crear_regla_generica(
        almacen,
        portero_id,
        "PALABRA_EN_DM",
        [{"accion": "ENVIAR_DM", "texto": "Aquí tienes el catálogo"}, {"accion": "ETIQUETAR"}],
        parametros={"palabras": ["catálogo", "catalogo", "hola"], "modo": "CONTIENE"},
        etiqueta="catalogo",
    )
    crear_regla_generica(almacen, portero_id, "CUALQUIER_DM", [{"accion": "ENVIAR_DM", "texto": "hola"}])
    cuerpo_de(portero.post(CUENTA_RUTA))
    # Ni el procesador de eventos del portero ni el bot tienen nada que hacer.
    sombra = BotFalso()  # lo que el procesador le entregaría al bot
    procesador = Procesador(almacen, sombra, app.state.ajustes)
    assert procesador.pasar() == 0 and sombra.eventos == []
    for tabla in (
        "portero_evento",
        "portero_envio",
        "portero_interaccion",
        "envio",
        "autorizacion_envio",
        "atribucion_campana",
        "portero_cupo",
        "portero_vinculo_token",
        "portero_embudo_dia",
        "portero_sobre",
    ):
        assert contar(almacen, tabla) == 0, tabla
    with almacen.conexion() as conn:
        assert cupos.uso_actual(conn, portero_id) == {}  # ningún envío gastó cupo
        [c] = conn.execute("SELECT * FROM portero_cuenta").fetchall()
    assert c["estado"] == "ACTIVA" and c["ultimo_error"] is None  # leer no frena ni daña la cuenta
    assert bot.rutas == [("POST", "/v1/redes/historial")]
    assert canal.enviados == [] and canal.respuestas_publicas == []
    assert Cola(almacen).tomar() is None
    # CONTROL: las mismas reglas SÍ habrían respondido a un mensaje nuevo con ese texto.
    ev = EventoEntrante(
        evento_id=evento_id("instagram", IG, "vivo-1"),
        red="instagram",
        cuenta_externa=IG,
        tipo=TipoEvento.MENSAJE,
        ocurrio_en=datetime.now(UTC),
        persona=Persona(PERSONA, "rosa_ig"),
        texto="hola, quiero el catálogo",
        mensaje_id="vivo-1",
    )
    with almacen.conexion() as conn:
        datos.guardar_evento(conn, portero_id, ev)
    assert procesador.pasar() == 1
    assert contar(almacen, "portero_interaccion") >= 1
    assert [e["tipo"] for e in sombra.eventos] == ["DISPARO"]


def test_funciona_con_la_cuenta_apagada(mundo):
    almacen, _, portero, canal, *_ = mundo
    with almacen.conexion() as conn:
        assert conn.execute("SELECT estado FROM portero_cuenta").fetchone()["estado"] == "ACTIVA"
        conn.execute("UPDATE portero_cuenta SET estado='PAUSADA'")
    r = cuerpo_de(portero.post(CUENTA_RUTA))
    assert r["estado"] == "OK" and r["mensajes_nuevos"] == 3 and canal.lecturas_historia == 1


def test_el_endpoint_pide_credencial_y_conoce_la_cuenta(mundo):
    _, _, portero, *_ = mundo
    assert TestClient(portero.app).post(CUENTA_RUTA).status_code == 401
    r = portero.post("/interno/v1/cuentas/cuenta:instagram:000/importar-recientes")
    assert r.status_code == 404 and r.json()["detail"]["code"] == "cuenta_desconocida"


def test_repetir_el_boton_enseguida_espera_y_no_vuelve_a_llamar_a_meta(mundo):
    almacen, _, portero, canal, *_ = mundo
    assert cuerpo_de(portero.post(CUENTA_RUTA))["estado"] == "OK"
    segunda = cuerpo_de(portero.post(CUENTA_RUTA))
    assert segunda["estado"] == "ESPERA" and "unos minutos" in segunda["aviso"]
    assert canal.lecturas_historia == 1
    with almacen.conexion() as conn:
        conn.execute("UPDATE portero_cuenta SET historial_en = now() - interval '6 minutes'")
    tercera = cuerpo_de(portero.post(CUENTA_RUTA))
    assert (
        tercera["estado"] == "OK" and tercera["mensajes_nuevos"] == 0 and tercera["mensajes_repetidos"] == 3
    )
    assert contar(almacen, "mensaje") == 3  # idempotente de punta a punta


@pytest.mark.parametrize(
    ("error", "contiene"),
    [
        (ErrorHistoria("permiso", "Falta instagram_manage_messages"), "instagram_manage_messages"),
        (ErrorHistoria("sin_acceso", "activa «Permitir acceso a los mensajes»"), "Permitir acceso"),
        (ErrorHistoria("ritmo", "Meta pide esperar", transitorio=True), "esperar"),
    ],
)
def test_los_errores_de_meta_vuelven_como_aviso_y_no_guardan_nada(mundo, error, contiene):
    almacen, _, portero, canal, bot, *_ = mundo
    canal.error_historia = error
    r = cuerpo_de(portero.post(CUENTA_RUTA))
    assert r["estado"] == "ERROR" and contiene in r["aviso"] and "transitorio" not in r
    assert contar(almacen, "mensaje") == 0 and bot.rutas == []
    salud = portero.get(f"/interno/v1/cuentas/cuenta:instagram:{IG}/salud").json()
    assert salud["historial"]["estado"] == "ERROR" and contiene in salud["historial"]["aviso"]


def test_sin_resultados_en_instagram_avisa_de_permitir_acceso_a_mensajes(mundo):
    _, _, portero, canal, *_ = mundo
    canal.historia = []
    r = cuerpo_de(portero.post(CUENTA_RUTA))
    assert r["estado"] == "OK" and r["conversaciones"] == 0 and "Permitir acceso a los mensajes" in r["aviso"]


def test_sin_credencial_o_requiere_reconexion_pide_reconectar(mundo):
    almacen, _, portero, canal, *_ = mundo
    with almacen.conexion() as conn:
        conn.execute("UPDATE portero_cuenta SET estado='REQUIERE_RECONEXION'")
    r = cuerpo_de(portero.post(CUENTA_RUTA))
    assert r["estado"] == "ERROR" and "reconect" in r["aviso"].lower() and canal.lecturas_historia == 0


def test_si_el_bot_no_responde_se_avisa_sin_perder_nada(mundo):
    almacen, _, portero, canal, bot, cliente_bot, _ = mundo
    cliente_bot.url = ""
    r = cuerpo_de(portero.post(CUENTA_RUTA))
    assert r["estado"] == "ERROR" and "no se pudieron guardar" in r["aviso"]


def test_el_token_no_aparece_en_logs_ni_en_respuestas(mundo, caplog):
    almacen, _, portero, canal, *_ = mundo
    caplog.set_level(0)
    respuestas = [portero.post(CUENTA_RUTA).text]
    canal.error_historia = ErrorHistoria("meta_error", "Meta respondió con un error")
    with almacen.conexion() as conn:
        conn.execute("UPDATE portero_cuenta SET historial_en = NULL")
    respuestas.append(portero.post(CUENTA_RUTA).text)
    respuestas.append(portero.get(f"/interno/v1/cuentas/cuenta:instagram:{IG}/salud").text)
    assert all(TOKEN_META not in t for t in respuestas)
    assert TOKEN_META not in caplog.text
    with almacen.conexion() as conn:
        assert TOKEN_META not in str(conn.execute("SELECT historial_resumen FROM portero_cuenta").fetchall())


# ----------------------------------------------------------- una vez al conectar (trabajador)


def test_el_trabajador_importa_una_sola_vez_al_conectar(mundo):
    almacen, _, _, canal, _, cliente_bot, app = mundo
    imp = historial.Importador(almacen, RegistroCanalesDe(canal), cliente_bot, app.state.ajustes)
    assert imp.pasar() == 1 and contar(almacen, "mensaje") == 3
    assert imp.pasar() == 0 and canal.lecturas_historia == 1  # ya no vuelve solo


def test_un_fallo_pasajero_se_reintenta_con_pausa_y_uno_definitivo_no(mundo):
    almacen, _, _, canal, _, cliente_bot, app = mundo
    imp = historial.Importador(almacen, RegistroCanalesDe(canal), cliente_bot, app.state.ajustes)
    canal.error_historia = ErrorHistoria("ritmo", "Meta pide esperar", transitorio=True)
    assert imp.pasar() == 1
    assert imp.pasar() == 0  # todavía no pasó la pausa
    with almacen.conexion() as conn:
        conn.execute("UPDATE portero_cuenta SET historial_en = now() - interval '20 minutes'")
    canal.error_historia = None
    assert imp.pasar() == 1 and canal.lecturas_historia == 2 and contar(almacen, "mensaje") == 3
    # un error definitivo (falta un permiso) no se reintenta solo
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE portero_cuenta SET historial_estado=NULL, historial_en=NULL, historial_intentos=0"
        )
    canal.error_historia = ErrorHistoria("permiso", "Falta un permiso")
    assert imp.pasar() == 1
    with almacen.conexion() as conn:
        conn.execute("UPDATE portero_cuenta SET historial_en = now() - interval '20 minutes'")
    assert imp.pasar() == 0 and canal.lecturas_historia == 3


def test_no_trabaja_con_cuentas_sin_credencial_ni_cuenta_del_bot(mundo):
    almacen, _, _, canal, _, cliente_bot, app = mundo
    with almacen.conexion() as conn:
        conn.execute("UPDATE portero_cuenta SET credencial_cifrada=NULL")
    imp = historial.Importador(almacen, RegistroCanalesDe(canal), cliente_bot, app.state.ajustes)
    assert imp.pasar() == 0 and canal.lecturas_historia == 0


class RegistroCanalesDe(RegistroCanales):
    def __init__(self, canal):
        super().__init__({"instagram": canal})


# --------------------------------------------------------------------- la garantía por construcción


def test_el_importador_no_usa_reglas_envios_cupos_ni_embudo():
    """Por diseño: el módulo no importa nada que decida, responda, envíe o cuente cupo."""
    fuente = Path(historial.__file__).read_text()
    importados = set()
    for nodo in ast.walk(ast.parse(fuente)):
        if isinstance(nodo, ast.ImportFrom):
            importados.add(nodo.module or "")
            importados.update(f"{nodo.module}.{a.name}" for a in nodo.names)
        elif isinstance(nodo, ast.Import):
            importados.update(a.name for a in nodo.names)
    prohibidos = (
        "workers.eventos",
        "workers.envios",
        "workers.cupos",
        "dominio.embudo",
        "dominio.vinculo",
        "dominio.reglas",
        "dominio.acciones",
        "dominio.disparadores",
        "flujo",
    )
    assert not [i for i in importados if any(i.endswith(p) or f".{p}" in i for p in prohibidos)]
    # y su SQL nunca toca las tablas de eventos, envíos, cupos, embudo ni vínculo
    arbol = ast.parse(fuente)
    docs = {
        id(n.body[0].value)
        for n in ast.walk(arbol)
        if isinstance(getattr(n, "body", None), list)
        and isinstance(n.body[0], ast.Expr)
        and isinstance(getattr(n.body[0], "value", None), ast.Constant)
    }
    sql = " ".join(
        n.value
        for n in ast.walk(arbol)
        if isinstance(n, ast.Constant) and isinstance(n.value, str) and id(n) not in docs
    )
    for tabla in (
        "portero_evento",
        "portero_envio",
        "portero_interaccion",
        "portero_cupo",
        "portero_embudo_dia",
        "portero_vinculo_token",
        "portero_regla",
        "envio",
    ):
        assert tabla not in sql.replace("portero_cuenta", ""), tabla


def test_la_migracion_no_toca_lo_existente():
    sql = (Path(__file__).resolve().parents[2] / "migrations" / "023_historial_importado.sql").read_text()
    assert "DROP" not in sql.upper().replace("--", "") and "DEFAULT 'VIVO'" in sql


def test_los_mensajes_en_vivo_siguen_siendo_vivos(almacen, api, token, cuenta):
    almacen.ingresar([entrada("w1", "hola")])
    assert {m["procedencia"] for m in mensajes_de(almacen)} == {"VIVO"}
