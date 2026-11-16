"""Webhook de entrada de YCloud (`POST /webhooks/ycloud`) para los números con `via='ycloud'`.

Traduce los eventos de YCloud a las mismas estructuras internas que el webhook de Meta (`Entrada`,
acuses, `Eco`) y
los ingresa con el mismo `almacen.ingresar`: desde ahí el bot no distingue de dónde vino el mensaje.
Misma robustez
que el de Meta: firma inválida 401, cuerpo de más de 1 MiB 413, contenido mal formado 422; un evento o un
estado que
no conocemos se ignora con 200 (YCloud reintenta lo que no es 2xx).

Firma: encabezado `YCloud-Signature: t=<epoch>,s=<hex>`, con `s` = HMAC-SHA256 de `"{t}.{cuerpo crudo}"`
con el
secreto del endpoint, y una ventana de tolerancia contra repeticiones.
"""

import hashlib
import hmac
import json
import logging
import re
import time
from datetime import UTC, datetime

from fastapi import APIRouter, Request
from pydantic import ValidationError
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.esquemas import Ingreso
from renaser_conversacion.dominio.modelos import Eco, Entrada, ErrorDominio
from renaser_conversacion.infraestructura.ycloud import codigo_whatsapp
from renaser_conversacion.portero.canales.historia import nombre_publico

log = logging.getLogger(__name__)
router = APIRouter()
MAX_BODY = 1024 * 1024

# Estados de `whatsapp.message.updated` que el bot registra (`accepted` aún no salió de YCloud: se ignora).
ESTADOS = {"sent", "delivered", "read", "failed"}
CAMPO_HORA = {"sent": "sendTime", "delivered": "deliverTime", "read": "readTime", "failed": "createTime"}
# Claves del sobre que no son la carga del evento.
SOBRE = {"id", "type", "apiVersion", "createTime"}


def solo_digitos(numero) -> str:
    """`+51 969 485 100` -> `51969485100`: así guarda el bot los números."""
    if not isinstance(numero, str):
        raise ValueError("Número inválido")
    return re.sub(r"\D", "", numero)


def firma_valida(raw: bytes, cabecera: str, secreto: str, tolerancia_s: int, ahora_s: float) -> bool:
    """`t=...,s=...` con HMAC-SHA256 de `t.cuerpo`. Sin secreto configurado nada es válido."""
    if not secreto or not cabecera:
        return False
    partes = dict(p.split("=", 1) for p in cabecera.split(",") if "=" in p)
    try:
        marca = int(partes.get("t", ""))
    except ValueError:
        return False
    if abs(ahora_s - marca) > tolerancia_s:
        return False
    esperada = hmac.new(secreto.encode(), f"{marca}.".encode() + raw, hashlib.sha256).hexdigest()
    return hmac.compare_digest(partes.get("s", ""), esperada)


def _fecha(valor) -> datetime:
    """RFC 3339 de YCloud (`2026-11-14T10:00:00.000Z`) a datetime con zona."""
    if not isinstance(valor, str):
        raise ValueError("Fecha inválida")
    fecha = datetime.fromisoformat(valor.replace("Z", "+00:00"))
    return fecha if fecha.tzinfo else fecha.replace(tzinfo=UTC)


def _carga(data: dict) -> dict:
    """La carga del evento: el único objeto del sobre (`whatsappInboundMessage`, `whatsappMessage`…)."""
    for clave, valor in data.items():
        if clave not in SOBRE and isinstance(valor, dict):
            return valor
    raise ValueError("Evento sin carga")


def _mensaje_estilo_meta(carga: dict, remitente: str, campo_numero: str) -> dict:
    """El mensaje con la forma de Cloud API (`id`, `from`, `timestamp`, `type` y su objeto): lo que el
    resto del
    bot (medios, historial, consola) ya sabe leer."""
    mensaje = {
        "id": carga["wamid"],
        campo_numero: remitente,
        "timestamp": str(int(_fecha(carga["sendTime"]).timestamp())),
        "type": carga["type"],
    }
    tipo = carga["type"]
    if isinstance(carga.get(tipo), dict):
        mensaje[tipo] = carga[tipo]
    if isinstance(carga.get("context"), dict) and carga["context"].get("id"):
        mensaje["context"] = {"id": carga["context"]["id"], "from": carga["context"].get("from")}
    return mensaje


def _texto(carga: dict) -> str:
    tipo = carga["type"]
    if tipo == "text":
        return (carga.get("text") or {}).get("body", "")
    if tipo == "interactive":
        interactivo = carga.get("interactive") or {}
        respuesta = interactivo.get("button_reply") or interactivo.get("list_reply") or {}
        return respuesta.get("title", "")
    if tipo == "button":
        return (carga.get("button") or {}).get("text", "")
    return ""


