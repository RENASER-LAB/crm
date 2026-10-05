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


def test_acepta_y_devuelve_wamid():
    vistos = []

    def manejador(request):
        vistos.append(request)
        return httpx.Response(200, json={"messages": [{"id": "wamid.ABC"}]})

    assert canal(manejador).enviar(envio({"type": "text", "body": "Hola"})) == "wamid.ABC"
    assert vistos[0].url.path == "/v21.0/111/messages"
    assert vistos[0].headers["authorization"] == "Bearer token-de-prueba"


@pytest.mark.parametrize(
    ("codigo", "motivo"), [(131047, "ventana_24h_cerrada"), (132001, "plantilla_inexistente")]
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
    assert isinstance(canal_configurado(real), MetaCloud)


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
