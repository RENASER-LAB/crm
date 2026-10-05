"""Contrato del cliente para la imagen QR privada: GET autorizado, bytes verificados, nunca URL."""

import base64
import hashlib
from uuid import uuid4

import httpx
import pytest
from test_cliente_crm import cliente, solicitud

from renaser_conversacion.dominio.modelos import ErrorDominio

PNG = b"\x89PNG\r\n\x1a\n" + b"qr-ficticio"


def cuerpo(op, datos=PNG, **cambios):
    item = {
        "ticket_id": str(uuid4()),
        "dia_id": str(uuid4()),
        "media_type": "image/png",
        "sha256": hashlib.sha256(datos).hexdigest(),
        "contenido_base64": base64.b64encode(datos).decode(),
    }
    data = {
        "operation_id": str(op.operation_id),
        "registro_id": str(op.operation.registro_id),
        "business_version": 2,
        "items": [item],
    }
    return data | cambios


@pytest.mark.asyncio
async def test_entradas_qr_usa_ruta_autorizada_y_verifica_bytes():
    op, vistos = solicitud(), []

    def handler(request):
        vistos.append(request)
        return httpx.Response(200, json=cuerpo(op))

    async with cliente(op, handler) as crm:
        entradas = await crm.entradas_qr(op)
    assert entradas.items[0].png() == PNG
    request = vistos[0]
    assert request.method == "GET"
    assert request.url.path == f"/api/integraciones/conversacion/v1/operaciones/{op.operation_id}/entradas"
    assert request.url.params["account_id"] == str(op.subject_ref.account_id)
    assert request.headers["Authorization"] == "Bearer credencial-ficticia"


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "variante",
    ["hash", "no_png", "otra_operacion", "otro_registro", "url_extra", "base64"],
)
async def test_entradas_qr_fuera_de_contrato_se_rechazan(variante):
    op = solicitud()
    data = cuerpo(op)
    item = data["items"][0]
    if variante == "hash":
        item["sha256"] = "0" * 64
    elif variante == "no_png":
        otro = b"GIF89a-no-es-png"
        item |= {
            "sha256": hashlib.sha256(otro).hexdigest(),
            "contenido_base64": base64.b64encode(otro).decode(),
        }
    elif variante == "otra_operacion":
        data["operation_id"] = str(solicitud().operation_id)
    elif variante == "otro_registro":
        data["registro_id"] = str(uuid4())
    elif variante == "url_extra":
        item["url"] = "https://cdn.invalid/qr.png"
    else:
        item["contenido_base64"] = "no es base64!!"

    async with cliente(op, lambda request: httpx.Response(200, json=data)) as crm:
        with pytest.raises(ErrorDominio) as error:
            await crm.entradas_qr(op)
    assert error.value.code == "crm_protocolo_invalido" and not error.value.retryable


@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("status", "codigo", "reintentable"),
    [(404, "crm_adaptador_ausente", True), (503, "crm_temporal", True), (409, "crm_rechazo", False)],
)
async def test_entradas_qr_errores_remotos(status, codigo, reintentable):
    op = solicitud()
    async with cliente(op, lambda request: httpx.Response(status)) as crm:
        with pytest.raises(ErrorDominio) as error:
            await crm.entradas_qr(op)
    assert error.value.code == codigo and error.value.retryable is reintentable


@pytest.mark.asyncio
async def test_entradas_qr_solo_para_operaciones_que_entregan_entrada():
    op = solicitud()
    op = op.model_copy(
        update={"operation": op.operation.model_copy(update={"type": "CANCELAR_PARTICIPACION"})}
    )

    def handler(request):
        pytest.fail("No se consulta el CRM")

    async with cliente(op, handler) as crm:
        with pytest.raises(ErrorDominio) as error:
            await crm.entradas_qr(op)
    assert error.value.code == "qr_no_aplicable"
