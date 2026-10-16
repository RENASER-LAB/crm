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


class Entrada(BaseModel):
    cuenta_externa: str = Field(min_length=1)
    provider_message_id: str = Field(min_length=1)
    remitente: str = Field(pattern=r"^[0-9]{5,20}$")
    tipo: str
    texto: str = Field(default="", max_length=4096)
    timestamp: datetime
    contenido: dict[str, Any]
