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


# ---- Revisar landing (campañas: el texto visible de una landing contra el evento del CRM) ----
# Lo llama Spring en segundo plano tras guardar una versión, con un presupuesto de 45 s. Nunca un
# 500: si falla, 200 con disponible=false y Spring se queda solo con los hallazgos deterministas.
# El agente no reescribe el HTML: solo propone.

MAX_FRAGMENTOS_LANDING = 400
LIMITE_FRAGMENTO_LANDING = 600


class TipoHallazgo(str, Enum):
    MES_INCORRECTO = "MES_INCORRECTO"
    HORA_DISTINTA = "HORA_DISTINTA"
    SEDE_DISTINTA = "SEDE_DISTINTA"
    FECHA_FUERA_DEL_EVENTO = "FECHA_FUERA_DEL_EVENTO"
    DIA_SEMANA_INCORRECTO = "DIA_SEMANA_INCORRECTO"
    OTRO = "OTRO"


class Severidad(str, Enum):
    BLOQUEANTE = "BLOQUEANTE"
    AVISO = "AVISO"


class DiaLanding(BaseModel):
    id: str
    fecha: date
    diaSemana: str | None = None  # si falta, se calcula de la fecha
    inicio: str | None = None
    fin: str | None = None


class EventoLanding(BaseModel):
    nombre: str | None = None
    sede: str | None = None
    direccion: str | None = None
    zona: str = "America/Lima"
    dias: list[DiaLanding] = Field(default_factory=list)


class FragmentoLanding(BaseModel):
    ref: str
    texto: str = Field(max_length=LIMITE_FRAGMENTO_LANDING)


class RevisarLandingRequest(BaseModel):
    evento: EventoLanding
    fragmentos: list[FragmentoLanding] = Field(max_length=MAX_FRAGMENTOS_LANDING)
    opciones: list[str] = Field(description="Etiquetas del select de sesión")
    yaDetectados: list[str] = Field(default_factory=list, description="Fragmentos que la capa determinista ya reportó")


class HallazgoLanding(BaseModel):
    model_config = ConfigDict(use_enum_values=True)

    tipo: TipoHallazgo
    severidad: Severidad
    fragmento: str = Field(description="Copia literal de un trozo del texto visible")
    esperado: str = Field(default="", description="Lo que dice el evento en el CRM")
    sugerencia: str = Field(default="", description="Cómo corregirlo")


class MapeoOpcion(BaseModel):
    etiqueta: str
    diaEventoId: str | None = None
    confianza: float = Field(default=0.0, ge=0, le=1)


class RevisarLandingResult(BaseModel):
    disponible: bool
    hallazgos: list[HallazgoLanding] = Field(default_factory=list)
    mapeo: list[MapeoOpcion] = Field(default_factory=list)
    motivo: str | None = Field(default=None, description="Por qué disponible=false")

    @classmethod
    def no_disponible(cls, motivo: str) -> "RevisarLandingResult":
        """Respuesta segura: Spring deja la revisión como NO_DISPONIBLE."""
        return cls(disponible=False, hallazgos=[], mapeo=[], motivo=motivo)


# ---- Redactar mensaje (agenda: recordatorio o encuesta como texto libre) ----
# Spring lo pide solo con la ventana de 24 h abierta. Los datos llegan ya formateados («jueves 2 de
# octubre», «17:00») y el texto los copia tal cual. Presupuesto corto (Spring corta a ~4 s). Nunca
# un 500: si falla, 200 con disponible=false y Spring manda su texto de respaldo.

LIMITE_MENSAJE_LIBRE = 600
MAX_MENSAJES_RECIENTES = 6
LIMITE_MENSAJE_RECIENTE = 300


class TipoMensajeLibre(str, Enum):
    RECORDATORIO = "RECORDATORIO"
    ENCUESTA = "ENCUESTA"


class MensajeReciente(BaseModel):
    direccion: Direccion
    texto: str = Field(max_length=LIMITE_MENSAJE_RECIENTE)


class RedactarMensajeRequest(BaseModel):
    tipo: TipoMensajeLibre
    nombre: str | None = None
    evento: str
    campana: str | None = None
    fecha: str | None = Field(default=None, description="Ya legible: «jueves 2 de octubre»")
    inicio: str | None = Field(default=None, description="«17:00»")
    fin: str | None = None
    sede: str | None = None
    direccion: str | None = None
    minutosRestantes: int | None = None
    tiempoRestante: str | None = Field(default=None, description="«2 horas»; solo en recordatorios")
    ultimosMensajes: list[MensajeReciente] = Field(default_factory=list, max_length=MAX_MENSAJES_RECIENTES)


class RedactarMensajeResult(BaseModel):
    disponible: bool
    texto: str = Field(default="", max_length=LIMITE_MENSAJE_LIBRE)
    motivo: str | None = Field(default=None, description="Por qué disponible=false")

    @classmethod
    def no_disponible(cls, motivo: str) -> "RedactarMensajeResult":
        """Respuesta segura: Spring manda su texto de respaldo."""
        return cls(disponible=False, texto="", motivo=motivo)


# ---- Redactar flyer (specs/003-flyers-de-campana) ----
# El contenido de un flyer de campaña con la voz y la plantilla de UHGO. Las fechas, horas y sedes
# NO van en el contenido: las pinta el CRM. Presupuesto de 45 s. Nunca un 500: si falla, 200 con
# disponible=false, el motivo y, si se llamó al modelo, el uso, porque esa llamada se pagó.

