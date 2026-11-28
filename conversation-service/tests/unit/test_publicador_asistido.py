"""G2 (spec 044, FR-09, FR-10): el plan de niveles del publicador asistido, puro y con reloj sintético."""

from datetime import UTC, datetime, timedelta
from zoneinfo import ZoneInfo

import pytest

from renaser_conversacion.dominio.escalamiento import Responsable
from renaser_conversacion.dominio.publicador_asistido import (
    ATRASO_MAXIMO,
    Administradores,
    PlanDePublicacion,
    ReglaDePublicacion,
)

T0 = datetime(2026, 11, 27, 14, 0, tzinfo=UTC)  # 09:00 en Lima
LIMA = ZoneInfo("America/Lima")
ADMIN = Responsable("Rosa", "51999000001", "ADMINISTRADORA")
SEGUNDO = Responsable("Luis", "51999000002", "ADMINISTRADOR")
KELIN = Responsable("Kelin", "51999000003", "JEFE")
OTRO = Responsable("Ana", "51999000004", "RESPONSABLE")
GRUPO = Administradores(ADMIN, SEGUNDO)
REGLA = ReglaDePublicacion()


def plan(minutos, *, admins=GRUPO, equipo=(OTRO, KELIN), regla=REGLA, resueltos=(), bajas=(), marcada=False):
    return PlanDePublicacion.siguientes(
        vence=T0,
        regla=regla,
        administradores=admins,
        equipo=list(equipo),
        resueltos=set(resueltos),
        bajas=set(bajas),
        marcada=marcada,
        ahora=T0 + timedelta(minutes=minutos),
        zona=LIMA,
    )


def resumen(decisiones):
    return [(d.nivel, [r.nombre for r in d.destinatarios], d.omitir_por, d.fallar_por) for d in decisiones]


def test_los_minutos_por_defecto_son_30_y_60():
    assert (REGLA.minutos_recordatorio, REGLA.minutos_jefe) == (30, 60)


def test_antes_de_la_hora_no_toca_nada():
    assert plan(-1) == []


def test_el_nivel_1_al_vencer_va_a_la_administradora():
    assert resumen(plan(0)) == [(1, ["Rosa"], None, None)]


def test_el_nivel_2_a_los_30_llega_a_la_administradora_y_al_segundo():
    assert resumen(plan(30, resueltos={1})) == [(2, ["Rosa", "Luis"], None, None)]


def test_el_nivel_3_a_los_60_solo_va_al_jefe():
    assert resumen(plan(60, resueltos={1, 2})) == [(3, ["Kelin"], None, None)]


def test_a_los_60_sin_nada_resuelto_salen_los_tres_en_orden():
    assert [d.nivel for d in plan(60)] == [1, 2, 3]


def test_un_nivel_ya_resuelto_no_se_repite():
    assert plan(60, resueltos={1, 2, 3}) == []


def test_ya_marcada_no_hay_ningun_nivel():
    assert plan(0, marcada=True) == [] and plan(90, marcada=True) == []


def test_sin_jefe_el_nivel_3_se_omite():
    assert resumen(plan(60, equipo=(OTRO,), resueltos={1, 2})) == [(3, [], "sin_jefe", None)]


def test_sin_administradora_el_nivel_1_y_el_2_se_omiten():
    vacio = Administradores(None, None)
    assert resumen(plan(30, admins=vacio, resueltos=set())) == [
        (1, [], "sin_admin", None),
        (2, [], "sin_admin", None),
    ]


def test_sin_segundo_administrador_el_2_va_solo_a_la_administradora():
    assert resumen(plan(30, admins=Administradores(ADMIN, None), resueltos={1})) == [
        (2, ["Rosa"], None, None)
    ]


def test_una_administradora_dada_de_baja_se_omite_pero_el_segundo_sigue_recibiendo():
    assert resumen(plan(30, bajas={ADMIN.telefono}, resueltos={1})) == [(2, ["Luis"], None, None)]
    assert resumen(plan(0, bajas={ADMIN.telefono})) == [(1, [], "baja", None)]


def test_un_inactivo_cuenta_como_si_no_existiera():
    inactivo = Responsable("Rosa", ADMIN.telefono, "ADMINISTRADORA", activo=False)
    assert resumen(plan(0, admins=Administradores(inactivo, SEGUNDO))) == [(1, [], "sin_admin", None)]


def test_el_silencio_de_la_administradora_se_respeta():
    dormida = Responsable("Rosa", ADMIN.telefono, "ADMINISTRADORA", "08:00", "10:00")
    assert resumen(plan(0, admins=Administradores(dormida, SEGUNDO))) == [(1, [], "silencio", None)]


def test_la_misma_persona_en_los_dos_puestos_recibe_un_solo_aviso():
    igual = Administradores(ADMIN, ADMIN)
    assert resumen(plan(30, admins=igual, resueltos={1})) == [(2, ["Rosa"], None, None)]


def test_el_nivel_1_con_mas_de_3_horas_de_atraso_falla_por_atraso():
    assert ATRASO_MAXIMO == timedelta(hours=3)
    assert resumen(plan(181, resueltos=set())[:1]) == [(1, [], None, "atraso")]
    assert resumen(plan(180)[:1]) == [(1, ["Rosa"], None, None)]


@pytest.mark.parametrize(("recordatorio", "jefe"), [(10, 45), (1, 2), (119, 120)])
def test_los_minutos_son_editables_de_1_a_120(recordatorio, jefe):
    regla = ReglaDePublicacion(minutos_recordatorio=recordatorio, minutos_jefe=jefe)
    assert [d.nivel for d in plan(recordatorio, regla=regla, resueltos={1})] == [2]
    assert [d.nivel for d in plan(jefe, regla=regla, resueltos={1, 2})] == [3]


@pytest.mark.parametrize(("recordatorio", "jefe"), [(0, 60), (30, 121), (60, 60), (60, 30), (-5, 60)])
def test_minutos_fuera_de_rango_o_con_el_jefe_antes_no_valen(recordatorio, jefe):
    with pytest.raises(ValueError):
        ReglaDePublicacion(minutos_recordatorio=recordatorio, minutos_jefe=jefe)


def test_apagado_no_decide_nada():
    assert plan(120, regla=ReglaDePublicacion(activo=False)) == []
