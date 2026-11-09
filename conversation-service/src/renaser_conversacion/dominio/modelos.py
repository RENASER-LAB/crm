import hashlib
import json
from datetime import UTC, datetime
from typing import Any, Literal
from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field
from uuid6 import uuid7


def nuevo_id() -> UUID:
    return uuid7()


def ahora() -> datetime:
    return datetime.now(UTC)


def digest(valor: Any) -> str:
    return hashlib.sha256(
        json.dumps(valor, sort_keys=True, separators=(",", ":"), ensure_ascii=False, default=str).encode()
    ).hexdigest()


class ErrorDominio(Exception):
    def __init__(self, code: str, message: str, status: int = 409, retryable: bool = False):
        self.code, self.message, self.status, self.retryable = code, message, status, retryable
        super().__init__(message)


class DatoCaptado(BaseModel):
    model_config = ConfigDict(extra="forbid")
    campo: Literal["nombre", "ciudad", "interes", "telefono_no_verificado", "correo_no_verificado"]
    valor: str = Field(min_length=1, max_length=256)
    sujeto: Literal["interlocutor"] = "interlocutor"
    evidencia: str = Field(min_length=1, max_length=4096)
    confianza: float = Field(default=1, ge=0, le=1)


# Lo que quiere la persona, según el modelo. El texto de cada acción lo pone el código (dominio/menu):
# el modelo entiende cualquier forma de decirlo, pero no redacta lo que se envía.
Accion = Literal[
    "RESPONDER", "SALUDO", "EVENTOS", "INSCRIBIR", "PERSONA", "RECLAMO", "TERCERO", "CORTESIA", "BAJA", "OTRO"
]


class Propuesta(BaseModel):
    model_config = ConfigDict(extra="forbid")
    respuesta: str = Field(min_length=1, max_length=4096)
    datos: list[DatoCaptado] = Field(default_factory=list, max_length=10)
    fuentes: list[str] = Field(default_factory=list, max_length=20)
    derivar: bool = False
    motivo: str = ""
    accion: Accion = "RESPONDER"
    # Spec 013: el enlace de grupo que esta respuesta manda (y, si la persona eligió, para qué
    # campaña). Se anota en la
    # misma transacción que la respuesta (`Cola.completar`): un turno descartado no deja un envío que
    # no salió.
    efecto_grupo: dict | None = None


# IA de postulantes (spec 014): un juego cerrado de acciones y de temas. El texto lo compone el código
# con los hechos de EX; el modelo entiende la pregunta y elige.
AccionPostulante = Literal[
    "PROCESO",
    "DUDA",
    "VACANTE",
    "ETAPA",
    "RESULTADO",
    "ACLARAR",
    "EVENTOS",
    "PERSONA",
    "BAJA",
    "CORTESIA",
    "OTRO",
]
TemaPostulante = Literal[
    "resumen",
    "descripcion",
    "proposito",
    "responsabilidades",
    "requisitos",
    "ubicacion",
    "modalidad",
    "horario",
    "remuneracion",
    "tipoContrato",
    "beneficios",
    "etapa",
    "accion",
    "siguiente",
    "procedimiento",
    "plazos",
    "duracion",
    "ingreso",
    "resultado",
]


class SalidaPostulante(BaseModel):
    """Lo que devuelve la IA de postulantes. `postulacion` es una referencia de las recibidas; `fuentes`,
    IDs de las FAQ para postulantes recibidas; `datos` siempre queda vacío (lo de la persona lo tiene EX)."""

    model_config = ConfigDict(extra="forbid")
    accion: AccionPostulante
    temas: list[TemaPostulante] = Field(default_factory=list, max_length=8)
    postulacion: str | None = Field(default=None, max_length=64)
    fuentes: list[str] = Field(default_factory=list, max_length=5)
    datos: list[DatoCaptado] = Field(default_factory=list, max_length=10)
    motivo: str = Field(default="", max_length=200)


class Entrada(BaseModel):
    cuenta_externa: str = Field(min_length=1)
    provider_message_id: str = Field(min_length=1)
    remitente: str = Field(pattern=r"^[0-9]{5,20}$")
    tipo: str
    texto: str = Field(default="", max_length=4096)
    timestamp: datetime
    contenido: dict[str, Any]
    nombre_perfil: str | None = Field(default=None, max_length=80)  # perfil de WhatsApp (spec 024)


class Eco(BaseModel):
    """Lo que el dueño escribió desde la app WhatsApp Business de su celular (coexistencia, spec 025). Llega
    como `smb_message_echoes`: `de` es el número del negocio y `destinatario`, la persona."""

    cuenta_externa: str = Field(min_length=1)
    provider_message_id: str = Field(min_length=1)
    destinatario: str = Field(pattern=r"^[0-9]{5,20}$")
    tipo: str
    texto: str = Field(default="", max_length=4096)
    timestamp: datetime
    contenido: dict[str, Any]


class CicloCuenta(BaseModel):
    """Aviso `account_update` sobre la cuenta de WhatsApp (WABA) de un número: Meta lo desconectó o volvió."""

    evento: Literal["OFFBOARDED", "RECONNECTED", "PARTNER_REMOVED"]
    waba_id: str = Field(pattern=r"^[0-9]{5,20}$")
    motivo: str | None = Field(default=None, max_length=100)
