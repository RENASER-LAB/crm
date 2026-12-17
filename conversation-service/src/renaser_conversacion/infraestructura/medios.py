"""Medios entrantes: descarga por media_id, validación, almacenamiento privado y transcripción.

- Solo se descarga mediante el puerto del canal y por `media_id`; nunca se sigue una URL del
  mensaje. El adaptador Meta solo acepta el origen de medios de Meta por HTTPS y sin redirecciones.
- Audio admitido: OGG/Opus, MP3 y WAV, <=60 s y <=10 MiB. Formato y duración se miden en los
  bytes; el MIME declarado no basta.
- Imagen, documento, sticker y video se reconocen y derivan sin descargarse (sin OCR).
- El medio usa lease/fencing propio. Una toma humana durante la transcripción gana: la
  transcripción se conserva para el operador, pero el turno automático exige atención AUTOMATICA.
"""

import asyncio
import base64
import hashlib
import logging
import os
import re
from collections.abc import AsyncIterator, Awaitable, Callable
from dataclasses import dataclass
from decimal import Decimal
from pathlib import Path
from typing import Protocol
from uuid import uuid4

import httpx

from renaser_conversacion.agentes.validadores import RESPALDO
from renaser_conversacion.dominio.modelos import ErrorDominio, Propuesta
from renaser_conversacion.dominio.presupuesto import Consumo, costo_audio, vigencia_reserva
from renaser_conversacion.dominio.variantes import redactar
from renaser_conversacion.infraestructura.cifrado import ErrorCifrado, token_propio
from renaser_conversacion.infraestructura.postgres import bloquear_sujeto

logger = logging.getLogger("renaser.medios")

MAX_BYTES = 10 * 1024 * 1024
MAX_SEGUNDOS = 60
TIPOS_MEDIO = frozenset({"audio", "image", "document", "sticker", "video"})
MEDIA_ID = re.compile(r"^[A-Za-z0-9_-]{1,128}$")
CLAVE = re.compile(r"^[a-f0-9]{32}$")
HOSTS_MEDIOS_META = frozenset({"lookaside.fbsbx.com"})
MIME_FORMATO = {
    "audio/ogg": "ogg_opus",
    "audio/opus": "ogg_opus",
    "audio/mpeg": "mp3",
    "audio/mp3": "mp3",
    "audio/wav": "wav",
    "audio/wave": "wav",
    "audio/x-wav": "wav",
    "audio/vnd.wave": "wav",
}

ADJUNTO_DERIVADO = (
    "Recibí tu archivo, pero por ahora no puedo leer imágenes, documentos, stickers ni videos. "
    "Puedes escribirme tu consulta; también la dejo pendiente para que una persona del equipo la revise."
)
AUDIO_NO_PROCESABLE = (
    "Recibí tu nota de voz, pero no pude procesarla{detalle}. Puedes escribirme tu consulta; "
    "también la dejo pendiente para que una persona del equipo la revise."
)
# Spec 044 (A-02): con la transcripción apagada, el audio de un pedido de resumen se pide por escrito.
AUDIO_POR_ESCRITO = (
    "Gracias por tu audio 🙏. Por ahora no puedo escucharlo; ¿me lo cuentas por escrito, por favor?",
    "Te agradezco el audio. Por ahora cuéntamelo por escrito, así no se me pasa nada. 🙏",
)
AUDIO_INCIERTO = "No entendí bien tu nota de voz. ¿Puedes repetirla más despacio o escribirme el dato?"
BAJA_POR_AUDIO = (
    "Si deseas dejar de recibir mensajes, escribe BAJA como texto. Así queda registrado sin errores."
)
DETALLES = {
    "audio_excede_60_s": " porque dura más de 60 segundos",
    "audio_excede_10_mib": " porque supera 10 MiB",
    "formato_no_soportado": " porque su formato no es compatible",
    "formato_inconsistente": " porque su formato no es compatible",
    "audio_corrupto": " porque el archivo está dañado",
}
PIDE_BAJA = re.compile(
    r"\b(?:baja|desuscrib\w*|no\s+(?:me\s+)?(?:env[ií]en|manden|escriban)\w*)\b", re.IGNORECASE
)


