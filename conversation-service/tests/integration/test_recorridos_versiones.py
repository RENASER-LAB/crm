"""T024: cada recorrido termina con la versión con la que empezó; una campaña retirada se cierra con aviso."""

import pytest
from recorridos_util import CODIGO_A, Mundo, botones, con_texto, gratuita, sembrar_version

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.dominio import menu, recorridos
from renaser_conversacion.settings import Settings


@pytest.fixture
def mundo(almacen, cuenta):
    m = Mundo(almacen, cuenta, coordinador=Coordinador(Settings(_env_file=None, environment="test")))
    m.a = m.campana(CODIGO_A, gratuita())
    return m


def publicar_v2(mundo):
    sembrar_version(
        mundo.almacen,
        mundo.cuenta["ambito"],
        mundo.a,
        CODIGO_A,
        con_texto(gratuita(), "bienvenida", "Versión nueva: {{evento}}."),
        version=2,
    )


async def test_la_conversacion_en_curso_sigue_con_su_version_y_las_nuevas_usan_la_vigente(mundo):
    await mundo.decir(f"Hola (c:{CODIGO_A})", remitente="51999999001")
    publicar_v2(mundo)
    propuesta = await mundo.decir(boton=f"paso:{mundo.a}:1:bienvenida:o2", remitente="51999999001")
    assert propuesta.motivo.startswith(f"recorrido:{mundo.a}:1:detalles")  # sigue en v1
    assert all(":1:" in i for i, _ in botones(propuesta))
    nueva = await mundo.decir(f"Hola (c:{CODIGO_A})", remitente="51999999002")
    assert nueva.respuesta == "Versión nueva: Taller de liderazgo."
    assert nueva.motivo.startswith(f"recorrido:{mundo.a}:2:bienvenida")
    assert sorted(r["version"] for r in mundo.recorridos()) == [1, 2]


async def test_un_boton_de_la_version_anterior_sigue_valiendo_para_quien_la_empezo(mundo):
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    publicar_v2(mundo)
    propuesta = await mundo.decir(boton=f"paso:{mundo.a}:1:bienvenida:o3")  # «Hablar con alguien»
    assert propuesta.derivar


async def test_volver_a_la_version_anterior_no_toca_a_los_que_estan_en_curso(mundo):
    await mundo.decir(f"Hola (c:{CODIGO_A})", remitente="51999999001")
    publicar_v2(mundo)
    await mundo.decir(f"Hola (c:{CODIGO_A})", remitente="51999999002")  # empieza con v2
    with mundo.almacen.conexion() as conn:  # el CRM volvió a la v1
        conn.execute("UPDATE recorrido_version SET vigente=false WHERE campana_id=%s", (mundo.a,))
        conn.execute(
            "UPDATE recorrido_version SET vigente=true WHERE campana_id=%s AND version=1", (mundo.a,)
        )
    tercera = await mundo.decir(f"Hola (c:{CODIGO_A})", remitente="51999999003")
    assert tercera.motivo.startswith(f"recorrido:{mundo.a}:1:")
    assert sorted(r["version"] for r in mundo.recorridos()) == [1, 1, 2]


async def test_al_retirar_la_campana_el_recorrido_se_cierra_en_el_siguiente_mensaje_con_texto_fijo(mundo):
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    await mundo.decir("Me llamo Ana Pérez", datos=[("nombre", "Ana Pérez")])
    with mundo.almacen.conexion() as conn:  # tombstone del feed: ninguna versión vigente
        conn.execute("UPDATE recorrido_version SET vigente=false WHERE campana_id=%s", (mundo.a,))
    propuesta = await mundo.decir(boton=f"paso:{mundo.a}:1:bienvenida:o2")
    assert propuesta.respuesta == recorridos.CAMPANA_CERRADA
    assert botones(propuesta) == [(b.id, b.title) for b in menu.BOTONES]  # y se ofrece el menú de siempre
    [r] = mundo.recorridos()
    assert (r["abierto"], r["motivo_cierre"], r["paso"], r["datos"]) == (
        False,
        "CAMPANA_RETIRADA",
        "bienvenida",
        {"nombre": "Ana Pérez"},  # los datos quedan
    )


async def test_tambien_se_cierra_si_la_persona_escribe_en_vez_de_tocar_un_boton(mundo):
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    with mundo.almacen.conexion() as conn:
        conn.execute("UPDATE recorrido_version SET vigente=false WHERE campana_id=%s", (mundo.a,))
    propuesta = await mundo.decir("quiero anotarme")
    assert propuesta.respuesta == recorridos.CAMPANA_CERRADA
    assert mundo.recorridos()[0]["motivo_cierre"] == "CAMPANA_RETIRADA"


async def test_una_campana_vencida_cierra_con_su_motivo(mundo):
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    with mundo.almacen.conexion() as conn:  # la publicación de la campaña caducó
        conn.execute(
            "UPDATE publicacion SET valid_until=now()-interval '1 hour',revision=revision+1 "
            "WHERE entidad_externa LIKE 'campana:%'"
        )
    propuesta = await mundo.decir(boton=f"paso:{mundo.a}:1:bienvenida:o2")
    assert propuesta.respuesta == recorridos.CAMPANA_CERRADA
    assert mundo.recorridos()[0]["motivo_cierre"] == "VENCIDO"


async def test_despues_de_cerrada_el_codigo_de_la_campana_retirada_se_ignora(mundo):
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    with mundo.almacen.conexion() as conn:
        conn.execute("UPDATE recorrido_version SET vigente=false WHERE campana_id=%s", (mundo.a,))
    await mundo.decir("hola")  # la cierra
    assert await mundo.decir(f"Otra vez (c:{CODIGO_A})") is None  # como hoy con una campaña sin recorrido
    assert [r["abierto"] for r in mundo.recorridos()] == [False]


async def test_si_la_campana_vuelve_a_publicar_se_retoma_con_la_version_con_que_empezo(mundo):
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    with mundo.almacen.conexion() as conn:
        conn.execute("UPDATE recorrido_version SET vigente=false WHERE campana_id=%s", (mundo.a,))
    await mundo.decir("hola")
    publicar_v2(mundo)
    propuesta = await mundo.decir(f"Vuelvo (c:{CODIGO_A})")
    [r] = mundo.recorridos()
    assert (r["abierto"], r["version"]) == (True, 1)
    assert propuesta.motivo.startswith(f"recorrido:{mundo.a}:1:")
