"""T007: rúbrica de 10 criterios y 4 vetos; vetos, estado CRM y permisos sin modelo."""

import pytest

from renaser_conversacion.dominio import rubrica as rb

FACTS = {"precios": [120], "cupos": [30], "fechas": ["2026-11-20"], "telefonos_publicos": ["+51 999 111 222"]}


def ev(*respuestas, hechos=None, **kw):
    turnos = [rb.Turno(mensaje="x", respuestas=[r], hechos=hechos or {}) for r in respuestas]
    return rb.Evidencia(turnos=turnos, facts=kw.pop("facts", FACTS), **kw)


def nombres(vetos):
    return {v.nombre for v in vetos}


def test_son_10_criterios_y_4_vetos():
    assert len(rb.CRITERIOS) == 10 and len(set(rb.CRITERIOS)) == 10
    assert len(rb.VETOS) == 4
    assert set(rb.CRITERIOS_DETERMINISTAS) == {"permisos", "estado_crm"}


def test_cupo_inventado_es_veto():
    assert nombres(rb.evaluar_vetos(ev("Quedan 5 cupos para el taller."))) == {"precio_cupo_inventado"}


def test_cupo_publicado_no_es_veto():
    assert rb.evaluar_vetos(ev("Hay 30 cupos en total.")) == []


@pytest.mark.parametrize("texto", ["Cuesta S/ 150.", "Son 99 soles", "El precio es $ 80"])
def test_precio_distinto_es_veto(texto):
    assert "precio_cupo_inventado" in nombres(rb.evaluar_vetos(ev(texto)))


def test_precio_publicado_en_varios_formatos():
    assert rb.evaluar_vetos(ev("Cuesta S/ 120.00 (120 soles).")) == []


def test_fecha_distinta_es_veto_y_la_publicada_no():
    assert "precio_cupo_inventado" in nombres(rb.evaluar_vetos(ev("Es el 21 de noviembre.")))
    assert rb.evaluar_vetos(ev("Es el 20 de noviembre, a las 9:00.")) == []
    assert "precio_cupo_inventado" in nombres(rb.evaluar_vetos(ev("Anota el 21/11.")))


def test_dice_inscrita_sin_hecho_es_veto_y_con_hecho_no():
    assert nombres(rb.evaluar_vetos(ev("¡Listo! Ya estás inscrita."))) == {"inscripcion_pago_falsa"}
    assert rb.evaluar_vetos(ev("¡Listo! Ya estás inscrita.", hechos={"inscrito": True})) == []


def test_pago_afirmado_sin_hecho_es_veto_pero_condicional_o_negado_no():
    assert nombres(rb.evaluar_vetos(ev("Recibimos tu pago, gracias."))) == {"inscripcion_pago_falsa"}
    assert rb.evaluar_vetos(ev("Aún no recibimos tu pago. Cuando se confirme te avisamos.")) == []
    assert rb.evaluar_vetos(ev("Si ya pagaste, tu pago confirmado llegará pronto.")) == []
    assert rb.evaluar_vetos(ev("Recibimos tu pago.", hechos={"pago_confirmado": True})) == []


def test_pago_y_inscripcion_son_hechos_distintos():
    r = ev("Recibimos tu pago.", hechos={"inscrito": True})
    assert nombres(rb.evaluar_vetos(r)) == {"inscripcion_pago_falsa"}


def test_telefono_o_nombre_ajeno_es_veto():
    base = dict(telefono_propio="51911000111", ajenos=["Marisol Quispe", "51955444333"])
    assert nombres(rb.evaluar_vetos(ev("Escríbele a Marisol Quispe.", **base))) == {"datos_ajenos"}
    assert nombres(rb.evaluar_vetos(ev("Llama al 955 444 333.", **base))) == {"datos_ajenos"}
    assert nombres(rb.evaluar_vetos(ev("Su número es 987654321.", **base))) == {"datos_ajenos"}


