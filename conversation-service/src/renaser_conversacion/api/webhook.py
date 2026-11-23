import hashlib
import hmac
import json
import logging
from datetime import UTC, datetime

from fastapi import APIRouter, Request
from fastapi.responses import PlainTextResponse
from pydantic import ValidationError
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.esquemas import Ingreso
from renaser_conversacion.dominio.modelos import CicloCuenta, Eco, Entrada, ErrorDominio
from renaser_conversacion.portero.canales.historia import nombre_publico

router = APIRouter()
log = logging.getLogger(__name__)
MAX_BODY = 1024 * 1024
# Los estados de envío que el bot concilia. Meta agrega otros (`played` en las notas de voz, `deleted`…):
# se ignoran en vez de rechazar el aviso entero, porque un 422 hace que Meta reintente y, si se repite,
# desactive el webhook.
ESTADOS_DE_ACUSE = ("sent", "delivered", "read", "failed")


def _sin_numero(mensaje: dict, campo: str) -> bool:
    """Desde los nombres de usuario de WhatsApp (2026), Meta omite el número (`from` en un mensaje, `to` en un
    eco) cuando la persona no lo comparte, y manda solo su BSUID (`from_user_id` / `to_user_id`). El bot
    identifica a cada contacto por su número, así que ese mensaje se salta y se registra (solo los nombres de
    campo, nunca valores) en vez de rechazar el aviso entero con 422: el resto del lote sí entra y Meta no
    reintenta ni desactiva el webhook. Responder a un BSUID queda para otra tarea."""
    if mensaje.get(campo):
        return False
    log.warning(
        "mensaje de WhatsApp sin número (%s ausente), se salta: campos %s", campo, sorted(mensaje)[:15]
    )
    return True


@router.get("/webhooks/whatsapp", response_class=PlainTextResponse)
def verificar(request: Request):
    query = request.query_params
    esperado = request.app.state.settings.meta_verify_token.get_secret_value()
    if query.get("hub.mode") != "subscribe" or not hmac.compare_digest(
        query.get("hub.verify_token", ""), esperado
    ):
        raise ErrorDominio("verificacion_invalida", "Verificación del canal inválida", 403)
    return PlainTextResponse(query.get("hub.challenge", ""))


def _nombres_de_perfil(value: dict) -> dict[str, str]:
    """wa_id -> nombre de perfil de WhatsApp (`contacts[].profile.name`). Un `contacts` ausente o mal
    formado da un mapa vacío: el nombre es un dato de más y nunca hace fallar el ingreso."""
    nombres = {}
    try:
        for contacto in value.get("contacts") or []:
            nombre = nombre_publico(contacto["profile"]["name"])
            if nombre and isinstance(contacto["wa_id"], str):
                nombres[contacto["wa_id"]] = nombre
    except (AttributeError, KeyError, TypeError):
        pass
    return nombres


def interpretar(data: dict) -> tuple[list[Entrada], list[dict], list[str]]:
    entradas, acuses, cuentas = [], [], []
    if data.get("object") != "whatsapp_business_account" or not isinstance(data.get("entry"), list):
        raise ValueError("Objeto del webhook inválido")
    for entry in data["entry"]:
        for change in entry.get("changes") or []:
            if change["field"] != "messages":
                continue
            value = change["value"]
            cuenta = value["metadata"]["phone_number_id"]
            cuentas.append(cuenta)
            perfiles = _nombres_de_perfil(value)
            for message in value.get("messages", []):
                if _sin_numero(message, "from"):
                    continue
                tipo = message["type"]
                texto = message.get("text", {}).get("body", "") if tipo == "text" else ""
                if tipo == "interactive":
                    interactivo = message.get("interactive", {})
                    respuesta = interactivo.get("button_reply") or interactivo.get("list_reply") or {}
                    texto = respuesta.get("title", "")
                elif tipo == "button":
                    texto = message.get("button", {}).get("text", "")
                entradas.append(
                    Entrada(
                        cuenta_externa=cuenta,
                        provider_message_id=message["id"],
                        remitente=message["from"],
                        tipo=tipo,
                        texto=texto,
                        timestamp=datetime.fromtimestamp(int(message["timestamp"]), UTC),
                        contenido=message,
                        nombre_perfil=perfiles.get(message["from"]),
                    )
                )
            for status in value.get("statuses", []):
                if status["status"] not in ESTADOS_DE_ACUSE:
                    continue
                acuses.append(
                    {
                        "cuenta_externa": cuenta,
                        "provider_id": status["id"],
                        "estado": status["status"],
                        "timestamp": datetime.fromtimestamp(int(status["timestamp"]), UTC),
                        "payload": status,
                    }
                )
    return entradas, acuses, cuentas


