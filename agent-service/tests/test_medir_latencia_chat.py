"""tools/medir_latencia_chat.py (spec 041, A-07): con el falso informa p50/p95, `saturado` y `timeout` para C = 1, 2, 3, 5 y 10,
sale ≠ 0 si el p95 con C = 3 pasa de 20 s y se niega a gastar cupo real sin confirmación. Sin red."""
from __future__ import annotations

import importlib.util
import json
from pathlib import Path

import pytest

RUTA = Path(__file__).resolve().parents[1] / "tools" / "medir_latencia_chat.py"


@pytest.fixture(scope="module")
def herramienta():
    spec = importlib.util.spec_from_file_location("medir_latencia_chat", RUTA)
    modulo = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(modulo)
    return modulo


def correr(herramienta, capsys, *args):
    codigo = herramienta.main([*args, "--json", "--escala", "0.01", "--repeticiones", "1"])
    salida = capsys.readouterr()
    correr.err = salida.err
    return codigo, json.loads(salida.out[salida.out.index("["):])


def test_informa_todas_las_concurrencias_y_las_tres_esperas(herramienta, capsys, monkeypatch):
    # El tiempo real se divide por la escala (0,01): en una máquina lenta 0,2 s de arranque ya son 20 s simulados y el p95
    # pasaba el límite. Aquí se prueba la forma del informe; que salga 1 al pasar el límite lo prueba otra prueba.
    monkeypatch.setattr(herramienta, "LIMITE_P95_S", float("inf"))
    codigo, filas = correr(herramienta, capsys)
    assert codigo == 0 and {f["c"] for f in filas} == {1, 2, 3, 5, 10} and {f["espera_s"] for f in filas} == {3, 8, 25}
    assert all({"p50_s", "p95_s", "max_s", "saturado_pct", "timeout_pct"} <= set(f) for f in filas)


def test_con_espera_de_25_s_el_modelo_pasa_el_tope_y_es_timeout(herramienta, capsys):
    _, filas = correr(herramienta, capsys, "--esperas", "25", "--concurrencias", "1")
    assert filas[0]["timeout_pct"] == 100.0 and filas[0]["con_respuesta_pct"] == 0.0


def test_con_mas_concurrencia_de_la_que_cabe_hay_saturado(herramienta, capsys):
    _, filas = correr(herramienta, capsys, "--esperas", "8", "--concurrencias", "10")
    assert filas[0]["saturado_pct"] > 0 and filas[0]["con_respuesta_pct"] > 0


def test_sale_distinto_de_cero_si_el_p95_con_c3_pasa_de_20_s(herramienta, capsys, monkeypatch):
    monkeypatch.setattr(herramienta, "LIMITE_P95_S", 1.0)
    codigo, _ = correr(herramienta, capsys, "--esperas", "8", "--concurrencias", "3")
    assert codigo == 1 and "FALLA" in correr.err


def test_el_modelo_real_no_corre_sin_confirmar_el_costo(herramienta, capsys):
    assert herramienta.main(["--real"]) == 2
    assert "--confirmo-costo" in capsys.readouterr().err


def test_percentil_por_rango_mas_cercano(herramienta):
    assert herramienta.percentil([1, 2, 3, 4, 5, 6, 7, 8, 9, 10], 50) == 5
    assert herramienta.percentil([1, 2, 3, 4, 5, 6, 7, 8, 9, 10], 95) == 10 and herramienta.percentil([], 95) == 0.0
