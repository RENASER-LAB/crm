from datetime import UTC, datetime, time
from zoneinfo import ZoneInfo

import pytest

from renaser_conversacion.dominio import calendario as cal

LIMA = ZoneInfo("America/Lima")
CFG = cal.Configuracion()
# 2026-10-14 es miércoles
MIE = (2026, 10, 14)


def lima(y, m, d, h, mi=0):
    return datetime(y, m, d, h, mi, tzinfo=LIMA).astimezone(UTC)


@pytest.mark.parametrize(
    ("origen", "esperada"),
    [
        ("AGENDA", cal.TRANSACCIONAL),
        ("INSCRIPCION", cal.TRANSACCIONAL),
        ("CAMPANA", cal.COMERCIAL),
        ("RESPUESTA", None),
        ("MANUAL", None),
        ("POSTULACION", None),
    ],
)
def test_clase_por_origen(origen, esperada):
    assert cal.clase(origen) == esperada


@pytest.mark.parametrize(
    ("h", "mi", "permitido"),
    [(7, 59, False), (8, 0, True), (19, 59, True), (20, 0, False)],
)
def test_bordes_del_horario(h, mi, permitido):
    d = cal.decidir(CFG, cal.Conteos(), lima(*MIE, h, mi), cal.COMERCIAL)
    assert d.permitido is permitido
    if not permitido:
        assert d.motivo == cal.MOTIVO_HORARIO and d.decision == cal.REPROGRAMADO


def test_antes_de_abrir_reprograma_a_las_8_del_mismo_dia():
    d = cal.decidir(CFG, cal.Conteos(), lima(*MIE, 7, 59), cal.TRANSACCIONAL)
    assert d.retry_after == lima(*MIE, 8)


def test_21_30_reprograma_a_las_8_del_dia_siguiente():
    d = cal.decidir(CFG, cal.Conteos(), lima(*MIE, 21, 30), cal.COMERCIAL)
    assert d.retry_after == lima(2026, 10, 15, 8)


def test_horario_gana_a_los_topes():
    lleno = cal.Conteos(comercial_dia=9, comercial_semana=9, transaccional_dia=9)
    assert cal.decidir(CFG, lleno, lima(*MIE, 22), cal.COMERCIAL).motivo == cal.MOTIVO_HORARIO


def test_tope_transaccional_dia():
    assert cal.decidir(CFG, cal.Conteos(transaccional_dia=2), lima(*MIE, 10), cal.TRANSACCIONAL).permitido
    d = cal.decidir(CFG, cal.Conteos(transaccional_dia=3), lima(*MIE, 10), cal.TRANSACCIONAL)
    assert (d.decision, d.motivo) == (cal.REPROGRAMADO, cal.MOTIVO_TRANSACCIONAL)
    assert d.retry_after == lima(2026, 10, 15, 8)


def test_transaccional_no_cuenta_contra_el_tope_comercial():
    lleno = cal.Conteos(comercial_dia=1, comercial_semana=3)
    assert cal.decidir(CFG, lleno, lima(*MIE, 10), cal.TRANSACCIONAL).permitido


def test_tope_comercial_dia_reprograma_a_manana():
    d = cal.decidir(CFG, cal.Conteos(comercial_dia=1, comercial_semana=1), lima(*MIE, 10), cal.COMERCIAL)
    assert (d.decision, d.motivo, d.retry_after) == (
        cal.REPROGRAMADO,
        cal.MOTIVO_PERSONA,
        lima(2026, 10, 15, 8),
    )


def test_tope_comercial_semana_reprograma_al_lunes():
    d = cal.decidir(CFG, cal.Conteos(comercial_dia=0, comercial_semana=3), lima(*MIE, 10), cal.COMERCIAL)
    assert d.motivo == cal.MOTIVO_PERSONA and d.retry_after == lima(2026, 10, 19, 8)


def test_domingo_reprograma_al_lunes_siguiente():
    d = cal.decidir(CFG, cal.Conteos(comercial_semana=3), lima(2026, 10, 18, 10), cal.COMERCIAL)
    assert d.retry_after == lima(2026, 10, 19, 8)


