"""La Bandeja ve las conversaciones de las redes (spec 014): por canal y con usuario."""

import pytest
from conftest import entrada
from fastapi.testclient import TestClient
from pydantic import SecretStr
from redes_util import INTERLOCUTOR, cabeceras, cuenta_instagram, mensaje, token_servicio

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.infraestructura.autenticacion import Autenticacion, huella
from renaser_conversacion.infraestructura.consola import aprovisionar


@pytest.fixture
def ig(almacen):
    return cuenta_instagram(almacen)


@pytest.fixture
def operador(almacen, cuenta, ig):
    # La consola ve la cuenta de WhatsApp primero y las de las redes después.
    return Autenticacion(almacen).alta_operador(
        cuenta["ambito"],
        "rosa-bandeja",
        "solo-pruebas-12345678",
        ["chat:read", "chat:assign", "chat:send"],
        [cuenta["id"], ig["id"]],
    )


@pytest.fixture
def cliente(almacen, operador, ig):
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        r = client.post("/v1/sesion", json={"login": "rosa-bandeja", "password": "solo-pruebas-12345678"})
        assert r.status_code == 200
        client.headers["X-CSRF-Token"] = r.json()["csrf_token"]
        e = mensaje("instagram:17841400000001:m1", "hola")
        assert (
            client.post(
                "/v1/redes/eventos", json=e, headers=cabeceras(token_servicio(almacen, ig), e["evento_id"])
            ).status_code
            == 200
        )
        almacen.ingresar([entrada("w1", "hola", remitente="51999999001")])
        yield client


def interlocutores(r):
    assert r.status_code == 200, r.text
    return sorted(i["interlocutor"] for i in r.json()["items"])


def test_sin_canal_solo_la_cuenta_pedida_como_siempre(cliente, cuenta):
    r = cliente.get("/v1/conversaciones", params={"account_id": str(cuenta["id"])})
    assert interlocutores(r) == ["51999999001"]
    assert all(i["canal"] is None for i in r.json()["items"])


def test_canal_todos_incluye_las_redes_con_su_usuario_y_canal(cliente, cuenta):
    r = cliente.get("/v1/conversaciones", params={"account_id": str(cuenta["id"]), "canal": "todos"})
    assert interlocutores(r) == sorted([INTERLOCUTOR, "51999999001"])
    por = {i["interlocutor"]: i for i in r.json()["items"]}
    assert por[INTERLOCUTOR]["canal"] == "instagram" and por[INTERLOCUTOR]["usuario"] == "rosa_ig"
    assert por["51999999001"]["canal"] == "whatsapp"


def test_el_filtro_por_red_se_hace_en_el_servidor(cliente, cuenta):
    solo_ig = cliente.get(
        "/v1/conversaciones", params={"account_id": str(cuenta["id"]), "canal": "instagram"}
    )
    assert interlocutores(solo_ig) == [INTERLOCUTOR]
    solo_wa = cliente.get("/v1/conversaciones", params={"account_id": str(cuenta["id"]), "canal": "whatsapp"})
    assert interlocutores(solo_wa) == ["51999999001"]
    assert (
        cliente.get(
            "/v1/conversaciones", params={"account_id": str(cuenta["id"]), "canal": "otro"}
        ).status_code
        == 422
    )


def test_buscar_por_usuario_de_la_red(cliente, cuenta):
    r = cliente.get(
        "/v1/conversaciones", params={"account_id": str(cuenta["id"]), "canal": "todos", "search": "rosa_ig"}
    )
    assert interlocutores(r) == [INTERLOCUTOR]


def test_la_consola_del_crm_recibe_sola_las_cuentas_de_redes(almacen, cuenta, ig):
    token = Autenticacion(almacen).alta_servicio("renaser-demo", ["channel:send"], [cuenta["id"]])
    ajustes = almacen.settings.model_copy(
        update={"crm_cuentas": frozenset({cuenta["id"]}), "consola_token": SecretStr(token)}
    )
    r = aprovisionar(almacen, ajustes)
    assert r["cuentas"][0] == cuenta["id"] and ig["id"] in r["cuentas"]  # WhatsApp primero
    with almacen.conexion() as conn:
        cred = conn.execute(
            "SELECT cuentas FROM credencial_servicio WHERE token_hash=%s", (huella(token),)
        ).fetchone()
        op = conn.execute("SELECT cuentas FROM operador WHERE login='consola'").fetchone()
    assert cred["cuentas"][0] == cuenta["id"] and ig["id"] in cred["cuentas"] and ig["id"] in op["cuentas"]
