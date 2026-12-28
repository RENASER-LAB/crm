"""Tipos compartidos del contrato v1; no conceden autoridad de negocio por sí mismos."""

import base64
import binascii
import hashlib
import re
from datetime import UTC, time
from typing import Annotated, Any, Literal, get_args
from uuid import UUID

from pydantic import (
    AfterValidator,
    AwareDatetime,
    BaseModel,
    ConfigDict,
    Field,
    JsonValue,
    SerializerFunctionWrapHandler,
    WithJsonSchema,
    field_validator,
    model_serializer,
    model_validator,
)

from renaser_conversacion.dominio.contrato_flujos import FlujoRecorrido, validar_flujos
from renaser_conversacion.dominio.contrato_material import validar_audio
from renaser_conversacion.dominio.modelos import digest
from renaser_conversacion.dominio.proposito import MAXIMO_REFERENCIA, es_proposito

MAX_IMAGEN = 524288  # Mismo tope que medio_saliente: una entrada QR pesa unos pocos KiB.


def v7(value: UUID) -> UUID:
    if value.version != 7:
        raise ValueError("El identificador nuevo debe ser UUIDv7")
    return value


IdNuevo = Annotated[
    UUID,
    AfterValidator(v7),
    WithJsonSchema(
        {
            "type": "string",
            "format": "uuid",
            "pattern": (
                r"^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-7[0-9a-fA-F]{3}-"
                r"[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$"
            ),
        }
    ),
]
Texto = Annotated[str, Field(min_length=1, max_length=4096)]
Revision = Annotated[int, Field(ge=1, strict=True)]
FechaUTC = Annotated[AwareDatetime, AfterValidator(lambda d: d.astimezone(UTC))]


class Contrato(BaseModel):
    model_config = ConfigDict(extra="forbid")


class SujetoCanal(Contrato):
    account_id: IdNuevo
    interlocutor: str = Field(pattern=r"^[0-9]{5,20}$")
    conversation_id: IdNuevo
    message_id: IdNuevo
    provider_message_id: Texto
    occurred_at: FechaUTC
    # Acredita el mensaje recibido por el canal; nunca búsqueda por nombre.
    evidence_hash: str = Field(pattern=r"^[a-f0-9]{64}$")


RedSocial = Literal["INSTAGRAM", "MESSENGER", "TIKTOK"]
CanalCRM = Literal["WHATSAPP", "INSTAGRAM", "MESSENGER", "TIKTOK"]


class SujetoRed(Contrato):
    """Interlocutor de una red social (spec 014): id alfanumérico del proveedor, nunca un teléfono.

    Es hermano de `SujetoCanal`, no su reemplazo: el de WhatsApp conserva su patrón numérico.
    """

    account_id: IdNuevo
    red: RedSocial
    interlocutor: str = Field(pattern=r"^[A-Za-z0-9_.:\-]{1,128}$")
    conversation_id: IdNuevo
    message_id: IdNuevo
    provider_message_id: Texto
    occurred_at: FechaUTC
    evidence_hash: str = Field(pattern=r"^[a-f0-9]{64}$")


def sujeto_de(proveedor: str, *, interlocutor: str, **campos) -> "SujetoCanal | SujetoRed":
    """El sujeto que corresponde al proveedor de la cuenta. Las personas de redes se guardan como
    `<red>:<id>` en `identidad_canal`; el contrato lleva la red y el id del proveedor por separado."""
    if proveedor == "whatsapp":
        return SujetoCanal(interlocutor=interlocutor, **campos)
    red, _, persona = interlocutor.partition(":")
    return SujetoRed(red=red.upper(), interlocutor=persona, **campos)


class AutorizacionRef(Contrato):
    id: IdNuevo
    revision: Revision


class ContenidoTexto(Contrato):
    type: Literal["text"]
    body: Texto


class SinOpcionalesVacios(Contrato):
    """Los campos opcionales ausentes no se serializan: la huella de un contenido sin ellos no cambia."""

    @model_serializer(mode="wrap")
    def _sin_nulos(self, handler: SerializerFunctionWrapHandler):
        datos = handler(self)
        return {k: v for k, v in datos.items() if v is not None} if isinstance(datos, dict) else datos


