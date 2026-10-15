"""T018: sin cruce de datos entre campañas (SC-003): cambio, retorno y un solo recorrido abierto."""

import pytest
from recorridos_util import CODIGO_A, CODIGO_B, Mundo, botones, gratuita, pagada

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.dominio.modelos import Entrada, ahora
from renaser_conversacion.settings import Settings


@pytest.fixture
def mundo(almacen, cuenta):
    almacen.settings.grupo_whatsapp_url = "https://chat.whatsapp.com/PruebaLocal1234567890"
    m = Mundo(almacen, cuenta, coordinador=Coordinador(Settings(_env_file=None, environment="test")))
    m.a = m.campana(CODIGO_A, gratuita(), ciudad="Arequipa")
    m.b = m.campana(CODIGO_B, gratuita(), ciudad="Lima")
    return m


def por_campana(mundo):
    return {r["campana_id"]: r for r in mundo.recorridos()}


def abiertos(mundo):
    return [r for r in mundo.recorridos() if r["abierto"]]


async def avanzar_a(mundo, codigo, campana):
    await mundo.decir(f"Hola (c:{codigo})")
    await mundo.decir(boton=f"paso:{campana}:1:bienvenida:o2")  # a «detalles»


async def test_entrar_por_otra_campana_cierra_la_anterior_sin_perder_su_paso(mundo):
    await avanzar_a(mundo, CODIGO_A, mundo.a)
    propuesta = await mundo.decir(f"Hola (c:{CODIGO_B})")
    r = por_campana(mundo)
    assert (r[mundo.a]["abierto"], r[mundo.a]["motivo_cierre"], r[mundo.a]["paso"]) == (
        False,
        "CAMBIO_DE_CAMPANA",
        "detalles",
    )
    assert (r[mundo.b]["abierto"], r[mundo.b]["paso"]) == (True, "bienvenida")
    assert propuesta.motivo.startswith(f"recorrido:{mundo.b}:1:bienvenida")
    assert all(i.startswith(f"paso:{mundo.b}:") for i, _ in botones(propuesta))


async def test_volver_a_la_primera_campana_retoma_donde_iba_sin_duplicar(mundo):
    await avanzar_a(mundo, CODIGO_A, mundo.a)
    await mundo.decir(f"Hola (c:{CODIGO_B})")
    propuesta = await mundo.decir(f"Otra vez (c:{CODIGO_A})")
    r = por_campana(mundo)
    assert len(mundo.recorridos()) == 2  # nunca un segundo recorrido de la misma campaña
    assert (r[mundo.a]["abierto"], r[mundo.a]["paso"]) == (True, "detalles")
    assert (r[mundo.b]["abierto"], r[mundo.b]["motivo_cierre"]) == (False, "CAMBIO_DE_CAMPANA")
    assert propuesta.motivo.endswith(":detalles")  # repite su paso con sus botones


async def test_entrar_dos_veces_por_la_misma_campana_retoma_sin_duplicar(mundo):
    await avanzar_a(mundo, CODIGO_A, mundo.a)
    propuesta = await mundo.decir(f"Hola de nuevo (c:{CODIGO_A})")
    assert len(mundo.recorridos()) == 1 and mundo.recorridos()[0]["paso"] == "detalles"
    assert propuesta.motivo.endswith(":detalles")
    with mundo.almacen.conexion() as conn:
        tipos = [e["tipo"] for e in conn.execute("SELECT tipo FROM recorrido_evento ORDER BY secuencia")]
    assert tipos == ["ABIERTO", "PASO"]  # retomar no ensucia el historial


async def test_los_datos_captados_quedan_con_la_campana_en_que_se_dieron(mundo):
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    await mundo.decir("Me llamo Ana Pérez", datos=[("nombre", "Ana Pérez")])
    await mundo.decir(f"Hola (c:{CODIGO_B})")
    await mundo.decir("Soy de Lima", datos=[("ciudad", "Lima")])
    await mundo.decir(f"Vuelvo (c:{CODIGO_A})")
    r = por_campana(mundo)
    assert r[mundo.a]["datos"] == {"nombre": "Ana Pérez"}
    assert r[mundo.b]["datos"] == {"ciudad": "Lima"}


async def test_el_boton_viejo_de_otra_campana_cambia_a_esa_campana(mundo):
    await avanzar_a(mundo, CODIGO_A, mundo.a)
    await mundo.decir(f"Hola (c:{CODIGO_B})")
    propuesta = await mundo.decir(boton=f"paso:{mundo.a}:1:detalles:o2")  # un botón de A, estando en B
    r = por_campana(mundo)
    assert (r[mundo.a]["abierto"], r[mundo.b]["abierto"]) == (True, False)
    assert r[mundo.b]["motivo_cierre"] == "CAMBIO_DE_CAMPANA"
    assert propuesta.motivo.endswith(":detalles")  # retoma su paso; no ejecuta la acción de un botón viejo


