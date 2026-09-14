"""schemas.py debe ser espejo exacto de contracts/openapi-agent.yaml."""
from pathlib import Path

import yaml

from event_agent.schemas import (
    AgentRequest,
    AgentResult,
    FeedbackRequest,
    FeedbackResult,
    Intencion,
    Sentimiento,
    TipoAccion,
)

CONTRATO = Path(__file__).resolve().parents[2] / "contracts" / "openapi-agent.yaml"

# Ejemplo de docs/12-plan-langgraph.md §3
EJEMPLO_REQUEST = {
    "thread_id": "evento-23-asistente-928",
    "mensaje": "¿a qué hora empieza?",
    "contexto": {
        "asistente": {"id": "A928", "nombre": "María"},
        "evento": {"id": "E23", "nombre": "Congreso IA", "sede": "Centro de Convenciones"},
        "dias": [{"id": "D1", "fecha": "2026-10-20", "inicio": "09:00", "fin": "18:00"}],
        "inscripcion": {"estado": "CONFIRMADO", "dias": ["D1"]},
    },
}
EJEMPLO_RESULT = {
    "intencion": "CONSULTAR_HORARIO",
    "respuesta": "María, el congreso empieza el lunes 20 a las 9:00.",
    "acciones": [],
    "handoff": False,
    "confianza": 0.94,
}
RESPUESTA_FIJA_HORA_0 = {
    "intencion": "FUERA_DE_ALCANCE",
    "respuesta": "",
    "acciones": [],
    "handoff": True,
    "confianza": 1.0,
}


def _schemas():
    return yaml.safe_load(CONTRATO.read_text())["components"]["schemas"]


def test_enum_intencion_es_espejo_del_yaml():
    assert [i.value for i in Intencion] == _schemas()["Intencion"]["enum"]


def test_enum_tipo_accion_es_espejo_del_yaml():
    assert [t.value for t in TipoAccion] == _schemas()["Accion"]["properties"]["tipo"]["enum"]


def test_enum_sentimiento_es_espejo_del_yaml():
    esperado = _schemas()["FeedbackResult"]["properties"]["temas"]["items"]["properties"]["sentimiento"]["enum"]
    assert [s.value for s in Sentimiento] == esperado


def test_campos_requeridos_de_agent_result():
    requeridos = set(_schemas()["AgentResult"]["required"])
    assert requeridos == set(AgentResult.model_fields)


def test_ejemplo_request_del_contrato_valida():
    req = AgentRequest.model_validate(EJEMPLO_REQUEST)
    assert req.contexto.evento.sede == "Centro de Convenciones"
    assert req.contexto.dias[0].fecha.isoformat() == "2026-10-20"


def test_ejemplo_result_del_contrato_valida_ida_y_vuelta():
    res = AgentResult.model_validate(EJEMPLO_RESULT)
    assert res.model_dump() == EJEMPLO_RESULT


def test_respuesta_fija_hora_0():
    assert AgentResult.fuera_de_alcance().model_dump() == RESPUESTA_FIJA_HORA_0


def test_confianza_fuera_de_rango_falla():
    import pytest

    with pytest.raises(ValueError):
        AgentResult.model_validate({**EJEMPLO_RESULT, "confianza": 1.5})


def test_feedback_request_y_result():
    FeedbackRequest.model_validate(
        {"evento_slug": "demo", "respuestas": [{"asistente_id": "A1", "calificacion": 5, "bien": "todo", "mejorar": ""}]}
    )
    FeedbackResult.model_validate(
        {"resumen_md": "# ok", "temas": [{"nombre": "sonido", "menciones": 2, "sentimiento": "NEGATIVO"}]}
    )
