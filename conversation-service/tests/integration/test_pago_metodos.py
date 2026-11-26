"""Elegir cómo pagar (spec 022): menú, Yape con código que no se guarda, CIP, tarjeta y un recordatorio."""

from datetime import timedelta
from uuid import uuid4

import pytest
from conftest import entrada
from test_entradas_por_dia import ultimo
from test_inscripcion_automatica import SinModelo, boton, despachar, drenar, publicar, texto
from test_oferta_de_pago import CRMDePago

from renaser_conversacion.dominio import pagos_metodos
from renaser_conversacion.dominio.contratos import InstruccionPago, PagoMetodoCRM
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora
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
        self.pendiente, self.pagado = True, False
        self.propositos = {}  # vinculo_id -> para qué se resolvió, como el CRM real

    async def resolver_identidad(self, solicitud):
        identidad = await super().resolver_identidad(solicitud)
        self.propositos[identidad.vinculo_id] = solicitud.proposito
        return identidad

    async def aplicar(self, s):
        resultado = await super().aplicar(s)
        if resultado.instruccion_pago is not None:
            resultado.instruccion_pago = resultado.instruccion_pago.model_copy(
                update={"metodos": self.metodos, "monto": "30.00", "moneda": "PEN"}
            )
        return resultado

    async def registros(self, identidad, limit=100, cursor=None):
        lista = await super().registros(identidad, limit, cursor)
        lista["items"] = [
            r.model_copy(
                update={
                    "pago_pendiente": True if self.pendiente and not self.pagado else None,
                    "pago_confirmado": True if self.pagado else None,
                }
            )
            for r in lista["items"]
        ]
        return lista

    async def cobro(self, identidad, registro_id, campana_id=None):
        # El CRM real contesta 403 vinculo_no_autorizado si el vínculo no es de OPERACION (`POST /cobros`).
        if self.propositos.get(identidad.vinculo_id) != "OPERACION":
            raise ErrorDominio("vinculo_no_autorizado", "El vínculo no sirve para operar", 403)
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

    assert pagado["texto"] == "¡Tu pago de S/ 30.00 llegó con éxito! ✅" + pagos_metodos.YAPE_PAGADO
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
        assert (
            con.execute(
                "SELECT count(*) AS n FROM pago_yape_espera WHERE abierta OR secreto IS NOT NULL"
            ).fetchone()["n"]
            == 0
        )


@pytest.mark.asyncio
async def test_un_codigo_incorrecto_se_reintenta_y_luego_paga(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    yape = next(b["id"] for b in ultimo(almacen)["contenido"]["buttons"] if b["title"] == "Yape")
    await turno(almacen, turnos, herramientas, canal, boton("p4", yape, "Yape"))

    malo = await turno(almacen, turnos, herramientas, canal, texto("p5", f"{CELULAR} {MALO}"))
    assert "no es correcto" in malo["texto"] and "código nuevo" in malo["texto"]
    assert donde_esta(almacen, MALO + "|") == []

    bueno = await turno(almacen, turnos, herramientas, canal, texto("p6", f"{CELULAR} {BUENO}"))
    assert bueno["texto"] == "¡Tu pago de S/ 30.00 llegó con éxito! ✅" + pagos_metodos.YAPE_PAGADO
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
        assert (
            con.execute(
                "SELECT count(*) AS n FROM pago_yape_espera WHERE abierta OR secreto IS NOT NULL"
            ).fetchone()["n"]
            == 0
        )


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
        assert (
            con.execute(
                "SELECT count(*) AS n FROM pago_yape_espera WHERE abierta OR secreto IS NOT NULL"
            ).fetchone()["n"]
            == 0
        )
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


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "formato",
    [
        "{c} {k}",  # el exacto
        "{k}",  # el código solo
        "código: {k}",
        "mi código es {k}, gracias",
        "{a} {b}",  # «731 905»
        "{a}-{b}",
        "{c} código: {k}",
        "hola, es {c} y el código {a} {b}",
    ],
)
async def test_el_codigo_de_yape_no_queda_en_claro_en_ningun_formato(almacen, cuenta, formato):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    yape = next(b["id"] for b in ultimo(almacen)["contenido"]["buttons"] if b["title"] == "Yape")
    await turno(almacen, turnos, herramientas, canal, boton("p4", yape, "Yape"))
    llamadas_ia = modelo.llamadas

    await turno(
        almacen,
        turnos,
        herramientas,
        canal,
        texto("p5", formato.format(c=CELULAR, k=BUENO, a=BUENO[:3], b=BUENO[3:])),
    )

    assert modelo.llamadas == llamadas_ia  # la IA no vio el mensaje
    assert donde_esta(almacen, BUENO) == []
    assert donde_esta(almacen, f"{BUENO[:3]} {BUENO[3:]}") == []
    assert donde_esta(almacen, f"{BUENO[:3]}-{BUENO[3:]}") == []
    assert donde_esta(almacen, CELULAR) == []
    with almacen.conexion() as con:
        entrante = con.execute("SELECT texto FROM mensaje WHERE provider_message_id='p5'").fetchone()
        assert entrante["texto"] == pagos_metodos.MASCARA


