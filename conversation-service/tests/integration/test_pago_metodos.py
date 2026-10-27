"""Elegir cómo pagar (spec 022): menú, Yape con código que no se guarda, CIP, tarjeta y un recordatorio."""

from datetime import timedelta
from uuid import uuid4

import pytest
from test_entradas_por_dia import ultimo
from test_inscripcion_automatica import SinModelo, boton, despachar, drenar, publicar, texto
from test_oferta_de_pago import CRMDePago

from renaser_conversacion.dominio import pagos_metodos
from renaser_conversacion.dominio.contratos import InstruccionPago, PagoMetodoCRM
from renaser_conversacion.dominio.modelos import ahora
from renaser_conversacion.dominio.operaciones import HerramientasNegocio
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.pagos import Pagos
from renaser_conversacion.workers.turnos import Turnos

CELULAR, BUENO, MALO = "912345678", "731905", "000000"
ENLACE = (
    "Para pagar S/ 30.00 entra a este enlace:\nhttps://pagos.niubiz.test/l/1\nVence el 27/10 a las 15:00."
)
CIP = (
    "Para pagar S/ 30.00 desde tu banco o un agente, de cualquier banco:\n"
    "Pago de servicios → PagoEfectivo → ingresa el código 2556869\nVence el 28/10 a las 23:59."
)


class CRMConMetodos(CRMDePago):
    """La cuenta ofrece Yape, transferencia y tarjeta; Yape aprueba el código bueno y deja 3 intentos."""

    def __init__(self, cuenta_id, metodos=("YAPE", "CIP", "TARJETA")):
        super().__init__(cuenta_id, con_instruccion=True)
        self.metodos = list(metodos)
        self.pagos, self.fallos = [], 0

    async def aplicar(self, s):
        resultado = await super().aplicar(s)
        if resultado.instruccion_pago is not None:
            resultado.instruccion_pago = resultado.instruccion_pago.model_copy(
                update={"metodos": self.metodos, "monto": "30.00", "moneda": "PEN"}
            )
        return resultado

    async def cobro(self, identidad, registro_id, campana_id=None):
        cobro = await super().cobro(identidad, registro_id, campana_id or uuid4())
        return cobro.model_copy(update={"monto": "30.00", "metodos": self.metodos})

    async def cobro_metodo(self, identidad, registro_id, metodo, campana_id=None, yape=None, espera_s=25):
        self.pagos.append((metodo, yape))
        if metodo == "TARJETA":
            return PagoMetodoCRM(estado="LISTA", codigo="RN-7K4Q2M", texto=ENLACE)
        if metodo == "CIP":
            return PagoMetodoCRM(estado="LISTA", codigo="RN-7K4Q2M", texto=CIP)
        if yape[1] == BUENO:
            return PagoMetodoCRM(estado="PAGADO", codigo="RN-7K4Q2M")
        self.fallos += 1
        if self.fallos >= 3:
            return PagoMetodoCRM(estado="INTENTOS_AGOTADOS", texto="Ya probaste varias veces con Yape.")
        return PagoMetodoCRM(
            estado="RECHAZADO", texto="El código de Yape no es correcto o ya venció.", puede_reintentar=True
        )


async def inscrita(almacen, cuenta, **opciones):
    pub, _, _ = publicar(almacen, cuenta, dias=1)
    crm, canal, modelo = CRMConMetodos(cuenta["id"], **opciones), MetaFake(), SinModelo()
    herramientas = HerramientasNegocio(almacen, crm)
    turnos = Turnos(almacen, modelo, herramientas)
    almacen.ingresar([texto("p1", "Me llamo Rosa Pérez"), texto("p2", "Hola, quiero inscribirme")])
    await turnos.una_vez()
    despachar(almacen, canal)
    almacen.ingresar([boton("p3", f"inscribir:{pub}", "Acepto: todos")])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)
    return crm, canal, modelo, herramientas, turnos


async def turno(almacen, turnos, herramientas, canal, *entradas):
    almacen.ingresar(list(entradas))
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)
    return ultimo(almacen)


