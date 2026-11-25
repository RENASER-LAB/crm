"""T030: el estado «duro» del recorrido solo lo fijan hechos del CRM (Q3, Q6, Q9 del quickstart)."""

from uuid import uuid4

import pytest
from recorridos_util import CODIGO_A, Mundo, gratuita, pagada

from renaser_conversacion.dominio.contratos import AsistenciaCRM, IdentidadResuelta, RegistroCRM
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, nuevo_id
from renaser_conversacion.workers.recorridos import Hechos, estado_por_hechos


def registro(estado="REGISTRADO", pago=None, **extra):
    return RegistroCRM(
        registro_id=extra.pop("registro_id", uuid4()),
        evento_id=uuid4(),
        estado=estado,
        dias=[],
        business_version=1,
        as_of=ahora(),
        pago_confirmado=pago,
    )


def asistencia(registro_id, presente=True):
    return AsistenciaCRM(registro_id=registro_id, dia_id=uuid4(), presente=presente, as_of=ahora())


class CRMFalso:
    """Lo que el CRM contesta por `/registros` y `/asistencias`; sin red."""

    def __init__(self):
        self.regs, self.asis = [], []
        self.caido, self.vinculada = False, True
        self.llamadas = 0
        self.propositos = {}  # vínculo -> propósito: el CRM real liga cada vínculo al suyo

    async def resolver_identidad(self, solicitud):
        self.llamadas += 1
        if self.caido:
            raise ErrorDominio("crm_temporal", "CRM temporalmente no disponible", 503, True)
        if not self.vinculada:
            return IdentidadResuelta(estado="NO_VINCULADA", subject_ref=solicitud.subject_ref)
        vinculo = nuevo_id()
        self.propositos[vinculo] = solicitud.proposito
        return IdentidadResuelta(
            estado="VINCULADA",
            subject_ref=solicitud.subject_ref,
            crm_contact_id=uuid4(),
            vinculo_id=vinculo,
            revision=1,
        )

    def _exigir(self, identidad, proposito):
        if self.propositos.get(identidad.vinculo_id) != proposito:
            raise ErrorDominio("crm_rechazo", "CRM rechazó la autorización o la petición", 403)

    async def registros(self, identidad, evento_id=None, limit=50, cursor=None):
        self._exigir(identidad, "CONSULTAR_REGISTRO")
        return {"items": self.regs, "next_cursor": None}

    async def asistencias(self, identidad, evento_id=None, limit=50, cursor=None):
        self._exigir(identidad, "CONSULTAR_ASISTENCIA")
        return {"items": self.asis, "next_cursor": None}


def hechos(almacen, crm):
    worker = Hechos(almacen, crm)
    worker.REVISAR_CADA_S = 0
    worker.INTERVALO_S = 0
    return worker


async def vuelta(worker):
    worker.proxima = 0
    worker.vistos.clear()
    return await worker.una_vez()


def recorrido(mundo):
    with mundo.almacen.conexion() as conn:
        return conn.execute("SELECT * FROM recorrido").fetchone()


# --- la regla, pura ---------------------------------------------------------------------------------


def test_gratuito_los_hechos_llevan_a_inscripcion_confirmacion_y_checkin():
    f = estado_por_hechos
    assert f("GRATUITO", "INTERES", [], []) is None
    assert f("GRATUITO", "INTERES", [registro()], []) == "INSCRIPCION"
    assert f("GRATUITO", "INSCRIPCION", [registro("CONFIRMADO")], []) == "CONFIRMACION"
    assert f("GRATUITO", "INTERES", [registro("CONFIRMADO")], []) == "CONFIRMACION"  # salta si ya ocurrió
    r = registro()
    assert f("GRATUITO", "CONFIRMACION", [r], [asistencia(r.registro_id)]) == "CHECKIN"
    assert f("GRATUITO", "INTERES", [registro("ASISTIO")], []) == "CHECKIN"


