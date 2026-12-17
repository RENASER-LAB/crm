"""Archivos que mandan los clientes, para verlos en la consola (spec 048, FR-001 a FR-003).

El bot descarga el archivo de Meta en el momento, por `media_id` y con el token propio del número (el mismo
camino que ya usa para transcribir audios), y lo entrega tal cual. Nunca expone el token ni la URL de Meta.
Una caché corta en memoria evita bajar dos veces el mismo archivo al abrir la conversación.

Los videos (spec 052) no se guardan: pasan a medida que llegan, porque pueden pesar cientos de MB y el bot
tiene poca memoria.
"""

import re
import time
from collections import OrderedDict
from dataclasses import dataclass

import httpx

from renaser_conversacion.dominio.atencion import cargar_conversacion
from renaser_conversacion.dominio.modelos import ErrorDominio
from renaser_conversacion.infraestructura.cifrado import ErrorCifrado, token_propio
from renaser_conversacion.infraestructura.medios import (
    TIPOS_MEDIO,
    MedioEnVivo,
    MedioExcedido,
    MedioNoDisponible,
)

MB = 1024 * 1024
# Un video no pasa por la memoria, así que su tope es el de WhatsApp y no el de la caché.
TOPE_VIDEO = 2048 * MB
TOPE_OTROS = 16 * MB
VIGENCIA_CACHE_S = 300
TOPE_CACHE = 64 * MB
MIME_VALIDO = re.compile(r"^[a-z0-9][a-z0-9.+-]*/[a-z0-9][a-z0-9.+-]*$")


# Lo único que se muestra dentro de la consola. Todo lo demás (SVG, HTML, XHTML, texto, scripts…) es contenido
# activo en potencia: sale como binario y se descarga, nunca se interpreta.
MIME_INLINE = frozenset(
    {
        "image/png",
        "image/jpeg",
        "image/webp",
        "image/gif",
        "video/mp4",
        "video/3gpp",
        "audio/ogg",
        "audio/mpeg",
        "audio/mp4",
        "audio/aac",
        "audio/amr",
        "application/pdf",
    }
)
BINARIO = "application/octet-stream"
# Siempre, también con lo permitido: el navegador no adivina el tipo y, si algo se abre, queda sin permisos.
CABECERAS_SEGURAS = {
    "X-Content-Type-Options": "nosniff",
    "Content-Security-Policy": "sandbox; default-src 'none'",
}


def mime_seguro(mime: str) -> str:
    return mime if mime in MIME_INLINE else BINARIO


def _mime(propio: str | None, declarado: str | None) -> str:
    mime = (propio or declarado or BINARIO).split(";")[0].strip().lower()
    return mime if MIME_VALIDO.match(mime) else BINARIO


@dataclass(frozen=True)
class Video:
    """Un video que se entrega a medida que llega."""

    medio: MedioEnVivo
    mime: str

    @property
    def mime_seguro(self) -> str:
        return mime_seguro(self.mime)


@dataclass(frozen=True)
class Archivo:
    datos: bytes
    mime: str
    nombre: str | None = None
    documento: bool = False

    @property
    def mime_seguro(self) -> str:
        return mime_seguro(self.mime)

    @property
    def inline(self) -> bool:
        """Se abre en el navegador solo si su tipo está permitido y, siendo un documento, es un PDF."""
        return self.mime_seguro != BINARIO and (not self.documento or self.mime == "application/pdf")


class CacheDeMedios:
    """LRU en memoria con vigencia corta y tope de bytes en total; un archivo mayor al tope no se guarda."""

    def __init__(
        self, tope_bytes: int = TOPE_CACHE, vigencia_s: float = VIGENCIA_CACHE_S, reloj=time.monotonic
    ):
        self.tope, self.vigencia, self.reloj = tope_bytes, vigencia_s, reloj
        self._items: OrderedDict[str, tuple[float, Archivo]] = OrderedDict()
        self._bytes = 0

    def leer(self, clave: str) -> Archivo | None:
        item = self._items.get(clave)
        if item is None:
            return None
        vence, archivo = item
        if vence <= self.reloj():
            self._quitar(clave)
            return None
        self._items.move_to_end(clave)
        return archivo

    def guardar(self, clave: str, archivo: Archivo) -> None:
        if len(archivo.datos) > self.tope:
            return
        self._quitar(clave)
        self._items[clave] = (self.reloj() + self.vigencia, archivo)
        self._bytes += len(archivo.datos)
        while self._bytes > self.tope:
            self._quitar(next(iter(self._items)))

    def _quitar(self, clave: str) -> None:
        item = self._items.pop(clave, None)
        if item:
            self._bytes -= len(item[1].datos)


