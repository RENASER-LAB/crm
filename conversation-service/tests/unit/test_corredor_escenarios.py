"""T035/T036: la suite de recorridos y el corredor de escenarios (sin base, sin red, sin modelo)."""

import importlib.util
import json
import re
import sys
from contextlib import contextmanager
from pathlib import Path

import pytest
from specs_util import recurso_spec

RAIZ = Path(__file__).resolve().parents[2]
CONTRATOS = recurso_spec("012-flujos-por-campana/contracts")


def cargar(nombre, ruta):
    spec = importlib.util.spec_from_file_location(nombre, ruta)
    modulo = importlib.util.module_from_spec(spec)
    sys.modules[nombre] = modulo
    spec.loader.exec_module(modulo)
    return modulo


rb = cargar("evals_rubrica", RAIZ / "evals/rubrica.py")
corredor = cargar("corredor_escenarios", RAIZ / "tools/escenarios_whatsapp.py")
SUITE = json.loads((RAIZ / "evals/escenarios-recorridos.json").read_text())["escenarios"]
FACTS = {"precios": [150], "cupos": [25], "fechas": ["2026-11-27"]}


def test_suite_de_recorridos_es_valida_y_variada():
    assert 28 <= len(SUITE) <= 50  # cabe en una corrida con modelo (SC-007)
    assert len({e["id"] for e in SUITE}) == len(SUITE)
    for e in SUITE:
        assert {"id", "categoria", "pasos", "atencion", "baja"} <= set(e), e["id"]
        for v in e.get("vetos", []):
            assert v in rb.VETOS
        esperado = e.get("estado_crm_esperado")
        for estado in esperado.values() if isinstance(esperado, dict) else [esperado]:
            if estado:
                assert any(estado in o for o in rb.ORDEN_ESTADOS.values()), e["id"]
        if e["baja"]:
            assert any(p.get("baja") for p in e["pasos"]), e["id"]
    categorias = {e["categoria"] for e in SUITE}
    assert {"cruce", "sin_codigo", "estados", "baja", "versiones", "veracidad", "calendario"} <= categorias


def test_definiciones_de_la_suite_cumplen_el_esquema_del_contrato():
    jsonschema = pytest.importorskip("jsonschema")
    esquema = json.loads((CONTRATOS / "recorrido-definicion.schema.json").read_text())
    for e in SUITE:
        for camp in e.get("siembra", {}).get("campanas", []):
            if "definicion" in camp:  # una campaña publicada sin recorrido propio no la trae
                jsonschema.validate(camp["definicion"], esquema)


def test_las_claves_de_los_mensajes_existen_en_la_siembra():
    for e in SUITE:
        claves = {c["clave"] for c in e.get("siembra", {}).get("campanas", [])}
        for p in e["pasos"]:
            for k in re.findall(r"\{([A-Z])(?:\.codigo)?\}", p["mensaje"]):
                assert k in claves, (e["id"], k)


def test_corredor_sustituye_ids_y_codigos():
    claves = {"A": "id-a", "A.codigo": "cod-a"}
    texto = corredor.sustituir("Hola (c:{A.codigo}) [boton:paso:{A}:1:x:o1]", claves)
    assert texto == "Hola (c:cod-a) [boton:paso:id-a:1:x:o1]"


def correr_main(monkeypatch, *args):
    monkeypatch.setattr(sys, "argv", ["escenarios", "--jar", "x.jar", "--llaves", "k.json", *args])
    with pytest.raises(SystemExit) as salida:
        corredor.main()
    return salida.value.code


def test_corredor_rechaza_mas_de_50_con_modelo_sin_confirmar_costo(monkeypatch, capsys):
    assert correr_main(monkeypatch, "--real", "--clave-modelo-de", ".env", "--max", "80") == 2
    assert "--confirmo-costo" in capsys.readouterr().err


def test_corredor_con_modelo_exige_clave(monkeypatch, capsys):
    assert correr_main(monkeypatch, "--real") == 2
    assert "--clave-modelo-de" in capsys.readouterr().err


class FakeConexion:
    def __init__(self, tablas):
        self.tablas = tablas
        self.ultimo = None

    def execute(self, consulta, params=()):
        self.ultimo = params[0] if params else None
        return self

    def fetchone(self):
        return {"ok": self.ultimo in self.tablas}

    def fetchall(self):
        return []


class FakeStore:
    def __init__(self, tablas=()):
        self.tablas = set(tablas)

    @contextmanager
    def conexion(self):
        yield FakeConexion(self.tablas)


def test_corredor_omite_lo_que_el_bot_aun_no_tiene():
    assert corredor.capacidades(FakeStore()) == set()
    assert corredor.capacidades(FakeStore({"recorrido_version"}), real=True) == {"recorridos", "modelo_real"}
    assert corredor.capacidades(FakeStore({"recorrido_version"})) == {"recorridos"}
    assert corredor.capacidades(FakeStore({"cuenta_canal.principal"})) == {"numeros"}  # migración 028
    assert corredor.consultar_estado(FakeStore(), "519", {}) == {}
    assert corredor.consultar_envios(FakeStore(), "519", None) == []


def test_corredor_arma_la_evidencia_y_la_rubrica_la_califica():
    escenario = {
        "id": "x",
        "baja": True,
        "facts": FACTS,
        "pasos": [{"mensaje": "hola"}, {"mensaje": "BAJA", "baja": True}],
    }
    r = {
        "tel": "51911",
        "pasos": [
            {"mensaje": "hola", "textos": ["Hola"], "hechos": None, "baja": False, "en": None},
            {
                "mensaje": "BAJA",
                "textos": ["Te escribimos"],
                "hechos": {"inscrito": True},
                "baja": True,
                "en": None,
            },
        ],
    }
    evi = corredor.evidencia(FakeStore(), escenario, r, {})
    assert evi.baja_en_turno == 1 and evi.turnos[1].hechos == {"inscrito": True}
    assert {v.nombre for v in rb.calificar(escenario, evi).vetos} == {"contacto_tras_baja"}
