"""Contrato con EX v1 (`contracts/integracion-ex-v1.md`) y v2 (`contracts/integracion-ex-v2.md`).

Lo que EX manda al bot (`/v1/ex/…`) se valida estricto: un campo de más es `400 validacion`. Lo que
EX responde al bot en v1 se lee tolerante a campos nuevos, pero con los límites del contrato: si los
incumple es `ex_protocolo_invalido`. El contexto v2 se lee estricto (ver más abajo).
"""

from datetime import UTC, timedelta
from typing import Annotated, Literal
from uuid import UUID

from pydantic import AfterValidator, AwareDatetime, BaseModel, ConfigDict, Field, model_validator

from renaser_conversacion.dominio.contratos import Contrato, IdNuevo

# E.164 con «+». Para compararlo con interlocutor (el wa_id de Meta) se le quita el «+».
Telefono = Annotated[str, Field(pattern=r"^\+[1-9][0-9]{7,14}$", examples=["+51987654321"])]
RefPostulacion = Annotated[str, Field(min_length=1, max_length=64)]
FechaZona = Annotated[AwareDatetime, AfterValidator(lambda d: d.astimezone(UTC))]


def _linea(maximo: int):
    # Una línea con texto: nombre y vacante van como variables de plantilla, que no admiten saltos.
    return Annotated[str, Field(min_length=1, max_length=maximo, pattern=r"^[^\r\n\t]*\S[^\r\n\t]*$")]


Nombre = _linea(60)
Vacante = _linea(60)
Titulo = _linea(80)
TextoNovedad = Annotated[str, Field(min_length=1, max_length=300)]
TextoLargo = Annotated[str, Field(min_length=1, max_length=1000)]
TipoAviso = Literal["PRUEBA_DISPONIBLE", "POSTULACION_AVANZA", "PRUEBA_MAS_TIEMPO"]
MotivoRevocacion = Literal["DEJAR_DE_RECIBIR", "CAMBIO_CELULAR", "PROCESO_TERMINADO", "BORRADO_DATOS"]


# EX llama al bot.
class ConsentimientoEX(Contrato):
    tipo: Literal["WHATSAPP"]
    version: str = Field(min_length=1, max_length=32)
    texto: str = Field(min_length=1, max_length=4000)
    aceptadoEn: FechaZona


class EsperaEX(Contrato):
    """`POST /v1/ex/esperas`: ese número va a escribir para esa postulación antes de `caducaEn`."""

    telefono: Telefono
    postulacionRef: RefPostulacion
    caducaEn: FechaZona
    consentimiento: ConsentimientoEX


class AnunciosEX(BaseModel):
    """Respuesta de `POST /anuncios`: los anuncios vigentes del número que EX no pudo empujar al bot
    (CRM apagado o caído). Cada uno con el mismo cuerpo que `/v1/ex/esperas`; la lista puede ir vacía."""

    model_config = ConfigDict(extra="ignore")

    esperas: list[EsperaEX] = Field(default_factory=list, max_length=50)


class AvisoEX(Contrato):
    """`POST /v1/ex/avisos`: un «te toca». `avisoId` (UUIDv7) es la clave de idempotencia."""

    avisoId: IdNuevo
    telefono: Telefono
    postulacionRef: RefPostulacion
    tipo: TipoAviso
    nombre: Nombre
    vacante: Vacante
    texto: TextoLargo


class AvisoAceptado(Contrato):
    avisoId: IdNuevo


class RevocacionEX(Contrato):
    """`POST /v1/ex/revocaciones`: cierra el vínculo de esa postulación."""

    telefono: Telefono
    postulacionRef: RefPostulacion
    motivo: MotivoRevocacion


MotivoVinculacion = Literal["ACTIVACION", "NUEVA_POSTULACION"]


class ConsentimientoPortalEX(Contrato):
    """El consentimiento que la persona firmó en el portal al encender los avisos de WhatsApp."""

    texto: str = Field(min_length=1, max_length=4000)
    version: str = Field(min_length=1, max_length=32)
    aceptadoEn: FechaZona


class PostulacionVinculacion(Contrato):
    postulacionRef: RefPostulacion
    vacante: Vacante


class VinculacionEX(Contrato):
    """`POST /v1/ex/vinculaciones` (spec 034): vincula sin mensaje las postulaciones de un número que ya
    habló con el bot. `ACTIVACION` (encendió los avisos en el portal) levanta la baja y confirma con
    `avisos_activados`; `NUEVA_POSTULACION` (postuló con los avisos ya encendidos) solo vincula."""

    telefono: Telefono
    nombre: Nombre
    motivo: MotivoVinculacion
    postulaciones: list[PostulacionVinculacion] = Field(min_length=1, max_length=100)
    consentimiento: ConsentimientoPortalEX