LIMITE_ANTETITULO = 40
LIMITE_TITULAR = 45
LIMITE_BAJADA = 100
LIMITE_PREGUNTA = 70
MAX_ETIQUETAS = 4
LIMITE_PUNTO = 46
MAX_PUNTOS = 2
LIMITE_ACCION = 30
LIMITE_PIE = 60


class AnguloFlyer(str, Enum):
    ESPEJO = "ESPEJO"
    RECUPERA = "RECUPERA"
    CASO = "CASO"


class EventoFlyer(BaseModel):
    nombre: str
    info: list[str] = Field(default_factory=list, description="«Lo que el bot sabe»: única fuente de casos y beneficios")


class DiaFlyer(BaseModel):
    """Contexto. El redactor no copia estos datos al contenido."""
    fecha: date
    inicio: str | None = None
    fin: str | None = None
    sede: str | None = None


class MarcaFlyer(BaseModel):
    nombre: str


class TitularAnterior(BaseModel):
    titular: str
    titularAcento: str | None = None


class NoSirveFlyer(BaseModel):
    titular: str
    titularAcento: str | None = None
    motivo: str | None = None


class RedactarFlyerRequest(BaseModel):
    angulo: AnguloFlyer
    evento: EventoFlyer
    dias: list[DiaFlyer] = Field(default_factory=list)
    marca: MarcaFlyer
    ponente: str | None = None
    titularMaxPalabras: int = Field(ge=2, description="Techo del formato cuadrado, el más estrecho")
    anteriores: list[TitularAnterior] = Field(default_factory=list)
    noSirve: list[NoSirveFlyer] = Field(default_factory=list)


class ContenidoFlyer(BaseModel):
    """Los límites de FR-002. El CRM los vuelve a comprobar: no se fía."""
    antetitulo: str = Field(max_length=LIMITE_ANTETITULO)
    titular: str = Field(max_length=LIMITE_TITULAR)
    titularAcento: str = Field(max_length=LIMITE_TITULAR)
    bajada: str = Field(max_length=LIMITE_BAJADA)
    pregunta: str | None = Field(default=None, max_length=LIMITE_PREGUNTA)
    etiquetas: list[str] | None = Field(default=None, max_length=MAX_ETIQUETAS)
    puntos: list[str] = Field(min_length=1, max_length=MAX_PUNTOS)
    accion: str = Field(max_length=LIMITE_ACCION)
    pie: str | None = Field(default=None, max_length=LIMITE_PIE)
    notaMargen: str | None = None


class UsoFlyer(BaseModel):
    """Leído del mensaje crudo del modelo. Cada número es null si el proveedor no lo informó."""
    modelo: str = Field(description="Sin el proveedor («deepseek-flash»): la clave de su tarifa en el CRM")
    tokensEntrada: int | None = Field(default=None, description="Toda la entrada, incluida la de la caché")
    tokensEntradaCache: int | None = None
    tokensSalida: int | None = None


class RedactarFlyerResult(BaseModel):
    disponible: bool
    motivo: str | None = Field(default=None, description="Por qué disponible=false")
    contenido: ContenidoFlyer | None = None
    fotoIdeal: str | None = None
    sinCaso: bool = False
    titularSobra: int | None = Field(default=None, description="Palabras de más tras dos intentos de acortar")
    uso: UsoFlyer | None = None

    @classmethod
    def no_disponible(cls, motivo: str, uso: UsoFlyer | None = None) -> "RedactarFlyerResult":
        """Sin texto. Si se llamó al modelo, el uso va igual: esa llamada se pagó (FR-031)."""
        return cls(disponible=False, motivo=motivo, uso=uso)


# --- Corregir flyer: el chat del flyer (specs/003, historia 7, R17, T063) ---------------------------

LIMITE_INSTRUCCION = 500
LIMITE_RESPUESTA_CHAT = 1000


class TipoCorreccion(str, Enum):
    CAMBIO = "CAMBIO"
    RESPUESTA = "RESPUESTA"
    NO_PERMITIDO = "NO_PERMITIDO"


class CorregirFlyerRequest(BaseModel):
    angulo: AnguloFlyer = Field(description="El de la base; el cambio no lo cambia")
    contenido: ContenidoFlyer = Field(description="El de la versión que se ve, con los límites de FR-002")
    fotoIdeal: str | None = None
    instruccion: str = Field(min_length=1, max_length=LIMITE_INSTRUCCION, description="Lo que escribió la persona")
    evento: EventoFlyer
    dias: list[DiaFlyer] = Field(default_factory=list)
    marca: MarcaFlyer
    ponente: str | None = None
    titularMaxPalabras: int = Field(ge=2, description="Techo del formato cuadrado, el más estrecho")


class CorregirFlyerResult(BaseModel):
    disponible: bool
    motivo: str | None = Field(default=None, description="Por qué disponible=false")
    tipo: TipoCorreccion | None = None
    respuesta: str | None = Field(default=None, max_length=LIMITE_RESPUESTA_CHAT,
                                  description="Lo que lee la persona en el chat, en castellano de Perú y tuteando")
    contenido: ContenidoFlyer | None = Field(default=None, description="Solo con tipo CAMBIO")
    fotoIdeal: str | None = None
    titularSobra: int | None = None
    uso: UsoFlyer | None = None

    @classmethod
    def no_disponible(cls, motivo: str, uso: UsoFlyer | None = None) -> "CorregirFlyerResult":
        """Sin respuesta. Si se llamó al modelo, el uso va igual: esa llamada se pagó (FR-031)."""
        return cls(disponible=False, motivo=motivo, uso=uso)
