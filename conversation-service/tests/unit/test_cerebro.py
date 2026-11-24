"""El cerebro de una marca en el motor por guía (spec 038, C1): solo opciones aprobadas, nunca texto inventado."""

from renaser_conversacion.dominio.generico import ID_GUIA, cerebro_de, opciones_de, respuesta_de

CEREBRO = [
    {
        "pregunta": "¿Tiene costo?",
        "respuesta": "Es gratuito, solo debes inscribirte.",
        "palabras": ["costo", "precio"],
    },
    {"pregunta": "", "respuesta": "sin pregunta"},
    {"pregunta": "sin respuesta", "respuesta": ""},
]


def test_cerebro_de_deja_solo_preguntas_completas():
    [unica] = cerebro_de({"cerebro": CEREBRO})
    assert unica["pregunta"] == "¿Tiene costo?" and unica["palabras"] == ["costo", "precio"]


def test_sin_cerebro_no_hay_preguntas():
    assert cerebro_de({}) == [] and cerebro_de({"cerebro": None}) == []


def test_las_opciones_llevan_las_palabras_y_la_guia():
    opciones = opciones_de("Somos una marca.", cerebro_de({"cerebro": CEREBRO}))
    assert [o["id"] for o in opciones] == ["p0", ID_GUIA]
    assert "costo, precio" in opciones[0]["texto"]


def test_la_respuesta_sale_solo_de_lo_aprobado():
    preguntas = cerebro_de({"cerebro": CEREBRO})
    assert respuesta_de("p0", "Somos una marca.", preguntas) == "Es gratuito, solo debes inscribirte."
    assert respuesta_de(ID_GUIA, "Somos una marca.", preguntas) == "Somos una marca."
    assert respuesta_de("p7", "Somos una marca.", preguntas) is None
    assert respuesta_de("inventada", "Somos una marca.", preguntas) is None
