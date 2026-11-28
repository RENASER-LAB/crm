"""B-10 (spec 041): acciones, estado y mediciones del agente; sin textos de mensajes ni teléfonos."""

import pytest
from conftest import entrada
from fastapi.testclient import TestClient

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.infraestructura.agente_registro import RegistroAgente
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.workers.cola import Cola

ANA = "51999999001"


@pytest.fixture
def api(almacen, cuenta):
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        yield client


@pytest.fixture
def mundo(almacen, cuenta):
    almacen.ingresar([entrada("m1", "mensaje secreto de la persona")])
    turno = Cola(almacen).tomar()
    registro = RegistroAgente(almacen)
    for i, (herr, estado, motivo) in enumerate(
        [
            ("calificar", "EJECUTADA", None),
            ("inscribir", "PENDIENTE", None),
            ("enviar_grupo", "RECHAZADA", "sin_grupo"),
        ],
        1,
    ):
        registro.anotar_accion(
            turno, i, herr, {"negocio": "Tienda"}, estado, motivo, None, f"k:{i}", "agente-v1"
        )
    for resultado, motivo, ms in [
        ("MODELO", None, 1000),
        ("MODELO", None, 3000),
        ("RESPALDO", "saturado", 200),
        ("RESPALDO", "timeout", 20000),
        ("DESCARTADO", None, None),
    ]:
        registro.medir(turno, resultado, motivo=motivo, ms_total=ms)
    ajena = almacen.crear_cuenta("otro-ambito", "999", "NUEVO")
    token = Autenticacion(almacen).alta_servicio(
        cuenta["ambito"], ["chat:read", "metrics:read"], [cuenta["id"]]
    )
    solo_otra = Autenticacion(almacen).alta_servicio("otro-ambito", ["chat:read"], [ajena["id"]])
    return {"token": token, "cuenta": cuenta, "otra": solo_otra, "ajena": ajena}


def cab(token):
    return {"Authorization": "Bearer " + token}


def test_acciones_por_persona_con_cursor_y_sin_textos_ni_telefonos(api, mundo):
    p = {"interlocutor": ANA, "cuentas": [str(mundo["cuenta"]["id"])], "limit": 2}
    r = api.get("/v1/agente/acciones", params=p, headers=cab(mundo["token"]))
    assert r.status_code == 200, r.text
    cuerpo = r.json()
    assert len(cuerpo["items"]) == 2 and cuerpo["next_cursor"]
    sig = api.get(
        "/v1/agente/acciones", params=p | {"cursor": cuerpo["next_cursor"]}, headers=cab(mundo["token"])
    )
    todas = cuerpo["items"] + sig.json()["items"]
    assert sorted(a["tool"] for a in todas) == ["calificar", "enviar_grupo", "inscribir"]
    texto = r.text + sig.text
    assert "mensaje secreto" not in texto and ANA not in texto
    assert {"EJECUTADA", "RECHAZADA", "PENDIENTE"} == {a["status"] for a in todas}


def test_acciones_de_otra_persona_no_aparecen(api, mundo):
    p = {"interlocutor": "51999999002", "cuentas": [str(mundo["cuenta"]["id"])]}
    assert api.get("/v1/agente/acciones", params=p, headers=cab(mundo["token"])).json()["items"] == []


def test_cuenta_ajena_es_404_y_sin_permiso_no_entra(api, mundo):
    p = {"interlocutor": ANA, "cuentas": [str(mundo["cuenta"]["id"]), str(mundo["ajena"]["id"])]}
    assert api.get("/v1/agente/acciones", params=p, headers=cab(mundo["token"])).status_code == 404
    p = {"interlocutor": ANA, "cuentas": [str(mundo["cuenta"]["id"])]}
    assert api.get("/v1/agente/acciones", params=p, headers=cab(mundo["otra"])).status_code in (403, 404)
    assert api.get("/v1/agente/acciones", params=p).status_code == 401


def test_estado_por_numero(api, mundo):
    r = api.get("/v1/agente/estado", headers=cab(mundo["token"]))
    assert r.status_code == 200
    cuerpo = r.json()
    assert cuerpo["mode"] == "apagado" and len(cuerpo["accounts"]) == 1
    numero = cuerpo["accounts"][0]
    assert numero["agent_enabled"] is False and numero["wait_seconds"] == 8 and numero["daily_limit"] == 20
    assert numero["last"]["result"] in ("MODELO", "RESPALDO", "DESCARTADO")


def test_mediciones_p50_p95_respaldo_y_saturacion(api, mundo):
    r = api.get(
        "/v1/agente/mediciones",
        params={"account_id": str(mundo["cuenta"]["id"])},
        headers=cab(mundo["token"]),
    )
    assert r.status_code == 200, r.text
    m = r.json()
    assert (m["turns"], m["model"], m["fallback"], m["discarded"]) == (4, 2, 2, 1)
    assert m["fallback_pct"] == 50.0 and m["saturated_pct"] == 25.0
    assert m["p50_ms"] == 1000 or m["p50_ms"] == 3000
    assert m["p95_ms"] == 20000
    assert m["reasons"] == {"saturado": 1, "timeout": 1}


def test_mediciones_exigen_metrics_read(almacen, api, mundo):
    token = Autenticacion(almacen).alta_servicio(
        mundo["cuenta"]["ambito"], ["chat:read"], [mundo["cuenta"]["id"]]
    )
    r = api.get(
        "/v1/agente/mediciones", params={"account_id": str(mundo["cuenta"]["id"])}, headers=cab(token)
    )
    assert r.status_code in (403, 404)