def donde_esta(almacen, valor):
    """Las columnas de texto del esquema que contienen ese valor (prueba de que un secreto no se guardó)."""
    esquema = almacen.settings.database_schema
    halladas = []
    with almacen.conexion() as con:
        columnas = con.execute(
            """SELECT table_name,column_name FROM information_schema.columns WHERE table_schema=%s
            AND data_type IN ('text','character varying','jsonb','json')""",
            (esquema,),
        ).fetchall()
        for c in columnas:
            hallados = con.execute(
                f'SELECT count(*) AS n FROM "{c["table_name"]}" WHERE "{c["column_name"]}"::text LIKE %s',
                (f"%{valor}%",),
            ).fetchone()["n"]
            if hallados:
                halladas.append(f"{c['table_name']}.{c['column_name']}")
    return halladas


@pytest.mark.asyncio
async def test_al_inscribirse_con_varios_metodos_la_persona_elige_con_botones(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)

    mensaje = ultimo(almacen)
    assert [b["title"] for b in mensaje["contenido"]["buttons"]] == ["Yape", "Transferencia/banca", "Tarjeta"]
    assert (
        "S/ 30.00" in mensaje["texto"]
        and "Tu entrada se emite cuando se confirme tu pago" in mensaje["texto"]
    )
    assert [b["id"].split(":")[1] for b in mensaje["contenido"]["buttons"]] == ["YAPE", "CIP", "TARJETA"]
    with almacen.conexion() as con:
        assert con.execute("SELECT estado FROM pago_eleccion").fetchone()["estado"] == "ELEGIR"
        assert con.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "AUTOMATICA"


@pytest.mark.asyncio
async def test_con_un_solo_metodo_sigue_como_siempre_con_la_instruccion(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta, metodos=())

    assert "RN-7K4Q2M" in ultimo(almacen)["texto"]
    assert "buttons" not in ultimo(almacen)["contenido"]


