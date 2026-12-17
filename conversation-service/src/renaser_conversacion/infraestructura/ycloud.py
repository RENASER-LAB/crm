"""Canal de salida por YCloud (proveedor de tecnología de Meta) para los números con `via='ycloud'`.

Cumple el mismo contrato que `MetaCloud` (lo usa el despachador): devuelve el wamid si YCloud aceptó; lanza
`RechazoCanal` si respondió que no lo enviará; cualquier otra falla (timeout, 5xx, respuesta rara) sube como
excepción y el envío queda INCIERTO, sin reintento ciego.

Se usa `POST /whatsapp/messages/sendDirectly` (síncrono): responde con el resultado de WhatsApp en la misma
llamada, igual que Graph API, y así un rechazo definitivo (ventana de 24 h, plantilla inexistente) se
conoce al
instante. El cuerpo es el de Cloud API con `from`/`to` en E.164 y `externalId` en lugar del dato opaco de
Meta.
La clave de API va solo en el encabezado `X-API-Key`: nunca en la URL, en los registros ni en un mensaje
de error.
"""

import logging
import re
from urllib.parse import quote

import httpx

from renaser_conversacion.infraestructura.meta import (
    RECHAZOS_DEFINITIVOS,
    RechazoCanal,
    cuerpo_mensaje,
    id_medio,
)

# Los campos de Cloud API que YCloud no usa; el resto del cuerpo de Meta se conserva tal cual.
log = logging.getLogger(__name__)

_SOLO_META = ("messaging_product", "recipient_type", "biz_opaque_callback_data")


def e164(numero: str) -> str:
    """`51969485100` -> `+51969485100`. El bot guarda los números sin «+»; YCloud los pide en E.164."""
    digitos = re.sub(r"\D", "", numero or "")
    if not 8 <= len(digitos) <= 15:
        raise ValueError("Número de WhatsApp inválido")
    return "+" + digitos


def cuerpo_ycloud(envio: dict, media_id: str | None = None) -> dict:
    """El cuerpo de `sendDirectly` para un envío ya validado por el contrato del bot."""
    cuerpo = {k: v for k, v in cuerpo_mensaje(envio, media_id).items() if k not in _SOLO_META}
    cuerpo["from"] = e164(envio["cuenta_externa"])
    cuerpo["to"] = e164(envio["interlocutor"])
    # No es una clave de idempotencia: sirve para conciliar un envío INCIERTO cuando llega su acuse.
    cuerpo["externalId"] = str(envio["id"])
    if cuerpo["type"] == "text":
        cuerpo["text"] = {"body": cuerpo["text"]["body"]}
    return cuerpo


def codigo_whatsapp(datos) -> int | None:
    """El código de error de WhatsApp dentro de una respuesta o un evento de YCloud, si lo trae.

    Aparece como `whatsappApiError.code` (en la raíz o dentro de `error`) o como `errorCode`."""
    if not isinstance(datos, dict):
        return None
    for fuente in (datos, datos.get("error") if isinstance(datos.get("error"), dict) else {}):
        api = fuente.get("whatsappApiError")
        candidatos = [api.get("code") if isinstance(api, dict) else None, fuente.get("errorCode")]
        for candidato in candidatos:
            try:
                return int(candidato)
            except (TypeError, ValueError):
                continue
    return None


# Un 4xx que no es «inténtalo después» significa «no lo voy a enviar».
REINTENTABLES = {408, 425, 429}


class YCloud:
    """Canal real de YCloud. Solo se construye con la clave de API explícita."""

    def __init__(self, api_key: str, base_url: str, http, timeout_s: float = 10):
        if not api_key or not base_url.startswith("https://"):
            raise ValueError("Canal YCloud sin clave de API o sin HTTPS")
        self._api_key, self.base_url, self.http, self.timeout = api_key, base_url.rstrip("/"), http, timeout_s

    def _cabeceras(self) -> dict:
        return {"X-API-Key": self._api_key}

    def _revisar(self, respuesta) -> dict:
        try:
            datos = respuesta.json()
        except ValueError:
            datos = {}
        estado = respuesta.status_code
        if 400 <= estado < 500:
            # Solo el código y el mensaje de YCloud/WhatsApp: nunca la clave ni el cuerpo enviado.
            error = datos.get("error") if isinstance(datos, dict) else None
            error = error if isinstance(error, dict) else {}
            log.warning(
                "ycloud.rechazo http=%s codigo=%s mensaje=%s whatsapp=%s",
                estado,
                str(error.get("code", ""))[:60],
                str(error.get("message", ""))[:200],
                codigo_whatsapp(datos),
            )
        if estado in (401, 403):
            # Clave mala o sin permiso: no salió nada y repetirlo no lo arregla.
            raise RechazoCanal("ycloud_credencial_invalida")
        if 400 <= estado < 500 and estado not in REINTENTABLES:
            codigo = codigo_whatsapp(datos)
            raise RechazoCanal(RECHAZOS_DEFINITIVOS.get(codigo, "ycloud_rechazo"))
        if estado not in (200, 201):
            # El texto del error nunca lleva el cuerpo ni la clave: solo el código HTTP.
            raise RuntimeError(f"Respuesta de canal no concluyente: HTTP {estado}")
        return datos if isinstance(datos, dict) else {}

    def _subir(self, numero: str, medio: dict) -> str:
        respuesta = self.http.post(
            f"{self.base_url}/whatsapp/media/{quote(e164(numero), safe='')}/upload",
            headers=self._cabeceras(),
            files={"file": ("entrada.png", medio["contenido"], medio["mime"])},
            timeout=self.timeout,
        )
        media_id = self._revisar(respuesta).get("id")
        if not media_id:
            raise RuntimeError("Subida de medio sin id")
        return media_id

    def enviar(self, envio: dict) -> str:
        media_id = None
        if id_medio(envio["contenido"]):
            medio = envio.get("medio") or {}
            if str(medio.get("id")) != str(id_medio(envio["contenido"])) or not medio.get("contenido"):
                raise RechazoCanal("medio_no_disponible")
            # Si la subida falla aún no se envió nada: el error es definitivo para este intento.
            try:
                media_id = self._subir(envio["cuenta_externa"], medio)
            except RechazoCanal:
                raise
            except Exception as exc:
                raise RechazoCanal("subida_medio_fallida") from exc
        respuesta = self.http.post(
            f"{self.base_url}/whatsapp/messages/sendDirectly",
            headers=self._cabeceras(),
            json=cuerpo_ycloud(envio, media_id),
            timeout=self.timeout,
        )
        datos = self._revisar(respuesta)
        if datos.get("status") == "failed":
            raise RechazoCanal(RECHAZOS_DEFINITIVOS.get(codigo_whatsapp(datos), "ycloud_rechazo"))
        if not datos.get("wamid"):
            raise RuntimeError("YCloud aceptó sin devolver wamid")
        return datos["wamid"]

    def escribiendo(self, envio: dict) -> None:
        """«Escribiendo…» (ruta de YCloud para marcar leído y mostrar el indicador del mensaje entrante).
        Mejor esfuerzo: sin soporte o ante cualquier error no hace nada ni se reintenta."""
        try:
            self.http.post(
                f"{self.base_url}/whatsapp/inboundMessages/{envio['entrante']}/typingIndicator",
                headers=self._cabeceras(),
                timeout=min(self.timeout, 3),
            )
        except Exception:  # noqa: S110
            pass