@pytest.mark.asyncio
async def test_el_codigo_se_sigue_ocultando_en_los_15_minutos_tras_el_ultimo_intento(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    yape = next(b["id"] for b in ultimo(almacen)["contenido"]["buttons"] if b["title"] == "Yape")
    await turno(almacen, turnos, herramientas, canal, boton("p4", yape, "Yape"))
    await turno(almacen, turnos, herramientas, canal, texto("p5", f"{CELULAR} {MALO}"))

    # Un código nuevo suelto, después del intento: sigue dentro de la ventana y también se oculta (y se usa).
    await turno(almacen, turnos, herramientas, canal, texto("p6", f"{CELULAR} {BUENO}"))
    await turno(almacen, turnos, herramientas, canal, texto("p7", f"por si acaso, el código era {BUENO}"))

    assert donde_esta(almacen, BUENO) == []
    with almacen.conexion() as con:
        assert con.execute("SELECT texto FROM mensaje WHERE provider_message_id='p7'").fetchone()[
            "texto"
        ] == (pagos_metodos.MASCARA)
        con.execute("UPDATE pago_yape_espera SET expira_en=now()-interval '1 minute'")
    # Pasada la ventana ya no se oculta un número cualquiera.
    await turno(almacen, turnos, herramientas, canal, texto("p8", "mi pedido es el 482913"))
    with almacen.conexion() as con:
        assert con.execute("SELECT texto FROM mensaje WHERE provider_message_id='p8'").fetchone()[
            "texto"
        ] == ("mi pedido es el 482913")


@pytest.mark.asyncio
async def test_el_codigo_espera_cifrado_hasta_que_el_turno_lo_usa(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    yape = next(b["id"] for b in ultimo(almacen)["contenido"]["buttons"] if b["title"] == "Yape")
    await turno(almacen, turnos, herramientas, canal, boton("p4", yape, "Yape"))
    with almacen.conexion() as con:
        conversacion = con.execute("SELECT id FROM conversacion").fetchone()["id"]
        entrada_ = texto("p5", f"{CELULAR} {BUENO}")
        pagos_metodos.enmascarar_entrada(con, conversacion, entrada_, almacen.settings)
        guardado = con.execute("SELECT secreto FROM pago_yape_espera").fetchone()["secreto"]
    assert BUENO not in guardado and CELULAR not in guardado
    assert pagos_metodos.abrir(almacen.settings, guardado) == (CELULAR, BUENO)


def test_extraer_yape_entiende_los_formatos_razonables():
    extraer = pagos_metodos.extraer_yape
    assert extraer("912345678 731905") == ("912345678", "731905")
    assert extraer("+51 912345678, 731 905") == ("912345678", "731905")
    assert extraer("código: 731905") == (None, "731905")
    assert extraer("731-905") == (None, "731905")
    assert extraer("912345678") == ("912345678", None)
    assert extraer("mi pedido 4829133") == (None, None)  # siete dígitos: no es un código


def test_el_contrato_rechaza_metodos_inventados():
    with pytest.raises(ValueError):
        InstruccionPago(
            codigo="RN-7K4Q2M", texto="x", vence_en=ahora() + timedelta(hours=1), metodos=["BITCOIN"]
        )
    with pytest.raises(ValueError):
        PagoMetodoCRM(estado="LISTA", extra="no")


# ------------------------------------------------ capturas, guardia y aviso de pago (antifraude)
def imagen(mid):
    return entrada(mid, "").model_copy(
        update={
            "tipo": "image",
            "texto": "",
            "contenido": {"type": "image", "image": {"id": "1001", "mime_type": "image/jpeg"}},
        }
    )


def salientes_texto(almacen):
    with almacen.conexion() as con:
        return [
            r["texto"]
            for r in con.execute("SELECT texto FROM mensaje WHERE direccion='SALIENTE' ORDER BY secuencia")
        ]


@pytest.mark.asyncio
async def test_una_captura_con_pago_pendiente_dice_que_se_verifica_y_nunca_confirma(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    llamadas_ia = modelo.llamadas

    respuesta = await turno(almacen, turnos, herramientas, canal, imagen("i1"))

    assert respuesta["texto"] == pagos_metodos.CAPTURA
    assert modelo.llamadas == llamadas_ia and crm.pagos == []
    with almacen.conexion() as con:
        # Spec 042 (R22): la captura ahora pasa a una persona; el bot nunca la valida ni confirma el pago.
        assert con.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "PENDIENTE_HUMANO"
        assert con.execute("SELECT estado FROM pago_eleccion").fetchone()["estado"] != "PAGADO"


@pytest.mark.asyncio
async def test_las_capturas_repetidas_no_generan_mas_mensajes_hasta_pasados_unos_minutos(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    await turno(almacen, turnos, herramientas, canal, imagen("i1"))
    with almacen.conexion() as con:
        # Spec 042: la primera captura pasó a una persona; aquí ya la devolvió al bot.
        con.execute("UPDATE conversacion SET atencion='AUTOMATICA',revision=revision+1")
    antes = len(salientes_texto(almacen))

    await turno(almacen, turnos, herramientas, canal, imagen("i2"), imagen("i3"))
    assert len(salientes_texto(almacen)) == antes  # nada nuevo
    with almacen.conexion() as con:
        c = con.execute("SELECT procesada_hasta,ultima_entrada_secuencia FROM conversacion").fetchone()
        assert c["procesada_hasta"] == c["ultima_entrada_secuencia"]  # y el turno quedó atendido
        con.execute("UPDATE pago_captura SET respondida_en=now()-interval '6 minutes'")

    pasados = await turno(almacen, turnos, herramientas, canal, imagen("i4"))
    assert pasados["texto"] == pagos_metodos.CAPTURA and len(salientes_texto(almacen)) == antes + 1


@pytest.mark.asyncio
async def test_sin_pago_pendiente_una_imagen_sigue_el_flujo_normal(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    crm.pendiente = False

    respuesta = await turno(almacen, turnos, herramientas, canal, imagen("i1"))

    assert respuesta["texto"] != pagos_metodos.CAPTURA
    with almacen.conexion() as con:  # el flujo de siempre: un comprobante lo revisa una persona
        assert con.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "PENDIENTE_HUMANO"


def test_la_guardia_cambia_cualquier_afirmacion_de_pago_que_no_venga_del_crm():
    from renaser_conversacion.dominio.modelos import Propuesta

    for frase in (
        "¡Tu pago ya fue confirmado!",
        "Tu pago está confirmado, gracias",
        "Recibimos tu pago 🙌",
        "Pago confirmado. Te esperamos.",
        "Ya pagaste, todo listo",
        "Tu pago llegó correctamente",
        "Se confirmó tu pago",
        # Frases que la guardia anterior no detectaba (revisión de la spec 023).
        "Recibí tu pago, gracias",
        "Confirmé tu pago hace un momento",
        "¡Llegó tu pago! Te esperamos",
        "Tu pago se acreditó sin problema",
        "Tu pago ha llegado",
        "Pago verificado ✅",
        "Ya recibimos tu pago de S/ 30.00",
        "Tu abono quedó registrado",
    ):
        dicha = pagos_metodos.sin_afirmar_pago(Propuesta(respuesta=frase, motivo="modelo"))
        assert dicha.respuesta == pagos_metodos.SIN_CONFIRMACION, frase
    # Lo condicional, negativo o en pregunta no afirma nada: la IA puede decirlo.
    for libre in (
        "Apenas se confirme tu pago te llega tu entrada",
        "Todavía no recibí tu pago",
        "¿Ya hiciste tu pago?",
        "Estamos verificando tu pago con el banco",
        "Si ya pagaste, espera la confirmación",
    ):
        assert (
            pagos_metodos.sin_afirmar_pago(Propuesta(respuesta=libre, motivo="modelo")).respuesta == libre
        ), libre
    # El texto determinista que sale de un hecho del CRM sí puede decirlo.
    ok = Propuesta(respuesta="¡Tu pago de S/ 30.00 llegó con éxito! ✅", motivo="pago_confirmado_yape")
    assert pagos_metodos.sin_afirmar_pago(ok) == ok


def test_la_guardia_no_toca_los_textos_deterministas_que_hablan_del_pago_sin_afirmarlo():
    from renaser_conversacion.dominio import operaciones
    from renaser_conversacion.dominio.modelos import Propuesta

    for nombre in dir(operaciones) + dir(pagos_metodos):  # todas las constantes de texto
        valor = getattr(operaciones, nombre, None) or getattr(pagos_metodos, nombre, None)
        if (
            isinstance(valor, str)
            and nombre.isupper()
            and nombre not in ("SIN_CONFIRMACION", "PAGO_LLEGO", "PAGO_LLEGO_SIN_IMPORTE", "YA_PAGADO")
        ):
            assert not pagos_metodos.AFIRMA_PAGO.search(valor), (nombre, valor)
    assert pagos_metodos.sin_afirmar_pago(Propuesta(respuesta=pagos_metodos.CAPTURA, motivo="pago_captura"))


@pytest.mark.asyncio
async def test_cuando_el_crm_confirma_el_pago_llega_un_solo_aviso_aunque_lleguen_dos_caminos(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    worker = Pagos(almacen, crm)
    assert await worker.avisar_pagados() == 0  # el CRM todavía no tiene la orden pagada
    antes = len(salientes_texto(almacen))

    crm.pagado = True  # llegó el webhook (o la conciliación): el CRM tiene la orden PAGADA
    worker.vistos.clear()
    assert await worker.avisar_pagados() == 1
    despachar(almacen, canal)
    assert salientes_texto(almacen)[-1] == "¡Tu pago de S/ 30.00 llegó con éxito! ✅"

    worker.vistos.clear()  # la conciliación ve lo mismo: no se repite
    assert await worker.avisar_pagados() == 0
    assert len(salientes_texto(almacen)) == antes + 1
    with almacen.conexion() as con:
        assert con.execute("SELECT estado FROM pago_eleccion").fetchone()["estado"] == "PAGADO"


@pytest.mark.asyncio
async def test_si_pago_con_yape_el_worker_no_repite_el_aviso(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    yape = next(b["id"] for b in ultimo(almacen)["contenido"]["buttons"] if b["title"] == "Yape")
    await turno(almacen, turnos, herramientas, canal, boton("p4", yape, "Yape"))
    pagado = await turno(almacen, turnos, herramientas, canal, texto("p5", f"{CELULAR} {BUENO}"))
    assert pagado["texto"].startswith("¡Tu pago de S/ 30.00 llegó con éxito! ✅")
    antes = len(salientes_texto(almacen))

    crm.pagado = True
    assert await Pagos(almacen, crm).avisar_pagados() == 0
    assert len(salientes_texto(almacen)) == antes


@pytest.mark.asyncio
async def test_fuera_de_la_ventana_de_24_horas_no_se_escribe_texto_libre_pero_no_se_repite(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    crm.pagado = True
    with almacen.conexion() as con:
        con.execute("UPDATE conversacion SET ultima_entrada=now()-interval '25 hours',revision=revision+1")
    antes = len(salientes_texto(almacen))

    assert await Pagos(almacen, crm).avisar_pagados() == 0

    assert len(salientes_texto(almacen)) == antes
    with almacen.conexion() as con:
        assert con.execute("SELECT estado FROM pago_eleccion").fetchone()["estado"] == "PAGADO"
