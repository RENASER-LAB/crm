"""B-10 (spec 042, FR-19 a FR-23): al confirmarse el pago, el grupo de la campaña sale una sola vez."""

import pytest
from test_inscripcion_automatica import publicar_grupo_de_campana
from test_pago_metodos import inscrita, salientes_texto

from renaser_conversacion.dominio.modelos import nuevo_id
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.envios import Despachador
from renaser_conversacion.workers.pagos import Pagos

ENLACE = "https://chat.whatsapp.com/VipDePrueba"


async def con_grupo(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    with almacen.conexion() as con:
        evento = con.execute(
            "SELECT contenido->'facts'->>'evento_id' AS e FROM publicacion WHERE contenido->>'type'='EVENTO'"
        ).fetchone()["e"]
    publicar_grupo_de_campana(almacen, cuenta, evento, ENLACE)
    with almacen.conexion() as con:
        campana = con.execute(
            "SELECT contenido->'facts'->>'campana_id' AS c FROM publicacion "
            "WHERE contenido->>'type'='CAMPANA'"
        ).fetchone()["c"]
        con.execute("UPDATE pago_eleccion SET campana_id=%s", (campana,))
    return crm


def despachar(almacen):
    despachador = Despachador(almacen, MetaFake())
    while despachador.una_vez():
        pass


async def vuelta(worker):
    worker.vistos.clear()
    worker.proxima = 0
    return await worker.una_vez()


@pytest.mark.asyncio
async def test_pagado_por_cualquier_camino_recibe_el_grupo_una_sola_vez(almacen, cuenta):
    crm = await con_grupo(almacen, cuenta)
    worker = Pagos(almacen, crm)
    assert await vuelta(worker) is False and not any(ENLACE in t for t in salientes_texto(almacen))
    crm.pagado = True
    await vuelta(worker)
    despachar(almacen)  # el aviso de pago sale primero; el grupo, en la vuelta siguiente
    await vuelta(worker)
    textos = salientes_texto(almacen)
    assert any("llegó con éxito" in t for t in textos) and sum(ENLACE in t for t in textos) == 1
    despachar(almacen)
    await vuelta(worker)
    assert sum(ENLACE in t for t in salientes_texto(almacen)) == 1


@pytest.mark.asyncio
async def test_el_grupo_espera_a_que_salga_el_aviso_de_pago_y_ninguno_queda_obsoleto(almacen, cuenta):
    """Dos textos encolados a la vez se estorban: el segundo sube la revisión y el primero sale «obsoleto»."""
    crm = await con_grupo(almacen, cuenta)
    crm.pagado = True
    worker = Pagos(almacen, crm)
    await vuelta(worker)
    textos = salientes_texto(almacen)
    assert any("llegó con éxito" in t for t in textos) and not any(ENLACE in t for t in textos)
    despachar(almacen)
    await vuelta(worker)
    despachar(almacen)
    with almacen.conexion() as con:
        estados = {
            f["idempotency_key"].split(":")[0]: f["estado"] for f in con.execute("SELECT * FROM envio")
        }
    assert estados["pago-llego"] == "ACEPTADO"
    assert [v for k, v in estados.items() if k.startswith("acceso-vip")] == ["ACEPTADO"]


@pytest.mark.asyncio
async def test_fuera_de_la_ventana_o_con_atencion_humana_no_sale_texto_libre(almacen, cuenta):
    crm = await con_grupo(almacen, cuenta)
    crm.pagado = True
    with almacen.conexion() as con:
        con.execute("UPDATE conversacion SET ultima_entrada=now()-interval '25 hours',revision=revision+1")
    await vuelta(Pagos(almacen, crm))
    assert not any(ENLACE in t for t in salientes_texto(almacen))


@pytest.mark.asyncio
async def test_con_baja_no_sale(almacen, cuenta):
    crm = await con_grupo(almacen, cuenta)
    crm.pagado = True
    with almacen.conexion() as con:
        i = con.execute("SELECT interlocutor FROM identidad_canal").fetchone()["interlocutor"]
        con.execute(
            "INSERT INTO supresion(id,ambito,interlocutor,motivo,procedencia) VALUES(%s,%s,%s,'BAJA','chat')",
            (nuevo_id(), cuenta["ambito"], i),
        )
    await vuelta(Pagos(almacen, crm))
    assert not any(ENLACE in t for t in salientes_texto(almacen))


@pytest.mark.asyncio
async def test_sin_grupo_en_la_campana_o_gratuito_no_hay_acceso(almacen, cuenta):
    crm, *_ = await inscrita(almacen, cuenta)  # sin grupo publicado
    crm.pagado = True
    await vuelta(Pagos(almacen, crm))
    assert not any("chat.whatsapp.com" in t for t in salientes_texto(almacen))
