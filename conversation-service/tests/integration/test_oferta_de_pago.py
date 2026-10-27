"""Evento de pago sin enlace de campaña (spec 021): si el CRM no resuelve la oferta, la persona la elige."""

from datetime import timedelta
from uuid import UUID, uuid4

import pytest
from psycopg.types.json import Jsonb
from test_entradas_por_dia import CRMConEvento, ultimo
from test_inscripcion_automatica import SinModelo, boton, despachar, drenar, publicar, texto

from renaser_conversacion.dominio.contratos import CobroCRM, InstruccionPago
from renaser_conversacion.dominio.modelos import ahora, nuevo_id
from renaser_conversacion.dominio.operaciones import (
    OFERTA_DE_PAGO,
    OFERTA_SIN_COBRO,
    HerramientasNegocio,
)
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.turnos import Turnos


class CRMDePago(CRMConEvento):
    """Un evento de pago: queda el pago pendiente y, si el CRM no resuelve la oferta, sin instrucción."""

    def __init__(self, cuenta_id, con_instruccion=False):
        super().__init__(cuenta_id)
        self.con_instruccion = con_instruccion
        self.cobros = []
        self.validas = None  # None: cualquier oferta del evento sirve

    async def aplicar(self, s):
        resultado = await super().aplicar(s)
        if s.operation.type == "INSCRIBIR":
            resultado.reason = "pago_pendiente"
            if self.con_instruccion:
                resultado.instruccion_pago = InstruccionPago(
                    codigo="RN-7K4Q2M",
                    texto="Para pagar S/ 30.00 usa el código RN-7K4Q2M. Vence el 27/10 a las 15:00.",
                    vence_en=ahora() + timedelta(hours=24),
                )
        return resultado

    async def cobro(self, identidad, registro_id, campana_id=None):
        self.cobros.append((registro_id, campana_id))
        if campana_id is None or (self.validas is not None and campana_id not in self.validas):
            return CobroCRM(estado="NO_COBRA_EL_CRM")
        return CobroCRM(
            estado="LISTA",
            codigo="RN-2B3C4D",
            texto="Para pagar S/ 50.00 usa el código RN-2B3C4D. Vence el 27/10 a las 15:00.",
            vence_en=ahora() + timedelta(hours=24),
            monto="50.00",
            moneda="PEN",
        )


def campana(almacen, cuenta, evento_id: UUID, nombre, precio, cobra_el_crm=True, dias=None):
    facts = (
        {
            "campana_id": str(uuid4()),
            "evento_id": str(evento_id),
            "codigo": nombre.lower().replace(" ", ""),
            "nombre": nombre,
            "acceso": "PAGO",
            "precio": precio,
            "moneda": "PEN",
        }
        | ({"cobra_el_crm": True} if cobra_el_crm else {})
        | ({"dias": [str(d) for d in dias]} if dias else {})
    )
    with almacen.conexion() as con:
        con.execute(
            """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,contenido,published_at,
            valid_until,approved_by) VALUES(%s,%s,'crm',%s,1,%s,%s,%s,'demo')""",
            (
                nuevo_id(),
                cuenta["ambito"],
                f"campana:{facts['campana_id']}",
                Jsonb({"type": "CAMPANA", "respuesta": nombre, "facts": facts}),
                ahora(),
                ahora() + timedelta(days=1),
            ),
        )
    return UUID(facts["campana_id"])


async def inscribir(almacen, cuenta, **crm_opciones):
    pub, evento_id, _ = publicar(almacen, cuenta, dias=3)
    crm, canal = CRMDePago(cuenta["id"], **crm_opciones), MetaFake()
    herramientas = HerramientasNegocio(almacen, crm)
    turnos = Turnos(almacen, SinModelo(), herramientas)
    almacen.ingresar([texto("p1", "Me llamo Rosa Pérez"), texto("p2", "Hola, quiero inscribirme")])
    await turnos.una_vez()
    despachar(almacen, canal)
    return pub, evento_id, crm, canal, turnos, herramientas


@pytest.mark.asyncio
async def test_con_ofertas_distintas_y_sin_enlace_la_persona_elige_en_una_lista_y_recibe_su_codigo(
    almacen, cuenta
):
    pub, evento_id, crm, canal, turnos, herramientas = await inscribir(almacen, cuenta)
    basica = campana(almacen, cuenta, evento_id, "Basica", "30.00")
    completa = campana(almacen, cuenta, evento_id, "Completa", "50.00")
    # Otra campaña del evento que cobra con un enlace de afuera no es una oferta que elegir.
    campana(almacen, cuenta, evento_id, "Con enlace", "99.00", cobra_el_crm=False)

    almacen.ingresar([boton("p3", f"inscribir:{pub}", "Acepto: todos")])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)

    lista = ultimo(almacen)["contenido"]
    assert lista["body"] == OFERTA_DE_PAGO
    assert [f["id"] for f in lista["rows"]] == [
        f"oferta:{crm.registro_id}:{basica}",
        f"oferta:{crm.registro_id}:{completa}",
    ]
    assert [f["title"] for f in lista["rows"]] == ["S/ 30.00", "S/ 50.00"]
    with almacen.conexion() as con:
        assert con.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "AUTOMATICA"

    almacen.ingresar([boton("p4", lista["rows"][1]["id"], "S/ 50.00")])
    await turnos.una_vez()
    despachar(almacen, canal)

    assert crm.cobros == [(crm.registro_id, completa)]
    respuesta = ultimo(almacen)
    assert "RN-2B3C4D" in respuesta["texto"] and "S/ 50.00" in respuesta["texto"]
    with almacen.conexion() as con:
        assert con.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "AUTOMATICA"


