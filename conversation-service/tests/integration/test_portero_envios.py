"""T024: cola de envíos por cuenta, cupo atómico, clasificación, acuse al bot, devolución de cupo y freno."""

from uuid import uuid4

import pytest
from fastapi.testclient import TestClient
from portero_util import SERVICIO, ajustes, app_portero, crear_cuenta

from renaser_conversacion.portero.canales.registro import RegistroCanales
from renaser_conversacion.portero.workers import cupos, envios
from renaser_conversacion.portero.workers.bot import BotFalso
from renaser_conversacion.portero.workers.envios import Despachador

A, B = "17841400000000001", "17841400000000002"


@pytest.fixture
def mundo(almacen):
    canales = RegistroCanales.falsos()
    bot = BotFalso()
    d = Despachador(almacen, canales, bot, ajustes())
    return almacen, canales, bot, d


def encolar(almacen, cuenta=A, *, comentario="c1", persona=None, texto="Hola", prioridad=100, **kw):
    envio_id = uuid4()
    with almacen.conexion() as conn:
        envios.encolar(
            conn,
            envio_id=envio_id,
            red="instagram",
            cuenta_externa=cuenta,
            persona_id=persona,
            comentario_id=None if persona else comentario,
            contenido={"texto": texto},
            prioridad=prioridad,
            **kw,
        )
    return envio_id


def fila(almacen, envio_id):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM portero_envio WHERE id=%s", (envio_id,)).fetchone()


def sql(almacen, texto, params=()):
    with almacen.conexion() as conn:
        cur = conn.execute(texto, params)
        return cur.fetchall() if cur.description else []


def test_privada_con_colchon_nunca_pasa_de_750_por_hora(almacen):
    cuenta = crear_cuenta(almacen)
    assert cupos.tope_de("PRIVADA", None) == 600  # arranque al 80 % de 750
    assert cupos.tope_de("PRIVADA", {"privada_h": 9999}) == 750  # nunca por encima del techo de Meta
    assert cupos.tope_de("PRIVADA", {"privada_h": 100}) == 100
    assert cupos.tope_de("DM", None) == 3000 and cupos.tope_de("PUBLICA", None) == 300
    with almacen.conexion() as conn:
        ok = sum(cupos.reservar(conn, cuenta, "PRIVADA", {}) is not None for _ in range(800))
    assert ok == 600


def test_envia_y_acusa_al_bot(mundo):
    almacen, canales, bot, d = mundo
    crear_cuenta(almacen)
    e = encolar(almacen)
    assert d.pasar() == 1
    f = fila(almacen, e)
    assert f["estado"] == "ENTREGADO" and f["resultado"]["acuse"] == "OK" and f["intentos"] == 1
    assert bot.acuses[0][:2] == (str(e), "ENTREGADO") and bot.acuses[0][2]
    (enviado,) = canales.de("instagram").enviados
    assert enviado.destino.comentario_id == "c1" and enviado.contexto.envio_id == str(e)


def test_el_rechazo_definitivo_devuelve_el_cupo(mundo):
    almacen, canales, bot, d = mundo
    crear_cuenta(almacen)
    canales.de("instagram").programar_fallo(100, 33)  # el comentario ya no existe
    e = encolar(almacen)
    d.pasar()
    assert fila(almacen, e)["estado"] == "RECHAZADO"
    assert bot.acuses[0][1] == "RECHAZADO" and "comentario" in bot.acuses[0][3]
    (c,) = sql(almacen, "SELECT usados, tope FROM portero_cupo")
    assert c["usados"] == 0 and c["tope"] == 600


def test_incierto_no_se_reintenta_ni_devuelve_cupo(mundo):
    almacen, canales, bot, d = mundo
    crear_cuenta(almacen)
    canales.de("instagram").programar_fallo(1)
    e = encolar(almacen)
    d.pasar()
    d.pasar()
    d.pasar()
    assert len(canales.de("instagram").enviados) == 1  # una sola llamada a Meta, jamás un reintento ciego
    assert fila(almacen, e)["estado"] == "INCIERTO" and bot.acuses[0][1] == "INCIERTO"
    assert sql(almacen, "SELECT usados FROM portero_cupo")[0]["usados"] == 1


def test_red_caida_tambien_es_incierto(mundo):
    almacen, canales, bot, d = mundo
    crear_cuenta(almacen)
    canales.de("instagram").programar_fallo(None)
    e = encolar(almacen)
    d.pasar()
    d.pasar()
    assert fila(almacen, e)["estado"] == "INCIERTO" and len(canales.de("instagram").enviados) == 1


