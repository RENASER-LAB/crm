"""B-05 (spec 042, FR-09, FR-11, FR-12, A-04): el plan de alertas, puro y con tiempos sintéticos."""

from datetime import UTC, datetime, timedelta
from zoneinfo import ZoneInfo

from renaser_conversacion.dominio.escalamiento import (
    PlanDeAlertas,
    ReglaDeEscalamiento,
    Responsable,
    programadas,
)

T0 = datetime(2026, 11, 26, 15, 0, tzinfo=UTC)  # 10:00 en Lima
LIMA = ZoneInfo("America/Lima")
REGLA = ReglaDeEscalamiento(activo=True, minutos_siguiente=5, minutos_jefe=15)
ANA = Responsable("Ana", "51999000001", "RESPONSABLE")
BETO = Responsable("Beto", "51999000002", "RESPONSABLE")
KELIN = Responsable("Kelin", "51999000003", "JEFE")
EQUIPO = [ANA, BETO, KELIN]


def plan(minutos, *, responsables=EQUIPO, regla=REGLA, avisados=(), resueltos=(), bajas=(), abierto=T0):
    return PlanDeAlertas.siguientes(
        abierto_en=abierto,
        regla=regla,
        responsables=responsables,
        resueltos=set(resueltos),
        avisados=set(avisados),
        bajas=set(bajas),
        ahora=T0 + timedelta(minutes=minutos),
        zona=LIMA,
    )


def a_quien(decisiones):
    return [(d.nivel, d.responsable.nombre if d.responsable else None, d.omitir_por) for d in decisiones]


def test_programadas_son_t0_mas_cinco_y_mas_quince():
    assert programadas(T0, REGLA) == {1: T0, 2: T0 + timedelta(minutes=5), 3: T0 + timedelta(minutes=15)}


def test_en_t0_solo_toca_la_alerta_1_al_primero():
    assert a_quien(plan(0)) == [(1, "Ana", None)]


def test_a_los_5_minutos_toca_la_2_al_siguiente_y_a_los_15_la_3_al_jefe():
    assert a_quien(plan(5, resueltos={1}, avisados={ANA.telefono})) == [(2, "Beto", None)]
    assert a_quien(plan(15, resueltos={1, 2}, avisados={ANA.telefono, BETO.telefono})) == [(3, "Kelin", None)]


def test_el_worker_que_llega_tarde_resuelve_los_tres_niveles_en_orden():
    assert [d.nivel for d in plan(20)] == [1, 2, 3]


def test_sin_nada_vencido_no_toca_nada_y_lo_resuelto_no_se_repite():
    assert plan(4, resueltos={1}) == []
    assert [d.nivel for d in plan(20, resueltos={1, 2})] == [3]


def test_sin_segundo_responsable_la_2_se_omite_y_el_reloj_de_la_3_sigue():
    unico = [ANA]
    assert a_quien(plan(20, responsables=unico)) == [
        (1, "Ana", None),
        (2, None, "sin_siguiente"),
        (3, None, "sin_jefe"),
    ]


def test_si_el_jefe_ya_recibio_una_alerta_la_3_se_omite():
    solo = [ANA, KELIN]
    assert a_quien(plan(20, responsables=solo)) == [
        (1, "Ana", None),
        (2, "Kelin", None),
        (3, None, "ya_avisado"),
    ]


def test_si_el_jefe_es_el_primero_la_3_se_omite_por_ya_avisado():
    assert a_quien(plan(20, responsables=[KELIN, BETO])) == [
        (1, "Kelin", None),
        (2, "Beto", None),
        (3, None, "ya_avisado"),
    ]


def test_un_responsable_con_baja_se_omite_y_la_cadena_sigue():
    assert a_quien(plan(20, bajas={BETO.telefono})) == [
        (1, "Ana", None),
        (2, None, "baja"),
        (3, "Kelin", None),
    ]


def test_los_inactivos_no_cuentan_y_el_orden_lo_da_la_lista():
    inactivo = Responsable("Ana", ANA.telefono, "RESPONSABLE", activo=False)
    assert a_quien(plan(20, responsables=[inactivo, BETO, KELIN])) == [
        (1, "Beto", None),
        (2, "Kelin", None),
        (3, None, "ya_avisado"),
    ]


def test_con_las_alertas_apagadas_no_hay_nada_que_enviar():
    assert plan(20, regla=ReglaDeEscalamiento(activo=False, minutos_siguiente=5, minutos_jefe=15)) == []


def test_los_minutos_cambiados_cambian_los_tiempos():
    regla = ReglaDeEscalamiento(activo=True, minutos_siguiente=1, minutos_jefe=2)
    assert [d.nivel for d in plan(1, regla=regla)] == [1, 2]
    assert [d.nivel for d in plan(2, regla=regla)] == [1, 2, 3]


def test_el_silencio_de_22_a_07_omite_a_ese_responsable_a_toda_otra_hora_se_avisa():
    nocturno = Responsable("Ana", ANA.telefono, "RESPONSABLE", silencio_desde="22:00", silencio_hasta="07:00")
    madrugada = T0 + timedelta(hours=12)  # 03:00 en Lima
    de_madrugada = PlanDeAlertas.siguientes(
        abierto_en=madrugada,
        regla=REGLA,
        responsables=[nocturno, BETO, KELIN],
        resueltos=set(),
        avisados=set(),
        bajas=set(),
        ahora=madrugada,
        zona=LIMA,
    )
    assert a_quien(de_madrugada) == [(1, None, "silencio")]
    de_dia = plan(0, responsables=[nocturno, BETO, KELIN])
    assert a_quien(de_dia) == [(1, "Ana", None)]