def _media(mensaje: dict) -> tuple[str, dict] | None:
    """El tipo y los datos del archivo del mensaje (`image`, `video`, `audio`, `sticker`, `document`)."""
    tipo = mensaje["tipo"]
    datos = (mensaje["contenido"] or {}).get(tipo)
    if tipo not in TIPOS_MEDIO or not isinstance(datos, dict) or not datos.get("id"):
        return None
    return tipo, datos


class MedioDeConsola:
    def __init__(self, almacen, canal, cache: CacheDeMedios, ycloud=None):
        self.almacen, self.canal, self.cache, self.ycloud = almacen, canal, cache, ycloud

    def _preparar(self, principal: dict, conversacion_id, mensaje_id) -> tuple[dict, dict]:
        """Autoriza y valida (en la base). Devuelve el mensaje y la cuenta del canal."""
        with self.almacen.conexion() as conn:
            c = cargar_conversacion(conn, principal, conversacion_id, "chat:read")
            mensaje = conn.execute(
                "SELECT * FROM mensaje WHERE id=%s AND conversacion_id=%s AND direccion='ENTRANTE'",
                (mensaje_id, c["id"]),
            ).fetchone()
            cuenta = conn.execute("SELECT * FROM cuenta_canal WHERE id=%s", (c["cuenta_id"],)).fetchone()
        if not mensaje or _media(mensaje) is None:
            raise ErrorDominio("medio_no_disponible", "El mensaje no tiene un archivo disponible", 404)
        return mensaje, cuenta

    def _por_ycloud(self, datos: dict, tope: int, en_vivo: bool = False):
        """Spec 051: YCloud deja cada archivo en un enlace propio que se baja con su clave (30 días)."""
        if self.ycloud is None:
            raise ErrorDominio("canal_no_configurado", "La descarga de archivos no está configurada", 503)
        enlace = datos.get("link")
        if not isinstance(enlace, str) or not enlace:
            raise ErrorDominio("medio_no_disponible", "El archivo ya no está disponible", 404)
        if en_vivo:
            return self.ycloud.abrir_enlace(enlace, tope)
        return self.ycloud.descargar_enlace(enlace, tope)

    def _por_meta(self, cuenta: dict, datos: dict, tope: int, en_vivo: bool = False):
        if self.canal is None:
            raise ErrorDominio("canal_no_configurado", "La descarga de archivos no está configurada", 503)
        try:
            token = token_propio(cuenta, self.almacen.settings)
        except ErrorCifrado:
            raise ErrorDominio(
                "medio_no_disponible", "El archivo no está disponible por este número", 404
            ) from None
        traer = self.canal.abrir if en_vivo else self.canal.descargar
        return traer(cuenta["cuenta_externa"], str(datos["id"]), tope, token)

    async def obtener(self, principal: dict, conversacion_id, mensaje_id, ejecutar) -> Archivo | Video:
        """`ejecutar` corre lo bloqueante (la base) fuera del bucle de eventos."""
        mensaje, cuenta = await ejecutar(self._preparar, principal, conversacion_id, mensaje_id)
        en_cache = self.cache.leer(str(mensaje["id"]))
        if en_cache:
            return en_cache
        tipo, datos = _media(mensaje)
        video = tipo == "video"
        tope = TOPE_VIDEO if video else TOPE_OTROS
        if cuenta["via"] == "ycloud":
            bajar = self._por_ycloud(datos, tope, video)
        else:
            bajar = self._por_meta(cuenta, datos, tope, video)
        try:
            medio = await bajar
        except MedioExcedido:
            raise ErrorDominio(
                "medio_excedido", "El archivo es demasiado grande para verlo aquí", 413
            ) from None
        except MedioNoDisponible:
            raise ErrorDominio("medio_no_disponible", "El archivo ya no está disponible", 404) from None
        except httpx.HTTPError:
            raise ErrorDominio(
                "canal_no_disponible", "No se pudo traer el archivo ahora", 503, True
            ) from None
        if video:
            return Video(medio, _mime(medio.mime, datos.get("mime_type")))
        mime = _mime(medio.mime, datos.get("mime_type"))
        nombre = datos.get("filename") if tipo == "document" else None
        archivo = Archivo(
            medio.datos,
            mime,
            nombre if isinstance(nombre, str) and nombre.strip() else None,
            documento=tipo == "document",
        )
        self.cache.guardar(str(mensaje["id"]), archivo)
        return archivo
