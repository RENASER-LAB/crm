"""Modo `resumen_clase` (spec 044, A-01, G6): la respuesta personal cita lo que la persona dijo, y solo eso.
Sin `modo` la salida es la de la 041. Todo con el falso: sin red, sin Codex y sin clave."""
from __future__ import annotations

import json

import pytest

from event_agent.agents.conversacion import guards
from event_agent.agents.conversacion.graph import _validar
from event_agent.agents.conversacion.prompts import sistema, usuario
from event_agent.agents.conversacion.schemas import ConversacionRequest, SalidaConversacion
from event_agent.proveedores.falso_chat import ProveedorFalsoChat

from .ayuda_conversacion import mensajes, peticion

pytestmark = pytest.mark.anyio
CANARIO = "CANARIO-f00dbabe1234"
RESUMEN = "La clase me ayudó a ordenar mis ventas y por primera vez entiendo cuánto gano."
HERRAMIENTAS = ["calificar", "pasar_a_humano", "proponer_testimonio"]


@pytest.fixture
def anyio_backend():
    return "asyncio"


def resumen(texto: str = RESUMEN, **cambios) -> dict:
    return {"modo": "resumen_clase", "resumen": {"texto": texto}, "herramientas": HERRAMIENTAS, **cambios}


async def validado(marcador: str, **cambios):
    req = ConversacionRequest.model_validate(peticion(mensajes_nuevos=mensajes(marcador), **cambios))
    r = await ProveedorFalsoChat().generar(sistema(req, CANARIO), usuario(req), timeout_s=5)
    return req, r, _validar(r.texto, req, CANARIO, {})


async def test_la_respuesta_lleva_una_cita_que_es_subcadena_del_resumen():
    _, r, v = await validado("[[resumen-cita]]", **resumen())
    assert v.disponible is True, v.motivo
    cita = v.salida.burbujas[0].split("«")[1].split("»")[0]
    assert guards.normalizar(cita) in guards.normalizar(RESUMEN)


async def test_una_cita_inventada_es_disponible_false_con_guarda_cita():
    _, _, v = await validado("[[resumen-inventa]]", **resumen())
    assert v.disponible is False and v.motivo == "guarda:cita" and v.salida is None


async def test_una_cita_de_mas_de_15_palabras_tambien_falla():
    largo = " ".join(["palabra"] * 16)
    _, _, v = await validado("[[resumen-cita]]", **resumen(largo))
    assert v.disponible is False and v.motivo == "guarda:cita"


def test_el_prompt_del_modo_trae_el_resumen_como_dato_y_las_reglas_de_la_cita():
    req = ConversacionRequest.model_validate(peticion(**resumen()))
    s = sistema(req, CANARIO)
    assert "RESUMEN DE CLASE" in s and RESUMEN in s and "entre « »" in s and "15 palabras" in s
    assert "<<LEAD>>" in s.split("RESUMEN QUE CONTÓ LA PERSONA", 1)[1].split("\n\n", 1)[0]


def test_sin_modo_el_prompt_y_la_salida_son_los_de_la_041():
    normal = ConversacionRequest.model_validate(peticion())
    assert normal.modo == "normal" and normal.resumen is None
    s = sistema(normal, CANARIO)
    assert "RESUMEN DE CLASE" not in s and "proponer_testimonio" not in s


def test_la_guarda_de_cita_solo_corre_en_modo_resumen():
    salida = SalidaConversacion.model_validate(
        {"tipo": "conversacional", "burbujas": ["Dijiste «algo que nadie dijo»."]})
    assert guards.revisar(salida, ConversacionRequest.model_validate(peticion()), CANARIO) is None
    assert guards.revisar(salida, ConversacionRequest.model_validate(peticion(**resumen())), CANARIO) == "cita"


def test_el_modo_resumen_exige_el_resumen_y_el_normal_no_lo_admite():
    with pytest.raises(ValueError):
        ConversacionRequest.model_validate(peticion(modo="resumen_clase"))
    with pytest.raises(ValueError):
        ConversacionRequest.model_validate(peticion(resumen={"texto": "hola"}))


def test_un_modo_desconocido_se_rechaza():
    with pytest.raises(ValueError):
        ConversacionRequest.model_validate(peticion(**resumen(modo="otro")))


async def test_el_resumen_cuenta_como_contexto_de_las_cifras():
    req = ConversacionRequest.model_validate(peticion(**resumen("Subí mis ventas de 20 a 35 en el mes.")))
    s = SalidaConversacion.model_validate({"tipo": "conversacional", "burbujas": ["¡Qué bien, de 20 a 35!"]})
    assert guards.revisar(s, req, CANARIO) is None
    assert json.dumps(req.model_dump())  # el resumen viaja como parte de la petición
