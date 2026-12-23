"""Canal de salida de YCloud probado contra un transporte simulado; nunca llama a YCloud ni a Meta."""

import json

import httpx
import pytest
from pydantic import SecretStr

from renaser_conversacion.infraestructura.meta import MetaFake, RechazoCanal, canal_configurado
from renaser_conversacion.infraestructura.ycloud import (
    SelectorWhatsApp,
    YCloud,
    codigo_whatsapp,
    cuerpo_ycloud,
    e164,
    ycloud_configurado,
)
from renaser_conversacion.settings import Settings

CLAVE = "clave-ycloud-SECRETA-de-prueba"
BASE = "https://api.ycloud.com/v2"


def canal(manejador):
    return YCloud(CLAVE, BASE, httpx.Client(transport=httpx.MockTransport(manejador)))


def envio(contenido, **extra):
    return {
        "id": "01a0fe7c-0000-7000-8000-000000000001",
        "interlocutor": "51999999001",
        "cuenta_externa": "51969485100",
        "via": "ycloud",
        "contenido": contenido,
    } | extra


def aceptado(peticion):
    return httpx.Response(200, json={"id": "y1", "wamid": "wamid.ABC", "status": "accepted"})


def test_e164():
    assert e164("51969485100") == "+51969485100"
    assert e164("+51 969 485 100") == "+51969485100"
    with pytest.raises(ValueError):
        e164("123")


def test_cuerpos_por_tipo_con_formato_de_ycloud():
    texto = cuerpo_ycloud(envio({"type": "text", "body": "Hola"}))
    assert texto == {
        "from": "+51969485100",
        "to": "+51999999001",
        "type": "text",
        "text": {"body": "Hola"},
        "externalId": "01a0fe7c-0000-7000-8000-000000000001",
    }
    plantilla = cuerpo_ycloud(
        envio(
            {
                "type": "template",
                "name": "recordatorio",
                "language": "es",
                "variables": {"2": "b", "1": "a"},
                "quick_replies": ["dia1"],
            }
        )
    )
    assert plantilla["template"]["name"] == "recordatorio"
    assert plantilla["template"]["language"] == {"code": "es"}
    assert plantilla["template"]["components"][0] == {
        "type": "body",
        "parameters": [{"type": "text", "text": "a"}, {"type": "text", "text": "b"}],
    }
    assert plantilla["template"]["components"][1]["sub_type"] == "quick_reply"
    botones = cuerpo_ycloud(
        envio({"type": "interactive", "body": "¿Cuál?", "buttons": [{"id": "a", "title": "Sí"}]})
    )
    assert botones["interactive"]["type"] == "button"
    assert botones["interactive"]["action"]["buttons"][0]["reply"] == {"id": "a", "title": "Sí"}
    lista = cuerpo_ycloud(
        envio(
            {
                "type": "interactive",
                "body": "Elige",
                "button_text": "Ver",
                "rows": [{"id": "1", "title": "Uno", "description": "d"}],
            }
        )
    )
    assert lista["interactive"]["type"] == "list"
    assert lista["interactive"]["action"]["sections"][0]["rows"][0]["description"] == "d"
    for cuerpo in (texto, plantilla, botones, lista):
        assert "messaging_product" not in cuerpo and "biz_opaque_callback_data" not in cuerpo


def test_envio_de_texto_usa_send_directly_y_devuelve_el_wamid():
    vistas = []

    def manejador(peticion):
        vistas.append(peticion)
        return aceptado(peticion)

    wamid = canal(manejador).enviar(envio({"type": "text", "body": "Hola"}))
    assert wamid == "wamid.ABC"
    peticion = vistas[0]
    assert str(peticion.url) == f"{BASE}/whatsapp/messages/sendDirectly"
    assert peticion.headers["X-API-Key"] == CLAVE
    assert "authorization" not in peticion.headers
    assert CLAVE not in str(peticion.url)
    assert json.loads(peticion.content)["from"] == "+51969485100"


def test_imagen_privada_se_sube_y_se_envia_por_id():
    vistas = []

    def manejador(peticion):
        vistas.append(peticion)
        if peticion.url.path.endswith("/upload"):
            return httpx.Response(200, json={"id": "media-9"})
        return aceptado(peticion)

    medio = {"id": "m1", "mime": "image/png", "contenido": b"\x89PNG"}
    canal(manejador).enviar(
        envio({"type": "image", "private_media_id": "m1", "caption": "Tu entrada"}, medio=medio)
    )
    assert vistas[0].url.raw_path == b"/v2/whatsapp/media/%2B51969485100/upload"
    assert vistas[0].headers["X-API-Key"] == CLAVE
    cuerpo = json.loads(vistas[1].content)
    assert cuerpo["image"] == {"id": "media-9", "caption": "Tu entrada"}


def test_imagen_sin_medio_resuelto_se_rechaza_sin_llamar():
    def manejador(peticion):
        raise AssertionError("no debía llamar")

    with pytest.raises(RechazoCanal) as exc:
        canal(manejador).enviar(envio({"type": "image", "private_media_id": "m1"}))
    assert exc.value.motivo == "medio_no_disponible"


