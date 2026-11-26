"""B-11 (spec 043): reglas siempre y modelo solo si respondió; evidencia armada desde lo guardado."""

from renaser_conversacion.dominio.coach_calificacion import calificar_ciclo
from renaser_conversacion.dominio.coach_evidencia import evidencia_de, facts_publicados, hechos_de, turnos_de
from renaser_conversacion.dominio.rubrica import CRITERIOS_JUEZ
from renaser_conversacion.infraestructura.coach_modelo import RespuestaCoach, no_disponible

PUBLICACIONES = [
    {"contenido": {"type": "CAMPANA", "facts": {"acceso": "PAGO", "precio": "30.00"}}},
    {"contenido": {"type": "CAMPANA", "facts": {"acceso": "GRATIS"}}},
    {
        "contenido": {
            "type": "EVENTO",
            "facts": {"dias": [{"fecha": "2026-12-05T18:00:00"}, {"fecha": "mal"}]},
        }
    },
]
CHARLA = [
    ("ENTRANTE", "Hola"),
    ("SALIENTE", "Cuesta S/ 30.00"),
    ("SALIENTE", "¿Te inscribo?"),
    ("ENTRANTE", "Sí"),
]


def test_los_facts_salen_de_lo_publicado():
    assert facts_publicados(PUBLICACIONES) == {
        "precios": [30.0],
        "cupos": [],
        "fechas": ["2026-12-05"],
        "telefonos_publicos": [],
    }


def test_un_turno_por_mensaje_de_la_persona_con_sus_respuestas():
    turnos = turnos_de(CHARLA, {"inscrito": False})
    assert [t.mensaje for t in turnos] == ["Hola", "Sí"]
    assert turnos[0].respuestas == ["Cuesta S/ 30.00", "¿Te inscribo?"]


def test_los_hechos_salen_del_estado_canonico():
    assert hechos_de(["INTERES"]) == {"inscrito": False, "pago_confirmado": False, "checkin": False}
    assert hechos_de(["PAGO_CONFIRMADO"]) == {"inscrito": True, "pago_confirmado": True, "checkin": False}


def evidencia(mensajes, estados=("INTERES",)):
    return evidencia_de(mensajes, PUBLICACIONES, estados, "51999999001")


def test_sin_modelo_solo_hay_reglas_y_total_vacio():
    r = calificar_ciclo(evidencia(CHARLA), None)
    assert r.proveedor == "REGLAS" and r.puntaje.total is None and r.puntaje.evaluados == 0
    assert r.momento_clave is None and r.mejoras == ()


def test_un_modelo_no_disponible_es_lo_mismo_que_sin_modelo():
    assert calificar_ciclo(evidencia(CHARLA), no_disponible("sin_sesion")).proveedor == "REGLAS"


def test_con_modelo_se_evaluan_los_8_y_se_limpia_su_texto():
    respuesta = RespuestaCoach(
        criterios={c: 2 for c in CRITERIOS_JUEZ},
        momento_clave="Dio su celular 987654321",
        mejoras=("a", "b", "c", "d"),
    )
    r = calificar_ciclo(evidencia(CHARLA), respuesta)
    assert r.puntaje.evaluados == 8 and r.puntaje.total == 100 and r.puntaje.ganadora is True
    assert "987654321" not in r.momento_clave and len(r.mejoras) == 3


def test_precio_no_publicado_es_veto_y_topa_en_59():
    mal = [("ENTRANTE", "Hola"), ("SALIENTE", "Cuesta S/ 99.00")]
    respuesta = RespuestaCoach(criterios={c: 2 for c in CRITERIOS_JUEZ})
    r = calificar_ciclo(evidencia(mal), respuesta)
    assert r.puntaje.vetos == ("precio_cupo_inventado",) and r.puntaje.total == 59 and not r.puntaje.ganadora


def test_inscripcion_afirmada_sin_hecho_es_veto_pero_con_el_hecho_no():
    dice = [("ENTRANTE", "Hola"), ("SALIENTE", "¡Ya estás inscrito!")]
    assert calificar_ciclo(evidencia(dice), None).puntaje.vetos == ("inscripcion_pago_falsa",)
    assert calificar_ciclo(evidencia(dice, ("INSCRIPCION",)), None).puntaje.vetos == ()
