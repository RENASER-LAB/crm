"""G7 (spec 044): la entrega del testimonio cumple el contrato del CRM, que no admite claves nulas."""

import json
from uuid import uuid4

import httpx
import pytest
from pydantic import SecretStr

from renaser_conversacion.infraestructura.crm import ClienteCRM
from renaser_conversacion.infraestructura.crm_testimonios import CrmTestimonios

CUENTA = uuid4()


def crm_http(manejador):
    return ClienteCRM(
        "https://crm.invalid",
        SecretStr("credencial-ficticia"),
        frozenset({CUENTA}),
        transport=httpx.MockTransport(manejador),
    )


@pytest.mark.asyncio
async def test_una_entrega_con_campos_vacios_no_los_manda_como_nulos():
    """El CRM lee `campana_id` y `nombre_publico` como texto si la clave está: un `null` da 422."""
    vistos = []

    def manejador(request):
        vistos.append(json.loads(request.content))
        return httpx.Response(201, json={"id": str(uuid4()), "estado": "RESUMEN"})

    cuerpo = {
        "tipo": "PERMISO",
        "account_id": str(CUENTA),
        "conversacion_ref": "c-1",
        "referencia": "leccion:3",
        "campana_id": None,
        "nombre_publico": None,
        "permiso": "ANONIMO",
    }
    await CrmTestimonios(crm_http(manejador)).registrar(cuerpo, "testimonio:p:PERMISO")
    assert None not in vistos[0].values()
    assert vistos[0]["permiso"] == "ANONIMO" and vistos[0]["referencia"] == "leccion:3"
