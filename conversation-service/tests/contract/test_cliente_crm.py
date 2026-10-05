import asyncio
import json
from datetime import timedelta
from uuid import uuid4

import httpx
import pytest
from pydantic import SecretStr

from renaser_conversacion.dominio.contratos import (
    IdentidadResuelta,
    ResolverIdentidad,
    SolicitudOperacion,
    SujetoCanal,
)
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, digest, nuevo_id
from renaser_conversacion.infraestructura.crm import ClienteCRM


def solicitud():
    sujeto = SujetoCanal(
        account_id=nuevo_id(),
        conversation_id=nuevo_id(),
        message_id=nuevo_id(),
        interlocutor="51999999001",
        provider_message_id="ficticio",
        occurred_at=ahora(),
        evidence_hash=digest("demo"),
    )
    return SolicitudOperacion(
        operation_id=nuevo_id(),
        subject_ref=sujeto,
        vinculo_id=nuevo_id(),
        expected_version=1,
        operation={"type": "CONFIRMAR_PARTICIPACION", "registro_id": uuid4()},
        request_evidence="Confirmo",
        expires_at=ahora() + timedelta(minutes=5),
        correlation_id=nuevo_id(),
    )


def cliente(op, handler, timeout_s=2):
    return ClienteCRM(
        "https://crm.invalid",
        SecretStr("credencial-ficticia"),
        frozenset({op.subject_ref.account_id}),
        timeout_s=timeout_s,
        transport=httpx.MockTransport(handler),
    )


@pytest.mark.asyncio
async def test_respuesta_perdida_y_100_reintentos_un_solo_post():
    op, posts, aplicado = solicitud(), [], None

    def handler(request):
        nonlocal aplicado
        assert request.headers["Authorization"] == "Bearer credencial-ficticia"
        if request.method == "GET":
            return httpx.Response(200, json=aplicado) if aplicado else httpx.Response(404)
        assert request.headers["Idempotency-Key"] == str(op.operation_id)
        body = json.loads(request.content)
        assert body["operation_id"] == str(op.operation_id)
        posts.append(body)
        aplicado = {
            "operation_id": str(op.operation_id),
            "estado": "APLICADA",
            "request_hash": digest(op.model_dump(mode="json", exclude_none=True)),
            "crm_ids": {"registro_id": str(op.operation.registro_id)},
            "business_version": 2,
            "as_of": ahora().isoformat(),
        }
        raise httpx.ReadTimeout("ACK perdido", request=request)

    async with cliente(op, handler) as crm:
        for _ in range(100):
            resultado = await crm.aplicar(op)
            assert resultado.estado == "APLICADA" and resultado.business_version == 2
    assert len(posts) == 1


@pytest.mark.asyncio
async def test_crm_caido_no_confirma_y_no_reintenta_post_a_ciegas():
    op, requests = solicitud(), []

    def handler(request):
        requests.append(request.method)
        raise httpx.ConnectError("caído", request=request)

    async with cliente(op, handler) as crm:
        resultado = await crm.aplicar(op)
    assert resultado.estado == "PENDIENTE" and not resultado.crm_ids
    assert requests == ["GET"]


@pytest.mark.asyncio
async def test_peticion_caducada_no_ejecuta_negocio():
    op = solicitud().model_copy(update={"expires_at": ahora() - timedelta(seconds=1)})
    methods = []

    def handler(request):
        methods.append(request.method)
        return httpx.Response(404)

    async with cliente(op, handler) as crm:
        assert (await crm.aplicar(op)).estado == "EXPIRADA"
    assert methods == ["GET"]


@pytest.mark.asyncio
@pytest.mark.parametrize("status", [401, 403, 409, 422])
async def test_rechazo_no_se_oculta_como_aceptacion(status):
    op = solicitud()
    async with cliente(op, lambda r: httpx.Response(status, json={"message": "secreto-del-servidor"})) as crm:
        with pytest.raises(ErrorDominio) as error:
            await crm.aplicar(op)
    assert not error.value.retryable
    assert "secreto" not in str(error.value)


