"""Entrada de cada día (spec 021): botones de `entrada_dia`, lista de entradas y textos. Sin base."""

from types import SimpleNamespace
from uuid import uuid4

import pytest
from pydantic import ValidationError

from renaser_conversacion.dominio.contratos import ContenidoPlantilla, SolicitudOperacion
from renaser_conversacion.dominio.modelos import ahora, nuevo_id
from renaser_conversacion.dominio.operaciones import (
    DIA_CONFIRMADO,
    DIA_LIBERADO,
    ENTRADA_PAGO_PENDIENTE,
    ULTIMO_DIA_LIBERADO,
    HerramientasNegocio,
    _libera_un_dia,
    opcion_elegida,
)
from renaser_conversacion.infraestructura.meta import cuerpo_mensaje


def _plantilla(payload, texto="Confirmo"):
    return {"type": "button", "button": {"payload": payload, "text": texto}}


def test_el_boton_de_la_entrada_de_un_dia_es_una_opcion_con_su_dia():
    dia = uuid4()

    assert opcion_elegida(_plantilla(f"CONFIRMO_DIA:{dia}")) == f"CONFIRMO_DIA:{dia}"
    assert opcion_elegida(_plantilla(f"NO_PODRE_DIA:{dia}", "No podré")) == f"NO_PODRE_DIA:{dia}"


@pytest.mark.parametrize("payload", ["Confirmo", "NOPODRE", "CONFIRMO", "algo:raro", ""])
def test_los_demas_botones_de_plantilla_no_son_opciones_del_bot(payload):
    assert opcion_elegida(_plantilla(payload)) == ""


def test_un_boton_interactivo_sigue_mandando_sobre_el_de_plantilla():
    contenido = {"interactive": {"button_reply": {"id": "inscribir:x", "title": "Acepto"}}}

    assert opcion_elegida(contenido) == "inscribir:x"


def _registro(dias):
    return SimpleNamespace(registro_id=uuid4(), dias=dias)


def test_confirmo_confirma_ese_dia_y_ningun_otro():
    a, b = uuid4(), uuid4()
    registro = _registro([a, b])

    operacion = HerramientasNegocio._operacion_del_dia("CONFIRMO_DIA", registro, b)

    assert operacion == {"type": "CONFIRMAR_DIA", "registro_id": registro.registro_id, "dia_id": b}


def test_no_podre_deja_los_demas_dias():
    a, b, c = uuid4(), uuid4(), uuid4()
    registro = _registro([a, b, c])

    operacion = HerramientasNegocio._operacion_del_dia("NO_PODRE_DIA", registro, b)

    assert operacion == {"type": "ELEGIR_DIAS", "registro_id": registro.registro_id, "dias": [a, c]}


def test_no_podre_en_el_unico_dia_cancela_la_inscripcion():
    a = uuid4()
    registro = _registro([a])

    operacion = HerramientasNegocio._operacion_del_dia("NO_PODRE_DIA", registro, a)

    assert operacion == {"type": "CANCELAR_PARTICIPACION", "registro_id": registro.registro_id}


def test_solo_vale_un_no_podre_de_un_dia_que_no_queda():
    a, b = uuid4(), uuid4()

    assert _libera_un_dia(f"NO_PODRE_DIA:{b}", [a])
    assert not _libera_un_dia(f"NO_PODRE_DIA:{a}", [a])
    assert not _libera_un_dia(f"CONFIRMO_DIA:{b}", [a])
    assert not _libera_un_dia("NO_PODRE_DIA:no-es-un-id", [a])


def _solicitud(tipo):
    return SimpleNamespace(operation=SimpleNamespace(type=tipo))


def _aplicada(reason=None):
    return SimpleNamespace(estado="APLICADA", reason=reason, instruccion_pago=None)


def test_el_texto_de_cada_respuesta_a_la_entrada_de_un_dia():
    dia = uuid4()
    texto = HerramientasNegocio._texto_resultado

    assert texto(_solicitud("CONFIRMAR_DIA"), _aplicada(), f"CONFIRMO_DIA:{dia}") == DIA_CONFIRMADO
    assert texto(_solicitud("ELEGIR_DIAS"), _aplicada(), f"NO_PODRE_DIA:{dia}") == DIA_LIBERADO
    ultimo = texto(_solicitud("CANCELAR_PARTICIPACION"), _aplicada(), f"NO_PODRE_DIA:{dia}")
    assert ultimo == ULTIMO_DIA_LIBERADO


