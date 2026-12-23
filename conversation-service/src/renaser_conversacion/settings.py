from decimal import Decimal
from typing import Literal
from uuid import UUID

import httpx
from pydantic import Field, SecretStr, model_validator
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_prefix="CONVERSATION_", env_file=".env", extra="ignore")
    environment: Literal["development", "test", "production"] = "development"
    database_url: SecretStr = SecretStr("")
    database_schema: str = Field(default="conversacion", pattern=r"^[a-z][a-z0-9_]{0,62}$")
    model_mode: Literal["fake", "disabled", "real"] = "fake"
    # Modelo real (OpenAI-compatible; DeepSeek por decisión del 2026-10-05): solo con model_mode=real.
    model_name: str = "deepseek-flash"
    model_base_url: str = "https://api.deepseek.com"
    model_api_key: SecretStr = SecretStr("")
    # Tope mensual de IA que el worker asegura cada mes (hora de Lima). Sin valor, se fija a mano
    # con tools/presupuesto.py; sin presupuesto vigente el bot no llama al modelo y deriva.
    presupuesto_modelo_usd_mes: Decimal | None = Field(default=None, gt=0)
    # Si una conversación pasó a una persona y nadie del equipo la tomó, cuando la persona vuelve a
    # escribir pasados estos minutos la retoma el bot: nadie queda sin respuesta por falta de operadores.
    devolver_al_bot_min: int | None = Field(default=10, ge=1, le=1440)
    channel_mode: Literal["fake", "meta"] = "fake"
    meta_app_secret: SecretStr = SecretStr("solo-desarrollo-firma")
    # Clave (base64 de 16, 24 o 32 bytes) con la que se cifra el código de Yape mientras espera su turno
    # (spec 022/023). Sin ella se deriva del secreto de la app de Meta, que el API y el worker ya comparten.
    pagos_yape_clave: SecretStr = SecretStr("")
    meta_verify_token: SecretStr = SecretStr("solo-desarrollo-verificacion")
    # Varios números (spec 025). `meta_app_id` es el client_id con el que se cambia el code del registro
    # integrado; el client_secret es `meta_app_secret`. `clave_tokens` (base64 de 32 bytes) cifra el token de
    # cada número en la base (AES-GCM): sin ella no se pueden conectar números nuevos.
    meta_app_id: str = Field(default="", pattern=r"^([0-9]{5,20})?$")
    # La cuenta de WhatsApp (WABA) del número principal, que no guarda la suya: de ahí se leen sus plantillas
    # aprobadas (workers/plantillas.py). La misma WHATSAPP_BUSINESS_ACCOUNT_ID del CRM.
    meta_waba_id: str = Field(default="", pattern=r"^([0-9]{5,20})?$")
    clave_tokens: SecretStr = SecretStr("")
    # Cuánto tiempo calla el bot en un chat después de que el dueño escribe desde su celular (coexistencia).
    celular_pausa_min: int = Field(default=720, ge=1, le=10080)
    # Canal real (T047): apagado salvo channel_mode=meta con token y versión explícitos.
    meta_token: SecretStr = SecretStr("")
    meta_api_version: str = Field(default="v21.0", pattern=r"^v\d{1,3}\.\d$")
    meta_timeout_s: float = Field(default=10, gt=0, le=30)
    # Archivos que manda el equipo desde el chat (spec 053): Meta puede tardar en bajar uno grande antes de
    # contestar. Salen por su propia fila para no frenar a los demás.
    archivo_timeout_s: float = Field(default=60, gt=0, le=120)
    archivo_lease_s: int = Field(default=90, ge=20, le=300)
    # Números conectados por YCloud (proveedor de tecnología de Meta). Sin clave, un número `ycloud` no envía:
    # el mensaje se rechaza con un motivo claro y nunca cae al canal de Meta. El secreto firma el webhook
    # `/webhooks/ycloud`; sin él ese endpoint responde 503 en vez de aceptar firmas contra una clave vacía.
    ycloud_api_key: SecretStr = SecretStr("")
    ycloud_webhook_secret: SecretStr = SecretStr("")
    ycloud_base_url: str = Field(default="https://api.ycloud.com/v2", pattern=r"^https://\S+$")
    ycloud_tolerancia_s: int = Field(default=300, ge=30, le=3600)
    session_secure: bool = False
    session_hours: int = Field(default=8, ge=1, le=24)
    db_timeout_s: float = Field(default=1, gt=0, le=10)
    # Con un reintento de formato el modelo puede necesitar dos llamadas: 8 s de margen.
    model_timeout_s: float = Field(default=8, gt=0, le=30)
    lease_seconds: int = Field(default=30, ge=10, le=120)
    burst_seconds: float = Field(default=0.3, ge=0, le=3)
    response_limit: int = Field(default=30, ge=1, le=100)
    # Lo que escribe el equipo en un mismo chat por hora (spec 052): una persona conversando no debe toparse
    # con el tope del bot. Es solo un freno a un error que repita envíos.
    manual_limit: int = Field(default=500, ge=1, le=2000)
    model_request_limit: int = Field(default=2, ge=1, le=5)
    # Tope por turno (suma el reintento de formato). Se reserva al llamar; se cobra lo usado (~2.000).
    model_token_limit: int = Field(default=10000, ge=256, le=10000)
    crm_base_url: str = ""
    crm_token: SecretStr = SecretStr("")
    crm_cuentas: frozenset[UUID] = frozenset()
    crm_timeout_s: float = Field(default=2, gt=0, le=10)
    crm_permitir_http_local: bool = False
    # La credencial con la que el CRM llama al bot (la de envíos). Con ella el worker deja lista la
    # Consola del equipo (spec 011) sin pasos a mano: infraestructura/consola.py. Solo se guarda su sha256.
    consola_token: SecretStr = SecretStr("")
    # Retención (FR-030). Sin valor no se purga nada: un default no borra historial real.
    retencion_historial_dias: int | None = Field(default=None, ge=1, le=3650)
    # Audio y presupuesto (US5). Sin configuración explícita el STT real permanece apagado.
    stt_mode: Literal["disabled", "fake", "openai"] = "disabled"
    stt_api_key: SecretStr = SecretStr("")
    stt_model: str = ""
    stt_base_url: str = ""
    stt_timeout_s: float = Field(default=15, gt=0, le=60)
    stt_confianza_minima: float = Field(default=0.6, ge=0, le=1)
    stt_precio_minuto: Decimal | None = Field(default=None, gt=0)
    model_precio_1k_tokens: Decimal | None = Field(default=None, gt=0)
    media_dir: str = ""
    circuito_fallos: int = Field(default=3, ge=1, le=20)
    circuito_abierto_s: int = Field(default=60, ge=5, le=3600)
    # Grupo al que se invita a quien llega desde Facebook, Instagram o TikTok. Vacío: el equipo
    # lo comparte a mano (la conversación queda pendiente de atención humana).
    grupo_whatsapp_url: str = Field(
        default="", pattern=r"^(https://chat\.whatsapp\.com/[A-Za-z0-9]{10,40})?$"
    )
    # Postulantes de EX (spec 007). Apagado: el paso no actúa, /v1/ex/* responde 404 y el worker no
    # arranca nada nuevo. fake: EX simulado dentro del servicio. real: EX en ex_base_url (solo el origen).
    ex_mode: Literal["disabled", "fake", "real"] = "disabled"
    ex_base_url: str = ""
    # Un secreto por dirección: entrada firma lo que EX manda al bot; salida, lo que el bot manda a EX.
    ex_secreto_entrada: SecretStr = SecretStr("solo-desarrollo-ex-entrada")
    ex_secreto_salida: SecretStr = SecretStr("solo-desarrollo-ex-salida")
    ex_timeout_s: float = Field(default=3, gt=0, le=10)
    # Contrato EX v2 (spec 014): 1 no llama a /api/v2 y responde 404 en /v1/ex/resultados; 2 consulta
    # el contexto de vacantes y recibe resultados. Solo se pone 2 cuando EX tenga su lado (C-10).
    ex_version: int = Field(default=1, ge=1, le=2)
    # EX simulado v2 (C-9): fichero JSON de contextos por postulacionRef. Vacío: los fixtures del
    # repositorio (infraestructura/ex_fake_contextos.json); sin fixture, el contexto por defecto.
    ex_fake_contexto: str = ""

    # Agente con IA (spec 041). Apagado por defecto: sin ello el bot se comporta exactamente como hoy.
    # `real` llama a `agente_url` (servicio de modelos, red interna); `falso` es el modelo en proceso.
    agente_modo: Literal["apagado", "real", "falso"] = "apagado"
    agente_url: str = ""
    agente_token: SecretStr = SecretStr("")
    agente_timeout_s: float = Field(default=20, gt=0, le=60)
    agente_trabajadores: int = Field(default=4, ge=1, le=16)
    agente_pausa_min_s: float = Field(default=2, ge=0, le=10)
    agente_pausa_max_s: float = Field(default=6, ge=1, le=20)

    # Alertas del pase a una persona (spec 042, R20). Apagadas por defecto: `falso` solo registra (no encola
    # ningún envío) y `real` envía las plantillas aprobadas por la cola de siempre.
    alertas_modo: Literal["apagado", "falso", "real"] = "apagado"
    # Publicador asistido de grupos (spec 044, G2). Apagado por defecto: `falso` solo registra y `real`
    # entrega el mensaje a la administradora con la cola de siempre.
    publicador_modo: Literal["apagado", "falso", "real"] = "apagado"
    # Aviso al CRM de que la persona respondió, para que entregue su lección pendiente (spec 044, G5, FR-21).
    lecciones_modo: Literal["apagado", "falso", "real"] = "apagado"
    # Pedido de resumen, permiso y video del testimonio (spec 044, G6 y G7). Apagado por defecto.
    testimonios_modo: Literal["apagado", "falso", "real"] = "apagado"
    # Coach de conversaciones (spec 043, R24). Apagado por defecto: no lee, no califica y no gasta.
    # `falso` usa el juez falso en proceso; `real` llama al servicio de modelos con su sesión de suscripción.
    coach_modo: Literal["apagado", "falso", "real"] = "apagado"
    coach_tope_diario: int = Field(default=200, ge=1, le=10000)  # calificaciones con modelo por día de Lima

    # Cuántos días se guarda la imagen de una captura de pago (spec 042, A-03); se borra antes al resolverla.
    captura_retencion_dias: int = Field(default=30, ge=1, le=365)

    @model_validator(mode="after")
    def validar_archivos(self):
        if self.archivo_lease_s <= self.archivo_timeout_s + 15:
            raise ValueError("La reserva de un archivo debe superar la espera del canal con margen")
        return self

    @model_validator(mode="after")
    def validar_alertas(self):
        if self.environment == "production" and self.alertas_modo == "falso":
            raise ValueError("Producción no admite el modo falso de las alertas")
        return self

    @model_validator(mode="after")
    def validar_modos_de_ensayo_de_grupos(self):
        for nombre in ("publicador_modo", "testimonios_modo", "lecciones_modo"):
            if self.environment == "production" and getattr(self, nombre) == "falso":
                raise ValueError(f"Producción no admite el modo falso ({nombre})")
        return self

    @model_validator(mode="after")
    def validar_coach(self):
        if self.coach_modo == "real" and not (self.agente_url and self.agente_token.get_secret_value()):
            raise ValueError("El coach real exige el servicio de modelos: CONVERSATION_AGENTE_URL y _TOKEN")
        if self.environment == "production" and self.coach_modo == "falso":
            raise ValueError("Producción no admite el modo falso del coach")
        return self

    @model_validator(mode="after")
    def validar_agente(self):
        if self.agente_modo == "apagado":
            return self
        if self.agente_pausa_min_s > self.agente_pausa_max_s:
            raise ValueError("La pausa mínima del agente no puede superar a la máxima")
        if self.lease_seconds <= self.agente_timeout_s + self.crm_timeout_s * 3 + 5:
            raise ValueError("El lease debe cubrir el modelo del agente, el CRM y la escritura con margen")
        if self.agente_modo == "real":
            url = httpx.URL(self.agente_url or "http://")
            if not self.agente_url or url.username or url.password or url.query or url.fragment:
                raise ValueError("El agente real exige el origen del servicio de modelos sin credenciales")
            if not self.agente_token.get_secret_value():
                raise ValueError("El agente real exige CONVERSATION_AGENTE_TOKEN")
        if self.environment == "production" and self.agente_modo == "falso":
            raise ValueError("Producción no admite el modelo falso del agente")
        return self

    @model_validator(mode="after")
    def validar_produccion(self):
        if self.lease_seconds <= self.model_timeout_s + 2:
            raise ValueError("El lease debe superar el timeout del modelo con margen de confirmación")
        self._validar_ex()
        if self.stt_mode != "disabled":
            if self.lease_seconds <= self.stt_timeout_s + 2:
                raise ValueError("El lease debe superar el timeout de transcripción con margen")
            if not self.media_dir:
                raise ValueError("La transcripción exige un directorio privado de medios")
        if self.stt_mode == "openai":
            if not self.stt_api_key.get_secret_value() or not self.stt_model:
                raise ValueError("El STT real exige credencial y modelo explícitos")
            if self.stt_precio_minuto is None:
                raise ValueError("El STT real exige tarifa configurada para reservar presupuesto")
            if self.stt_base_url:
                stt = httpx.URL(self.stt_base_url)
                if stt.scheme != "https" or stt.username or stt.password or stt.query:
                    raise ValueError("El origen STT debe ser HTTPS y sin credenciales en la URL")
        elif self.stt_api_key.get_secret_value():
            raise ValueError("La credencial STT solo se admite con stt_mode=openai")
        if self.model_mode == "real":
            if not self.model_api_key.get_secret_value() or not self.model_name:
                raise ValueError("El modelo real exige credencial y nombre explícitos")
            if self.model_precio_1k_tokens is None:
                raise ValueError("El modelo real exige tarifa configurada para reservar presupuesto")
            modelo = httpx.URL(self.model_base_url)
            if modelo.scheme != "https" or modelo.username or modelo.password or modelo.query:
                raise ValueError("El origen del modelo debe ser HTTPS y sin credenciales en la URL")
        elif self.model_api_key.get_secret_value():
            raise ValueError("La credencial del modelo solo se admite con model_mode=real")
        if self.environment == "production":
            clave = self.pagos_yape_clave.get_secret_value()
            if not clave:
                raise ValueError(
                    "Falta CONVERSATION_PAGOS_YAPE_CLAVE: en producción el código de Yape se cifra con una "
                    "clave propia (base64 de 16, 24 o 32 bytes, por ejemplo `openssl rand -base64 32`); el "
                    "respaldo derivado del secreto de Meta solo vale en desarrollo y pruebas"
                )
            from renaser_conversacion.portero.cifrado import ErrorCifrado, cifrar  # noqa: PLC0415

            try:
                cifrar(clave, "x")
            except ErrorCifrado as exc:
                raise ValueError(
                    "CONVERSATION_PAGOS_YAPE_CLAVE debe ser base64 de 16, 24 o 32 bytes "
                    "(`openssl rand -base64 32`)"
                ) from exc
        if self.clave_tokens.get_secret_value():
            from renaser_conversacion.infraestructura.cifrado import (  # noqa: PLC0415
                ErrorCifrado,
                validar_clave,
            )

            try:
                validar_clave(self.clave_tokens.get_secret_value())
            except ErrorCifrado as exc:
                raise ValueError(
                    "CONVERSATION_CLAVE_TOKENS debe ser base64 de 32 bytes (`openssl rand -base64 32`)"
                ) from exc
        if self.channel_mode == "meta":
            if not self.meta_token.get_secret_value():
                raise ValueError("El canal Meta exige token explícito")
            if self.meta_app_secret.get_secret_value().startswith("solo-desarrollo"):
                raise ValueError("El canal Meta exige el secreto real de la app para validar el webhook")
            if self.lease_seconds <= self.meta_timeout_s * 2 + 2:
                raise ValueError("El lease debe cubrir subida de medio y envío con margen")
        elif self.meta_token.get_secret_value():
            raise ValueError("El token de Meta solo se admite con channel_mode=meta")
        if self.crm_base_url:
            url = httpx.URL(self.crm_base_url)
            local = url.host in ("localhost", "127.0.0.1", "::1")
            http_local = self.crm_permitir_http_local and self.environment != "production" and local
            if url.scheme != "https" and not (url.scheme == "http" and http_local):
                raise ValueError("CRM requiere HTTPS; HTTP solo se admite explícitamente en loopback local")
            if url.username or url.password or url.query or url.fragment or url.path not in ("", "/"):
                raise ValueError("El origen CRM no puede contener credenciales, rutas ni parámetros")
            if not self.crm_token.get_secret_value() or not self.crm_cuentas:
                raise ValueError("La integración CRM exige credencial y cuentas autorizadas")
            if any(c.version != 7 for c in self.crm_cuentas):
                raise ValueError("Las cuentas de conversación deben ser UUIDv7")
            if self.lease_seconds <= self.crm_timeout_s * 3 + 2:
                raise ValueError("El lease debe cubrir consulta, operación y recuperación CRM con margen")
        elif self.crm_token.get_secret_value() or self.crm_cuentas:
            raise ValueError("La credencial y las cuentas requieren un origen CRM configurado")
        if self.environment == "production":
            if not self.session_secure or not self.database_url.get_secret_value():
                raise ValueError("Producción requiere base propia y cookie segura")
            if self.meta_app_secret.get_secret_value().startswith("solo-desarrollo"):
                raise ValueError("Producción requiere secreto del canal configurado")
            if self.stt_mode == "fake":
                raise ValueError("Producción no admite transcripción falsa")
            if self.channel_mode == "fake":
                raise ValueError("Producción exige el canal real configurado")
            if self.model_mode == "fake":
                # El motor falso contesta «Propuesta de prueba»: nunca a personas reales.
                raise ValueError("Producción no admite el modelo falso; use real o disabled")
        return self

    def _validar_ex(self):
        if self.lease_seconds <= self.ex_timeout_s + 2:
            raise ValueError("El lease debe superar el timeout de EX con margen")
        if self.ex_base_url:
            url = httpx.URL(self.ex_base_url)
            if url.username or url.password or url.query or url.fragment or url.path not in ("", "/"):
                raise ValueError("El origen de EX no puede contener credenciales, rutas ni parámetros")
        if self.environment == "production" and self.ex_mode == "fake":
            raise ValueError("Producción no admite el EX simulado")
        if self.ex_fake_contexto and self.ex_mode != "fake":
            raise ValueError("El fichero de contextos solo se admite con el EX simulado")
        if self.environment == "production" and self.ex_base_url:
            if httpx.URL(self.ex_base_url).scheme != "https":
                raise ValueError("En producción el origen de EX debe ser HTTPS")
        if self.ex_mode == "real":
            if not self.ex_base_url or httpx.URL(self.ex_base_url).scheme != "https":
                raise ValueError("EX real exige un origen HTTPS")
            entrada = self.ex_secreto_entrada.get_secret_value()
            salida = self.ex_secreto_salida.get_secret_value()
            if any(len(s) < 32 or s.startswith("solo-desarrollo") for s in (entrada, salida)):
                raise ValueError("EX real exige secretos propios de al menos 32 caracteres")
            if entrada == salida:
                raise ValueError("EX exige un secreto distinto por dirección")
