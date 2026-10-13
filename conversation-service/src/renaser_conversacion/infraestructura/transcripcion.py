"""Puerto de transcripción (STT) y adaptadores.

Decisión (research.md R8): el puerto es independiente del proveedor. El adaptador real candidato
es una API compatible con OpenAI `/audio/transcriptions` (SDK `openai`, ya presente por
`pydantic-ai-slim[openai]`), con modelo, origen y tarifa configurables, idioma fijo `es` y
`verbose_json` para obtener la confianza por segmento. DeepSeek, el proveedor de texto
documentado, no ofrece STT. El adaptador real está APAGADO por defecto: exige
`CONVERSATION_STT_MODE=openai`, credencial, modelo, tarifa y presupuesto vigente. No se ha ejecutado
contra un proveedor ni se ha evaluado en español; queda pendiente fijarlo tras esa prueba.
"""

import hashlib
import math
from typing import Literal, Protocol

from pydantic import BaseModel, Field

from renaser_conversacion.dominio.modelos import ErrorDominio
from renaser_conversacion.settings import Settings

Formato = Literal["ogg_opus", "mp3", "wav"]
NOMBRES_ARCHIVO = {"ogg_opus": "nota.ogg", "mp3": "nota.mp3", "wav": "nota.wav"}


class Transcripcion(BaseModel):
    texto: str = Field(max_length=8192)
    # None significa que el proveedor no informó confianza: se trata como incierta.
    confianza: float | None = Field(default=None, ge=0, le=1)
    idioma: str | None = None


class MotorTranscripcion(Protocol):
    nombre: str
    requiere_presupuesto: bool

    async def transcribir(self, audio: bytes, formato: Formato, idioma: str = "es") -> Transcripcion: ...


class TranscriptorFake:
    """Doble determinista: no llama a ningún proveedor ni acredita calidad de transcripción."""

    nombre = "fake-stt-v1"
    requiere_presupuesto = False

    def __init__(
        self,
        resultados: dict[str, tuple[str, float | None]] | None = None,
        por_defecto: tuple[str, float | None] = ("", 0.0),
        fallo: BaseException | None = None,
        durante=None,
    ):
        self.resultados = resultados or {}
        self.por_defecto = por_defecto
        self.fallo = fallo
        self.durante = durante
        self.llamadas: list[str] = []

    @staticmethod
    def huella(audio: bytes) -> str:
        return hashlib.sha256(audio).hexdigest()

    async def transcribir(self, audio: bytes, formato: Formato, idioma: str = "es") -> Transcripcion:
        huella = self.huella(audio)
        self.llamadas.append(huella)
        if self.durante:
            await self.durante()
        if self.fallo:
            raise self.fallo
        texto, confianza = self.resultados.get(huella, self.por_defecto)
        return Transcripcion(texto=texto, confianza=confianza, idioma=idioma)


class TranscriptorOpenAI:
    """Adaptador real candidato; nunca se construye sin configuración explícita."""

    requiere_presupuesto = True

    def __init__(self, settings: Settings, cliente=None):
        if (
            settings.stt_mode != "openai"
            or not settings.stt_api_key.get_secret_value()
            or not settings.stt_model
            or settings.stt_precio_minuto is None
        ):
            raise ErrorDominio("stt_no_configurado", "Transcripción real no configurada", 503)
        self.modelo = settings.stt_model
        self.nombre = f"openai-compatible:{settings.stt_model}"
        if cliente is None:
            from openai import AsyncOpenAI

            cliente = AsyncOpenAI(
                api_key=settings.stt_api_key.get_secret_value(),
                base_url=settings.stt_base_url or None,
                timeout=settings.stt_timeout_s,
                max_retries=0,
            )
        self.cliente = cliente

    async def transcribir(self, audio: bytes, formato: Formato, idioma: str = "es") -> Transcripcion:
        respuesta = await self.cliente.audio.transcriptions.create(
            model=self.modelo,
            file=(NOMBRES_ARCHIVO[formato], audio),
            language=idioma,
            response_format="verbose_json",
            temperature=0,
        )
        return Transcripcion(
            texto=(getattr(respuesta, "text", "") or "").strip()[:8192],
            confianza=confianza_segmentos(getattr(respuesta, "segments", None)),
            idioma=getattr(respuesta, "language", None) or idioma,
        )


def confianza_segmentos(segmentos) -> float | None:
    """exp(avg_logprob) ponderado por duración y penalizado por probabilidad de silencio."""
    total, acumulado = 0.0, 0.0
    for s in segmentos or []:
        leer = s.get if isinstance(s, dict) else lambda k, s=s: getattr(s, k, None)
        logprob, inicio, fin = leer("avg_logprob"), leer("start"), leer("end")
        if logprob is None or inicio is None or fin is None:
            return None
        peso = max(float(fin) - float(inicio), 0.01)
        sin_voz = float(leer("no_speech_prob") or 0)
        acumulado += peso * math.exp(min(float(logprob), 0.0)) * (1 - sin_voz)
        total += peso
    return round(acumulado / total, 4) if total else None


def transcriptor_configurado(settings: Settings) -> MotorTranscripcion | None:
    if settings.stt_mode == "fake":
        return TranscriptorFake()
    if settings.stt_mode == "openai":
        return TranscriptorOpenAI(settings)
    return None
