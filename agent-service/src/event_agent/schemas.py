"""Espejo exacto de contracts/openapi-agent.yaml.

Regla: si cambias algo aquí, cambia el YAML (y avisa a P1). Nunca al revés.

Los esquemas de /agent/invoke (AgentRequest, AgentResult, Contexto, Intencion, TipoAccion…) y de
/agent/responder-con-contexto eran del bot de Spring y se quitaron con él
(docs/limpieza-bot-antiguo.md).
"""
from __future__ import annotations

from datetime import date
from enum import Enum

from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator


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


# ---- Analista de proyecto (spec 028): el reporte semanal de un alcance ----
# Las cifras las calcula Spring; el agente solo las redacta y no puede citar otras. Piensa con la
# suscripción de ChatGPT (Codex) y cae a la clave de API si el plan llega a su límite. Nunca un 500:
# si nada responde, 200 con disponible=false y el motivo. 422 solo si la entrada no vale.

LIMITE_ANALISIS = 1200


class TipoAlcance(str, Enum):
    EVENTO = "EVENTO"
    MARCA = "MARCA"
    CUENTA = "CUENTA"


class AccesoProyecto(str, Enum):
    PAGO = "PAGO"
    GRATIS = "GRATIS"
    MIXTO = "MIXTO"


class AlcanceAnalisis(BaseModel):
    tipo: TipoAlcance
    id: UUID
    nombre: str = Field(max_length=160)


class PeriodoAnalisis(BaseModel):
    desde: date
    hasta: date = Field(description="Inclusive; lunes a domingo, hora de Lima")

    @model_validator(mode="after")
    def _en_orden(self) -> "PeriodoAnalisis":
        if self.hasta < self.desde:
            raise ValueError("el período está al revés: hasta es anterior a desde")
        return self


class FilaDesglose(BaseModel):
    etiqueta: str = Field(max_length=120)
    cifras: dict[str, float]


class InstruccionesAnalisis(BaseModel):
    texto: str = Field(max_length=8000, description="Contenido de vault/proyectos/<proyecto>.md o el genérico")
    version: str = Field(max_length=64, description="Huella de las instrucciones")


class TipoPropuesta(str, Enum):
    """Conjunto cerrado (spec 032, D-02): nada de precio ni de cupos."""
    CUENTA_O_DIA = "CUENTA_O_DIA"
    MENSAJE_O_LANDING = "MENSAJE_O_LANDING"
    RECUPERAR_INTERESADOS = "RECUPERAR_INTERESADOS"


class VeredictoPrevio(str, Enum):
    FUNCIONO = "FUNCIONO"
    NO_FUNCIONO = "NO_FUNCIONO"
    SIN_EVIDENCIA = "SIN_EVIDENCIA"


class ResultadoPrevio(BaseModel):
    tipo: TipoPropuesta
    cambio: str = Field(max_length=400)
    veredicto: VeredictoPrevio


class DatoPropuesta(BaseModel):
    cifra: str = Field(description="Nombre de la cifra del contexto que respalda la propuesta")
    valor: float


class PropuestaDeMejora(BaseModel):
    model_config = ConfigDict(use_enum_values=True)

    tipo: TipoPropuesta
    cambio: str = Field(max_length=400, description="Qué cambiar, dicho para el equipo")
    dato: DatoPropuesta
    cifraObjetivo: str | None = Field(default=None, description="La cifra que quiere mover; si falta, la del dato")
    resultadoEsperado: str = Field(max_length=300)


MAX_PROPUESTAS = 3


class AnalisisProyectoRequest(BaseModel):
    tareaId: UUID
    alcance: AlcanceAnalisis
    periodo: PeriodoAnalisis
    acceso: AccesoProyecto
    cifras: dict[str, float] = Field(description="Métrica -> número, calculados por Spring")
    desglose: list[FilaDesglose] = Field(default_factory=list)
    instrucciones: InstruccionesAnalisis
    maxPropuestas: int = Field(default=0, ge=0, le=MAX_PROPUESTAS,
                               description="Cuántas propuestas pide Spring (0 = solo el reporte)")
    resultadosPrevios: list[ResultadoPrevio] = Field(default_factory=list)

    @field_validator("cifras")
    @classmethod
    def _con_cifras(cls, v: dict[str, float]) -> dict[str, float]:
        if not v:
            raise ValueError("sin cifras no hay nada que analizar")
        return v