def test_cancelar_o_elegir_dias_por_otro_boton_conserva_su_texto():
    texto = HerramientasNegocio._texto_resultado

    assert texto(_solicitud("CANCELAR_PARTICIPACION"), _aplicada(), "cancelar:x") == (
        "Tu participación quedó cancelada."
    )
    assert texto(_solicitud("ELEGIR_DIAS"), _aplicada()) == "La selección de días quedó actualizada."


def test_confirmar_un_dia_sin_pago_explica_que_falta_el_pago():
    rechazada = SimpleNamespace(estado="RECHAZADA", reason="pago_pendiente", instruccion_pago=None)

    assert HerramientasNegocio._texto_resultado(_solicitud("CONFIRMAR_DIA"), rechazada) == (
        ENTRADA_PAGO_PENDIENTE
    )


def test_la_plantilla_admite_hasta_tres_botones_con_su_payload():
    base = {"type": "template", "name": "entrada_dia", "language": "es_PE"}
    dia = uuid4()

    contenido = ContenidoPlantilla.model_validate(
        base | {"quick_replies": [f"CONFIRMO_DIA:{dia}", f"NO_PODRE_DIA:{dia}"]}
    )

    assert contenido.model_dump()["quick_replies"] == [f"CONFIRMO_DIA:{dia}", f"NO_PODRE_DIA:{dia}"]
    assert "quick_replies" not in ContenidoPlantilla.model_validate(base).model_dump()
    for invalido in ([], ["a", "b", "c", "d"], ["x" * 257]):
        with pytest.raises(ValidationError):
            ContenidoPlantilla.model_validate(base | {"quick_replies": invalido})


def test_meta_manda_el_payload_de_cada_boton_de_la_plantilla():
    dia = uuid4()
    envio = {
        "id": nuevo_id(),
        "interlocutor": "51999999999",
        "contenido": {
            "type": "template",
            "name": "entrada_dia",
            "language": "es_PE",
            "variables": {"1": "Ana", "2": "Encuentro", "3": "Jueves 30 de octubre, 6:00 p. m."},
            "header_image": {"private_media_id": str(uuid4())},
            "quick_replies": [f"CONFIRMO_DIA:{dia}", f"NO_PODRE_DIA:{dia}"],
        },
    }

    componentes = cuerpo_mensaje(envio, media_id="m1")["template"]["components"]

    assert [c["type"] for c in componentes] == ["header", "body", "button", "button"]
    assert componentes[2] == {
        "type": "button",
        "sub_type": "quick_reply",
        "index": "0",
        "parameters": [{"type": "payload", "payload": f"CONFIRMO_DIA:{dia}"}],
    }
    assert componentes[3]["index"] == "1"
    assert componentes[3]["parameters"][0]["payload"] == f"NO_PODRE_DIA:{dia}"


def test_confirmar_dia_es_una_operacion_del_contrato_con_vinculo_y_version():
    registro, dia = uuid4(), uuid4()
    base = {
        "operation_id": nuevo_id(),
        "subject_ref": {
            "account_id": nuevo_id(),
            "conversation_id": nuevo_id(),
            "message_id": nuevo_id(),
            "interlocutor": "51999999999",
            "provider_message_id": "wamid.x",
            "occurred_at": ahora(),
            "evidence_hash": "a" * 64,
        },
        "operation": {"type": "CONFIRMAR_DIA", "registro_id": registro, "dia_id": dia},
        "request_evidence": "Confirmo",
        "expires_at": ahora(),
        "correlation_id": nuevo_id(),
    }

    with pytest.raises(ValidationError):
        SolicitudOperacion.model_validate(base)
    valida = SolicitudOperacion.model_validate(base | {"vinculo_id": nuevo_id(), "expected_version": 3})
    assert valida.operation.dia_id == dia
