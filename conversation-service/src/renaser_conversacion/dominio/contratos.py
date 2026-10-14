"""Tipos compartidos del contrato v1; no conceden autoridad de negocio por sí mismos."""

import base64
import binascii
import hashlib
from datetime import UTC
from typing import Annotated, Any, Literal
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
    model_serializer,
    model_validator,
)

from renaser_conversacion.dominio.modelos import digest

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


class ContenidoPlantilla(SinOpcionalesVacios):
    type: Literal["template"]
    name: str = Field(pattern=r"^[a-z0-9_]{1,512}$")
    language: str = Field(pattern=r"^[a-z]{2,3}(?:_[A-Z]{2})?$")
    variables: dict[str, str] = Field(default_factory=dict, max_length=30)
    # Solo plantillas aprobadas con cabecera de imagen (entrada_evento con su QR).
    header_image: CabeceraImagen | CabeceraPrivada | None = None


class ContenidoImagen(Contrato):
    type: Literal["image"]
    private_media_id: IdNuevo
    caption: str = Field(default="", max_length=1024)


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
    ContenidoTexto | ContenidoPlantilla | ContenidoImagen | ContenidoUbicacion | ContenidoInteractivo,
    Field(discriminator="type"),
]


class SolicitudEnvio(Contrato):
    request_id: IdNuevo
    account_id: IdNuevo
    origin: Literal["RESPUESTA", "MANUAL", "AGENDA", "INSCRIPCION", "CAMPANA"]
    subject_ref: SujetoCanal
    content: Contenido
    authorization_ref: AutorizacionRef
    valid_until: FechaUTC
    correlation_id: IdNuevo
    conversation_id: IdNuevo
    expected_revision: Annotated[int, Field(ge=0, strict=True)]

    @model_validator(mode="after")
    def sujeto_coherente(self):
        if (
            self.account_id != self.subject_ref.account_id
            or self.conversation_id != self.subject_ref.conversation_id
        ):
            raise ValueError("Cuenta/conversación no coincide con el sujeto acreditado")
        return self


class ResultadoEnvio(Contrato):
    envio_id: IdNuevo
    execution: Literal["PENDIENTE", "DESPACHANDO", "ACEPTADO", "RECHAZADO", "INCIERTO"]
    delivery: Literal["sent", "delivered", "read", "failed"] | None = None
    provider_id: str | None = None
    reason: str | None = None
    revision: Revision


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

    subject_ref: SujetoCanal
    atribucion_id: IdNuevo
    codigo: str = Field(pattern=r"^[0-9a-hjkmnp-tv-z]{8}$")
    canal: Literal["WHATSAPP"]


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


Operacion = Annotated[
    Inscribir | ConfirmarParticipacion | CancelarParticipacion | ElegirDias | ReenviarQR,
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
            isinstance(self.operation, Inscribir)
            and self.operation.consentimiento.message_id != self.subject_ref.message_id
        ):
            raise ValueError("Consentimiento no corresponde al mensaje acreditado")
        return self


class ResultadoOperacion(Contrato):
    operation_id: IdNuevo
    request_hash: str = Field(pattern=r"^[a-f0-9]{64}$")
    estado: Literal["PENDIENTE", "APLICADA", "RECHAZADA", "CONFLICTO", "EXPIRADA"]
    reason: str | None = None
    crm_ids: dict[str, UUID] = Field(default_factory=dict)
    business_version: Revision | None = None
    as_of: FechaUTC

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


class Conocimiento(Contrato):
    type: Literal["FAQ", "EVENTO", "CAMPANA"]
    palabras: list[str] = Field(max_length=100)
    respuesta: Texto
    facts: dict[str, Any] = Field(default_factory=dict)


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
        if self.content.type != "FAQ" and not self.retired and self.valid_until is None:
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


class EstadoAtencion(Contrato):
    conversation_id: IdNuevo
    state: Literal["AUTOMATICA", "PENDIENTE_HUMANO", "TOMADA", "CERRADA"]
    revision: Annotated[int, Field(ge=0, strict=True)]
    operador_id: IdNuevo | None = None
    subject_ref: SujetoCanal | None = None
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


class AsistenciaCRM(Contrato):
    registro_id: UUID
    dia_id: UUID
    presente: bool
    verified_at: FechaUTC | None = None
    as_of: FechaUTC


class ResumenConversacion(Contrato):
    conversation_id: IdNuevo
    account_id: IdNuevo
    state: Literal["AUTOMATICA", "PENDIENTE_HUMANO", "TOMADA", "CERRADA"]
    revision: Annotated[int, Field(ge=0, strict=True)]
    pending: bool
    window_until: FechaUTC | None = None
    interlocutor: str = Field(pattern=r"^[0-9]{5,20}$")
    operador_id: IdNuevo | None = None
    last_activity: FechaUTC | None = None


class MensajeListado(Contrato):
    message_id: IdNuevo
    sequence: Revision
    direction: Literal["ENTRANTE", "SALIENTE"]
    content: dict[str, Any]
    occurred_at: FechaUTC
    source: Texto
    execution: str | None = None
    delivery: str | None = None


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
