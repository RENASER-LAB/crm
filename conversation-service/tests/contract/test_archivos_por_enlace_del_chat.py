"""Spec 053: los archivos que manda el equipo desde el chat, del contrato al cuerpo de Meta y de YCloud."""

import httpx
import pytest
from pydantic import SecretStr, TypeAdapter, ValidationError

from renaser_conversacion.dominio.contratos import Contenido
from renaser_conversacion.infraestructura.meta import MetaCloud, canal_configurado, cuerpo_mensaje
from renaser_conversacion.infraestructura.ycloud import YCloud, cuerpo_ycloud
from renaser_conversacion.settings import Settings

ENLACE = "https://crm.example.pe/archivos/chat/01a0fe7c-0000-7000-8000-000000000007?exp=1&firma=ab"
ARCHIVO = "01a0fe7c-0000-7000-8000-000000000007"
ADAPTADOR = TypeAdapter(Contenido)


def envio(contenido):
    return {
        "id": "01a0fe7c-0000-7000-8000-000000000001",
        "interlocutor": "51999999001",
        "cuenta_externa": "51911111111",
        "contenido": contenido,
    }


def valido(**extra):
    return ADAPTADOR.validate_python({"type": "media", "link": ENLACE, **extra}).model_dump(mode="json")


def test_nota_de_voz_sale_con_voice_por_los_dos_proveedores():
    contenido = valido(kind="audio", voice=True, archivo_id=ARCHIVO)
    for cuerpo in (cuerpo_mensaje(envio(contenido)), cuerpo_ycloud(envio(contenido))):
        assert cuerpo["type"] == "audio"
        assert cuerpo["audio"] == {"link": ENLACE, "voice": True}


@pytest.mark.parametrize("kind", ["image", "video", "document"])
def test_solo_un_audio_puede_ser_nota_de_voz(kind):
    with pytest.raises(ValidationError):
        valido(kind=kind, voice=True)


def test_un_sticker_sale_solo_con_su_enlace_por_los_dos_proveedores():
    contenido = valido(kind="sticker", archivo_id=ARCHIVO)
    for cuerpo in (cuerpo_mensaje(envio(contenido)), cuerpo_ycloud(envio(contenido))):
        assert cuerpo["type"] == "sticker"
        assert cuerpo["sticker"] == {"link": ENLACE}


@pytest.mark.parametrize(
    "extra", [{"caption": "Hola"}, {"filename": "s.webp"}, {"voice": True}, {"archivo_id": None}]
)
def test_un_sticker_va_sin_pie_ni_nombre_ni_voz_y_solo_desde_el_chat(extra):
    with pytest.raises(ValidationError):
        valido(**({"kind": "sticker", "archivo_id": ARCHIVO} | extra))


def test_un_sticker_no_va_en_la_cabecera_de_una_plantilla():
    with pytest.raises(ValidationError):
        ADAPTADOR.validate_python(
            {
                "type": "template",
                "name": "x",
                "language": "es",
                "header_media": {"kind": "sticker", "link": ENLACE},
            }
        )


def test_el_archivo_id_se_guarda_pero_no_viaja_a_whatsapp():
    contenido = valido(kind="document", filename="guía.pdf", caption="Mira", archivo_id=ARCHIVO)
    assert contenido["archivo_id"] == ARCHIVO
    assert cuerpo_mensaje(envio(contenido))["document"] == {
        "link": ENLACE,
        "filename": "guía.pdf",
        "caption": "Mira",
    }


def test_un_medio_de_siempre_se_guarda_y_sale_igual_que_antes():
    """Bienvenida, material y difusión: sin los campos nuevos no aparece nada nuevo (ni en la huella)."""
    assert valido(kind="image", caption="Hola") == {
        "type": "media",
        "kind": "image",
        "link": ENLACE,
        "caption": "Hola",
    }
    assert cuerpo_mensaje(envio(valido(kind="audio")))["audio"] == {"link": ENLACE}


def test_voice_falso_o_un_archivo_id_que_no_es_v7_no_valen():
    with pytest.raises(ValidationError):
        valido(kind="audio", voice=False)
    with pytest.raises(ValidationError):
        valido(kind="image", archivo_id="5b9c1c39-3df0-4e0b-9d5e-3b0b8d3c7e11")


def test_el_canal_de_los_archivos_espera_mas_y_el_de_siempre_no_cambia():
    ajustes = Settings(
        _env_file=None,
        channel_mode="meta",
        meta_token=SecretStr("t"),
        ycloud_api_key=SecretStr("k"),
        meta_app_secret=SecretStr("s" * 32),
        meta_verify_token=SecretStr("v" * 32),
    )
    normal = canal_configurado(ajustes)
    lento = canal_configurado(ajustes, timeout_s=ajustes.archivo_timeout_s)
    assert (normal.meta.timeout, normal.ycloud.timeout) == (10, 10)
    assert (lento.meta.timeout, lento.ycloud.timeout) == (60, 60)
    vistos = []

    def responde(request):
        vistos.append(request.extensions["timeout"]["read"])
        return httpx.Response(200, json={"messages": [{"id": "wamid.1"}], "wamid": "wamid.1"})

    http = httpx.Client(transport=httpx.MockTransport(responde))
    contenido = envio(valido(kind="video", archivo_id=ARCHIVO))
    assert MetaCloud("t", "v21.0", http, 60).enviar(contenido) == "wamid.1"
    assert YCloud("k", "https://api.ycloud.com/v2", http, 60).enviar(contenido) == "wamid.1"
    assert vistos == [60, 60]


def test_la_reserva_de_un_archivo_supera_siempre_la_espera_del_canal():
    assert Settings(_env_file=None).archivo_lease_s > Settings(_env_file=None).archivo_timeout_s + 15
    with pytest.raises(ValidationError):
        Settings(_env_file=None, archivo_timeout_s=60, archivo_lease_s=70)
