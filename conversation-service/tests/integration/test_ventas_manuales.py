"""Conversaciones sintéticas basadas en las transiciones de la campaña v5, con un canal falso."""

import pytest
from recorridos_util import opcion, pagada, paso
from test_recorridos_ofrece import EXPERIENCE, MASTER, Tienda


@pytest.fixture
def venta(almacen, cuenta):
    tienda = Tienda(almacen, cuenta)
    d = pagada()
    d["pasos"][0]["opciones"] = [
        opcion("o1", "Quiero pagar", "IR_A_PASO", paso="pagar"),
        opcion("o2", "¿Cómo funciona?", "IR_A_PASO", paso="condiciones"),
        opcion("o3", "Tengo una duda", "DERIVAR"),
    ]
    d["pasos"][1]["opciones"] = [
        opcion("o1", "Quiero pagar", "IR_A_PASO", paso="pagar"),
        opcion("o2", "Tengo una duda", "DERIVAR"),
    ]
    d["pasos"].extend(
        [
            paso(
                "pagar",
                "CONDICIONES",
                "¿Cómo prefieres pagar {{precio}}?",
                [
                    opcion("o1", "💳 Tarjeta", "IR_A_PASO", paso="tarjeta"),
                    opcion("o2", "📱 Yape", "IR_A_PASO", paso="yape"),
                    opcion("o3", "Tengo una duda", "DERIVAR"),
                ],
            ),
            paso(
                "tarjeta",
                "CHECKOUT",
                "Guía de tarjeta.",
                [
                    opcion("o1", "Reenviar el enlace", "ENLACE_PAGO"),
                    opcion("o2", "Mejor con Yape", "IR_A_PASO", paso="yape"),
                    opcion("o3", "Tengo una duda", "DERIVAR"),
                ],
            ),
            paso(
                "yape",
                "CHECKOUT",
                "Guía de Yape.",
                [
                    opcion("o1", "Mejor con tarjeta", "IR_A_PASO", paso="tarjeta"),
                    opcion("o2", "Tengo una duda", "DERIVAR"),
                ],
            ),
        ]
    )
    tienda.master = tienda.evento("Masterclass del Alquimista", MASTER, definicion=d)
    tienda.exp = tienda.evento("Riqueza con Propósito", EXPERIENCE)
    return tienda


@pytest.mark.parametrize(
    "texto,medio",
    [
        ("Yape", "Yape"),
        ("Tarjeta", "tarjeta"),
        ("Con yape porfa", "Yape"),
        ("Prefiero tarjeta", "tarjeta"),
        ("boton1", "Yape"),
        ("boton0", "tarjeta"),
    ],
)
async def test_eleccion_natural(venta, texto, medio):
    await venta.decir("Necesito ayuda con el pago de la Masterclass del Alquimista")
    assert venta.titulos()[:2] == ["💳 Tarjeta", "📱 Yape"]
    if texto.startswith("boton"):
        respuesta = await venta.tocar(venta.ultimo()[1][int(texto[-1])]["id"])
    else:
        respuesta = await venta.decir(texto)
    assert "Guía de " + medio in respuesta, respuesta


async def test_no_se_abre_el_selector_manual_para_un_cobro_del_crm(venta):
    with venta.almacen.conexion() as conn:
        conn.execute("""UPDATE publicacion SET revision=revision+1,
            contenido=jsonb_set(contenido, '{facts,cobra_el_crm}', 'true')
            WHERE contenido->>'type'='CAMPANA'""")
    await venta.decir("Necesito ayuda con el pago de la Masterclass del Alquimista")
    assert "💳 Tarjeta" not in venta.titulos()


async def test_el_comprobante_no_confirma_ni_inicia_otro_cobro(venta):
    await venta.decir("Necesito ayuda con el pago de la Masterclass del Alquimista")
    await venta.decir("Con Yape porfa")
    respuesta = await venta.decir("Ya pagué")
    assert "confirmando" in respuesta and venta.atencion() == "PENDIENTE_HUMANO"
    with venta.almacen.conexion() as conn:
        assert not conn.execute("SELECT 1 FROM pago_eleccion").fetchone()
        assert not conn.execute("SELECT 1 FROM pago_yape_espera").fetchone()
        assert not conn.execute("SELECT 1 FROM recorrido WHERE estado_canonico='PAGO_CONFIRMADO'").fetchone()


async def test_con_yape_y_una_pregunta_de_hora_en_un_solo_mensaje(venta):
    await venta.decir("Necesito ayuda con el pago de la Masterclass del Alquimista")
    cuerpo = await venta.decir("Con Yape, pero ¿a qué hora empieza?")
    assert "19:00" in cuerpo and "Guía de Yape." in cuerpo
    assert "💳 Tarjeta" not in venta.titulos()


async def test_la_duda_de_hora_tras_elegir_no_cambia_el_medio(venta):
    await venta.decir("Necesito ayuda con el pago de la Masterclass del Alquimista")
    await venta.decir("Con Yape porfa")
    cuerpo = await venta.decir("¿Y a qué hora empieza?")
    assert "19:00" in cuerpo and "💳 Tarjeta" not in venta.titulos()
    assert "Guía de Yape" not in cuerpo
    with venta.almacen.conexion() as conn:
        assert conn.execute("SELECT paso FROM recorrido WHERE abierto").fetchone()["paso"] == "yape"