@pytest.mark.asyncio
async def test_cuenta_ajena_no_llama_a_la_red():
    op = solicitud()
    async with ClienteCRM(
        "https://crm.invalid",
        SecretStr("demo"),
        frozenset({nuevo_id()}),
        transport=httpx.MockTransport(lambda _: pytest.fail("No debe llamar")),
    ) as crm:
        with pytest.raises(ErrorDominio) as error:
            await crm.aplicar(op)
    assert error.value.status == 403


@pytest.mark.asyncio
async def test_resultado_de_otra_operacion_no_confirma():
    op = solicitud()
    wrong = {
        "operation_id": str(nuevo_id()),
        "estado": "APLICADA",
        "crm_ids": {"registro": str(uuid4())},
        "request_hash": digest(op.model_dump(mode="json", exclude_none=True)),
        "business_version": 1,
        "as_of": ahora().isoformat(),
    }
    async with cliente(op, lambda _: httpx.Response(200, json=wrong)) as crm:
        with pytest.raises(ErrorDominio) as error:
            await crm.aplicar(op)
    assert error.value.code == "crm_protocolo_invalido"


@pytest.mark.asyncio
async def test_identidad_de_otra_persona_no_se_acepta():
    op = solicitud()
    subject = op.subject_ref.model_dump(mode="json") | {"interlocutor": "51999999002"}
    response = {
        "estado": "VINCULADA",
        "subject_ref": subject,
        "crm_contact_id": str(uuid4()),
        "vinculo_id": str(nuevo_id()),
        "revision": 1,
    }
    async with cliente(op, lambda _: httpx.Response(200, json=response)) as crm:
        with pytest.raises(ErrorDominio):
            await crm.resolver_identidad(ResolverIdentidad(subject_ref=op.subject_ref, proposito="OPERACION"))


@pytest.mark.asyncio
async def test_redirect_no_envia_credencial_a_otro_host():
    op, requests = solicitud(), []

    def handler(request):
        requests.append(str(request.url))
        return httpx.Response(307, headers={"Location": "https://tercero.invalid"})

    async with cliente(op, handler) as crm:
        with pytest.raises(ErrorDominio):
            await crm.aplicar(op)
    assert len(requests) == 1 and "tercero" not in requests[0]


@pytest.mark.asyncio
async def test_mismo_id_con_otro_contenido_no_devuelve_resultado_anterior():
    op = solicitud()
    result = {
        "operation_id": str(op.operation_id),
        "request_hash": digest({"contenido": "otro"}),
        "estado": "APLICADA",
        "crm_ids": {"registro": str(uuid4())},
        "business_version": 1,
        "as_of": ahora().isoformat(),
    }
    async with cliente(op, lambda _: httpx.Response(200, json=result)) as crm:
        with pytest.raises(ErrorDominio) as error:
            await crm.aplicar(op)
    assert error.value.code == "idempotencia_conflicto"


def resultado(op, estado="PENDIENTE"):
    return {
        "operation_id": str(op.operation_id),
        "estado": estado,
        "request_hash": digest(op.model_dump(mode="json", exclude_none=True)),
        "as_of": ahora().isoformat(),
    }


@pytest.mark.asyncio
async def test_202_permanece_pendiente_sin_ids_comerciales():
    op, methods = solicitud(), []

    def handler(request):
        methods.append(request.method)
        return httpx.Response(404) if request.method == "GET" else httpx.Response(202, json=resultado(op))

    async with cliente(op, handler) as crm:
        response = await crm.aplicar(op)
    assert response.estado == "PENDIENTE" and not response.crm_ids and response.business_version is None
    assert methods == ["GET", "POST"]


@pytest.mark.asyncio
async def test_202_no_puede_confirmar_negocio_aunque_cuerpo_diga_aplicada():
    op = solicitud()
    body = resultado(op, "APLICADA") | {"crm_ids": {"registro": str(uuid4())}, "business_version": 2}
    async with cliente(op, lambda _: httpx.Response(202, json=body)) as crm:
        with pytest.raises(ErrorDominio) as error:
            await crm.aplicar(op)
    assert error.value.code == "crm_protocolo_invalido"


