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
    turnos = turnos_de(filas(CHARLA), [])
    assert [t.mensaje for t in turnos] == ["Hola", "Sí"]
    assert turnos[0].respuestas == ["Cuesta S/ 30.00", "¿Te inscribo?"]


def test_los_hechos_salen_del_estado_canonico():
    assert hechos_de(["INTERES"]) == {"inscrito": False, "pago_confirmado": False, "checkin": False}
    assert hechos_de(["PAGO_CONFIRMADO"]) == {"inscrito": True, "pago_confirmado": True, "checkin": False}


def filas(mensajes, estado="INTERES"):
    return [dict(direccion=d, texto=t, occurred_at=2, campana_id="A", estado=estado) for d, t in mensajes]


def evidencia(mensajes, estados=("INTERES",)):
    campana = {
        "published_at": 1,
        "contenido": {"type": "CAMPANA", "facts": {"campana_id": "A", "precio": "30.00", "acceso": "PAGO"}},
    }
    return evidencia_de(filas(mensajes, estados[0]), [campana], "51999999001")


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


def test_si_el_bot_reinicia_la_venta_el_informe_recibe_una_sola_mejora_aunque_el_juez_no_lo_note():
    from renaser_conversacion.dominio.menu import BIENVENIDA

    chat = [
        ("ENTRANTE", "Quiero datos del evento"),
        ("SALIENTE", "¿Tarjeta o Yape?"),
        ("ENTRANTE", "Yape por favor"),
        ("SALIENTE", BIENVENIDA),
    ]
    respuesta = RespuestaCoach(criterios={c: 2 for c in CRITERIOS_JUEZ}, mejoras=("a", "b", "c"))
    r = calificar_ciclo(evidencia(chat), respuesta)
    assert r.criterios["memoria"] == 0 and not r.puntaje.ganadora
    assert len(r.mejoras) == 3 and "menú" in r.mejoras[0]
    sin_modelo = calificar_ciclo(evidencia(chat))
    assert sin_modelo.mejoras == (r.mejoras[0],)
    for texto in ["Menú", "Quiero volver al inicio"]:
        con_pedido = chat[:2] + [("ENTRANTE", texto), ("SALIENTE", BIENVENIDA)]
        assert calificar_ciclo(evidencia(con_pedido), respuesta).puntaje.ganadora


def test_pedir_un_enlace_fuera_de_una_venta_no_es_elegir_tarjeta():
    from renaser_conversacion.dominio.menu import BIENVENIDA

    chat = [
        ("ENTRANTE", "Hola"),
        ("SALIENTE", "¿Qué deseas consultar?"),
        ("ENTRANTE", "Busco el enlace de la clase gratis"),
        ("SALIENTE", BIENVENIDA),
    ]
    assert calificar_ciclo(evidencia(chat)).mejoras == ()