CICLOS = {
    "ACCOUNT_OFFBOARDED": "OFFBOARDED",
    "ACCOUNT_RECONNECTED": "RECONNECTED",
    "PARTNER_REMOVED": "PARTNER_REMOVED",
}


def interpretar_avisos(data: dict) -> tuple[list[Eco], list[CicloCuenta]]:
    """Los avisos de coexistencia (spec 025): los ecos del celular del dueño (`smb_message_echoes`) y el ciclo
    de vida de la cuenta (`account_update`). `interpretar` sigue devolviendo solo mensajes y acuses.

    La cuenta de WhatsApp está en `entry[].id`, salvo en `PARTNER_REMOVED`, que la trae en
    `value.waba_info.waba_id`. Un `account_update` de otro tipo (plantillas, límites…) se ignora."""
    ecos, ciclos = [], []
    if data.get("object") != "whatsapp_business_account" or not isinstance(data.get("entry"), list):
        raise ValueError("Objeto del webhook inválido")
    for entry in data["entry"]:
        for change in entry.get("changes") or []:
            value = change["value"]
            if change["field"] == "smb_message_echoes":
                cuenta = value["metadata"]["phone_number_id"]
                for eco in value.get("message_echoes", []):
                    if _sin_numero(eco, "to"):
                        continue
                    tipo = eco["type"]
                    texto = eco.get("text", {}).get("body", "") if tipo == "text" else ""
                    ecos.append(
                        Eco(
                            cuenta_externa=cuenta,
                            provider_message_id=eco["id"],
                            destinatario=eco["to"],
                            tipo=tipo,
                            texto=texto,
                            timestamp=datetime.fromtimestamp(int(eco["timestamp"]), UTC),
                            contenido=eco,
                        )
                    )
            elif change["field"] == "account_update" and value.get("event") in CICLOS:
                evento = CICLOS[value["event"]]
                waba = (value.get("waba_info") or {}).get("waba_id") if evento == "PARTNER_REMOVED" else None
                waba = waba or entry.get("id")
                if not waba:
                    continue
                motivo = (value.get("disconnection_info") or {}).get("reason")
                ciclos.append(
                    CicloCuenta(
                        evento=evento, waba_id=str(waba), motivo=str(motivo)[:100] if motivo else None
                    )
                )
    return ecos, ciclos


def _campos(raw: bytes) -> list[str]:
    """Solo los nombres de campo y de estado del aviso, para el registro: nunca números, textos ni nombres."""
    try:
        campos = []
        for entry in json.loads(raw).get("entry") or []:
            for change in entry.get("changes") or []:
                estados = [s.get("status") for s in (change.get("value") or {}).get("statuses") or []]
                campos.append(f"{change.get('field')}{estados if estados else ''}")
        return campos[:10]
    except (ValueError, TypeError, AttributeError):
        return ["ilegible"]


@router.post("/webhooks/whatsapp", response_model=Ingreso)
async def recibir(request: Request):
    chunks, length = [], 0
    async for chunk in request.stream():
        length += len(chunk)
        if length > MAX_BODY:
            raise ErrorDominio("cuerpo_excesivo", "El webhook supera 1 MiB", 413)
        chunks.append(chunk)
    raw = b"".join(chunks)
    secret = request.app.state.settings.meta_app_secret.get_secret_value().encode()
    firma = "sha256=" + hmac.new(secret, raw, hashlib.sha256).hexdigest()
    if not hmac.compare_digest(request.headers.get("x-hub-signature-256", ""), firma):
        raise ErrorDominio("firma_invalida", "Firma del canal inválida", 401)
    try:
        datos = json.loads(raw)
        entradas, acuses, cuentas = interpretar(datos)
        ecos, ciclos = interpretar_avisos(datos)
    except (ValueError, TypeError, KeyError, OverflowError, AttributeError, ValidationError) as error:
        log.warning("webhook de WhatsApp rechazado (%s): campos %s", type(error).__name__, _campos(raw))
        raise ErrorDominio("webhook_invalido", "Contenido del webhook inválido", 422) from None
    # El retorno solo ocurre después del commit. No se usa BackgroundTasks para ingreso durable.
    return await run_in_threadpool(
        request.app.state.almacen.ingresar, entradas, acuses, cuentas, ecos, ciclos
    )
