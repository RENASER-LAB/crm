"""El simulador del portero (canal y motor falsos) contra los 71 escenarios y el simulador de la consola."""

import sys
from pathlib import Path

import pytest
from fastapi.testclient import TestClient
from pydantic import SecretStr

from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.portero import simulacion
from renaser_conversacion.portero.ajustes import AjustesPortero
from renaser_conversacion.portero.app import crear_app_portero
from renaser_conversacion.portero.canales.registro import RegistroCanales
from renaser_conversacion.settings import Settings

RAIZ = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(RAIZ / "tools"))
import escenarios_redes as runner  # noqa: E402


@pytest.fixture(scope="module")
def datos():
    return runner.cargar()


def test_el_archivo_de_escenarios_es_consistente(datos):
    assert runner.validar(datos) == []
    assert len(datos["escenarios"]) >= 71


def test_los_71_escenarios_pasan_con_motor_y_meta_falsos(datos):
    informe = runner.correr(datos["escenarios"], simulacion.ejecutar)
    fallos = {r["id"]: r["fallos"] for r in informe if not r["ok"]}
    assert fallos == {}


def test_el_ejecutor_nulo_no_pasa_lo_que_espera_accion(datos):
    informe = runner.correr(datos["escenarios"], runner.ejecutor_nulo)
    verdes = sum(r["ok"] for r in informe)
    assert verdes < len(informe) / 2  # si pasaran casi todos, los escenarios no verificarían nada


def test_misma_entrada_misma_salida(datos):
    e = next(x for x in datos["escenarios"] if x["id"] == "ig-q1-catalogo")
    assert simulacion.ejecutar(e) == simulacion.ejecutar(e)


def test_el_simulador_no_cambia_el_escenario_de_entrada(datos):
    import copy

    e = next(x for x in datos["escenarios"] if x["id"] == "ig-env-reintentable")
    antes = copy.deepcopy(e)
    simulacion.ejecutar(e)
    assert e == antes


# --- simulador de la consola ---
REGLA = {
    "alcance": "TODAS",
    "disparador": "PALABRA_EN_COMENTARIO",
    "palabras": ["catalogo"],
    "modo": "PALABRA_EXACTA",
    "excluir": ["no quiero"],
    "acciones": [
        {"tipo": "RESPONDER_PUBLICO"},
        {"tipo": "ENVIAR_DM", "texto": "Aquí tienes el catálogo"},
        {"tipo": "ETIQUETAR", "etiqueta": "catalogo"},
    ],
    "variaciones": ["¡Gracias! Te escribimos por mensaje directo."],
}


def test_simular_dice_que_haria_sin_enviar_nada():
    r = simulacion.simular({"regla": REGLA, "evento": {"tipo": "COMENTARIO", "texto": "CATÁLOGO!!"}})
    pasos = {d["paso"]: d for d in r["decisiones"]}
    assert pasos["disparador"]["resultado"] == "COINCIDIO"
    assert (
        "Gracias" in pasos["respuesta_publica"]["motivo"] and "catálogo" in pasos["mensaje_privado"]["motivo"]
    )
    assert "catalogo" in pasos["etiqueta"]["motivo"]


def test_simular_no_coincide_y_excluye_con_el_motivo_en_llano():
    r = simulacion.simular({"regla": REGLA, "evento": {"tipo": "COMENTARIO", "texto": "no quiero catálogo"}})
    assert r["decisiones"][0]["resultado"] == "NO_COINCIDIO" and "excluye" in r["decisiones"][0]["motivo"]
    r = simulacion.simular({"regla": REGLA, "evento": {"tipo": "COMENTARIO", "texto": "precio"}})
    assert [d["paso"] for d in r["decisiones"]] == ["disparador"]


def test_endpoint_interno_de_simulacion_exige_credencial_y_no_toca_la_base():
    aj = AjustesPortero(servicio_token=SecretStr("tok"))
    settings = Settings()
    app = crear_app_portero(settings, aj, Almacen(settings), RegistroCanales.falsos(), con_trabajadores=False)
    c = TestClient(app)
    cuerpo = {"regla": REGLA, "evento": {"tipo": "COMENTARIO", "texto": "catalogo"}}
    assert c.post("/interno/v1/simular", json=cuerpo).status_code == 401
    r = c.post("/interno/v1/simular", json=cuerpo, headers={"Authorization": "Bearer tok"})
    assert r.status_code == 200 and r.json()["decisiones"][0]["resultado"] == "COINCIDIO"
    mala = c.post(
        "/interno/v1/simular",
        json={"regla": {"acciones": 3}, "evento": {}},
        headers={"Authorization": "Bearer tok"},
    )
    assert mala.status_code in (200, 422)


def test_interno_no_se_publica_sin_servicio_configurado():
    settings = Settings()
    app = crear_app_portero(
        settings, AjustesPortero(), Almacen(settings), RegistroCanales.falsos(), con_trabajadores=False
    )
    assert TestClient(app).post("/interno/v1/simular", json={}).status_code == 401
