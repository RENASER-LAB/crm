"""T019: sin código, la campaña se elige sin adivinar: la única posible, el texto que nombra el evento o
«¿Sobre cuál evento?» con una referencia por campaña."""

from datetime import timedelta

import pytest
from recorridos_util import CODIGO_A, CODIGO_B, Mundo, botones, gratuita

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.dominio import recorridos
from renaser_conversacion.settings import Settings

CODIGOS = ["abcd2345", "bcde3456", "cdef4567", "defg5678", "efgh6789", "fghj7890"]


def coordinador():
    return Coordinador(Settings(_env_file=None, environment="test"))


@pytest.fixture
def mundo(almacen, cuenta):
    return Mundo(almacen, cuenta, coordinador=coordinador())


def campanas_numeradas(mundo, n, ciudades=None):
    """n campañas con recorrido, una por ciudad y con fechas distintas, codificadas sin i, l, o, u."""
    codigos = [f"{i:02d}" + "kmnpqrst"[(i // 8) % 8] + "kmnpqrst"[i % 8] + "2345" for i in range(n)]
    ciudades = ciudades or [f"Ciudad{chr(65 + i)}" for i in range(n)]
    return [
        mundo.campana(c, gratuita(), ciudad=ciudades[i], fecha=mundo.fecha + timedelta(days=i))
        for i, c in enumerate(codigos)
    ]


async def test_con_dos_campanas_y_un_saludo_pregunta_sobre_cual_evento_con_un_boton_por_campana(mundo):
    a = mundo.campana(CODIGO_A, gratuita(), ciudad="Arequipa")
    b = mundo.campana(CODIGO_B, gratuita(), ciudad="Lima")
    propuesta = await mundo.decir("hola")
    assert propuesta.respuesta.startswith(recorridos.SOBRE_CUAL)
    assert {i for i, _ in botones(propuesta)} == {f"rec:{a}", f"rec:{b}"}
    assert {t for _, t in botones(propuesta)} == {"Arequipa", "Lima"}
    assert mundo.recorridos() == []  # preguntar no abre nada


async def test_tocar_el_boton_de_la_campana_la_abre_y_manda_su_primer_paso(mundo):
    a = mundo.campana(CODIGO_A, gratuita(), ciudad="Arequipa")
    mundo.campana(CODIGO_B, gratuita(), ciudad="Lima")
    await mundo.decir("hola")
    propuesta = await mundo.decir(boton=f"rec:{a}")
    [r] = mundo.recorridos()
    assert (r["campana_id"], r["paso"], r["abierto"]) == (a, "bienvenida", True)
    assert propuesta.motivo.startswith(f"recorrido:{a}:1:bienvenida")


async def test_si_el_texto_nombra_el_evento_responde_sobre_ese_sin_preguntar(mundo):
    mundo.campana(CODIGO_A, gratuita(), ciudad="Arequipa")
    b = mundo.campana(CODIGO_B, gratuita(), ciudad="Lima")
    propuesta = await mundo.decir("quiero info de lo de Lima")
    assert propuesta.motivo.startswith(f"recorrido:{b}:1:bienvenida")
    assert [r["campana_id"] for r in mundo.recorridos()] == [b]


async def test_responder_a_la_pregunta_con_palabras_tambien_elige(mundo):
    mundo.campana(CODIGO_A, gratuita(), ciudad="Arequipa")
    b = mundo.campana(CODIGO_B, gratuita(), ciudad="Lima")
    await mundo.decir("hola")
    propuesta = await mundo.decir("el de Lima")
    assert propuesta.motivo.startswith(f"recorrido:{b}:1:bienvenida")


async def test_si_no_se_entiende_cual_se_vuelve_a_preguntar(mundo):
    mundo.campana(CODIGO_A, gratuita(), ciudad="Arequipa")
    mundo.campana(CODIGO_B, gratuita(), ciudad="Lima")
    await mundo.decir("hola")
    propuesta = await mundo.decir("no sé")
    assert propuesta.respuesta.startswith(recorridos.SOBRE_CUAL)


async def test_con_una_sola_campana_posible_se_usa_esa(mundo):
    a = mundo.campana(CODIGO_A, gratuita())
    mundo.campana(CODIGO_B, None)  # publicada pero sin recorrido: no cuenta
    propuesta = await mundo.decir("hola")
    assert propuesta.motivo.startswith(f"recorrido:{a}:1:bienvenida")


async def test_sin_ninguna_campana_con_recorrido_todo_sigue_como_hoy(mundo):
    mundo.campana(CODIGO_A, None)
    assert await mundo.decir("hola") is None
    assert mundo.recorridos() == []


async def test_dos_campanas_del_mismo_evento_en_la_misma_ciudad_se_distinguen_por_fecha(mundo):
    mundo.campana(CODIGO_A, gratuita(), ciudad="Lima", fecha=mundo.fecha)
    mundo.campana(CODIGO_B, gratuita(), ciudad="Lima", fecha=mundo.fecha + timedelta(days=7))
    propuesta = await mundo.decir("hola")
    filas = propuesta.contenido.rows  # los títulos serían iguales: va en lista con la fecha
    assert filas is not None and len({f.description for f in filas}) == 2
    assert all("Lima" in f.description for f in filas)
    primera = recorridos._fechas_texto([mundo.fecha])
    assert filas[0].description.endswith(primera)  # la más próxima primero


async def test_cuatro_campanas_van_en_lista_y_tocar_una_fila_la_abre(mundo):
    ids = campanas_numeradas(mundo, 4)
    propuesta = await mundo.decir("hola")
    assert propuesta.contenido.rows and len(propuesta.contenido.rows) == 4
    assert propuesta.contenido.button_text
    await mundo.decir(boton=f"rec:{ids[2]}")
    assert [r["campana_id"] for r in mundo.recorridos()] == [ids[2]]


async def test_mas_de_diez_campanas_muestran_nueve_y_otro_evento(mundo):
    campanas_numeradas(mundo, 12)
    propuesta = await mundo.decir("hola")
    filas = propuesta.contenido.rows
    assert len(filas) == 10 and filas[-1].title == recorridos.OTRO_EVENTO
    assert filas[-1].id == "menu:persona"  # «Otro evento» pasa a una persona por el menú de siempre
    assert all(f.id.startswith("rec:") for f in filas[:-1])


async def test_otro_evento_no_lo_toma_el_motor_y_sigue_la_cadena(mundo):
    campanas_numeradas(mundo, 12)
    await mundo.decir("hola")
    assert await mundo.decir(boton="menu:persona") is None


async def test_las_campanas_de_recorridos_previos_van_primero(mundo):
    a = mundo.campana(CODIGO_A, gratuita(), ciudad="Arequipa", fecha=mundo.fecha + timedelta(days=9))
    mundo.campana(CODIGO_B, gratuita(), ciudad="Lima", fecha=mundo.fecha)
    await mundo.decir(f"Hola (c:{CODIGO_A})")  # ya habló de Arequipa, que es más lejana
    with mundo.almacen.conexion() as conn:
        conn.execute(
            "UPDATE recorrido SET abierto=false,motivo_cierre='CAMBIO_DE_CAMPANA',revision=revision+1"
        )
    propuesta = await mundo.decir("hola")
    assert botones(propuesta)[0][0] == f"rec:{a}"


async def test_lo_que_la_persona_termino_no_se_vuelve_a_ofrecer(mundo):
    a = mundo.campana(CODIGO_A, gratuita(), ciudad="Arequipa")
    mundo.campana(CODIGO_B, gratuita(), ciudad="Lima")
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    with mundo.almacen.conexion() as conn:
        conn.execute("UPDATE recorrido SET abierto=false,motivo_cierre='TERMINADO',revision=revision+1")
    propuesta = await mundo.decir("hola")
    assert propuesta.motivo.startswith("recorrido:") and not propuesta.motivo.startswith(f"recorrido:{a}")


async def test_un_boton_de_una_campana_que_ya_no_tiene_recorrido_pregunta_de_nuevo(mundo):
    a = mundo.campana(CODIGO_A, gratuita(), ciudad="Arequipa")
    mundo.campana(CODIGO_B, gratuita(), ciudad="Lima")
    await mundo.decir("hola")
    with mundo.almacen.conexion() as conn:
        conn.execute("UPDATE recorrido_version SET vigente=false WHERE campana_id=%s", (a,))
    propuesta = await mundo.decir(boton=f"rec:{a}")
    assert propuesta.respuesta.startswith(recorridos.SOBRE_CUAL) or propuesta.motivo.startswith("recorrido:")
    assert all(r["campana_id"] != a for r in mundo.recorridos())


async def test_quien_viene_de_una_red_social_sigue_en_la_captacion(mundo):
    mundo.campana(CODIGO_A, gratuita())
    mundo.campana(CODIGO_B, gratuita(), ciudad="Lima")
    assert await mundo.decir("Hola, soy Natalia y vengo de Instagram") is None