@pytest.mark.parametrize(
    ("estado", "cuerpo", "motivo"),
    [
        (400, {"error": {"whatsappApiError": {"code": 131047}}}, "ventana_24h_cerrada"),
        (400, {"error": {"whatsappApiError": {"code": 131053}}}, "archivo_no_aceptado"),
        (400, {"whatsappApiError": {"code": 132001}}, "plantilla_inexistente"),
        (422, {"error": {"code": "X"}}, "ycloud_rechazo"),
        (401, {"error": {"code": "UNAUTHORIZED"}}, "ycloud_credencial_invalida"),
        (403, {}, "ycloud_credencial_invalida"),
    ],
)
def test_rechazos_definitivos(estado, cuerpo, motivo):
    with pytest.raises(RechazoCanal) as exc:
        canal(lambda p: httpx.Response(estado, json=cuerpo)).enviar(envio({"type": "text", "body": "x"}))
    assert exc.value.motivo == motivo


@pytest.mark.parametrize("estado", [408, 429, 500, 502, 503])
def test_resultado_incierto_no_es_rechazo(estado):
    with pytest.raises(RuntimeError) as exc:
        canal(lambda p: httpx.Response(estado, text="boom")).enviar(envio({"type": "text", "body": "x"}))
    assert not isinstance(exc.value, RechazoCanal)


def test_sin_wamid_o_con_timeout_es_incierto():
    with pytest.raises(RuntimeError):
        canal(lambda p: httpx.Response(200, json={"id": "y1"})).enviar(envio({"type": "text", "body": "x"}))

    def agota(peticion):
        raise httpx.ReadTimeout("lento", request=peticion)

    with pytest.raises(httpx.ReadTimeout):
        canal(agota).enviar(envio({"type": "text", "body": "x"}))


def test_estado_failed_en_la_respuesta_es_rechazo():
    cuerpo = {"id": "y1", "status": "failed", "errorCode": "132001"}
    with pytest.raises(RechazoCanal) as exc:
        canal(lambda p: httpx.Response(200, json=cuerpo)).enviar(envio({"type": "text", "body": "x"}))
    assert exc.value.motivo == "plantilla_inexistente"


def test_la_clave_nunca_aparece_en_los_errores():
    respuestas = [
        httpx.Response(401, json={"echo": CLAVE}),
        httpx.Response(400, text=f"mala peticion {CLAVE}"),
        httpx.Response(500, text=CLAVE),
    ]
    for respuesta in respuestas:
        with pytest.raises(Exception) as exc:
            canal(lambda p, r=respuesta: r).enviar(envio({"type": "text", "body": "x"}))
        assert CLAVE not in str(exc.value) and CLAVE not in repr(exc.value)
    assert CLAVE not in repr(YCloud(CLAVE, BASE, httpx.Client()).__dict__.get("base_url"))


def test_codigo_whatsapp():
    assert codigo_whatsapp({"errorCode": "131047"}) == 131047
    assert codigo_whatsapp({"whatsappApiError": {"code": 132001}}) == 132001
    assert codigo_whatsapp({"error": {"whatsappApiError": {"code": 100}}}) == 100
    assert codigo_whatsapp({"errorCode": "NOPE"}) is None
    assert codigo_whatsapp(None) is None


def test_constructor_exige_clave_y_https():
    with pytest.raises(ValueError):
        YCloud("", BASE, httpx.Client())
    with pytest.raises(ValueError):
        YCloud(CLAVE, "http://api.ycloud.com/v2", httpx.Client())


# --- Selección por número ---------------------------------------------------------------------------


class Anota:
    def __init__(self, id_):
        self.id, self.vistos = id_, []

    def enviar(self, envio):
        self.vistos.append(envio)
        return self.id


def test_el_selector_respeta_la_via_de_la_cuenta():
    meta, ycloud = Anota("de-meta"), Anota("de-ycloud")
    selector = SelectorWhatsApp(meta, ycloud)
    assert selector.enviar({"via": "meta"}) == "de-meta"
    assert selector.enviar({}) == "de-meta"  # sin via: el comportamiento de siempre
    assert selector.enviar({"via": "ycloud"}) == "de-ycloud"
    assert len(meta.vistos) == 2 and len(ycloud.vistos) == 1


def test_cuenta_ycloud_sin_clave_falla_claro_y_no_cae_a_meta():
    meta = Anota("de-meta")
    with pytest.raises(RechazoCanal) as exc:
        SelectorWhatsApp(meta, None).enviar({"via": "ycloud"})
    assert exc.value.motivo == "ycloud_no_configurado"
    assert meta.vistos == []
    with pytest.raises(RechazoCanal) as exc:
        SelectorWhatsApp(meta, None).enviar({"via": "otra"})
    assert exc.value.motivo == "via_desconocida"


def test_canal_configurado():
    assert isinstance(canal_configurado(Settings(channel_mode="fake")), MetaFake)
    base = {"channel_mode": "meta", "meta_token": SecretStr("t"), "meta_app_secret": SecretStr("s")}
    sin_clave = canal_configurado(Settings(**base))
    assert isinstance(sin_clave, SelectorWhatsApp) and sin_clave.ycloud is None
    con_clave = canal_configurado(Settings(**base, ycloud_api_key=SecretStr(CLAVE)))
    assert isinstance(con_clave.ycloud, YCloud)
    assert ycloud_configurado(Settings()) is None