class CabeceraImagen(Contrato):
    """Imagen privada que el CRM adjunta a una plantilla con cabecera de imagen (la entrada QR).

    Viaja en bytes (base64) con su sha256 y solo en la solicitud del CRM: el servicio la guarda como
    medio privado y el contenido persistido conserva el id del medio, nunca los bytes ni una URL.
    """

    mime: Literal["image/png"]
    data_base64: str = Field(min_length=8, max_length=4 * (MAX_IMAGEN // 3 + 1))
    sha256: str = Field(pattern=r"^[a-f0-9]{64}$")

    def datos(self) -> bytes:
        return base64.b64decode(self.data_base64, validate=True)

    @model_validator(mode="after")
    def png_integro(self):
        try:
            datos = self.datos()
        except binascii.Error:
            raise ValueError("Imagen en base64 inválido") from None
        if not 1 <= len(datos) <= MAX_IMAGEN or not datos.startswith(b"\x89PNG\r\n\x1a\n"):
            raise ValueError("La cabecera debe ser un PNG de hasta 512 KiB")
        if hashlib.sha256(datos).hexdigest() != self.sha256:
            raise ValueError("El sha256 no corresponde a la imagen")
        return self


class CabeceraPrivada(Contrato):
    """Forma persistida de la cabecera: el medio privado ya guardado. El CRM nunca la envía así."""

    private_media_id: IdNuevo
    sha256: str = Field(pattern=r"^[a-f0-9]{64}$")


class MedioEnlace(SinOpcionalesVacios):
    """Imagen, video o documento que Meta descarga de un enlace firmado del CRM (bienvenida, spec 019).

    Solo HTTPS: el enlace vence y lo firma el CRM; aquí no se guardan bytes. `filename` solo en un documento.
    """

    kind: Literal["image", "video", "document", "audio"]
    link: str = Field(min_length=12, max_length=2048, pattern=r"^https://[^\s]+$")
    filename: str | None = Field(default=None, min_length=1, max_length=240)

    @model_validator(mode="after")
    def nombre_solo_en_documento(self):
        if self.filename is not None and self.kind != "document":
            raise ValueError("Solo un documento lleva nombre de archivo")
        validar_audio(self.kind, self.filename)
        return self


class ContenidoPlantilla(SinOpcionalesVacios):
    type: Literal["template"]
    name: str = Field(pattern=r"^[a-z0-9_]{1,512}$")
    language: str = Field(pattern=r"^[a-z]{2,3}(?:_[A-Z]{2})?$")
    variables: dict[str, str] = Field(default_factory=dict, max_length=30)
    # Solo plantillas aprobadas con cabecera de imagen (entrada_evento con su QR).
    header_image: CabeceraImagen | CabeceraPrivada | None = None
    # Cabecera de imagen, video o documento por enlace (bienvenida con la ventana cerrada, spec 019).
    header_media: MedioEnlace | None = None
    # Botones de respuesta rápida de la plantilla: el payload que vuelve al tocarlos, en su orden (spec 021:
    # `CONFIRMO_DIA:<día>` y `NO_PODRE_DIA:<día>` en la entrada de cada día).
    quick_replies: list[Annotated[str, Field(min_length=1, max_length=256)]] | None = Field(
        default=None, min_length=1, max_length=3
    )
    # El sufijo del botón de URL dinámica de la plantilla (`…/vacantes/{{1}}` de `continuar_postulacion`).
    # Solo caracteres que no cambian la ruta: ni barras, ni parámetros, ni fragmento.
    url_button: str | None = Field(default=None, min_length=1, max_length=256, pattern=r"^[A-Za-z0-9._~-]+$")

    @model_validator(mode="after")
    def una_cabecera(self):
        if self.header_image is not None and self.header_media is not None:
            raise ValueError("Una plantilla lleva una sola cabecera")
        if self.header_media is not None:
            validar_audio(self.header_media.kind, None, cabecera=True)
        return self


class ContenidoImagen(Contrato):
    type: Literal["image"]
    private_media_id: IdNuevo
    caption: str = Field(default="", max_length=1024)


class ContenidoMedio(MedioEnlace):
    """Imagen, video o documento por enlace, con pie opcional. Mensaje libre: solo con la ventana abierta."""

    type: Literal["media"]
    # Un sticker solo sale del chat, con su `archivo_id`: nada automático los manda.
    kind: Literal["image", "video", "document", "audio", "sticker"]
    caption: str | None = Field(default=None, min_length=1, max_length=1024)
    # Spec 053: el archivo que el equipo mandó desde el chat. Es el mismo en cada reintento: con él un archivo
    # sale una sola vez, y el despachador le da el tiempo que Meta necesita para bajarlo.
    archivo_id: IdNuevo | None = None
    # Nota de voz (OGG con Opus): WhatsApp la muestra con su onda y no como un audio adjunto.
    voice: Literal[True] | None = None

    @model_validator(mode="after")
    def audio_sin_pie(self):
        validar_audio(self.kind, self.filename, self.caption)
        if self.voice and self.kind != "audio":
            raise ValueError("Solo un audio puede ser nota de voz")
        if self.kind == "sticker" and (self.archivo_id is None or self.caption is not None):
            raise ValueError("Un sticker sale solo del chat y va sin pie")
        return self


class ContenidoUbicacion(Contrato):
    type: Literal["location"]
    latitude: float = Field(ge=-90, le=90, allow_inf_nan=False)
    longitude: float = Field(ge=-180, le=180, allow_inf_nan=False)
    name: str = Field(min_length=1, max_length=256)
    address: str = Field(min_length=1, max_length=1024)


class Boton(Contrato):
    id: str = Field(min_length=1, max_length=256)
    title: str = Field(min_length=1, max_length=20)


class Fila(SinOpcionalesVacios):
    id: str = Field(min_length=1, max_length=200)
    title: str = Field(min_length=1, max_length=24)
    description: str | None = Field(default=None, min_length=1, max_length=72)


class ContenidoInteractivo(SinOpcionalesVacios):
    """Botones (hasta 3) o una lista de hasta 10 filas que se abre con `button_text`; nunca ambos."""

    type: Literal["interactive"]
    body: str = Field(min_length=1, max_length=1024)
    buttons: list[Boton] | None = Field(default=None, min_length=1, max_length=3)
    button_text: str | None = Field(default=None, min_length=1, max_length=20)
    rows: list[Fila] | None = Field(default=None, min_length=1, max_length=10)

    @model_validator(mode="after")
    def ids_unicos(self):
        if (self.buttons is None) == (self.rows is None):
            raise ValueError("Un mensaje interactivo lleva botones o filas, exactamente uno de los dos")
        if (self.rows is None) != (self.button_text is None):
            raise ValueError("La lista exige el texto del botón que la abre; los botones no lo llevan")
        opciones = self.buttons or self.rows
        if len({o.id for o in opciones}) != len(opciones):
            raise ValueError("Las opciones requieren identificadores distintos")
        return self


Contenido = Annotated[
    ContenidoTexto
    | ContenidoPlantilla
    | ContenidoImagen
    | ContenidoMedio
    | ContenidoUbicacion
    | ContenidoInteractivo,
    Field(discriminator="type"),
]


class SolicitudEnvio(Contrato):
    request_id: IdNuevo
    account_id: IdNuevo
    origin: Literal["RESPUESTA", "MANUAL", "AGENDA", "INSCRIPCION", "CAMPANA"]
    # Una persona de WhatsApp (teléfono) o de una red (Instagram, Messenger): el equipo responde a ambas.
    subject_ref: SujetoCanal | SujetoRed
    content: Contenido
    authorization_ref: AutorizacionRef
    valid_until: FechaUTC
    correlation_id: IdNuevo
    conversation_id: IdNuevo
    expected_revision: Annotated[int, Field(ge=0, strict=True)]
    # Spec 012: para registrar la decisión del calendario de contacto por campaña y evento.
    campaign_id: UUID | None = None
    event_id: UUID | None = None
    # Spec 044 (D-05): para qué es este envío, así el bot sabe a qué responde la persona. Opcionales.
    purpose: str | None = None
    purpose_ref: Annotated[str, Field(max_length=MAXIMO_REFERENCIA)] | None = None

    @field_validator("purpose")
    @classmethod
    def proposito_conocido(cls, valor):
        if not es_proposito(valor):
            raise ValueError("Propósito de envío desconocido")
        return valor

    @model_validator(mode="after")
    def sujeto_coherente(self):
        if (
            self.account_id != self.subject_ref.account_id
            or self.conversation_id != self.subject_ref.conversation_id
        ):
            raise ValueError("Cuenta/conversación no coincide con el sujeto acreditado")
        return self


class PermisoDeArchivos(Contrato):
    """Si a una conversación se le puede mandar ahora un archivo (spec 053). Se pregunta antes de subirlo."""

    permitido: bool
    motivo: Literal["solo_whatsapp", "ventana_cerrada", "baja_vigente"] | None = None
    window_until: FechaUTC | None = None
    # Lo que este bot sabe mandar desde el chat. El CRM se actualiza antes: sin esta lista, no pide stickers.
    clases: list[Literal["image", "video", "document", "audio", "sticker"]] = [
        "image",
        "video",
        "document",
        "audio",
        "sticker",
    ]


class ConsultaVigentes(Contrato):
    ids: list[IdNuevo] = Field(min_length=1, max_length=200)


class ConversacionesVigentes(Contrato):
    """De las consultadas, las que siguen en el historial: las demás se borraron (retención o a pedido)."""

    vigentes: list[IdNuevo]


class ResultadoEnvio(Contrato):
    envio_id: IdNuevo
    execution: Literal["PENDIENTE", "DESPACHANDO", "ACEPTADO", "RECHAZADO", "INCIERTO"]
    delivery: Literal["sent", "delivered", "read", "failed"] | None = None
    provider_id: str | None = None
    reason: str | None = None
    revision: Revision
    # Spec 012: con `calendario_*` en `reason`, el siguiente momento en que el envío sí se permite.
    retry_after: FechaUTC | None = None


class SobreIntegracion(Contrato):
    schema_version: Literal[1]
    event_id: IdNuevo
    type: Texto
    origin: Texto
    occurred_at: FechaUTC
    ambito: Texto
    entity_type: Texto
    entity_id: IdNuevo
    entity_version: Revision
    correlation_id: IdNuevo
    payload: dict[str, JsonValue]
    payload_hash: str = Field(pattern=r"^[a-f0-9]{64}$")

    @model_validator(mode="after")
    def verificar_hash(self):
        if digest(self.payload) != self.payload_hash:
            raise ValueError("El hash no corresponde al payload canónico")
        return self


class CapturaCRM(Contrato):
    subject_ref: SujetoCanal
    observacion_id: IdNuevo
    sujeto: Literal["interlocutor"]
    campo: Literal["nombre", "ciudad", "interes"]
    valor: str = Field(min_length=1, max_length=256)
    evidencia: Texto
    confianza: float = Field(ge=0, le=1, allow_inf_nan=False)
    version_base_crm: Revision | None = None


class AtribucionCRM(Contrato):
    """Enlace `(c:…)` con el que escribió el interlocutor; el CRM resuelve campaña y variante."""

    subject_ref: SujetoCanal | SujetoRed
    atribucion_id: IdNuevo
    codigo: str = Field(pattern=r"^[0-9a-hjkmnp-tv-z]{8}$")
    canal: CanalCRM = "WHATSAPP"


ValorFlujo = Annotated[str, Field(max_length=2048)] | int | float | bool | None
ElementoFlujo = Annotated[str, Field(max_length=256)] | int | float
TokenFlujo = Annotated[
    str,
    Field(pattern=r"^[a-z0-9_]{1,64}:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$"),
]
DatosFlujo = Annotated[
    dict[
        Annotated[str, Field(min_length=1, max_length=64)],
        ValorFlujo | Annotated[list[ElementoFlujo], Field(max_length=30)],
    ],
    Field(max_length=50),
    # OpenAPI 3.0 no admite propertyNames: el límite de 64 de las claves queda en el validador.
    WithJsonSchema(
        {
            "type": "object",
            "maxProperties": 50,
            "additionalProperties": {
                "nullable": True,
                "anyOf": [
                    {"type": "string", "maxLength": 2048},
                    {"type": "number"},
                    {"type": "boolean"},
                    {
                        "type": "array",
                        "maxItems": 30,
                        "items": {"anyOf": [{"type": "string", "maxLength": 256}, {"type": "number"}]},
                    },
                ],
            },
        }
    ),
]


class FlujoCRM(Contrato):
    """Respuesta de un WhatsApp Flow (`nfm_reply`); el CRM valida el `flow_token` contra el sujeto.

    `flow_token` es la convención del CRM al enviar: `<nombreFlow>:<asistenteId>`. Los datos son
    planos (sin objetos anidados) y acotados: no se reenvía JSON arbitrario del canal.
    """

    subject_ref: SujetoCanal
    flujo_id: IdNuevo
    flow_token: TokenFlujo
    datos: DatosFlujo


class InteresRespuestaCRM(Contrato):
    """La persona tocó «Sí» o «Ahora no» en un ofrecimiento de la landing (spec 026). `evento_id` solo viene
    cuando eligió un evento concreto (un solo evento, o la fila de la lista)."""

    subject_ref: SujetoCanal
    interes_mensaje_id: IdNuevo
    respuesta: Literal["SI", "NO"]
    evento_id: UUID | None = None


class EventoInteres(Contrato):
    evento_id: UUID
    campana_codigo: str = Field(pattern=r"^[0-9a-hjkmnp-tv-z]{8}$")
    nombre: str = Field(min_length=1, max_length=120)
    dia: str | None = Field(default=None, min_length=1, max_length=60)
    precio: str | None = Field(default=None, min_length=1, max_length=30, description="null si es gratuito")
    etapa: Literal["DATOS", "DIA"]


class PlantillaInteres(Contrato):
    name: str = Field(pattern=r"^[a-z0-9_]{1,512}$")
    language: str = Field(pattern=r"^[a-z]{2,3}(?:_[A-Z]{2})?$")
    variables: dict[str, str] = Field(default_factory=dict, max_length=30)


ORIGENES_DE_DIFUSION = ("IMPORTADO_ACEPTO", "INSCRITO_EVENTO")


class ConsentimientoInteres(Contrato):
    """La casilla que marcó la persona en la landing (constitución I): el CRM la guarda y la manda tal
    cual, para que la autorización del bot cite el texto y la versión que aceptó. Con `ESCRIBIO_AL_NUMERO`
    (spec 034) no hubo casilla: la persona escribió antes al número y el bot lo comprueba. Con
    `IMPORTADO_ACEPTO` o `INSCRITO_EVENTO` (spec 046, difusión) el permiso es el de la lista importada o el de
    la inscripción, y `evidencia` dice de dónde sale."""

    version: str = Field(min_length=1, max_length=40)
    texto: str = Field(min_length=1, max_length=600)
    aceptado_en: FechaUTC
    origen: Literal["LANDING", "ESCRIBIO_AL_NUMERO", "IMPORTADO_ACEPTO", "INSCRITO_EVENTO"]
    evidencia: dict[str, str] | None = Field(default=None, max_length=30)

    @model_validator(mode="after")
    def evidencia_segun_origen(self):
        de_difusion = self.origen in ORIGENES_DE_DIFUSION
        if de_difusion and not self.evidencia:
            raise ValueError("Los orígenes de difusión exigen evidencia")
        if not de_difusion and self.evidencia is not None:
            raise ValueError("Solo los orígenes de difusión llevan evidencia")
        return self


class SolicitudInteres(Contrato):
    """Lo que el CRM le pide al bot ofrecer a quien dejó sus datos en la landing y no se registró (spec
    026)."""

    account_id: IdNuevo
    interlocutor: str = Field(pattern=r"^[0-9]{5,20}$")
    nombre: str = Field(min_length=1, max_length=120)
    interes_mensaje_id: IdNuevo
    eventos: list[EventoInteres] = Field(min_length=1, max_length=50)
    plantilla: PlantillaInteres
    texto_normal: str = Field(min_length=1, max_length=1024)
    consentimiento: ConsentimientoInteres


class ResultadoInteres(Contrato):
    resultado: Literal["PLANTILLA", "MENSAJE", "OMITIDO_YA_CONVERSA", "SUPRIMIDO", "RECHAZADO"]
    motivo: str | None = None
    envio_id: IdNuevo | None = None
    # Con un rechazo del calendario de contacto: el siguiente momento en que sí se permite.
    retry_after: FechaUTC | None = None


class ConsentimientoDifusion(Contrato):
    """El permiso que respalda una difusión con plantilla (spec 046), tal como lo guarda el CRM: la lista que
    el equipo importó con su «acepto» o la inscripción a un evento. `evidencia` cita de dónde sale (archivo y
    fila, o asistente y fecha); el bot la guarda en la autorización de campaña."""

    origen: Literal["IMPORTADO_ACEPTO", "INSCRITO_EVENTO"]
    texto: str = Field(min_length=1, max_length=600)
    version: str = Field(min_length=1, max_length=40)
    aceptado_en: FechaUTC
    evidencia: dict[str, str] = Field(min_length=1, max_length=30)


class SolicitudDifusion(Contrato):
    """Lo que el CRM le pide al bot enviar, con una plantilla aprobada, a una persona de una difusión (spec
    046). Siempre plantilla: nunca mensaje interactivo."""

    account_id: IdNuevo
    interlocutor: str = Field(pattern=r"^[0-9]{5,20}$")
    # Sin nombre en la lista: el respaldo («de nuevo») ya va dentro de la variable (spec 046, A-09).
    nombre: str | None = Field(default=None, min_length=1, max_length=120)
    difusion_envio_id: IdNuevo
    plantilla: PlantillaInteres
    # La categoría de Meta de la plantilla, tal como la conoce el CRM; el bot la deja anotada con el permiso.
    categoria: Literal["MARKETING", "UTILITY", "AUTHENTICATION"] | None = None
    consentimiento: ConsentimientoDifusion

    @field_validator("plantilla")
    @classmethod
    def variables_llenas(cls, plantilla: PlantillaInteres) -> PlantillaInteres:
        if any(not valor.strip() for valor in plantilla.variables.values()):
            raise ValueError("Ninguna variable de la plantilla puede ser vacía")
        return plantilla


class ResultadoDifusion(Contrato):
    resultado: Literal["PLANTILLA", "SUPRIMIDO", "RECHAZADO"]
    motivo: str | None = None
    envio_id: IdNuevo | None = None
    # Con un rechazo del calendario de contacto: el siguiente momento en que sí se permite.
    retry_after: FechaUTC | None = None


class ResolverIdentidad(Contrato):
    subject_ref: SujetoCanal
    proposito: Literal["CONSULTAR_REGISTRO", "CONSULTAR_ASISTENCIA", "OPERACION"]


class IdentidadResuelta(Contrato):
    estado: Literal["VINCULADA", "NO_VINCULADA", "AMBIGUA"]
    subject_ref: SujetoCanal
    crm_contact_id: UUID | None = None
    vinculo_id: IdNuevo | None = None
    revision: Revision | None = None

    @model_validator(mode="after")
    def vinculo_completo(self):
        completo = all(v is not None for v in (self.crm_contact_id, self.vinculo_id, self.revision))
        if (self.estado == "VINCULADA") != completo:
            raise ValueError("Vínculo confirmado exige IDs y revisión")
        if self.estado != "VINCULADA" and any(
            v is not None for v in (self.crm_contact_id, self.vinculo_id, self.revision)
        ):
            raise ValueError("Identidad no resuelta no expone IDs de otra ficha")
        return self


class Consentimiento(Contrato):
    texto: Texto
    version: Texto
    occurred_at: FechaUTC
    origen: Literal["WHATSAPP", "LANDING"]
    message_id: IdNuevo


class Inscribir(Contrato):
    type: Literal["INSCRIBIR"]
    nombre: str = Field(min_length=1, max_length=256)
    evento_id: UUID
    dias: list[UUID] = Field(min_length=1, max_length=100)
    consentimiento: Consentimiento
    # Spec 021 (D2): se inscribe pero NO acepta que le escribamos; el CRM no le programa nada proactivo.
    sin_mensajes: bool | None = None


class AceptarMensajes(Contrato):
    """ACEPTO (spec 021): quien se inscribió sin recibir mensajes acepta ahora, con el texto mostrado."""

    type: Literal["ACEPTAR_MENSAJES"]
    registro_id: UUID
    consentimiento: Consentimiento


class ConfirmarParticipacion(Contrato):
    type: Literal["CONFIRMAR_PARTICIPACION"]
    registro_id: UUID


class CancelarParticipacion(Contrato):
    type: Literal["CANCELAR_PARTICIPACION"]
    registro_id: UUID


class ElegirDias(Contrato):
    type: Literal["ELEGIR_DIAS"]
    registro_id: UUID
    dias: list[UUID] = Field(min_length=1, max_length=100)


class ReenviarQR(Contrato):
    type: Literal["REENVIAR_QR"]
    registro_id: UUID
    dia_id: UUID


class ConfirmarDia(Contrato):
    """«Confirmo» en la entrada de un día (spec 021): confirma la asistencia a ese día, no a todos."""

    type: Literal["CONFIRMAR_DIA"]
    registro_id: UUID
    dia_id: UUID


Operacion = Annotated[
    Inscribir
    | ConfirmarParticipacion
    | CancelarParticipacion
    | ElegirDias
    | ReenviarQR
    | ConfirmarDia
    | AceptarMensajes,
    Field(discriminator="type"),
]


class SolicitudOperacion(Contrato):
    operation_id: IdNuevo
    subject_ref: SujetoCanal
    vinculo_id: IdNuevo | None = None
    expected_version: Revision | None = None
    operation: Operacion
    request_evidence: Texto
    expires_at: FechaUTC
    correlation_id: IdNuevo

    @model_validator(mode="after")
    def evidencia_y_vinculo(self):
        if self.operation.type != "INSCRIBIR" and (self.vinculo_id is None or self.expected_version is None):
            raise ValueError("La operación exige vínculo y versión comerciales")
        if (
            isinstance(self.operation, Inscribir | AceptarMensajes)
            and self.operation.consentimiento.message_id != self.subject_ref.message_id
        ):
            raise ValueError("Consentimiento no corresponde al mensaje acreditado")
        return self


MetodoPago = Literal["TARJETA", "YAPE", "CIP"]


class InstruccionPago(Contrato):
    """Cómo paga la persona su orden del CRM (spec 018): el texto ya trae monto, código y vencimiento."""

    codigo: str = Field(pattern=r"^RN-[2-9A-HJKMNP-Z]{6}$")
    texto: str = Field(min_length=1, max_length=1024)
    vence_en: FechaUTC
    # Spec 022: los métodos de pago de la cuenta de cobro (solo viene si hay más de uno) y el importe.
    metodos: list[MetodoPago] = Field(default_factory=list, max_length=3)
    monto: str | None = Field(default=None, pattern=r"^\d{1,8}\.\d{2}$")
    moneda: str | None = Field(default=None, pattern=r"^[A-Z]{3}$")


class SinAforo(Contrato):
    """Spec 023: la campaña llenó sus cupos. Lo que el bot necesita para explicarlo con cariño."""

    nombre: str | None = Field(default=None, max_length=256)
    campana: str | None = Field(default=None, max_length=256)
    alternativas: list[str] = Field(default_factory=list, max_length=10)
    primera: bool = False


class CobroCRM(Contrato):
    """Respuesta de `POST /cobros`: la instrucción si está LISTA; si no, solo el estado."""

    estado: Literal["LISTA", "NO_COBRA_EL_CRM", "SIN_CUENTA", "PROVEEDOR_NO_RESPONDE", "SIN_CUPO"]
    codigo: str | None = None
    texto: str | None = Field(default=None, max_length=1024)
    vence_en: FechaUTC | None = None
    monto: str | None = None
    moneda: str | None = None
    # Spec 023, solo con SIN_CUPO: con qué se arma el «no hay aforo» (nada se inventa).
    nombre: str | None = Field(default=None, max_length=256)
    campana: str | None = Field(default=None, max_length=256)
    alternativas: list[str] = Field(default_factory=list, max_length=10)
    primera: bool = False
    metodos: list[MetodoPago] = Field(default_factory=list, max_length=3)


class PagoMetodoCRM(Contrato):
    """Respuesta de `POST /cobros/metodo` (spec 022): la persona eligió cómo pagar.

    `texto` es la instrucción del CRM (enlace o CIP) o el motivo de un rechazo de Yape, ya en palabras para la
    persona; el bot no inventa nada. Nunca trae el código de Yape que se le mandó."""

    estado: Literal[
        "LISTA",
        "PAGADO",
        "RECHAZADO",
        "INTENTOS_AGOTADOS",
        "METODO_NO_DISPONIBLE",
        "SIN_ORDEN",
        "SIN_CUPO",
        "PROVEEDOR_NO_RESPONDE",
        "EN_REVISION",
        "NO_COBRA_EL_CRM",
        "SIN_CUENTA",
    ]
    codigo: str | None = None
    texto: str | None = Field(default=None, max_length=1024)
    puede_reintentar: bool = False
    # Spec 023, solo con SIN_CUPO: con qué se arma el «no hay aforo» (el mismo de /cobros).
    nombre: str | None = Field(default=None, max_length=256)
    campana: str | None = Field(default=None, max_length=256)
    alternativas: list[str] = Field(default_factory=list, max_length=10)
    primera: bool = False


class ResultadoOperacion(Contrato):
    operation_id: IdNuevo
    request_hash: str = Field(pattern=r"^[a-f0-9]{64}$")
    estado: Literal["PENDIENTE", "APLICADA", "RECHAZADA", "CONFLICTO", "EXPIRADA"]
    reason: str | None = None
    crm_ids: dict[str, UUID] = Field(default_factory=dict)
    business_version: Revision | None = None
    as_of: FechaUTC
    # Spec 018: al inscribirse en una campaña que cobra con el CRM, cómo pagar (opcional).
    instruccion_pago: InstruccionPago | None = None
    # Spec 023: con reason `sin_aforo`, los datos del mensaje de falta de cupo.
    sin_aforo: SinAforo | None = None
    # Spec 021: tras INSCRIBIR, si la persona quedó con consentimiento para que le escribamos (quien ya había
    # aceptado antes lo conserva aunque elija «Sin recibir mensajes»).
    mensajes_aceptados: bool | None = None
    # Spec 047, B4: tras INSCRIBIR, true si la campaña es solo VIRTUAL (sin puerta ni entrada con QR). Sin el
    # campo (un CRM anterior) vale lo de siempre.
    campana_virtual: bool | None = None

    @model_validator(mode="after")
    def prueba_aplicacion(self):
        if self.estado == "APLICADA" and (not self.crm_ids or self.business_version is None):
            raise ValueError("Resultado aplicado exige IDs y versión de negocio")
        if self.estado != "APLICADA" and (self.crm_ids or self.business_version is not None):
            raise ValueError("Un pendiente o rechazo no confirma éxito comercial")
        return self


class ResultadoAplicacion(Contrato):
    event_id: IdNuevo
    estado: Literal["APLICADO", "RECHAZADO", "CONFLICTO", "INTERVENCION"]
    revision: Revision
    reason: str | None = None


class Conocimiento(SinOpcionalesVacios):
    type: Literal["FAQ", "EVENTO", "CAMPANA", "RECORRIDO", "GRUPOS", "MARCA", "DOCUMENTO"]
    palabras: list[str] = Field(max_length=100)
    respuesta: Texto
    facts: dict[str, Any] = Field(default_factory=dict)
    # Spec 014: «Para quién» de una pregunta frecuente. Solo viaja con POSTULANTES (la IA de postulantes);
    # sin él es general y, al no serializarse vacío, el contenido de las existentes no cambia.
    publico: Literal["GENERAL", "POSTULANTES"] | None = None


class Publicacion(Contrato):
    source: Texto
    external_entity: Texto
    revision: Revision
    published_at: FechaUTC
    valid_until: FechaUTC | None = None
    retired: bool
    content: Conocimiento
    approved_by: Texto

    @model_validator(mode="after")
    def vigencia_dinamica(self):
        # Un recorrido (y el catálogo de grupos, spec 013) rige hasta que el CRM lo retire o publique
        # otra versión: no caduca solo. Lo mismo la marca (spec 038): rige hasta que se archive o cambie, y
        # el documento del segundo cerebro (spec 041).
        if (
            self.content.type not in ("FAQ", "RECORRIDO", "GRUPOS", "MARCA", "DOCUMENTO")
            and not self.retired
            and self.valid_until is None
        ):
            raise ValueError("Conocimiento dinámico exige caducidad")
        if self.valid_until is not None and self.valid_until <= self.published_at:
            raise ValueError("Vigencia debe terminar después de la publicación")
        return self


class CambioPolitica(Contrato):
    account_id: IdNuevo
    subject: str | None = Field(default=None, pattern=r"^[0-9]{5,20}$")
    action: Literal["BAJA", "AUTORIZACION", "ELIMINACION", "PAUSA_CUENTA"]
    evidence: Texto
    revision: Revision
    paused: bool | None = None
    finalidad: Literal["SERVICIO", "TRAMITE", "CAMPANA"] | None = None
    expires_at: FechaUTC | None = None

    @model_validator(mode="after")
    def datos_por_accion(self):
        if self.action == "PAUSA_CUENTA" and (self.paused is None or self.subject is not None):
            raise ValueError("Pausa exige estado y no modifica sujeto individual")
        if self.action != "PAUSA_CUENTA" and self.subject is None:
            raise ValueError("La política exige sujeto del canal")
        if self.action == "AUTORIZACION" and (self.finalidad is None or self.expires_at is None):
            raise ValueError("Autorización exige finalidad y caducidad")
        return self


class ComandoAtencion(Contrato):
    expected_revision: Annotated[int, Field(ge=0, strict=True)]
    action: Literal["TOMAR", "DEVOLVER", "CERRAR"]
    operador_id: IdNuevo | None = None


class SeguirSinEsperar(Contrato):
    """Dejar de esperar la confirmación de un envío del equipo (spec 053). El servicio dice quién atiende."""

    operador_id: IdNuevo | None = None


class EstadoAtencion(Contrato):
    conversation_id: IdNuevo
    state: Literal["AUTOMATICA", "PENDIENTE_HUMANO", "TOMADA", "CERRADA"]
    revision: Annotated[int, Field(ge=0, strict=True)]
    operador_id: IdNuevo | None = None
    subject_ref: SujetoCanal | SujetoRed | None = None
    authorization_ref: AutorizacionRef | None = None
    window_until: FechaUTC | None = None


class SeguimientoNuevo(Contrato):
    source_operation_id: IdNuevo
    conversation_id: IdNuevo
    responsable: IdNuevo | None = None
    vencimiento: FechaUTC
    evidencia: Texto


class SeguimientoCambio(Contrato):
    expected_revision: Revision
    responsable: IdNuevo | None = None
    estado: Literal["PENDIENTE", "ASIGNADA", "RESUELTA", "CANCELADA"]
    vencimiento: FechaUTC


class Seguimiento(SeguimientoNuevo):
    id: IdNuevo
    revision: Revision
    estado: Literal["PENDIENTE", "ASIGNADA", "RESUELTA", "CANCELADA"]


class PlantillaDisponible(Contrato):
    """Plantilla aprobada de servicio con la que la consola responde fuera de la ventana (spec 011)."""

    name: str
    language: str
    variables: list[str]


class RegistroCRM(Contrato):
    registro_id: UUID
    evento_id: UUID
    estado: Texto
    dias: list[UUID]
    business_version: Revision
    as_of: FechaUTC
    # Spec 012, opcional: true solo si el registro viene de una compra de Hotmart APROBADA; false si
    # fue ANULADA; ausente en eventos gratuitos. Es el único hecho que fija «pago confirmado».
    pago_confirmado: bool | None = Field(
        default=None,
        description="Opcional (spec 012). true solo si el registro proviene de una compra de Hotmart "
        "APROBADA; false si fue ANULADA; ausente en eventos gratuitos.",
    )
    # Spec 021: true si se inscribió «sin recibir mensajes» y todavía no escribió ACEPTO.
    sin_mensajes: bool | None = None
    # Spec 022: true si hay una orden esperando el pago (en plazo). Una imagen de la persona no la confirma.
    pago_pendiente: bool | None = None


class AsistenciaCRM(Contrato):
    registro_id: UUID
    dia_id: UUID
    presente: bool
    verified_at: FechaUTC | None = None
    as_of: FechaUTC


class AlertaDelPase(Contrato):
    nivel: Annotated[int, Field(ge=1, le=3)]
    responsable: Annotated[str, Field(max_length=120)]
    estado: Literal["PROGRAMADA", "ENVIADA", "OMITIDA", "FALLIDA"]
    motivo: Annotated[str, Field(max_length=120)] | None = None
    enviada_en: FechaUTC | None = None


class PaseDeConversacion(Contrato):
    """Por qué la conversación espera a una persona (spec 042): motivo, 3 líneas y las alertas del pase."""

    motivo: Annotated[str, Field(max_length=60)]
    motivo_texto: Annotated[str, Field(max_length=120)]
    resumen: Annotated[list[Annotated[str, Field(max_length=140)]], Field(min_length=1, max_length=3)]
    estado: Literal["ABIERTO", "ATENDIDO"]
    abierto_en: FechaUTC
    alertas: list[AlertaDelPase] = []


class MensajeListado(Contrato):
    message_id: IdNuevo
    sequence: Revision
    direction: Literal["ENTRANTE", "SALIENTE"]
    content: dict[str, Any]
    occurred_at: FechaUTC
    source: Texto
    execution: str | None = None
    delivery: str | None = None
    # Spec 053: lo mandó el equipo, no se sabe si salió desde ese momento y frena lo que se escriba después.
    dudoso_desde: FechaUTC | None = None
    # Spec 025: lo escribió el dueño desde la app WhatsApp Business de su celular, no el bot ni la consola.
    eco: bool = False


class ResumenConversacion(Contrato):
    conversation_id: IdNuevo
    account_id: IdNuevo
    state: Literal["AUTOMATICA", "PENDIENTE_HUMANO", "TOMADA", "CERRADA"]
    revision: Annotated[int, Field(ge=0, strict=True)]
    pending: bool
    window_until: FechaUTC | None = None
    # Un teléfono, o `<red>:<id>` si la persona escribió por una red (spec 014).
    interlocutor: str = Field(pattern=r"^(?:[0-9]{5,20}|[a-z]+:[A-Za-z0-9_.\-]{1,128})$")
    operador_id: IdNuevo | None = None
    last_activity: FechaUTC | None = None
    canal: Literal["whatsapp", "instagram", "messenger", "tiktok"] | None = None
    usuario: Annotated[str, Field(max_length=64)] | None = None
    # El @ público de la cuenta de la red a la que escribió la persona (nunca el de la persona).
    cuenta_usuario: Annotated[str, Field(max_length=64)] | None = None
    # Nombre público de la persona en la red (Messenger) si Meta lo dio; nunca un correo.
    nombre: Annotated[str, Field(max_length=80)] | None = None
    # Traída de Meta y sin tráfico en vivo: el bot no la atiende. La consola la muestra como «Importada».
    importada: bool = False
    # De un postulante de EX (spec 007): fuera de la bandeja por defecto, de las métricas y de los contactos.
    postulante: bool = False
    # Spec 045: la empezó el bot (EX la vinculó por el portal sin que la persona hubiera escrito). La consola
    # la muestra como «Postulante · la empezó el bot».
    iniciada_por_bot: bool = False
    # Coexistencia (spec 025): el dueño escribió desde su celular y el bot calla en este chat hasta esta hora.
    celular_hasta: FechaUTC | None = None
    # El pase a una persona que sigue vigente (spec 042); None si la conversación no espera a nadie.
    pase: PaseDeConversacion | None = None
    # Spec 052: lo que la lista enseña de cada chat. Común a todo el equipo.
    ultimo_mensaje: MensajeListado | None = None
    # Mensajes de la persona que nadie del equipo leyó ni se contestaron.
    no_leidos: Annotated[int, Field(ge=0)] = 0
    marcada_no_leida: bool = False
    archivada: bool = False
    fijada: bool = False
    # Al buscar con letras: el trozo del mensaje más reciente donde aparece lo buscado.
    coincidencia: Annotated[str, Field(max_length=200)] | None = None


class NoLeidasDeCuenta(Contrato):
    """Cuántas conversaciones sin archivar tiene una cuenta sin leer (el globo de cada número) y cuántas
    esperan a una persona. Las cuentas con cero en las dos no vienen."""

    account_id: IdNuevo
    no_leidas: Annotated[int, Field(ge=0)]
    esperan: Annotated[int, Field(ge=0)] = 0


class CambioMarcas(Contrato):
    """Lo que no viene, no cambia. `hasta`: la secuencia del último mensaje que se estaba viendo al leer."""

    leida: bool | None = None
    hasta: Annotated[int, Field(ge=1, strict=True)] | None = None
    # Archivar también quita el fijado.
    archivada: bool | None = None
    fijada: bool | None = None


class MarcasConversacion(Contrato):
    conversation_id: IdNuevo
    no_leidos: Annotated[int, Field(ge=0)]
    marcada_no_leida: bool
    archivada: bool
    fijada: bool


class CapturaPendiente(Contrato):
    """Una captura de pago que espera a quien la valide (spec 042). `registro_id` es el id del asistente."""

    id: IdNuevo
    registro_id: UUID | None = None
    campana_id: UUID | None = None
    estado: Literal["PENDIENTE", "VALIDADA", "RECHAZADA", "SIN_CUPO"]
    creada_en: FechaUTC
    con_imagen: bool


class PaginaCapturas(Contrato):
    items: list[CapturaPendiente]


class ResolverCaptura(Contrato):
    # SIN_CUPO: el pago se validó pero ya no hay cupo; el pase sigue con una persona (devolución).
    estado: Literal["VALIDADA", "RECHAZADA", "SIN_CUPO"]
    por: Annotated[str, Field(min_length=1, max_length=120)]
    nota: Annotated[str, Field(max_length=200)] | None = None


class ResultadoCaptura(Contrato):
    id: IdNuevo
    estado: Literal["VALIDADA", "RECHAZADA", "SIN_CUPO"]
    resuelta_en: FechaUTC
    resuelta_por: Annotated[str, Field(max_length=120)]


Conteo = Annotated[int, Field(ge=0)]


class PendientesMetricas(Contrato):
    human: Conteo
    business_operations: Conteo
    capture_sync: Conteo
    media: Conteo


class LatenciaMetricas(Contrato):
    # Entrada persistida -> respuesta preparada en outbox; no mide entrega del proveedor.
    scope: Literal["entrada_a_respuesta_preparada"] = "entrada_a_respuesta_preparada"
    samples: Conteo
    p50_ms: Conteo | None = None
    p95_ms: Conteo | None = None


class PresupuestoMetricas(Contrato):
    resource: Literal["modelo", "transcripcion"]
    currency: str = Field(pattern=r"^[A-Z]{3}$")
    limit: Annotated[float, Field(ge=0, allow_inf_nan=False)]
    used: Annotated[float, Field(ge=0, allow_inf_nan=False)]
    percent: Annotated[float, Field(ge=0, allow_inf_nan=False)]
    stopped: bool
    alerts: list[Literal[80, 100]]


class Metricas(Contrato):
    captured: Conteo
    # Solo inscripciones APLICADAS por el CRM con registro_id; un pendiente no es conversión.
    confirmed_conversions: Conteo
    pending: Conteo
    known_cost: Annotated[float, Field(ge=0, allow_inf_nan=False)]
    unknown_cost_executions: Conteo
    as_of: FechaUTC
    account_id: IdNuevo | None = None
    period_from: FechaUTC | None = None
    period_to: FechaUTC | None = None
    conversations: Conteo = 0
    confirmed_operations: dict[str, Conteo] = Field(default_factory=dict)
    pending_detail: PendientesMetricas | None = None
    derived_to_human: Conteo = 0
    failed_sends: Conteo = 0
    uncertain_sends: Conteo = 0
    latency: LatenciaMetricas | None = None
    # NULL cuando existe al menos una ejecución con costo desconocido.
    total_cost: Annotated[float, Field(ge=0, allow_inf_nan=False)] | None = None
    executions_by_model: dict[str, Conteo] = Field(default_factory=dict)
    budgets: list[PresupuestoMetricas] = Field(default_factory=list)


class EntradaQR(Contrato):
    """Imagen privada del QR vigente de un día; el CRM la entrega solo al cliente autorizado."""

    ticket_id: UUID
    dia_id: UUID
    media_type: Literal["image/png"]
    sha256: str = Field(pattern=r"^[a-f0-9]{64}$")
    # Base64 estándar; 512 KiB de PNG como máximo una vez decodificado.
    contenido_base64: str = Field(min_length=8, max_length=699_052)

    def png(self) -> bytes:
        """Bytes verificados: base64 estricto, firma PNG, tamaño y hash declarado."""
        import base64
        import binascii
        import hashlib

        try:
            datos = base64.b64decode(self.contenido_base64, validate=True)
        except (binascii.Error, ValueError):
            raise ValueError("QR con base64 inválido") from None
        if not datos.startswith(b"\x89PNG\r\n\x1a\n") or not 8 < len(datos) <= 524_288:
            raise ValueError("QR fuera de formato o tamaño")
        if hashlib.sha256(datos).hexdigest() != self.sha256:
            raise ValueError("QR con hash distinto del declarado")
        return datos


class EntradasQR(Contrato):
    operation_id: IdNuevo
    registro_id: UUID
    business_version: Revision
    items: list[EntradaQR] = Field(min_length=1, max_length=31)

    @model_validator(mode="after")
    def dias_unicos(self):
        if len({i.dia_id for i in self.items}) != len(self.items):
            raise ValueError("Una entrada por día")
        return self


# --- Recorridos por campaña y calendario de contacto (spec 012) -------------------------------------
# La definición equivale a specs/012-flujos-por-campana/contracts/recorrido-definicion.schema.json.
# El CRM es su autor y la valida completa antes de publicar; aquí se revisa lo que el motor necesita
# para no tropezar: forma, ids únicos, paso inicial y saltos que existan.

IdRecorrido = Annotated[str, Field(pattern=r"^[a-z0-9_]{1,32}$")]
EstadoCanonico = Literal[
    "INTERES",
    "INSCRIPCION",
    "CONFIRMACION",
    "CHECKIN",
    "EXPERIENCIA",
    "SIGUIENTE_PASO",
    "CONDICIONES",
    "CHECKOUT",
    "PAGO_CONFIRMADO",
    "PREPARACION",
]
CampoEvento = Literal["fecha", "hora", "lugar", "como_llegar", "precio", "quien_dirige"]
TipoAccion = Literal[
    "IR_A_PASO",
    "DATO_EVENTO",
    "INSCRIBIR",
    "ENLACE_PAGO",
    "UNIRSE_GRUPO",
    "REENVIAR_QR",
    "DERIVAR",
    "TERMINAR",
]
MotivoCierre = Literal["CAMBIO_DE_CAMPANA", "TERMINADO", "BAJA", "CAMPANA_RETIRADA", "VENCIDO"]


class AccionRecorrido(Contrato):
    tipo: TipoAccion
    paso: IdRecorrido | None = None
    campo: CampoEvento | None = None

    @model_validator(mode="after")
    def argumentos(self):
        if (self.tipo == "IR_A_PASO") != (self.paso is not None):
            raise ValueError("IR_A_PASO lleva el paso al que va; ninguna otra acción lo lleva")
        if (self.tipo == "DATO_EVENTO") != (self.campo is not None):
            raise ValueError("DATO_EVENTO lleva el campo del evento; ninguna otra acción lo lleva")
        return self


class OpcionRecorrido(Contrato):
    id: Annotated[str, Field(pattern=r"^[a-z0-9_]{1,16}$")]
    texto: str = Field(min_length=1, max_length=24)
    accion: AccionRecorrido


class MensajeRecorrido(Contrato):
    """Texto aprobado con marcadores, o una plantilla de WhatsApp aprobada (fuera de la ventana)."""

    texto: str | None = Field(default=None, min_length=1, max_length=1024)
    plantilla: str | None = Field(default=None, min_length=1, max_length=512)

    @model_validator(mode="after")
    def uno_solo(self):
        if (self.texto is None) == (self.plantilla is None):
            raise ValueError("El mensaje es un texto o una plantilla, exactamente uno")
        return self


class RecordatorioRecorrido(Contrato):
    tras_horas: int = Field(ge=2, le=72)
    plantilla: str = Field(min_length=1)


class PasoRecorrido(Contrato):
    id: IdRecorrido
    titulo: str = Field(min_length=1, max_length=60)
    estado: EstadoCanonico
    alcanza_por_hecho: bool = False
    mensaje: MensajeRecorrido
    presentacion: Literal["BOTONES", "LISTA"] = "BOTONES"
    opciones: list[OpcionRecorrido] = Field(max_length=10)
    recordatorio: RecordatorioRecorrido | None = None


_VARIABLE_SEGUIMIENTO = re.compile(r"\{nombre\}|\{\{\s*(?:evento|fecha|hora)\s*\}\}")


class PasoSeguimiento(Contrato):
    """Un mensaje de seguimiento si la persona no responde (spec 036, R5)."""

    tras_minutos: int = Field(ge=15, le=10080)
    tipo: Literal["TEXTO", "PLANTILLA"]
    variantes: list[str] | None = Field(default=None, min_length=1, max_length=3)
    plantilla: str | None = Field(default=None, pattern=r"^[a-z0-9_]{1,512}$")
    ab: bool = False  # spec 043: «medir A/B»; solo un texto con exactamente 2 variantes

    @model_validator(mode="after")
    def coherente(self):
        if self.ab and (self.tipo != "TEXTO" or len(self.variantes or []) != 2):
            raise ValueError("El A/B es de un paso de texto con exactamente 2 variantes")
        if self.tipo == "TEXTO":
            if self.plantilla is not None or not self.variantes:
                raise ValueError("Un paso de texto lleva variantes y no plantilla")
            for variante in self.variantes:
                if not variante.strip() or len(variante) > 600:
                    raise ValueError("Cada variante tiene de 1 a 600 caracteres")
                if len(variante.strip().splitlines()) > 3:
                    raise ValueError("Cada variante tiene como máximo 3 líneas")
                if re.search(r"[{}]", _VARIABLE_SEGUIMIENTO.sub("", variante)):
                    raise ValueError("Variables permitidas: {nombre} {{evento}} {{fecha}} {{hora}}")
        elif self.variantes is not None or self.plantilla is None:
            raise ValueError("Un paso de plantilla lleva plantilla y no variantes")
        return self


class SeguimientoRecorrido(Contrato):
    """Bloque opcional de la definición: apagado por defecto; hasta 5 pasos con tiempos crecientes."""

    activo: bool = False
    pasos: list[PasoSeguimiento] = Field(max_length=5)

    @model_validator(mode="after")
    def crecientes(self):
        tiempos = [p.tras_minutos for p in self.pasos]
        if any(b <= a for a, b in zip(tiempos, tiempos[1:], strict=False)):
            raise ValueError("Los tiempos del seguimiento deben ser estrictamente crecientes")
        return self


class DefinicionRecorrido(Contrato):
    tipo: Literal["GRATUITO", "PAGADO"]
    inicio: IdRecorrido
    pasos: list[PasoRecorrido] = Field(min_length=1, max_length=12)
    seguimiento: SeguimientoRecorrido | None = None
    flujos: list[FlujoRecorrido] | None = (
        None  # spec 039, R4: opcional; sin él la definición es la de siempre
    )

    @model_validator(mode="after")
    def coherente(self):
        ids = [p.id for p in self.pasos]
        if len(set(ids)) != len(ids):
            raise ValueError("Los pasos requieren identificadores distintos")
        if self.inicio not in ids:
            raise ValueError("El paso inicial no existe")
        for paso in self.pasos:
            if len({o.id for o in paso.opciones}) != len(paso.opciones):
                raise ValueError("Las opciones de un paso requieren identificadores distintos")
            for opcion in paso.opciones:
                if opcion.accion.tipo == "IR_A_PASO" and opcion.accion.paso not in ids:
                    raise ValueError("Una opción salta a un paso que no existe")
        if self.flujos:
            validar_flujos(self.flujos, tipo=self.tipo, pasos_ids=set(ids), etapas=get_args(EstadoCanonico))
        return self

    def paso(self, paso_id: str) -> PasoRecorrido | None:
        return next((p for p in self.pasos if p.id == paso_id), None)


class HechosRecorrido(Contrato):
    """`facts` de la publicación `RECORRIDO` del feed (source_id `recorrido:<campana_id>`)."""

    campana_id: UUID
    codigo: str = Field(pattern=r"^[0-9a-hjkmnp-tv-z]{8}$")
    tipo: Literal["GRATUITO", "PAGADO"]
    version: Revision
    huella: str = Field(pattern=r"^[a-f0-9]{64}$")
    definicion: DefinicionRecorrido

    @model_validator(mode="after")
    def tipo_coherente(self):
        if self.tipo != self.definicion.tipo:
            raise ValueError("El tipo del recorrido no coincide con su definición")
        return self


class RecorridoCRM(Contrato):
    """Cambio de paso o estado de la conversación de una persona en una campaña (recorrido.cambio).
    Proyección sin autoridad; el estado duro lo fijan los hechos del CRM.

    Payload del sobre `recorrido.cambio`: un cambio del recorrido de una persona, para la ficha.

    `subject_ref` acredita el último mensaje de la persona (el CRM exige un sujeto acreditado); el
    sobre viaja con `entity_id = recorrido_id` y `entity_version` creciente por recorrido, y su
    `event_id` es el de la fila de `recorrido_evento`.
    """

    subject_ref: SujetoCanal
    recorrido_id: IdNuevo
    campana_id: UUID
    version: Revision
    paso: IdRecorrido
    estado_canonico: EstadoCanonico
    abierto: bool
    motivo_cierre: MotivoCierre | None = None

    @model_validator(mode="after")
    def cierre_coherente(self):
        if self.abierto == (self.motivo_cierre is not None):
            raise ValueError("Un recorrido cerrado lleva motivo y uno abierto no")
        return self


class RecorridoConversacion(Contrato):
    """Un recorrido de la conversación, para depurar desde la consola (`GET /v1/recorridos`)."""

    recorrido_id: IdNuevo
    conversation_id: IdNuevo
    campana_id: UUID
    version: Revision
    paso: IdRecorrido
    estado_canonico: EstadoCanonico
    abierto: bool
    motivo_cierre: MotivoCierre | None = None
    datos: dict[str, JsonValue] = Field(default_factory=dict)
    actualizado_en: FechaUTC


class CalendarioContacto(Contrato):
    """Horario y topes de contacto proactivo de una cuenta (lo lee y escribe F2 en `/v1/calendario`)."""

    account_id: IdNuevo
    zona: str = Field(min_length=1, max_length=64)
    hora_inicio: time
    hora_fin: time
    tope_comercial_dia: int = Field(ge=0, le=100)
    tope_comercial_semana: int = Field(ge=0, le=500)
    tope_transaccional_dia: int = Field(ge=0, le=100)
    revision: Revision
    actualizado_por: str | None = None
    actualizado_en: FechaUTC | None = None

    @model_validator(mode="after")
    def horario(self):
        if self.hora_inicio >= self.hora_fin:
            raise ValueError("La hora de inicio debe ser anterior a la de fin")
        return self


class CambioCalendario(Contrato):
    """Cuerpo de `PUT /v1/calendario`: reemplaza horario y topes si `expected_revision` es la vigente."""

    account_id: IdNuevo
    zona: str = Field(min_length=1, max_length=64)
    hora_inicio: time
    hora_fin: time
    tope_comercial_dia: int = Field(ge=0, le=100)
    tope_comercial_semana: int = Field(ge=0, le=500)
    tope_transaccional_dia: int = Field(ge=0, le=100)
    expected_revision: Revision

    @model_validator(mode="after")
    def horario(self):
        if self.hora_inicio >= self.hora_fin:
            raise ValueError("La hora de inicio debe ser anterior a la de fin")
        return self


class DecisionCalendario(Contrato):
    """Qué decidió el calendario con un envío proactivo y por qué (ficha: «Mensajes que no se enviaron»)."""

    decision_id: IdNuevo
    account_id: IdNuevo
    interlocutor: str = Field(pattern=r"^[0-9]{5,20}$")
    clase: Literal["TRANSACCIONAL", "COMERCIAL"]
    decision: Literal["PERMITIDO", "REPROGRAMADO", "SUPRIMIDO"]
    motivo: str | None = None
    envio_id: UUID | None = None
    recorrido_id: UUID | None = None
    campaign_id: UUID | None = None
    retry_after: FechaUTC | None = None
    en: FechaUTC


# --- Ingreso de redes sociales (portero -> bot, spec 014) ---


def _limpiar_nombre(valor: str | None) -> str | None:
    """El nombre público de una persona, o None. Sin correos, enlaces ni caracteres de control; hasta 80."""
    if not valor:
        return None
    limpio = " ".join("".join(ch if ch.isprintable() else " " for ch in valor).split())
    if not limpio or "@" in limpio or "://" in limpio:
        return None
    return limpio[:80]


IdEventoRed = Annotated[str, Field(pattern=r"^[a-z]+:[A-Za-z0-9_.\-]{1,64}:[A-Za-z0-9_.:=\-]{1,200}$")]


class PersonaRed(Contrato):
    """Quién escribió: el id del proveedor, su usuario público y, si Meta lo dio, su nombre público.

    Nunca un correo ni otro dato de contacto: el nombre se limpia antes de salir del portero."""

    id_externo: str = Field(pattern=r"^[A-Za-z0-9_.:\-]{1,128}$")
    usuario: Annotated[str, Field(max_length=64)] | None = None
    nombre: Annotated[str, Field(max_length=200), AfterValidator(_limpiar_nombre)] | None = None


class EventoRedBase(Contrato):
    evento_id: IdEventoRed
    red: RedSocial
    cuenta_externa: str = Field(pattern=r"^[A-Za-z0-9_.\-]{1,64}$")
    ocurrio_en: FechaUTC
    persona: PersonaRed
    crudo_hash: str = Field(pattern=r"^[a-f0-9]{64}$")


class AdjuntoRed(Contrato):
    tipo: Annotated[str, Field(max_length=32)]
    url: Annotated[str, Field(max_length=2048)] | None = None


class PreguntaRed(Contrato):
    pregunta: Annotated[str, Field(min_length=1, max_length=200)]
    respuesta: Annotated[str, Field(min_length=1, max_length=600)]


class PropositoRed(Contrato):
    """La guía de una cuenta GENERICO (spec 016): lo único que el bot puede responder en esa cuenta."""

    tipo: Literal["GENERICO"]
    guia: Annotated[str, Field(max_length=1000)] = ""
    preguntas: Annotated[list[PreguntaRed], Field(max_length=20)] = []


class MensajeRed(EventoRedBase):
    tipo: Literal["MENSAJE"]
    mensaje_id: Texto
    texto: Annotated[str, Field(max_length=4096)] | None = None
    adjuntos: Annotated[list[AdjuntoRed], Field(max_length=10)] = []
    respuesta_a_historia: Annotated[str, Field(max_length=256)] | None = None
    mencion_historia: Annotated[str, Field(max_length=256)] | None = None
    ref: Annotated[str, Field(max_length=256)] | None = None
    # Una regla de DM pidió pasar la conversación a una persona (acción DERIVAR_HUMANO del portero).
    derivar_humano: bool = False
    # Spec 016: la campaña de la cuenta (propósito EVENTO) o de la regla que abrió la conversación. El bot la
    # registra como si la persona hubiera escrito `(c:código)` y limita a ella lo que ofrece.
    campana_codigo: Annotated[str, Field(max_length=64)] | None = None
    # Spec 016, parte 2: la cuenta responde solo con su guía y sus preguntas frecuentes.
    proposito: PropositoRed | None = None


class BotonRed(EventoRedBase):
    tipo: Literal["BOTON"]
    payload: Annotated[str, Field(min_length=1, max_length=256)]
    mid: Annotated[str, Field(max_length=256)] | None = None
    campana_codigo: Annotated[str, Field(max_length=64)] | None = None  # spec 016, como en MensajeRed


class BotonDisparo(Contrato):
    titulo: Annotated[str, Field(min_length=1, max_length=20)]
    payload: Annotated[str, Field(min_length=1, max_length=256)] | None = None
    url: Annotated[str, Field(max_length=2048)] | None = None


class ContenidoInicialRed(Contrato):
    texto: Texto
    botones: Annotated[list[BotonDisparo], Field(max_length=3)] = []


class DisparoRed(EventoRedBase):
    """El portero decidió abrir conversación: tras un comentario (respuesta privada, 7 días) o tras un DM,
    una mención o una respuesta a historia que una regla atiende (mensaje directo, 24 h). Desde aquí el bot
    es el único emisor."""

    tipo: Literal["DISPARO"]
    comentario_id: Annotated[str, Field(min_length=1, max_length=256)] | None = None
    publicacion: Annotated[str, Field(max_length=256)] | None = None
    regla_id: IdNuevo
    campana_codigo: Annotated[str, Field(max_length=64)] | None = None
    etiqueta: Annotated[str, Field(max_length=64)] | None = None
    contenido_inicial: ContenidoInicialRed
    ventana: Literal["PRIVADA_7D", "MENSAJERIA_24H"]
    # Solo sin comentario: lo que la persona escribió, para que quede en el historial de la conversación.
    texto_origen: Annotated[str, Field(max_length=1000)] | None = None

    @model_validator(mode="after")
    def _ventana_coherente(self):
        if (self.ventana == "PRIVADA_7D") != (self.comentario_id is not None):
            raise ValueError("La respuesta privada exige el comentario; el mensaje directo no lo lleva")
        return self


class LeidoRed(EventoRedBase):
    tipo: Literal["LEIDO"]
    marca: Annotated[str, Field(max_length=64)] | None = None


EventoRed = Annotated[MensajeRed | BotonRed | DisparoRed | LeidoRed, Field(discriminator="tipo")]


class MensajeHistorial(Contrato):
    """Un mensaje que Meta devolvió al leer el historial (Conversations API); solo para la Bandeja."""

    mensaje_id: str = Field(pattern=r"^[A-Za-z0-9_.:=\-]{1,200}$")
    de: Literal["PERSONA", "CUENTA"]  # CUENTA = la Página o la cuenta profesional
    texto: Annotated[str, Field(max_length=4096)] | None = None
    ocurrio_en: FechaUTC


class ConversacionHistorial(Contrato):
    persona: PersonaRed
    mensajes: Annotated[list[MensajeHistorial], Field(min_length=1, max_length=50)]


class HistorialRed(Contrato):
    """Historia de una cuenta conectada, traída de Meta por el portero. NO es un evento nuevo: no dispara
    reglas, ni turnos del bot, ni envíos; se guarda marcada como importada con su fecha original."""

    red: RedSocial
    cuenta_externa: str = Field(pattern=r"^[A-Za-z0-9_.\-]{1,64}$")
    conversaciones: Annotated[list[ConversacionHistorial], Field(max_length=50)]


class ResultadoHistorial(Contrato):
    conversaciones: Conteo
    mensajes_nuevos: Conteo
    mensajes_repetidos: Conteo
    omitidas_con_trafico: Conteo
    descartados: Conteo


class AcuseRemoto(Contrato):
    """Resultado de un envío que el bot delegó al portero (`POST /v1/acuses`)."""

    envio_id: IdNuevo
    estado: Literal["ENTREGADO", "RECHAZADO", "INCIERTO"]
    id_externo: Annotated[str, Field(min_length=1, max_length=256)] | None = None
    motivo: Annotated[str, Field(min_length=1, max_length=128)] | None = None


class ResultadoAcuse(Contrato):
    envio_id: IdNuevo
    execution: Literal["PENDIENTE", "DESPACHANDO", "ACEPTADO", "RECHAZADO", "INCIERTO"]
    revision: Revision
