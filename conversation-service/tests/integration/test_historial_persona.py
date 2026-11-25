"""B-08 (spec 040, C8, FR-45 y FR-46): un solo historial por persona y marca, de los números pedidos."""

from datetime import timedelta

import pytest
from fastapi.testclient import TestClient

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.historial import Historial, ordenar
from renaser_conversacion.dominio.modelos import Entrada, ahora, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion

ANA, LUIS = "51999999001", "51999999002"


@pytest.fixture
def api(almacen, cuenta):
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        yield client


def escribir(almacen, externa, texto, remitente=ANA, minutos=0):
    almacen.ingresar(
        [
            Entrada(
                cuenta_externa=externa,
                provider_message_id=f"w{nuevo_id()}",
                remitente=remitente,
                tipo="text",
                texto=texto,
                timestamp=(ahora() - timedelta(minutes=minutos)).replace(microsecond=0),
                contenido={"text": {"body": texto}},
            )
        ]
    )


@pytest.fixture
def mundo(almacen, cuenta):
    uno = almacen.crear_cuenta(cuenta["ambito"], "222", "NUEVO")
    otro_ambito = almacen.crear_cuenta("otra-marca", "333", "NUEVO")
    escribir(almacen, "111", "primero en el número 1", minutos=30)
    escribir(almacen, "222", "segundo en el número 2", minutos=20)
    escribir(almacen, "111", "tercero en el número 1", minutos=10)
    escribir(almacen, "111", "de otra persona", remitente=LUIS, minutos=15)
    escribir(almacen, "333", "en otro ámbito", minutos=5)
    token = Autenticacion(almacen).alta_servicio(cuenta["ambito"], ["chat:read"], [cuenta["id"], uno["id"]])
    return {"cuentas": [cuenta["id"], uno["id"]], "otra": otro_ambito, "token": token, "dos": uno}


def pedir(api, mundo, cuentas=None, **extra):
    params = {"interlocutor": ANA, "cuentas": [str(c) for c in cuentas or mundo["cuentas"]]} | extra
    return api.get("/v1/historial", params=params, headers={"Authorization": "Bearer " + mundo["token"]})


def test_junta_los_mensajes_de_los_dos_numeros_en_orden_y_rotulados(almacen, cuenta, api, mundo):
    r = pedir(api, mundo)
    assert r.status_code == 200, r.text
    items = r.json()["items"]
    assert [m["text"] for m in items] == [
        "primero en el número 1",
        "segundo en el número 2",
        "tercero en el número 1",
    ]
    assert [m["account_id"] for m in items] == [str(cuenta["id"]), str(mundo["dos"]["id"]), str(cuenta["id"])]
    assert all(m["conversation_id"] and m["direction"] == "ENTRANTE" and "content" not in m for m in items)
    assert r.json()["next_cursor"] is None


def test_solo_las_cuentas_pedidas_y_solo_esa_persona(almacen, cuenta, api, mundo):
    solo_uno = pedir(api, mundo, cuentas=[cuenta["id"]]).json()["items"]
    assert [m["text"] for m in solo_uno] == ["primero en el número 1", "tercero en el número 1"]


def test_pagina_con_cursor_sin_repetir_ni_perder(almacen, cuenta, api, mundo):
    primera = pedir(api, mundo, limit=2).json()
    assert [m["text"] for m in primera["items"]] == ["segundo en el número 2", "tercero en el número 1"]
    segunda = pedir(api, mundo, limit=2, cursor=primera["next_cursor"]).json()
    assert [m["text"] for m in segunda["items"]] == ["primero en el número 1"]
    assert segunda["next_cursor"] is None


def test_una_cuenta_sin_permiso_u_otro_ambito_se_niega(almacen, cuenta, api, mundo):
    assert pedir(api, mundo, cuentas=[cuenta["id"], mundo["otra"]["id"]]).status_code == 404
    otra = almacen.crear_cuenta(cuenta["ambito"], "444", "NUEVO")
    assert pedir(api, mundo, cuentas=[cuenta["id"], otra["id"]]).status_code == 403
    assert pedir(api, mundo, cuentas=[nuevo_id()]).status_code == 404
    sin_scope = Autenticacion(almacen).alta_servicio(cuenta["ambito"], ["channel:read"], [cuenta["id"]])
    r = api.get(
        "/v1/historial",
        params={"interlocutor": ANA, "cuentas": [str(cuenta["id"])]},
        headers={"Authorization": "Bearer " + sin_scope},
    )
    assert r.status_code == 403
    assert (
        api.get("/v1/historial", params={"interlocutor": ANA, "cuentas": [str(cuenta["id"])]}).status_code
        == 401
    )


def test_un_cursor_de_otra_consulta_se_rechaza(almacen, cuenta, api, mundo):
    cursor = pedir(api, mundo, limit=1).json()["next_cursor"]
    assert pedir(api, mundo, cuentas=[cuenta["id"]], cursor=cursor).status_code == 422


def test_de_persona_sirve_al_agente_del_sprint_2(almacen, cuenta, mundo):
    actor = Autenticacion(almacen).servicio(mundo["token"])
    pagina = Historial(almacen).de_persona(actor, cuenta["ambito"], ANA, mundo["cuentas"])
    assert len(pagina["items"]) == 3


def test_el_orden_se_desempata_por_cuenta_y_secuencia():
    t = ahora()
    a = {"occurred_at": t, "cuenta_id": "b", "secuencia": 1}
    b = {"occurred_at": t, "cuenta_id": "a", "secuencia": 2}
    c = {"occurred_at": t, "cuenta_id": "a", "secuencia": 1}
    assert ordenar([a, b, c]) == [c, b, a]
