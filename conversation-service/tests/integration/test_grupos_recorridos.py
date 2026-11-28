"""Spec 013: la acción «Unirse al grupo» de los recorridos (spec 012) da el grupo de la ciudad de la
persona."""

import pytest
from grupos_util import AQP, CUSCO, FUERA, G_AQP, G_CUSCO, GENERAL, Charla, enlaces_en, opciones_de, texto_de
from recorridos_util import CODIGO_A, gratuita

from renaser_conversacion.dominio import grupos

pytestmark = pytest.mark.asyncio


def con_boton_de_grupo():
    definicion = gratuita()
    definicion["pasos"][0]["opciones"][1] = {
        "id": "o2",
        "texto": "Unirme al grupo",
        "accion": {"tipo": "UNIRSE_GRUPO"},
    }
    return definicion


@pytest.fixture
def charla(almacen, cuenta):
    c = Charla(almacen, cuenta)
    c.publicar_catalogo()
    return c


def boton(campana):
    return f"paso:{campana}:1:bienvenida:o2"


async def test_con_la_ciudad_conocida_el_boton_manda_el_grupo_de_su_ciudad_sin_preguntar(charla):
    campana = charla.campana(CODIGO_A, "Arequipa", G_AQP, definicion=con_boton_de_grupo())
    await charla.decir("quiero unirme al grupo")  # aún no hay campaña: pregunta la ciudad
    await charla.decir(boton=f"grupo:ciudad:{G_AQP}", titulo="Arequipa")
    await charla.decir(f"Hola (c:{CODIGO_A})")
    enviado = await charla.decir(boton=boton(campana), titulo="Unirme al grupo")
    assert not texto_de(enviado).endswith(grupos.PREGUNTAS)
    assert enlaces_en(enviado) == [AQP]
    assert "Este es el enlace de nuestro grupo" in texto_de(enviado)  # el texto de siempre del recorrido
    # Pedirlo con el botón es pedirlo: se manda aunque ya se le haya mandado.
    otra_vez = await charla.decir(boton=boton(campana), titulo="Unirme al grupo")
    assert enlaces_en(otra_vez) == [AQP]


async def test_ciudad_desconocida_el_boton_pregunta_y_luego_manda(charla):
    campana = charla.campana(CODIGO_A, "Cusco", G_CUSCO, definicion=con_boton_de_grupo())
    await charla.decir(f"Hola (c:{CODIGO_A})")
    pregunta = await charla.decir(boton=boton(campana), titulo="Unirme al grupo")
    assert texto_de(pregunta).endswith(grupos.PIDE_CIUDAD_VARIANTES)
    assert [t for _, t in opciones_de(pregunta)] == ["Arequipa", "Cusco", "Otra ciudad", "Fuera del Perú"]
    enviado = await charla.decir(boton=f"grupo:ciudad:{G_CUSCO}", titulo="Cusco")
    assert enlaces_en(enviado) == [CUSCO]
    assert charla.ciudades() == ["Cusco"]


async def test_la_persona_de_cusco_en_la_campana_de_arequipa_elige_cual(charla):
    campana = charla.campana(CODIGO_A, "Arequipa", G_AQP, definicion=con_boton_de_grupo())
    await charla.decir(f"Hola (c:{CODIGO_A})")
    await charla.decir(boton=boton(campana), titulo="Unirme al grupo")
    pregunta = await charla.decir("Cusco")
    assert texto_de(pregunta).endswith(grupos.MARCA_PIDE_GRUPO)
    assert [t for _, t in opciones_de(pregunta)] == ["Arequipa (el evento)", "Cusco (tu ciudad)"]
    enviado = await charla.decir(boton=f"grupo:elegir:{campana}:{G_CUSCO}", titulo="Cusco (tu ciudad)")
    assert enlaces_en(enviado) == [CUSCO]


async def test_tacna_sin_grupo_recibe_el_de_la_campana(charla):
    campana = charla.campana(CODIGO_A, "Arequipa", G_AQP, definicion=con_boton_de_grupo())
    await charla.decir(f"Hola (c:{CODIGO_A})")
    await charla.decir(boton=boton(campana), titulo="Unirme al grupo")
    enviado = await charla.decir("soy de Tacna")
    assert enlaces_en(enviado) == [AQP]


async def test_fuera_del_peru_recibe_su_grupo(charla):
    campana = charla.campana(CODIGO_A, "Arequipa", G_AQP, definicion=con_boton_de_grupo())
    await charla.decir(f"Hola (c:{CODIGO_A})")
    await charla.decir(boton=boton(campana), titulo="Unirme al grupo")
    # Vive fuera del Perú y la campaña es de Arequipa: no se supone, se pregunta.
    pregunta = await charla.decir("Vivo en Chile")
    assert [t for _, t in opciones_de(pregunta)] == [
        "Arequipa (el evento)",
        "Fuera del Perú (tu ciudad)",
    ] or len(opciones_de(pregunta)) == 2
    from grupos_util import G_FUERA

    enviado = await charla.decir(boton=f"grupo:elegir:{campana}:{G_FUERA}", titulo="Fuera del Perú")
    assert enlaces_en(enviado) == [FUERA]


async def test_campana_sin_grupo_el_boton_no_da_ninguno_ni_el_general(almacen, cuenta):
    # 23 nov 2026 (Ricardo): si la campaña no tiene grupo, el bot no entrega ninguno. Antes caía al general.
    c = Charla(almacen, cuenta)
    campana = c.campana(CODIGO_A, "Arequipa", definicion=con_boton_de_grupo())
    await c.decir(f"Hola (c:{CODIGO_A})")
    enviado = await c.decir(boton=boton(campana), titulo="Unirme al grupo")
    assert enlaces_en(enviado) == []
    assert GENERAL not in str(enviado)