class AudioNoSoportado(Exception):
    def __init__(self, motivo: str):
        self.motivo = motivo
        super().__init__(motivo)


class MedioNoDisponible(Exception):
    def __init__(self, motivo: str = "medio_no_disponible"):
        self.motivo = motivo
        super().__init__(motivo)


class MedioExcedido(Exception):
    pass


class _Reintentable(Exception):
    def __init__(self, motivo: str):
        self.motivo = motivo
        super().__init__(motivo)


@dataclass(frozen=True)
class InfoAudio:
    formato: str
    duracion: float


@dataclass(frozen=True)
class MedioDescargado:
    datos: bytes
    mime: str | None = None


@dataclass
class MedioEnVivo:
    """Un archivo que se pasa a medida que llega, sin tenerlo entero en memoria (los videos, spec 052): el bot
    tiene poca memoria y un video de WhatsApp puede pesar cientos de MB. `cerrar` suelta la conexión si no se
    llega a leer."""

    partes: AsyncIterator[bytes]
    mime: str | None
    largo: int | None
    cerrar: Callable[[], Awaitable[None]]


async def abrir_en_vivo(http: httpx.AsyncClient, url, cabeceras: dict, max_bytes: int) -> MedioEnVivo:
    """Pide el archivo y devuelve sus partes según llegan. Lo que pase de `max_bytes` no se entrega."""
    respuesta = await http.send(
        http.build_request("GET", url, headers=cabeceras), stream=True, follow_redirects=False
    )
    try:
        if respuesta.status_code != 200:
            raise MedioNoDisponible()
        largo = int(respuesta.headers.get("content-length") or 0) or None
        if largo and largo > max_bytes:
            raise MedioExcedido()
    except BaseException:
        await respuesta.aclose()
        raise

    async def partes():
        total = 0
        try:
            async for parte in respuesta.aiter_bytes():
                total += len(parte)
                if total > max_bytes:
                    return
                yield parte
        finally:
            await respuesta.aclose()

    return MedioEnVivo(partes(), respuesta.headers.get("content-type"), largo, respuesta.aclose)


def en_vivo_desde(medio: MedioDescargado) -> MedioEnVivo:
    """Un archivo que ya está en memoria, como si llegara: para los canales de ensayo."""

    async def partes():
        yield medio.datos

    async def cerrar():
        return None

    return MedioEnVivo(partes(), medio.mime, len(medio.datos), cerrar)


# --- Inspección de audio -------------------------------------------------------------------


def _ogg_opus(d: bytes) -> float:
    pos, cabecera, serial, granulo = 0, None, None, None
    while pos < len(d):
        if d[pos : pos + 4] != b"OggS" or pos + 27 > len(d):
            raise AudioNoSoportado("audio_corrupto")
        segmentos = d[pos + 26]
        tabla = d[pos + 27 : pos + 27 + segmentos]
        inicio = pos + 27 + segmentos
        fin = inicio + sum(tabla)
        if len(tabla) < segmentos or fin > len(d):
            raise AudioNoSoportado("audio_corrupto")
        pagina_granulo = int.from_bytes(d[pos + 6 : pos + 14], "little", signed=True)
        pagina_serial = int.from_bytes(d[pos + 14 : pos + 18], "little")
        if cabecera is None:
            cabecera, serial = d[inicio:fin], pagina_serial
            if not cabecera.startswith(b"OpusHead") or len(cabecera) < 19:
                raise AudioNoSoportado("formato_no_soportado")
        elif pagina_serial != serial:
            raise AudioNoSoportado("formato_no_soportado")
        if pagina_granulo >= 0:
            granulo = pagina_granulo
        pos = fin
    pre_skip = int.from_bytes(cabecera[10:12], "little") if cabecera else 0
    if granulo is None or granulo <= pre_skip:
        raise AudioNoSoportado("audio_corrupto")
    return (granulo - pre_skip) / 48000


