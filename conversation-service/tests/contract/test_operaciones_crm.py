from datetime import timedelta
from uuid import uuid4

import pytest
from pydantic import TypeAdapter, ValidationError

from renaser_conversacion.dominio.contratos import (
    Contenido,
    IdentidadResuelta,
    Publicacion,
    ResultadoOperacion,
    SobreIntegracion,
    SolicitudEnvio,
    SolicitudOperacion,
)
from renaser_conversacion.dominio.modelos import ahora, digest, nuevo_id


@pytest.fixture
def sujeto():
    return {
        "account_id": nuevo_id(),
        "conversation_id": nuevo_id(),
        "message_id": nuevo_id(),
        "interlocutor": "51999999001",
        "provider_message_id": "ficticio-1",
        "occurred_at": ahora(),
        "evidence_hash": digest({"text": "Quiero inscribirme"}),
    }


@pytest.fixture
def operacion(sujeto, catalogo_ficticio):
    return {
        "operation_id": nuevo_id(),
        "subject_ref": sujeto,
        "request_evidence": "Quiero inscribirme",
        "correlation_id": nuevo_id(),
        "expires_at": ahora() + timedelta(minutes=5),
        "operation": {
            "type": "INSCRIBIR",
            "nombre": "Rosa",
            "evento_id": catalogo_ficticio["evento"]["id"],
            "dias": [uuid4()],
            "consentimiento": {
                "texto": "Acepto el tratamiento para inscripción",
                "version": "consentimiento-demo-v1",
                "occurred_at": ahora(),
                "origen": "WHATSAPP",
                "message_id": sujeto["message_id"],
            },
        },
    }


def test_inscripcion_tipificada_conserva_consentimiento_y_sujeto(operacion):
    result = SolicitudOperacion.model_validate(operacion)
    assert result.operation.type == "INSCRIBIR"
    assert result.operation.consentimiento.message_id == result.subject_ref.message_id


@pytest.mark.parametrize(
    "cambio", ["sin_consentimiento", "tipo_arbitrario", "asistencia", "v4", "otro_mensaje"]
)
def test_operacion_invalida_no_se_convierte_en_comando(operacion, cambio):
    match cambio:
        case "sin_consentimiento":
            operacion["operation"].pop("consentimiento")
        case "tipo_arbitrario":
            operacion["operation"]["type"] = "SQL"
        case "asistencia":
            operacion["operation"]["type"] = "MARCAR_ASISTENCIA"
        case "v4":
            operacion["operation_id"] = uuid4()
        case "otro_mensaje":
            operacion["operation"]["consentimiento"]["message_id"] = nuevo_id()
    with pytest.raises(ValidationError):
        SolicitudOperacion.model_validate(operacion)


def test_accion_sobre_registro_exige_vinculo(operacion):
    operacion["operation"] = {"type": "REENVIAR_QR", "registro_id": uuid4(), "dia_id": uuid4()}
    with pytest.raises(ValidationError):
        SolicitudOperacion.model_validate(operacion)
    operacion.update(vinculo_id=nuevo_id(), expected_version=2)
    assert SolicitudOperacion.model_validate(operacion).operation.type == "REENVIAR_QR"


def test_pendiente_no_confirma_inscripcion(operacion):
    pending = {
        "operation_id": operacion["operation_id"],
        "request_hash": digest("fixture"),
        "estado": "PENDIENTE",
        "as_of": ahora(),
    }
    assert not ResultadoOperacion.model_validate(pending).crm_ids
    with pytest.raises(ValidationError):
        ResultadoOperacion.model_validate(pending | {"estado": "APLICADA"})
    with pytest.raises(ValidationError):
        ResultadoOperacion.model_validate(pending | {"crm_ids": {"registro": uuid4()}, "business_version": 1})
    assert (
        ResultadoOperacion.model_validate(
            pending | {"estado": "APLICADA", "crm_ids": {"registro": uuid4()}, "business_version": 2}
        ).business_version
        == 2
    )


def test_identidad_ambigua_no_expone_otra_ficha(sujeto):
    with pytest.raises(ValidationError):
        IdentidadResuelta.model_validate(
            {"estado": "AMBIGUA", "subject_ref": sujeto, "crm_contact_id": uuid4()}
        )
    assert (
        IdentidadResuelta.model_validate({"estado": "NO_VINCULADA", "subject_ref": sujeto}).crm_contact_id
        is None
    )


def test_contenido_es_union_y_no_admite_url_arbitraria(sujeto):
    adapter = TypeAdapter(Contenido)
    assert adapter.validate_python({"type": "text", "body": "Hola"}).type == "text"
    with pytest.raises(ValidationError):
        adapter.validate_python({"type": "image", "url": "https://ejemplo.invalid/imagen"})
    with pytest.raises(ValidationError):
        adapter.validate_python({"type": "text", "body": "Hola", "name": "plantilla"})
    data = {
        "request_id": nuevo_id(),
        "account_id": sujeto["account_id"],
        "subject_ref": sujeto,
        "origin": "RESPUESTA",
        "content": {"type": "text", "body": "Hola"},
        "authorization_ref": {"id": nuevo_id(), "revision": 1},
        "valid_until": ahora() + timedelta(minutes=5),
        "correlation_id": nuevo_id(),
        "conversation_id": sujeto["conversation_id"],
        "expected_revision": 0,
    }
    assert SolicitudEnvio.model_validate(data).origin == "RESPUESTA"
    with pytest.raises(ValidationError):
        SolicitudEnvio.model_validate(data | {"account_id": nuevo_id()})


def test_sobre_rechaza_payload_alterado():
    payload = {"valor": "Rosa"}
    data = {
        "schema_version": 1,
        "event_id": nuevo_id(),
        "type": "observacion.captada",
        "origin": "conversation-service",
        "occurred_at": ahora(),
        "ambito": "renaser-demo",
        "entity_type": "observacion",
        "entity_id": nuevo_id(),
        "entity_version": 1,
        "correlation_id": nuevo_id(),
        "payload": payload,
        "payload_hash": digest(payload),
    }
    assert SobreIntegracion.model_validate(data).entity_version == 1
    with pytest.raises(ValidationError):
        SobreIntegracion.model_validate(data | {"payload": {"valor": "Otra persona"}})


def test_evento_dinamico_exige_vigencia():
    data = {
        "source": "crm",
        "external_entity": "evento-ficticio",
        "revision": 1,
        "published_at": ahora(),
        "retired": False,
        "approved_by": "admin-demo",
        "content": {"type": "EVENTO", "palabras": ["evento"], "respuesta": "Encuentro ficticio"},
    }
    with pytest.raises(ValidationError):
        Publicacion.model_validate(data)
    assert (
        Publicacion.model_validate(data | {"valid_until": ahora() + timedelta(days=1)}).content.type
        == "EVENTO"
    )
