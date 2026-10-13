import hashlib
import hmac
import json

import psycopg
import pytest
from conftest import entrada
from fastapi.testclient import TestClient

from renaser_conversacion.api.app import crear_app


def payload():
    e = entrada()
    return {
        "object": "whatsapp_business_account",
        "entry": [
            {
                "changes": [
                    {
                        "field": "messages",
                        "value": {
                            "metadata": {"phone_number_id": e.cuenta_externa},
                            "messages": [
                                {
                                    "id": e.provider_message_id,
                                    "from": e.remitente,
                                    "timestamp": str(int(e.timestamp.timestamp())),
                                    "type": "text",
                                    "text": {"body": e.texto},
                                }
                            ],
                        },
                    }
                ]
            }
        ],
    }


def firmar(almacen, data):
    raw = json.dumps(data).encode() if isinstance(data, dict) else data
    secret = almacen.settings.meta_app_secret.get_secret_value().encode()
    return raw, {"x-hub-signature-256": "sha256=" + hmac.new(secret, raw, hashlib.sha256).hexdigest()}


@pytest.fixture
def client(almacen):
    with TestClient(crear_app(almacen.settings, almacen)) as cliente:
        yield cliente


def test_firma_obligatoria_antes_de_aceptar(client, cuenta):
    assert client.post("/webhooks/whatsapp", json=payload()).status_code == 401
    assert (
        client.post(
            "/webhooks/whatsapp", content=b"bad", headers={"x-hub-signature-256": "sha256=00"}
        ).status_code
        == 401
    )


def test_lote_duplicado_y_cuenta_ajena(client, almacen, cuenta):
    data = payload()
    raw, headers = firmar(almacen, data)
    assert client.post("/webhooks/whatsapp", content=raw, headers=headers).json()["aceptados"] == 1
    assert client.post("/webhooks/whatsapp", content=raw, headers=headers).json()["duplicados"] == 1
    data["entry"][0]["changes"][0]["value"]["metadata"]["phone_number_id"] = "ajena"
    raw, headers = firmar(almacen, data)
    assert client.post("/webhooks/whatsapp", content=raw, headers=headers).status_code == 403


def test_limite_1mib(client, almacen):
    raw, headers = firmar(almacen, b"x" * (1024 * 1024 + 1))
    assert client.post("/webhooks/whatsapp", content=raw, headers=headers).status_code == 413


def test_fallo_commit_no_devuelve_ack(client, almacen, cuenta, monkeypatch):
    def falla(*args, **kwargs):
        raise psycopg.OperationalError("error simulado")

    monkeypatch.setattr(almacen, "ingresar", falla)
    raw, headers = firmar(almacen, payload())
    response = client.post("/webhooks/whatsapp", content=raw, headers=headers)
    assert response.status_code == 503
    assert response.json()["retryable"]
    assert response.json()["correlation_id"]
    assert "simulado" not in response.text


def test_commit_real_fallido_revierte_inbox_y_mensaje(client, almacen, cuenta):
    with almacen.conexion() as conn:
        conn.execute("""CREATE FUNCTION commit_fallido() RETURNS trigger LANGUAGE plpgsql AS $$
            BEGIN RAISE EXCEPTION 'Fallo de commit de ensayo'; END; $$;
            CREATE CONSTRAINT TRIGGER fallo_confirmacion AFTER INSERT ON inbox
            DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION commit_fallido();""")
    raw, headers = firmar(almacen, payload())
    assert client.post("/webhooks/whatsapp", content=raw, headers=headers).status_code == 503
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM inbox").fetchone()["n"] == 0
        assert conn.execute("SELECT count(*) AS n FROM mensaje").fetchone()["n"] == 0


def test_duplicado_en_lote_no_impide_guardar_nuevo(client, almacen, cuenta):
    data = payload()
    raw, headers = firmar(almacen, data)
    assert client.post("/webhooks/whatsapp", content=raw, headers=headers).status_code == 200
    messages = data["entry"][0]["changes"][0]["value"]["messages"]
    messages.append(messages[0] | {"id": "m2"})
    raw, headers = firmar(almacen, data)
    assert client.post("/webhooks/whatsapp", content=raw, headers=headers).json() == {
        "aceptados": 1,
        "duplicados": 1,
    }


def test_ready_no_depende_crm_y_falla_sin_bd(client, almacen, monkeypatch):
    assert client.get("/health/ready").status_code == 200
    monkeypatch.setattr(almacen, "listo", lambda: False)
    assert client.get("/health/ready").status_code == 503
    assert client.get("/health/live").status_code == 200


def test_delivery_es_distinto_de_aceptacion(client, almacen, cuenta, faq):
    from renaser_conversacion.dominio.modelos import Propuesta
    from renaser_conversacion.infraestructura.meta import MetaFake
    from renaser_conversacion.workers.cola import Cola
    from renaser_conversacion.workers.envios import Despachador

    almacen.ingresar([entrada()])
    cola = Cola(almacen)
    cola.completar(cola.tomar(), Propuesta(respuesta="demo"), "fake")
    Despachador(almacen, MetaFake()).una_vez()
    with almacen.conexion() as conn:
        envio = conn.execute("SELECT * FROM envio").fetchone()
    assert envio["estado"] == "ACEPTADO" and envio["delivery"] is None
    data = payload()
    value = data["entry"][0]["changes"][0]["value"]
    value.pop("messages")
    value["statuses"] = [{"id": envio["provider_id"], "status": "read", "timestamp": "1700000000"}]
    raw, headers = firmar(almacen, data)
    assert client.post("/webhooks/whatsapp", content=raw, headers=headers).status_code == 200
    value["statuses"][0]["status"] = "sent"
    raw, headers = firmar(almacen, data)
    assert client.post("/webhooks/whatsapp", content=raw, headers=headers).status_code == 200
    with almacen.conexion() as conn:
        assert conn.execute("SELECT estado,delivery FROM envio").fetchone() == {
            "estado": "ACEPTADO",
            "delivery": "read",
        }


@pytest.mark.parametrize(
    "tipo,contenido,texto",
    [
        (
            "interactive",
            {"type": "button_reply", "button_reply": {"id": "confirmar:uuid", "title": "Confirmo"}},
            "Confirmo",
        ),
        (
            "interactive",
            {"type": "list_reply", "list_reply": {"id": "dias:uuid", "title": "Elijo el sábado"}},
            "Elijo el sábado",
        ),
        ("button", {"payload": "inscribir:uuid", "text": "Acepto e inscribirme"}, "Acepto e inscribirme"),
    ],
)
def test_evidencia_literal_de_boton_se_guarda_sin_convertir_id_en_texto(
    client, almacen, cuenta, tipo, contenido, texto
):
    data = payload()
    m = data["entry"][0]["changes"][0]["value"]["messages"][0]
    m.pop("text")
    m.update({"type": tipo, tipo: contenido})
    raw, headers = firmar(almacen, data)
    assert client.post("/webhooks/whatsapp", content=raw, headers=headers).status_code == 200
    with almacen.conexion() as conn:
        mensaje = conn.execute("SELECT texto,contenido FROM mensaje").fetchone()
    assert mensaje["texto"] == texto
    assert mensaje["contenido"][tipo] == contenido
