"""Spec 048: los archivos de ensayo que sirve el bot en `channel_mode=fake` para las pruebas de pantalla."""

import asyncio

import pytest

from renaser_conversacion.infraestructura.medios import MEDIOS_DE_ENSAYO, CanalMediosFake, MedioNoDisponible


def test_el_canal_falso_sirve_la_imagen_de_ensayo_y_no_otra_cosa():
    canal = CanalMediosFake(dict(MEDIOS_DE_ENSAYO))
    imagen = asyncio.run(canal.descargar("111", "ensayo-imagen", 1000))
    assert imagen.mime == "image/png" and imagen.datos.startswith(b"\x89PNG")
    assert asyncio.run(canal.descargar("111", "ensayo-documento", 1000)).mime == "application/pdf"
    with pytest.raises(MedioNoDisponible):
        asyncio.run(canal.descargar("111", "borrado", 1000))