def interpretar_ycloud(data: dict) -> tuple[list[Entrada], list[dict], list[Eco]]:
    """Un evento de YCloud -> (mensajes entrantes, acuses, ecos). Lo desconocido da listas vacías.

    Un acuse puede traer `cuenta_externa=None` (YCloud no siempre repite el número del negocio en la
    actualización): lo completa el endpoint con el envío que lo originó."""
    tipo = data.get("type")
    if tipo == "whatsapp.inbound_message.received":
        carga = _carga(data)
        if not carga.get("from"):
            return [], [], []  # solo BSUID, sin teléfono: el bot no tiene a quién contestar
        remitente = solo_digitos(carga["from"])
        perfil = (carga.get("customerProfile") or {}).get("name")
        entrada = Entrada(
            cuenta_externa=solo_digitos(carga["to"]),
            provider_message_id=carga["wamid"],
            remitente=remitente,
            tipo=carga["type"],
            texto=_texto(carga),
            timestamp=_fecha(carga["sendTime"]),
            contenido=_mensaje_estilo_meta(carga, remitente, "from"),
            nombre_perfil=nombre_publico(perfil) if isinstance(perfil, str) else None,
        )
        return [entrada], [], []
    if tipo == "whatsapp.message.updated":
        carga = _carga(data)
        estado = carga.get("status")
        if estado not in ESTADOS:
            return [], [], []
        referencia = carga.get("externalId")
        payload = {"status": estado, "biz_opaque_callback_data": str(referencia) if referencia else None}
        if estado == "failed":
            payload["errorCode"] = codigo_whatsapp(carga)
        marca = carga.get(CAMPO_HORA[estado]) or data.get("createTime")
        acuse = {
            "cuenta_externa": solo_digitos(carga["from"]) if carga.get("from") else None,
            "provider_id": carga["wamid"],
            "estado": estado,
            "timestamp": _fecha(marca),
            "payload": payload,
        }
        return [], [acuse], []
    if tipo == "whatsapp.smb.message.echoes":
        # Coexistencia: lo que el dueño escribió desde la app WhatsApp Business de su celular. Su forma exacta
        # no está en las páginas públicas de YCloud: se lee como los demás mensajes (`from` = el negocio,
        # `to` = la persona). Si no calza se ignora con un aviso en el registro (solo los nombres de campo) en
        # vez de responder 422: un 422 hace que YCloud reintente sin fin y puede desactivar el webhook.
        carga: dict = {}
        try:
            carga = _carga(data)
            destinatario = solo_digitos(carga["to"])
            eco = Eco(
                cuenta_externa=solo_digitos(carga["from"]),
                provider_message_id=carga["wamid"],
                destinatario=destinatario,
                tipo=carga["type"],
                texto=_texto(carga),
                timestamp=_fecha(carga["sendTime"]),
                contenido=_mensaje_estilo_meta(carga, destinatario, "to"),
            )
        except (KeyError, TypeError, ValueError, ValidationError):
            campos = sorted(carga) if carga else sorted(data)
            log.warning("eco de YCloud con forma desconocida, se ignora: campos %s", campos[:20])
            return [], [], []
        return [], [], [eco]
    return [], [], []


@router.post("/webhooks/ycloud", response_model=Ingreso)
async def recibir_ycloud(request: Request):
    chunks, length = [], 0
    async for chunk in request.stream():
        length += len(chunk)
        if length > MAX_BODY:
            raise ErrorDominio("cuerpo_excesivo", "El webhook supera 1 MiB", 413)
        chunks.append(chunk)
    raw = b"".join(chunks)
    settings = request.app.state.settings
    secreto = settings.ycloud_webhook_secret.get_secret_value()
    if not secreto:
        raise ErrorDominio("canal_no_configurado", "El canal YCloud no está configurado", 503)
    if not firma_valida(
        raw, request.headers.get("ycloud-signature", ""), secreto, settings.ycloud_tolerancia_s, time.time()
    ):
        raise ErrorDominio("firma_invalida", "Firma del canal inválida", 401)
    try:
        datos = json.loads(raw)
        if not isinstance(datos, dict):
            raise ValueError("Evento inválido")
        entradas, acuses, ecos = interpretar_ycloud(datos)
    except (ValueError, TypeError, KeyError, OverflowError, AttributeError, ValidationError):
        raise ErrorDominio("webhook_invalido", "Contenido del webhook inválido", 422) from None
    almacen = request.app.state.almacen
    # Los acuses sin número del negocio se atribuyen al envío que los originó; si no se conoce, no hay a
    # qué acusar.
    completos = []
    for acuse in acuses:
        if acuse["cuenta_externa"] is None:
            acuse["cuenta_externa"] = await run_in_threadpool(
                almacen.cuenta_de_envio_ycloud,
                acuse["provider_id"],
                acuse["payload"].get("biz_opaque_callback_data"),
            )
        if acuse["cuenta_externa"]:
            completos.append(acuse)
    if not (entradas or completos or ecos):
        return {"aceptados": 0, "duplicados": 0}
    todas = sorted(
        {e.cuenta_externa for e in entradas}
        | {a["cuenta_externa"] for a in completos}
        | {e.cuenta_externa for e in ecos}
    )
    # El webhook es de toda la cuenta de YCloud: lo de números que el bot no atiende por YCloud (otros
    # sistemas, o uno que va por Meta) se ignora con 200, sin guardar nada. Un 4xx haría que YCloud
    # reintente y pueda desactivar el endpoint, y con él los números propios.
    propias = await run_in_threadpool(almacen.cuentas_por_via, todas, "ycloud")
    if len(propias) < len(todas):
        ajenas = len(todas) - len(propias)
        log.info("ycloud.evento_ajeno_ignorado tipo=%s numeros=%d", datos.get("type"), ajenas)
    entradas = [e for e in entradas if e.cuenta_externa in propias]
    completos = [a for a in completos if a["cuenta_externa"] in propias]
    ecos = [e for e in ecos if e.cuenta_externa in propias]
    if not (entradas or completos or ecos):
        return {"aceptados": 0, "duplicados": 0}
    return await run_in_threadpool(almacen.ingresar, entradas, completos, sorted(propias), ecos, [])
