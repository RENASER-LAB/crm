"""Espejo exacto de contracts/openapi-agent.yaml.

Regla: si cambias algo aquí, cambia el YAML (y avisa a P1). Nunca al revés.
"""
from __future__ import annotations

from datetime import date
from enum import Enum

from pydantic import BaseModel, ConfigDict, Field


class Intencion(str, Enum):
    """Lista cerrada. No existe "otros": lo que no encaja es FUERA_DE_ALCANCE."""

    CONFIRMAR_ASISTENCIA = "CONFIRMAR_ASISTENCIA"
    CANCELAR_ASISTENCIA = "CANCELAR_ASISTENCIA"
    ELEGIR_DIAS = "ELEGIR_DIAS"
    CONSULTAR_UBICACION = "CONSULTAR_UBICACION"
    CONSULTAR_HORARIO = "CONSULTAR_HORARIO"
    REENVIAR_QR = "REENVIAR_QR"
    DAR_FEEDBACK = "DAR_FEEDBACK"
    SOLICITAR_BAJA = "SOLICITAR_BAJA"
    SALUDO = "SALUDO"
    FUERA_DE_ALCANCE = "FUERA_DE_ALCANCE"


class TipoAccion(str, Enum):
    """Subconjunto de Intencion que Spring sabe ejecutar."""

    CONFIRMAR_ASISTENCIA = "CONFIRMAR_ASISTENCIA"
    CANCELAR_ASISTENCIA = "CANCELAR_ASISTENCIA"
    REENVIAR_QR = "REENVIAR_QR"
    SOLICITAR_BAJA = "SOLICITAR_BAJA"
    ELEGIR_DIAS = "ELEGIR_DIAS"


# ---- Contexto que Spring precarga (el agente NO consulta la base) ----

class Asistente(BaseModel):
    id: str | None = None
    nombre: str | None = None


class Evento(BaseModel):
    id: str | None = None
    slug: str | None = None
    nombre: str | None = None
    sede: str | None = None
    # Lo que el equipo carga en el CRM. Opcionales: un Spring anterior no los manda.
    direccion: str | None = None
    maps_url: str | None = None
    descripcion: str | None = None


class InfoEvento(BaseModel):
    """Un dato que el equipo cargó en el CRM para que el bot lo cuente."""

    tipo: str  # UBICACION | HORARIO
    texto: str


class DiaEvento(BaseModel):
    id: str | None = None
    fecha: date | None = None
    inicio: str | None = None
    fin: str | None = None


class Inscripcion(BaseModel):
    estado: str | None = None
    dias: list[str] = Field(default_factory=list)


class Contexto(BaseModel):
    asistente: Asistente
    evento: Evento
    dias: list[DiaEvento]
    inscripcion: Inscripcion
    info: list[InfoEvento] = Field(default_factory=list)


class AgentRequest(BaseModel):
    thread_id: str
    mensaje: str
    contexto: Contexto


# ---- Resultado: el agente propone, Spring valida ----

class Accion(BaseModel):
    tipo: TipoAccion
    diaEventoId: str | None = None
    dias: list[str] | None = None


class AgentResult(BaseModel):
    model_config = ConfigDict(use_enum_values=True)

    intencion: Intencion
    respuesta: str = Field(description="Vacía si handoff")
    acciones: list[Accion] = Field(default_factory=list)
    handoff: bool
    confianza: float = Field(ge=0, le=1)

    @classmethod
    def fuera_de_alcance(cls, confianza: float = 1.0) -> "AgentResult":
        """Respuesta segura: es la que se devuelve cuando algo falla o no encaja."""
        return cls(
            intencion=Intencion.FUERA_DE_ALCANCE,
            respuesta="",
            acciones=[],
            handoff=True,
            confianza=confianza,
        )


# ---- Feedback post-evento ----

class RespuestaEncuesta(BaseModel):
    asistente_id: str | None = None
    calificacion: int | None = Field(default=None, ge=1, le=5)
    bien: str | None = None
    mejorar: str | None = None


class FeedbackRequest(BaseModel):
    evento_slug: str
    respuestas: list[RespuestaEncuesta]


class Sentimiento(str, Enum):
    POSITIVO = "POSITIVO"
    NEUTRO = "NEUTRO"
    NEGATIVO = "NEGATIVO"


class Tema(BaseModel):
    model_config = ConfigDict(use_enum_values=True)

    nombre: str
    menciones: int
    sentimiento: Sentimiento


class FeedbackResult(BaseModel):
    resumen_md: str
    temas: list[Tema] = Field(default_factory=list)
    escrito_en: str | None = None
