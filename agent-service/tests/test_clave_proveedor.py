"""La clave del proveedor: de dónde sale y qué pasa si falta.

Regresión de un bug real: `modelo_disponible()` leía `os.environ` y por eso una
clave puesta en cualquier `.env` no encendía nada. pydantic-settings lee el
archivo, pero no lo exporta al entorno del proceso. Estos tests fijan que la
clave viaje por `Settings` y llegue explícita al SDK.
"""
from __future__ import annotations

import pytest

from event_agent.agents.asistente_equipo.redactor import RedactorApagado, RedactorLLM
from event_agent.agents.registry import armar_redactor, modelo_disponible
from event_agent.llm import clave_de_proveedor, crear_modelo, variable_de_clave
from event_agent.settings import Settings


@pytest.fixture(autouse=True)
def entorno_limpio(monkeypatch):
    """Ningún test depende de lo que haya en el entorno de quien lo corra."""
    for variable in ("DEEPSEEK_API_KEY", "ANTHROPIC_API_KEY"):
        monkeypatch.delenv(variable, raising=False)


def test_la_clave_del_env_enciende_el_modelo():
    # Equivale a tenerla en el .env: antes de arreglarlo, esto NO encendía nada.
    settings = Settings(DEEPSEEK_API_KEY="sk-falsa")
    assert clave_de_proveedor(settings) == "sk-falsa"
    assert modelo_disponible(settings) is None


def test_sin_clave_dice_cual_falta():
    assert modelo_disponible(Settings(DEEPSEEK_API_KEY=None)) == "falta DEEPSEEK_API_KEY"


def test_el_entorno_real_pisa_al_env(monkeypatch):
    monkeypatch.setenv("DEEPSEEK_API_KEY", "sk-del-entorno")
    assert clave_de_proveedor(Settings()) == "sk-del-entorno"


def test_cambiar_de_proveedor_cambia_la_clave_que_pide():
    settings = Settings(AGENT_LLM_MODEL="anthropic:claude-opus-5", ANTHROPIC_API_KEY=None)
    assert variable_de_clave(settings) == "ANTHROPIC_API_KEY"
    assert modelo_disponible(settings) == "falta ANTHROPIC_API_KEY"


def test_crear_modelo_pasa_la_clave_sin_pisar_el_entorno():
    """El SDK la recibe explícita: no hace falta que esté en os.environ."""
    modelo = crear_modelo(Settings(DEEPSEEK_API_KEY="sk-falsa"))  # sin clave: ValidationError
    assert modelo.api_key.get_secret_value() == "sk-falsa"


def test_el_modelo_se_enciende_y_se_apaga_con_la_clave():
    # Antes con el clasificador del grafo chatbot (bot de Spring, ya quitado); el redactor de la
    # consola se arma con la misma regla.
    assert isinstance(armar_redactor(Settings(DEEPSEEK_API_KEY="sk-falsa")), RedactorLLM)
    assert isinstance(armar_redactor(Settings(DEEPSEEK_API_KEY=None)), RedactorApagado)


@pytest.mark.parametrize(
    ("clave", "motivo"),
    [
        # Así llegó a producción el 16 sep: 35 caracteres, pero con `•` del enmascarador.
        ("sk-abc••••••••xyz", "DEEPSEEK_API_KEY tiene caracteres no ASCII (¿se pegó enmascarada?)"),
        ("sk-falsa\n", "DEEPSEEK_API_KEY tiene espacios o saltos de línea en los bordes"),
    ],
)
def test_una_clave_que_no_sirve_apaga_el_modelo_y_dice_por_que(clave, motivo):
    settings = Settings(DEEPSEEK_API_KEY=clave)
    assert modelo_disponible(settings) == motivo
    assert isinstance(armar_redactor(settings), RedactorApagado)
