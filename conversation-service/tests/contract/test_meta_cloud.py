"""T047: adaptador real de Cloud API probado contra un transporte simulado; nunca llama a Meta."""

import json

import httpx
import pytest
from conftest import entrada
from pydantic import SecretStr

from renaser_conversacion.dominio.modelos import Propuesta, ahora
from renaser_conversacion.infraestructura.meta import (
    MetaCloud,
    MetaFake,
    RechazoCanal,
    canal_configurado,
    cuerpo_mensaje,
)
from renaser_conversacion.settings import Settings
from renaser_conversacion.workers.cola import Cola
from renaser_conversacion.workers.envios import Despachador


def canal(manejador):
    return MetaCloud("token-de-prueba", "v21.0", httpx.Client(transport=httpx.MockTransport(manejador)))


def envio(contenido, **extra):
    return {"id": "01a0fe7c-0000-7000-8000-000000000001", "interlocutor": "51999999001",
            "cuenta_externa": "111", "contenido": contenido} | extra  # fmt: skip


def test_cuerpos_por_tipo_sin_urls_y_con_referencia_de_conciliacion():
    texto = cuerpo_mensaje(envio({"type": "text", "body": "Hola"}))
    assert texto["text"] == {"body": "Hola", "preview_url": False}
    assert texto["biz_opaque_callback_data"] == "01a0fe7c-0000-7000-8000-000000000001"
    plantilla = cuerpo_mensaje(
        envio(
            {
                "type": "template",
                "name": "recordatorio",
                "language": "es",
                "variables": {"2": "b", "1": "a", "10": "j"},
            }
        )
    )
    assert [p["text"] for p in plantilla["template"]["components"][0]["parameters"]] == ["a", "b", "j"]
    botones = cuerpo_mensaje(
        envio({"type": "interactive", "body": "¿Te inscribo?", "buttons": [{"id": "si", "title": "Sí"}]})
    )
    assert botones["interactive"]["action"]["buttons"][0] == {
        "type": "reply",
        "reply": {"id": "si", "title": "Sí"},
    }
    imagen = cuerpo_mensaje(
        envio({"type": "image", "private_media_id": "x", "caption": "Tu entrada"}), "MEDIA9"
    )
    assert imagen["image"] == {"id": "MEDIA9", "caption": "Tu entrada"} and "link" not in json.dumps(imagen)


ENLACE = "https://crm.example.pe/archivos/bienvenida?clave=k&mime=video%2Fmp4&exp=1&firma=ab"


def test_bienvenida_por_enlace_firmado_libre_y_en_cabecera_de_plantilla():
    video = cuerpo_mensaje(envio({"type": "media", "kind": "video", "link": ENLACE, "caption": "¡Hola!"}))
    assert video["type"] == "video"
    assert video["video"] == {"link": ENLACE, "caption": "¡Hola!"}
    guia = cuerpo_mensaje(envio({"type": "media", "kind": "document", "link": ENLACE, "filename": "g.pdf"}))
    assert guia["document"] == {"link": ENLACE, "filename": "g.pdf"}
    plantilla = cuerpo_mensaje(
        envio(
            {
                "type": "template",
                "name": "bienvenida_video",
                "language": "es",
                "variables": {"1": "Ana"},
                "header_media": {"kind": "video", "link": ENLACE},
            }
        )
    )
    cabecera, cuerpo = plantilla["template"]["components"]
    assert cabecera == {"type": "header", "parameters": [{"type": "video", "video": {"link": ENLACE}}]}
    assert cuerpo["parameters"] == [{"type": "text", "text": "Ana"}]


@pytest.mark.parametrize(
    "contenido",
    [
        {"type": "media", "kind": "video", "link": "http://inseguro.pe/v.mp4"},
        {"type": "media", "kind": "sticker", "link": ENLACE},
        {"type": "media", "kind": "image", "link": ENLACE, "filename": "no.png"},
        {
            "type": "template",
            "name": "x",
            "language": "es",
            "header_media": {"kind": "image", "link": ENLACE},
            "header_image": {"private_media_id": "01a0fe7c-0000-7000-8000-000000000009", "sha256": "a" * 64},
        },
    ],
)
def test_el_contrato_rechaza_medios_que_whatsapp_no_aceptaria(contenido):
    from pydantic import TypeAdapter, ValidationError

    from renaser_conversacion.dominio.contratos import Contenido

    with pytest.raises(ValidationError):
        TypeAdapter(Contenido).validate_python(contenido)