class RecordatorioEX(Contrato):
    """`POST /v1/ex/recordatorios` (V97 de EX): un WhatsApp, una sola vez, a quien fue invitado por correo
    desde Drive y a las 24 h no postuló. EX decide a quién, el horario y el tope; el bot solo envía la
    plantilla `continuar_postulacion`. `recordatorioId` es la clave de idempotencia."""

    recordatorioId: UUID
    telefono: Telefono
    nombre: Nombre
    vacante: Vacante
    # El sufijo del botón «Completar postulación» (`…/vacantes/{{1}}`): un entero, nunca un texto.
    vacanteId: int = Field(ge=1, le=9_007_199_254_740_991, strict=True)
    # «Indeed», «Bumeran» o «una plataforma de empleo»: EX nunca la manda vacía.
    plataforma: _linea(60)


class RecordatorioAceptado(Contrato):
    recordatorioId: UUID


class PostulacionVinculada(Contrato):
    postulacionRef: RefPostulacion


class VinculacionAceptada(Contrato):
    """Las postulaciones del cuerpo que quedaron con vínculo activo (también las que ya lo tenían)."""

    postulaciones: list[PostulacionVinculada]
    # Spec 045: true solo si en ESTA llamada el bot encoló `avisos_activados` (plantilla o texto). EX muestra
    # «Te mandamos un WhatsApp para confirmarlo» solo con true.
    confirmacionEnviada: bool = False


# El bot llama a EX.
class PeticionVinculo(Contrato):
    telefono: Telefono
    wamid: str = Field(min_length=1, max_length=256)
    # Vacío si el primer mensaje fue un adjunto o un Flow.
    texto: str = Field(max_length=4096)
    recibidoEn: FechaZona


class PeticionTelefono(Contrato):
    telefono: Telefono


ResultadoMeta = Literal["ENTREGADO", "LEIDO", "RECHAZADO"]


class ResultadoRecordatorio(Contrato):
    """`POST /recordatorios/resultado`: cómo terminó en Meta un recordatorio. EX solo lo guarda."""

    recordatorioId: UUID
    resultado: ResultadoMeta
    # El error de Meta (o el motivo del bot) de un rechazo; EX guarda hasta 100 caracteres.
    codigo: Annotated[str, Field(min_length=1, max_length=100)] | None = None
    en: FechaZona


class RespuestaEX(BaseModel):
    model_config = ConfigDict(extra="ignore")


class NovedadEX(RespuestaEX):
    vacante: Vacante
    # Nombre corto del momento: el bot solo lo usa en el registro.
    titulo: Titulo
    texto: TextoNovedad


class PostulacionEX(RespuestaEX):
    postulacionRef: RefPostulacion


class VinculoEX(RespuestaEX):
    """`200` de `/vinculos`: todas las postulaciones activas vinculadas al número tras la llamada."""

    postulaciones: list[PostulacionEX] = Field(min_length=1, max_length=100)
    nombre: Nombre
    novedades: list[NovedadEX] = Field(max_length=8)


class NovedadesEX(RespuestaEX):
    novedades: list[NovedadEX] = Field(max_length=8)


class ErrorEX(RespuestaEX):
    codigo: str = Field(min_length=1, max_length=64)
    texto: TextoLargo


class RechazoVinculo(BaseModel):
    """`404 SIN_ANUNCIO`, `409 PROCESO_TERMINADO` o `409 BETA_APAGADA`: el bot contesta `texto`."""

    model_config = ConfigDict(frozen=True)
    codigo: Literal["SIN_ANUNCIO", "PROCESO_TERMINADO", "BETA_APAGADA"]
    texto: TextoLargo


# --------------------------------------------------------------------------------------------------
# Contrato EX v2 (spec 014, `contracts/integracion-ex-v2.md`): contexto de vacantes y resultados.
#
# Lo que EX responde a `/contexto` se lee ESTRICTO: un campo de más, un límite incumplido, un importe
# en una remuneración no publicada o un enlace con parámetros es `ex_protocolo_invalido` y no se
# muestra ninguno de sus datos (AC-40). Así no puede colarse una nota interna o un dato de otra persona.

Codigo = Annotated[str, Field(min_length=1, max_length=64)]
EstadoCampo = Literal["PUBLICADO", "NO_PUBLICADO", "NO_APLICA", "POR_DEFINIR"]
CodigoEtapa = Literal["PERFIL_INTEGRAL", "PRUEBA_PUESTO", "SIMULACION", "VALIDACION", "DECISION"]
TipoResultado = Literal["CONTRATADO", "NO_CONTINUA", "CERRADA"]
CAMPOS_FICHA = (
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
)


def _texto(maximo: int, nulo: bool = False):
    tipo = Annotated[str, Field(min_length=1, max_length=maximo)]
    return tipo | None if nulo else tipo


