"""Fase 3 de F1: panel de salud por cuenta, verificación de token, renovación y sondeo de reserva."""

from datetime import UTC, datetime, timedelta

import httpx
from fastapi.testclient import TestClient
from portero_util import CLAVE, SERVICIO, ajustes, app_portero, crear_cuenta, crear_regla

from renaser_conversacion.portero import cifrado, datos
from renaser_conversacion.portero.canales.instagram import MetaInstagram
from renaser_conversacion.portero.canales.puerto import TipoEvento
from renaser_conversacion.portero.canales.registro import RegistroCanales
from renaser_conversacion.portero.workers.latido import Latidos
from renaser_conversacion.portero.workers.renovacion import Renovador
from renaser_conversacion.portero.workers.salud import Verificador
from renaser_conversacion.portero.workers.sondeo import Sondeo

IG = "17841400000000001"
PAGINA = "104000000000001"


def sql(almacen, texto, params=()):
    with almacen.conexion() as conn:
        cur = conn.execute(texto, params)
        return cur.fetchall() if cur.description else []


def registro_con(handler):
    cliente = httpx.Client(transport=httpx.MockTransport(handler))
    return RegistroCanales(
        {"instagram": MetaInstagram(cliente=cliente), "tiktok": RegistroCanales.falsos().de("tiktok")}
    )


def meta_ok(req: httpx.Request):
    if req.url.path.endswith("/subscribed_apps"):
        return httpx.Response(200, json={"data": [{"id": "app"}]})
    return httpx.Response(200, json={"user_id": IG, "username": "renaser_pe"})


# --- panel ---
def test_panel_de_salud_por_cuenta(almacen):
    cuenta = crear_cuenta(almacen, vence_en=datetime.now(UTC) + timedelta(days=5))
    crear_cuenta(almacen, "messenger", PAGINA, estado="PAUSADA")
    latidos = Latidos()
    latidos.late("envios")
    app, _ = app_portero(almacen, latidos=latidos)
    c, h = TestClient(app), {"Authorization": f"Bearer {SERVICIO}"}
    sql(
        almacen, "UPDATE portero_cuenta SET ultimo_error='boom', ultimo_error_en=now() WHERE id=%s", (cuenta,)
    )
    r = c.get("/interno/v1/salud", headers=h).json()
    ig = next(x for x in r["cuentas"] if x["red"] == "instagram")
    assert ig["token_por_vencer"] is True and 4 < ig["token_dias"] < 5.1
    assert ig["webhook_suscrito"] is True and ig["ultimo_error"] == "boom" and ig["activa"] is True
    assert ig["cola"] == 0 and ig["cupo_usado"] == {} and ig["latido_en"]
    assert "credencial" not in str(r) and "token-de-prueba" not in str(r)
    assert r["latidos"]["envios"]["ok"] is True
    # la forma que lee el CRM: por source_id de la cuenta
    uno = c.get(f"/interno/v1/cuentas/cuenta:instagram:{IG}/salud", headers=h)
    assert uno.status_code == 200 and uno.json()["id_externo"] == IG
    assert c.get(f"/interno/v1/cuentas/instagram/{IG}/salud", headers=h).status_code == 200
    assert c.get("/interno/v1/cuentas/cuenta:instagram:999/salud", headers=h).status_code == 404


def test_panel_cuenta_cola_y_cupo_en_uso(almacen):
    from uuid import uuid4

    from renaser_conversacion.portero.workers import cupos, envios

    cuenta = crear_cuenta(almacen)
    for i in range(3):
        with almacen.conexion() as conn:
            envios.encolar(
                conn,
                envio_id=uuid4(),
                red="instagram",
                cuenta_externa=IG,
                comentario_id=f"c{i}",
                contenido={"texto": "x"},
            )
    with almacen.conexion() as conn:
        cupos.reservar(conn, cuenta, "PRIVADA", {})
        s = __import__("renaser_conversacion.portero.workers.salud", fromlist=["x"]).instantanea_cuenta(
            conn, datos.cuenta_por_id(conn, cuenta)
        )
    assert s["cola"] == 3 and s["cupo_usado"] == {"privada_h": 1} and s["cupo"]["PRIVADA"]["tope"] == 600


# --- verificación del token y del webhook ---
def test_verificador_ok_actualiza_webhook(almacen):
    crear_cuenta(almacen, webhook=False)
    v = Verificador(almacen, registro_con(meta_ok), ajustes(), Latidos())
    assert v.pasar() == 1
    f = sql(almacen, "SELECT * FROM portero_cuenta")[0]
    assert f["webhook_suscrito"] is True and f["estado"] == "ACTIVA" and f["ultimo_error"] is None


