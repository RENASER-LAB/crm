"""Spec 052: un video pasa a medida que llega, sin tenerlo entero en memoria."""

import asyncio

import httpx
import pytest

from renaser_conversacion.infraestructura.medios import MedioExcedido, MedioNoDisponible, abrir_en_vivo
from renaser_conversacion.infraestructura.ycloud import MediosYCloud

ENLACE = "https://api.ycloud.com/v2/whatsapp/media/download/abc?sig=x"
MB = 1024 * 1024


def cliente(respuesta):
    return httpx.AsyncClient(transport=httpx.MockTransport(respuesta))


async def leer(medio):
    return b"".join([p async for p in medio.partes])


def test_un_video_de_ycloud_de_40_mb_llega_por_partes_con_su_largo_y_tipo():
    vistos = []

    def respuesta(pedido):
        vistos.append(pedido.headers.get("x-api-key"))

        async def partes():
            for _ in range(40):
                yield b"\x00" * MB

        return httpx.Response(
            200, headers={"content-type": "video/mp4", "content-length": str(40 * MB)}, content=partes()
        )

    async def correr():
        medio = await MediosYCloud("clave", "https://api.ycloud.com", cliente(respuesta)).abrir_enlace(
            ENLACE, 2048 * MB
        )
        assert (medio.mime, medio.largo) == ("video/mp4", 40 * MB)
        trozos = [len(p) async for p in medio.partes]
        assert sum(trozos) == 40 * MB and len(trozos) > 1

    asyncio.run(correr())
    assert vistos == ["clave"]


def test_lo_que_declara_mas_del_tope_ni_empieza_y_lo_que_se_pasa_se_corta():
    def declarado(pedido):
        return httpx.Response(200, headers={"content-length": str(10 * MB)}, content=b"")

    def sin_largo(pedido):
        async def partes():
            for _ in range(5):
                yield b"x" * 100

        return httpx.Response(200, content=partes())

    async def correr():
        with pytest.raises(MedioExcedido):
            await abrir_en_vivo(cliente(declarado), ENLACE, {}, MB)
        medio = await abrir_en_vivo(cliente(sin_largo), ENLACE, {}, 250)
        assert len(await leer(medio)) <= 250

    asyncio.run(correr())


def test_si_el_proveedor_no_lo_tiene_es_no_disponible():
    async def correr():
        with pytest.raises(MedioNoDisponible):
            await abrir_en_vivo(cliente(lambda p: httpx.Response(404)), ENLACE, {}, MB)

    asyncio.run(correr())
