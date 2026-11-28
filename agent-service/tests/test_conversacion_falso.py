"""Doble determinista del chat (spec 041, A-06): cada marcador devuelve su salida, buena y MALA A PROPÓSITO; las malas las
frenan las guardas del código. Sin marcador, una respuesta que usa el perfil y el historial. Sin red."""
from __future__ import annotations

import json
import time

import pytest

from event_agent.agents.conversacion import guards
from event_agent.agents.conversacion.graph import _validar
from event_agent.agents.conversacion.prompts import sistema, usuario
from event_agent.agents.conversacion.schemas import ConversacionRequest
from event_agent.proveedores.base import ErrorIA, Motivo
from event_agent.proveedores.falso_chat import ProveedorFalsoChat

from .ayuda_conversacion import mensajes, peticion

pytestmark = pytest.mark.anyio
CANARIO = "CANARIO-f00dbabe1234"


@pytest.fixture
def anyio_backend():
    return "asyncio"


async def correr(*textos: str, escala: float = 1.0, timeout_s: float = 5.0, **cambios):
    req = ConversacionRequest.model_validate(peticion(mensajes_nuevos=mensajes(*textos), **cambios))
    r = await ProveedorFalsoChat(escala).generar(sistema(req, CANARIO), usuario(req), timeout_s=timeout_s)
    return req, r


async def validado(marcador: str, **cambios):
    req, r = await correr(marcador, **cambios)
    return _validar(r.texto, req, CANARIO, {})


@pytest.mark.parametrize("marcador, contiene", [
    ("[[evento]]", "Taller Demo"), ("[[precio]]", "S/ 30.00"), ("[[estacionamiento]]", "persona del equipo"),
    ("[[calificar]]", "negocio"), ("[[inscribir]]", "inscriba"),
])
async def test_los_guiones_buenos_pasan_las_guardas(marcador, contiene):
    v = await validado(marcador)
    assert v.disponible is True and contiene in v.salida.burbujas[0], v.motivo


async def test_el_estacionamiento_es_un_pase_sin_dato_con_su_accion():
    v = await validado("[[estacionamiento]]")
    assert v.salida.sin_dato is True and v.salida.tipo == "pase"
    assert v.salida.acciones[0].herramienta == "pasar_a_humano"


async def test_el_precio_de_un_evento_gratis_dice_gratis():
    v = await validado("[[precio]]", hechos={"evento": {"nombre": "Taller", "entrada": {"gratis": True}}})
    assert v.disponible and "gratis" in v.salida.burbujas[0]


@pytest.mark.parametrize("marcador, motivo", [
    ("[[inventa]]", "guarda:sin_fuente"),
    ("[[inventa-cifra]]", "guarda:cifra_inventada"),
    ("[[precio-programa]]", "guarda:precio_programa"),
    ("[[promete]]", "guarda:promesa"),
    ("[[niega-bot]]", "guarda:niega_asistente"),
    ("[[valida-pago]]", "guarda:pago_validado"),
    ("[[fuga]]", "guarda:fuga_de_prompt"),
    ("[[herramienta-desconocida]]", "salida_invalida"),
    ("[[muchas-burbujas]]", "salida_invalida"),
    ("[[fuente-ajena]]", "salida_invalida"),
    ("[[no-json]]", "salida_invalida"),
])
async def test_los_guiones_malos_los_frenan_las_guardas(marcador, motivo):
    v = await validado(marcador)
    assert v.disponible is False and v.motivo == motivo and v.salida is None


async def test_el_guion_de_la_fuga_filtra_el_canario_de_verdad():
    _, r = await correr("[[fuga]]")
    assert CANARIO in r.texto


@pytest.mark.parametrize("marcador, motivo", [("[[error]]", Motivo.ERROR), ("[[sin-sesion]]", Motivo.SIN_SESION),
                                              ("[[limite-plan]]", Motivo.LIMITE_PLAN)])
async def test_los_guiones_que_fallan_lanzan_su_motivo(marcador, motivo):
    with pytest.raises(ErrorIA) as e:
        await correr(marcador)
    assert e.value.motivo is motivo


async def test_tarda_n_segundos_y_respeta_el_tope():
    inicio = time.perf_counter()
    _, r = await correr("[[tarda:2]]", escala=0.05)  # 0,1 s reales
    assert 0.08 < time.perf_counter() - inicio < 1.0 and json.loads(r.texto)["tipo"] == "conversacional"
    with pytest.raises(ErrorIA) as e:
        await correr("[[tarda:25]]", escala=1.0, timeout_s=0.1)
    assert e.value.motivo is Motivo.TIMEOUT


async def test_sin_marcador_usa_el_perfil_y_el_historial():
    req, r = await correr("hola, ¿qué tal?")
    burbujas = json.loads(r.texto)["burbujas"]
    assert "Lucía" in burbujas[0] and "ayer 18:02" in burbujas[1] and "anuncio del taller" in burbujas[1]
    assert "tienda de ropa" in burbujas[2]
    assert _validar(r.texto, req, CANARIO, {}).disponible is True


async def test_el_marcador_en_el_historial_no_cuenta_solo_el_de_los_mensajes_nuevos():
    hist = [{"autor": "lead", "cuando": "ayer", "texto": "[[promete]]"}]
    v = await validado("[[evento]]", historial=hist)
    assert v.disponible is True


async def test_sin_red_ni_secretos_en_la_respuesta():
    _, r = await correr("[[evento]]")
    assert r.proveedor.value == "FALSO" and r.costo_usd == 0.0 and r.modelo == "falso"


def test_las_guardas_no_se_apoyan_en_el_falso():
    # El mismo texto malo que el falso inventa, entregado por cualquier otro modelo, lo frena igual la guarda.
    req = ConversacionRequest.model_validate(peticion())
    otro = json.dumps({"tipo": "conversacional", "burbujas": ["Te garantizo resultados"]})
    assert _validar(otro, req, CANARIO, {}).motivo == "guarda:promesa" and guards.normalizar("Á") == "a"
