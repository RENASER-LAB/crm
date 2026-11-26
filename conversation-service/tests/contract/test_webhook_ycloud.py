"""Contrato de `POST /webhooks/ycloud`: firma, límites, robustez y entrada real a la base de ensayo."""

import hashlib
import hmac
import json
import time
from datetime import UTC, datetime

import pytest
from fastapi.testclient import TestClient
from pydantic import SecretStr

from renaser_conversacion.api.app import crear_app

SECRETO = "secreto-de-prueba-ycloud"
NEGOCIO = "51969485100"


def firmar(raw: bytes, t: int | None = None, secreto: str = SECRETO) -> dict:
    t = int(time.time()) if t is None else t
    s = hmac.new(secreto.encode(), f"{t}.".encode() + raw, hashlib.sha256).hexdigest()
    return {"YCloud-Signature": f"t={t},s={s}"}


def ahora_rfc3339() -> str:
    return datetime.now(UTC).strftime("%Y-%m-%dT%H:%M:%S.000Z")


def evento(wamid="wamid.IN1", texto="Hola"):
    return {
        "id": "evt-" + wamid,
        "type": "whatsapp.inbound_message.received",
        "apiVersion": "v2",
        "createTime": ahora_rfc3339(),
        "whatsappInboundMessage": {
            "id": "y-" + wamid,
            "wamid": wamid,
            "from": "+51999999001",
            "to": "+" + NEGOCIO,
            "sendTime": ahora_rfc3339(),
            "type": "text",
            "text": {"body": texto},
        },
    }


@pytest.fixture
def cuenta_ycloud(almacen):
    cuenta = almacen.crear_cuenta("renaser-demo", NEGOCIO, "NUEVO")
    with almacen.conexion() as conn:
        conn.execute("UPDATE cuenta_canal SET via='ycloud',revision=revision+1 WHERE id=%s", (cuenta["id"],))
    return cuenta


@pytest.fixture
def client(almacen):
    ajustes = almacen.settings.model_copy(update={"ycloud_webhook_secret": SecretStr(SECRETO)})
    with TestClient(crear_app(ajustes, almacen)) as cliente:
        yield cliente


def publicar(client, data, **cabeceras):
    raw = json.dumps(data).encode() if not isinstance(data, bytes) else data
    return client.post("/webhooks/ycloud", content=raw, headers=cabeceras or firmar(raw))


def test_la_columna_via_nace_en_meta(almacen, cuenta):
    with almacen.conexion() as conn:
        assert conn.execute("SELECT via FROM cuenta_canal").fetchone()["via"] == "meta"


def test_firma_obligatoria(client, cuenta_ycloud):
    assert client.post("/webhooks/ycloud", json=evento()).status_code == 401
    assert publicar(client, evento(), **{"YCloud-Signature": "t=1,s=00"}).status_code == 401
    raw = json.dumps(evento()).encode()
    assert publicar(client, raw, **firmar(raw, secreto="otro")).status_code == 401


def test_firma_fuera_de_ventana(client, cuenta_ycloud):
    raw = json.dumps(evento()).encode()
    viejo = int(time.time()) - 3600
    assert publicar(client, raw, **firmar(raw, t=viejo)).status_code == 401


def test_sin_secreto_configurado_responde_503(almacen, cuenta_ycloud):
    with TestClient(crear_app(almacen.settings, almacen)) as cliente:
        raw = b"{}"
        assert (
            cliente.post("/webhooks/ycloud", content=raw, headers=firmar(raw, secreto="")).status_code == 503
        )


def test_mensaje_entrante_se_guarda_y_el_duplicado_no(client, almacen, cuenta_ycloud):
    # El mismo evento dos veces: con dos `evento()` la hora (a segundos) podía cambiar entre uno y otro y era otro contenido
    # con el mismo wamid (idempotencia_conflicto), no un duplicado.
    entrante = evento()
    assert publicar(client, entrante).json() == {"aceptados": 1, "duplicados": 0}
    assert publicar(client, entrante).json()["duplicados"] == 1
    with almacen.conexion() as conn:
        mensaje = conn.execute("SELECT texto,direccion FROM mensaje").fetchone()
        assert (mensaje["texto"], mensaje["direccion"]) == ("Hola", "ENTRANTE")
        assert conn.execute("SELECT count(*) AS n FROM inbox").fetchone()["n"] == 1
        assert (
            conn.execute("SELECT interlocutor FROM identidad_canal").fetchone()["interlocutor"]
            == "51999999001"
        )


