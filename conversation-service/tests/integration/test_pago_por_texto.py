"""Elegir cómo pagar ESCRIBIENDO, preguntar por el pago y no filtrar el código de Yape (spec 022)."""

import pytest
import test_pago_metodos as base
from test_entradas_por_dia import ultimo
from test_inscripcion_automatica import boton, texto
from test_pago_metodos import BUENO, CELULAR, CRMConMetodos, donde_esta, inscrita, turno

from renaser_conversacion.dominio import pagos_metodos
from renaser_conversacion.dominio.contratos import PagoMetodoCRM

TRES = ["Yape", "Transferencia/banca", "Tarjeta"]


def titulos(mensaje):
    return [b["title"] for b in mensaje["contenido"]["buttons"]]


def sin_consentimiento(mensaje):
    return "Autorizo a RENASER" not in (mensaje["texto"] or "")


@pytest.mark.asyncio
async def test_con_yape_nomas_vale_como_pulsar_yape(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    llamadas = modelo.llamadas

    respuesta = await turno(almacen, turnos, herramientas, canal, texto("t1", "con yape nomás"))

    assert respuesta["texto"] == pagos_metodos.PEDIR_YAPE
    assert modelo.llamadas == llamadas  # lo decidió el código, no la IA
    with almacen.conexion() as con:
        assert con.execute("SELECT count(*) AS n FROM pago_yape_espera WHERE abierta").fetchone()["n"] == 1


@pytest.mark.asyncio
async def test_banca_o_agente_da_el_codigo_de_pagoefectivo(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)

    respuesta = await turno(
        almacen,
        turnos,
        herramientas,
        canal,
        texto("t1", "prefiero pagar en un agente o por la app de mi banco, ¿cómo hago?"),
    )

    assert "PagoEfectivo → ingresa el código 2556869" in respuesta["texto"]
    assert [p[0] for p in crm.pagos] == ["CIP"]


@pytest.mark.asyncio
async def test_tarjeta_de_credito_y_link_da_el_enlace_sin_repetir_el_consentimiento(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)

    respuesta = await turno(
        almacen,
        turnos,
        herramientas,
        canal,
        texto("t1", "mejor con tarjeta de crédito, mándame el link porfa"),
    )

    assert "https://pagos.niubiz.test/l/1" in respuesta["texto"]
    assert sin_consentimiento(respuesta)
    assert [p[0] for p in crm.pagos] == ["TARJETA"]


@pytest.mark.asyncio
async def test_dos_metodos_o_una_negacion_vuelven_a_mostrar_el_menu(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)

    dos = await turno(almacen, turnos, herramientas, canal, texto("t1", "no sé, yape o tarjeta"))
    assert dos["texto"].startswith(pagos_metodos.VARIOS_METODOS.strip())
    assert titulos(dos) == TRES
    negado = await turno(almacen, turnos, herramientas, canal, texto("t2", "con yape no puedo"))
    assert titulos(negado) == TRES
    assert crm.pagos == []


@pytest.mark.asyncio
async def test_un_metodo_que_la_cuenta_no_tiene_activo_se_dice_y_se_muestra_el_menu(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta, metodos=("CIP", "TARJETA"))

    respuesta = await turno(almacen, turnos, herramientas, canal, texto("t1", "con yape nomás"))

    assert "Por ahora no tenemos Yape disponible" in respuesta["texto"]
    assert titulos(respuesta) == ["Transferencia/banca", "Tarjeta"]
    assert crm.pagos == []


@pytest.mark.asyncio
async def test_plin_no_existe_y_se_ofrece_yape_u_otra_opcion(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)

    respuesta = await turno(almacen, turnos, herramientas, canal, texto("t1", "¿puedo pagar con plin?"))

    assert "Plin no está disponible" in respuesta["texto"] and "Yape" in respuesta["texto"]
    assert titulos(respuesta) == TRES
    assert crm.pagos == []


@pytest.mark.asyncio
async def test_quien_ya_se_inscribio_con_pago_pendiente_no_recibe_otra_vez_el_consentimiento(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)

    respuesta = await turno(almacen, turnos, herramientas, canal, texto("t1", "quiero inscribirme"))

    assert sin_consentimiento(respuesta)
    assert "Todavía no vemos tu pago" in respuesta["texto"]
    assert titulos(respuesta) == TRES


@pytest.mark.asyncio
async def test_si_pregunta_por_el_pago_se_le_dice_el_estado_real_y_el_bot_no_se_calla(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    botones = {b["title"]: b["id"] for b in ultimo(almacen)["contenido"]["buttons"]}
    await turno(almacen, turnos, herramientas, canal, boton("t0", botones["Transferencia/banca"], "x"))

    primera = await turno(
        almacen, turnos, herramientas, canal, texto("t1", "oye ya pagué, ¿ya me llegó el pago?")
    )
    segunda = await turno(almacen, turnos, herramientas, canal, texto("t2", "y mi entrada? ya está lista?"))

    for r in (primera, segunda):
        assert r["texto"].startswith(pagos_metodos.TODAVIA_NO)
        assert "2556869" in r["texto"] and "Vence el 28/10" in r["texto"]
    with almacen.conexion() as con:
        salientes = con.execute("SELECT count(*) AS n FROM mensaje WHERE direccion='SALIENTE'").fetchone()[
            "n"
        ]
    assert salientes >= 4  # cada pregunta tuvo su respuesta
    with almacen.conexion() as con:
        assert con.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "AUTOMATICA"


@pytest.mark.asyncio
async def test_si_aun_no_eligio_la_pregunta_por_el_pago_trae_el_menu(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)

    respuesta = await turno(almacen, turnos, herramientas, canal, texto("t1", "¿ya me llegó el pago?"))

    assert respuesta["texto"].startswith(pagos_metodos.TODAVIA_NO)
    assert titulos(respuesta) == TRES


@pytest.mark.asyncio
async def test_si_ya_esta_pagada_se_confirma_y_no_se_deriva(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    crm.pendiente, crm.pagado = False, True

    respuesta = await turno(
        almacen, turnos, herramientas, canal, texto("t1", "¿ya me llegó el pago? y mi entrada?")
    )

    assert "Tu pago ya está confirmado" in respuesta["texto"]
    with almacen.conexion() as con:
        assert con.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "AUTOMATICA"


class CRMSinYape(CRMConMetodos):
    async def cobro_metodo(self, identidad, registro_id, metodo, campana_id=None, yape=None, espera_s=25):
        if metodo == "YAPE" and "YAPE" not in self.metodos:
            return PagoMetodoCRM(estado="METODO_NO_DISPONIBLE", texto="Yape no está disponible.")
        return await super().cobro_metodo(identidad, registro_id, metodo, campana_id, yape, espera_s)


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "mensaje", [f"{CELULAR} {BUENO}", f"mi yape es {CELULAR} y el código {BUENO[:3]} {BUENO[3:]}"]
)
async def test_celular_y_codigo_antes_de_elegir_se_ocultan_y_se_toman_como_yape(almacen, cuenta, mensaje):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    llamadas = modelo.llamadas

    respuesta = await turno(almacen, turnos, herramientas, canal, texto("t1", mensaje))

    assert crm.pagos[-1] == ("YAPE", (CELULAR, BUENO))
    assert respuesta["texto"].startswith("¡Tu pago de S/ 30.00 llegó con éxito!")
    assert modelo.llamadas == llamadas
    assert donde_esta(almacen, BUENO) == [] and donde_esta(almacen, CELULAR) == []
    with almacen.conexion() as con:
        mascara = con.execute("SELECT texto FROM mensaje WHERE provider_message_id='t1'").fetchone()
        assert mascara["texto"] == pagos_metodos.MASCARA


@pytest.mark.asyncio
async def test_celular_y_codigo_sin_yape_activo_piden_elegir_y_no_dejan_rastro(almacen, cuenta, monkeypatch):
    monkeypatch.setattr(base, "CRMConMetodos", CRMSinYape)
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta, metodos=("CIP", "TARJETA"))

    respuesta = await turno(almacen, turnos, herramientas, canal, texto("t1", f"{CELULAR} {BUENO}"))

    assert titulos(respuesta) == ["Transferencia/banca", "Tarjeta"]
    assert crm.pagos == []
    assert donde_esta(almacen, BUENO) == [] and donde_esta(almacen, CELULAR) == []


@pytest.mark.asyncio
async def test_un_codigo_suelto_con_cobro_pendiente_se_oculta_y_pide_celular_y_codigo(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    llamadas = modelo.llamadas

    respuesta = await turno(almacen, turnos, herramientas, canal, texto("t1", "mi código es 731-905"))

    assert respuesta["texto"] == pagos_metodos.FORMATO_YAPE
    assert modelo.llamadas == llamadas
    assert donde_esta(almacen, BUENO) == []


@pytest.mark.asyncio
async def test_sin_cobro_pendiente_un_numero_de_seis_digitos_no_se_oculta(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    with almacen.conexion() as con:
        con.execute("UPDATE pago_eleccion SET estado='PAGADO'")

    await turno(almacen, turnos, herramientas, canal, texto("t1", "mi pedido es el 482913"))

    with almacen.conexion() as con:
        fila = con.execute("SELECT texto FROM mensaje WHERE provider_message_id='t1'").fetchone()
        assert fila["texto"] == "mi pedido es el 482913"
