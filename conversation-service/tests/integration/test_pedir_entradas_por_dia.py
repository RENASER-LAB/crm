"""Pedir la entrada de cualquier día (spec 021): una lista en vez de 3 botones, sin derivar."""

import pytest
from test_entradas_por_dia import inscrita, ultimo
from test_inscripcion_automatica import boton, drenar

from renaser_conversacion.dominio.operaciones import ENTRADA_DE_CADA_DIA


@pytest.mark.asyncio
async def test_con_siete_dias_pide_cualquier_entrada_con_una_lista_y_no_pasa_al_equipo(almacen, cuenta):
    crm, canal, turnos, herramientas, dias = await inscrita(almacen, cuenta, 7)

    acuse = ultimo(almacen)["contenido"]
    assert acuse["body"] == ENTRADA_DE_CADA_DIA and "equipo" not in acuse["body"]
    assert [f["id"] for f in acuse["rows"]] == [f"qr:{crm.registro_id}:{d}" for d in dias]
    assert acuse["button_text"] == "Pedir entrada"
    assert all(len(f["title"]) <= 24 for f in acuse["rows"])
    with almacen.conexion() as con:
        assert con.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "AUTOMATICA"

    # Elegir una fila (el sábado) entrega la entrada de ese día, sin el equipo.
    almacen.ingresar([boton("p4", acuse["rows"][5]["id"], acuse["rows"][5]["title"])])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)
    assert crm.aplicadas[-1].operation.type == "REENVIAR_QR" and crm.aplicadas[-1].operation.dia_id == dias[5]
    assert ultimo(almacen)["tipo"] == "image"
    with almacen.conexion() as con:
        assert con.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "AUTOMATICA"


@pytest.mark.asyncio
async def test_con_tres_dias_o_menos_siguen_los_botones(almacen, cuenta):
    crm, _, _, _, dias = await inscrita(almacen, cuenta, 3)

    acuse = ultimo(almacen)["contenido"]
    assert [b["id"] for b in acuse["buttons"]] == [f"qr:{crm.registro_id}:{d}" for d in dias]
    assert "rows" not in acuse


@pytest.mark.asyncio
async def test_con_mas_de_diez_dias_la_lista_trae_diez_y_dice_como_pedir_otro(almacen, cuenta):
    await inscrita(almacen, cuenta, 12)

    acuse = ultimo(almacen)["contenido"]
    assert len(acuse["rows"]) == 10 and "escríbeme cuál" in acuse["body"]
