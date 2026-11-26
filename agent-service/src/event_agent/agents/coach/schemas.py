"""Esquemas del coach (spec 043): `calificar` lo llama el bot (snake_case, como el chat) e `informe` lo llama el CRM
(camelCase, como el analista). Espejo de `contracts/openapi-agent.yaml`."""
from __future__ import annotations

from typing import Any, Literal
from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field, model_validator

# ---- calificar -----------------------------------------------------------------------------------------------
MAX_TURNOS = 40
MAX_TEXTO_TURNO = 500
MAX_TEXTO_TOTAL = 8000
MAX_MOMENTO_CLAVE = 300
MAX_MEJORAS = 3
MAX_MEJORA = 200
Proveedor = Literal["SUSCRIPCION", "CLAVE_API", "FALSO"]


class TurnoCoach(BaseModel):
    model_config = ConfigDict(extra="forbid")

    rol: Literal["persona", "bot"]
    texto: str = Field(min_length=1, max_length=MAX_TEXTO_TURNO)


class CoachCalificarRequest(BaseModel):
    """La conversación ya limpia (sin teléfonos, documentos ni correos): lo hace el bot y aquí se vuelve a revisar."""

    model_config = ConfigDict(extra="forbid")

    turnos: list[TurnoCoach] = Field(min_length=1, max_length=MAX_TURNOS)

    @model_validator(mode="after")
    def _largo_total(self):
        if sum(len(t.texto) for t in self.turnos) > MAX_TEXTO_TOTAL:
            raise ValueError("la conversación pasa del largo máximo")
        return self


class CoachCalificarResult(BaseModel):
    """200 siempre: si algo falla, `disponible=false` con un `motivo` cerrado y el bot califica solo con reglas."""

    model_config = ConfigDict(extra="forbid")

    disponible: bool
    proveedor: Proveedor | None = None
    modelo: str | None = None
    tokens_entrada: int | None = None
    tokens_salida: int | None = None
    motivo: str | None = None
    criterios: dict[str, int] = Field(default_factory=dict, description="Los 8 criterios de juicio, de 0 a 2")
    momento_clave: str | None = Field(default=None, max_length=MAX_MOMENTO_CLAVE)
    mejoras: list[str] = Field(default_factory=list, max_length=MAX_MEJORAS)

    @classmethod
    def no_disponible(cls, motivo: str, **uso: Any) -> CoachCalificarResult:
        return cls(disponible=False, motivo=motivo, **uso)


# ---- informe -------------------------------------------------------------------------------------------------
MAX_CAMBIOS = 3
MAX_DOCUMENTOS = 20
MAX_INSTRUCCIONES = 12000


class MarcaCoach(BaseModel):
    model_config = ConfigDict(extra="forbid")

    id: UUID
    nombre: str = Field(max_length=160)


class PeriodoCoach(BaseModel):
    model_config = ConfigDict(extra="forbid")

    desde: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    hasta: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")


class InstruccionesCoach(BaseModel):
    model_config = ConfigDict(extra="forbid")

    texto: str = Field(max_length=MAX_INSTRUCCIONES)
    version: int = Field(ge=1)


class DocumentoCoach(BaseModel):
    model_config = ConfigDict(extra="forbid")

    id: UUID
    titulo: str = Field(max_length=160)
    texto: str = Field(max_length=4000)


class ExperimentoCoach(BaseModel):
    """Un A/B con ganadora ya decidida por el CRM (el informe solo propone adoptarla)."""

    model_config = ConfigDict(extra="forbid")

    id: UUID
    ganadora: Literal[0, 1]
    textoGanador: str = Field(max_length=1024)
    textoPerdedor: str = Field(max_length=1024)


class CoachInformeRequest(BaseModel):
    """Lo arma el CRM: cifras ya calculadas, sin teléfonos ni texto de mensajes de personas."""

    model_config = ConfigDict(extra="forbid")

    tareaId: UUID
    marca: MarcaCoach
    periodo: PeriodoCoach
    cifras: dict[str, float] = Field(min_length=1, description="Nombre de la cifra -> número; el informe solo cita estas")
    instrucciones: InstruccionesCoach
    documentos: list[DocumentoCoach] = Field(default_factory=list, max_length=MAX_DOCUMENTOS)
    experimentos: list[ExperimentoCoach] = Field(default_factory=list, max_length=MAX_DOCUMENTOS)


class CambioPropuesto(BaseModel):
    """Un cambio exacto. `tipo` pasa tal cual: lo que no esté en la lista cerrada del CRM, el CRM lo bloquea."""

    model_config = ConfigDict(extra="forbid")

    tipo: str = Field(max_length=60)
    objetivo: str | None = Field(default=None, max_length=60, description="Documento o experimento al que apunta")
    titulo: str = Field(max_length=120)
    antes: str | None = None
    despues: str = Field(min_length=1)
    datoCifra: str = Field(description="Nombre de la cifra de `cifras` que respalda el cambio")
    datoValor: float
    resultadoEsperado: str = Field(max_length=300)


class CoachInformeResult(BaseModel):
    model_config = ConfigDict(extra="forbid")

    disponible: bool
    resumen: str | None = Field(default=None, max_length=2000)
    cambios: list[CambioPropuesto] = Field(default_factory=list, max_length=MAX_CAMBIOS)
    proveedor: Literal["SUSCRIPCION", "CLAVE_API", "NINGUNO", "FALSO"]
    modelo: str | None = None
    tokensEntrada: int | None = None
    tokensSalida: int | None = None
    costoUsd: float | None = None
    motivo: str | None = None

    @classmethod
    def no_disponible(cls, motivo: str, **uso: Any) -> CoachInformeResult:
        return cls(disponible=False, proveedor="NINGUNO", motivo=motivo, **uso)