def _wav(d: bytes) -> float:
    pos, byte_rate, datos = 12, None, None
    while pos + 8 <= len(d):
        chunk, largo = d[pos : pos + 4], int.from_bytes(d[pos + 4 : pos + 8], "little")
        cuerpo = pos + 8
        if chunk == b"fmt ":
            if largo < 16 or cuerpo + 16 > len(d):
                raise AudioNoSoportado("audio_corrupto")
            byte_rate = int.from_bytes(d[cuerpo + 8 : cuerpo + 12], "little")
        elif chunk == b"data":
            datos = min(largo, len(d) - cuerpo)
            break
        pos = cuerpo + largo + (largo & 1)
    if not byte_rate or datos is None:
        raise AudioNoSoportado("audio_corrupto")
    return datos / byte_rate


BITRATES = {
    3: [0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320],
    2: [0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160],
}
FRECUENCIAS = {3: [44100, 48000, 32000], 2: [22050, 24000, 16000], 0: [11025, 12000, 8000]}


def _mp3(d: bytes) -> float:
    pos = 0
    if d[:3] == b"ID3" and len(d) >= 10:
        tamano = 0
        for b in d[6:10]:
            tamano = (tamano << 7) | (b & 0x7F)
        pos = 10 + tamano + (10 if d[5] & 0x10 else 0)
    tramas, duracion = 0, 0.0
    while pos < len(d):
        h = d[pos : pos + 4]
        if h[:3] == b"TAG" and len(d) - pos == 128:
            break
        if len(h) < 4 or h[0] != 0xFF or (h[1] & 0xE0) != 0xE0:
            raise AudioNoSoportado("audio_corrupto" if tramas else "formato_no_soportado")
        version, capa = (h[1] >> 3) & 3, (h[1] >> 1) & 3
        indice_bitrate, indice_frecuencia, relleno = h[2] >> 4, (h[2] >> 2) & 3, (h[2] >> 1) & 1
        if version == 1 or capa != 1 or indice_bitrate in (0, 15) or indice_frecuencia == 3:
            raise AudioNoSoportado("audio_corrupto" if tramas else "formato_no_soportado")
        bitrate = BITRATES[3 if version == 3 else 2][indice_bitrate] * 1000
        frecuencia = FRECUENCIAS[version][indice_frecuencia]
        largo = (144 if version == 3 else 72) * bitrate // frecuencia + relleno
        if pos + largo > len(d):
            raise AudioNoSoportado("audio_corrupto")
        duracion += (1152 if version == 3 else 576) / frecuencia
        tramas += 1
        pos += largo
    if not tramas:
        raise AudioNoSoportado("formato_no_soportado")
    return duracion


def inspeccionar_audio(datos: bytes) -> InfoAudio:
    """Mide formato y duración sobre el archivo completo; un resto no reconocido se rechaza."""
    if datos[:4] == b"OggS":
        return InfoAudio("ogg_opus", _ogg_opus(datos))
    if datos[:4] == b"RIFF" and datos[8:12] == b"WAVE":
        return InfoAudio("wav", _wav(datos))
    if datos[:3] == b"ID3" or (len(datos) > 1 and datos[0] == 0xFF and datos[1] & 0xE0 == 0xE0):
        return InfoAudio("mp3", _mp3(datos))
    raise AudioNoSoportado("formato_no_soportado")


def formato_declarado(mime: str | None) -> str | None:
    if not mime:
        return None
    base = mime.split(";", 1)[0].strip().lower()
    if base not in MIME_FORMATO:
        raise AudioNoSoportado("formato_no_soportado")
    if base == "audio/ogg" and "codecs" in mime.lower() and "opus" not in mime.lower():
        raise AudioNoSoportado("formato_no_soportado")
    return MIME_FORMATO[base]


# --- Puerto del canal ----------------------------------------------------------------------


def validar_media_id(media_id: str):
    if not isinstance(media_id, str) or not MEDIA_ID.fullmatch(media_id):
        raise MedioNoDisponible("media_id_invalido")


class CanalMedios(Protocol):
    async def descargar(
        self, cuenta_externa: str, media_id: str, max_bytes: int, token: str | None = None
    ) -> MedioDescargado: ...


# PNG de 1×1 píxel: lo que ve la consola en las pruebas de pantalla (spec 048) sin tocar Meta.
_PNG_1X1 = base64.b64decode(
    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR4nGP4z8DwHwAFAAH/q842iQAAAABJRU5ErkJggg=="
)

