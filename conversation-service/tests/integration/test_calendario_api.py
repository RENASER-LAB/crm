"""T028: GET/PUT /v1/calendario y GET /v1/calendario/decisiones."""

import pytest
from fastapi.testclient import TestClient

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.modelos import nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion


@pytest.fixture
def api(almacen, cuenta):
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        yield client


def cabeceras(almacen, cuenta, scopes):
    token = Autenticacion(almacen).alta_servicio(cuenta["ambito"], scopes, [cuenta["id"]])
    return {"Authorization": "Bearer " + token}


@pytest.fixture
def lector(almacen, cuenta):
    return cabeceras(almacen, cuenta, ["chat:read"])


@pytest.fixture
def escritor(almacen, cuenta):
    return cabeceras(almacen, cuenta, ["chat:read", "policy:write"])


def cuerpo(revision, **cambio):
    return {
        "zona": "America/Lima",
        "hora_inicio": "09:00:00",
        "hora_fin": "19:00:00",
        "tope_comercial_dia": 2,
        "tope_comercial_semana": 4,
        "tope_transaccional_dia": 5,
        "expected_revision": revision,
    } | cambio


def poner(api, cuenta, headers, cuerpo, clave=None):
    return api.put(
        "/v1/calendario",
        params={"account_id": str(cuenta["id"])},
        json=cuerpo,
        headers=headers | {"Idempotency-Key": clave or str(nuevo_id())},
    )


def test_sin_fila_muestra_los_valores_por_defecto(cuenta, api, lector):
    r = api.get("/v1/calendario", params={"account_id": str(cuenta["id"])}, headers=lector)
    assert r.status_code == 200, r.text
    d = r.json()
    assert (d["zona"], d["hora_inicio"], d["hora_fin"]) == ("America/Lima", "08:00:00", "20:00:00")
    assert (d["tope_comercial_dia"], d["tope_comercial_semana"], d["tope_transaccional_dia"]) == (1, 3, 3)
    assert d["revision"] == 1


def test_cambiar_exige_el_scope_de_escritura(cuenta, api, lector):
    r = poner(api, cuenta, lector, cuerpo(1))
    assert r.status_code == 403


def test_cambiar_y_leer(cuenta, api, escritor):
    r = poner(api, cuenta, escritor, cuerpo(1))
    assert r.status_code == 200, r.text
    assert r.json()["revision"] == 2 and r.json()["tope_comercial_dia"] == 2
    leido = api.get("/v1/calendario", params={"account_id": str(cuenta["id"])}, headers=escritor).json()
    assert leido["hora_inicio"] == "09:00:00" and leido["revision"] == 2
    r = poner(api, cuenta, escritor, cuerpo(2, tope_comercial_dia=0))
    assert r.status_code == 200 and r.json()["revision"] == 3


def test_revision_obsoleta_es_409(cuenta, api, escritor):
    assert poner(api, cuenta, escritor, cuerpo(1)).status_code == 200
    r = poner(api, cuenta, escritor, cuerpo(1, tope_comercial_dia=3))
    assert r.status_code == 409 and r.json()["code"] == "revision_obsoleta"


def test_reintento_identico_no_sube_la_revision(cuenta, api, escritor):
    primero = poner(api, cuenta, escritor, cuerpo(1), "k1")
    otra = poner(api, cuenta, escritor, cuerpo(1), "k1")
    assert otra.status_code == 200 and otra.json() == primero.json()
    assert otra.json()["revision"] == 2


def test_validaciones(cuenta, api, escritor):
    assert poner(api, cuenta, escritor, cuerpo(1, hora_inicio="21:00:00")).status_code == 422
    assert poner(api, cuenta, escritor, cuerpo(1, zona="Marte/Olimpo")).status_code == 422
    assert poner(api, cuenta, escritor, cuerpo(1, tope_comercial_dia=-1)).status_code == 422
    r = api.put(
        "/v1/calendario",
        params={"account_id": str(cuenta["id"])},
        json=cuerpo(1),
        headers=escritor | {"Idempotency-Key": ""},
    )
    assert r.status_code == 422


def test_decisiones_de_la_persona_paginadas(almacen, cuenta, api, lector):
    from conftest import entrada

    almacen.ingresar([entrada("m1")])
    with almacen.conexion() as conn:
        c = conn.execute(
            """SELECT c.id,i.interlocutor FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id"""
        ).fetchone()
        for _ in range(3):
            conn.execute(
                """INSERT INTO calendario_decision(id,cuenta_id,interlocutor,clase,decision,motivo)
                VALUES(%s,%s,%s,'COMERCIAL','REPROGRAMADO','calendario_tope_persona')""",
                (nuevo_id(), cuenta["id"], c["interlocutor"]),
            )
        conn.execute(
            "INSERT INTO calendario_decision(id,cuenta_id,interlocutor,clase,decision)"
            " VALUES(%s,%s,'51000000000','COMERCIAL','PERMITIDO')",
            (nuevo_id(), cuenta["id"]),
        )
    p = {"account_id": str(cuenta["id"]), "conversation_id": str(c["id"]), "limit": 2}
    pag1 = api.get("/v1/calendario/decisiones", params=p, headers=lector).json()
    assert len(pag1["items"]) == 2 and pag1["next_cursor"]
    pag2 = api.get(
        "/v1/calendario/decisiones", params=p | {"cursor": pag1["next_cursor"]}, headers=lector
    ).json()
    assert len(pag2["items"]) == 1 and pag2["next_cursor"] is None
    ids = {i["decision_id"] for i in pag1["items"] + pag2["items"]}
    assert len(ids) == 3  # la decisión de otra persona no aparece
    otra = api.get(
        "/v1/calendario/decisiones",
        params=p | {"account_id": str(nuevo_id())},
        headers=lector,
    )
    assert otra.status_code in (403, 404)
