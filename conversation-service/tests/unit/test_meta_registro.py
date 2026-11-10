"""Alta y revisión de números en Meta (spec 025, R8) contra un Graph simulado."""

import httpx
import pytest

from renaser_conversacion.infraestructura.meta_registro import (
    ErrorMeta,
    RegistroMeta,
    RegistroMetaFake,
    registro_configurado,
)
from renaser_conversacion.settings import Settings

TOKEN = "EAAB-token-del-negocio"
APP = "1455496459751864"
CUENTA = {"cuenta_externa": "555", "waba_id": "777", "ultimo_aviso": None}


def registro(manejador):
    cliente = httpx.Client(transport=httpx.MockTransport(manejador))
    return RegistroMeta(APP, "secreto-de-la-app", "v21.0", cliente)


def test_cambia_el_code_por_el_token_con_el_secreto_de_la_app():
    vistas = []

    def graph(req):
        vistas.append(req)
        return httpx.Response(200, json={"access_token": TOKEN})

    assert registro(graph).cambiar_code("codigo-largo-1") == TOKEN
    assert vistas[0].url.path == "/v21.0/oauth/access_token"
    assert dict(vistas[0].url.params) == {
        "client_id": APP,
        "client_secret": "secreto-de-la-app",
        "code": "codigo-largo-1",
    }


def test_code_rechazado_es_code_invalido_y_meta_caida_es_no_disponible():
    rechazo = httpx.Response(400, json={"error": {"message": "Invalid verification code"}})
    with pytest.raises(ErrorMeta) as exc:
        registro(lambda r: rechazo).cambiar_code("x" * 9)
    assert exc.value.codigo == "code_invalido"
    with pytest.raises(ErrorMeta) as exc:
        registro(lambda r: httpx.Response(503)).cambiar_code("x" * 9)
    assert exc.value.codigo == "meta_no_disponible"

    def cae(req):
        raise httpx.ConnectError("sin red")

    with pytest.raises(ErrorMeta) as exc:
        registro(cae).cambiar_code("x" * 9)
    assert exc.value.codigo == "meta_no_disponible"


def test_lista_numeros_pidiendo_coexistencia_y_suscribe_sin_registrar():
    vistas = []

    def graph(req):
        vistas.append((req.method, req.url.path, dict(req.url.params), req.headers.get("authorization")))
        if req.url.path.endswith("/phone_numbers"):
            return httpx.Response(200, json={"data": [{"id": "555", "is_on_biz_app": True}]})
        return httpx.Response(200, json={"success": True})

    r = registro(graph)
    assert r.numeros_de_la_waba("777", TOKEN)[0]["id"] == "555"
    r.suscribir_app("777", TOKEN)
    assert vistas[0][1] == "/v21.0/777/phone_numbers" and "is_on_biz_app" in vistas[0][2]["fields"]
    assert "platform_type" in vistas[0][2]["fields"]
    assert vistas[1][:2] == ("POST", "/v21.0/777/subscribed_apps")
    assert all(v[3] == f"Bearer {TOKEN}" for v in vistas)
    assert not any("register" in v[1] for v in vistas)


def test_el_token_no_aparece_en_el_motivo_de_un_rechazo():
    rechazo = httpx.Response(400, json={"error": {"message": f"Token {TOKEN} inválido"}})
    with pytest.raises(ErrorMeta) as exc:
        registro(lambda r: rechazo).numeros_de_la_waba("777", TOKEN)
    assert TOKEN not in exc.value.motivo


def test_comprobar_todo_en_verde_y_en_rojo():
    def graph(req):
        if req.url.path.endswith("/subscribed_apps"):
            return httpx.Response(200, json={"data": [{"whatsapp_business_api_data": {"id": APP}}]})
        return httpx.Response(
            200,
            json={"status": "CONNECTED", "is_on_biz_app": True, "quality_rating": "GREEN"},
        )

    puntos = {p["clave"]: p for p in registro(graph).comprobar(CUENTA, TOKEN, {"TRAMITE", "CAMPANA"})}
    assert list(puntos) == [
        "token",
        "app_suscrita",
        "conectado",
        "coexistencia",
        "calidad",
        "plantillas",
        "ultimo_aviso",
    ]
    assert all(puntos[c]["ok"] for c in puntos if c != "ultimo_aviso")
    assert not puntos["ultimo_aviso"]["ok"]

    def desconectado(req):
        if req.url.path.endswith("/subscribed_apps"):
            return httpx.Response(200, json={"data": []})
        return httpx.Response(
            200, json={"status": "DISCONNECTED", "is_on_biz_app": False, "quality_rating": "RED"}
        )

    rojos = {p["clave"] for p in registro(desconectado).comprobar(CUENTA, TOKEN, set()) if not p["ok"]}
    assert rojos == {"app_suscrita", "conectado", "coexistencia", "calidad", "plantillas", "ultimo_aviso"}


def test_comprobar_con_meta_caida_no_lanza_y_deja_en_rojo():
    puntos = registro(lambda r: httpx.Response(500)).comprobar(CUENTA, TOKEN, set())
    assert {p["clave"]: p["ok"] for p in puntos}["token"] is False
    assert all(TOKEN not in p["detalle"] for p in puntos)


def test_sin_modo_meta_el_registro_es_el_de_ensayo():
    assert isinstance(registro_configurado(Settings(_env_file=None)), RegistroMetaFake)


def test_plantillas_se_crean_y_se_leen_en_la_waba_y_con_el_token_de_esa_cuenta():
    vistas = []

    def graph(req):
        vistas.append(req)
        if req.method == "POST":
            return httpx.Response(200, json={"id": "999", "status": "PENDING"})
        return httpx.Response(200, json={"data": [{"id": "1", "name": "interes_evento"}, {"id": "2"}]})

    r = registro(graph)
    plantilla = {"name": "interes_evento", "language": "es", "category": "UTILITY", "components": []}
    assert r.crear_plantilla("777", TOKEN, plantilla) == {"id": "999", "status": "PENDING"}
    assert [p["name"] for p in r.plantillas_de_la_waba("777", TOKEN)] == ["interes_evento"]
    # Las dos llamadas fueron a la WABA pedida y con el token de esa cuenta, y el token solo en la cabecera.
    assert [v.url.path for v in vistas] == ["/v21.0/777/message_templates"] * 2
    assert all(v.headers["Authorization"] == f"Bearer {TOKEN}" for v in vistas)
    assert all(TOKEN not in str(v.url) for v in vistas)
    assert b"interes_evento" in vistas[0].content


def test_plantilla_rechazada_por_meta_no_lleva_el_token():
    malo = httpx.Response(400, json={"error": {"message": f"Invalid parameter {TOKEN}"}})
    with pytest.raises(ErrorMeta) as exc:
        registro(lambda req: malo).crear_plantilla("777", TOKEN, {"name": "x"})
    assert exc.value.codigo == "meta_rechazo" and TOKEN not in exc.value.motivo