def test_limite_de_meta_reintenta_con_espera_y_tras_tres_reintentos_salta(mundo):
    almacen, canales, bot, d = mundo
    crear_cuenta(almacen)
    canales.de("instagram").programar_fallo(4, veces=4)
    e = encolar(almacen)
    d.pasar()
    f = fila(almacen, e)
    assert f["estado"] == "PENDIENTE" and f["intentos"] == 1 and bot.acuses == []
    espera = sql(almacen, "SELECT extract(epoch FROM no_antes_de - now()) AS s FROM portero_envio")[0]["s"]
    assert 1700 < espera <= 1800  # 30 minutos
    assert d.pasar() == 0  # todavía no toca
    sql(almacen, "UPDATE portero_envio SET no_antes_de = now()")
    d.pasar()
    espera = sql(almacen, "SELECT extract(epoch FROM no_antes_de - now()) AS s FROM portero_envio")[0]["s"]
    assert 3500 < espera <= 3600  # 1 hora
    sql(almacen, "UPDATE portero_envio SET no_antes_de = now()")
    d.pasar()
    espera = sql(almacen, "SELECT extract(epoch FROM no_antes_de - now()) AS s FROM portero_envio")[0]["s"]
    assert 7100 < espera <= 7200  # 2 horas
    # tres límites seguidos ya frenaron la cuenta; al pasar el freno vuelve a intentar el cuarto
    assert sql(almacen, "SELECT estado FROM portero_cuenta")[0]["estado"] == "LIMITADA"
    sql(almacen, "UPDATE portero_cuenta SET estado='ACTIVA'")
    sql(almacen, "UPDATE portero_envio SET no_antes_de = now()")
    d.pasar()
    f = fila(almacen, e)
    assert f["estado"] == "RECHAZADO" and f["intentos"] == 4 and f["resultado"]["motivo"] == "saltado: cupo"
    assert bot.acuses[0][1] == "RECHAZADO"
    assert sql(almacen, "SELECT usados FROM portero_cupo")[0]["usados"] == 0  # nada salió: cupo devuelto


def test_el_freno_limita_la_cuenta_tras_varios_limites(mundo):
    almacen, canales, bot, d = mundo
    cuenta = crear_cuenta(almacen)
    canales.de("instagram").programar_fallo(368, veces=3)
    for i in range(3):
        encolar(almacen, comentario=f"c{i}")
    for _ in range(3):
        d.pasar()
        sql(almacen, "UPDATE portero_envio SET no_antes_de = now()")
    c = sql(almacen, "SELECT estado, ultimo_error FROM portero_cuenta WHERE id=%s", (cuenta,))[0]
    assert c["estado"] == "LIMITADA" and "frenada" in c["ultimo_error"]
    assert d.pasar() == 0  # limitada: no envía y conserva la cola
    assert (
        sql(almacen, "SELECT count(*) AS n FROM portero_envio WHERE estado='PENDIENTE'")[0]["n"] == 3
    )  # el primero agotó sus 3 intentos; los otros dos siguen en cola
    # pasado el freno la cuenta vuelve sola
    sql(almacen, "UPDATE portero_cuenta SET ultimo_error_en = now() - interval '2 hours'")
    assert d.pasar() >= 1
    assert sql(almacen, "SELECT estado FROM portero_cuenta")[0]["estado"] == "ACTIVA"


def test_token_invalido_pide_reconexion_y_conserva_la_cola(mundo):
    almacen, canales, bot, d = mundo
    cuenta = crear_cuenta(almacen)
    canales.de("instagram").programar_fallo(190)
    primero, segundo = encolar(almacen, comentario="c1"), encolar(almacen, comentario="c2")
    d.pasar()
    assert fila(almacen, primero)["estado"] == "RECHAZADO"
    assert sql(almacen, "SELECT estado FROM portero_cuenta WHERE id=%s", (cuenta,))[0]["estado"] == (
        "REQUIERE_RECONEXION"
    )
    assert d.pasar() == 0
    assert fila(almacen, segundo)["estado"] == "PENDIENTE"


def test_una_cuenta_agotada_no_frena_a_las_demas(mundo):
    almacen, canales, bot, d = mundo
    crear_cuenta(almacen, id_externo=A, limites={"privada_h": 3})
    crear_cuenta(almacen, id_externo=B)
    for i in range(30):
        encolar(almacen, A, comentario=f"a{i}")
    for i in range(10):
        encolar(almacen, B, comentario=f"b{i}")
    for _ in range(12):
        d.pasar()
    por_cuenta = {}
    for e in canales.de("instagram").enviados:
        por_cuenta[e.cuenta_id] = por_cuenta.get(e.cuenta_id, 0) + 1
    ids = {f["id_externo"]: str(f["id"]) for f in sql(almacen, "SELECT id, id_externo FROM portero_cuenta")}
    assert por_cuenta[ids[A]] == 3  # agotó SU cupo
    assert por_cuenta[ids[B]] == 10  # la otra cuenta no se enteró


