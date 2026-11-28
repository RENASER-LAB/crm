"""A-03 (spec 043): las rutas del coach coinciden con el contrato publicado y /health no muestra claves."""
from __future__ import annotations

from pathlib import Path

import pytest
import yaml

from .ayuda_conversacion import ajustes, servicio

pytestmark = pytest.mark.anyio

CONTRATO = Path(__file__).resolve().parents[2] / "contracts" / "openapi-agent.yaml"
RUTAS = ("/agent/coach/calificar", "/agent/coach/informe")


@pytest.fixture
def anyio_backend():
    return "asyncio"


async def test_las_rutas_del_coach_estan_en_la_app_y_en_el_contrato():
    publicado = yaml.safe_load(CONTRATO.read_text())["paths"]
    async with servicio() as (_, app):
        for ruta in RUTAS:
            assert ruta in app.openapi()["paths"] and ruta in publicado
            assert set(app.openapi()["paths"][ruta]) == set(publicado[ruta]) == {"post"}


async def test_health_no_muestra_claves_ni_tokens():
    settings = ajustes(OPENAI_API_KEY="sk-secreta-de-prueba", AGENTE_CHAT_RESPALDO_CLAVE=False)
    async with servicio(settings) as (c, _):
        cuerpo = (await c.get("/health")).text
    assert "sk-secreta-de-prueba" not in cuerpo and "secreto-de-prueba" not in cuerpo
