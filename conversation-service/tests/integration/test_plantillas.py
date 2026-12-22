"""Spec 011 (R3): GET /v1/plantillas lista solo las plantillas con que la consola puede responder fuera de la
ventana: aprobadas, vigentes, de servicio o de utilidad (TRAMITE) y de la cuenta pedida."""

from datetime import timedelta

import pytest
from fastapi.testclient import TestClient

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.modelos import ahora, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion


def plantilla(almacen, cuenta, nombre, estado="APROBADA", finalidad="SERVICIO", dias=30, variables=("1",)):
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
            variables,fuente,valid_until) VALUES(%s,%s,%s,%s,'es',%s,%s,%s,'fixture',%s)""",
            (
                nuevo_id(),
                cuenta["ambito"],
                cuenta["id"],
                nombre,
                estado,
                finalidad,
                list(variables),
                ahora() + timedelta(days=dias),
            ),
        )


@pytest.fixture
def api(almacen):
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        yield client


def bearer(almacen, cuenta, scopes=("chat:read",), cuentas=None):
    token = Autenticacion(almacen).alta_servicio(cuenta["ambito"], list(scopes), cuentas or [cuenta["id"]])
    return {"Authorization": "Bearer " + token}


def test_solo_aprobadas_vigentes_de_servicio_o_utilidad_y_de_la_cuenta(almacen, cuenta, api):
    plantilla(almacen, cuenta, "retomar_atencion", variables=("1", "2"))
    plantilla(almacen, cuenta, "aviso_corto", variables=())
    plantilla(almacen, cuenta, "en_revision", estado="EN_REVISION")
    plantilla(almacen, cuenta, "pausada", estado="PAUSADA")
    plantilla(almacen, cuenta, "vencida", dias=-1)
    plantilla(almacen, cuenta, "promocion", finalidad="CAMPANA")
    plantilla(almacen, cuenta, "recordatorio", finalidad="TRAMITE")
    otra = almacen.crear_cuenta(cuenta["ambito"], "333", "NUEVO")
    plantilla(almacen, otra, "de_otra_cuenta")
    r = api.get("/v1/plantillas", params={"account_id": str(cuenta["id"])}, headers=bearer(almacen, cuenta))
    assert r.status_code == 200, r.text
    assert r.json() == {
        "items": [
            {"name": "aviso_corto", "language": "es", "variables": []},
            {"name": "recordatorio", "language": "es", "variables": ["1"]},
            {"name": "retomar_atencion", "language": "es", "variables": ["1", "2"]},
        ]
    }


def test_fuera_de_ambito_sin_permiso_y_sin_credencial(almacen, cuenta, api):
    plantilla(almacen, cuenta, "retomar_atencion")
    otra = almacen.crear_cuenta(cuenta["ambito"], "333", "NUEVO")
    params = {"account_id": str(otra["id"])}
    r = api.get("/v1/plantillas", params=params, headers=bearer(almacen, cuenta))
    assert r.status_code == 403 and r.json()["code"] == "fuera_de_ambito"
    params = {"account_id": str(cuenta["id"])}
    r = api.get("/v1/plantillas", params=params, headers=bearer(almacen, cuenta, ("followup:read",)))
    assert r.status_code == 403 and r.json()["code"] == "fuera_de_ambito"
    assert api.get("/v1/plantillas", params=params).status_code == 401
    r = api.get("/v1/plantillas", params={"account_id": str(nuevo_id())}, headers=bearer(almacen, cuenta))
    assert r.status_code == 404 and r.json()["code"] == "cuenta_no_disponible"


def test_operador_con_sesion_tambien_las_ve(almacen, cuenta, api):
    plantilla(almacen, cuenta, "retomar_atencion")
    Autenticacion(almacen).alta_operador(
        cuenta["ambito"], "rosa-plantillas", "solo-pruebas-12345678", ["chat:read"], [cuenta["id"]]
    )
    login = {"login": "rosa-plantillas", "password": "solo-pruebas-12345678"}
    assert api.post("/v1/sesion", json=login).status_code == 200
    r = api.get("/v1/plantillas", params={"account_id": str(cuenta["id"])})
    assert r.status_code == 200 and [p["name"] for p in r.json()["items"]] == ["retomar_atencion"]
