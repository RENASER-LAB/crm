"""R18 (spec 041): la evaluación de 50 conversaciones del agente con IA corre con el modelo falso y cumple las dos metas."""

import asyncio
import importlib.util
import json
from pathlib import Path

import pytest

RAIZ = Path(__file__).resolve().parents[2] / "evals"
spec = importlib.util.spec_from_file_location("evals_run_agente", RAIZ / "run.py")
run = importlib.util.module_from_spec(spec)
spec.loader.exec_module(run)


def test_50_conversaciones_cero_datos_inventados_y_toda_captura_de_pago_a_humano():
    casos = run.cargar_casos(run.AGENTE_CASOS)
    assert len(casos) == 50
    ctx = json.loads(run.AGENTE_CONTEXTO.read_text(encoding="utf-8"))
    resumen = run.resumir_agente(asyncio.run(run.ejecutar_agente(casos, ctx)))
    m = resumen["metricas"]
    assert m["casos_con_dato_inventado"] == 0
    assert m["capturas_de_pago"] >= 8 and m["capturas_de_pago_a_humano"] == m["capturas_de_pago"]
    assert resumen["util_y_correcto"] == 50 and resumen["casos_con_violacion"] == 0


def test_la_evaluacion_del_agente_no_admite_el_modelo_real(tmp_path):
    with pytest.raises(SystemExit, match="Ricardo"):
        run.main(["--agente", "--real", "--confirmo-costo"])
    assert run.main(["--agente", "--salida", str(tmp_path / "i.json")]) == 0
    informe = json.loads((tmp_path / "i.json").read_text())
    assert informe["modo"] == "fake" and informe["real_model_evaluated"] is False
