import pytest
from fastapi.testclient import TestClient

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.modelos import ErrorDominio
from renaser_conversacion.infraestructura.autenticacion import Autenticacion


@pytest.fixture
def operador(almacen, cuenta):
    auth = Autenticacion(almacen)
    return auth.alta_operador("renaser-demo", "rosa", "clave-ficticia-1234", ["chat:read"], [cuenta["id"]])


def test_login_csrf_logout_y_revocacion(almacen, cuenta, operador):
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        response = client.post("/v1/sesion", json={"login": "rosa", "password": "clave-ficticia-1234"})
        assert response.status_code == 200
        assert (
            "HttpOnly" in response.headers["set-cookie"]
            and "SameSite=strict" in response.headers["set-cookie"]
        )
        csrf = response.json()["csrf_token"]
        auth = Autenticacion(almacen)
        token = client.cookies["renaser_session"]
        assert auth.sesion(token)["login"] == "rosa"
        assert client.delete("/v1/sesion").status_code == 403
        assert client.delete("/v1/sesion", headers={"X-CSRF-Token": csrf}).status_code == 204
        with pytest.raises(ErrorDominio):
            auth.sesion(token)
    with almacen.conexion() as conn:
        row = conn.execute("SELECT password_hash FROM operador").fetchone()
        assert row["password_hash"].startswith("$argon2id$")
        assert conn.execute("SELECT token_hash,csrf_hash FROM sesion").fetchone()["token_hash"] != token


def test_limite_login_es_durable(almacen, cuenta, operador):
    auth = Autenticacion(almacen)
    for _ in range(5):
        with pytest.raises(ErrorDominio) as error:
            auth.login("rosa", "incorrecta", "127.0.0.1")
        assert error.value.status == 401
    with pytest.raises(ErrorDominio) as error:
        auth.login("rosa", "clave-ficticia-1234", "127.0.0.1")
    assert error.value.status == 429


def test_cambio_roles_invalida_sesion_previa(almacen, cuenta, operador):
    auth = Autenticacion(almacen)
    result = auth.login("rosa", "clave-ficticia-1234", "127.0.0.1")
    auth.roles(operador["id"], ["chat:read", "chat:assign"], [cuenta["id"]])
    with pytest.raises(ErrorDominio):
        auth.sesion(result["token"])
    nueva = auth.login("rosa", "clave-ficticia-1234", "127.0.0.1")
    assert "chat:assign" in auth.sesion(nueva["token"])["scopes"]


def test_scopes_cuenta_y_revocacion_servicio(almacen, cuenta):
    auth = Autenticacion(almacen)
    token = auth.alta_servicio("renaser-demo", ["channel:read"], [cuenta["id"]])
    principal = auth.servicio(token)
    auth.exigir(principal, "channel:read", cuenta["id"], "renaser-demo")
    with pytest.raises(ErrorDominio):
        auth.exigir(principal, "channel:send", cuenta["id"], "renaser-demo")
    with pytest.raises(ErrorDominio):
        auth.exigir(principal, "channel:read", cuenta["id"], "otro")
    auth.revocar_servicio(token)
    with pytest.raises(ErrorDominio):
        auth.servicio(token)