class ContratoEX(BaseModel):
    """Respuesta de EX v2: estricta y sin campos de más."""

    model_config = ConfigDict(extra="forbid", frozen=True)


class Campo(ContratoEX):
    estado: EstadoCampo
    texto: _texto(600, True) = None

    @model_validator(mode="after")
    def _texto_solo_publicado(self):
        # Una remuneración oculta va NO_PUBLICADO sin ningún importe: un texto fuera de PUBLICADO es
        # un dato que EX no autorizó a mostrar.
        if (self.estado == "PUBLICADO") != (self.texto is not None):
            raise ValueError("El texto de un campo va solo, y siempre, con PUBLICADO")
        return self


class Ficha(ContratoEX):
    descripcion: Campo
    proposito: Campo
    responsabilidades: Campo
    requisitos: Campo
    ubicacion: Campo
    modalidad: Campo
    horario: Campo
    remuneracion: Campo
    tipoContrato: Campo
    beneficios: Campo


class Convocatoria(ContratoEX):
    estado: Literal["PUBLICADA", "CERRADA"]
    cerradaEn: FechaZona | None = None
    revision: int = Field(ge=0)

    @model_validator(mode="after")
    def _cierre(self):
        if (self.estado == "CERRADA") != (self.cerradaEn is not None):
            raise ValueError("cerradaEn va solo, y siempre, con una convocatoria CERRADA")
        return self


class VacanteEX(ContratoEX):
    ref: Codigo
    titulo: Vacante
    empresa: _texto(60, True) = None
    distintivo: _texto(72, True) = None
    convocatoria: Convocatoria
    ficha: Ficha


class Etapa(ContratoEX):
    codigo: CodigoEtapa
    nombre: _linea(60)
    explicacion: _texto(300)
    orden: int = Field(ge=0, le=100)
    estado: Literal["HECHA", "ACTUAL", "PREVISTA"]


class Situacion(ContratoEX):
    estado: Literal["ACTIVA", "FINAL"]
    etapaCodigo: CodigoEtapa | None = None
    momento: Literal["POR_HABILITAR", "TURNO_CANDIDATO", "CALIFICANDO", "POR_CONFIRMAR"] | None = None
    titulo: _texto(80)
    texto: _texto(300)
    actualizadaEn: FechaZona


def enlace_publico(enlace: str) -> str:
    """La URL fija de «Mis procesos»: https, sin credenciales, parámetros ni fragmento (C-3)."""
    from urllib.parse import urlsplit

    partes = urlsplit(enlace)
    if (
        partes.scheme != "https"
        or not partes.hostname
        or partes.username
        or partes.password
        or "?" in enlace
        or "#" in enlace
        or any(c.isspace() for c in enlace)
    ):
        raise ValueError("El enlace de EX debe ser una URL https sin credenciales, parámetros ni fragmento")
    return enlace


class Accion(ContratoEX):
    tipo: Literal[
        "EVALUACION_INICIAL", "PRUEBA_PUESTO", "CUESTIONARIO_TECNICO", "SIMULACION", "VALIDACION", "OTRA"
    ]
    estado: Literal["HABILITADA", "EN_CURSO", "COMPLETADA", "VENCIDA"]
    instrucciones: _texto(600)
    ingreso: _texto(600)
    enlace: Annotated[str, Field(max_length=300), AfterValidator(enlace_publico)] | None = None
    modalidad: Literal["CRONOMETRADA", "PLAZO_ABIERTO"] | None = None
    duracionMinutos: int | None = Field(default=None, ge=1, le=100_000)
    plazoDias: int | None = Field(default=None, ge=1, le=3650)
    empezarAntesDe: FechaZona | None = None
    iniciadaEn: FechaZona | None = None
    entregarAntesDe: FechaZona | None = None
    zonaHoraria: Literal["America/Lima"]

    @property
    def abierta(self) -> bool:
        return self.estado in ("HABILITADA", "EN_CURSO")

    @model_validator(mode="after")
    def _enlace_segun_estado(self):
        if self.abierta != (self.enlace is not None):
            raise ValueError("El enlace es obligatorio con HABILITADA o EN_CURSO, y nulo en otro estado")
        return self


class ResultadoEX(ContratoEX):
    tipo: TipoResultado
    fecha: FechaZona
    revision: int = Field(ge=1)
    explicacion: _texto(300, True) = None
    esCorreccion: bool
    consultableHasta: FechaZona


