"""Configuración del servicio. Única fuente: variables de entorno (o .env).

Se lee una vez al arrancar. Si algo crítico falta o es inválido, el servicio
no arranca: es mejor fallar temprano que a mitad de la demo.
"""
from __future__ import annotations

from functools import lru_cache
from pathlib import Path

from pydantic import Field
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(
        # Orden = prioridad ascendente: el .env local de agent-service (ignorado por
        # git) pisa al ../.env del monorepo. Las variables de entorno reales pisan a ambos.
        env_file=("../.env", ".env"),
        env_file_encoding="utf-8",
        extra="ignore",
    )

    # --- Modelo de lenguaje -------------------------------------------------
    # Formato "proveedor:modelo". Cambiar de proveedor es cambiar esta variable:
    #   deepseek:deepseek-flash · anthropic:claude-opus-5
    agent_llm_model: str = Field(default="deepseek:deepseek-flash", alias="AGENT_LLM_MODEL")
    # Timeout del modelo cuando quien lo crea no pide otro (llm.crear_modelo).
    agent_llm_timeout_s: float = Field(default=3.5, alias="AGENT_LLM_TIMEOUT_S")
    # AGENT_BUDGET_S, AGENT_MIN_CONFIDENCE, AGENT_HISTORY_TURNS y AGENT_DATABASE_URL eran del grafo
    # `chatbot` (bot de Spring, ya quitado): si siguen en el entorno se ignoran (extra="ignore").

    # --- Asistente del equipo (consola: resumir, redactar) --------------------
    # Sin el presupuesto de 5 s de WhatsApp: una persona espera mirando un «Resumiendo…».
    # Spring corta a los 30 s (renaser.agente.consola.timeout-ms): el presupuesto va por debajo.
    agent_consola_timeout_s: float = Field(default=20.0, gt=0, alias="AGENT_CONSOLA_TIMEOUT_S")
    agent_consola_budget_s: float = Field(default=25.0, gt=0, alias="AGENT_CONSOLA_BUDGET_S")

    # --- Revisión de landings (campañas) ----------------------------------------
    # Corre en segundo plano tras guardar una versión: nadie espera en un chat, por eso 45 s.
    revision_budget_s: float = Field(default=45.0, gt=0, alias="AGENT_REVISION_BUDGET_S")

    # --- Redactar mensaje (agenda: recordatorio o encuesta como texto libre) ------
    # Spring corta a los 4 s (renaser.agente.mensaje-libre-timeout-ms) y entonces manda su texto de
    # respaldo: aquí va por debajo, y el modelo con algo menos para que la ruta conteste a tiempo.
    mensaje_budget_s: float = Field(default=3.5, gt=0, alias="AGENT_MENSAJE_BUDGET_S")

    # --- Redactar flyer (specs/003) --------------------------------------------
    # Una persona espera en la consola. Spring espera 50 s (renaser.campanas.flyers.redaccion-timeout-ms):
    # aquí 45, para que la ruta conteste «no disponible» con su motivo antes de que Spring corte.
    flyer_budget_s: float = Field(default=45.0, gt=0, alias="AGENT_FLYER_BUDGET_S")

    # --- Analista de proyecto (spec 028): con qué piensa ---------------------------------------
    # chatgpt = la suscripción de ChatGPT, ejecutando el CLI de Codex con una sesión propia en
    # AGENTES_CODEX_HOME/auth.json; apikey = la clave del proveedor de AGENT_LLM_MODEL (DeepSeek hoy);
    # falso = determinista y sin red (pruebas y e2e). Vacío: chatgpt si hay sesión, si no apikey.
    agentes_auth: str = Field(default="", alias="AGENTES_AUTH")
    agentes_codex_home: Path = Field(default=Path("./trabajo/codex"), alias="AGENTES_CODEX_HOME")
    agentes_modelo: str = Field(default="gpt-6.1-sol", alias="AGENTES_MODELO")
    # minimal | low | medium | high | xhigh | max
    agentes_esfuerzo: str = Field(default="xhigh", alias="AGENTES_ESFUERZO")
    # Tope TOTAL de una tarea (espera del candado + modelo). Con xhigh puede tardar minutos.
    agentes_timeout_s: float = Field(default=900.0, gt=0, alias="AGENTES_TIMEOUT_S")
    # Ejecutable del CLI de Codex (en la imagen está en el PATH).
    agentes_codex_bin: str = Field(default="codex", alias="AGENTES_CODEX_BIN")
    # USD por millón de tokens de la clave de API, para estimar el costo del respaldo. Sin ellos, costoUsd = null.
    agentes_precio_entrada_usd_mtok: float | None = Field(default=None, ge=0, alias="AGENTES_PRECIO_ENTRADA_USD_MTOK")
    agentes_precio_salida_usd_mtok: float | None = Field(default=None, ge=0, alias="AGENTES_PRECIO_SALIDA_USD_MTOK")

    # --- Chat de ventas (spec 041): POST /agent/conversacion/responder ----------------------------
    # Secreto compartido con el bot (cabecera X-Agente-Token). Vacío = la ruta responde 401 siempre.
    agente_token: str = Field(default="", alias="AGENTE_TOKEN")
    # Sesión de ChatGPT PROPIA del chat (volumen agentes-codex-chat): un reporte de 15 minutos no hace esperar al chat.
    agentes_chat_codex_home: Path = Field(default=Path("./trabajo/codex-chat"), alias="AGENTES_CHAT_CODEX_HOME")
    # Vacío = el mismo modelo de AGENTES_MODELO.
    agentes_chat_modelo: str = Field(default="", alias="AGENTES_CHAT_MODELO")
    # El del analista es xhigh (minutos); el chat usa low. La medición (tools/medir_latencia_chat.py) decide el valor final.
    agentes_chat_esfuerzo: str = Field(default="low", alias="AGENTES_CHAT_ESFUERZO")
    # Tope de UNA llamada, por debajo de los 20 s del bot: responde el servicio (`timeout`) y no el corte del bot.
    agente_chat_timeout_s: float = Field(default=18.0, gt=0, alias="AGENTE_CHAT_TIMEOUT_S")
    agente_chat_margen_s: float = Field(default=1.5, ge=0, alias="AGENTE_CHAT_MARGEN_S")
    agente_chat_cola_max: int = Field(default=3, ge=0, alias="AGENTE_CHAT_COLA_MAX")
    # Estimación del tiempo de servicio mientras no hay llamadas medidas.
    agente_chat_s_inicial_s: float = Field(default=8.0, gt=0, alias="AGENTE_CHAT_S_INICIAL_S")
    agente_chat_pausa_limite_min: float = Field(default=30.0, ge=0, alias="AGENTE_CHAT_PAUSA_LIMITE_MIN")
    # Qué hace el exceso (saturado): botones = responde `saturado` y el bot cae a sus botones; clave = usa la clave de API
    # (solo si hay una configurada).
    agente_chat_respaldo_saturacion: str = Field(default="botones", alias="AGENTE_CHAT_RESPALDO_SATURACION")
    # La clave de API NO se usa en el chat salvo que Ricardo lo active: con false, ni el reintento ante sin sesion / sesion vencida /
    # limite del plan ni el exceso (saturado) la tocan, aunque haya una en el entorno; el bot cae a botones + pase a humano.
    agente_chat_respaldo_clave: bool = Field(default=False, alias="AGENTE_CHAT_RESPALDO_CLAVE")
    # Solo para pruebas con AGENTES_AUTH=falso: multiplica las esperas simuladas ([[tarda:N]]).
    agentes_falso_escala: float = Field(default=1.0, gt=0, alias="AGENTES_FALSO_ESCALA")

    # --- Claves de los proveedores -----------------------------------------
    # Una por proveedor. Van aquí, y no sueltas en os.environ, para que una clave
    # puesta en el .env encienda el modelo igual que cualquier otra variable:
    # pydantic-settings lee el archivo, pero NO lo exporta al entorno del proceso.
    # Quien manda sigue siendo el entorno real (variable > .env), como el resto.
    deepseek_api_key: str | None = Field(default=None, alias="DEEPSEEK_API_KEY")
    anthropic_api_key: str | None = Field(default=None, alias="ANTHROPIC_API_KEY")

    # --- Vault (Markdown curado por marketing) ------------------------------
    agent_vault_path: Path = Field(default=Path("../vault"), alias="AGENT_VAULT_PATH")

    # --- Servidor -------------------------------------------------------------
    # Red privada (docs/09): solo escucha en localhost salvo que se indique lo contrario.
    agent_host: str = Field(default="127.0.0.1", alias="AGENT_HOST")
    agent_port: int = Field(default=8000, alias="AGENT_PORT")

    @property
    def llm_provider(self) -> str:
        return self.agent_llm_model.split(":", 1)[0]


@lru_cache
def get_settings() -> Settings:
    return Settings()
