"""Configuración de la integración con EX (spec 007, AC-02)."""

import pytest
from pydantic import SecretStr, ValidationError

from renaser_conversacion.infraestructura.ex import ClienteEX, ExFake, cliente_ex
from renaser_conversacion.settings import Settings

ENTRADA_REAL = SecretStr("e" * 40)
SALIDA_REAL = SecretStr("s" * 40)


def real(**cambios) -> dict:
    return {
        "_env_file": None,
        "ex_mode": "real",
        "ex_base_url": "https://ex.invalid",
        "ex_secreto_entrada": ENTRADA_REAL,
        "ex_secreto_salida": SALIDA_REAL,
    } | cambios


def produccion(**cambios) -> dict:
    return {
        "_env_file": None,
        "environment": "production",
        "pagos_yape_clave": SecretStr("MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY="),
        "session_secure": True,
        "database_url": SecretStr("postgresql://conversation@db/renaser_conversation"),
        "channel_mode": "meta",
        "meta_token": SecretStr("token-ficticio"),
        "meta_app_secret": SecretStr("secreto-ficticio-de-la-app"),
        "model_mode": "disabled",
    } | cambios


def test_apagado_por_defecto_y_sin_cliente():
    assert Settings.model_fields["ex_mode"].default == "disabled"
    assert Settings.model_fields["ex_timeout_s"].default == 3
    assert cliente_ex(Settings(_env_file=None, ex_mode="disabled"), None) is None


@pytest.mark.asyncio
async def test_simulado_en_desarrollo_y_real_con_origen_https():
    assert isinstance(cliente_ex(Settings(_env_file=None, ex_mode="fake"), object()), ExFake)
    cliente = cliente_ex(Settings(**real()), None)
    assert isinstance(cliente, ClienteEX)
    await cliente.aclose()


@pytest.mark.parametrize(
    "cambios",
    [
        {"ex_base_url": ""},
        {"ex_base_url": "http://ex.invalid"},
        {"ex_base_url": "https://ex.invalid/api/v1"},
        {"ex_base_url": "https://usuario:clave@ex.invalid"},
        {"ex_secreto_entrada": SecretStr("solo-desarrollo-ex-entrada")},
        {"ex_secreto_salida": SecretStr("solo-desarrollo-" + "x" * 40)},
        {"ex_secreto_salida": SecretStr("corto")},
        {"ex_secreto_salida": ENTRADA_REAL},
    ],
)
def test_real_exige_https_y_secretos_propios(cambios):
    with pytest.raises(ValidationError):
        Settings(**real(**cambios))


def test_produccion_no_arranca_con_ex_simulado_ni_real_inseguro():
    with pytest.raises(ValidationError, match="EX simulado"):
        Settings(**produccion(ex_mode="fake"))
    with pytest.raises(ValidationError, match="HTTPS"):
        Settings(**produccion(ex_mode="real", ex_base_url="http://ex.invalid"))
    with pytest.raises(ValidationError, match="secretos propios"):
        Settings(**produccion(ex_mode="real", ex_base_url="https://ex.invalid"))
    assert Settings(**produccion(**{k: v for k, v in real().items() if k != "_env_file"})).ex_mode == "real"


def test_produccion_con_ex_apagado_no_cambia_nada():
    assert Settings(**produccion(ex_mode="disabled")).ex_mode == "disabled"
    # Aunque esté apagado, un origen de EX configurado en producción tiene que ser HTTPS.
    with pytest.raises(ValidationError, match="HTTPS"):
        Settings(**produccion(ex_mode="disabled", ex_base_url="http://ex.invalid"))
    assert Settings(**produccion(ex_mode="disabled", ex_base_url="https://ex.invalid")).ex_base_url


def test_el_lease_cubre_el_tiempo_maximo_de_ex():
    # El timeout del modelo se fija aparte para que el lease corto solo choque con el de EX.
    with pytest.raises(ValidationError, match="timeout de EX"):
        Settings(_env_file=None, lease_seconds=10, model_timeout_s=5, ex_timeout_s=9)
    assert Settings(_env_file=None, lease_seconds=10, model_timeout_s=5, ex_timeout_s=7).ex_timeout_s == 7
    with pytest.raises(ValidationError):
        Settings(_env_file=None, ex_timeout_s=11)