class ProveedorAnalisis(str, Enum):
    SUSCRIPCION = "SUSCRIPCION"
    CLAVE_API = "CLAVE_API"
    NINGUNO = "NINGUNO"
    FALSO = "FALSO"


class MotivoAnalisis(str, Enum):
    sin_sesion = "sin_sesion"
    sesion_vencida = "sesion_vencida"
    limite_plan = "limite_plan"
    modelo_no_disponible = "modelo_no_disponible"
    sin_clave = "sin_clave"
    timeout = "timeout"
    salida_invalida = "salida_invalida"
    error = "error"


class AnalisisProyectoResult(BaseModel):
    model_config = ConfigDict(use_enum_values=True)

    disponible: bool
    texto: str = Field(default="", max_length=LIMITE_ANALISIS)
    cifrasCitadas: list[str] = Field(default_factory=list)
    proveedor: ProveedorAnalisis
    modelo: str | None = None
    esfuerzo: str | None = None
    tokensEntrada: int | None = None
    tokensSalida: int | None = None
    costoUsd: float | None = None
    motivo: MotivoAnalisis | None = Field(default=None, description="Por qué disponible=false o por qué se usó el respaldo")
    propuestas: list[PropuestaDeMejora] = Field(default_factory=list, max_length=MAX_PROPUESTAS)

    @classmethod
    def no_disponible(cls, motivo: MotivoAnalisis | str, **uso) -> "AnalisisProyectoResult":
        """Respuesta segura: sin texto. Si se llamó a un modelo, `uso` trae lo que se gastó."""
        return cls(disponible=False, texto="", proveedor=ProveedorAnalisis.NINGUNO, motivo=MotivoAnalisis(motivo), **uso)


# ---- Seguimiento de interesados (spec 031): etiquetas, ajuste y borrador sobre una conversación ----
# El CRM calcula el puntaje base y manda la conversación ya sin teléfonos ni correos; el agente solo lee,
# etiqueta con frases REALES de la persona, propone un ajuste chico y redacta un borrador que una persona
# del equipo aprueba. Nunca un 500: si la IA falla, 200 con disponible=false y el motivo.

LIMITE_BORRADOR_SEGUIMIENTO = 900
MAX_AJUSTE_SEGUIMIENTO = 10
MAX_MENSAJES_SEGUIMIENTO = 30


class EtiquetaSeguimiento(str, Enum):
    quiere_pagar = "quiere_pagar"
    duda_precio = "duda_precio"
    pide_fecha_o_lugar = "pide_fecha_o_lugar"
    quiere_hablar_con_persona = "quiere_hablar_con_persona"
    no_puede_esa_fecha = "no_puede_esa_fecha"
    molesto = "molesto"
    pidio_no_contacto = "pidio_no_contacto"
    dice_que_ya_pago = "dice_que_ya_pago"
    problema_con_pago = "problema_con_pago"
    interes_otro_evento = "interes_otro_evento"


class AccesoEvento(str, Enum):
    PAGO = "PAGO"
    GRATIS = "GRATIS"


class EtapaSeguimiento(str, Enum):
    DATOS = "DATOS"
    DIA = "DIA"


class RespuestaBotSeguimiento(str, Enum):
    SI = "SI"
    NO = "NO"
    NINGUNA = "NINGUNA"


class DireccionMensaje(str, Enum):
    ENTRANTE = "ENTRANTE"
    SALIENTE = "SALIENTE"


class MarcaSeguimiento(BaseModel):
    id: UUID
    nombre: str = Field(max_length=160)


class EventoSeguimiento(BaseModel):
    id: UUID
    nombre: str = Field(max_length=200)
    acceso: AccesoEvento
    precio: str | None = Field(default=None, description="Ej. «S/ 30.00»")
    dia: str | None = Field(default=None, description="Ej. «sáb 15/11 18:00»")


