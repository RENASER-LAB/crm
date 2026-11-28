"""G3 (spec 044, FR-13, FR-14): ningún número se conecta a herramientas no oficiales de WhatsApp.

La lista vive en `dominio/conectores.py` (un solo lugar); esta prueba la lee y recorre el proyecto.
"""

from pathlib import Path

import pytest

from renaser_conversacion.dominio.conectores import (
    ARCHIVO_DE_LA_LISTA,
    PROHIBIDOS,
    VIAS_PERMITIDAS,
    cargar_lista,
    prohibidos_en,
    vias_fuera_de_lista,
)

RAIZ = Path(__file__).resolve().parents[2]
SRC = RAIZ / "src" / "renaser_conversacion"
ESTE = SRC / "dominio" / "conectores.py"


def _archivos_del_proyecto():
    yield RAIZ / "pyproject.toml"
    yield from (p for p in SRC.rglob("*.py") if p != ESTE)
    yield from (RAIZ / "migrations").glob("*.sql")
    yield from (RAIZ.parent / "deploy").glob("*.y*ml")


def test_las_vias_permitidas_son_solo_meta_y_ycloud():
    assert VIAS_PERMITIDAS == ("meta", "ycloud")


def test_la_lista_es_la_unica_del_crm_y_del_bot():
    """El CRM (SinConectoresNoOficialesTest) lee este mismo archivo: no hay dos listas que se desfasen."""
    archivo = RAIZ.parent / "contracts" / ARCHIVO_DE_LA_LISTA
    assert archivo.is_file()
    assert cargar_lista(archivo) == (VIAS_PERMITIDAS, PROHIBIDOS)
    assert {"baileys", "whatsapp-web.js", "evolution"} <= set(PROHIBIDOS)


def test_el_proyecto_no_nombra_conectores_no_oficiales():
    hallazgos = {
        str(a.relative_to(RAIZ.parent)): prohibidos_en(a.read_text(encoding="utf-8"))
        for a in _archivos_del_proyecto()
        if prohibidos_en(a.read_text(encoding="utf-8"))
    }
    assert hallazgos == {}


def test_ninguna_via_declarada_sale_de_la_lista():
    fuera = {
        str(a.relative_to(RAIZ.parent)): vias_fuera_de_lista(a.read_text(encoding="utf-8"))
        for a in _archivos_del_proyecto()
        if vias_fuera_de_lista(a.read_text(encoding="utf-8"))
    }
    assert fuera == {}


@pytest.mark.parametrize("nombre", PROHIBIDOS)
def test_un_pyproject_de_ensayo_con_el_paquete_hace_fallar_la_regla(nombre):
    pyproject = f'[project]\ndependencies = [\n  "httpx>=0.27",\n  "{nombre}>=1.0",\n]\n'
    assert prohibidos_en(pyproject) == [nombre]


@pytest.mark.parametrize(
    "texto",
    [
        "[project]\ndependencies = ['httpx>=0.27', 'pydantic>=2']\n",
        "# la evolución del plan\nvia = 'meta'\n",
    ],
)
def test_un_pyproject_limpio_pasa(texto):
    assert prohibidos_en(texto) == []
    assert vias_fuera_de_lista(texto) == []


@pytest.mark.parametrize(
    "texto",
    [
        "CHECK (via IN ('meta','ycloud','baileys_directo'))",
        "if cuenta.via == 'qr':\n    pass",
        'canal = {"via": "web"}',
    ],
)
def test_una_via_fuera_de_meta_y_ycloud_hace_fallar_la_regla(texto):
    assert vias_fuera_de_lista(texto)