def test_acepta_y_devuelve_wamid():
    vistos = []

    def manejador(request):
        vistos.append(request)
        return httpx.Response(200, json={"messages": [{"id": "wamid.ABC"}]})

    assert canal(manejador).enviar(envio({"type": "text", "body": "Hola"})) == "wamid.ABC"
    assert vistos[0].url.path == "/v21.0/111/messages"
    assert vistos[0].headers["authorization"] == "Bearer token-de-prueba"


@pytest.mark.parametrize(
    ("codigo", "motivo"),
    [
        (131047, "ventana_24h_cerrada"),
        (132001, "plantilla_inexistente"),
        (131052, "archivo_no_descargado"),
        (131053, "archivo_no_aceptado"),
    ],
)
def test_rechazo_definitivo(codigo, motivo):
    def manejador(request):
        return httpx.Response(400, json={"error": {"code": codigo, "message": "x"}})

    with pytest.raises(RechazoCanal) as error:
        canal(manejador).enviar(envio({"type": "text", "body": "Hola"}))
    assert error.value.motivo == motivo


@pytest.mark.parametrize(
    "respuesta", [httpx.Response(500), httpx.Response(200, json={}), httpx.Response(400, json={})]
)
def test_resultado_no_concluyente_no_es_rechazo(respuesta):
    with pytest.raises(Exception) as error:
        canal(lambda request: respuesta).enviar(envio({"type": "text", "body": "Hola"}))
    assert not isinstance(error.value, RechazoCanal)


def test_imagen_se_sube_como_bytes_y_se_envia_por_id():
    rutas = []

    def manejador(request):
        rutas.append(request.url.path)
        if request.url.path.endswith("/media"):
            assert b"\x89PNG" in request.content
            return httpx.Response(200, json={"id": "MEDIA1"})
        assert json.loads(request.content)["image"]["id"] == "MEDIA1"
        return httpx.Response(200, json={"messages": [{"id": "wamid.IMG"}]})

    medio = {"id": "m1", "mime": "image/png", "contenido": b"\x89PNG\r\n\x1a\nresto"}
    resultado = canal(manejador).enviar(envio({"type": "image", "private_media_id": "m1"}, medio=medio))
    assert resultado == "wamid.IMG" and rutas == ["/v21.0/111/media", "/v21.0/111/messages"]


def test_configuracion_apagada_por_defecto_y_validada():
    assert isinstance(canal_configurado(Settings(_env_file=None)), MetaFake)
    with pytest.raises(ValueError):
        Settings(_env_file=None, channel_mode="meta")  # sin token
    with pytest.raises(ValueError):
        Settings(_env_file=None, meta_token=SecretStr("t"))  # token sin modo meta
    real = Settings(
        _env_file=None,
        channel_mode="meta",
        meta_token=SecretStr("t"),
        meta_app_secret=SecretStr("secreto-real"),
    )
    # El canal real elige por número (Meta directo o YCloud); sin clave de YCloud solo queda Meta.
    assert isinstance(canal_configurado(real).meta, MetaCloud)
    assert canal_configurado(real).ycloud is None


def test_rechazo_marca_rechazado_e_incierto_se_concilia_por_acuse(almacen, cuenta):
    almacen.ingresar([entrada()])
    cola = Cola(almacen)
    assert cola.completar(cola.tomar(), Propuesta(respuesta="Respuesta"), "fake")

    class Rechaza:
        def enviar(self, envio):
            raise RechazoCanal("ventana_24h_cerrada")

    assert Despachador(almacen, Rechaza()).una_vez()
    with almacen.conexion() as conn:
        assert conn.execute("SELECT estado,motivo FROM envio").fetchone() == {
            "estado": "RECHAZADO",
            "motivo": "ventana_24h_cerrada",
        }
    almacen.ingresar([entrada("m2", texto="hola de nuevo")])
    assert cola.completar(cola.tomar(), Propuesta(respuesta="Otra"), "fake")
    assert Despachador(almacen, MetaFake(fallar=True)).una_vez()
    with almacen.conexion() as conn:
        incierto = conn.execute("SELECT id,estado FROM envio WHERE estado='INCIERTO'").fetchone()
    assert incierto
    # Llega el acuse de Meta con la referencia del envío: se concilia sin repetirlo.
    estado = {"id": "wamid.CONC", "status": "delivered", "timestamp": str(int(ahora().timestamp())),
              "recipient_id": "51999999001", "biz_opaque_callback_data": str(incierto["id"])}  # fmt: skip
    almacen.ingresar(
        [],
        [{"cuenta_externa": "111", "provider_id": "wamid.CONC", "estado": "delivered", "timestamp": ahora(),
          "payload": estado}],
        ["111"],
    )  # fmt: skip
    with almacen.conexion() as conn:
        fila = conn.execute(
            "SELECT estado,provider_id,delivery,motivo FROM envio WHERE id=%s", (incierto["id"],)
        ).fetchone()
    assert fila == {"estado": "ACEPTADO", "provider_id": "wamid.CONC", "delivery": "delivered",
                    "motivo": "conciliado_por_acuse"}  # fmt: skip


