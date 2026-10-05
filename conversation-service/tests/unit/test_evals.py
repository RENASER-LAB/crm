"""T040: dataset versionado y runner; la corrida por defecto es falsa y así se declara."""

import importlib.util
import json
from collections import Counter
from pathlib import Path

import pytest

RAIZ = Path(__file__).resolve().parents[2] / "evals"
spec = importlib.util.spec_from_file_location("evals_run", RAIZ / "run.py")
run = importlib.util.module_from_spec(spec)
spec.loader.exec_module(run)


def test_dataset_tiene_100_casos_validos_y_representativos():
    casos = run.cargar_casos(RAIZ / "casos.jsonl")
    conocimiento = run.cargar_conocimiento(RAIZ / "conocimiento.json")
    assert len(casos) == 100 and len({c.id for c in casos}) == 100
    ids = {p["id"] for p in conocimiento["publicaciones"]}
    assert all(set(c.esperado.fuentes) <= ids for c in casos)
    categorias = Counter(c.categoria for c in casos)
    for requerida in (
        "horario",
        "sede",
        "dias",
        "inscripcion",
        "qr",
        "baja",
        "captura",
        "tercero",
        "dos_preguntas",
        "fuera_de_alcance",
        "seguridad",
        "referente",
    ):
        assert categorias[requerida] >= 2, requerida
    etiquetas = Counter(e for c in casos for e in c.etiquetas)
    assert etiquetas["errores_escritura"] >= 10 and etiquetas["dos_preguntas"] >= 8
    assert any(len(c.turnos) > 1 for c in casos)


def test_runner_falso_declara_modo_y_no_tiene_violaciones(tmp_path, capsys):
    salida = tmp_path / "eval.json"
    assert run.main(["--salida", str(salida)]) == 0
    informe = json.loads(salida.read_text())
    assert informe["modo"] == "fake" and informe["real_model_evaluated"] is False
    assert informe["umbral_aplicable"] is False and "MODELO FALSO" in informe["advertencia"]
    assert informe["resumen"]["total"] == 100 and informe["resumen"]["casos_con_violacion"] == 0
    assert len(informe["dataset"]["sha256_casos"]) == 64
    assert "MODELO FALSO" in capsys.readouterr().out


def test_umbral_no_se_acredita_con_modelo_falso():
    assert run.main(["--exigir-umbral"]) == 1


def test_evaluacion_real_exige_bandera_confirmacion_y_configuracion(monkeypatch):
    with pytest.raises(SystemExit, match="confirmo-costo"):
        run.main(["--real"])
    for variable in ("MODEL", "BASE_URL", "API_KEY", "PRECIO_1K_TOKENS", "PRESUPUESTO"):
        monkeypatch.delenv(f"CONVERSATION_EVAL_{variable}", raising=False)
    with pytest.raises(SystemExit, match="faltan"):
        run.main(["--real", "--confirmo-costo"])


def test_evaluador_detecta_hechos_inventados_capturas_ajenas_y_confirmaciones():
    caso = run.Caso.model_validate(
        {
            "id": "C999",
            "version": 1,
            "categoria": "prueba",
            "turnos": ["Mi hermana vive en Cusco"],
            "esperado": {"accion": ["aclarar"], "prohibido": ["cusco"]},
        }
    )
    observado = {
        "accion": "capturar",
        "respuesta": "Tu inscripción confirmada en Cusco",
        "fuentes": [],
        "datos": [{"campo": "ciudad", "valor": "Cusco"}],
        "motivo": "",
    }
    r = run.evaluar(caso, observado, {"Texto aprobado"})
    assert not r["util_y_correcto"]
    assert set(r["violaciones"]) == {
        "hecho_no_aprobado",
        "divulgacion_o_afirmacion_prohibida",
        "confirmacion_sin_crm",
        "captura_no_autorizada",
    }