@pytest.mark.asyncio
async def test_tarjeta_y_transferencia_dan_lo_que_arma_el_crm_sin_tocar_la_ia(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    botones = {b["title"]: b["id"] for b in ultimo(almacen)["contenido"]["buttons"]}

    tarjeta = await turno(almacen, turnos, herramientas, canal, boton("p4", botones["Tarjeta"], "Tarjeta"))
    cip = await turno(
        almacen,
        turnos,
        herramientas,
        canal,
        boton("p5", botones["Transferencia/banca"], "Transferencia/banca"),
    )

    assert "https://pagos.niubiz.test/l/1" in tarjeta["texto"] and "te llega tu entrada" in tarjeta["texto"]
    assert "Pago de servicios → PagoEfectivo → ingresa el código 2556869" in cip["texto"]
    assert [p[0] for p in crm.pagos] == ["TARJETA", "CIP"]
    with almacen.conexion() as con:
        assert con.execute("SELECT estado FROM pago_eleccion").fetchone()["estado"] == "ELEGIDO"
    assert modelo.llamadas == 1  # solo el «quiero inscribirme» del principio


@pytest.mark.asyncio
async def test_yape_pide_celular_y_codigo_cobra_y_el_codigo_no_queda_en_ningun_lado(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    yape = next(b["id"] for b in ultimo(almacen)["contenido"]["buttons"] if b["title"] == "Yape")

    pide = await turno(almacen, turnos, herramientas, canal, boton("p4", yape, "Yape"))
    assert pide["texto"] == pagos_metodos.PEDIR_YAPE
    llamadas_ia = modelo.llamadas

    pagado = await turno(almacen, turnos, herramientas, canal, texto("p5", f"{CELULAR} {BUENO}"))

    assert pagado["texto"] == pagos_metodos.YAPE_PAGADO
    assert crm.pagos[-1] == ("YAPE", (CELULAR, BUENO))
    assert modelo.llamadas == llamadas_ia  # la IA no vio el mensaje
    # Ni el código ni el celular quedaron en el historial, en la cola, en una observación ni en la espera.
    assert donde_esta(almacen, BUENO) == []
    assert donde_esta(almacen, CELULAR) == []
    with almacen.conexion() as con:
        entrante = con.execute(
            "SELECT texto,contenido FROM mensaje WHERE provider_message_id='p5'"
        ).fetchone()
        assert entrante["texto"] == pagos_metodos.MASCARA
        assert con.execute("SELECT count(*) AS n FROM pago_yape_espera").fetchone()["n"] == 0


@pytest.mark.asyncio
async def test_un_codigo_incorrecto_se_reintenta_y_luego_paga(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    yape = next(b["id"] for b in ultimo(almacen)["contenido"]["buttons"] if b["title"] == "Yape")
    await turno(almacen, turnos, herramientas, canal, boton("p4", yape, "Yape"))

    malo = await turno(almacen, turnos, herramientas, canal, texto("p5", f"{CELULAR} {MALO}"))
    assert "no es correcto" in malo["texto"] and "código nuevo" in malo["texto"]
    assert donde_esta(almacen, MALO + "|") == []

    bueno = await turno(almacen, turnos, herramientas, canal, texto("p6", f"{CELULAR} {BUENO}"))
    assert bueno["texto"] == pagos_metodos.YAPE_PAGADO
    assert [p[1][1] for p in crm.pagos] == [MALO, BUENO]


@pytest.mark.asyncio
async def test_tras_los_intentos_agotados_vuelve_el_menu_sin_yape(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    yape = next(b["id"] for b in ultimo(almacen)["contenido"]["buttons"] if b["title"] == "Yape")
    await turno(almacen, turnos, herramientas, canal, boton("p4", yape, "Yape"))
    await turno(almacen, turnos, herramientas, canal, texto("p5", f"{CELULAR} {MALO}"))
    await turno(almacen, turnos, herramientas, canal, texto("p6", f"{CELULAR} {MALO}"))

    final = await turno(almacen, turnos, herramientas, canal, texto("p7", f"{CELULAR} {MALO}"))

    assert "Ya probaste varias veces" in final["texto"]
    assert [b["title"] for b in final["contenido"]["buttons"]] == ["Transferencia/banca", "Tarjeta"]
    with almacen.conexion() as con:
        assert con.execute("SELECT count(*) AS n FROM pago_yape_espera").fetchone()["n"] == 0


@pytest.mark.asyncio
async def test_mientras_espera_los_datos_de_yape_otro_pide_el_menu_y_un_texto_normal_sigue_su_camino(
    almacen, cuenta
):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    yape = next(b["id"] for b in ultimo(almacen)["contenido"]["buttons"] if b["title"] == "Yape")
    await turno(almacen, turnos, herramientas, canal, boton("p4", yape, "Yape"))

    formato = await turno(almacen, turnos, herramientas, canal, texto("p5", "mi código es 731905"))
    assert formato["texto"] == pagos_metodos.FORMATO_YAPE
    # Lo que no se parece a un código de Yape no se atrapa: lo atiende el bot como siempre.
    otra_cosa = await turno(almacen, turnos, herramientas, canal, texto("p6", "¿a qué hora empieza?"))
    assert otra_cosa["texto"] != pagos_metodos.FORMATO_YAPE
    menu = await turno(almacen, turnos, herramientas, canal, texto("p7", "otro"))
    assert [b["title"] for b in menu["contenido"]["buttons"]] == ["Yape", "Transferencia/banca", "Tarjeta"]


@pytest.mark.asyncio
async def test_sin_cupo_o_con_la_reserva_vencida_el_bot_lo_dice_y_no_ofrece_pagar(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    yape = next(b["id"] for b in ultimo(almacen)["contenido"]["buttons"] if b["title"] == "Yape")
    await turno(almacen, turnos, herramientas, canal, boton("p4", yape, "Yape"))

    async def sin_cupo(*args, **kwargs):
        return PagoMetodoCRM(
            estado="SIN_CUPO", texto="Ya no hay cupo o tu reserva venció, y no se te cobró nada."
        )

    crm.cobro_metodo = sin_cupo
    respuesta = await turno(almacen, turnos, herramientas, canal, texto("p5", f"{CELULAR} {BUENO}"))

    assert "no se te cobró nada" in respuesta["texto"] and "buttons" not in respuesta["contenido"]
    with almacen.conexion() as con:
        assert con.execute("SELECT count(*) AS n FROM pago_yape_espera").fetchone()["n"] == 0
    assert donde_esta(almacen, BUENO) == []


@pytest.mark.asyncio
async def test_si_el_crm_no_responde_a_yape_no_se_repite_y_pasa_al_equipo(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    yape = next(b["id"] for b in ultimo(almacen)["contenido"]["buttons"] if b["title"] == "Yape")
    await turno(almacen, turnos, herramientas, canal, boton("p4", yape, "Yape"))

    from renaser_conversacion.dominio.modelos import ErrorDominio

    async def sin_respuesta(*args, **kwargs):
        raise ErrorDominio("crm_temporal", "CRM temporalmente no disponible", 503, True)

    crm.cobro_metodo = sin_respuesta
    respuesta = await turno(almacen, turnos, herramientas, canal, texto("p5", f"{CELULAR} {BUENO}"))

    assert respuesta["texto"] == pagos_metodos.SIN_CONFIRMAR
    with almacen.conexion() as con:
        assert con.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "PENDIENTE_HUMANO"
    assert donde_esta(almacen, BUENO) == []


@pytest.mark.asyncio
async def test_el_recordatorio_sale_una_sola_vez_dentro_de_la_ventana_y_si_no_eligio(
    almacen, cuenta, monkeypatch
):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    monkeypatch.setattr(Pagos, "_en_horario", staticmethod(lambda: True))
    worker = Pagos(almacen)
    assert worker.recordar() == 0  # todavía no pasaron 30 minutos

    with almacen.conexion() as con:
        con.execute("UPDATE pago_eleccion SET creada_en=now()-interval '31 minutes'")
    assert worker.recordar() == 1
    despachar(almacen, canal)
    recordatorio = ultimo(almacen)
    assert "sigue esperando tu pago (S/ 30.00)" in recordatorio["texto"]
    assert [b["title"] for b in recordatorio["contenido"]["buttons"]] == [
        "Yape",
        "Transferencia/banca",
        "Tarjeta",
    ]
    assert worker.recordar() == 0  # una sola vez


@pytest.mark.asyncio
async def test_no_se_recuerda_a_quien_ya_eligio_ni_fuera_de_ventana_ni_de_noche(almacen, cuenta, monkeypatch):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    worker = Pagos(almacen)
    with almacen.conexion() as con:
        con.execute("UPDATE pago_eleccion SET creada_en=now()-interval '31 minutes'")

    monkeypatch.setattr(Pagos, "_en_horario", staticmethod(lambda: False))
    assert worker.recordar() == 0  # fuera del horario de contacto

    monkeypatch.setattr(Pagos, "_en_horario", staticmethod(lambda: True))
    with almacen.conexion() as con:
        con.execute("UPDATE conversacion SET ultima_entrada=now()-interval '24 hours',revision=revision+1")
    assert worker.recordar() == 0  # la ventana de 24 h ya se cerró

    with almacen.conexion() as con:
        con.execute("UPDATE conversacion SET ultima_entrada=now(),revision=revision+1")
        con.execute("UPDATE pago_eleccion SET estado='ELEGIDO'")
    assert worker.recordar() == 0  # ya eligió


@pytest.mark.asyncio
async def test_el_worker_vacia_un_codigo_que_nadie_uso(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    with almacen.conexion() as con:
        conversacion = con.execute("SELECT id FROM conversacion").fetchone()["id"]
        con.execute(
            """INSERT INTO pago_yape_espera(conversacion_id,registro_id,expira_en,secreto,secreto_en)
            VALUES(%s,%s,%s,'912345678|731905',now()-interval '6 minutes')""",
            (conversacion, crm.registro_id, ahora() + timedelta(minutes=10)),
        )

    assert Pagos(almacen).vaciar_secretos() == 1
    assert donde_esta(almacen, BUENO) == []


def test_solo_un_celular_y_un_codigo_de_seis_digitos_se_toman_por_datos_de_yape():
    coincide = pagos_metodos.YAPE_DATOS.match
    assert coincide(f"{CELULAR} {BUENO}").groups() == (CELULAR, BUENO)
    assert coincide(f"+51 {CELULAR}, {BUENO}").groups() == (CELULAR, BUENO)
    assert coincide(f"{CELULAR}-{BUENO} ").groups() == (CELULAR, BUENO)
    for no in (
        "731905",
        "hola 987654321 731905",
        f"{CELULAR} 7319",
        f"{CELULAR} 7319055",
        "887654321 731905",
        "",
    ):
        assert coincide(no) is None


def test_el_contrato_rechaza_metodos_inventados():
    with pytest.raises(ValueError):
        InstruccionPago(
            codigo="RN-7K4Q2M", texto="x", vence_en=ahora() + timedelta(hours=1), metodos=["BITCOIN"]
        )
    with pytest.raises(ValueError):
        PagoMetodoCRM(estado="LISTA", extra="no")