@pytest.mark.asyncio
async def test_si_el_crm_ya_resolvio_la_oferta_no_hay_lista_y_va_el_codigo(almacen, cuenta):
    pub, evento_id, crm, canal, turnos, herramientas = await inscribir(almacen, cuenta, con_instruccion=True)
    campana(almacen, cuenta, evento_id, "Basica", "30.00")
    campana(almacen, cuenta, evento_id, "Completa", "50.00")

    almacen.ingresar([boton("p3", f"inscribir:{pub}", "Acepto: todos")])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)

    assert "RN-7K4Q2M" in ultimo(almacen)["texto"]
    assert "rows" not in ultimo(almacen)["contenido"]


@pytest.mark.asyncio
async def test_con_una_sola_oferta_no_hay_nada_que_elegir_y_sigue_el_equipo(almacen, cuenta):
    pub, evento_id, crm, canal, turnos, herramientas = await inscribir(almacen, cuenta)
    campana(almacen, cuenta, evento_id, "Unica", "30.00")

    almacen.ingresar([boton("p3", f"inscribir:{pub}", "Acepto: todos")])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)

    assert "rows" not in ultimo(almacen)["contenido"] and "equipo" in ultimo(almacen)["texto"]


@pytest.mark.asyncio
async def test_una_oferta_que_el_crm_no_cobra_avisa_sin_inventar_un_codigo(almacen, cuenta):
    pub, evento_id, crm, canal, turnos, herramientas = await inscribir(almacen, cuenta)
    campana(almacen, cuenta, evento_id, "Basica", "30.00")
    campana(almacen, cuenta, evento_id, "Completa", "50.00")
    almacen.ingresar([boton("p3", f"inscribir:{pub}", "Acepto: todos")])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)

    # El CRM responde NO_COBRA_EL_CRM (la oferta no es de su evento o ya no cobra): no se promete un código.
    crm.validas = []
    almacen.ingresar([boton("p4", f"oferta:{crm.registro_id}:{uuid4()}", "S/ 99.00")])
    await turnos.una_vez()
    despachar(almacen, canal)

    assert ultimo(almacen)["texto"] == OFERTA_SIN_COBRO


def dias_del_evento(almacen):
    with almacen.conexion() as con:
        facts = con.execute("SELECT contenido FROM publicacion WHERE entidad_externa='evento:1'").fetchone()
    return [d["dia_id"] for d in facts["contenido"]["facts"]["dias"]]


@pytest.mark.asyncio
async def test_la_lista_solo_trae_las_ofertas_que_valen_para_los_dias_elegidos(almacen, cuenta):
    pub, evento_id, crm, canal, turnos, herramientas = await inscribir(almacen, cuenta)
    dias = dias_del_evento(almacen)
    campana(almacen, cuenta, evento_id, "Basica", "30.00")
    campana(almacen, cuenta, evento_id, "Solo el ultimo dia", "50.00", dias=[dias[2]])
    campana(almacen, cuenta, evento_id, "Solo el segundo dia", "70.00", dias=[dias[1]])

    almacen.ingresar([boton("p3", f"inscribir:{pub}:{dias[0]}", "Acepto: primer dia")])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)

    # Inscrita solo al primer día, solo la oferta de todos los días aplica: no hay nada que elegir.
    assert "rows" not in ultimo(almacen)["contenido"]


@pytest.mark.asyncio
async def test_inscrita_a_todos_los_dias_la_lista_trae_todas_las_ofertas_aplicables(almacen, cuenta):
    pub, evento_id, crm, canal, turnos, herramientas = await inscribir(almacen, cuenta)
    dias = dias_del_evento(almacen)
    campana(almacen, cuenta, evento_id, "Basica", "30.00")
    campana(almacen, cuenta, evento_id, "Solo el ultimo dia", "50.00", dias=[dias[2]])

    almacen.ingresar([boton("p3", f"inscribir:{pub}", "Acepto: todos")])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)

    assert [f["title"] for f in ultimo(almacen)["contenido"]["rows"]] == ["S/ 30.00", "S/ 50.00"]