def test_verificador_token_revocado_pide_reconexion(almacen):
    crear_cuenta(almacen)
    v = Verificador(
        almacen,
        registro_con(lambda r: httpx.Response(400, json={"error": {"code": 190}})),
        ajustes(),
        Latidos(),
    )
    v.pasar()
    f = sql(almacen, "SELECT * FROM portero_cuenta")[0]
    assert f["estado"] == "REQUIERE_RECONEXION" and "reconectar" in f["ultimo_error"]


def test_verificador_token_vencido_o_sin_credencial_no_llama_a_meta(almacen):
    crear_cuenta(almacen, vence_en=datetime.now(UTC) - timedelta(days=1))
    crear_cuenta(almacen, "instagram", "555", token=None)
    llamadas = []
    v = Verificador(
        almacen,
        registro_con(lambda r: llamadas.append(r) or httpx.Response(200, json={})),
        ajustes(),
        Latidos(),
    )
    v.pasar()
    assert llamadas == []
    assert {f["estado"] for f in sql(almacen, "SELECT estado FROM portero_cuenta")} == {"REQUIERE_RECONEXION"}


def test_verificador_con_meta_caido_no_cambia_el_estado_de_la_cuenta(almacen):
    crear_cuenta(almacen)

    def roto(req):
        raise httpx.ConnectError("x")

    Verificador(almacen, registro_con(roto), ajustes(), Latidos()).pasar()
    f = sql(almacen, "SELECT * FROM portero_cuenta")[0]
    assert f["estado"] == "ACTIVA"  # no se sabe: no se castiga a la cuenta


def test_verificador_ignora_pausadas(almacen):
    crear_cuenta(almacen, estado="PAUSADA")
    assert Verificador(almacen, registro_con(meta_ok), ajustes(), Latidos()).pasar() == 0


# --- renovación ---
def renovacion(handler, *, activa=True, vence=None):
    from renaser_conversacion.portero.ajustes import AjustesPortero

    aj = AjustesPortero(**{**ajustes().model_dump(), "renovar_en_portero": activa})
    return Renovador(almacen_global[0], registro_con(handler), aj, Latidos())


almacen_global: list = []


def test_renovacion_apagada_por_defecto_el_crm_es_el_dueno(almacen):
    crear_cuenta(almacen, vence_en=datetime.now(UTC) + timedelta(days=3))
    almacen_global[:] = [almacen]
    llamadas = []
    r = renovacion(lambda q: llamadas.append(q) or httpx.Response(200, json={}), activa=False)
    assert r.pasar() == 0 and llamadas == []


def test_renovacion_encendida_guarda_el_token_nuevo_cifrado(almacen):
    cuenta = crear_cuenta(almacen, vence_en=datetime.now(UTC) + timedelta(days=3))
    almacen_global[:] = [almacen]
    r = renovacion(lambda q: httpx.Response(200, json={"access_token": "IGAA-nuevo", "expires_in": 5184000}))
    assert r.pasar() == 1
    f = sql(almacen, "SELECT * FROM portero_cuenta WHERE id=%s", (cuenta,))[0]
    assert cifrado.descifrar(CLAVE, bytes(f["credencial_cifrada"])) == "IGAA-nuevo"
    assert f["vence_en"] > datetime.now(UTC) + timedelta(days=59)


def test_renovacion_solo_a_diez_dias_y_con_margen_de_24_horas(almacen):
    crear_cuenta(almacen, id_externo="1", vence_en=datetime.now(UTC) + timedelta(days=30))
    crear_cuenta(almacen, id_externo="2", vence_en=datetime.now(UTC) + timedelta(hours=5))
    almacen_global[:] = [almacen]
    llamadas = []
    r = renovacion(lambda q: llamadas.append(q) or httpx.Response(200, json={}))
    assert r.pasar() == 0 and llamadas == []


def test_renovacion_fallida_deja_el_error_a_la_vista_y_vencida_pide_reconexion(almacen):
    crear_cuenta(almacen, id_externo="1", vence_en=datetime.now(UTC) + timedelta(days=3))
    crear_cuenta(almacen, id_externo="2", vence_en=datetime.now(UTC) - timedelta(hours=1))
    almacen_global[:] = [almacen]
    renovacion(lambda q: httpx.Response(400, json={"error": {"code": 190}})).pasar()
    por = {f["id_externo"]: f for f in sql(almacen, "SELECT * FROM portero_cuenta")}
    assert "No se pudo renovar" in por["1"]["ultimo_error"] and por["1"]["estado"] == "ACTIVA"
    assert por["2"]["estado"] == "REQUIERE_RECONEXION"


# --- sondeo ---
def comentario_meta(cid, texto="catalogo", persona="900", hace=timedelta(hours=1)):
    return {
        "id": cid,
        "text": texto,
        "timestamp": (datetime.now(UTC) - hace).strftime("%Y-%m-%dT%H:%M:%S+0000"),
        "from": {"id": persona, "username": "rosa"},
    }