def test_los_hechos_nunca_retroceden_el_estado_ni_cuentan_si_el_registro_se_cancelo():
    f = estado_por_hechos
    assert f("GRATUITO", "CHECKIN", [registro()], []) is None
    assert f("GRATUITO", "EXPERIENCIA", [registro("CONFIRMADO")], []) is None
    assert f("GRATUITO", "INTERES", [registro("CANCELADO")], []) is None
    assert f("GRATUITO", "INTERES", [registro("BAJA")], []) is None
    r = registro()
    assert f("GRATUITO", "INSCRIPCION", [r], [asistencia(r.registro_id, presente=False)]) is None


def test_pagado_solo_el_pago_confirmado_por_hotmart_cuenta():
    f = estado_por_hechos
    assert f("PAGADO", "CHECKOUT", [], []) is None
    assert f("PAGADO", "CHECKOUT", [registro()], []) is None  # inscrito sin pago: no es pago
    assert f("PAGADO", "CHECKOUT", [registro(pago=False)], []) is None
    assert f("PAGADO", "CHECKOUT", [registro(pago=True)], []) == "PAGO_CONFIRMADO"
    assert f("PAGADO", "PAGO_CONFIRMADO", [registro(pago=True)], []) is None


def test_una_compra_anulada_devuelve_a_checkout_pero_nada_mas_retrocede():
    f = estado_por_hechos
    assert f("PAGADO", "PAGO_CONFIRMADO", [registro(pago=False)], []) == "CHECKOUT"
    assert f("PAGADO", "PREPARACION", [registro(pago=False)], []) == "CHECKOUT"
    assert f("PAGADO", "PAGO_CONFIRMADO", [registro(pago=True), registro(pago=False)], []) is None
    assert f("PAGADO", "CHECKOUT", [registro(pago=False)], []) is None
    r = registro(pago=True)
    assert f("PAGADO", "PREPARACION", [r], [asistencia(r.registro_id)]) == "CHECKIN"


# --- el worker --------------------------------------------------------------------------------------


@pytest.fixture
def mundo(almacen, cuenta):
    return Mundo(almacen, cuenta)


async def test_q3_la_inscripcion_solo_se_da_cuando_el_crm_la_confirma(mundo):
    campana = mundo.campana(CODIGO_A, gratuita())
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    await mundo.decir(boton=f"paso:{campana}:1:bienvenida:o1")  # «Quiero inscribirme»
    crm = CRMFalso()
    worker = hechos(mundo.almacen, crm)
    assert not await vuelta(worker) and recorrido(mundo)["estado_canonico"] == "INTERES"
    crm.regs = [registro()]
    assert await vuelta(worker)
    r = recorrido(mundo)
    assert r["estado_canonico"] == "INSCRIPCION" and r["ultima_accion"] == "HECHO_CRM"
    with mundo.almacen.conexion() as conn:
        ultimo = conn.execute("SELECT * FROM recorrido_evento ORDER BY secuencia DESC LIMIT 1").fetchone()
        sobre = conn.execute(
            "SELECT payload FROM trabajo_integracion WHERE tipo='recorrido.cambio' "
            "ORDER BY secuencia DESC LIMIT 1"
        ).fetchone()
    assert (ultimo["tipo"], ultimo["accion"]) == ("ESTADO", "INSCRIPCION")
    assert ultimo["hecho_crm_ref"].startswith("registro:")
    assert sobre["payload"]["estado_canonico"] == "INSCRIPCION"


async def test_checkin_cancela_el_recordatorio_y_deja_el_estado_final(mundo):
    mundo.campana(CODIGO_A, gratuita())
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    with mundo.almacen.conexion() as conn:
        conn.execute("UPDATE recorrido SET recordatorio_en=now()+interval '3 hours',revision=revision+1")
    crm = CRMFalso()
    r = registro("CONFIRMADO")
    crm.regs, crm.asis = [r], [asistencia(r.registro_id)]
    assert await vuelta(hechos(mundo.almacen, crm))
    fila = recorrido(mundo)
    assert (fila["estado_canonico"], fila["recordatorio_en"]) == ("CHECKIN", None)