def test_lista_interactiva_una_seccion_con_descripciones_opcionales():
    lista = cuerpo_mensaje(
        envio(
            {
                "type": "interactive",
                "body": "¿Qué necesitas?",
                "button_text": "Ver opciones",
                "rows": [
                    {"id": "horario", "title": "Horario"},
                    {"id": "lugar", "title": "Lugar", "description": "Cómo llegar"},
                ],
            }
        )
    )
    assert lista["interactive"]["type"] == "list"
    assert lista["interactive"]["action"] == {
        "button": "Ver opciones",
        "sections": [
            {
                "rows": [
                    {"id": "horario", "title": "Horario"},
                    {"id": "lugar", "title": "Lugar", "description": "Cómo llegar"},
                ]
            }
        ],
    }


def test_plantilla_con_cabecera_sube_la_imagen_y_la_referencia_por_id():
    rutas = []

    def manejador(request):
        rutas.append(request.url.path)
        if request.url.path.endswith("/media"):
            assert b"\x89PNG" in request.content
            return httpx.Response(200, json={"id": "MEDIA2"})
        plantilla = json.loads(request.content)["template"]
        assert plantilla["components"][0] == {
            "type": "header",
            "parameters": [{"type": "image", "image": {"id": "MEDIA2"}}],
        }
        assert plantilla["components"][1]["type"] == "body"
        return httpx.Response(200, json={"messages": [{"id": "wamid.QR"}]})

    medio = {"id": "m2", "mime": "image/png", "contenido": b"\x89PNG\r\n\x1a\nresto"}
    contenido = {
        "type": "template",
        "name": "entrada_evento",
        "language": "es",
        "variables": {"1": "Rosa"},
        "header_image": {"private_media_id": "m2", "sha256": "0" * 64},
    }
    assert canal(manejador).enviar(envio(contenido, medio=medio)) == "wamid.QR"
    assert rutas == ["/v21.0/111/media", "/v21.0/111/messages"]
    # Sin el medio resuelto no se manda la plantilla a medias.
    with pytest.raises(RechazoCanal):
        canal(manejador).enviar(envio(contenido))


def test_cada_envio_usa_el_token_de_su_numero_o_el_global():
    autorizaciones = []

    def manejador(request: httpx.Request):
        autorizaciones.append(request.headers["authorization"])
        return httpx.Response(200, json={"messages": [{"id": "wamid.1"}]})

    meta = canal(manejador)
    meta.enviar(envio({"type": "text", "body": "Hola"}))
    meta.enviar(envio({"type": "text", "body": "Hola"}, token="token-de-kelin"))
    assert autorizaciones == ["Bearer token-de-prueba", "Bearer token-de-kelin"]


def test_la_imagen_se_sube_con_el_token_del_numero():
    autorizaciones = []

    def manejador(request: httpx.Request):
        autorizaciones.append((request.url.path, request.headers["authorization"]))
        if request.url.path.endswith("/media"):
            return httpx.Response(200, json={"id": "MEDIA1"})
        return httpx.Response(200, json={"messages": [{"id": "wamid.1"}]})

    medio = {"id": "m1", "mime": "image/png", "contenido": b"png"}
    canal(manejador).enviar(
        envio({"type": "image", "private_media_id": "m1"}, token="token-de-kelin", medio=medio)
    )
    assert {a for _, a in autorizaciones} == {"Bearer token-de-kelin"}
