"""Contrato con EX v1 (`contracts/integracion-ex-v1.md`), el mismo de la spec de EX.

Lo que EX manda al bot (`/v1/ex/…`) se valida estricto: un campo de más es `400 validacion`. Lo que
EX responde al bot se lee tolerante a campos nuevos, pero con los límites del contrato: si los
incumple es `ex_protocolo_invalido`.
"""

from datetime import UTC
from typing import Annotated, Literal

from pydantic import AfterValidator, AwareDatetime, BaseModel, ConfigDict, Field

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
TipoAviso = Literal["PRUEBA_DISPONIBLE", "POSTULACION_AVANZA"]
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


# El bot llama a EX.
class PeticionVinculo(Contrato):
    telefono: Telefono
    wamid: str = Field(min_length=1, max_length=256)
    # Vacío si el primer mensaje fue un adjunto o un Flow.
    texto: str = Field(max_length=4096)
    recibidoEn: FechaZona


class PeticionTelefono(Contrato):
    telefono: Telefono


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
