"""Barreras de /agent/redactar-flyer (specs/003, T020). Funciones puras: sin modelo ni red."""
from datetime import date

import pytest

from event_agent.agents.redactar_flyer import guards
from event_agent.agents.redactar_flyer.modelo import FlyerModelo
from event_agent.schemas import RedactarFlyerRequest

BUENO = dict(
    antetitulo="SESIÓN PRIVADA",
    titular="Resuelves lo de todos",
    titular_acento="y lo tuyo sigue esperando",
    bajada="Una tarde para mirar tus prioridades con calma.",
    pregunta="¿Cuándo fue la última vez que pensaste en ti?",
    etiquetas=["MENTE", "EMOCIÓN", "RUMBO"],
    puntos=["Tus tres prioridades, claras y por escrito", "Un primer paso que puedes dar mañana"],
    accion="RESERVA TU LUGAR",
    pie="Escríbenos por WhatsApp",
    nota_margen="Lo que nadie te pregunta",
    foto_ideal="Retrato de medio cuerpo, mirando a cámara, con luz natural.",
    sin_caso=False,
)


def peticion(angulo="ESPEJO", info=("Dura cuatro horas.", "Trabajamos tres prioridades por persona."), sede="Auditorio Umacollo"):
    return RedactarFlyerRequest.model_validate({
        "angulo": angulo,
        "evento": {"nombre": "Dirige tu Vida", "info": list(info)},
        "dias": [{"fecha": date(2026, 10, 10).isoformat(), "inicio": "17:00", "sede": sede}],
        "marca": {"nombre": "RENASER"},
        "ponente": "Ana Torres",
        "titularMaxPalabras": 8,
    })


def modelo(**cambios):
    return FlyerModelo(**{**BUENO, **cambios})


def codigos(m, req=None):
    return [f.codigo for f in guards.revisar(m, req or peticion())]


def test_un_texto_bueno_pasa():
    assert codigos(modelo()) == []


@pytest.mark.parametrize("cambio", [
    {"titular": "Resuelves lo de todos!"},
    {"bajada": "¡Una tarde para ti."},
])
def test_ninguna_exclamacion(cambio):
    assert "exclamacion" in codigos(modelo(**cambio))


@pytest.mark.parametrize("texto, sale", [
    ("Un taller con IA para tu vida", True),
    ("Lo que dice la inteligencia artificial", True),
    ("Escrito con ChatGPT", True),
    ("Tu familia y tus días", False),
    ("Una vía para avanzar", False),
])
def test_ninguna_mencion_a_la_ia(texto, sale):
    assert ("menciona_ia" in codigos(modelo(bajada=texto))) is sale


@pytest.mark.parametrize("pie", [
    "Llama al 987 654 321", "Entra a renaser.pe", "Escribe a hola@renaser.pe", "Síguenos en @renaser", "Escanea el QR",
    "https://renaser.pe/registro",
])
def test_ningun_contacto(pie):
    assert "contacto" in codigos(modelo(pie=pie))


@pytest.mark.parametrize("bajada, sale", [
    ("Te esperamos el sábado 10.", True),
    ("El 10 de octubre, en tu ciudad.", True),
    ("Empezamos a las 17:00 en punto.", True),
    ("Desde las 5 pm, una tarde para ti.", True),
    ("Para un martes cualquiera, no para siempre.", False),
])
def test_ninguna_fecha_ni_hora(bajada, sale):
    assert ("fecha_u_hora" in codigos(modelo(bajada=bajada))) is sale


def test_ninguna_sede_aunque_cambien_tildes_y_mayusculas():
    assert "sede" in codigos(modelo(bajada="Te esperamos en el AUDITORIO UMÁCOLLO."))
    assert "sede" not in codigos(modelo(bajada="Te esperamos en un auditorio cercano."))


def test_ninguna_cifra_que_no_este_en_la_informacion():
    assert "cifra_inventada" in codigos(modelo(puntos=["Un plan para 90 días"]))
    req = peticion(info=("Al final te llevas un plan para 90 días.",))
    assert "cifra_inventada" not in codigos(modelo(puntos=["Un plan para 90 días"]), req)


@pytest.mark.parametrize("cambio, codigo", [
    ({"titular": "x" * 46}, "largo_titular"),
    ({"titular_acento": " "}, "falta_titularAcento"),
    ({"antetitulo": "SESIÓN"}, "palabras_antetitulo"),
    ({"bajada": "x" * 101}, "largo_bajada"),
    ({"pregunta": "x" * 71}, "largo_pregunta"),
    ({"etiquetas": ["MENTE", "CON CALMA"]}, "etiqueta_palabras"),
    ({"etiquetas": ["A", "B", "C", "D", "E"]}, "etiquetas"),
    ({"puntos": ["Uno", "Dos", "Tres"]}, "puntos"),
    ({"puntos": ["x" * 47]}, "largo_punto"),
    ({"accion": "x" * 31}, "largo_accion"),
    ({"pie": "x" * 61}, "largo_pie"),
    ({"nota_margen": "Muy corta"}, "palabras_nota"),
])
def test_limites_de_fr_002(cambio, codigo):
    assert codigo in codigos(modelo(**cambio))


def test_el_caso_sin_informacion_no_tiene_caso_y_no_deja_pasar_un_testimonio():
    req = peticion(angulo="CASO", info=())
    m = modelo(bajada="«Cambié mi vida en una tarde», nos cuenta Rosa.")
    assert guards.sin_caso(m, req) is True
    assert "testimonio_sin_caso" in codigos(m, req)


def test_el_caso_con_caso_puede_citar_y_otros_angulos_nunca_tienen_sin_caso():
    req = peticion(angulo="CASO", info=("Rosa llegó sin rumbo y hoy dirige su propio taller.",))
    m = modelo(bajada="«Hoy dirijo mi propio taller»", sin_caso=False)
    assert guards.sin_caso(m, req) is False
    assert "testimonio_sin_caso" not in codigos(m, req)
    assert guards.sin_caso(modelo(sin_caso=True), peticion(angulo="ESPEJO")) is False


def test_el_contenido_sale_limpio_con_los_nombres_del_contrato():
    c = guards.contenido(modelo(titular="  Resuelves   lo de todos ", pregunta="  ", etiquetas=[" ", "MENTE"]))
    assert c.titular == "Resuelves lo de todos"
    assert c.titularAcento == "y lo tuyo sigue esperando"
    assert c.pregunta is None
    assert c.etiquetas == ["MENTE"]
    assert c.notaMargen == "Lo que nadie te pregunta"


def test_palabras_del_titular_entero():
    assert guards.palabras_titular(modelo()) == 4 + 5


def test_sin_nombre_de_evento_no_se_llama_al_modelo():
    req = peticion().model_copy(update={"evento": peticion().evento.model_copy(update={"nombre": "  "})})
    assert guards.entrada(req) == "sin_evento"
    assert guards.entrada(peticion()) is None