def test_rotacion_justa_un_envio_por_cuenta_por_pasada(mundo):
    almacen, canales, bot, d = mundo
    crear_cuenta(almacen, id_externo=A)
    crear_cuenta(almacen, id_externo=B)
    for i in range(5):
        encolar(almacen, A, comentario=f"a{i}")
    encolar(almacen, B, comentario="b0")
    assert d.pasar() == 2
    assert len(canales.de("instagram").enviados) == 2


def test_el_boton_va_antes_que_las_reglas(mundo):
    almacen, canales, bot, d = mundo
    crear_cuenta(almacen)
    encolar(almacen, comentario="c-regla", prioridad=100)
    boton = encolar(almacen, persona="u9", prioridad=envios.PRIORIDAD_BOTON)
    d.pasar()
    assert canales.de("instagram").enviados[0].contexto.envio_id == str(boton)


def test_cuenta_pausada_no_envia_y_al_reanudar_si(mundo):
    almacen, canales, bot, d = mundo
    crear_cuenta(almacen, estado="PAUSADA")
    e = encolar(almacen)
    assert d.pasar() == 0 and fila(almacen, e)["estado"] == "PENDIENTE"
    sql(almacen, "UPDATE portero_cuenta SET estado='ACTIVA'")
    assert d.pasar() == 1


def test_sin_credencial_utilizable_rechaza_y_pide_reconexion(mundo):
    almacen, canales, bot, d = mundo
    crear_cuenta(almacen, token=None)
    e = encolar(almacen)
    d.pasar()
    assert fila(almacen, e)["estado"] == "RECHAZADO" and canales.de("instagram").enviados == []
    assert sql(almacen, "SELECT estado FROM portero_cuenta")[0]["estado"] == "REQUIERE_RECONEXION"


def test_si_el_bot_esta_caido_el_acuse_se_reintenta_despues(mundo):
    almacen, canales, bot, d = mundo
    crear_cuenta(almacen)
    bot.disponible = False
    e = encolar(almacen)
    d.pasar()
    assert fila(almacen, e)["estado"] == "ENTREGADO" and "acuse" not in fila(almacen, e)["resultado"]
    d.pasar()
    assert bot.acuses == []
    bot.disponible = True
    d.pasar()
    assert [a[0] for a in bot.acuses] == [str(e)] and fila(almacen, e)["resultado"]["acuse"] == "OK"
    d.pasar()
    assert len(bot.acuses) == 1  # un solo acuse


def test_lease_vencido_queda_incierto_y_no_se_reenvia(mundo):
    almacen, canales, bot, d = mundo
    crear_cuenta(almacen)
    e = encolar(almacen)
    sql(
        almacen,
        "UPDATE portero_envio SET estado='DESPACHANDO', intentos=1, lease_until=now()-interval '1 minute'",
    )
    d.pasar()
    assert fila(almacen, e)["estado"] == "INCIERTO" and canales.de("instagram").enviados == []
    assert bot.acuses[0][1] == "INCIERTO"


def test_respuesta_publica_no_acusa_al_bot(mundo):
    almacen, canales, bot, d = mundo
    crear_cuenta(almacen)
    e = uuid4()
    with almacen.conexion() as conn:
        envios.encolar(
            conn,
            envio_id=e,
            red="instagram",
            cuenta_externa=A,
            comentario_id="c1",
            contenido={"texto": "¡Gracias! Te escribimos por mensaje directo."},
            publica=True,
            origen="portero",
        )
    d.pasar()
    assert fila(almacen, e)["clase"] == "PUBLICA" and fila(almacen, e)["estado"] == "ENTREGADO"
    assert canales.de("instagram").respuestas_publicas[0][1] == "c1" and bot.acuses == []
    assert sql(almacen, "SELECT tope FROM portero_cupo")[0]["tope"] == 300


