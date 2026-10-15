"""El contrato de redes (spec 014) se suma al de WhatsApp sin romperlo."""

import hashlib

import pytest
from pydantic import TypeAdapter, ValidationError

from renaser_conversacion.dominio.contratos import (
    AtribucionCRM,
    EventoRed,
    SujetoCanal,
    SujetoRed,
)
from renaser_conversacion.dominio.modelos import nuevo_id

H = hashlib.sha256(b"x").hexdigest()
AHORA = "2026-10-15T12:00:00Z"


def _sujeto(**extra):
    return {
        "account_id": str(nuevo_id()),
        "interlocutor": "51999999001",
        "conversation_id": str(nuevo_id()),
        "message_id": str(nuevo_id()),
        "provider_message_id": "wamid.X",
        "occurred_at": AHORA,
        "evidence_hash": H,
        **extra,
    }


def test_sujeto_whatsapp_no_cambia():
    SujetoCanal.model_validate(_sujeto())
    with pytest.raises(ValidationError):
        SujetoCanal.model_validate(_sujeto(interlocutor="ig_abc"))  # alfanumérico no vale
    with pytest.raises(ValidationError):
        SujetoCanal.model_validate(_sujeto(red="INSTAGRAM"))  # campo ajeno: extra=forbid


def test_atribucion_whatsapp_de_019_y_020_valida_igual_con_y_sin_canal():
    base = {"subject_ref": _sujeto(), "atribucion_id": str(nuevo_id()), "codigo": "abcdefgh"}
    con = AtribucionCRM.model_validate({**base, "canal": "WHATSAPP"})
    sin = AtribucionCRM.model_validate(base)
    assert con == sin
    assert sin.model_dump(mode="json")["canal"] == "WHATSAPP"


def test_atribucion_acepta_canales_de_red_y_rechaza_desconocidos():
    base = {"subject_ref": _sujeto(), "atribucion_id": str(nuevo_id()), "codigo": "abcdefgh"}
    assert AtribucionCRM.model_validate({**base, "canal": "INSTAGRAM"}).canal == "INSTAGRAM"
    with pytest.raises(ValidationError):
        AtribucionCRM.model_validate({**base, "canal": "TELEGRAM"})


def test_sujeto_red_acepta_id_alfanumerico_y_no_telefono_obligatorio():
    s = SujetoRed.model_validate(_sujeto(red="INSTAGRAM", interlocutor="17841400000001234"))
    assert s.red == "INSTAGRAM"
    SujetoRed.model_validate(_sujeto(red="MESSENGER", interlocutor="psid_ab-9"))
    with pytest.raises(ValidationError):
        SujetoRed.model_validate(_sujeto(red="WHATSAPP"))
    with pytest.raises(ValidationError):
        SujetoRed.model_validate(_sujeto(red="INSTAGRAM", interlocutor="con espacio"))


def _evento(tipo, **extra):
    return {
        "evento_id": "instagram:1784:abc",
        "red": "INSTAGRAM",
        "cuenta_externa": "1784",
        "ocurrio_en": AHORA,
        "persona": {"id_externo": "9001", "usuario": "rosa"},
        "crudo_hash": H,
        "tipo": tipo,
        **extra,
    }


ADAPTADOR = TypeAdapter(EventoRed)


def test_eventos_de_red_por_tipo():
    assert ADAPTADOR.validate_python(_evento("MENSAJE", mensaje_id="m1", texto="CATALOGO")).tipo == "MENSAJE"
    assert ADAPTADOR.validate_python(_evento("BOTON", payload="catalogo:si")).tipo == "BOTON"
    assert ADAPTADOR.validate_python(_evento("LEIDO")).tipo == "LEIDO"
    d = ADAPTADOR.validate_python(
        _evento(
            "DISPARO",
            comentario_id="c1",
            publicacion="p1",
            regla_id=str(nuevo_id()),
            contenido_inicial={"texto": "Hola", "botones": [{"titulo": "Catálogo", "payload": "cat"}]},
            ventana="PRIVADA_7D",
        )
    )
    assert d.ventana == "PRIVADA_7D"


def test_eventos_rechazan_lo_que_no_es_del_contrato():
    with pytest.raises(ValidationError):
        ADAPTADOR.validate_python(_evento("COMENTARIO", comentario_id="c1"))
    with pytest.raises(ValidationError):
        ADAPTADOR.validate_python(_evento("MENSAJE", mensaje_id="m1", nombre_real="Rosa"))
    with pytest.raises(ValidationError):
        ADAPTADOR.validate_python(
            _evento(
                "DISPARO",
                comentario_id="c1",
                regla_id=str(nuevo_id()),
                ventana="PRIVADA_7D",
                contenido_inicial={"texto": "x", "botones": [{"titulo": "t" * 21}]},
            )
        )