def test_acuse_con_numero_del_negocio_se_registra(client, almacen, cuenta_ycloud):
    carga = {
        "id": "y9",
        "wamid": "wamid.OUT9",
        "status": "delivered",
        "from": "+" + NEGOCIO,
        "deliverTime": ahora_rfc3339(),
    }
    data = {"id": "e", "type": "whatsapp.message.updated", "apiVersion": "v2", "whatsappMessage": carga}
    assert publicar(client, data).status_code == 200
    with almacen.conexion() as conn:
        acuse = conn.execute("SELECT provider_id,estado FROM acuse").fetchone()
        assert (acuse["provider_id"], acuse["estado"]) == ("wamid.OUT9", "delivered")


def test_acuse_de_un_envio_desconocido_se_ignora_sin_error(client, almacen, cuenta_ycloud):
    carga = {"id": "y9", "wamid": "wamid.NADA", "status": "read", "readTime": ahora_rfc3339()}
    data = {"id": "e", "type": "whatsapp.message.updated", "apiVersion": "v2", "whatsappMessage": carga}
    assert publicar(client, data).json() == {"aceptados": 0, "duplicados": 0}
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM acuse").fetchone()["n"] == 0
    assert almacen.cuenta_de_envio_ycloud("wamid.NADA", None) is None


def test_eventos_desconocidos_se_ignoran_con_200(client, cuenta_ycloud):
    for data in (
        {"id": "e", "type": "whatsapp.template.reviewed", "whatsappTemplate": {}},
        {"id": "e", "type": "contact.created", "contact": {}},
        {"id": "e", "type": "whatsapp.message.updated", "whatsappMessage": {"wamid": "x", "status": "nuevo"}},
        {"id": "e"},
    ):
        respuesta = publicar(client, data)
        assert respuesta.status_code == 200, data
        assert respuesta.json() == {"aceptados": 0, "duplicados": 0}


def test_contenido_mal_formado_da_422(client, cuenta_ycloud):
    assert publicar(client, b"no es json").status_code == 422
    assert publicar(client, b"[1, 2]").status_code == 422
    malo = evento()
    del malo["whatsappInboundMessage"]["wamid"]
    assert publicar(client, malo).status_code == 422


def test_limite_1mib(client):
    raw = b"x" * (1024 * 1024 + 1)
    assert publicar(client, raw).status_code == 413


def _sin_entradas(almacen):
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM inbox").fetchone()["n"] == 0


def test_un_numero_de_meta_no_se_toca_por_este_webhook(client, almacen):
    almacen.crear_cuenta("renaser-demo", NEGOCIO, "NUEVO")  # via='meta' por defecto
    respuesta = publicar(client, evento())
    assert respuesta.status_code == 200
    assert respuesta.json() == {"aceptados": 0, "duplicados": 0}
    _sin_entradas(almacen)


def test_numero_de_otro_sistema_en_la_cuenta_se_ignora_con_200(client, almacen):
    """El webhook es de toda la cuenta de YCloud: un 4xx hace que YCloud reintente y desactive el endpoint."""
    respuesta = publicar(client, evento())
    assert respuesta.status_code == 200
    assert respuesta.json() == {"aceptados": 0, "duplicados": 0}
    _sin_entradas(almacen)


def test_acuse_de_otro_numero_de_la_cuenta_se_ignora_con_200(client, almacen, cuenta_ycloud):
    data = {
        "id": "evt-ajeno",
        "type": "whatsapp.message.updated",
        "apiVersion": "v2",
        "createTime": ahora_rfc3339(),
        "whatsappMessage": {
            "id": "y-ajeno",
            "wamid": "wamid.AJENO",
            "from": "+51913409458",
            "to": "+51999999001",
            "status": "delivered",
            "deliverTime": ahora_rfc3339(),
        },
    }
    assert publicar(client, data).status_code == 200


def test_eco_de_coexistencia_se_ingresa(client, almacen, cuenta_ycloud):
    data = {
        "id": "e",
        "type": "whatsapp.smb.message.echoes",
        "apiVersion": "v2",
        "whatsappMessage": {
            "id": "y2",
            "wamid": "wamid.ECO1",
            "from": "+" + NEGOCIO,
            "to": "+51999999001",
            "type": "text",
            "text": {"body": "Te respondo yo"},
            "sendTime": ahora_rfc3339(),
        },
    }
    assert publicar(client, data).status_code == 200
    with almacen.conexion() as conn:
        mensaje = conn.execute("SELECT texto,direccion FROM mensaje").fetchone()
        assert (mensaje["texto"], mensaje["direccion"]) == ("Te respondo yo", "SALIENTE")
