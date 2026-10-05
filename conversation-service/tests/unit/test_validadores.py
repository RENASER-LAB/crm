import pytest
from pydantic_ai.models.test import TestModel

from renaser_conversacion.agentes.coordinador import Coordinador, MotorPydantic
from renaser_conversacion.agentes.validadores import validar
from renaser_conversacion.dominio.modelos import DatoCaptado, Propuesta
from renaser_conversacion.settings import Settings


def test_propuesta_maliciosa_no_se_convierte_en_hecho():
    propuesta = Propuesta(
        respuesta="Tu inscripción está confirmada y cuesta 12 soles",
        fuentes=["inventada"],
        datos=[DatoCaptado(campo="nombre", valor="Ana", evidencia="Mi hermana se llama Ana")],
    )
    resultado = validar(propuesta, {"entradas": [{"texto": "Mi hermana se llama Ana"}], "publicaciones": []})
    assert resultado.derivar and not resultado.datos
    assert "12" not in resultado.respuesta


def test_declaracion_compuesta_pide_aclaracion_sin_capturar_nombre_incorrecto():
    texto = "Me llamo Rosa y vivo en Lima"
    propuesta = Propuesta(
        respuesta="capturado",
        datos=[DatoCaptado(campo="nombre", valor="Rosa y vivo en Lima", evidencia=texto)],
    )
    resultado = validar(propuesta, {"entradas": [{"texto": texto}], "publicaciones": []})
    assert not resultado.datos and not resultado.derivar
    assert resultado.motivo == "dato_ambiguo"


@pytest.mark.asyncio
async def test_sdk_tipado_no_da_autoridad_a_texto_del_modelo():
    settings = Settings(environment="test")
    motor = MotorPydantic(TestModel(custom_output_args={"respuesta": "inscripción confirmada"}), settings)
    resultado = await Coordinador(settings, motor).responder(
        {"entradas": [], "publicaciones": [], "historial": []}
    )
    assert resultado.derivar
    assert "inscripción confirmada" not in resultado.respuesta
