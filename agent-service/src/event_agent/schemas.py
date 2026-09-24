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


# ---- Consola: ayudas de solo lectura para el equipo (nada de esto sale a WhatsApp) ----

class IntencionConversacion(str, Enum):
    """Qué busca la persona, dicho para el equipo. Lista cerrada, distinta de `Intencion` del bot."""

    INTERESADO = "INTERESADO"
    DUDA = "DUDA"
    PROBLEMA = "PROBLEMA"
    QUIERE_PERSONA = "QUIERE_PERSONA"
    NO_INTERESADO = "NO_INTERESADO"
    OTRO = "OTRO"


class AccionBoton(str, Enum):
    """Acciones de botón que la IA puede sugerir: `RespuestasBotSource.Accion` sin `RESPUESTA`
    (esa necesita el id de otra respuesta, que la IA no conoce)."""

    PROXIMOS_EVENTOS = "PROXIMOS_EVENTOS"
    INSCRIBIRME = "INSCRIBIRME"
    UBICACION = "UBICACION"
    HORARIO = "HORARIO"
    MI_ENTRADA = "MI_ENTRADA"
    HABLAR_CON_PERSONA = "HABLAR_CON_PERSONA"
    MENU = "MENU"


class Direccion(str, Enum):
    ENTRANTE = "ENTRANTE"
    SALIENTE = "SALIENTE"


class MensajeConversacion(BaseModel):
    direccion: Direccion
    texto: str = ""
    fecha: str | None = None  # ISO-8601; solo orienta al modelo


class PersonaConversacion(BaseModel):
    nombre: str | None = None
    evento: str | None = None
    estado: str | None = None


MAX_MENSAJES_RESUMEN = 60


class ResumenConversacionRequest(BaseModel):
    mensajes: list[MensajeConversacion] = Field(max_length=MAX_MENSAJES_RESUMEN)
    persona: PersonaConversacion = Field(default_factory=PersonaConversacion)


LIMITE_RESUMEN = 400
LIMITE_SIGUIENTE_PASO = 200
LIMITE_BORRADOR = 400


class ResumenConversacionResult(BaseModel):
    model_config = ConfigDict(use_enum_values=True)

    resumen: str = Field(min_length=1, max_length=LIMITE_RESUMEN)
    intencion: IntencionConversacion
    siguientePaso: str = Field(min_length=1, max_length=LIMITE_SIGUIENTE_PASO)
    borradorRespuesta: str | None = Field(default=None, max_length=LIMITE_BORRADOR)


class EventoRedaccion(BaseModel):
    nombre: str | None = None
    fecha: str | None = None
    sede: str | None = None
    direccion: str | None = None


LIMITE_DESCRIPCION = 500


class RedactarRespuestaRequest(BaseModel):
    descripcion: str = Field(max_length=LIMITE_DESCRIPCION)
    evento: EventoRedaccion | None = None
    tono: str | None = Field(default=None, max_length=60)


# Los mismos límites que attendee/ReglasDelBot (Spring) y core/bot/respuestas-bot.ts (consola).
LIMITE_TITULO = 80
LIMITE_TEXTO = 1024
LIMITE_DISPARADOR = 60
LIMITE_TITULO_BOTON = 20
MIN_DISPARADORES, MAX_DISPARADORES = 3, 8
MAX_BOTONES = 3


class BotonSugerido(BaseModel):
    model_config = ConfigDict(use_enum_values=True)

    titulo: str = Field(min_length=1, max_length=LIMITE_TITULO_BOTON)
    accion: AccionBoton


class RedactarRespuestaResult(BaseModel):
    titulo: str = Field(min_length=1, max_length=LIMITE_TITULO)
    disparadores: list[str] = Field(min_length=MIN_DISPARADORES, max_length=MAX_DISPARADORES)
    texto: str = Field(min_length=1, max_length=LIMITE_TEXTO)
    botones: list[BotonSugerido] = Field(default_factory=list, max_length=MAX_BOTONES)


# ---- Flujos sugeridos de un evento (consola; nada se guarda ni se envía) ----
# Spring arma la estructura (qué flujos, cuántos pasos, qué botones) con plantillas; la IA solo
# redacta el texto de cada paso y propone frases que la gente escribiría. Así la IA no puede
# romper los enlaces entre respuestas: no los conoce.

MAX_FLUJOS = 8
MAX_PASOS_FLUJO = 3
LIMITE_PASO = 600


class PasoPedido(BaseModel):
    objetivo: str = Field(min_length=1, max_length=200)


class FlujoPedido(BaseModel):
    clave: str = Field(min_length=1, max_length=40)
    titulo: str = Field(min_length=1, max_length=LIMITE_TITULO)
    objetivo: str = Field(min_length=1, max_length=300)
    pasos: list[PasoPedido] = Field(min_length=1, max_length=MAX_PASOS_FLUJO)


class RedactarFlujosRequest(BaseModel):
    evento: EventoRedaccion
    descripcion: str | None = Field(default=None, max_length=1000)
    flujos: list[FlujoPedido] = Field(min_length=1, max_length=MAX_FLUJOS)


class FlujoRedactado(BaseModel):
    clave: str
    disparadores: list[str] = Field(default_factory=list, max_length=MAX_DISPARADORES)
    pasos: list[str] = Field(min_length=1, max_length=MAX_PASOS_FLUJO)


class RedactarFlujosResult(BaseModel):
    flujos: list[FlujoRedactado] = Field(min_length=1, max_length=MAX_FLUJOS)


# ---- Respuesta con contexto (WhatsApp: el último intento antes de pasar al equipo) ----
# Solo con lo que Spring manda: los datos del evento en el CRM y las respuestas que el equipo
# configuró. Si la respuesta no está ahí, handoff. Nunca un 500 (igual que /agent/invoke).

LIMITE_RESPUESTA_CONTEXTO = 600
MAX_RESPUESTAS_CONTEXTO = 30


class RespuestaConfigurada(BaseModel):
    titulo: str = Field(max_length=LIMITE_TITULO)
    texto: str = Field(max_length=LIMITE_TEXTO)


class ResponderConContextoRequest(BaseModel):
    mensaje: str
    contexto: Contexto
    respuestas: list[RespuestaConfigurada] = Field(default_factory=list, max_length=MAX_RESPUESTAS_CONTEXTO)


class ResponderConContextoResult(BaseModel):
    respuesta: str = Field(default="", max_length=LIMITE_RESPUESTA_CONTEXTO, description="Vacía si handoff")
    handoff: bool
    confianza: float = Field(ge=0, le=1)

    @classmethod
    def no_se(cls, confianza: float = 0.0) -> "ResponderConContextoResult":
        """Respuesta segura: no hay respuesta respaldada; la atiende el equipo."""
        return cls(respuesta="", handoff=True, confianza=confianza)