def test_actualiza_la_pierna_de_la_interaccion(mundo):
    almacen, canales, bot, d = mundo
    cuenta = crear_cuenta(almacen)
    e = uuid4()
    from renaser_conversacion.dominio.modelos import nuevo_id

    sql(
        almacen,
        """INSERT INTO portero_interaccion(id, cuenta_id, persona_externa, tipo, id_externo, resultado,
        pierna_privada, envio_bot_id) VALUES (%s,%s,'p1','COMENTARIO','c1','COINCIDIO','PENDIENTE',%s)""",
        (nuevo_id(), cuenta, e),
    )
    with almacen.conexion() as conn:
        envios.encolar(
            conn,
            envio_id=e,
            red="instagram",
            cuenta_externa=A,
            comentario_id="c1",
            contenido={"texto": "Hola"},
        )
    d.pasar()
    assert sql(almacen, "SELECT pierna_privada FROM portero_interaccion")[0]["pierna_privada"] == "ENVIADA"


# --- API interna ---
def cliente(almacen):
    app, canales = app_portero(almacen)
    return TestClient(app)


def peticion(envio_id=None, **kw):
    return {
        "envio_id": str(envio_id or uuid4()),
        "cuenta_externa": A,
        "comentario_id": "c1",
        "contenido": {"texto": "Hola", "botones": [{"titulo": "Recibir", "url": "https://wa.me/51"}]},
        "ventana": "PRIVADA_7D",
    } | kw


def test_interno_exige_credencial_de_servicio(almacen):
    crear_cuenta(almacen)
    c = cliente(almacen)
    assert c.post("/interno/v1/envios", json=peticion()).status_code == 401
    assert (
        c.post("/interno/v1/envios", json=peticion(), headers={"Authorization": "Bearer mala"}).status_code
        == 401
    )
    assert c.get("/interno/v1/salud").status_code == 401


def test_interno_recibe_idempotente_y_responde_202(almacen):
    crear_cuenta(almacen)
    c, h = cliente(almacen), {"Authorization": f"Bearer {SERVICIO}"}
    p = peticion()
    r1 = c.post("/interno/v1/envios", json=p, headers=h)
    r2 = c.post("/interno/v1/envios", json=p, headers=h)
    assert (r1.status_code, r2.status_code) == (202, 202)
    assert r1.json()["duplicado"] is False and r2.json()["duplicado"] is True
    assert sql(almacen, "SELECT count(*) AS n FROM portero_envio")[0]["n"] == 1
    f = sql(almacen, "SELECT * FROM portero_envio")[0]
    assert f["clase"] == "PRIVADA" and f["cuerpo"]["origen"] == "bot"


def test_interno_valida(almacen):
    crear_cuenta(almacen)
    c, h = cliente(almacen), {"Authorization": f"Bearer {SERVICIO}"}
    assert c.post("/interno/v1/envios", json=peticion(cuenta_externa="999"), headers=h).status_code == 404
    sin_destino = peticion(comentario_id=None)
    assert c.post("/interno/v1/envios", json=sin_destino, headers=h).status_code == 422
    vacio = peticion(contenido={"texto": ""})
    assert c.post("/interno/v1/envios", json=vacio, headers=h).status_code == 422
    cuatro = peticion(contenido={"texto": "x", "botones": [{"titulo": "a", "url": "https://x.pe"}] * 4})
    assert c.post("/interno/v1/envios", json=cuatro, headers=h).status_code == 422
    assert c.post("/interno/v1/envios", json=peticion(extra=1), headers=h).status_code == 422


def test_interno_ambiguo_pide_la_red(almacen):
    crear_cuenta(almacen, "instagram", "555")
    crear_cuenta(almacen, "messenger", "555")
    c, h = cliente(almacen), {"Authorization": f"Bearer {SERVICIO}"}
    assert c.post("/interno/v1/envios", json=peticion(cuenta_externa="555"), headers=h).status_code == 422
    assert (
        c.post(
            "/interno/v1/envios", json=peticion(cuenta_externa="555", red="messenger"), headers=h
        ).status_code
        == 202
    )


def test_de_punta_a_punta_interno_a_acuse(almacen):
    crear_cuenta(almacen)
    bot = BotFalso()
    app, canales = app_portero(almacen, canales=RegistroCanales.falsos(), bot=bot)
    c, h = TestClient(app), {"Authorization": f"Bearer {SERVICIO}"}
    p = peticion()
    assert c.post("/interno/v1/envios", json=p, headers=h).status_code == 202
    Despachador(almacen, canales, bot, ajustes()).pasar()
    assert bot.acuses[0][:2] == (p["envio_id"], "ENTREGADO")
    botones = canales.de("instagram").enviados[0].contenido.botones
    assert botones[0].titulo == "Recibir" and botones[0].url == "https://wa.me/51"
