"""T020: webhooks del portero. Guardar antes de procesar, firma, deduplicación y 500 si no quedó guardado."""

import json
from concurrent.futures import ThreadPoolExecutor

from fastapi.testclient import TestClient
from portero_util import SECRETO, SECRETO_FB, VERIFICACION, app_portero, crear_cuenta, firmado

CUENTA = "17841400000000001"


def cuenta_y_cliente(almacen, **kw):
    crear_cuenta(almacen, "instagram", CUENTA)
    app, canales = app_portero(almacen, **kw)
    return TestClient(app), canales.de("instagram")


def comentario(cid="c1", texto="CATALOGO", persona="900"):
    return {
        "object": "instagram",
        "entry": [
            {
                "id": CUENTA,
                "time": 1760000000,
                "changes": [
                    {
                        "field": "comments",
                        "value": {
                            "from": {"id": persona, "username": "persona"},
                            "media": {"id": "m1"},
                            "id": cid,
                            "text": texto,
                        },
                    }
                ],
            }
        ],
    }


def post(cliente, canal_firma, carga, **cab):
    cuerpo = json.dumps(carga).encode()
    cabeceras = firmado(cuerpo) | cab
    return cliente.post("/webhooks/instagram", content=cuerpo, headers=cabeceras)


def eventos(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM portero_evento").fetchall()


def test_verificacion_get(almacen):
    c, _ = cuenta_y_cliente(almacen)
    ok = c.get(
        "/webhooks/instagram",
        params={"hub.mode": "subscribe", "hub.verify_token": VERIFICACION, "hub.challenge": "abc"},
    )
    assert ok.status_code == 200 and ok.text == "abc"
    for params in (
        {"hub.mode": "subscribe", "hub.verify_token": "otro", "hub.challenge": "x"},
        {"hub.mode": "unsubscribe", "hub.verify_token": VERIFICACION, "hub.challenge": "x"},
        {"hub.mode": "subscribe", "hub.challenge": "x"},
    ):
        assert c.get("/webhooks/instagram", params=params).status_code == 403
    assert c.get("/webhooks/tiktok", params={"hub.mode": "subscribe"}).status_code == 404


def test_evento_firmado_se_guarda_y_responde_200(almacen):
    c, canal = cuenta_y_cliente(almacen)
    r = post(c, canal, comentario())
    assert r.status_code == 200 and r.json()["nuevos"] == 1
    (e,) = eventos(almacen)
    assert e["tipo"] == "COMENTARIO" and e["estado"] == "PENDIENTE"
    assert e["id_externo"] == f"instagram:{CUENTA}:c1"
    assert e["payload"]["texto"] == "CATALOGO" and e["payload"]["comentario_id"] == "c1"
    with almacen.conexion() as conn:
        assert conn.execute("SELECT ultimo_evento_en FROM portero_cuenta").fetchone()["ultimo_evento_en"]


def test_mismo_evento_diez_veces_es_un_efecto(almacen):
    c, canal = cuenta_y_cliente(almacen)
    respuestas = [post(c, canal, comentario()) for _ in range(10)]
    assert all(r.status_code == 200 for r in respuestas)
    assert sum(r.json()["nuevos"] for r in respuestas) == 1
    assert len(eventos(almacen)) == 1


def test_mismo_evento_en_paralelo_es_un_efecto(almacen):
    c, canal = cuenta_y_cliente(almacen)
    with ThreadPoolExecutor(8) as pool:
        rs = list(pool.map(lambda _: post(c, canal, comentario("c2")), range(16)))
    assert all(r.status_code == 200 for r in rs)
    assert len(eventos(almacen)) == 1


def test_firma_invalida_o_ausente_da_401_y_no_guarda_ni_copia_el_cuerpo(almacen, caplog):
    c, canal = cuenta_y_cliente(almacen)
    cuerpo = json.dumps(comentario(texto="DATO-PERSONAL-SECRETO")).encode()
    with caplog.at_level("WARNING"):
        mala = c.post("/webhooks/instagram", content=cuerpo, headers=firmado(cuerpo, "otro-secreto"))
        sin = c.post("/webhooks/instagram", content=cuerpo)
        alterada = c.post("/webhooks/instagram", content=cuerpo + b" ", headers=firmado(cuerpo))
    assert (mala.status_code, sin.status_code, alterada.status_code) == (401, 401, 401)
    assert eventos(almacen) == []
    log = " ".join(r.getMessage() for r in caplog.records)
    assert "DATO-PERSONAL-SECRETO" not in log and "firma inválida" in log
    assert c.app.state.contadores["firma_invalida"] == 3


def test_cuenta_no_registrada_se_descarta_y_se_cuenta(almacen):
    c, canal = cuenta_y_cliente(almacen)
    carga = comentario()
    carga["entry"][0]["id"] = "999"
    r = post(c, canal, carga)
    assert r.status_code == 200 and r.json()["nuevos"] == 0
    assert eventos(almacen) == []
    assert c.app.state.contadores["ignorado_cuenta_no_registrada"] == 1


def test_eco_y_propio_no_se_guardan(almacen):
    c, canal = cuenta_y_cliente(almacen)
    carga = {
        "object": "instagram",
        "entry": [
            {
                "id": CUENTA,
                "messaging": [
                    {"sender": {"id": CUENTA}, "message": {"mid": "e1", "text": "CATALOGO", "is_echo": True}},
                    {"sender": {"id": "900"}, "message": {"mid": "m1", "text": "hola"}},
                ],
            }
        ],
    }
    r = post(c, canal, carga)
    assert r.json()["nuevos"] == 1 and len(eventos(almacen)) == 1


def test_json_invalido_con_firma_buena_es_400(almacen):
    c, canal = cuenta_y_cliente(almacen)
    cuerpo = b"{no es json"
    r = c.post("/webhooks/instagram", content=cuerpo, headers=firmado(cuerpo))
    assert r.status_code == 400


def test_cuerpo_enorme_es_413(almacen):
    c, canal = cuenta_y_cliente(almacen)
    cuerpo = b"x" * (1024 * 1024 + 1)
    assert c.post("/webhooks/instagram", content=cuerpo, headers=firmado(cuerpo)).status_code == 413


def test_cuerpo_enorme_sin_content_length_tambien_es_413(almacen):
    """Un envío por trozos (sin Content-Length) se corta al pasar el tope, no se lee entero."""
    c, canal = cuenta_y_cliente(almacen)

    def trozos():
        for _ in range(3):
            yield b"x" * (512 * 1024)

    r = c.post("/webhooks/instagram", content=trozos(), headers=firmado(b"x" * (3 * 512 * 1024)))
    assert r.status_code == 413


def test_si_no_queda_guardado_responde_500_para_que_meta_reintente(almacen, monkeypatch):
    c, canal = cuenta_y_cliente(almacen)
    from renaser_conversacion.portero import webhooks

    def romper(*a, **k):
        raise RuntimeError("base caída")

    monkeypatch.setattr(webhooks.datos, "guardar_evento", romper)
    r = post(c, canal, comentario("c9"))
    assert r.status_code == 500
    assert eventos(almacen) == []
    monkeypatch.undo()
    # Meta reintenta y esta vez queda guardado
    assert post(c, canal, comentario("c9")).json()["nuevos"] == 1


def test_messenger_comentario_de_pagina(almacen):
    crear_cuenta(almacen, "messenger", "104000000000001")
    app, _ = app_portero(almacen)
    c = TestClient(app)
    carga = {
        "object": "page",
        "entry": [
            {
                "id": "104000000000001",
                "time": 1760000000,
                "changes": [
                    {
                        "field": "feed",
                        "value": {
                            "item": "comment",
                            "verb": "add",
                            "comment_id": "104_c1",
                            "post_id": "104_p1",
                            "from": {"id": "900", "name": "Nombre Real"},
                            "message": "CATALOGO",
                        },
                    }
                ],
            }
        ],
    }
    cuerpo = json.dumps(carga).encode()
    r = c.post("/webhooks/messenger", content=cuerpo, headers=firmado(cuerpo, SECRETO_FB))
    assert r.json()["nuevos"] == 1
    (e,) = eventos(almacen)
    assert "Nombre Real" not in json.dumps(e["payload"])


def test_el_webhook_no_toca_la_cola_ni_depende_de_el(almacen):
    """Si el bot está caído el portero igual guarda: nada del webhook llama al bot."""
    c, canal = cuenta_y_cliente(almacen)
    assert post(c, canal, comentario("c10")).status_code == 200
    assert c.get("/salud").json() == {"ok": True}


def test_cada_red_firma_con_su_propio_secreto(almacen):
    """Instagram firmado con el secreto de Facebook (y al revés) es 401: ningún secreto vale para las dos."""
    crear_cuenta(almacen, "instagram", CUENTA)
    crear_cuenta(almacen, "messenger", "104000000000001")
    c = TestClient(app_portero(almacen)[0])
    cuerpo = json.dumps({"object": "instagram", "entry": []}).encode()
    assert (
        c.post("/webhooks/instagram", content=cuerpo, headers=firmado(cuerpo, SECRETO_FB)).status_code == 401
    )
    assert c.post("/webhooks/instagram", content=cuerpo, headers=firmado(cuerpo, SECRETO)).status_code == 200
    cuerpo = json.dumps({"object": "page", "entry": []}).encode()
    assert c.post("/webhooks/messenger", content=cuerpo, headers=firmado(cuerpo, SECRETO)).status_code == 401
    assert (
        c.post("/webhooks/messenger", content=cuerpo, headers=firmado(cuerpo, SECRETO_FB)).status_code == 200
    )
