"""schemas.py debe ser espejo exacto de contracts/openapi-agent.yaml.

Los esquemas de /agent/invoke (AgentRequest, AgentResult, Intencion, TipoAccion) eran del bot de
Spring y se quitaron con él (docs/limpieza-bot-antiguo.md).
"""
from pathlib import Path

import yaml

from event_agent.schemas import (
    FeedbackRequest,
    FeedbackResult,
    Sentimiento,
)

CONTRATO = Path(__file__).resolve().parents[2] / "contracts" / "openapi-agent.yaml"


def _schemas():
    return yaml.safe_load(CONTRATO.read_text())["components"]["schemas"]


def test_enum_sentimiento_es_espejo_del_yaml():
    esperado = _schemas()["FeedbackResult"]["properties"]["temas"]["items"]["properties"]["sentimiento"]["enum"]
    assert [s.value for s in Sentimiento] == esperado


def test_el_contrato_ya_no_tiene_lo_del_bot_de_spring():
    contrato = yaml.safe_load(CONTRATO.read_text())
    assert not {"/agent/invoke", "/agent/responder-con-contexto"} & set(contrato["paths"])
    assert not {"AgentRequest", "AgentResult", "Intencion", "Accion",
                "ResponderConContextoRequest", "ResponderConContextoResult"} & set(_schemas())


def test_feedback_request_y_result():
    FeedbackRequest.model_validate(
        {"evento_slug": "demo", "respuestas": [{"asistente_id": "A1", "calificacion": 5, "bien": "todo", "mejorar": ""}]}
    )
    FeedbackResult.model_validate(
        {"resumen_md": "# ok", "temas": [{"nombre": "sonido", "menciones": 2, "sentimiento": "NEGATIVO"}]}
    )
