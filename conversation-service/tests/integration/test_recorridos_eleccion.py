"""T019 y decisión del 15 oct (R8.3, opción B): sin código, la campaña nunca se supone. Solo se ofrece una
con la que la persona ya tiene relación (recorrido previo, enlace con código en 30 días o inscripción en el
CRM): «¿Me escribes por el {evento}?», o «¿Sobre cuál evento?» con un botón por evento y «Otro evento».
Sin relación, el menú de siempre."""

from datetime import timedelta
from uuid import uuid4

import pytest
from recorridos_util import CODIGO_A, CODIGO_B, Mundo, botones, gratuita, publicar

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.dominio import recorridos
from renaser_conversacion.settings import Settings


def coordinador():
    return Coordinador(Settings(_env_file=None, environment="test"))


@pytest.fixture
def mundo(almacen, cuenta):
    return Mundo(almacen, cuenta, coordinador=coordinador())


def codigo_n(i):
    return f"{i:02d}" + "kmnpqrst"[(i // 8) % 8] + "kmnpqrst"[i % 8] + "2345"


def campanas_numeradas(mundo, n, ciudades=None):
    """n campañas con recorrido, una por ciudad y con fechas distintas, codificadas sin i, l, o, u."""
    ciudades = ciudades or [f"Ciudad{chr(65 + i)}" for i in range(n)]
    return [
        mundo.campana(codigo_n(i), gratuita(), ciudad=ciudades[i], fecha=mundo.fecha + timedelta(days=i))
        for i in range(n)
    ]


async def test_con_dos_campanas_sin_relacion_alguna_sigue_el_menu_y_no_abre_nada(mundo):
    mundo.campana(CODIGO_A, gratuita(), ciudad="Arequipa")
    mundo.campana(CODIGO_B, gratuita(), ciudad="Lima")
    assert await mundo.decir("hola") is None
    assert mundo.recorridos() == []


async def test_con_una_sola_relacion_ofrece_con_si_y_otro_evento(mundo):
    a = mundo.campana(CODIGO_A, gratuita(), ciudad="Arequipa")
    mundo.campana(CODIGO_B, gratuita(), ciudad="Lima")
    mundo.relacionar(CODIGO_A)
    propuesta = await mundo.decir("hola")
    assert propuesta.respuesta == "¿Me escribes por el Taller de liderazgo? 😊"
    assert botones(propuesta) == [(f"rec:{a}", "Sí"), ("menu:inscribir", "Otro evento")]
    assert mundo.recorridos() == []  # ofrecer no abre nada
    await mundo.decir(boton=f"rec:{a}")
    assert [r["campana_id"] for r in mundo.recorridos()] == [a]


def otro_evento_publicado(mundo, nombre="Mujeres que Crean Imperios"):
    """Un evento publicado sin recorrido, del que la persona no tiene inscripción."""
    evento_id = uuid4()
    publicar(
        mundo.almacen, mundo.cuenta["ambito"], "crm:evento", f"evento:{evento_id}", "EVENTO",
        {"evento_id": str(evento_id), "nombre": nombre, "inscripcion_whatsapp": True}, respuesta=nombre,
    )  # fmt: skip
    return evento_id


async def test_si_nombra_otro_evento_no_se_le_ofrece_el_de_su_inscripcion(mundo):
    # 20 oct: inscrito en «Arquitectura…», escribió por «Mujeres que Crean Imperios» y el bot le
    # preguntaba «¿Me escribes por el Arquitectura…?» una y otra vez.
    mundo.campana(CODIGO_A, gratuita())
    mundo.relacionar(CODIGO_A)
    otro_evento_publicado(mundo)
    texto = "Hola 🙂 Quiero ir al evento MUJERES que crean imperios del viernes 23, mi nombre es Ana Ruiz."
    assert await mundo.decir(texto) is None
    assert mundo.recorridos() == []


async def test_si_nombra_el_evento_de_su_inscripcion_entra_directo_a_su_recorrido(mundo):
    a = mundo.campana(CODIGO_A, gratuita())
    mundo.relacionar(CODIGO_A)
    otro_evento_publicado(mundo)
    propuesta = await mundo.decir("Hola, escribo por el Taller de Liderazgo")
    assert propuesta is not None and "¿Me escribes por" not in propuesta.respuesta
    assert [r["campana_id"] for r in mundo.recorridos()] == [a]


async def test_la_oferta_no_se_repite_si_la_persona_sigue_con_otra_cosa(mundo):
    mundo.campana(CODIGO_A, gratuita())
    mundo.relacionar(CODIGO_A)
    primera = await mundo.decir("hola")
    assert primera.respuesta.startswith("¿Me escribes por")
    assert await mundo.decir("quiero info de otra cosa") is None
    assert mundo.recorridos() == []


async def test_un_si_escrito_tras_la_oferta_la_acepta(mundo):
    a = mundo.campana(CODIGO_A, gratuita())
    mundo.relacionar(CODIGO_A)
    await mundo.decir("hola")
    await mundo.decir("Sí, ese")
    assert [r["campana_id"] for r in mundo.recorridos()] == [a]


async def test_otro_evento_lleva_al_menu_normal(mundo):
    mundo.campana(CODIGO_A, gratuita())
    mundo.relacionar(CODIGO_A)
    await mundo.decir("hola")
    assert await mundo.decir(boton="menu:inscribir") is None
    assert mundo.recorridos() == []


async def test_con_el_enlace_con_codigo_de_hace_poco_se_ofrece_esa_campana(mundo):
    a = mundo.campana(CODIGO_A, gratuita())
    mundo.campana(CODIGO_B, gratuita(), ciudad="Lima")
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    with mundo.almacen.conexion() as conn:
        conn.execute(
            "UPDATE recorrido SET abierto=false,motivo_cierre='CAMBIO_DE_CAMPANA',revision=revision+1"
        )
    propuesta = await mundo.decir("hola")
    assert botones(propuesta)[0] == (f"rec:{a}", "Sí")


async def test_un_enlace_de_hace_mas_de_treinta_dias_ya_no_cuenta(mundo):
    mundo.campana(CODIGO_A, gratuita())
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    with mundo.almacen.conexion() as conn:
        conn.execute("UPDATE atribucion_campana SET created_at=now()-interval '31 days'")
        conn.execute("DELETE FROM recorrido")
    assert await mundo.decir("hola") is None


async def test_con_dos_relaciones_pregunta_sobre_cual_con_un_boton_por_evento_y_otro(mundo):
    a = mundo.campana(CODIGO_A, gratuita(), ciudad="Arequipa")
    b = mundo.campana(CODIGO_B, gratuita(), ciudad="Lima")
    mundo.relacionar(CODIGO_A, CODIGO_B)
    propuesta = await mundo.decir("hola")
    assert propuesta.respuesta.startswith(recorridos.SOBRE_CUAL)
    assert {i for i, _ in botones(propuesta)} == {f"rec:{a}", f"rec:{b}", "menu:inscribir"}
    assert {t for _, t in botones(propuesta)} == {"Arequipa", "Lima", "Otro evento"}
    assert mundo.recorridos() == []


async def test_solo_se_pregunta_por_las_campanas_relacionadas(mundo):
    a = mundo.campana(CODIGO_A, gratuita(), ciudad="Arequipa")
    mundo.campana(CODIGO_B, gratuita(), ciudad="Lima")
    c = mundo.campana("cdef4567", gratuita(), ciudad="Cusco")
    mundo.relacionar(CODIGO_A, "cdef4567")
    propuesta = await mundo.decir("hola")
    assert {i for i, _ in botones(propuesta)} == {f"rec:{a}", f"rec:{c}", "menu:inscribir"}


async def test_tocar_el_boton_de_la_campana_la_abre_y_manda_su_primer_paso(mundo):
    a = mundo.campana(CODIGO_A, gratuita(), ciudad="Arequipa")
    mundo.campana(CODIGO_B, gratuita(), ciudad="Lima")
    mundo.relacionar(CODIGO_A, CODIGO_B)
    await mundo.decir("hola")
    propuesta = await mundo.decir(boton=f"rec:{a}")
    [r] = mundo.recorridos()
    assert (r["campana_id"], r["paso"], r["abierto"]) == (a, "bienvenida", True)
    assert propuesta.motivo.startswith(f"recorrido:{a}:1:bienvenida")


async def test_si_el_texto_nombra_el_evento_responde_sobre_ese_sin_preguntar(mundo):
    mundo.campana(CODIGO_A, gratuita(), ciudad="Arequipa")
    b = mundo.campana(CODIGO_B, gratuita(), ciudad="Lima")
    mundo.relacionar(CODIGO_A, CODIGO_B)
    propuesta = await mundo.decir("quiero info de lo de Lima")
    assert propuesta.motivo.startswith(f"recorrido:{b}:1:bienvenida")
    assert [r["campana_id"] for r in mundo.recorridos()] == [b]


async def test_si_no_se_entiende_cual_se_vuelve_a_preguntar(mundo):
    mundo.campana(CODIGO_A, gratuita(), ciudad="Arequipa")
    mundo.campana(CODIGO_B, gratuita(), ciudad="Lima")
    mundo.relacionar(CODIGO_A, CODIGO_B)
    await mundo.decir("hola")
    propuesta = await mundo.decir("no sé")
    assert propuesta.respuesta.startswith(recorridos.SOBRE_CUAL)


async def test_con_el_crm_caido_o_lento_sigue_el_menu_sin_errores(mundo, monkeypatch):
    mundo.campana(CODIGO_A, gratuita())
    mundo.crm_caido()
    assert await mundo.decir("hola") is None
    monkeypatch.setattr(recorridos, "ESPERA_CRM", 0.05)
    mundo.crm_caido(lento=True)
    assert await mundo.decir("buenas") is None
    assert mundo.recorridos() == []


async def test_una_campana_con_el_evento_ya_pasado_no_se_ofrece(mundo):
    mundo.campana(CODIGO_A, gratuita(), fecha=mundo.fecha - timedelta(days=40))
    mundo.relacionar(CODIGO_A)
    assert await mundo.decir("hola") is None


async def test_sin_recorrido_publicado_el_crm_ni_se_consulta(mundo):
    mundo.campana(CODIGO_A, None)
    llamadas = []

    async def espia(turno):
        llamadas.append(1)
        return set()

    mundo.motor.eventos_del_crm = espia
    assert await mundo.decir("hola") is None
    assert llamadas == []


async def test_dos_campanas_del_mismo_evento_en_la_misma_ciudad_se_distinguen_por_fecha(mundo):
    mundo.campana(CODIGO_A, gratuita(), ciudad="Lima", fecha=mundo.fecha)
    mundo.campana(CODIGO_B, gratuita(), ciudad="Lima", fecha=mundo.fecha + timedelta(days=7))
    mundo.relacionar(CODIGO_A, CODIGO_B)
    propuesta = await mundo.decir("hola")
    filas = propuesta.contenido.rows  # los títulos serían iguales: va en lista con la fecha
    assert filas is not None and len({f.description for f in filas if f.description}) == 2
    assert all("Lima" in f.description for f in filas[:-1])
    primera = recorridos._fechas_texto([mundo.fecha])
    assert filas[0].description.endswith(primera)  # la más próxima primero
    assert filas[-1].id == "menu:inscribir"


async def test_cuatro_campanas_van_en_lista_y_tocar_una_fila_la_abre(mundo):
    ids = campanas_numeradas(mundo, 4)
    mundo.relacionar(*[codigo_n(i) for i in range(4)])
    propuesta = await mundo.decir("hola")
    assert propuesta.contenido.rows and len(propuesta.contenido.rows) == 5  # cuatro y «Otro evento»
    assert propuesta.contenido.button_text
    await mundo.decir(boton=f"rec:{ids[2]}")
    assert [r["campana_id"] for r in mundo.recorridos()] == [ids[2]]


async def test_mas_de_nueve_campanas_muestran_nueve_y_otro_evento(mundo):
    campanas_numeradas(mundo, 12)
    mundo.relacionar(*[codigo_n(i) for i in range(12)])
    propuesta = await mundo.decir("hola")
    filas = propuesta.contenido.rows
    assert len(filas) == 10 and filas[-1].title == recorridos.OTRO_EVENTO
    assert filas[-1].id == "menu:inscribir"
    assert all(f.id.startswith("rec:") for f in filas[:-1])


async def test_las_campanas_de_recorridos_previos_van_primero(mundo):
    a = mundo.campana(CODIGO_A, gratuita(), ciudad="Arequipa", fecha=mundo.fecha + timedelta(days=9))
    mundo.campana(CODIGO_B, gratuita(), ciudad="Lima", fecha=mundo.fecha)
    mundo.relacionar(CODIGO_B)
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
    mundo.relacionar(CODIGO_B)
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    with mundo.almacen.conexion() as conn:
        conn.execute("UPDATE recorrido SET abierto=false,motivo_cierre='TERMINADO',revision=revision+1")
    propuesta = await mundo.decir("hola")
    assert propuesta.motivo == "recorrido_ofrecer"  # solo queda la otra
    assert f"rec:{a}" not in {i for i, _ in botones(propuesta)}


async def test_un_boton_de_una_campana_que_ya_no_tiene_recorrido_pregunta_de_nuevo(mundo):
    a = mundo.campana(CODIGO_A, gratuita(), ciudad="Arequipa")
    mundo.campana(CODIGO_B, gratuita(), ciudad="Lima")
    mundo.relacionar(CODIGO_A, CODIGO_B)
    await mundo.decir("hola")
    with mundo.almacen.conexion() as conn:
        conn.execute("UPDATE recorrido_version SET vigente=false WHERE campana_id=%s", (a,))
    propuesta = await mundo.decir(boton=f"rec:{a}")
    assert propuesta.respuesta.startswith(recorridos.SOBRE_CUAL) or propuesta.motivo.startswith("recorrido:")
    assert all(r["campana_id"] != a for r in mundo.recorridos())


async def test_quien_viene_de_una_red_social_sigue_en_la_captacion(mundo):
    mundo.campana(CODIGO_A, gratuita())
    mundo.campana(CODIGO_B, gratuita(), ciudad="Lima")
    mundo.relacionar(CODIGO_A, CODIGO_B)
    assert await mundo.decir("Hola, soy Natalia y vengo de Instagram") is None