class InteresadoSeguimiento(BaseModel):
    nombre: str = Field(max_length=80, description="Solo el primer nombre")
    etapa: EtapaSeguimiento
    respuestaBot: RespuestaBotSeguimiento


class SenalesSeguimiento(BaseModel):
    pagoPendiente: bool
    asistioAntes: bool
    cuposQueQuedan: int | None = None


class MensajeSeguimiento(BaseModel):
    direccion: DireccionMensaje
    texto: str


class OtroEventoSeguimiento(BaseModel):
    id: UUID
    nombre: str = Field(max_length=200)
    dia: str | None = None
    precio: str | None = None


class SeguimientoRequest(BaseModel):
    casoId: UUID
    marca: MarcaSeguimiento
    evento: EventoSeguimiento
    interesado: InteresadoSeguimiento
    puntajeBase: int = Field(ge=0, le=100)
    senales: SenalesSeguimiento
    conversacion: list[MensajeSeguimiento] = Field(
        max_length=MAX_MENSAJES_SEGUIMIENTO, description="Del más viejo al más nuevo; el CRM ya enmascaró teléfonos y correos")
    ventanaAbierta: bool
    otrosEventos: list[OtroEventoSeguimiento] = Field(default_factory=list, description="De la misma marca, nunca uno ya ofrecido")
    comentario: str | None = Field(default=None, max_length=1000, description="Lo que escribió una persona del equipo al pedir recalcular")
    instrucciones: InstruccionesAnalisis


class EtiquetaConFrase(BaseModel):
    model_config = ConfigDict(use_enum_values=True)

    etiqueta: EtiquetaSeguimiento
    frase: str


class AjusteSeguimiento(BaseModel):
    puntos: int = Field(ge=-MAX_AJUSTE_SEGUIMIENTO, le=MAX_AJUSTE_SEGUIMIENTO)
    motivo: str
    frase: str


class MotivoSeguimiento(str, Enum):
    sin_sesion = "sin_sesion"
    sesion_vencida = "sesion_vencida"
    limite_plan = "limite_plan"
    sin_clave = "sin_clave"
    timeout = "timeout"
    salida_invalida = "salida_invalida"
    error = "error"


class AccionSeguimiento(str, Enum):
    ESCRIBIR = "ESCRIBIR"


class SeguimientoResult(BaseModel):
    model_config = ConfigDict(use_enum_values=True)

    disponible: bool
    etiquetas: list[EtiquetaConFrase] = Field(default_factory=list)
    ajuste: AjusteSeguimiento | None = None
    accion: AccionSeguimiento = AccionSeguimiento.ESCRIBIR
    borrador: str | None = Field(default=None, max_length=LIMITE_BORRADOR_SEGUIMIENTO)
    eventoOfrecidoId: UUID | None = None
    proveedor: ProveedorAnalisis
    modelo: str | None = None
    esfuerzo: str | None = None
    tokensEntrada: int | None = None
    tokensSalida: int | None = None
    costoUsd: float | None = None
    motivo: MotivoSeguimiento | None = Field(default=None, description="Por qué disponible=false")

    @classmethod
    def no_disponible(cls, motivo: MotivoSeguimiento | str, **uso) -> "SeguimientoResult":
        """Respuesta segura: sin etiquetas ni borrador. Si se llamó a un modelo, `uso` trae lo que se gastó."""
        try:
            m = MotivoSeguimiento(motivo)
        except ValueError:  # p. ej. modelo_no_disponible: para Spring es un error del modelo
            m = MotivoSeguimiento.error
        return cls(disponible=False, proveedor=ProveedorAnalisis.NINGUNO, motivo=m, **uso)


# ---- Análisis de contenido (spec 050): por qué unas publicaciones funcionaron mejor que otras ----
# Contrato: specs/Draft/050-analisis-videos-flyers/contracts/agente.md. Las cifras las calcula el CRM; la IA solo las explica.
# Solo con la suscripción de ChatGPT: nunca la clave pagada. Siempre 200 con motivo; 422 solo si la entrada no vale.

