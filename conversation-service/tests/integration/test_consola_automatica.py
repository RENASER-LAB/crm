"""La Consola del equipo se aprovisiona sola (spec 011): operador, permisos, vigencia y auditoría."""

from datetime import timedelta

from fastapi.testclient import TestClient
from pydantic import SecretStr

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.modelos import ahora
from renaser_conversacion.infraestructura.autenticacion import Autenticacion, huella
from renaser_conversacion.infraestructura.consola import (
    SCOPES_CREDENCIAL,
    SCOPES_OPERADOR,
    aprovisionar,
)


def _ajustes(almacen, cuenta, token=""):
    return almacen.settings.model_copy(
        update={"crm_cuentas": frozenset({cuenta["id"]}), "consola_token": SecretStr(token)}
    )


def _auditoria(almacen):
    with almacen.conexion() as conn:
        return [
            r["accion"] for r in conn.execute("SELECT accion FROM auditoria WHERE actor='sistema:consola'")
        ]


def test_con_la_credencial_de_envios_queda_lista_e_idempotente(almacen, cuenta):
    token = Autenticacion(almacen).alta_servicio("renaser-demo", ["channel:send"], [cuenta["id"]])
    ajustes = _ajustes(almacen, cuenta, token)

    primero = aprovisionar(almacen, ajustes)
    assert primero is not None
    with almacen.conexion() as conn:
        op = conn.execute("SELECT * FROM operador WHERE login='consola'").fetchone()
        cred = conn.execute(
            "SELECT * FROM credencial_servicio WHERE token_hash=%s", (huella(token),)
        ).fetchone()
    assert op["id"] == primero["operador_id"] and set(SCOPES_OPERADOR) <= set(op["scopes"])
    assert op["password_hash"].startswith("$argon2id$")
    assert {"channel:send", *SCOPES_CREDENCIAL} <= set(cred["scopes"])
    assert cred["expires_at"] > ahora() + timedelta(days=360)
    auditado = _auditoria(almacen)
    assert sorted(auditado) == ["consola:credencial", "consola:operador_alta"]

    # Reiniciar no duplica ni vuelve a escribir.
    assert aprovisionar(almacen, ajustes) == primero
    assert _auditoria(almacen) == auditado
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM operador WHERE login='consola'").fetchone()["n"] == 1

    # La credencial ya actúa como la consola por /v1.
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        r = client.get("/v1/consola", headers={"Authorization": f"Bearer {token}"})
        assert r.status_code == 200
        assert r.json() == {
            "operador_id": str(primero["operador_id"]),
            "account_id": str(cuenta["id"]),
            "nombre": "Consola del equipo",
        }
        assert client.get("/v1/cuentas", headers={"Authorization": f"Bearer {token}"}).status_code == 200


def test_crea_la_credencial_si_falta_y_la_renueva_antes_de_vencer(almacen, cuenta):
    token = "token-ficticio-de-envios-" + "x" * 20
    ajustes = _ajustes(almacen, cuenta, token)
    assert aprovisionar(almacen, ajustes) is not None
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE credencial_servicio SET expires_at=now()+interval '10 days',revision=revision+1 "
            "WHERE token_hash=%s",
            (huella(token),),
        )
    aprovisionar(almacen, ajustes)
    with almacen.conexion() as conn:
        cred = conn.execute(
            "SELECT * FROM credencial_servicio WHERE token_hash=%s", (huella(token),)
        ).fetchone()
    assert cred["expires_at"] > ahora() + timedelta(days=360)
    assert "channel:send" in cred["scopes"]
    assert _auditoria(almacen).count("consola:credencial") == 2


def test_revocados_no_se_reactivan(almacen, cuenta):
    auth = Autenticacion(almacen)
    token = auth.alta_servicio("renaser-demo", ["channel:send"], [cuenta["id"]])
    auth.revocar_servicio(token)
    assert aprovisionar(almacen, _ajustes(almacen, cuenta, token)) is None
    with almacen.conexion() as conn:
        cred = conn.execute(
            "SELECT * FROM credencial_servicio WHERE token_hash=%s", (huella(token),)
        ).fetchone()
    assert cred["revocada"] and "chat:read" not in cred["scopes"]

    otro = auth.alta_servicio("renaser-demo", ["channel:send"], [cuenta["id"]])
    consola = aprovisionar(almacen, _ajustes(almacen, cuenta, otro))
    auth.revocar_operador(consola["operador_id"])
    assert aprovisionar(almacen, _ajustes(almacen, cuenta, otro)) is None
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        r = client.get("/v1/consola", headers={"Authorization": f"Bearer {otro}"})
        assert r.status_code == 404 and r.json()["code"] == "consola_no_configurada"


def test_sin_token_usa_la_unica_credencial_de_envios(almacen, cuenta):
    auth = Autenticacion(almacen)
    token = auth.alta_servicio("renaser-demo", ["channel:send"], [cuenta["id"]])
    assert aprovisionar(almacen, _ajustes(almacen, cuenta)) is not None
    assert "chat:read" in auth.servicio(token)["scopes"]
    # Con dos candidatas no elige ninguna.
    auth.alta_servicio("renaser-demo", ["channel:send"], [cuenta["id"]])
    with almacen.conexion() as conn:
        conn.execute("DELETE FROM operador WHERE login='consola'")
    assert aprovisionar(almacen, _ajustes(almacen, cuenta)) is None


def test_sin_cuenta_o_sin_permisos_no_hace_nada(almacen, cuenta):
    assert aprovisionar(almacen, almacen.settings) is None  # sin CONVERSATION_CRM_CUENTAS
    token = Autenticacion(almacen).alta_servicio("renaser-demo", ["channel:send"], [cuenta["id"]])
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        r = client.get("/v1/consola", headers={"Authorization": f"Bearer {token}"})
        assert r.status_code == 403 and r.json()["code"] == "fuera_de_ambito"
        assert client.get("/v1/consola").status_code == 401