class ContextoEX(ContratoEX):
    """`200` de `/contexto` con `postulacionRef`: lo autorizado de UNA postulación propia."""

    postulacionRef: RefPostulacion
    consultadoEn: FechaZona
    actualizadoEn: FechaZona
    revisionContexto: int = Field(ge=0)
    vacante: VacanteEX
    procedimiento: list[Etapa] = Field(max_length=8)
    situacion: Situacion
    accion: Accion | None = None
    resultado: ResultadoEX | None = None

    @model_validator(mode="after")
    def _coherente(self):
        if self.accion and self.accion.enlace and self.postulacionRef in self.accion.enlace:
            # El enlace es el mismo para todas las personas: nunca lleva la referencia.
            raise ValueError("El enlace no puede identificar a la persona ni a la postulación")
        if (self.situacion.estado == "FINAL") != (self.resultado is not None):
            raise ValueError("Una situación FINAL lleva su resultado, y solo ella")
        return self

    def etapa_actual(self) -> Etapa | None:
        actual = [e for e in self.procedimiento if e.estado == "ACTUAL"]
        if actual:
            return actual[0]
        codigo = self.situacion.etapaCodigo
        return next((e for e in self.procedimiento if e.codigo == codigo), None)


class VacanteResumen(ContratoEX):
    titulo: Vacante
    distintivo: _texto(72, True) = None


class Resumen(ContratoEX):
    postulacionRef: RefPostulacion
    vacante: VacanteResumen
    situacion: Literal["ACTIVA", "FINAL"]
    resultado: TipoResultado | None = None
    convocatoria: Literal["PUBLICADA", "CERRADA"]
    actualizadaEn: FechaZona

    @model_validator(mode="after")
    def _coherente(self):
        if (self.situacion == "FINAL") != (self.resultado is not None):
            raise ValueError("Una postulación FINAL lleva su resultado, y solo ella")
        return self


class ListadoEX(ContratoEX):
    """`200` de `/contexto` sin referencia: hasta 9 postulaciones consultables, más recientes primero."""

    postulaciones: list[Resumen] = Field(max_length=9)
    cursor: Annotated[str, Field(min_length=1, max_length=200)] | None
    consultadoEn: FechaZona

    @model_validator(mode="after")
    def _sin_repetidas(self):
        refs = [p.postulacionRef for p in self.postulaciones]
        if len(set(refs)) != len(refs):
            raise ValueError("Una postulación aparece dos veces en el listado")
        return self


class SinAccesoEX(BaseModel):
    """`404 SIN_ACCESO`: la referencia o el cursor no existe, es ajeno o ya no tiene acceso."""

    model_config = ConfigDict(frozen=True)
    codigo: Literal["SIN_ACCESO"] = "SIN_ACCESO"


class PeticionContexto(Contrato):
    telefono: Telefono
    postulacionRef: RefPostulacion | None = None
    cursor: Annotated[str, Field(min_length=1, max_length=200)] | None = None

    @model_validator(mode="after")
    def _uno_u_otro(self):
        if self.postulacionRef is not None and self.cursor is not None:
            raise ValueError("postulacionRef y cursor no se combinan")
        return self


# EX llama al bot: `POST /v1/ex/resultados` (C-4). Estricto, como el resto de `/v1/ex/*`.
class ResultadoFinal(Contrato):
    tipo: TipoResultado
    fecha: FechaZona
    revision: int = Field(ge=1)
    explicacion: _texto(300, True) = None
    esCorreccion: bool
    consultableHasta: FechaZona


class ConvocatoriaCerrada(Contrato):
    cerradaEn: FechaZona
    revision: int = Field(ge=1)


class AutorizacionAvisoFinal(Contrato):
    autorizado: bool
    caducaEn: FechaZona


class EventoResultadoEX(Contrato):
    """Un resultado final o un cierre de convocatoria. `eventoId` (UUIDv7) es la clave de idempotencia."""

    eventoId: IdNuevo
    tipo: Literal["RESULTADO", "CONVOCATORIA_CERRADA"]
    telefono: Telefono
    postulacionRef: RefPostulacion
    nombre: Nombre
    vacante: Vacante
    ocurridoEn: FechaZona
    resultado: ResultadoFinal | None = None
    convocatoria: ConvocatoriaCerrada | None = None
    aviso: AutorizacionAvisoFinal
    cierraVinculo: bool

    @model_validator(mode="after")
    def _segun_tipo(self):
        if self.tipo == "RESULTADO":
            if self.resultado is None or self.convocatoria is not None or not self.cierraVinculo:
                raise ValueError("RESULTADO lleva resultado y cierraVinculo=true")
        elif self.convocatoria is None or self.resultado is not None or self.cierraVinculo:
            raise ValueError("CONVOCATORIA_CERRADA lleva convocatoria y cierraVinculo=false")
        if self.aviso.caducaEn > self.ocurridoEn + timedelta(hours=24):
            raise ValueError("La autorización del aviso final dura como mucho 24 h desde el hecho")
        return self


class EventoAceptado(Contrato):
    eventoId: IdNuevo
