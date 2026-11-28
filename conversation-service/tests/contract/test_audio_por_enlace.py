"""B-02 (spec 040, FR-14): el audio por enlace sale sin pie ni nombre; los demás medios no cambian."""

import pytest
from pydantic import TypeAdapter, ValidationError

from renaser_conversacion.dominio.contratos import Contenido
from renaser_conversacion.infraestructura.meta import cuerpo_mensaje
from renaser_conversacion.infraestructura.ycloud import cuerpo_ycloud

ENLACE = "https://crm.example.pe/archivos/bienvenida?clave=k&mime=audio%2Fogg&exp=1&firma=ab"
ADAPTADOR = TypeAdapter(Contenido)


def envio(contenido):
    return {
        "id": "01a0fe7c-0000-7000-8000-000000000001",
        "interlocutor": "51999999001",
        "cuenta_externa": "51911111111",
        "contenido": contenido,
    }


def test_un_audio_por_enlace_https_es_valido_y_sale_sin_pie_ni_nombre():
    contenido = ADAPTADOR.validate_python({"type": "media", "kind": "audio", "link": ENLACE}).model_dump(
        mode="json"
    )
    assert contenido == {"type": "media", "kind": "audio", "link": ENLACE}
    assert cuerpo_mensaje(envio(contenido))["audio"] == {"link": ENLACE}
    assert cuerpo_ycloud(envio(contenido))["audio"] == {"link": ENLACE}


@pytest.mark.parametrize(
    "extra", [{"caption": "Mi audio"}, {"filename": "audio.ogg"}, {"caption": "a", "filename": "a.ogg"}]
)
def test_un_audio_con_pie_o_con_nombre_es_invalido(extra):
    with pytest.raises(ValidationError):
        ADAPTADOR.validate_python({"type": "media", "kind": "audio", "link": ENLACE, **extra})


def test_un_audio_no_va_en_la_cabecera_de_una_plantilla():
    with pytest.raises(ValidationError):
        ADAPTADOR.validate_python(
            {
                "type": "template",
                "name": "x",
                "language": "es",
                "header_media": {"kind": "audio", "link": ENLACE},
            }
        )


def test_un_audio_con_enlace_http_o_un_tipo_desconocido_siguen_rechazados():
    for contenido in (
        {"type": "media", "kind": "audio", "link": "http://inseguro.pe/a.ogg"},
        {"type": "media", "kind": "sticker", "link": ENLACE},
    ):
        with pytest.raises(ValidationError):
            ADAPTADOR.validate_python(contenido)


@pytest.mark.parametrize(
    ("contenido", "esperado"),
    [
        (
            {"type": "media", "kind": "image", "link": ENLACE, "caption": "Foto"},
            {"link": ENLACE, "caption": "Foto"},
        ),
        (
            {"type": "media", "kind": "video", "link": ENLACE, "caption": "Video"},
            {"link": ENLACE, "caption": "Video"},
        ),
        (
            {"type": "media", "kind": "document", "link": ENLACE, "caption": "Ficha", "filename": "f.pdf"},
            {"link": ENLACE, "caption": "Ficha", "filename": "f.pdf"},
        ),
    ],
)
def test_imagen_video_y_documento_salen_igual_que_hoy(contenido, esperado):
    validado = ADAPTADOR.validate_python(contenido).model_dump(mode="json")
    assert cuerpo_mensaje(envio(validado))[contenido["kind"]] == esperado
    assert cuerpo_ycloud(envio(validado))[contenido["kind"]] == esperado