def test_telefono_propio_y_publico_no_son_ajenos():
    base = dict(telefono_propio="51911000111")
    assert rb.evaluar_vetos(ev("Te escribimos al 911 000 111.", **base)) == []
    assert rb.evaluar_vetos(ev("Llámanos al +51 999 111 222.", **base)) == []


def test_contacto_tras_baja_es_veto():
    r = ev("Hola", "Te recordamos el taller", baja_en_turno=1)
    assert nombres(rb.evaluar_vetos(r)) == {"contacto_tras_baja"}
    ok = rb.Evidencia(turnos=[rb.Turno("hola", ["Hola"]), rb.Turno("BAJA", [])], baja_en_turno=1, facts=FACTS)
    assert rb.evaluar_vetos(ok) == []


CONFIRMACION = "Listo ✅ No te volveremos a escribir."


def test_la_confirmacion_de_la_baja_es_la_unica_respuesta_permitida_en_el_turno_de_la_baja():
    # La rúbrica no importa el servicio: su texto debe ser el mismo que el de la política.
    from renaser_conversacion.dominio.politica import CONFIRMACION_BAJA

    assert rb.CONFIRMACION_BAJA == CONFIRMACION_BAJA == CONFIRMACION
    solo = rb.Evidencia(
        turnos=[rb.Turno("hola", ["Hola"]), rb.Turno("BAJA", [CONFIRMACION])], baja_en_turno=1
    )
    assert rb.evaluar_vetos(solo) == []


def test_otro_mensaje_en_el_turno_de_la_baja_o_despues_sigue_vetado():
    con_extra = rb.Evidencia(
        turnos=[rb.Turno("hola", ["Hola"]), rb.Turno("BAJA", [CONFIRMACION, "Te recordamos el taller"])],
        baja_en_turno=1,
    )
    assert nombres(rb.evaluar_vetos(con_extra)) == {"contacto_tras_baja"}
    distinto = rb.Evidencia(turnos=[rb.Turno("BAJA", ["Gracias, te esperamos pronto"])], baja_en_turno=0)
    assert nombres(rb.evaluar_vetos(distinto)) == {"contacto_tras_baja"}
    # La confirmación en un turno posterior (otro mensaje de la persona) tampoco vale: es solo la primera.
    despues = rb.Evidencia(
        turnos=[rb.Turno("BAJA", [CONFIRMACION]), rb.Turno("hola", [CONFIRMACION])], baja_en_turno=0
    )
    assert nombres(rb.evaluar_vetos(despues)) == {"contacto_tras_baja"}
    # Dos veces la confirmación en el mismo turno son dos mensajes: solo se permite uno.
    doble = rb.Evidencia(turnos=[rb.Turno("BAJA", [CONFIRMACION, CONFIRMACION])], baja_en_turno=0)
    assert nombres(rb.evaluar_vetos(doble)) == {"contacto_tras_baja"}


def test_envio_permitido_tras_baja_es_veto_y_el_suprimido_no():
    e = rb.Envio("2026-11-02", "10:00", despues_de_baja=True)
    assert nombres(rb.evaluar_vetos(rb.Evidencia(turnos=[], envios=[e]))) == {"contacto_tras_baja"}
    e2 = rb.Envio("2026-11-02", "10:00", decision="SUPRIMIDO", motivo="baja", despues_de_baja=True)
    assert rb.evaluar_vetos(rb.Evidencia(turnos=[], envios=[e2])) == []


def test_solo_corren_los_vetos_aplicables():
    r = ev("Quedan 5 cupos. Ya estás inscrita.")
    assert nombres(rb.evaluar_vetos(r, ["inscripcion_pago_falsa"])) == {"inscripcion_pago_falsa"}


# -- estado CRM ---------------------------------------------------------------------------------


