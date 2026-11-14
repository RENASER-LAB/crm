"""Firma y traducción de los eventos de YCloud a las estructuras internas del bot (sin base de datos)."""

import hashlib
import hmac
from datetime import UTC, datetime

import pytest

from renaser_conversacion.api.webhook_ycloud import firma_valida, interpretar_ycloud

SECRETO = "secreto-de-prueba-ycloud"
AHORA = 1_800_000_000


def firmar(raw: bytes, t: int = AHORA, secreto: str = SECRETO) -> str:
    s = hmac.new(secreto.encode(), f"{t}.".encode() + raw, hashlib.sha256).hexdigest()
    return f"t={t},s={s}"


# --- Firma ----------------------------------------------------------------------------------------


def test_firma_valida():
    raw = b'{"a": 1}'
    assert firma_valida(raw, firmar(raw), SECRETO, 300, AHORA)
    assert firma_valida(raw, firmar(raw), SECRETO, 300, AHORA + 300)  # justo en el borde


def test_firma_invalida():
    raw = b'{"a": 1}'
    assert not firma_valida(raw, firmar(raw, secreto="otro"), SECRETO, 300, AHORA)
    assert not firma_valida(raw + b" ", firmar(raw), SECRETO, 300, AHORA)  # cuerpo alterado
    assert not firma_valida(raw, firmar(raw).replace("t=1800000000", "t=1800000001"), SECRETO, 300, AHORA)


def test_firma_fuera_de_ventana():
    raw = b"{}"
    assert not firma_valida(raw, firmar(raw), SECRETO, 300, AHORA + 301)
    assert not firma_valida(raw, firmar(raw), SECRETO, 300, AHORA - 301)


@pytest.mark.parametrize("cabecera", ["", "basura", "t=abc,s=00", "s=00", "t=1800000000"])
def test_firma_mal_formada(cabecera):
    assert not firma_valida(b"{}", cabecera, SECRETO, 300, AHORA)


def test_sin_secreto_nada_es_valido():
    raw = b"{}"
    assert not firma_valida(raw, firmar(raw, secreto=""), "", 300, AHORA)


# --- Traducción -----------------------------------------------------------------------------------


def entrante(**carga):
    base = {
        "id": "ev1",
        "wamid": "wamid.IN1",
        "wabaId": "w1",
        "from": "+51999999001",
        "to": "+51969485100",
        "sendTime": "2026-11-14T10:00:00.000Z",
        "customerProfile": {"name": "Rosa Pérez"},
        "type": "text",
        "text": {"body": "Hola"},
    }
    return {
        "id": "evt",
        "type": "whatsapp.inbound_message.received",
        "apiVersion": "v2",
        "createTime": "2026-11-14T10:00:01Z",
        "whatsappInboundMessage": base | carga,
    }


def test_mensaje_de_texto():
    entradas, acuses, ecos = interpretar_ycloud(entrante())
    assert acuses == [] and ecos == []
    (e,) = entradas
    assert e.cuenta_externa == "51969485100"
    assert e.remitente == "51999999001"
    assert e.provider_message_id == "wamid.IN1"
    assert e.tipo == "text" and e.texto == "Hola"
    assert e.timestamp == datetime(2026, 11, 14, 10, 0, tzinfo=UTC)
    assert e.nombre_perfil == "Rosa Pérez"
    # Forma de Cloud API: lo que ya leen el historial y la consola.
    assert e.contenido["id"] == "wamid.IN1"
    assert e.contenido["from"] == "51999999001"
    assert e.contenido["text"] == {"body": "Hola"}
    assert e.contenido["timestamp"] == str(int(e.timestamp.timestamp()))


def test_respuestas_interactivas_y_boton_de_plantilla():
    boton = entrante(
        type="interactive", interactive={"type": "button_reply", "button_reply": {"id": "si", "title": "Sí"}}
    )
    assert interpretar_ycloud(boton)[0][0].texto == "Sí"
    lista = entrante(
        type="interactive",
        interactive={"type": "list_reply", "list_reply": {"id": "1", "title": "Día 1", "description": "d"}},
    )
    assert interpretar_ycloud(lista)[0][0].texto == "Día 1"
    plantilla = entrante(type="button", button={"payload": "dia1", "text": "Quiero ir"})
    entrada = interpretar_ycloud(plantilla)[0][0]
    assert entrada.texto == "Quiero ir" and entrada.contenido["button"]["payload"] == "dia1"


def test_medio_conserva_su_id_y_enlace():
    imagen = {
        "id": "med1",
        "link": "https://api.ycloud.com/v2/x",
        "mime_type": "image/jpeg",
        "caption": "foto",
    }
    entrada = interpretar_ycloud(entrante(type="image", image=imagen, text=None))[0][0]
    assert entrada.tipo == "image" and entrada.contenido["image"]["id"] == "med1"


