"""Lo que el modelo del agente devuelve y lo que el bot le pide (spec 041, plan §3.1).

El bot no confía en el servicio de modelos: valida otra vez el esquema (`extra="forbid"`, lista cerrada de
herramientas, burbujas de 1 a 8, acciones hasta 3). Una salida que no valida es `salida_invalida`.
"""

from typing import Literal

from pydantic import BaseModel, ConfigDict, Field

HERRAMIENTAS = (
    "inscribir",
    "ofrecer_vip",
    "enviar_datos_pago",
    "registrar_captura",
    "enviar_grupo",
    "calificar",
    "cambiar_etapa",
    "pasar_a_humano",
    "agendar_cita",
    "detener_mensajes",
    "proponer_testimonio",  # spec 044: solo en el modo resumen_clase del diálogo del testimonio
)
MOTIVOS_DE_PASE = (
    "pago",
    "delicado",
    "precio_programa",
    "molestia",
    "sin_dato",
    "pidio_persona",
    "tope_diario",
    "respaldo",
)
# Por qué un modelo no respondió (los que informa el servicio y los que pone el bot).
MOTIVOS_DE_FALLO = (
    "saturado",
    "timeout",
    "sin_sesion",
    "sesion_vencida",
    "limite_plan",
    "modelo_no_disponible",
    "salida_invalida",
    "error",
)


class AccionPropuesta(BaseModel):
    """Una acción que el modelo PROPONE. El nombre puede no estar en la lista: se rechaza como desconocida."""

    model_config = ConfigDict(extra="forbid")
    herramienta: str = Field(min_length=1, max_length=60)
    parametros: dict = Field(default_factory=dict)


class SalidaAgente(BaseModel):
    model_config = ConfigDict(extra="forbid")
    tipo: Literal["informativa", "conversacional", "pase"]
    burbujas: list[str] = Field(min_length=1, max_length=8)
    fuentes: list[str] = Field(default_factory=list, max_length=20)
    acciones: list[AccionPropuesta] = Field(default_factory=list, max_length=3)
    tema_delicado: bool = False
    sin_dato: bool = False


class RespuestaModelo(BaseModel):
    """La respuesta HTTP del servicio de modelos."""

    model_config = ConfigDict(extra="ignore")
    disponible: bool
    proveedor: Literal["SUSCRIPCION", "CLAVE_API", "FALSO"] | None = None
    modelo: str | None = None
    ms_cola: int | None = None
    ms_modelo: int | None = None
    tokens_entrada: int | None = None
    tokens_salida: int | None = None
    motivo: str | None = None
    salida: SalidaAgente | None = None
