"""Herramienta `proponer_testimonio` (spec 044, A-02, G7): solo se propone cuando el resumen muestra un cambio, nunca
trae permiso ni nombre, y los datos delicados no llegan al modelo. El permiso lo da la persona, no el agente."""
from __future__ import annotations

import pytest

from event_agent.agents.conversacion.graph import _validar
from event_agent.agents.conversacion.prompts import sistema, usuario
from event_agent.agents.conversacion.schemas import HERRAMIENTAS, ConversacionRequest, SalidaConversacion
from event_agent.proveedores.falso_chat import ProveedorFalsoChat

from .ayuda_conversacion import mensajes, peticion

pytestmark = pytest.mark.anyio
CANARIO = "CANARIO-f00dbabe1234"
CON_CAMBIO = "Antes no sabía cuánto ganaba; ahora llevo mis cuentas y por fin entiendo mi negocio."
SIN_CAMBIO = "Estuvo bien la clase, la profesora habló mucho."
HERRAMIENTAS_OFRECIDAS = ["calificar", "pasar_a_humano", "proponer_testimonio"]


@pytest.fixture
def anyio_backend():
    return "asyncio"


def resumen(texto: str) -> dict:
    return {"modo": "resumen_clase", "resumen": {"texto": texto}, "herramientas": HERRAMIENTAS_OFRECIDAS}


async def validado(texto_resumen: str, marcador: str = "hola", **cambios):
    req = ConversacionRequest.model_validate(
        peticion(mensajes_nuevos=mensajes(marcador), **(resumen(texto_resumen) | cambios)))
    r = await ProveedorFalsoChat().generar(sistema(req, CANARIO), usuario(req), timeout_s=5)
    return req, _validar(r.texto, req, CANARIO, {})


def herramientas_de(v) -> list[str]:
    return [a.herramienta for a in v.salida.acciones]


def test_la_herramienta_esta_en_la_lista_cerrada():
    assert "proponer_testimonio" in HERRAMIENTAS
    assert len(HERRAMIENTAS) == 11  # las 10 de la 041 y esta


async def test_el_falso_la_propone_cuando_el_resumen_muestra_un_cambio():
    _, v = await validado(CON_CAMBIO)
    assert v.disponible is True, v.motivo
    assert herramientas_de(v) == ["proponer_testimonio"]


async def test_el_falso_no_la_propone_si_el_resumen_no_muestra_un_cambio():
    _, v = await validado(SIN_CAMBIO)
    assert v.disponible is True and herramientas_de(v) == []


async def test_nunca_trae_permiso_ni_nombre():
    _, v = await validado(CON_CAMBIO)
    assert v.salida.acciones[0].parametros == {}
    _, malo = await validado(CON_CAMBIO, "[[testimonio-con-permiso]]")
    assert malo.disponible is False and malo.motivo == "guarda:testimonio"


async def test_con_un_tema_delicado_no_se_propone():
    _, v = await validado(CON_CAMBIO, "[[testimonio-delicado]]")
    assert v.disponible is False and v.motivo == "guarda:testimonio"


def test_el_prompt_pide_proponerla_solo_con_cambio_y_sin_permiso_ni_nombre():
    s = sistema(ConversacionRequest.model_validate(peticion(**resumen(CON_CAMBIO))), CANARIO)
    assert "proponer_testimonio" in s and "cambio" in s and "permiso" in s and "nombre" in s


def test_sin_ofrecerla_en_herramientas_la_salida_se_rechaza():
    req = ConversacionRequest.model_validate(peticion(**(resumen(CON_CAMBIO) | {"herramientas": ["calificar"]})))
    salida = SalidaConversacion.model_validate({"tipo": "conversacional", "burbujas": ["Gracias"],
                                                "acciones": [{"herramienta": "proponer_testimonio"}]})
    assert salida.problema_con(req) == "una herramienta que no se ofreció"


def test_fuera_del_modo_resumen_la_herramienta_no_se_puede_ofrecer():
    with pytest.raises(ValueError):
        ConversacionRequest.model_validate(peticion(herramientas=HERRAMIENTAS_OFRECIDAS))


def test_los_datos_delicados_del_perfil_no_viajan_al_prompt_del_resumen():
    req = ConversacionRequest.model_validate(peticion(**resumen(CON_CAMBIO)))
    s = sistema(req, CANARIO)
    assert "519" not in s