MAX_PUBLICACIONES_ANALISIS = 6
MAX_PUNTOS_ANALISIS = 3
LIMITE_PUNTO_ANALISIS = 280
LIMITE_TEXTO_PUBLICACION = 600


class RedContenido(str, Enum):
    INSTAGRAM = "INSTAGRAM"
    FACEBOOK = "FACEBOOK"


class FormatoContenido(str, Enum):
    VIDEO = "VIDEO"
    FLYER = "FLYER"


class GrupoPublicacion(str, Enum):
    MEJOR = "MEJOR"
    PEOR = "PEOR"


class MedianasContenido(BaseModel):
    interes: float | None = None
    alcance: float | None = None


class CifrasPublicacion(BaseModel):
    """Una cifra nula no se manda: aquí queda en None y no se le muestra a la IA."""

    interes: float | None = None
    vecesLoNormal: float | None = None
    alcance: float | None = None
    guardados: float | None = None
    compartidos: float | None = None
    comentarios: float | None = None


class ImagenPublicacion(BaseModel):
    """Si no vale (tipo raro, bytes que no cuadran, más de 5 MB) se descarta y el análisis sigue sin ella."""

    tipo: str | None = None
    base64: str | None = None


class PublicacionContenido(BaseModel):
    ref: str = Field(pattern=r"^P[1-6]$")
    grupo: GrupoPublicacion
    fecha: date
    texto: str = ""
    cifras: CifrasPublicacion = Field(default_factory=CifrasPublicacion)
    imagen: ImagenPublicacion | None = None

    @field_validator("texto", mode="before")
    @classmethod
    def _recortar(cls, v: object) -> object:
        return v[:LIMITE_TEXTO_PUBLICACION] if isinstance(v, str) else ("" if v is None else v)


class AnalisisContenidoRequest(BaseModel):
    explicacionId: UUID
    red: RedContenido
    formato: FormatoContenido
    cuenta: str = Field(default="", max_length=200)
    desde: date
    hasta: date
    medianas: MedianasContenido = Field(default_factory=MedianasContenido)
    publicaciones: list[PublicacionContenido] = Field(min_length=1, max_length=MAX_PUBLICACIONES_ANALISIS)

    @model_validator(mode="after")
    def _coherente(self) -> "AnalisisContenidoRequest":
        if self.hasta < self.desde:
            raise ValueError("hasta no puede ser anterior a desde")
        refs = [p.ref for p in self.publicaciones]
        if len(set(refs)) != len(refs):
            raise ValueError("las refs de las publicaciones no se repiten")
        return self


class PuntoAnalisis(BaseModel):
    texto: str = Field(min_length=1, max_length=LIMITE_PUNTO_ANALISIS)
    refs: list[str] = Field(default_factory=list)


class AnalisisContenidoResult(BaseModel):
    model_config = ConfigDict(use_enum_values=True)

    disponible: bool
    motivo: MotivoAnalisis | None = None
    mejores: list[PuntoAnalisis] = Field(default_factory=list, max_length=MAX_PUNTOS_ANALISIS)
    peores: list[PuntoAnalisis] = Field(default_factory=list, max_length=MAX_PUNTOS_ANALISIS)
    acciones: list[PuntoAnalisis] = Field(default_factory=list, max_length=MAX_PUNTOS_ANALISIS)
    suposiciones: list[str] = Field(default_factory=list, max_length=MAX_PUNTOS_ANALISIS)
    imagenesVistas: int = 0
    proveedor: ProveedorAnalisis
    modelo: str | None = None
    esfuerzo: str | None = None
    tokensEntrada: int | None = None
    tokensSalida: int | None = None

    @classmethod
    def no_disponible(cls, motivo: MotivoAnalisis | str, **uso) -> "AnalisisContenidoResult":
        """Respuesta segura: sin texto. Si se llamó a un modelo, `uso` trae lo que se gastó y las imágenes que vio."""
        return cls(disponible=False, motivo=MotivoAnalisis(motivo), proveedor=ProveedorAnalisis.NINGUNO, **uso)
