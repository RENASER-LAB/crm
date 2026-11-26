"""La captura de pago que una persona del equipo valida (spec 042, R22).

El bot no valida nada: registra la captura (una fila por mensaje), guarda su imagen privada y pasa la
conversación a una persona. Quién confirma el pago es el CRM, con la pasarela (A-07). Solo se guarda lo de
quien tiene un pago pendiente, y se borra a los 30 días o al resolver (la purga de medios).
"""

import asyncio
import hashlib
import logging

import httpx

from renaser_conversacion.dominio.modelos import nuevo_id
from renaser_conversacion.infraestructura.cifrado import ErrorCifrado, token_propio

logger = logging.getLogger("renaser.capturas")

MAX_CAPTURA = 5 * 1024 * 1024
CAPTURA_SIN_CUPO = (
    "Recibimos tu pago, pero ya no quedan cupos. Una persona del equipo te escribirá para la devolución."
)
CAPTURA_RECHAZADA = (
    "No pudimos validar tu captura. ¿Puedes enviarnos otra o los datos de tu pago? "
    "Una persona del equipo te ayudará."
)
DESCARGA_TIMEOUT_S = 10


def _riff_webp(datos: bytes) -> bool:
    return datos[:4] == b"RIFF" and datos[8:12] == b"WEBP"


_FIRMAS = {
    "image/jpeg": lambda d: d[:3] == b"\xff\xd8\xff",
    "image/png": lambda d: d[:8] == b"\x89PNG\r\n\x1a\n",
    "image/webp": _riff_webp,
    "application/pdf": lambda d: d[:5] == b"%PDF-",
}


def texto_editable(marca: dict | None, clave: str, por_defecto: str) -> str:
    """El texto que la marca editó en el panel (`facts.agente.textos`), con `{marca}`; si no, el neutro."""
    textos = ((marca or {}).get("agente") or {}).get("textos") or {}
    propio = str(textos.get(clave) or "").strip()
    return propio.replace("{marca}", (marca or {}).get("nombre") or "la marca") if propio else por_defecto


def archivo_de_captura(mime: str | None, datos: bytes) -> str | None:
    """El tipo del archivo si es una imagen o un PDF de a lo más 5 MiB; lo dicen sus bytes, no el mime."""
    base = (mime or "").split(";", 1)[0].strip().lower()
    firma = _FIRMAS.get(base)
    if firma is None or not datos or len(datos) > MAX_CAPTURA:
        return None
    return base if firma(datos) else None


class CapturasDePago:
    def __init__(self, almacen, canal=None, privado=None):
        self.almacen, self.canal, self.privado = almacen, canal, privado

    async def registrar(self, turno: dict, mensaje: dict) -> bool:
        """Registra la captura de este mensaje y guarda su imagen si se puede. False si ya estaba."""
        nueva = await asyncio.to_thread(self._inscribir, turno, mensaje)
        if nueva is None:
            return False
        if self.canal is not None and self.privado is not None and nueva["media_id"]:
            await self._guardar_imagen(nueva)
        return True

    def _inscribir(self, turno: dict, mensaje: dict) -> dict | None:
        with self.almacen.conexion() as conn:
            medio = conn.execute("SELECT * FROM medio WHERE mensaje_id=%s", (mensaje["id"],)).fetchone()
            eleccion = conn.execute(
                "SELECT registro_id,campana_id FROM pago_eleccion WHERE conversacion_id=%s", (turno["id"],)
            ).fetchone()
            fila = conn.execute(
                """INSERT INTO pago_captura_revision(id,ambito,cuenta_id,conversacion_id,mensaje_id,
                registro_id,campana_id,medio_id) VALUES(%s,%s,%s,%s,%s,%s,%s,%s)
                ON CONFLICT(mensaje_id) DO NOTHING RETURNING id""",
                (
                    nuevo_id(),
                    turno["ambito"],
                    turno["cuenta_id"],
                    turno["id"],
                    mensaje["id"],
                    (eleccion or {}).get("registro_id"),
                    (eleccion or {}).get("campana_id"),
                    (medio or {}).get("id"),
                ),
            ).fetchone()
            if fila is None:
                return None
            cuenta = conn.execute(
                "SELECT cuenta_externa,token_cifrado FROM cuenta_canal WHERE id=%s", (turno["cuenta_id"],)
            ).fetchone()
            return {"medio": medio, "media_id": (medio or {}).get("media_id"), "cuenta": cuenta}

    async def _guardar_imagen(self, nueva: dict) -> None:
        """Descarga por `media_id` y guarda privada; si algo falla, la captura queda sin imagen."""
        # Import local: `infraestructura.medios` importa `postgres`, que importa `pagos_metodos`.
        from renaser_conversacion.infraestructura.medios import MedioExcedido, MedioNoDisponible

        medio, cuenta = nueva["medio"], nueva["cuenta"]
        try:
            token = token_propio(cuenta, self.almacen.settings)
            async with asyncio.timeout(DESCARGA_TIMEOUT_S):
                descargado = await self.canal.descargar(
                    cuenta["cuenta_externa"], medio["media_id"], MAX_CAPTURA, token
                )
        except (MedioNoDisponible, MedioExcedido, ErrorCifrado, TimeoutError, httpx.HTTPError, OSError):
            logger.warning("No se pudo guardar la imagen de una captura de pago; queda sin imagen")
            return
        tipo = archivo_de_captura(descargado.mime or medio.get("mime"), descargado.datos)
        if tipo is None:
            return
        clave = self.privado.guardar(descargado.datos)
        try:
            await asyncio.to_thread(self._anotar_imagen, medio["id"], clave, tipo, descargado.datos)
        except Exception:
            self.privado.eliminar(clave)
            raise

    def _anotar_imagen(self, medio_id, clave: str, tipo: str, datos: bytes) -> None:
        dias = self.almacen.settings.captura_retencion_dias
        with self.almacen.conexion() as conn:
            conn.execute(
                """UPDATE medio SET clave_privada=%s,bytes=%s,mime=%s,sha256=%s,
                expires_at=now()+make_interval(days => %s),revision=revision+1 WHERE id=%s""",
                (clave, len(datos), tipo, hashlib.sha256(datos).hexdigest(), dias, medio_id),
            )
