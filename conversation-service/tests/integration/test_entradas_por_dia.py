"""Entradas por día (spec 021): pedirlas con una lista y responder «¿vienes?» en la entrada de cada día."""

from uuid import uuid4

import pytest
from conftest import entrada
from test_inscripcion_automatica import (
    CRMFicticio,
    SinModelo,
    boton,
    despachar,
    drenar,
    publicar,
    salientes,
    texto,
)

from renaser_conversacion.dominio.contratos import ResultadoOperacion
from renaser_conversacion.dominio.modelos import ahora, digest
from renaser_conversacion.dominio.operaciones import (
    DIA_CONFIRMADO,
    DIA_FUERA_DE_INSCRIPCION,
    DIA_LIBERADO,
    ENTRADA_PAGO_PENDIENTE,
    ULTIMO_DIA_LIBERADO,
    HerramientasNegocio,
)
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.turnos import Turnos


class CRMConEvento(CRMFicticio):
    """Como el CRM real: toda operación aplicada dice también de qué evento es el registro."""

    def __init__(self, cuenta_id, pago_pendiente=False):
        super().__init__(cuenta_id)
        self.pago_pendiente = pago_pendiente

    async def aplicar(self, s):
        if s.operation.type == "CONFIRMAR_DIA" and self.pago_pendiente:
            return ResultadoOperacion(
                operation_id=s.operation_id,
                request_hash=digest(s.model_dump(mode="json", exclude_none=True)),
                estado="RECHAZADA",
                reason="pago_pendiente",
                as_of=ahora(),
            )
        resultado = await super().aplicar(s)
        resultado.crm_ids = {**resultado.crm_ids, "evento_id": self.evento_id}
        return resultado


def respuesta_a_plantilla(mid, payload, titulo):
    """Lo que llega al tocar un botón de respuesta rápida de una plantilla: `type=button`."""
    msg = entrada(mid, titulo)
    msg.tipo = "button"
    msg.contenido = {"type": "button", "button": {"payload": payload, "text": titulo}}
    return msg


async def inscrita(almacen, cuenta, dias, **crm_opciones):
    """Una persona ya inscrita en `dias` días de un evento (la oferta, el nombre y «Todos los días»)."""
    pub, _, ids = publicar(almacen, cuenta, dias=dias)
    crm, canal = CRMConEvento(cuenta["id"], **crm_opciones), MetaFake()
    herramientas = HerramientasNegocio(almacen, crm)
    turnos = Turnos(almacen, SinModelo(), herramientas)
    almacen.ingresar([texto("p1", "Me llamo Rosa Pérez"), texto("p2", "Hola, quiero inscribirme")])
    await turnos.una_vez()
    despachar(almacen, canal)
    almacen.ingresar([boton("p3", f"inscribir:{pub}", "Acepto: todos")])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)
    return crm, canal, turnos, herramientas, ids


def ultimo(almacen):
    return salientes(almacen)[-1]


@pytest.mark.asyncio
async def test_confirmo_en_la_entrada_de_un_dia_confirma_solo_ese_dia(almacen, cuenta):
    crm, canal, turnos, herramientas, dias = await inscrita(almacen, cuenta, 3)

    almacen.ingresar([respuesta_a_plantilla("c1", f"CONFIRMO_DIA:{dias[1]}", "Confirmo")])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)

    operacion = crm.aplicadas[-1].operation
    assert operacion.type == "CONFIRMAR_DIA"
    assert operacion.registro_id == crm.registro_id and operacion.dia_id == dias[1]
    assert ultimo(almacen)["texto"] == DIA_CONFIRMADO


@pytest.mark.asyncio
async def test_confirmo_sin_pago_dice_que_falta_el_pago(almacen, cuenta):
    crm, canal, turnos, herramientas, dias = await inscrita(almacen, cuenta, 3, pago_pendiente=True)

    almacen.ingresar([respuesta_a_plantilla("c1", f"CONFIRMO_DIA:{dias[0]}", "Confirmo")])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)

    assert ultimo(almacen)["texto"] == ENTRADA_PAGO_PENDIENTE


@pytest.mark.asyncio
async def test_no_podre_suelta_ese_dia_deja_los_demas_y_ofrece_otro_dia(almacen, cuenta):
    crm, canal, turnos, herramientas, dias = await inscrita(almacen, cuenta, 5)
    # Se inscribió en tres de los cinco días: quedan dos que podría sumar.
    crm.dias = dias[:3]

    almacen.ingresar([respuesta_a_plantilla("n1", f"NO_PODRE_DIA:{dias[1]}", "No podré")])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)

    operacion = crm.aplicadas[-1].operation
    assert operacion.type == "ELEGIR_DIAS" and operacion.dias == [dias[0], dias[2]]
    oferta = ultimo(almacen)["contenido"]
    assert oferta["body"].startswith(DIA_LIBERADO) and "otro día" in oferta["body"]
    # Ofrece los días abiertos que no tiene: ni los suyos ni el que soltó.
    assert [f["id"] for f in oferta["rows"]] == [f"sumar:{crm.registro_id}:{d}" for d in dias[3:]]
    with almacen.conexion() as con:
        assert con.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "AUTOMATICA"


@pytest.mark.asyncio
async def test_no_podre_en_el_unico_dia_cancela_la_inscripcion(almacen, cuenta):
    crm, canal, turnos, herramientas, dias = await inscrita(almacen, cuenta, 1)

    almacen.ingresar([respuesta_a_plantilla("n1", f"NO_PODRE_DIA:{dias[0]}", "No podré")])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)

    assert crm.aplicadas[-1].operation.type == "CANCELAR_PARTICIPACION"
    assert ultimo(almacen)["texto"] == ULTIMO_DIA_LIBERADO


@pytest.mark.asyncio
async def test_un_boton_de_un_dia_que_ya_no_esta_en_la_inscripcion_no_pasa_al_equipo(almacen, cuenta):
    crm, canal, turnos, herramientas, dias = await inscrita(almacen, cuenta, 3)
    crm.dias = dias[:2]

    almacen.ingresar([respuesta_a_plantilla("v1", f"CONFIRMO_DIA:{uuid4()}", "Confirmo")])
    await turnos.una_vez()
    despachar(almacen, canal)

    assert ultimo(almacen)["texto"] == DIA_FUERA_DE_INSCRIPCION
    assert [s.operation.type for s in crm.aplicadas] == ["INSCRIBIR"]
    with almacen.conexion() as con:
        assert con.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "AUTOMATICA"


@pytest.mark.asyncio
async def test_los_demas_botones_de_plantilla_siguen_sin_ser_opciones_del_bot(almacen, cuenta):
    crm, _, turnos, _, _ = await inscrita(almacen, cuenta, 2)

    almacen.ingresar([respuesta_a_plantilla("o1", "Confirmo", "Confirmo")])
    await turnos.una_vez()

    assert [s.operation.type for s in crm.aplicadas] == ["INSCRIBIR"]