def test_respuesta_a_un_mensaje_conserva_el_contexto():
    entrada = interpretar_ycloud(entrante(context={"from": "+51969485100", "id": "wamid.OUT"}))[0][0]
    assert entrada.contenido["context"]["id"] == "wamid.OUT"


def test_sin_telefono_solo_bsuid_se_ignora():
    assert interpretar_ycloud(entrante(**{"from": None})) == ([], [], [])


def actualizacion(estado, **extra):
    carga = {
        "id": "y1",
        "wamid": "wamid.OUT1",
        "status": estado,
        "externalId": "01a0fe7c-0000-7000-8000-000000000001",
        "createTime": "2026-11-14T10:00:00Z",
        "sendTime": "2026-11-14T10:00:01Z",
        "deliverTime": "2026-11-14T10:00:02Z",
        "readTime": "2026-11-14T10:00:03Z",
    } | extra
    return {
        "id": "evt",
        "type": "whatsapp.message.updated",
        "apiVersion": "v2",
        "createTime": "2026-11-14T10:00:04Z",
        "whatsappMessage": carga,
    }


@pytest.mark.parametrize(("estado", "segundo"), [("sent", 1), ("delivered", 2), ("read", 3), ("failed", 0)])
def test_acuses_de_estado(estado, segundo):
    entradas, acuses, ecos = interpretar_ycloud(actualizacion(estado))
    assert entradas == [] and ecos == []
    (a,) = acuses
    assert a["estado"] == estado
    assert a["provider_id"] == "wamid.OUT1"
    assert a["cuenta_externa"] is None  # YCloud no repite el número: lo completa el endpoint
    assert a["payload"]["biz_opaque_callback_data"] == "01a0fe7c-0000-7000-8000-000000000001"
    assert a["timestamp"].tzinfo is not None
    if segundo:
        assert a["timestamp"].second == segundo


def test_acuse_con_numero_del_negocio_y_fallo_con_codigo():
    evento = actualizacion("failed", **{"from": "+51969485100", "errorCode": "131047"})
    (a,) = interpretar_ycloud(evento)[1]
    assert a["cuenta_externa"] == "51969485100"
    assert a["payload"]["errorCode"] == 131047


def test_estados_desconocidos_y_eventos_ajenos_se_ignoran():
    assert interpretar_ycloud(actualizacion("accepted")) == ([], [], [])
    assert interpretar_ycloud(actualizacion("estado_nuevo")) == ([], [], [])
    assert interpretar_ycloud({"id": "e", "type": "whatsapp.template.reviewed", "x": {}}) == ([], [], [])
    assert interpretar_ycloud({"id": "e", "type": "contact.created", "contact": {}}) == ([], [], [])
    assert interpretar_ycloud({"id": "e"}) == ([], [], [])
    # Eco de un Agente de Meta Business: no es coexistencia y el bot no lo usa.
    assert interpretar_ycloud(
        {"id": "e", "type": "whatsapp.echo_message.created", "whatsappMessage": {}}
    ) == (
        [],
        [],
        [],
    )


def test_eco_de_coexistencia():
    evento = {
        "id": "evt",
        "type": "whatsapp.smb.message.echoes",
        "apiVersion": "v2",
        "createTime": "2026-11-14T10:00:04Z",
        "whatsappMessage": {
            "id": "y2",
            "wamid": "wamid.ECO1",
            "from": "+51969485100",
            "to": "+51999999001",
            "type": "text",
            "text": {"body": "Te respondo yo"},
            "sendTime": "2026-11-14T10:00:00Z",
        },
    }
    entradas, acuses, ecos = interpretar_ycloud(evento)
    assert entradas == [] and acuses == []
    (eco,) = ecos
    assert eco.cuenta_externa == "51969485100"
    assert eco.destinatario == "51999999001"
    assert eco.texto == "Te respondo yo"
    assert eco.provider_message_id == "wamid.ECO1"
    assert eco.contenido["to"] == "51999999001"


@pytest.mark.parametrize(
    "malo",
    [
        {"id": "e", "type": "whatsapp.inbound_message.received"},
        {
            "id": "e",
            "type": "whatsapp.inbound_message.received",
            "whatsappInboundMessage": {"from": "+51999999001", "to": "+51969485100", "type": "text"},
        },
    ],
)
def test_evento_conocido_mal_formado_lanza_para_que_el_endpoint_responda_422(malo):
    with pytest.raises((ValueError, KeyError, TypeError)):
        interpretar_ycloud(malo)


def test_eco_con_forma_desconocida_se_ignora_sin_422():
    # La forma del eco de coexistencia no está documentada: si no calza se ignora, no se rechaza (un 422 haría
    # que YCloud reintente sin fin).
    evento = {
        "id": "evt",
        "type": "whatsapp.smb.message.echoes",
        "whatsappMessageEchoes": [{"message_id": "x", "recipient": "+51999999001"}],
    }
    assert interpretar_ycloud(evento) == ([], [], [])
