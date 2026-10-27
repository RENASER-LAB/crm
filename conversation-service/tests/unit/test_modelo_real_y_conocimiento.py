from datetime import UTC, datetime, timedelta

import pytest

from renaser_conversacion.agentes.coordinador import MotorPydantic, motor_configurado
from renaser_conversacion.settings import Settings
from renaser_conversacion.workers.conocimiento import ConocimientoCRM, id_estable


def ajustes(**extra):
    return Settings(database_url="postgresql://x@localhost/x", **extra)


def test_modelo_real_exige_credencial_y_tarifa():
    with pytest.raises(ValueError, match="credencial"):
        ajustes(model_mode="real", model_precio_1k_tokens="0.002")
    with pytest.raises(ValueError, match="tarifa"):
        ajustes(model_mode="real", model_api_key="k")
    with pytest.raises(ValueError, match="HTTPS"):
        ajustes(
            model_mode="real", model_api_key="k", model_precio_1k_tokens="0.002", model_base_url="http://x"
        )
    with pytest.raises(ValueError, match="solo se admite"):
        ajustes(model_mode="disabled", model_api_key="k")


def test_produccion_no_admite_el_modelo_falso():
    base = dict(
        environment="production",
        session_secure=True,
        channel_mode="meta",
        meta_token="t",
        meta_app_secret="secreto-real",
        pagos_yape_clave=CLAVE_YAPE,
    )
    with pytest.raises(ValueError, match="modelo falso"):
        ajustes(model_mode="fake", **base)
    assert ajustes(model_mode="disabled", **base).model_mode == "disabled"


CLAVE_YAPE = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY="  # base64 de 32 bytes


def test_produccion_exige_la_clave_de_cifrado_del_codigo_de_yape():
    base = dict(
        environment="production",
        session_secure=True,
        channel_mode="meta",
        meta_token="t",
        meta_app_secret="secreto-real",
        model_mode="disabled",
    )
    with pytest.raises(ValueError, match="CONVERSATION_PAGOS_YAPE_CLAVE"):
        ajustes(**base)
    with pytest.raises(ValueError, match="base64"):
        ajustes(pagos_yape_clave="no-es-base64!", **base)
    assert ajustes(pagos_yape_clave=CLAVE_YAPE, **base).environment == "production"


def test_en_desarrollo_la_clave_de_yape_se_deriva_y_no_hace_falta():
    assert ajustes(model_mode="disabled").pagos_yape_clave.get_secret_value() == ""


def test_motor_real_solo_con_model_mode_real():
    assert motor_configurado(ajustes(model_mode="disabled")) is None
    motor = motor_configurado(ajustes(model_mode="real", model_api_key="k", model_precio_1k_tokens="0.002"))
    assert isinstance(motor, MotorPydantic)
    assert motor.requiere_presupuesto and motor.nombre == "real:deepseek-flash"


def test_ids_del_feed_son_uuidv7_estables():
    a = id_estable("evento", "renaser", "crm", "evento:1", "3", ms=1_791_900_000_000)
    assert a.version == 7
    assert a == id_estable("evento", "renaser", "crm", "evento:1", "3", ms=1_791_900_000_000)
    assert a != id_estable("evento", "renaser", "crm", "evento:1", "4", ms=1_791_900_000_000)


def test_sobre_del_feed_es_una_publicacion_valida_y_repetible():
    publicada = datetime(2026, 10, 13, 15, 0, tzinfo=UTC)
    item = {
        "source": "crm",
        "external_entity": "evento:abc",
        "revision": 2,
        "published_at": publicada.isoformat().replace("+00:00", "Z"),
        "valid_until": (publicada + timedelta(days=3)).isoformat().replace("+00:00", "Z"),
        "retired": False,
        "content": {"type": "EVENTO", "respuesta": "Taller ficticio. Lugar: sede ficticia."},
        "approved_by": "crm",
    }
    sobre = ConocimientoCRM.sobre("renaser", item)
    assert sobre.type == "conocimiento.publicado" and sobre.entity_version == 2 and sobre.origin == "crm"
    # Releer el feed tras un reinicio produce el mismo sobre: la deduplicación lo ignora.
    assert ConocimientoCRM.sobre("renaser", item) == sobre
