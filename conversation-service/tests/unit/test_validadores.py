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


def test_el_catalogo_de_grupos_y_los_recorridos_no_son_una_respuesta_del_modelo():
    # Producción, 20 oct: el modelo eligió `grupos:catalogo` como fuente y la persona recibió su título,
    # «Grupos de WhatsApp (1).». Los usa el código; el modelo no los ve ni puede citarlos.
    from renaser_conversacion.agentes.coordinador import para_el_modelo

    grupos = {"id": "g", "contenido": {"type": "GRUPOS", "respuesta": "Grupos de WhatsApp (1)."}}
    recorrido = {"id": "r", "contenido": {"type": "RECORRIDO", "respuesta": "Conversación de la campaña"}}
    faq = {"id": "f", "contenido": {"type": "FAQ", "respuesta": "Abrimos a las 9."}}
    contexto = {
        "entradas": [{"texto": "Ya escribí mi nombre en el chat"}],
        "publicaciones": [grupos, recorrido, faq],
    }
    assert [p["id"] for p in para_el_modelo(contexto)["publicaciones"]] == ["f"]
    for fuente in ("g", "r"):
        resultado = validar(Propuesta(respuesta="-", fuentes=[fuente]), contexto)
        assert (
            "Grupos de WhatsApp" not in resultado.respuesta and resultado.motivo == "sin_fuente_verificable"
        )
    assert validar(Propuesta(respuesta="-", fuentes=["f"]), contexto).respuesta == "Abrimos a las 9."