class SelectorWhatsApp:
    """Elige el canal de cada envío según la `via` de su cuenta. Sin canal YCloud configurado, una cuenta
    `ycloud` se rechaza con un motivo claro: jamás cae al canal de Meta (otro número, otra cuenta)."""

    def __init__(self, meta, ycloud=None):
        self.meta, self.ycloud = meta, ycloud

    def enviar(self, envio: dict) -> str:
        via = envio.get("via") or "meta"
        if via == "ycloud":
            if self.ycloud is None:
                raise RechazoCanal("ycloud_no_configurado")
            return self.ycloud.enviar(envio)
        if via != "meta":
            raise RechazoCanal("via_desconocida")
        return self.meta.enviar(envio)

    def escribiendo(self, envio: dict) -> None:
        canal = self.ycloud if (envio.get("via") or "meta") == "ycloud" else self.meta
        pedir = getattr(canal, "escribiendo", None)
        if pedir is not None:
            pedir(envio)


def ycloud_configurado(settings, http=None):
    """El canal YCloud, o None si no hay clave de API."""
    clave = settings.ycloud_api_key.get_secret_value()
    if not clave:
        return None
    import httpx

    return YCloud(clave, settings.ycloud_base_url, http or httpx.Client(), settings.meta_timeout_s)


class MediosYCloud:
    """Los archivos que manda la persona a un número de YCloud (spec 051). YCloud los deja en un enlace propio
    (`https://api.ycloud.com/v2/whatsapp/media/download/<id>?sig=…&payload=…`) que se baja con la clave en
    `X-API-Key` durante 30 días, y entrega los bytes directo. Solo se pide ese enlace, por HTTPS, sin seguir
    redirecciones y con tope de bytes; la clave nunca va en la URL ni sale en un error."""

    RUTA = re.compile(r"^/v2/whatsapp/media/download/[A-Za-z0-9_-]{1,128}$")

    def __init__(self, api_key: str, base_url: str, http):
        if not api_key or not base_url.startswith("https://"):
            raise ValueError("Medios de YCloud sin clave de API o sin HTTPS")
        self._api_key, self.http = api_key, http
        self.host = httpx.URL(base_url).host

    def _enlace(self, enlace: str) -> httpx.URL:
        from renaser_conversacion.infraestructura.medios import MedioNoDisponible

        try:
            url = httpx.URL(enlace)
        except (httpx.InvalidURL, TypeError):
            raise MedioNoDisponible("origen_no_permitido") from None
        if (
            url.scheme != "https"
            or url.host != self.host
            or url.port not in (None, 443)
            or url.userinfo
            or not self.RUTA.match(url.path)
        ):
            raise MedioNoDisponible("origen_no_permitido")
        return url

    async def abrir_enlace(self, enlace: str, max_bytes: int):
        """Como `descargar_enlace`, pero entrega el archivo a medida que llega (videos, spec 052)."""
        from renaser_conversacion.infraestructura.medios import abrir_en_vivo

        return await abrir_en_vivo(self.http, self._enlace(enlace), {"X-API-Key": self._api_key}, max_bytes)

    async def descargar_enlace(self, enlace: str, max_bytes: int):
        from renaser_conversacion.infraestructura.medios import (
            MedioDescargado,
            MedioExcedido,
            MedioNoDisponible,
        )

        url = self._enlace(enlace)
        partes, total = [], 0
        cabeceras = {"X-API-Key": self._api_key}
        async with self.http.stream("GET", url, headers=cabeceras, follow_redirects=False) as r:
            if r.status_code != 200:
                raise MedioNoDisponible()
            if int(r.headers.get("content-length") or 0) > max_bytes:
                raise MedioExcedido()
            async for parte in r.aiter_bytes():
                total += len(parte)
                if total > max_bytes:
                    raise MedioExcedido()
                partes.append(parte)
            return MedioDescargado(b"".join(partes), r.headers.get("content-type"))