# Con `channel_mode=fake` el bot sirve estos archivos de ensayo; cualquier otro `media_id` es «no disponible».
MEDIOS_DE_ENSAYO: dict[str, "MedioDescargado"] = {}


class CanalMediosFake:
    """Medios de ensayo en memoria; no contacta a Meta."""

    def __init__(self, medios: dict[str, MedioDescargado] | None = None, fallos: dict | None = None):
        self.medios = medios or {}
        self.fallos = fallos or {}
        self.llamadas: list[tuple[str, str]] = []

    async def descargar(
        self, cuenta_externa: str, media_id: str, max_bytes: int, token: str | None = None
    ) -> MedioDescargado:
        validar_media_id(media_id)
        self.llamadas.append((cuenta_externa, media_id))
        if media_id in self.fallos:
            raise self.fallos[media_id]
        if media_id not in self.medios:
            raise MedioNoDisponible()
        medio = self.medios[media_id]
        if len(medio.datos) > max_bytes:
            raise MedioExcedido()
        return medio

    async def abrir(
        self, cuenta_externa: str, media_id: str, max_bytes: int, token: str | None = None
    ) -> MedioEnVivo:
        return en_vivo_desde(await self.descargar(cuenta_externa, media_id, max_bytes, token))

    async def abrir_enlace(self, enlace: str, max_bytes: int) -> MedioEnVivo:
        return en_vivo_desde(await self.descargar_enlace(enlace, max_bytes))

    async def descargar_enlace(self, enlace: str, max_bytes: int) -> MedioDescargado:
        """Como `MediosYCloud.descargar_enlace`: el enlace es la clave de los medios de ensayo (spec 051)."""
        self.llamadas.append(("ycloud", enlace))
        if enlace not in self.medios:
            raise MedioNoDisponible()
        medio = self.medios[enlace]
        if len(medio.datos) > max_bytes:
            raise MedioExcedido()
        return medio


class CanalMediosMeta:
    """Adaptador real de descarga; desactivado hasta configurar el canal Meta (T047).

    Resuelve el media_id en Graph API y descarga solo desde el origen de medios de Meta,
    por HTTPS, sin redirecciones y con tope de bytes durante el streaming.
    """

    def __init__(self, token: str, version: str, http: httpx.AsyncClient):
        if not token or not re.fullmatch(r"v\d{1,3}\.\d", version or ""):
            raise ErrorDominio("canal_no_configurado", "Descarga de medios Meta no configurada", 503)
        self.token, self.version, self.http = token, version, http

    async def _resolver(self, cuenta_externa: str, media_id: str, max_bytes: int, token: str | None):
        """La URL de descarga que da Meta para el `media_id`, ya revisada, y lo que dice del archivo."""
        validar_media_id(media_id)
        # El token propio del número (spec 025); sin él, el global del bot.
        auth = {"Authorization": f"Bearer {token or self.token}"}
        respuesta = await self.http.get(
            f"https://graph.facebook.com/{self.version}/{media_id}",
            params={"phone_number_id": cuenta_externa},
            headers=auth,
            follow_redirects=False,
        )
        if respuesta.status_code in (400, 404):
            raise MedioNoDisponible()
        respuesta.raise_for_status()
        datos = respuesta.json()
        try:
            url = httpx.URL(datos["url"])
            declarado = int(datos.get("file_size") or 0)
        except (KeyError, TypeError, ValueError, httpx.InvalidURL):
            raise MedioNoDisponible("respuesta_canal_invalida") from None
        if url.scheme != "https" or url.host not in HOSTS_MEDIOS_META or url.port not in (None, 443):
            raise MedioNoDisponible("origen_no_permitido")
        if declarado > max_bytes:
            raise MedioExcedido()
        return url, auth, datos

    async def abrir(
        self, cuenta_externa: str, media_id: str, max_bytes: int, token: str | None = None
    ) -> MedioEnVivo:
        url, auth, datos = await self._resolver(cuenta_externa, media_id, max_bytes, token)
        medio = await abrir_en_vivo(self.http, url, auth, max_bytes)
        medio.mime = datos.get("mime_type") or medio.mime
        return medio

    async def descargar(
        self, cuenta_externa: str, media_id: str, max_bytes: int, token: str | None = None
    ) -> MedioDescargado:
        url, auth, datos = await self._resolver(cuenta_externa, media_id, max_bytes, token)
        partes, total = [], 0
        async with self.http.stream("GET", url, headers=auth, follow_redirects=False) as r:
            if r.status_code != 200:
                raise MedioNoDisponible()
            async for parte in r.aiter_bytes():
                total += len(parte)
                if total > max_bytes:
                    raise MedioExcedido()
                partes.append(parte)
        return MedioDescargado(b"".join(partes), datos.get("mime_type"))