@pytest.mark.asyncio
async def test_timeout_incluye_transport_y_no_envia_post():
    op, methods = solicitud(), []

    async def handler(request):
        methods.append(request.method)
        await asyncio.sleep(1)
        pytest.fail("El deadline debe cancelar antes")

    async with cliente(op, handler, timeout_s=0.02) as crm:
        assert (await crm.aplicar(op)).estado == "PENDIENTE"
    assert methods == ["GET"]


@pytest.mark.asyncio
async def test_resultado_previo_aplicado_se_recupera_despues_del_vencimiento():
    op = solicitud().model_copy(update={"expires_at": ahora() - timedelta(seconds=1)})
    body = resultado(op, "APLICADA") | {"crm_ids": {"registro": str(uuid4())}, "business_version": 2}
    methods = []

    def handler(request):
        methods.append(request.method)
        return httpx.Response(200, json=body)

    async with cliente(op, handler) as crm:
        assert (await crm.aplicar(op)).estado == "APLICADA"
    assert methods == ["GET"]


def identidad(op, estado="VINCULADA"):
    values = {"estado": estado, "subject_ref": op.subject_ref}
    if estado == "VINCULADA":
        values |= {"crm_contact_id": uuid4(), "vinculo_id": op.vinculo_id, "revision": 1}
    return IdentidadResuelta(**values)


@pytest.mark.asyncio
@pytest.mark.parametrize("ruta", ["registros", "asistencias"])
async def test_lectura_solo_con_vinculo_verificado_y_pagina_tipificada(ruta):
    op, evento, dia = solicitud(), uuid4(), uuid4()
    verified = identidad(op)
    body = {"registro_id": str(op.operation.registro_id), "as_of": ahora().isoformat()}
    body |= (
        {"evento_id": str(evento), "estado": "CONFIRMADO", "dias": [str(dia)], "business_version": 2}
        if ruta == "registros"
        else {"dia_id": str(dia), "presente": True, "verified_at": ahora().isoformat()}
    )

    def handler(request):
        assert request.method == "GET" and request.url.path.endswith("/" + ruta)
        assert dict(request.url.params) == {
            "account_id": str(op.subject_ref.account_id),
            "vinculo_id": str(op.vinculo_id),
            "conversation_id": str(op.subject_ref.conversation_id),
            "evento_id": str(evento),
            "limit": "1",
            "cursor": "pagina-anterior",
        }
        return httpx.Response(200, json={"items": [body], "next_cursor": "pagina-siguiente"})

    async with cliente(op, handler) as crm:
        page = await getattr(crm, ruta)(verified, evento, limit=1, cursor="pagina-anterior")
    assert page["items"][0].registro_id == op.operation.registro_id
    assert page["next_cursor"] == "pagina-siguiente"


@pytest.mark.asyncio
@pytest.mark.parametrize("estado", ["NO_VINCULADA", "AMBIGUA"])
async def test_identidad_no_resuelta_no_puede_consultar_registros(estado):
    op = solicitud()
    async with cliente(op, lambda _: pytest.fail("No debe llamar a la red")) as crm:
        with pytest.raises(ErrorDominio) as error:
            await crm.registros(identidad(op, estado))
    assert error.value.code == "lectura_no_autorizada"


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "body",
    [
        {"items": [], "next_cursor": "x" * 2049},
        {"items": [{"registro_id": str(uuid4())}], "next_cursor": None},
        {"items": [], "next_cursor": None, "datos_privados": "ajenos"},
    ],
)
async def test_pagina_fuera_de_contrato_no_se_expone(body):
    op = solicitud()
    async with cliente(op, lambda _: httpx.Response(200, json=body)) as crm:
        with pytest.raises(ErrorDominio) as error:
            await crm.registros(identidad(op))
    assert error.value.code == "crm_protocolo_invalido"
