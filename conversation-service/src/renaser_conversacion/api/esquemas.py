from datetime import datetime
from uuid import UUID

from pydantic import BaseModel


class ErrorEstandar(BaseModel):
    code: str
    message: str
    correlation_id: str
    retryable: bool
    details: dict | None = None


class Ingreso(BaseModel):
    aceptados: int
    duplicados: int


class SesionCreada(BaseModel):
    csrf_token: str
    expires_at: datetime
    operador_id: UUID
    scopes: list[str]
