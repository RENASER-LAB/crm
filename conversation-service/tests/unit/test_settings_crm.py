from uuid import uuid4

import pytest
from pydantic import SecretStr, ValidationError

from renaser_conversacion.dominio.modelos import nuevo_id
from renaser_conversacion.infraestructura.crm import ClienteCRM
from renaser_conversacion.settings import Settings


def test_sin_configuracion_crm_no_se_crea_cliente():
    assert ClienteCRM.configurado(Settings(_env_file=None)) is None


@pytest.mark.parametrize(
    "cambios",
    [
        {"crm_base_url": "http://crm.invalid", "crm_permitir_http_local": True},
        {"crm_base_url": "http://127.0.0.1:9999"},
        {"crm_base_url": "https://usuario:secreto@crm.invalid"},
        {"crm_base_url": "https://crm.invalid/ruta"},
        {"crm_cuentas": frozenset({uuid4()})},
        {"crm_token": SecretStr("")},
    ],
)
def test_origen_cuenta_y_credencial_crm_se_validan(cambios):
    opciones = {
        "crm_base_url": "https://crm.invalid",
        "crm_token": SecretStr("credencial-ficticia"),
        "crm_cuentas": frozenset({nuevo_id()}),
        "_env_file": None,
    } | cambios
    with pytest.raises(ValidationError):
        Settings(**opciones)


@pytest.mark.asyncio
async def test_http_solo_con_loopback_y_opcion_explicita():
    settings = Settings(
        _env_file=None,
        environment="test",
        crm_base_url="http://127.0.0.1:9999",
        crm_permitir_http_local=True,
        crm_token=SecretStr("credencial-ficticia"),
        crm_cuentas=frozenset({nuevo_id()}),
    )
    async with ClienteCRM.configurado(settings) as crm:
        assert crm.cuentas == settings.crm_cuentas
        assert "credencial-ficticia" not in repr(settings)
