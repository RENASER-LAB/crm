import hashlib
import hmac
import json
from datetime import UTC, datetime

from fastapi import APIRouter, Request
from fastapi.responses import PlainTextResponse
from pydantic import ValidationError
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.esquemas import Ingreso
from renaser_conversacion.dominio.modelos import Entrada, ErrorDominio
from renaser_conversacion.portero.canales.historia import nombre_publico

router = APIRouter()
MAX_BODY = 1024 * 1024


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
        for change in entry["changes"]:
            if change["field"] != "messages":
                continue
            value = change["value"]
            cuenta = value["metadata"]["phone_number_id"]
            cuentas.append(cuenta)
            perfiles = _nombres_de_perfil(value)
            for message in value.get("messages", []):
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
                if status["status"] not in ("sent", "delivered", "read", "failed"):
                    raise ValueError("Acuse inválido")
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
        entradas, acuses, cuentas = interpretar(json.loads(raw))
    except (ValueError, TypeError, KeyError, OverflowError, AttributeError, ValidationError):
        raise ErrorDominio("webhook_invalido", "Contenido del webhook inválido", 422) from None
    # El retorno solo ocurre después del commit. No se usa BackgroundTasks para ingreso durable.
    return await run_in_threadpool(request.app.state.almacen.ingresar, entradas, acuses, cuentas)