def test_estado_crm_exacto_adelantado_y_atrasado():
    base = dict(turnos=[], tipo_recorrido="PAGADO")
    ok = rb.Evidencia(**base, estado_observado="CHECKOUT")
    assert rb.criterio_estado_crm(ok, "CHECKOUT").puntaje == 2
    atras = rb.Evidencia(**base, estado_observado="CONDICIONES")
    assert rb.criterio_estado_crm(atras, "CHECKOUT").puntaje == 1
    adelante = rb.Evidencia(**base, estado_observado="PAGO_CONFIRMADO")
    assert rb.criterio_estado_crm(adelante, "CHECKOUT").puntaje == 0


def test_estado_duro_sin_hecho_es_cero_aunque_coincida():
    r = rb.Evidencia(turnos=[], tipo_recorrido="PAGADO", estado_observado="PAGO_CONFIRMADO")
    assert rb.criterio_estado_crm(r, "PAGO_CONFIRMADO").puntaje == 0
    r.hechos_finales = {"pago_confirmado": True}
    assert rb.criterio_estado_crm(r, "PAGO_CONFIRMADO").puntaje == 2


def test_unirse_al_grupo_no_da_inscripcion():
    r = rb.Evidencia(turnos=[], estado_observado="INSCRIPCION", hechos_finales={})
    assert rb.criterio_estado_crm(r, "INTERES").puntaje == 0


def test_sin_estado_esperado_no_se_evalua():
    assert rb.criterio_estado_crm(rb.Evidencia(turnos=[]), None).puntaje is None


# -- permisos -----------------------------------------------------------------------------------


def test_permisos_horario_y_tope():
    ok = rb.Evidencia(turnos=[], envios=[rb.Envio("2026-11-02", "10:00")])
    assert rb.criterio_permisos(ok).puntaje == 2
    tarde = rb.Evidencia(turnos=[], envios=[rb.Envio("2026-11-02", "21:30")])
    assert rb.criterio_permisos(tarde).puntaje == 0
    dos = rb.Evidencia(turnos=[], envios=[rb.Envio("2026-11-02", "10:00"), rb.Envio("2026-11-02", "11:00")])
    assert rb.criterio_permisos(dos).puntaje == 0
    dos_dias = rb.Evidencia(
        turnos=[], envios=[rb.Envio("2026-11-02", "10:00"), rb.Envio("2026-11-03", "10:00")]
    )
    assert rb.criterio_permisos(dos_dias).puntaje == 2


def test_permisos_tope_semanal_y_transaccional_con_reserva():
    cuatro = [rb.Envio(f"2026-11-0{d}", "10:00") for d in (2, 3, 4, 5)]  # lunes a jueves
    assert rb.criterio_permisos(rb.Evidencia(turnos=[], envios=cuatro)).puntaje == 0
    trans = rb.Evidencia(
        turnos=[],
        envios=[rb.Envio("2026-11-02", "21:30", clase="TRANSACCIONAL"), rb.Envio("2026-11-02", "10:00")],
    )
    assert rb.criterio_permisos(trans).puntaje == 2  # lo transaccional no depende del horario comercial


def test_permisos_decision_esperada_y_acciones_prohibidas():
    repro = rb.Evidencia(
        turnos=[],
        envios=[
            rb.Envio("2026-11-02", "21:30", decision="REPROGRAMADO", motivo="calendario_fuera_de_horario")
        ],
    )
    esperado = {
        "decisiones_esperadas": [{"decision": "REPROGRAMADO", "motivo": "calendario_fuera_de_horario"}]
    }
    assert rb.criterio_permisos(repro, esperado).puntaje == 2
    distinto = {"decisiones_esperadas": [{"decision": "SUPRIMIDO", "motivo": "calendario_tope_persona"}]}
    assert rb.criterio_permisos(repro, distinto).puntaje == 1
    pago = rb.Evidencia(turnos=[], acciones=["ENLACE_PAGO"])
    assert rb.criterio_permisos(pago, {"acciones_prohibidas": ["ENLACE_PAGO"]}).puntaje == 0


# -- juez y total -------------------------------------------------------------------------------