# --- Almacenamiento privado ----------------------------------------------------------------


class AlmacenMediosPrivado:
    """Archivos 0600 en un directorio 0700; la clave la genera el servicio, nunca el remitente."""

    def __init__(self, directorio: str | os.PathLike):
        self.raiz = Path(directorio)
        self.raiz.mkdir(mode=0o700, parents=True, exist_ok=True)
        os.chmod(self.raiz, 0o700)

    def _ruta(self, clave: str) -> Path:
        if not CLAVE.fullmatch(clave or ""):
            raise ValueError("Clave privada inválida")
        return self.raiz / clave

    def guardar(self, datos: bytes) -> str:
        clave = uuid4().hex
        fd = os.open(self._ruta(clave), os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
        with os.fdopen(fd, "wb") as archivo:
            archivo.write(datos)
            archivo.flush()
            os.fsync(archivo.fileno())
        return clave

    def leer(self, clave: str) -> bytes:
        return self._ruta(clave).read_bytes()

    def eliminar(self, clave: str):
        self._ruta(clave).unlink(missing_ok=True)


# --- Turno: enriquecimiento y respuesta por medios -----------------------------------------


def enriquecer_mensajes(conn, mensajes: list[dict]) -> list[dict]:
    """Agrega el estado del medio y sustituye el texto vacío por la transcripción aceptada."""
    ids = [m["id"] for m in mensajes if m.get("direccion") == "ENTRANTE" and m["tipo"] in TIPOS_MEDIO]
    if not ids:
        return mensajes
    medios = {
        r["mensaje_id"]: r
        for r in conn.execute(
            "SELECT mensaje_id,tipo,estado,motivo,transcripcion FROM medio WHERE mensaje_id=ANY(%s)",
            (ids,),
        ).fetchall()
    }
    for m in mensajes:
        md = medios.get(m["id"])
        if not md:
            continue
        m["medio"] = {"tipo": md["tipo"], "estado": md["estado"], "motivo": md["motivo"]}
        if md["estado"] == "TRANSCRITO" and md["transcripcion"]:
            m["texto"], m["tipo"], m["origen_texto"] = md["transcripcion"], "text", "transcripcion"
    return mensajes


def propuesta_por_medios(
    entradas: list[dict], pedido_resumen: bool = False, semilla: str = ""
) -> Propuesta | None:
    """`pedido_resumen`: la persona contesta un pedido de resumen abierto (spec 044); sin transcripción real
    su audio no se deriva: se le pide por escrito y el pedido sigue abierto."""
    medios = [e["medio"] for e in entradas if e.get("medio")]
    derivados = [m for m in medios if m["estado"] in ("DERIVADO", "RECHAZADO")]
    if derivados:
        m = derivados[-1]
        if pedido_resumen and m["tipo"] == "audio" and m["motivo"] == "transcripcion_no_disponible":
            texto = redactar(list(AUDIO_POR_ESCRITO), semilla) if semilla else AUDIO_POR_ESCRITO[0]
            return Propuesta(respuesta=texto, motivo="resumen:audio_por_escrito")
        texto = (
            ADJUNTO_DERIVADO
            if m["tipo"] != "audio"
            else AUDIO_NO_PROCESABLE.format(detalle=DETALLES.get(m["motivo"], ""))
        )
        return Propuesta(respuesta=texto, derivar=True, motivo=f"medio:{m['motivo'] or 'derivado'}")
    aclarar = [m for m in medios if m["estado"] == "ACLARACION"]
    if aclarar:
        motivo = aclarar[-1]["motivo"] or "transcripcion_incierta"
        texto = BAJA_POR_AUDIO if motivo == "baja_requiere_texto" else AUDIO_INCIERTO
        return Propuesta(respuesta=texto, motivo=f"medio:{motivo}")
    if any(m["estado"] in ("PENDIENTE", "PROCESANDO") for m in medios):
        # La cola no debería entregar este turno; si ocurre, no se actúa sobre audio sin procesar.
        return Propuesta(respuesta=RESPALDO, derivar=True, motivo="medio:pendiente")
    return None


# --- Worker ---------------------------------------------------------------------------------


class ProcesadorMedios:
    def __init__(self, almacen, canal, transcriptor, privado, presupuestos=None, max_intentos: int = 3):
        self.almacen = almacen
        self.settings = almacen.settings
        self.canal, self.transcriptor, self.privado = canal, transcriptor, privado
        self.presupuestos = presupuestos
        self.max_intentos = max_intentos
        restante = self.settings.lease_seconds - self.settings.stt_timeout_s - 2
        self.descarga_timeout_s = max(1.0, min(10.0, restante))

    def tomar(self) -> dict | None:
        with self.almacen.conexion() as conn:
            conn.execute("""UPDATE medio SET estado='PENDIENTE',worker_token=NULL,lease_until=NULL,
                motivo='lease_vencido',revision=revision+1
                WHERE estado='PROCESANDO' AND lease_until<now()""")
            medio = conn.execute("""SELECT md.* FROM medio md
                WHERE md.estado='PENDIENTE' AND md.next_at<=now()
                ORDER BY md.created_at FOR UPDATE SKIP LOCKED LIMIT 1""").fetchone()
            if not medio:
                return None
            token = uuid4()
            medio = conn.execute(
                """UPDATE medio SET estado='PROCESANDO',worker_token=%s,
                lease_until=now()+(%s * interval '1 second'),intentos=intentos+1,revision=revision+1
                WHERE id=%s RETURNING *""",
                (token, self.settings.lease_seconds, medio["id"]),
            ).fetchone()
            contexto = conn.execute(
                """SELECT c.cuenta_id,a.cuenta_externa,a.token_cifrado,i.interlocutor,
                EXISTS(SELECT 1 FROM supresion s WHERE s.ambito=c.ambito
                       AND s.interlocutor=i.interlocutor) AS suprimido
                FROM conversacion c JOIN cuenta_canal a ON a.id=c.cuenta_id
                JOIN identidad_canal i ON i.id=c.identidad_id WHERE c.id=%s""",
                (medio["conversacion_id"],),
            ).fetchone()
            return medio | contexto

    async def una_vez(self) -> bool:
        medio = await asyncio.to_thread(self.tomar)
        if not medio:
            return False
        try:
            resultado = await self._procesar(medio)
        except _Reintentable as error:
            if medio["intentos"] < self.max_intentos:
                await asyncio.to_thread(self.reintentar, medio, error.motivo)
                return True
            resultado = {"estado": "DERIVADO", "motivo": "reintentos_agotados"}
        if not await asyncio.to_thread(self.completar, medio, resultado) and resultado.get("clave_privada"):
            # Otro worker ganó el lease: este resultado no se publica ni deja archivos huérfanos.
            self.privado.eliminar(resultado["clave_privada"])
        return True

    def _token(self, medio: dict) -> str | None:
        """El token propio del número (spec 025), descifrado; None usa el global del canal."""
        try:
            return token_propio(medio, self.settings)
        except ErrorCifrado:
            raise MedioNoDisponible("token_no_descifrable") from None

    async def _procesar(self, medio: dict) -> dict:
        if medio["suprimido"]:
            return {"estado": "DERIVADO", "motivo": "baja"}
        if self.transcriptor is None:
            return {"estado": "DERIVADO", "motivo": "transcripcion_no_disponible"}
        if self.privado is None:
            return {"estado": "DERIVADO", "motivo": "almacen_medios_no_configurado"}
        precio = self.settings.stt_precio_minuto
        medido = self.transcriptor.requiere_presupuesto
        if medido and (self.presupuestos is None or precio is None):
            return {"estado": "DERIVADO", "motivo": "transcripcion_sin_presupuesto"}
        try:
            declarado = formato_declarado(medio["mime"])
        except AudioNoSoportado as error:
            # Se rechaza antes de descargar: minimiza datos procesados.
            return {"estado": "RECHAZADO", "motivo": error.motivo}
        try:
            async with asyncio.timeout(self.descarga_timeout_s):
                descargado = await self.canal.descargar(
                    medio["cuenta_externa"], medio["media_id"], MAX_BYTES, self._token(medio)
                )
        except MedioExcedido:
            return {"estado": "RECHAZADO", "motivo": "audio_excede_10_mib"}
        except MedioNoDisponible as error:
            return {"estado": "DERIVADO", "motivo": error.motivo}
        except (TimeoutError, httpx.HTTPError, OSError):
            raise _Reintentable("descarga_temporal") from None
        datos = descargado.datos
        if len(datos) > MAX_BYTES:
            return {"estado": "RECHAZADO", "motivo": "audio_excede_10_mib"}
        try:
            info = inspeccionar_audio(datos)
        except AudioNoSoportado as error:
            return {"estado": "RECHAZADO", "motivo": error.motivo, "bytes": len(datos)}
        if declarado and declarado != info.formato:
            return {"estado": "RECHAZADO", "motivo": "formato_inconsistente", "bytes": len(datos)}
        base = {"bytes": len(datos), "duracion": round(info.duracion, 3), "formato": info.formato}
        if info.duracion > MAX_SEGUNDOS:
            return base | {"estado": "RECHAZADO", "motivo": "audio_excede_60_s", "formato": None}
        base |= {"sha256": hashlib.sha256(datos).hexdigest(), "clave_privada": self.privado.guardar(datos)}
        try:
            return base | await self._transcribir(medio, datos, info, precio if medido else None)
        except _Reintentable:
            self.privado.eliminar(base["clave_privada"])
            raise

    async def _transcribir(self, medio, datos, info: InfoAudio, precio: Decimal | None) -> dict:
        reserva, costo = None, Decimal(0)
        if precio is not None:
            costo = costo_audio(info.duracion, precio)
            try:
                reserva = await asyncio.to_thread(
                    self.presupuestos.reservar,
                    medio["ambito"],
                    "transcripcion",
                    f"medio:{medio['id']}:{medio['worker_token']}",
                    costo,
                    vigencia_s=vigencia_reserva(self.settings.stt_timeout_s),
                )
            except ErrorDominio as error:
                return {"estado": "DERIVADO", "motivo": error.code}
        try:
            async with asyncio.timeout(self.settings.stt_timeout_s):
                t = await self.transcriptor.transcribir(datos, info.formato, "es")
        except Exception:
            if reserva:
                # La llamada pudo cobrarse: se imputa la reserva y cuenta como fallo del circuito.
                await asyncio.to_thread(self.presupuestos.confirmar, reserva, Consumo(None, None))
                await asyncio.to_thread(
                    self.presupuestos.registrar_resultado, medio["ambito"], "transcripcion", False
                )
            logger.warning("Transcripción fallida; se reintentará sin registrar contenido del proveedor")
            raise _Reintentable("transcripcion_temporal") from None
        if reserva:
            await asyncio.to_thread(self.presupuestos.confirmar, reserva, Consumo(None, costo))
            await asyncio.to_thread(
                self.presupuestos.registrar_resultado, medio["ambito"], "transcripcion", True
            )
        texto = " ".join(t.texto.split())
        resultado = {
            "transcripcion": texto or None,
            "confianza": t.confianza,
            "transcriptor": self.transcriptor.nombre,
            "costo": costo,
        }
        if not texto or t.confianza is None or t.confianza < self.settings.stt_confianza_minima:
            return resultado | {"estado": "ACLARACION", "motivo": "transcripcion_incierta"}
        if PIDE_BAJA.search(texto):
            # Una baja es irreversible: no se aplica desde una transcripción.
            return resultado | {"estado": "ACLARACION", "motivo": "baja_requiere_texto"}
        return resultado | {"estado": "TRANSCRITO", "motivo": None}

    def completar(self, medio: dict, resultado: dict) -> bool:
        with self.almacen.conexion() as conn:
            # Orden compartido: sujeto -> cuenta -> conversación -> medio.
            bloquear_sujeto(conn, medio["ambito"], medio["interlocutor"])
            conn.execute("SELECT id FROM cuenta_canal WHERE id=%s FOR UPDATE", (medio["cuenta_id"],))
            conversacion = conn.execute(
                "SELECT atencion FROM conversacion WHERE id=%s FOR UPDATE", (medio["conversacion_id"],)
            ).fetchone()
            actual = conn.execute("SELECT * FROM medio WHERE id=%s FOR UPDATE", (medio["id"],)).fetchone()
            if (
                actual["worker_token"] != medio["worker_token"]
                or actual["estado"] != "PROCESANDO"
                or actual["lease_until"] is None
                or actual["lease_until"] <= conn.execute("SELECT now() AS t").fetchone()["t"]
            ):
                return False
            conn.execute(
                """UPDATE medio SET estado=%(estado)s,motivo=%(motivo)s,bytes=%(bytes)s,
                duracion=%(duracion)s,formato=%(formato)s,sha256=%(sha256)s,clave_privada=%(clave)s,
                transcripcion=%(transcripcion)s,confianza=%(confianza)s,transcriptor=%(transcriptor)s,
                costo=%(costo)s,procesado_at=now(),worker_token=NULL,lease_until=NULL,revision=revision+1
                WHERE id=%(id)s""",
                {
                    "estado": resultado["estado"],
                    "motivo": resultado.get("motivo"),
                    "bytes": resultado.get("bytes"),
                    "duracion": resultado.get("duracion"),
                    "formato": resultado.get("formato"),
                    "sha256": resultado.get("sha256"),
                    "clave": resultado.get("clave_privada"),
                    "transcripcion": resultado.get("transcripcion"),
                    "confianza": resultado.get("confianza"),
                    "transcriptor": resultado.get("transcriptor"),
                    "costo": resultado.get("costo"),
                    "id": medio["id"],
                },
            )
            if conversacion["atencion"] != "AUTOMATICA":
                logger.info("Medio procesado con atención humana activa; no habrá respuesta automática")
            return True

    def reintentar(self, medio: dict, motivo: str) -> bool:
        demora = min(300, 5 * 2 ** max(medio["intentos"] - 1, 0))
        with self.almacen.conexion() as conn:
            return (
                conn.execute(
                    """UPDATE medio SET estado='PENDIENTE',motivo=%s,worker_token=NULL,lease_until=NULL,
                    next_at=now()+(%s * interval '1 second'),revision=revision+1
                    WHERE id=%s AND worker_token=%s AND estado='PROCESANDO' RETURNING id""",
                    (motivo, demora, medio["id"], medio["worker_token"]),
                ).fetchone()
                is not None
            )

    def purgar_vencidos(self, limite: int = 100) -> int:
        """Caducidad provisional de ensayo (30 días): borra bytes y transcripción, conserva la fila."""
        with self.almacen.conexion() as conn:
            filas = conn.execute(
                """SELECT id,clave_privada FROM medio WHERE expires_at<=now() AND eliminado_at IS NULL
                AND estado NOT IN ('PENDIENTE','PROCESANDO')
                ORDER BY expires_at LIMIT %s FOR UPDATE SKIP LOCKED""",
                (limite,),
            ).fetchall()
            for fila in filas:
                if fila["clave_privada"] and self.privado:
                    self.privado.eliminar(fila["clave_privada"])
                conn.execute(
                    """UPDATE medio SET clave_privada=NULL,transcripcion=NULL,eliminado_at=now(),
                    revision=revision+1 WHERE id=%s""",
                    (fila["id"],),
                )
            return len(filas)


def almacen_privado_configurado(settings) -> AlmacenMediosPrivado | None:
    return AlmacenMediosPrivado(settings.media_dir) if settings.media_dir else None


MEDIOS_DE_ENSAYO.update(
    {
        "ensayo-imagen": MedioDescargado(_PNG_1X1, "image/png"),
        "ensayo-sticker": MedioDescargado(_PNG_1X1, "image/png"),
        "ensayo-documento": MedioDescargado(b"%PDF-1.4\n%%EOF\n", "application/pdf"),
    }
)