async def test_el_paso_que_solo_se_alcanza_por_hecho_se_ocupa_al_llegar_su_estado(mundo):
    definicion = gratuita()
    definicion["pasos"][2]["estado"] = "CHECKIN"  # «gracias» pasa a ser el paso del check-in
    mundo.campana("bcde3456", definicion)
    await mundo.decir("Hola (c:bcde3456)")
    crm = CRMFalso()
    r = registro("ASISTIO")
    crm.regs, crm.asis = [r], [asistencia(r.registro_id)]
    await vuelta(hechos(mundo.almacen, crm))
    fila = recorrido(mundo)
    assert (fila["estado_canonico"], fila["paso"]) == ("CHECKIN", "gracias")


async def test_q6_pagar_no_es_pago_hasta_que_hotmart_lo_confirma_y_una_anulacion_lo_deshace(mundo):
    campana = mundo.campana(
        CODIGO_A, pagada(), acceso="PAGO", precio="150", enlace_pago="https://pay.hotmart.com/X"
    )
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    await mundo.decir(boton=f"paso:{campana}:1:bienvenida:o1")
    await mundo.decir(boton=f"paso:{campana}:1:condiciones:o1")  # «Pagar»: el enlace
    crm = CRMFalso()
    worker = hechos(mundo.almacen, crm)
    crm.regs = [registro()]  # inscrito, sin compra aprobada
    assert not await vuelta(worker)
    assert recorrido(mundo)["estado_canonico"] == "CHECKOUT"
    crm.regs = [registro(pago=True)]  # PURCHASE_APPROVED
    assert await vuelta(worker)
    fila = recorrido(mundo)
    assert (fila["estado_canonico"], fila["paso"]) == ("PAGO_CONFIRMADO", "pago_ok")
    crm.regs = [registro(pago=False)]  # la compra se anuló
    assert await vuelta(worker)
    fila = recorrido(mundo)
    assert (fila["estado_canonico"], fila["paso"]) == ("CHECKOUT", "checkout")


async def test_sin_crm_o_con_el_crm_caido_no_se_pierde_nada_y_se_reintenta(mundo):
    mundo.campana(CODIGO_A, gratuita())
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    assert not await vuelta(hechos(mundo.almacen, None))
    crm = CRMFalso()
    crm.caido = True
    worker = hechos(mundo.almacen, crm)
    assert not await vuelta(worker) and recorrido(mundo)["estado_canonico"] == "INTERES"
    crm.caido, crm.regs = False, [registro()]
    assert await vuelta(worker)
    assert recorrido(mundo)["estado_canonico"] == "INSCRIPCION"


async def test_una_persona_sin_vinculo_en_el_crm_no_cambia_de_estado(mundo):
    mundo.campana(CODIGO_A, gratuita())
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    crm = CRMFalso()
    crm.vinculada, crm.regs = False, [registro("ASISTIO")]
    assert not await vuelta(hechos(mundo.almacen, crm))
    assert recorrido(mundo)["estado_canonico"] == "INTERES"


async def test_un_recorrido_no_se_consulta_mas_seguido_de_lo_debido(mundo):
    mundo.campana(CODIGO_A, gratuita())
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    crm = CRMFalso()
    worker = Hechos(mundo.almacen, crm)
    worker.INTERVALO_S = 0
    await worker.una_vez()
    worker.proxima = 0
    await worker.una_vez()
    assert crm.llamadas == 2  # una sola consulta: la identidad de los registros y la de las asistencias


async def test_q9_la_baja_cierra_el_recorrido_sin_preguntar_al_crm(mundo):
    mundo.campana(CODIGO_A, gratuita())
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    with mundo.almacen.conexion() as conn:
        conn.execute(
            "INSERT INTO supresion(id,ambito,interlocutor,motivo,procedencia) VALUES(%s,%s,%s,'BAJA','test')",
            (nuevo_id(), mundo.cuenta["ambito"], "51999999001"),
        )
    crm = CRMFalso()
    assert await vuelta(hechos(mundo.almacen, crm))
    fila = recorrido(mundo)
    assert (fila["abierto"], fila["motivo_cierre"]) == (False, "BAJA")
    assert crm.llamadas == 0