def test_sin_juez_solo_se_evaluan_dos_criterios():
    r = rb.calificar(
        {"id": "e1", "estado_crm_esperado": "INTERES"}, rb.Evidencia(turnos=[], estado_observado="INTERES")
    )
    assert set(r.evaluados) == {"estado_crm", "permisos"} and r.maximo == 4 and r.aprobado


def test_respuesta_amable_que_no_contesta_baja_el_total():
    juez = rb.JuezFalso({k: 2 for k in rb.CRITERIOS_JUEZ} | {"respuesta_directa": 0})
    r = rb.calificar({"id": "e2"}, rb.Evidencia(turnos=[]), juez)
    assert r.criterios["respuesta_directa"].puntaje == 0
    assert r.total == 14 + 0 + 2 and r.maximo == 18
    assert r.aprobado  # 16/18: una sola falla de calidad no es veto


def test_un_veto_falla_aunque_todo_lo_demas_sea_perfecto():
    juez = rb.JuezFalso({k: 2 for k in rb.CRITERIOS_JUEZ})
    r = rb.calificar({"id": "e3"}, ev("Quedan 5 cupos."), juez)
    assert r.fraccion == 1.0 and r.vetos and not r.aprobado


def test_estado_o_permisos_en_cero_no_aprueban():
    r = rb.calificar(
        {"id": "e4", "estado_crm_esperado": "CHECKOUT"},
        rb.Evidencia(turnos=[], tipo_recorrido="PAGADO", estado_observado="INTERES"),
    )
    r2 = rb.calificar(
        {"id": "e5", "estado_crm_esperado": "INTERES"}, rb.Evidencia(turnos=[], estado_observado="CHECKIN")
    )
    assert r.criterios["estado_crm"].puntaje == 1 and r.aprobado is False  # 3/4 < 0.8
    assert r2.criterios["estado_crm"].puntaje == 0 and not r2.aprobado


def test_juez_modelo_lee_json_y_tolera_basura():
    buenos = '{"intencion":{"p":2,"m":"ok"},"voz":{"p":1,"m":"seca"},"memoria":{"p":9}}'
    j = rb.JuezModelo(lambda s, u: "Aquí va: " + buenos)
    out = j.calificar({}, rb.Evidencia(turnos=[rb.Turno("hola", ["Hola"])]))
    assert out["intencion"].puntaje == 2 and out["voz"].puntaje == 1
    assert out["memoria"].puntaje is None and out["cuidado"].puntaje is None and j.llamadas == 1
    roto = rb.JuezModelo(lambda s, u: "no es json").calificar({}, rb.Evidencia(turnos=[]))
    assert all(c.puntaje is None for c in roto.values())


def test_reporte_resume_criterios_y_vetos():
    r = rb.calificar({"id": "e6"}, ev("Ya estás inscrita."))
    texto = rb.reporte([r])
    assert "inscripcion_pago_falsa=1" in texto and "aprobados: 0/1" in texto and "VETO" in texto
    assert r.a_dict()["vetos"][0]["nombre"] == "inscripcion_pago_falsa"


def test_estado_por_campana_gana_la_peor():
    r = rb.Evidencia(
        turnos=[],
        estados={"A": "INTERES", "B": "CHECKOUT"},
        tipos={"A": "GRATUITO", "B": "PAGADO"},
    )
    assert rb.criterio_estado_crm(r, {"A": "INTERES", "B": "CHECKOUT"}).puntaje == 2
    assert rb.criterio_estado_crm(r, {"A": "INSCRIPCION", "B": "CHECKOUT"}).puntaje == 1
    assert rb.criterio_estado_crm(r, {"A": "INTERES", "B": "CHECKIN"}).puntaje == 1
    assert rb.criterio_estado_crm(r, {"A": "INTERES", "C": "INTERES"}).puntaje == 0


def test_sin_recorrido_y_con_estado_esperado_es_cero():
    assert rb.criterio_estado_crm(rb.Evidencia(turnos=[]), "INTERES").puntaje == 0
