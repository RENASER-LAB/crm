"""T014: modo cerrado de la IA. Elige una opción de la lista o NINGUNA; nunca devuelve texto."""

import asyncio

import pytest
from pydantic_ai.models.test import TestModel

from renaser_conversacion.agentes.coordinador import (
    NINGUNA,
    Coordinador,
    MotorFake,
    MotorPydantic,
    elegir_por_palabras,
)
from renaser_conversacion.settings import Settings

PASO = [
    {"id": "o1", "texto": "Quiero inscribirme"},
    {"id": "o2", "texto": "Más detalles"},
    {"id": "o3", "texto": "Hablar con alguien"},
]
EVENTOS = [
    {"id": "c1", "texto": "Taller de liderazgo · Arequipa · sábado 18 de octubre"},
    {"id": "c2", "texto": "Taller de liderazgo · Lima · domingo 19 de octubre"},
]


def settings(**extra):
    return Settings(_env_file=None, environment="test", **extra)


@pytest.mark.parametrize(
    ("texto", "esperado"),
    [
        ("quiero anotarme", "o1"),
        ("Quiero inscribirme", "o1"),
        ("me apunto porfa", "o1"),
        ("más info", "o2"),
        ("necesito más detalles del evento", "o2"),
        ("quiero hablar con una persona", "o3"),
        ("Me llamo Ana Pérez", NINGUNA),  # «me llamo» no es pedir una llamada
        ("llámenme por favor", "o3"),
        ("¿hay estacionamiento cerca?", NINGUNA),
        ("hola", NINGUNA),
        ("", NINGUNA),
        ("quiero anotarme pero antes más detalles", NINGUNA),  # entre dos opciones: no se adivina
    ],
)
def test_motor_falso_elige_por_palabras_sin_adivinar(texto, esperado):
    assert elegir_por_palabras(texto, PASO) == esperado
    assert asyncio.run(MotorFake().elegir(texto, PASO)) == esperado


@pytest.mark.parametrize(
    ("texto", "esperado"),
    [
        ("lo de Arequipa", "c1"),
        ("el del sábado", "c1"),
        ("el de Lima del domingo", "c2"),
        ("taller de liderazgo", NINGUNA),  # los dos se llaman igual
        ("el de Cusco", NINGUNA),
    ],
)
def test_motor_falso_distingue_el_evento_por_ciudad_y_fecha(texto, esperado):
    assert elegir_por_palabras(texto, EVENTOS) == esperado


def coordinador(modelo, **extra):
    return Coordinador(settings(**extra), MotorPydantic(modelo, settings(**extra)))


def test_motor_pydantic_devuelve_el_id_que_elige_el_modelo():
    c = coordinador(TestModel(custom_output_args={"opcion": "o2"}))
    assert asyncio.run(c.elegir_opcion("quiero ver más", PASO)) == "o2"


@pytest.mark.parametrize("devuelto", ["NINGUNA", "o9", "Te cuento los detalles del taller", ""])
def test_cualquier_cosa_fuera_de_la_lista_es_ninguna_y_el_texto_no_pasa(devuelto):
    c = coordinador(TestModel(custom_output_args={"opcion": devuelto}))
    assert asyncio.run(c.elegir_opcion("hola", PASO)) == NINGUNA


def test_si_el_modelo_falla_el_resultado_es_ninguna():
    class Roto:
        requiere_presupuesto = False
        nombre = "roto"

        async def elegir(self, texto, opciones):
            raise RuntimeError("proveedor caído")

    assert asyncio.run(Coordinador(settings(), Roto()).elegir_opcion("hola", PASO)) == NINGUNA


def test_si_el_modelo_tarda_demasiado_el_resultado_es_ninguna():
    class Lento:
        requiere_presupuesto = False
        nombre = "lento"

        async def elegir(self, texto, opciones):
            await asyncio.sleep(60)
            return "o1"

    c = Coordinador(settings(model_timeout_s=1), Lento())
    assert asyncio.run(c.elegir_opcion("quiero anotarme", PASO)) == NINGUNA


def test_sin_modelo_o_sin_opciones_no_hay_eleccion():
    assert (
        asyncio.run(Coordinador(settings(model_mode="disabled")).elegir_opcion("anotarme", PASO)) == NINGUNA
    )
    assert asyncio.run(Coordinador(settings()).elegir_opcion("anotarme", [])) == NINGUNA

    class SinEleccion:
        requiere_presupuesto = False
        nombre = "sin"

    assert asyncio.run(Coordinador(settings(), SinEleccion()).elegir_opcion("anotarme", PASO)) == NINGUNA


def test_un_modelo_de_pago_sin_presupuesto_configurado_no_se_llama():
    llamado = []

    class DePago:
        requiere_presupuesto = True
        nombre = "pago"

        async def elegir_con_uso(self, texto, opciones):
            llamado.append(1)
            return "o1", 10

    c = Coordinador(settings(), DePago())
    assert asyncio.run(c.elegir_opcion("anotarme", PASO, ambito="a", referencia="r")) == NINGUNA
    assert llamado == []
