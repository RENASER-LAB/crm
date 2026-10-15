"""Dentro de un recorrido abierto, la pregunta por un dato publicado (precio, fecha, lugar) se responde con
el dato de la campaña y se retoma el paso; nunca cae en el «Te leo…» genérico ni lo redacta la IA."""

import pytest
from recorridos_util import CODIGO_A, Mundo, botones, gratuita, pagada

from renaser_conversacion.dominio import recorridos


@pytest.fixture
def mundo(almacen, cuenta):
    return Mundo(almacen, cuenta)  # sin coordinador: ninguna opción se elige por texto


@pytest.mark.parametrize("pregunta", ["¿Cuánto cuesta?", "precio", "cuanto es", "¿Cuál es el valor?"])
async def test_pago_responde_el_precio_publicado_y_retoma_el_paso(mundo, pregunta):
    campana = mundo.campana(definicion=pagada(), acceso="PAGO", precio="150.00", moneda="PEN")
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    propuesta = await mundo.decir(pregunta)
    assert not propuesta.derivar
    assert propuesta.respuesta == "💳 Precio: S/ 150\n\nHola, te cuento de Taller de liderazgo."
    assert botones(propuesta) == [(f"paso:{campana}:1:bienvenida:o1", "Ver condiciones")]
    assert mundo.recorridos()[0]["paso"] == "bienvenida"  # no mueve el recorrido


async def test_pago_sin_precio_publicado_deriva(mundo):
    mundo.campana(definicion=pagada(), acceso="PAGO")
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    propuesta = await mundo.decir("¿Cuánto cuesta?")
    assert propuesta.derivar and propuesta.respuesta == recorridos.SIN_DATO


async def test_gratis_dice_que_es_gratis(mundo):
    mundo.campana(definicion=gratuita(), acceso="GRATIS")
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    propuesta = await mundo.decir("¿Cuánto cuesta?")
    assert propuesta.respuesta.startswith(recorridos.GRATUITA)
    assert not propuesta.derivar


async def test_fecha_y_lugar_salen_del_evento_publicado(mundo):
    mundo.campana(definicion=pagada(), acceso="PAGO", precio="150")
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    assert "Hotel Ficticio" in (await mundo.decir("¿Dónde es?")).respuesta
    assert "📅 Fecha" in (await mundo.decir("¿Cuándo es?")).respuesta


async def test_dondepago_no_es_una_pregunta_por_el_lugar(mundo):
    mundo.campana(definicion=pagada(), acceso="PAGO", precio="150")
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    assert await mundo.decir("¿dónde pago?") is None


def test_reconoce_las_variantes():
    f = recorridos.dato_preguntado
    assert f("¿Cuánto cuesta?") == "precio" and f("Cuánto vale") == "precio" and f("el costo?") == "precio"
    assert f("a qué hora empieza") == "fecha" and f("¿Cuál es la dirección?") == "lugar"
    assert f("quiero inscribirme") is None and f("x" * 200 + " precio") is None
