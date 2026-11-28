"""B-04 (spec 042, FR-15): los responsables del equipo no son leads."""

import pytest
from conftest import entrada
from fastapi.testclient import TestClient

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.conversacion_equipo import CuartoDelEquipo
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.workers.cola import Cola

TELEFONO = "51999999777"


@pytest.fixture
def cliente(almacen, cuenta):
    Autenticacion(almacen).alta_operador(
        cuenta["ambito"],
        "rosa-equipo",
        "solo-pruebas-12345678",
        ["chat:read", "metrics:read"],
        [cuenta["id"]],
    )
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        r = client.post("/v1/sesion", json={"login": "rosa-equipo", "password": "solo-pruebas-12345678"})
        client.headers["X-CSRF-Token"] = r.json()["csrf_token"]
        yield client


def cuarto(almacen, cuenta, telefono=TELEFONO):
    with almacen.conexion() as conn:
        return CuartoDelEquipo().de(conn, cuenta, telefono)


def test_el_cuarto_se_crea_una_vez_y_es_del_equipo(almacen, cuenta):
    primero = cuarto(almacen, cuenta)
    segundo = cuarto(almacen, cuenta)
    assert primero["id"] == segundo["id"] and primero["equipo"] is True
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM conversacion").fetchone()["n"] == 1


def test_si_el_responsable_ya_era_una_conversacion_se_marca_del_equipo(almacen, cuenta):
    almacen.ingresar([entrada(remitente=TELEFONO)])
    with almacen.conexion() as conn:
        antes = conn.execute("SELECT id,equipo FROM conversacion").fetchone()
    assert antes["equipo"] is False
    assert cuarto(almacen, cuenta)["id"] == antes["id"]


def test_su_mensaje_no_lo_toma_el_bot_ni_abre_pase(almacen, cuenta):
    cuarto(almacen, cuenta)
    almacen.ingresar([entrada(remitente=TELEFONO, texto="Quiero hablar con alguien")])
    assert Cola(almacen).tomar() is None
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM pase_humano").fetchone()["n"] == 0


def test_no_sale_en_la_bandeja_ni_en_las_metricas(almacen, cuenta, cliente):
    cuarto(almacen, cuenta)
    almacen.ingresar(
        [entrada("m1", remitente=TELEFONO, texto="hola"), entrada("m2", remitente="51999999002")]
    )
    lista = cliente.get("/v1/conversaciones", params={"account_id": str(cuenta["id"])}).json()
    assert [i["interlocutor"] for i in lista["items"]] == ["51999999002"]
    assert lista["total"] == 1 and lista["total_en_todas"] == 1
    metricas = cliente.get("/v1/metricas", params={"account_id": str(cuenta["id"])}).json()
    assert metricas["conversations"] == 1