def sondeo_con(almacen, comentarios, llamadas=None):
    def handler(req: httpx.Request):
        if llamadas is not None:
            llamadas.append(req)
        if req.url.path.endswith("/comments"):
            return httpx.Response(200, json={"data": comentarios})
        if req.url.path.endswith("/media"):
            return httpx.Response(200, json={"data": [{"id": "reel1"}]})
        return httpx.Response(404)

    return Sondeo(almacen, registro_con(handler), ajustes(), Latidos())


def test_sondeo_recoge_lo_que_el_webhook_nunca_entrego_sin_duplicar(almacen):
    cuenta = crear_cuenta(almacen, sondeo=True, webhook=False)
    crear_regla(almacen, cuenta)
    s = sondeo_con(
        almacen,
        [
            comentario_meta("c1"),
            comentario_meta("c2", hace=timedelta(hours=100)),  # más de 72 h: no se mira
            comentario_meta("c3", persona=IG),  # de la propia cuenta
        ],
    )
    assert s.pasar() == 1
    assert s.pasar() == 0  # un segundo barrido no repite
    (e,) = sql(almacen, "SELECT * FROM portero_evento")
    assert (
        e["id_externo"] == f"instagram:{IG}:c1"
        and e["tipo"] == "COMENTARIO"
        and e["payload"]["publicacion"] == "reel1"
    )
    # no cuenta como señal de que el webhook funciona
    assert sql(almacen, "SELECT ultimo_evento_en FROM portero_cuenta")[0]["ultimo_evento_en"] is None


def test_sondeo_y_webhook_del_mismo_comentario_son_un_solo_evento(almacen):
    from test_portero_eventos import comentario  # noqa: PLC0415

    cuenta = crear_cuenta(almacen, sondeo=True, webhook=False)
    crear_regla(almacen, cuenta)
    with almacen.conexion() as conn:
        assert datos.guardar_evento(conn, cuenta, comentario("c1")) is True
    s = sondeo_con(almacen, [comentario_meta("c1")])
    assert s.pasar() == 0
    assert len(sql(almacen, "SELECT * FROM portero_evento")) == 1


def test_sondeo_se_apaga_si_el_webhook_funciona(almacen):
    cuenta = crear_cuenta(almacen, sondeo=True, webhook=True)
    crear_regla(almacen, cuenta)
    sql(almacen, "UPDATE portero_cuenta SET ultimo_evento_en=now()")
    llamadas = []
    s = sondeo_con(almacen, [comentario_meta("c1")], llamadas)
    assert s.pasar() == 0 and llamadas == []
    sql(almacen, "UPDATE portero_cuenta SET ultimo_evento_en=now()-interval '2 hours'")
    assert s.pasar() == 1


def test_sondeo_solo_si_la_cuenta_lo_pide_y_esta_activa(almacen):
    cuenta = crear_cuenta(almacen, sondeo=False, webhook=False)
    crear_regla(almacen, cuenta)
    llamadas = []
    s = sondeo_con(almacen, [comentario_meta("c1")], llamadas)
    assert s.pasar() == 0 and llamadas == []
    sql(almacen, "UPDATE portero_cuenta SET sondeo=true, estado='PAUSADA'")
    assert s.pasar() == 0 and llamadas == []


def test_sondeo_con_alcance_todas_mira_las_publicaciones_recientes(almacen):
    cuenta = crear_cuenta(almacen, sondeo=True, webhook=False)
    crear_regla(almacen, cuenta, alcance="TODAS", publicacion=None)
    llamadas = []
    s = sondeo_con(almacen, [comentario_meta("c1")], llamadas)
    assert s.pasar() == 1
    assert [r.url.path.rsplit("/", 1)[-1] for r in llamadas] == ["media", "comments"]


def test_sondeo_con_meta_caido_no_revienta(almacen):
    cuenta = crear_cuenta(almacen, sondeo=True, webhook=False)
    crear_regla(almacen, cuenta)

    def roto(req):
        raise httpx.ConnectError("x")

    assert Sondeo(almacen, registro_con(roto), ajustes(), Latidos()).pasar() == 0


def test_los_comentarios_del_sondeo_pasan_por_el_mismo_procesador(almacen):
    from renaser_conversacion.portero.workers.bot import BotFalso
    from renaser_conversacion.portero.workers.eventos import Procesador

    cuenta = crear_cuenta(almacen, sondeo=True, webhook=False, canal=True)
    crear_regla(almacen, cuenta)
    sondeo_con(almacen, [comentario_meta("c1")]).pasar()
    bot = BotFalso()
    assert Procesador(almacen, bot, ajustes()).pasar() == 1
    assert bot.eventos[0]["tipo"] == "DISPARO" and TipoEvento.COMENTARIO
