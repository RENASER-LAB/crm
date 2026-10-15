"""Ajustes del portero (variables de entorno de T008). La base y el CRM se leen con `Settings` del bot."""

from __future__ import annotations

from pydantic import AliasChoices, Field, SecretStr
from pydantic_settings import BaseSettings, SettingsConfigDict

# Techos documentados por Meta (por hora y cuenta) y arranque al 80 % (decisión del dueño, 15/10).
TECHO_META_H = {"PRIVADA": 750, "DM": 3750, "PUBLICA": 375}
ARRANQUE_PCT = 80


class AjustesPortero(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", extra="ignore", populate_by_name=True)

    secreto_app_instagram: SecretStr = Field(
        SecretStr(""), validation_alias=AliasChoices("META_APP_SECRET_IG", "INSTAGRAM_APP_SECRET")
    )
    secreto_app_facebook: SecretStr = Field(
        SecretStr(""), validation_alias=AliasChoices("META_APP_SECRET_FB", "FACEBOOK_APP_SECRET")
    )
    token_verificacion: SecretStr = Field(
        SecretStr(""), validation_alias=AliasChoices("META_WEBHOOK_VERIFY_TOKEN", "META_VERIFY_TOKEN")
    )
    clave_transito: SecretStr = Field(SecretStr(""), validation_alias="REDES_CLAVE_TRANSITO")
    servicio_token: SecretStr = Field(SecretStr(""), validation_alias="PORTERO_SERVICIO_TOKEN")
    catalogo_url: str = Field("", validation_alias="CRM_CATALOGO_URL")
    bot_url: str = Field("", validation_alias="PORTERO_BOT_URL")
    bot_token: SecretStr = Field(SecretStr(""), validation_alias="PORTERO_BOT_TOKEN")
    version_api: str = Field(
        "v21.0",
        validation_alias=AliasChoices("META_GRAPH_VERSION", "META_API_VERSION"),
        pattern=r"^v\d{1,3}\.\d$",
    )
    timeout_s: float = Field(10.0, gt=0, le=30, validation_alias="PORTERO_TIMEOUT_S")
    puerto: int = Field(8011, ge=1024, le=65535, validation_alias="PORTERO_PUERTO")
    # El CRM es el dueño de las credenciales; la renovación local queda apagada salvo decisión expresa.
    renovar_en_portero: bool = Field(False, validation_alias="PORTERO_RENOVAR_TOKEN")
    numero_whatsapp: str = Field("", validation_alias="CONVERSATION_WHATSAPP_NUMERO")
    ambito: str = Field("", validation_alias="PORTERO_AMBITO")  # ámbito de las cuentas de red en el bot
    # Seguridad operativa: cada clase arranca usando solo este % del techo de Meta (decisión del dueño: 80).
    cupo_inicial_pct: int = Field(80, ge=1, le=100, validation_alias="PORTERO_CUPO_INICIAL_PCT")
    # Frenos de cuenta
    freno_rechazos: int = Field(3, ge=1, le=20, validation_alias="PORTERO_FRENO_RECHAZOS")
    freno_minutos: int = Field(60, ge=1, le=1440, validation_alias="PORTERO_FRENO_MINUTOS")
    lease_s: int = Field(60, ge=10, le=600, validation_alias="PORTERO_LEASE_S")

    def secretos_instagram(self) -> tuple[str, ...]:
        # Una app con producto Instagram firma con su secreto; con Facebook Login, con el de Facebook.
        propios = (
            self.secreto_app_instagram.get_secret_value(),
            self.secreto_app_facebook.get_secret_value(),
        )
        return tuple(v for v in propios if v)

    def secretos_facebook(self) -> tuple[str, ...]:
        v = self.secreto_app_facebook.get_secret_value()
        return (v,) if v else ()