def test_cambio_de_dia_y_semana_en_zona_local_no_utc():
    # Domingo 23:30 en Lima ya es lunes en UTC: la semana local no cambió todavía.
    domingo_noche = lima(2026, 10, 18, 23, 30)
    assert cal.inicio_semana(CFG, domingo_noche) == lima(2026, 10, 12, 0)
    assert cal.inicio_dia(CFG, domingo_noche) == lima(2026, 10, 18, 0)
    assert cal.inicio_semana(CFG, lima(2026, 10, 19, 8)) == lima(2026, 10, 19, 0)


def test_reserva_de_cupo_con_transaccional_pendiente():
    cfg = cal.Configuracion(tope_comercial_dia=2)
    uno = cal.Conteos(comercial_dia=1, comercial_semana=1)
    assert cal.decidir(cfg, uno, lima(*MIE, 10), cal.COMERCIAL).permitido
    d = cal.decidir(cfg, uno, lima(*MIE, 10), cal.COMERCIAL, transaccional_pendiente=True)
    assert d.motivo == cal.MOTIVO_PERSONA and d.decision == cal.REPROGRAMADO
    # con el tope por defecto (1/día) un transaccional pendiente aparta el único cupo
    assert not cal.decidir(CFG, cal.Conteos(), lima(*MIE, 10), cal.COMERCIAL, True).permitido
    assert cal.decidir(CFG, cal.Conteos(), lima(*MIE, 10), cal.COMERCIAL, False).permitido


def test_reserva_no_afecta_al_transaccional():
    assert cal.decidir(CFG, cal.Conteos(), lima(*MIE, 10), cal.TRANSACCIONAL, True).permitido


def test_tope_cero_suprime_sin_reintento():
    d = cal.decidir(cal.Configuracion(tope_comercial_dia=0), cal.Conteos(), lima(*MIE, 10), cal.COMERCIAL)
    assert (d.decision, d.motivo, d.retry_after) == (cal.SUPRIMIDO, cal.MOTIVO_PERSONA, None)
    cfg = cal.Configuracion(tope_transaccional_dia=0)
    d = cal.decidir(cfg, cal.Conteos(), lima(*MIE, 10), cal.TRANSACCIONAL)
    assert d.decision == cal.SUPRIMIDO and d.retry_after is None


def test_otra_zona_y_horario_configurable():
    cfg = cal.Configuracion(zona="America/Mexico_City", hora_inicio=time(9), hora_fin=time(18))
    ahora = datetime(2026, 10, 14, 15, 0, tzinfo=UTC)  # 09:00 en Ciudad de México
    assert cal.decidir(cfg, cal.Conteos(), ahora, cal.COMERCIAL).permitido


def test_el_cuarto_transaccional_del_dia_se_difiere_a_manana_a_cualquier_hora():
    """Entrada, recordatorio, ubicación y encuesta de una persona el mismo día: con el tope por defecto (3)
    el cuarto no sale ese día, sea cual sea. Hacía fallar a ratos la e2e de números, que los junta."""
    for hora, minuto in ((9, 0), (13, 0), (17, 32), (19, 59)):
        ahora = lima(*MIE, hora, minuto)
        for ya_salieron in range(3):
            assert cal.decidir(
                CFG, cal.Conteos(transaccional_dia=ya_salieron), ahora, cal.TRANSACCIONAL
            ).permitido
        d = cal.decidir(CFG, cal.Conteos(transaccional_dia=3), ahora, cal.TRANSACCIONAL)
        assert (d.decision, d.motivo) == (cal.REPROGRAMADO, cal.MOTIVO_TRANSACCIONAL)
        assert d.retry_after == lima(2026, 10, 15, 8)


def test_sin_fila_de_calendario_una_cuenta_no_envia_de_noche():
    """Una cuenta sin `calendario_contacto` usa 08:00-20:00 de Lima: la e2e de números dependía de la hora."""
    assert cal.decidir(CFG, cal.Conteos(), lima(*MIE, 19, 59), cal.TRANSACCIONAL).permitido
    d = cal.decidir(CFG, cal.Conteos(), lima(*MIE, 20, 30), cal.TRANSACCIONAL)
    assert (d.decision, d.motivo) == (cal.REPROGRAMADO, cal.MOTIVO_HORARIO)
    abierto = cal.Configuracion(hora_inicio=time(0), hora_fin=time(23, 59), tope_transaccional_dia=20)
    assert cal.decidir(
        abierto, cal.Conteos(transaccional_dia=10), lima(*MIE, 20, 30), cal.TRANSACCIONAL
    ).permitido
