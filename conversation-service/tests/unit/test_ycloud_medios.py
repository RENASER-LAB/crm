"""Spec 051: lo que entra por un número de YCloud se baja de su enlace, con la clave en la cabecera."""

import httpx
import pytest

from renaser_conversacion.infraestructura.medios import MedioExcedido, MedioNoDisponible
from renaser_conversacion.infraestructura.ycloud import MediosYCloud

CLAVE = "clave-ycloud-secreta"
ENLACE = "https://api.ycloud.com/v2/whatsapp/media/download/592623615738103?sig=s&payload=p"


def medios(manejador):
    http = httpx.AsyncClient(transport=httpx.MockTransport(manejador))
    return MediosYCloud(CLAVE, "https://api.ycloud.com/v2", http)


async def test_baja_los_bytes_con_la_clave_solo_en_la_cabecera():
    vistos = []

    def manejador(pedido):
        vistos.append(pedido)
        return httpx.Response(200, content=b"%PDF-1.7", headers={"content-type": "application/pdf"})

    medio = await medios(manejador).descargar_enlace(ENLACE, 1024)
    assert (medio.datos, medio.mime) == (b"%PDF-1.7", "application/pdf")
    assert vistos[0].headers["X-API-Key"] == CLAVE and CLAVE not in str(vistos[0].url)


@pytest.mark.parametrize(
    "enlace",
    [
        "http://api.ycloud.com/v2/whatsapp/media/download/1",
        "https://otro.com/v2/whatsapp/media/download/1",
        "https://api.ycloud.com.otro.com/v2/whatsapp/media/download/1",
        "https://api.ycloud.com:8443/v2/whatsapp/media/download/1",
        "https://usuario@api.ycloud.com/v2/whatsapp/media/download/1",
        "https://api.ycloud.com/v2/whatsapp/messages/sendDirectly",
        "https://api.ycloud.com/v2/whatsapp/media/download/../../messages",
        "no es un enlace",
        "",
    ],
)
async def test_un_enlace_que_no_es_de_medios_de_ycloud_no_se_pide(enlace):
    def manejador(pedido):
        raise AssertionError("no debía salir ningún pedido")

    with pytest.raises(MedioNoDisponible):
        await medios(manejador).descargar_enlace(enlace, 1024)


@pytest.mark.parametrize("estado", [301, 302, 404, 410, 403])
async def test_una_redireccion_o_un_error_es_no_disponible_y_no_se_sigue(estado):
    def manejador(pedido):
        return httpx.Response(estado, headers={"location": "https://otro.com/x"})

    with pytest.raises(MedioNoDisponible):
        await medios(manejador).descargar_enlace(ENLACE, 1024)


async def test_pasar_el_tope_corta_la_descarga():
    def manejador(pedido):
        return httpx.Response(200, content=b"x" * 2048, headers={"content-type": "image/png"})

    with pytest.raises(MedioExcedido):
        await medios(manejador).descargar_enlace(ENLACE, 1024)


async def test_una_caida_de_ycloud_sube_como_error_de_red():
    def manejador(pedido):
        raise httpx.ConnectError("caída")

    with pytest.raises(httpx.HTTPError):
        await medios(manejador).descargar_enlace(ENLACE, 1024)