async def test_cada_recorrido_lleva_su_propio_estado(almacen, cuenta):
    mundo = Mundo(almacen, cuenta)
    a = mundo.campana(CODIGO_A, gratuita())
    b = mundo.campana(
        CODIGO_B, pagada(), acceso="PAGO", precio="150", enlace_pago="https://pay.hotmart.com/X"
    )
    await mundo.decir(f"Hola (c:{CODIGO_B})")
    await mundo.decir(boton=f"paso:{b}:1:bienvenida:o1")
    await mundo.decir(boton=f"paso:{b}:1:condiciones:o1")  # B llega a CHECKOUT
    await mundo.decir(f"Ahora (c:{CODIGO_A})")
    r = por_campana(mundo)
    assert (r[a]["estado_canonico"], r[b]["estado_canonico"]) == ("INTERES", "CHECKOUT")


async def test_una_campana_sin_recorrido_cierra_el_anterior_y_deja_pasar(almacen, cuenta):
    mundo = Mundo(almacen, cuenta)
    a = mundo.campana(CODIGO_A, gratuita())
    mundo.campana(CODIGO_B, None)  # publicada, pero sin conversación propia
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    assert await mundo.decir(f"Hola (c:{CODIGO_B})") is None  # responde la cadena de siempre
    [r] = mundo.recorridos()
    assert (r["campana_id"], r["abierto"], r["motivo_cierre"]) == (a, False, "CAMBIO_DE_CAMPANA")


async def test_dos_codigos_casi_simultaneos_gana_el_ultimo(mundo):
    for i, codigo in enumerate((CODIGO_A, CODIGO_B)):
        mundo.almacen.ingresar(
            [
                Entrada(
                    cuenta_externa="111",
                    provider_message_id=f"sim{i}",
                    remitente="51999999001",
                    tipo="text",
                    texto=f"Hola (c:{codigo})",
                    timestamp=ahora().replace(microsecond=0),
                    contenido={"text": {"body": f"Hola (c:{codigo})"}},
                )
            ]
        )
    turno = mundo.cola.tomar()
    assert len(turno["entradas"]) == 2
    propuesta = await mundo.motor.atender(turno)
    assert propuesta.motivo.startswith(f"recorrido:{mundo.b}")
    assert [r["campana_id"] for r in abiertos(mundo)] == [mundo.b]


async def test_un_codigo_que_no_es_de_ninguna_campana_se_ignora(mundo):
    await avanzar_a(mundo, CODIGO_A, mundo.a)
    assert await mundo.decir("Hola (c:zzzzzzzz)") is None  # ni conocido ni de la cuenta
    assert [r["campana_id"] for r in abiertos(mundo)] == [mundo.a]
    assert por_campana(mundo)[mundo.a]["paso"] == "detalles"


async def test_un_recorrido_terminado_se_reabre_en_su_ultimo_paso_con_el_codigo(mundo):
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    with mundo.almacen.conexion() as conn:
        conn.execute("UPDATE recorrido SET paso='gracias',revision=revision+1")
    await mundo.decir(boton=f"paso:{mundo.a}:1:gracias:o1")  # TERMINAR
    assert abiertos(mundo) == []
    propuesta = await mundo.decir(f"Volví (c:{CODIGO_A})")
    [r] = abiertos(mundo)
    assert r["paso"] == "gracias" and propuesta.motivo.endswith(":gracias")


async def test_dos_personas_en_la_misma_campana_no_comparten_recorrido(mundo):
    await mundo.decir(f"Hola (c:{CODIGO_A})", remitente="51999999001")
    await mundo.decir(boton=f"paso:{mundo.a}:1:bienvenida:o2", remitente="51999999001")
    await mundo.decir(f"Hola (c:{CODIGO_A})", remitente="51999999002")
    pasos = sorted(r["paso"] for r in mundo.recorridos())
    assert pasos == ["bienvenida", "detalles"]


async def test_alternar_varias_veces_deja_un_solo_recorrido_abierto_y_dos_filas(mundo):
    for codigo, campana in [(CODIGO_A, mundo.a), (CODIGO_B, mundo.b)] * 3:
        await mundo.decir(f"Hola (c:{codigo})")
        assert [r["campana_id"] for r in abiertos(mundo)] == [campana]
    assert len(mundo.recorridos()) == 2
    with mundo.almacen.conexion() as conn:
        n = conn.execute("SELECT count(*) AS n FROM recorrido_evento WHERE tipo='CERRADO'").fetchone()["n"]
    assert n == 5  # un cierre por cada cambio


async def test_los_cambios_de_campana_viajan_como_eventos_ordenados_del_recorrido(mundo):
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    await mundo.decir(f"Hola (c:{CODIGO_B})")
    await mundo.decir(f"Vuelvo (c:{CODIGO_A})")
    with mundo.almacen.conexion() as conn:
        filas = conn.execute(
            """SELECT r.campana_id,e.secuencia,e.tipo,e.accion FROM recorrido_evento e
            JOIN recorrido r ON r.id=e.recorrido_id ORDER BY e.id"""
        ).fetchall()
    vistos = [(f["campana_id"] == mundo.a, f["secuencia"], f["tipo"], f["accion"]) for f in filas]
    assert vistos == [
        (True, 1, "ABIERTO", None),
        (True, 2, "CERRADO", "CAMBIO_DE_CAMPANA"),
        (False, 1, "ABIERTO", None),
        (False, 2, "CERRADO", "CAMBIO_DE_CAMPANA"),
        (True, 3, "REABIERTO", None),
    ]
