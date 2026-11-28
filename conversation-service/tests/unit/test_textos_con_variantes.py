"""G9 (spec 044, FR-36): el enlace del grupo y el pedido de ciudad tienen de 2 a 3 redacciones."""

from grupos_util import AQP, GENERAL, catalogo

from renaser_conversacion.dominio import grupos
from renaser_conversacion.dominio.grupos import SelectorTurno, catalogo_de
from renaser_conversacion.dominio.variantes import variantes_validas


def _elegir():
    publicaciones = [{"contenido": {"type": "GRUPOS", "facts": catalogo()}}]
    return SelectorTurno(catalogo_de(publicaciones), general=GENERAL).elegir()


def _eleccion(nombre="Arequipa"):
    return grupos.Eleccion("ENLACE", "https://chat.whatsapp.com/abc", nombre, "g1", "CIUDAD")


def test_cada_texto_fijo_tiene_de_2_a_3_redacciones_con_los_mismos_hechos():
    for textos in (
        grupos.ENLACES,
        grupos.ENLACES_GENERAL,
        grupos.PIDE_CIUDAD_VARIANTES,
        grupos.PIDE_GRUPO_VARIANTES,
    ):
        assert 2 <= len(textos) <= 3 and variantes_validas(list(textos))


def test_sin_semilla_sale_la_redaccion_de_siempre():
    assert grupos.texto_enlace(_eleccion()) == grupos.ENLACE.format(
        nombre="Arequipa", enlace="https://chat.whatsapp.com/abc"
    )
    assert grupos.pregunta_ciudad(_elegir()).respuesta.endswith(grupos.PIDE_CIUDAD)


def test_una_persona_recibe_siempre_la_misma_redaccion():
    salidas = {grupos.texto_enlace(_eleccion(), "persona-7") for _ in range(20)}
    assert len(salidas) == 1


def test_personas_distintas_reciben_redacciones_distintas():
    enlaces = {grupos.texto_enlace(_eleccion(), f"persona-{i}") for i in range(40)}
    ciudades = {grupos.pregunta_ciudad(_elegir(), f"persona-{i}").respuesta for i in range(40)}
    assert len(enlaces) == len(grupos.ENLACES)
    assert len(ciudades) == len(grupos.PIDE_CIUDAD_VARIANTES)


def test_los_hechos_quedan_intactos_en_todas_las_redacciones():
    for i in range(40):
        texto = grupos.texto_enlace(_eleccion(), f"persona-{i}")
        assert "Arequipa" in texto and "https://chat.whatsapp.com/abc" in texto
        general = grupos.texto_enlace(_eleccion(""), f"persona-{i}")
        assert "https://chat.whatsapp.com/abc" in general


def test_la_pregunta_de_ciudad_de_cualquier_redaccion_se_reconoce_como_pregunta():
    # `responder` lee el último mensaje del bot con `endswith(PREGUNTAS)`: tiene que cubrir todas.
    for texto in grupos.PIDE_CIUDAD_VARIANTES:
        assert texto.endswith(grupos.PREGUNTAS)
    assert AQP  # el catálogo de ensayo existe
