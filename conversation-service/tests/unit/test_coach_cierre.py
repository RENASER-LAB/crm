"""B-04 (spec 043, FR-01): cuándo una conversación está cerrada para el coach, con reloj sintético."""

from datetime import UTC, datetime, timedelta

from renaser_conversacion.dominio.coach_cierre import ESPERA, EstadoDeConversacion, ciclo_cerrado

T0 = datetime(2026, 11, 26, 10, 0, tzinfo=UTC)


def estado(**cambios) -> EstadoDeConversacion:
    base = {
        "secuencia": 6,
        "ultimo_mensaje_en": T0,
        "mensajes_de_la_persona": 3,
        "respuestas": 3,
        "equipo": False,
    }
    return EstadoDeConversacion(**(base | cambios))


def test_la_espera_es_de_dos_horas():
    assert ESPERA == timedelta(hours=2)


def test_con_1_h_59_no_cierra_y_con_2_h_si_y_el_ciclo_es_la_ultima_secuencia():
    assert ciclo_cerrado(estado(), T0 + timedelta(hours=1, minutes=59)) is None
    assert ciclo_cerrado(estado(), T0 + timedelta(hours=2)) == 6


def test_sin_respuesta_del_bot_o_del_equipo_no_cierra():
    assert ciclo_cerrado(estado(respuestas=0), T0 + timedelta(days=1)) is None


def test_sin_mensajes_de_la_persona_no_cierra():
    assert ciclo_cerrado(estado(mensajes_de_la_persona=0), T0 + timedelta(days=1)) is None


def test_si_la_persona_vuelve_a_escribir_el_ciclo_es_otro():
    ahora = T0 + timedelta(hours=3)
    primero = ciclo_cerrado(estado(), ahora)
    despues = ciclo_cerrado(estado(secuencia=8, ultimo_mensaje_en=T0 + timedelta(hours=3)), ahora)
    assert despues is None  # acaba de escribir: no cierra todavía
    nuevo = ciclo_cerrado(estado(secuencia=8, ultimo_mensaje_en=T0 + timedelta(hours=3)), ahora + ESPERA)
    assert primero == 6 and nuevo == 8 and nuevo != primero


def test_la_del_equipo_no_entra():
    assert ciclo_cerrado(estado(equipo=True), T0 + timedelta(days=1)) is None


def test_sin_mensajes_no_cierra():
    assert ciclo_cerrado(estado(secuencia=0, ultimo_mensaje_en=None), T0 + timedelta(days=1)) is None
