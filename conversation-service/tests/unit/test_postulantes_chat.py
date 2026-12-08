"""El chat de postulantes sin base (spec 014): texto de salida y de vuelta, respaldo sin IA, validador de
la IA, selección de postulación y las respuestas que compone el código con los hechos de EX (puntos 13,
20, 23 y 33-38; AC-20 a AC-28, AC-33 a AC-37 y AC-41)."""

import re
from datetime import UTC, datetime, timedelta

import pytest
from postulantes_util import contexto_json, listado_json, resumen_json

from renaser_conversacion.agentes.coordinador import (
    INSTRUCCIONES_POSTULANTES,
    INSTRUCCIONES_POSTULANTES_VERSION,
    MotorFake,
)
from renaser_conversacion.agentes.validadores import validar_postulante
from renaser_conversacion.dominio import postulantes
from renaser_conversacion.dominio import postulantes_chat as chat
from renaser_conversacion.dominio.contrato_ex import ContextoEX, ListadoEX
from renaser_conversacion.dominio.contratos import ContenidoInteractivo
from renaser_conversacion.dominio.modelos import DatoCaptado, SalidaPostulante

AHORA = datetime.now(UTC)


def ctx(fixture=None, ref="pw_" + "a" * 32, **cambios) -> ContextoEX:
    return ContextoEX.model_validate(contexto_json(ref, fixture, **cambios))


@pytest.mark.parametrize(
    ("texto", "esperado"),
    [
        ("MENÚ", "menu"),
        ("menu", "menu"),
        ("Hola, menú por favor", "menu"),
        ("inicio", "menu"),
        ("eventos", "eventos"),
        ("quiero ver los eventos", "eventos"),
        ("ver los próximos eventos de RENASER", "eventos"),
        ("hola", None),
        ("¿Cómo va mi postulación a Asistente de Eventos?", None),
        ("Quiero saber del evento de mi vacante de asistente de eventos en Lima por favor", None),
    ],
)
def test_texto_de_salida_con_los_ejemplos_del_punto_20(texto, esperado):
    assert chat.texto_salida(texto) == esperado


@pytest.mark.parametrize(
    ("texto", "vuelve"),
    [
        ("¿Cómo va mi postulación?", True),
        ("mi postulación", True),
        ("¿qué sueldo ofrece mi vacante?", True),
        ("¿me descartaron de la postulación?", True),
        ("¿En qué etapa estoy?", True),
        # La palabra sola o el trámite del evento no devuelven la conversación.
        ("Taller: tu postulación exitosa", False),
        ("Postulación y empleo 2026", False),
        ("¿cómo va mi proceso de inscripción?", False),
        ("Rosa Pérez", False),
        ("sí", False),
        ("resultado", False),
        ("la etapa 2 del evento", False),
    ],
)
def test_texto_de_vuelta_solo_con_una_peticion_explicita(texto, vuelve):
    assert chat.es_texto_vuelta(texto) is vuelve


@pytest.mark.parametrize(
    ("texto", "accion"),
    [
        ("me pasas con un asesor", "PERSONA"),
        ("hablar con alguien", "PERSONA"),
        ("¿me pueden llamar?", "PERSONA"),
        ("quiero hablar con el equipo", "PERSONA"),
        ("eventos", "EVENTOS"),
        ("MENÚ", "EVENTOS"),
        ("¿cómo voy?", "PROCESO"),
        ("¿qué horario tiene?", "PROCESO"),
    ],
)
def test_respaldo_por_palabras_sin_ia(texto, accion):
    assert chat.respaldo(texto) == accion


def test_saludo_simple_sin_palabra_de_salida():
    assert chat.es_saludo_simple("hola") and chat.es_saludo_simple("buenas tardes")
    assert not chat.es_saludo_simple("menú") and not chat.es_saludo_simple("¿cómo va mi postulación?")


def test_validador_fuerza_datos_vacios_y_descarta_lo_que_no_recibio():
    contexto = {"faqs": [{"id": "faq-1"}], "postulaciones": [{"ref": "pw_1"}]}
    dato = DatoCaptado(campo="nombre", valor="Ana", evidencia="soy Ana")
    salida = validar_postulante(
        SalidaPostulante(
            accion="VACANTE", temas=["horario", "horario"], postulacion="pw_ajena", datos=[dato]
        ),
        contexto,
    )
    assert salida.datos == [] and salida.postulacion is None and salida.temas == ["horario"]
    ajena = validar_postulante(SalidaPostulante(accion="DUDA", fuentes=["faq-otra"]), contexto)
    assert ajena.accion == "OTRO" and ajena.fuentes == []
    sin_faq = validar_postulante(SalidaPostulante(accion="DUDA", fuentes=[]), contexto)
    assert sin_faq.accion == "OTRO"
    propia = validar_postulante(
        SalidaPostulante(accion="DUDA", fuentes=["faq-1"], postulacion="pw_1"), contexto
    )
    assert propia.accion == "DUDA" and propia.fuentes == ["faq-1"] and propia.postulacion == "pw_1"


def test_dato_publicado_responde_solo_ese_campo_con_el_nombre_de_la_vacante():
    pieza = chat.componer(ctx("fx-mismo-titulo-1"), ["horario"], AHORA)
    assert pieza.cuerpo == "*Asistente Contable* 💼\n\n🕘 *Horario*\nLunes a viernes, de 9:00 a 18:00."
    assert "Tu proceso en RENASER" not in pieza.cuerpo and pieza.botones == ["proceso", "persona"]


@pytest.mark.parametrize(
    ("estado", "frase"),
    [
        ("NO_PUBLICADO", "El sueldo de *Asistente Contable* aún no está publicado."),
        ("POR_DEFINIR", "El sueldo de *Asistente Contable* está por definirse."),
        ("NO_APLICA", "El sueldo no aplica en *Asistente Contable*."),
    ],
)
def test_dato_ausente_se_dice_y_ofrece_al_equipo(estado, frase):
    c = ctx("fx-mismo-titulo-1", vacante__ficha__remuneracion={"estado": estado, "texto": None})
    pieza = chat.componer(c, ["remuneracion"], AHORA)
    assert pieza.cuerpo.startswith(frase)
    assert "S/" not in pieza.cuerpo and chat.NO_TE_ENTENDI not in pieza.cuerpo
    assert pieza.botones[0] == "persona"


def test_cuentame_mas_da_el_resumen_y_ver_mas_continua_sin_cortar_condiciones():
    c = ctx("fx-ficha-larga")
    primera = chat.componer(c, ["resumen"], AHORA)
    assert primera.botones[0] == "mas" and primera.desde is not None
    assert len(primera.cuerpo) <= 1024 and primera.cuerpo.startswith("*Asistente Contable* 💼")
    vistos, desde, paginas = primera.cuerpo, primera.desde, 1
    while desde is not None and paginas < 10:
        pagina = chat.componer(c, ["resumen"], AHORA, desde=desde)
        assert len(pagina.cuerpo) <= 1024 and "más información" in pagina.cuerpo
        vistos += pagina.cuerpo
        desde, paginas = pagina.desde, paginas + 1
    for nombre in (
        "descripcion",
        "responsabilidades",
        "requisitos",
        "proposito",
        "tipoContrato",
        "beneficios",
    ):
        # Cada campo entero, en alguna página: ninguno se corta.
        assert getattr(c.vacante.ficha, nombre).texto in vistos
    assert "💰 Sueldo: S/ 1 800 al mes." in vistos


def test_dos_temas_en_bloques_separados_de_la_misma_postulacion():
    pieza = chat.componer(ctx("fx-mismo-titulo-1"), ["horario", "accion"], AHORA)
    horario, accion = pieza.cuerpo.split("\n\n")[1:3]
    assert horario.startswith("🕘 *Horario*") and accion.startswith("*¿Qué te toca hacer?*")
    assert pieza.botones[0] == "ingresar"


def test_etapa_explica_la_actual_y_la_accion_sin_inventar_una_entrevista():
    pieza = chat.componer(ctx("fx-mismo-titulo-1"), ["etapa", "accion"], AHORA)
    assert "Estás en *Prueba del puesto*." in pieza.cuerpo
    assert "Resuelves un caso parecido al trabajo real." in pieza.cuerpo
    assert "*¿Qué te toca hacer?*\nResolver la prueba del puesto." in pieza.cuerpo
    assert "entrevista" not in pieza.cuerpo.lower() and "Simulación" not in pieza.cuerpo
    assert pieza.botones == ["ingresar", "etapas", "persona"]
    sin_accion = chat.componer(ctx("fx-sin-accion"), ["etapa", "accion"], AHORA)
    assert (
        "Por ahora no tienes una acción pendiente." in sin_accion.cuerpo
        and "ingresar" not in sin_accion.botones
    )


def test_procedimiento_en_orden_con_la_actual_y_sin_plazo_prometido():
    pieza = chat.componer(ctx("fx-mismo-titulo-1"), ["procedimiento"], AHORA)
    lineas = [linea for linea in pieza.cuerpo.split("\n") if linea[:2] in ("✅ ", "▶️", "◻️")]
    assert [linea.split(" ", 1)[1] for linea in lineas] == [
        "Evaluación inicial",
        "*Prueba del puesto* (estás aquí)",
        "Simulación",
        "Periodo de validación",
        "Decisión final",
    ]
    assert "No hay un plazo publicado para la respuesta." in pieza.cuerpo


def test_que_sigue_distingue_la_etapa_prevista_de_la_accion_confirmada():
    pieza = chat.componer(ctx("fx-sin-accion"), ["siguiente"], AHORA)
    assert "La siguiente etapa prevista es *Simulación*" in pieza.cuerpo
    assert (
        "depende del resultado" in pieza.cuerpo
        and "Por ahora no tienes una acción pendiente." in pieza.cuerpo
    )


def test_plazos_para_empezar_y_terminar_con_hora_de_lima():
    c = ctx("fx-mismo-titulo-1")
    lima = c.accion.empezarAntesDe.astimezone(chat.LIMA)
    cuerpo = chat.componer(c, ["plazos"], AHORA).cuerpo
    assert cuerpo.startswith("⏰ *Plazos de tu prueba del puesto* · Asistente Contable")
    assert f"*{lima.day} de {chat.MESES[lima.month - 1]} a las 23:59* (hora de Lima)" in cuerpo
    assert "tendrás *90 minutos*; el reloj no se detiene al cerrar la página." in cuerpo
    en_curso = chat.componer(ctx("fx-en-curso"), ["plazos"], AHORA).cuerpo
    assert "Ya la empezaste. Tienes hasta" in en_curso and "para entregarla" in en_curso
    sin_fecha = chat.componer(ctx("fx-sin-fecha"), ["plazos"], AHORA).cuerpo
    assert "no tiene una fecha límite publicada para empezarla" in sin_fecha
    abierto = ctx(
        "fx-sin-fecha", accion__modalidad="PLAZO_ABIERTO", accion__duracionMinutos=None, accion__plazoDias=3
    )
    assert "tendrás *3 días* para terminarla" in chat.componer(abierto, ["plazos"], AHORA).cuerpo


def test_prueba_vencida_no_se_presenta_abierta_ni_lleva_ver_como_ingresar():
    c = ctx("fx-vencida")
    for temas in (["etapa", "accion"], ["plazos"]):
        pieza = chat.componer(c, temas, AHORA)
        assert "venció" in pieza.cuerpo and "ya no está disponible" in pieza.cuerpo.lower()
        assert "Puedes empezarla" not in pieza.cuerpo and "ingresar" not in pieza.botones
    assert chat.ingreso(c).respuesta == "Ahora no tienes una prueba abierta en *Asistente Contable*."


def test_ver_como_ingresar_da_el_enlace_y_el_ingreso_sin_iniciar_nada():
    c = ctx("fx-mismo-titulo-1")
    respuesta = chat.ingreso(c).respuesta
    assert respuesta == (
        "*Cómo ingresar a tu prueba* 🔐\n\n👉 https://portal.renaser.example/mis-procesos\n\n"
        f"{c.accion.ingreso}\n\n"
        "Abrir el enlace no inicia la prueba: empieza solo cuando tú la comiences en el portal."
    )


@pytest.mark.parametrize(
    ("fixture", "esperado"),
    [
        (
            "fx-no-continua",
            "Gracias por tu interés en *Asistente Contable*. En esta ocasión tu postulación no continuará",
        ),
        ("fx-contratado", "Tu postulación a *Asistente Contable* terminó con tu contratación 🎉."),
        ("fx-cerrada", "Tu postulación a *Asistente Contable* se cerró el"),
    ],
)
def test_resultado_confirmado_con_vacante_y_fecha_sin_motivos(fixture, esperado):
    c = ctx(fixture)
    cuerpo = chat.componer(c, ["resultado"], AHORA).cuerpo
    assert cuerpo.startswith(esperado) and chat.fecha(c.resultado.fecha) in cuerpo
    assert "motivo" not in cuerpo.lower()
    # Preguntar por la etapa de una postulación terminada da su resultado, no una tarea vieja.
    assert chat.componer(c, ["etapa", "accion"], AHORA).cuerpo.startswith(esperado)


def test_convocatoria_cerrada_con_postulacion_activa_no_es_un_rechazo():
    c = ctx("fx-convocatoria-cerrada")
    cuerpo = chat.componer(c, ["resultado"], AHORA).cuerpo
    assert cuerpo.startswith("Tu postulación a *Asistente Contable* sigue en curso.")
    assert "pero eso no termina tu postulación" in cuerpo and "no continuará" not in cuerpo
    etapa = chat.componer(c, ["etapa", "accion"], AHORA).cuerpo
    assert "Estás en *Prueba del puesto*." in etapa and "pero tu postulación sigue en curso" in etapa


def test_aviso_final_c8_con_correccion_y_explicacion():
    cuando = datetime(2026, 10, 17, 15, 0, tzinfo=UTC)
    assert chat.aviso_final("NO_CONTINUA", "Analista", cuando, None, False) == (
        "Gracias por tu interés en *Analista*. En esta ocasión tu postulación no continuará en el proceso."
    )
    assert chat.aviso_final("CERRADA", "Analista", cuando, "La vacante se canceló.", True) == (
        "*Actualización:* Tu postulación a *Analista* se cerró el 17 de octubre. Si tienes dudas, escríbenos "
        "por aquí.\n\nLa vacante se canceló."
    )
    assert chat.aviso_final("CONVOCATORIA_CERRADA", "Analista", cuando, None, False) == (
        "La convocatoria de *Analista* cerró el 17 de octubre. Tu postulación sigue en curso: te avisaremos "
        "por aquí cuando te toque hacer algo."
    )
    assert chat.aviso_final("CONTRATADO", "Analista", cuando, None, False).startswith(
        "Tu postulación a *Analista* terminó con tu contratación 🎉."
    )


def test_fechas_en_hora_de_lima_sin_cuentas_regresivas():
    medianoche = datetime(2026, 10, 18, 3, 30, tzinfo=UTC)  # 17/10 22:30 en Lima
    assert chat.fecha(medianoche) == "17 de octubre"
    assert chat.fecha_hora(medianoche, medianoche) == "hoy a las 22:30"
    assert chat.fecha_hora(medianoche, medianoche + timedelta(days=2)) == "el 17 de octubre a las 22:30"


def listado(*resumenes, cursor=None) -> ListadoEX:
    return ListadoEX.model_validate(listado_json(*resumenes, cursor=cursor))


def test_seleccion_distingue_titulos_iguales_y_pagina_de_nueve_en_nueve():
    dos = listado(
        resumen_json("pw_1", "Asistente Contable", "San Isidro · Turno mañana"),
        resumen_json("pw_2", "Asistente Contable", "Miraflores · Turno tarde"),
    )
    lista = chat.seleccion(dos)
    assert lista.respuesta == "¿Sobre cuál de tus postulaciones quieres saber?"
    assert [(f.id, f.description) for f in lista.contenido.rows] == [
        ("postulante:sel:pw_1", "San Isidro · Turno mañana"),
        ("postulante:sel:pw_2", "Miraflores · Turno tarde"),
    ]
    sin_distintivo = chat.seleccion(
        listado(resumen_json("pw_1", "Analista"), resumen_json("pw_2", "Analista"))
    )
    assert all(f.description for f in sin_distintivo.contenido.rows)
    nueve = listado(
        *[resumen_json(f"pw_{i}", "Título de una vacante muy largo " + str(i)) for i in range(9)], cursor="c"
    )
    pagina = chat.seleccion(nueve)
    assert len(pagina.contenido.rows) == 10 and pagina.contenido.rows[-1].id == "postulante:mas"
    assert all(len(f.title) <= 24 and len(f.description or "") <= 72 for f in pagina.contenido.rows)
    ContenidoInteractivo.model_validate(pagina.contenido.model_dump())


def test_mencion_inequivoca_del_titulo():
    resumenes = listado(
        resumen_json("pw_1", "Asistente Contable"), resumen_json("pw_2", "Analista de Datos")
    ).postulaciones
    assert chat.mencion_unica("¿qué horario tiene Analista de Datos?", resumenes) == "pw_2"
    assert chat.mencion_unica("¿qué horario tiene?", resumenes) is None
    iguales = listado(resumen_json("pw_1", "Analista"), resumen_json("pw_2", "Analista")).postulaciones
    assert chat.mencion_unica("horario de Analista", iguales) is None


def test_mi_proceso_con_la_situacion_de_cada_una_y_el_detalle_de_la_elegida():
    dos = listado(
        resumen_json("pw_1", "Asistente Contable"),
        resumen_json("pw_2", "Analista", situacion="FINAL", resultado="NO_CONTINUA"),
    )
    cuerpo = chat.cuerpo_proceso(dos, {"pw_1": ctx("fx-mismo-titulo-1", ref="pw_1")}, {}, AHORA)
    assert cuerpo.startswith(
        "*Tu proceso en RENASER* 💼\n\n📌 *Asistente Contable*\nEstás en *Prueba del puesto*."
    )
    assert "*Qué te toca:* Resolver la prueba del puesto." in cuerpo
    assert "📌 *Analista*\nEn esta ocasión tu postulación no continuará en el proceso." in cuerpo
    assert cuerpo.endswith("Elige una opción en «Ver opciones» 👇") and len(cuerpo) <= 1024


def test_mi_proceso_nunca_pasa_de_1024_aunque_el_detalle_sea_maximo():
    largo = ctx(
        "fx-mismo-titulo-1",
        ref="pw_1",
        situacion__texto="s" * 300,
        situacion__titulo="t" * 80,
        accion__instrucciones="i" * 600,
    )
    resumenes = [resumen_json(f"pw_{i}", "V" * 60) for i in range(1, 10)]
    cuerpo = chat.cuerpo_proceso(listado(*resumenes, cursor="c"), {"pw_1": largo}, {}, AHORA)
    assert len(cuerpo) <= 1024 and cuerpo.endswith(chat.ELEGIR)


def test_listas_y_botones_respetan_sus_limites():
    propuesta = chat.con_botones("x" * 2000, ["mas", "ingresar", "etapas", "persona"], "prueba")
    assert len(propuesta.contenido.body) <= 1024 and len(propuesta.contenido.buttons) == 3
    assert chat.con_botones("solo texto", [], "prueba").respuesta == "solo texto"


@pytest.mark.parametrize(
    ("texto", "temas"),
    [
        ("¿qué horario tiene mi vacante?", ["horario"]),
        ("¿A qué hora se entra?", ["horario"]),
        ("¿cuánto pagan?", ["remuneracion"]),
        ("¿me descartaron?", ["resultado"]),
        ("¿en qué etapa voy y qué me toca?", ["etapa", "accion"]),
        # Lo que una FAQ aprobada puede responder no es un hecho de una postulación (AC-07).
        ("en cuánto tiempo me responden", []),
        ("¿cuánto tarda la selección?", []),
        ("¿cuál es el horario de atención?", []),
        ("cuéntame más", []),
        ("", []),
    ],
)
def test_hechos_de_ex_que_nombra_un_texto_sin_ia(texto, temas):
    assert chat.temas_del_texto(texto) == temas


@pytest.mark.parametrize(
    ("texto", "propios", "ajenos"),
    [
        # Un dato de la ficha nombrado junto a otro asunto del proceso es de ese asunto (QA-014-03).
        ("¿la entrevista es presencial?", [], {"modalidad"}),
        ("¿Qué documentos necesito para firmar el contrato?", [], {"tipoContrato"}),
        ("¿A qué hora empieza la inducción?", [], {"horario"}),
        ("¿Dónde es la entrevista?", [], {"ubicacion"}),
        ("¿La prueba es presencial?", [], {"modalidad"}),
        ("¿Hasta cuándo puedo postular?", [], {"plazos"}),
        # Los de la vacante y los de la prueba (punto 37) siguen siendo hechos de EX.
        ("¿el trabajo es presencial?", ["modalidad"], set()),
        ("¿qué tipo de contrato es?", ["tipoContrato"], set()),
        ("¿Hasta cuándo tengo para hacer la prueba?", ["plazos"], set()),
        ("¿cómo ingreso a la prueba?", ["ingreso"], set()),
        # Cada frase con su asunto.
        ("La entrevista es virtual. ¿El trabajo es presencial?", ["modalidad"], set()),
        ("¿Me descartaron en la entrevista?", ["resultado"], set()),
        # El título de una vacante no es otro asunto.
        ("¿Qué horario tiene Analista de Pruebas?", ["horario"], set()),
        ("¿El puesto de Entrevistador de campo es presencial?", ["modalidad"], set()),
        ("¿Dónde es Asistente de Capacitación?", ["ubicacion"], set()),
        # Nombrar otro asunto aparte no le quita el dato a la vacante (QA-014-05): otra cláusula, el tipo de
        # contrato nombrado, un dato que ese asunto no tiene o el dato pegado a la vacante.
        ("¿Qué tipo de contrato voy a firmar?", ["tipoContrato"], set()),
        ("¿Qué contrato voy a firmar?", ["tipoContrato"], set()),
        ("¿Qué horario tendré si paso la entrevista?", ["horario"], set()),
        ("si paso la entrevista qué horario tendré", ["horario"], set()),
        ("¿Qué requisitos y documentos piden?", ["requisitos"], set()),
        ("¿Cuánto pagan después de firmar el contrato?", ["remuneracion"], {"tipoContrato"}),
        ("¿Qué beneficios tiene el contrato que voy a firmar?", ["beneficios"], {"tipoContrato"}),
        ("¿La entrevista es presencial y qué horario tiene la vacante?", ["horario"], {"modalidad"}),
        ("¿El horario de trabajo es el mismo que el de la capacitación?", ["horario"], set()),
        # Ligado al asunto en la misma cláusula sigue siendo de ese asunto.
        ("¿Qué horario y modalidad tiene la entrevista?", [], {"horario", "modalidad"}),
        ("¿La entrevista para el puesto es presencial?", [], {"modalidad"}),
        ("¿Qué pasa si la entrevista que me dieron es presencial?", [], {"modalidad"}),
        ("¿Qué requisitos piden para la entrevista?", [], {"requisitos"}),
    ],
)
def test_un_dato_nombrado_junto_a_otro_asunto_no_es_un_hecho_de_la_vacante(texto, propios, ajenos):
    assert chat.hechos_del_texto(texto) == (propios, ajenos)


# Regresión de QA: el tipo de contrato nombrado con una relativa o en otro orden (QA-014-06), la pregunta por
# el horario sin signos tras otra oración (QA-014-07) y las formas comunes de preguntar el sueldo (QA-014-08)
# son datos de la vacante.
@pytest.mark.parametrize(
    ("texto", "propios"),
    [
        ("¿El contrato que voy a firmar es indefinido?", ["tipoContrato"]),
        ("¿Es indefinido el contrato que voy a firmar?", ["tipoContrato"]),
        ("¿El contrato que firmaré es temporal?", ["tipoContrato"]),
        ("ya pasé la entrevista cuál es el horario", ["horario"]),
        ("ya pase la entrevista que horario tendre", ["horario"]),
        ("¿Cuánto voy a ganar?", ["remuneracion"]),
        ("¿Cuánto ganaré?", ["remuneracion"]),
        ("¿Cuánto me pagarían?", ["remuneracion"]),
    ],
)
def test_qa_un_dato_de_la_vacante_dicho_de_otra_forma_sigue_siendo_suyo(texto, propios):
    assert chat.hechos_del_texto(texto) == (propios, set())


# Vecinos de QA-014-06/07/08: otras formas habituales, escritas sin signos, de preguntar el sueldo, el tipo de
# contrato, el horario o el lugar de la vacante; y los mismos datos ligados a otro asunto siguen siendo suyos.
@pytest.mark.parametrize(
    ("texto", "propios", "ajenos"),
    [
        ("cuanto voy a ganar", ["remuneracion"], set()),
        ("cuanto me van a pagar", ["remuneracion"], set()),
        ("cuanto se paga en mi vacante", ["remuneracion"], set()),
        ("cuánto pagarán", ["remuneracion"], set()),
        ("y el sueldo cuanto es", ["remuneracion"], set()),
        ("el contrato que me van a dar es temporal", ["tipoContrato"], set()),
        ("es indefinido el contrato", ["tipoContrato"], set()),
        ("me van a contratar por planilla o por recibo por honorarios", ["tipoContrato"], set()),
        ("me llamaron para la entrevista que horario tendre", ["horario"], set()),
        ("pase la entrevista que horario voy a tener", ["horario"], set()),
        ("ya tuve la entrevista donde voy a trabajar", ["ubicacion"], set()),
        ("a que hora entraria", ["horario"], set()),
        ("¿el trabajo es virtual?", ["modalidad"], set()),
        ("tienen seguro medico", ["beneficios"], set()),
        # Ligados a otro asunto en la misma cláusula, siguen siendo de ese asunto.
        ("el horario de la entrevista cual es", [], {"horario"}),
        ("cuando firmo el contrato", [], {"tipoContrato"}),
        ("¿la entrevista es virtual?", [], {"modalidad"}),
        ("¿Cuál es el horario del examen?", [], {"horario"}),
        ("¿Hasta cuándo tengo para enviar los documentos?", [], {"plazos"}),
        ("¿cuánto cuesta el examen médico?", [], set()),
    ],
)
def test_otras_formas_sin_signos_de_nombrar_un_dato_de_la_vacante(texto, propios, ajenos):
    assert chat.hechos_del_texto(texto) == (propios, ajenos)


def faq(pregunta: str, respuesta: str, palabras=()) -> dict:
    return {
        "id": "faq",
        "contenido": {
            "publico": "POSTULANTES",
            "palabras": list(palabras),
            "respuesta": respuesta,
            "facts": {"pregunta": pregunta},
        },
    }


# Punto 33 (AC-33): lo que afirma el contenido aprobado de una FAQ (pregunta y respuesta) sobre una vacante,
# sea cual sea la redacción de quien pregunta.
@pytest.mark.parametrize(
    ("pregunta", "respuesta", "temas"),
    [
        ("¿Qué horario tiene la vacante?", "Todas las vacantes trabajan de 8:00 a 17:00.", ["horario"]),
        ("¿A qué hora se entra?", "A las 8:00 en todas las vacantes.", ["horario"]),
        (
            "¿Cuánto pagan en Asistente Administrativo?",
            "En Asistente Administrativo el sueldo es S/ 3 000.",
            ["remuneracion"],
        ),
        (
            "¿Qué tipo de contrato ofrecen?",
            "Todos nuestros puestos son con contrato indefinido, en planilla.",
            ["tipoContrato"],
        ),
        ("¿Qué requisitos piden?", "En todas las vacantes piden secundaria completa.", ["requisitos"]),
        ("¿Tienen seguro?", "Sí, seguro médico desde el primer mes.", ["beneficios"]),
        ("¿Dónde se trabaja?", "En nuestra sede de Miraflores.", ["ubicacion"]),
        ("¿Cómo es el trabajo?", "Es remoto, desde casa.", ["modalidad"]),
        ("¿Hasta cuándo tengo para hacer la prueba?", "Tienes 3 días desde que te llega.", ["plazos"]),
        # El valor cuenta aunque la FAQ no nombre el dato: una hora de trabajo o un importe.
        ("¿Trabajan los sábados?", "Sí, de 8:00 a 13:00.", ["horario"]),
        ("¿Trabajan los sábados?", "Sí, de 8 a 1.", ["horario"]),
        ("¿Pagan bien?", "Entre 1500 y 2000 soles.", ["remuneracion"]),
        ("¿Me conviene?", "Se gana alrededor de S/. 1,200 mensuales.", ["remuneracion"]),
        # Una FAQ de trámites que nombra el tipo de contrato sin un marcador explícito («tu contrato es…») es
        # del proceso (decisión del usuario: confiar en las FAQ que cumplen la norma).
        (
            "¿Qué documentos necesito para el contrato?",
            "Se firma un contrato indefinido; trae tu DNI.",
            [],
        ),
        # Una oración sobre el trabajo dentro de una FAQ de la entrevista.
        (
            "¿Cómo es la entrevista?",
            "La entrevista es virtual. El horario de trabajo es de 8:00 a 17:00.",
            ["horario"],
        ),
        # Otro asunto del proceso, en la misma cláusula o en la pregunta que la respuesta contesta: nada.
        ("¿La entrevista es presencial o virtual?", "Las entrevistas son virtuales, por videollamada.", []),
        ("¿Cómo es la entrevista?", "Es presencial, en nuestra sede.", []),
        ("¿Cómo es la entrevista?", "Es presencial para todos los puestos, de 9:00 a 12:00.", []),
        ("¿Dónde es la entrevista?", "Es por videollamada; te enviamos el enlace.", []),
        ("¿A qué hora es la inducción?", "Empieza a las 9:00 en punto.", []),
        ("¿La prueba es presencial?", "La prueba se rinde en el portal.", []),
        ("¿Hasta cuándo puedo postular?", "El plazo vence al cerrar la convocatoria.", []),
        (
            "¿Qué documentos necesito para el contrato?",
            "Para firmar el contrato trae tu DNI y un recibo de luz.",
            [],
        ),
        ("¿Cuándo firmo el contrato?", "Te citamos para firmar a las 10:00 en la oficina.", []),
        ("¿Cuál es el horario de atención?", "Atendemos de lunes a viernes, de 9:00 a 13:00.", []),
        # Lo que una FAQ puede responder (AC-07) y números que no son horas ni sueldos.
        ("¿Cuánto tarda el proceso?", "Entre 1 y 2 semanas; de 1 a 2 semanas.", []),
        ("¿Cuánto dura la prueba?", "La prueba dura 90 minutos.", []),
        ("¿Cuándo publican vacantes?", "Las vacantes se publican los lunes a las 9:00.", []),
        ("¿Cuánto cuesta el examen médico?", "Cuesta S/ 50 y lo pagas en la clínica.", []),
        ("¿Cómo me comunico?", "Escríbenos al 999 888 777.", []),
        ("¿Qué pasa si me descartan?", "Te avisaremos por aquí y podrás postular a otras vacantes.", []),
    ],
)
def test_lo_que_afirma_una_faq_de_la_vacante(pregunta, respuesta, temas):
    assert chat.hechos_de_la_faq(faq(pregunta, respuesta)) == temas


def test_las_palabras_clave_no_son_algo_que_la_faq_afirme():
    documentos = faq(
        "¿Qué documentos necesito para el contrato?",
        "Trae tu DNI y un recibo de luz.",
        ["contrato", "horario"],
    )
    assert chat.hechos_de_la_faq(documentos) == []
    assert chat.responde_otra_duda("¿cuál es el horario?", documentos) is True


SUELDO_VISIBLE = {"vacante__ficha__remuneracion": {"estado": "PUBLICADO", "texto": "S/ 3 000 al mes"}}
CONTRATO_VISIBLE = {
    "vacante__ficha__tipoContrato": {"estado": "PUBLICADO", "texto": "Indefinido, en planilla"}
}


# Una FAQ que dice lo mismo que EX publica para la postulación no la contradice (QA-014-03). Solo se compara
# con un campo PUBLICADO: un sueldo oculto, un dato no publicado, un plazo o un texto libre cuentan como
# contradicción (ante la duda, manda EX).
@pytest.mark.parametrize(
    ("pregunta", "respuesta", "cambios", "coincide"),
    [
        # Horario de EX: «Lunes a viernes, de 9:00 a 18:00.»
        ("¿Qué horario tiene?", "Todas las vacantes trabajan de lunes a viernes, de 9:00 a 18:00.", {}, True),
        ("¿Qué horario tiene?", "Trabajan de 9 am a 6 pm.", {}, True),
        ("¿Qué horario tiene?", "Todas las vacantes trabajan de 8:00 a 17:00.", {}, False),
        ("¿Qué horario tiene?", "Trabajan de lunes a sábado, de 9:00 a 18:00.", {}, False),
        ("¿Qué horario tiene?", "Trabajan de 9 a 6.", {}, False),
        # Sueldo: visible e igual, distinto u oculto.
        ("¿Cuánto pagan?", "En Analista de Datos el sueldo es S/ 3,000 mensuales.", SUELDO_VISIBLE, True),
        ("¿Cuánto pagan?", "El sueldo es S/ 2 500 al mes.", SUELDO_VISIBLE, False),
        ("¿Cuánto pagan?", "El sueldo es S/ 3 000 por semana.", SUELDO_VISIBLE, False),
        ("¿Cuánto pagan?", "En Analista de Datos el sueldo es S/ 3 000 al mes.", {}, False),
        # Modalidad de EX: «Presencial».
        ("¿El trabajo es presencial?", "Sí, todos los puestos son presenciales.", {}, True),
        ("¿Cómo es el trabajo?", "Es remoto, desde casa.", {}, False),
        ("¿Cómo es el trabajo?", "Es semipresencial.", {}, False),
        # Tipo de contrato: no publicado, igual con otras palabras, distinto.
        ("¿Qué tipo de contrato ofrecen?", "Contrato indefinido, en planilla.", {}, False),
        ("¿Qué tipo de contrato ofrecen?", "Es a plazo indeterminado y en planilla.", CONTRATO_VISIBLE, True),
        ("¿Qué tipo de contrato ofrecen?", "Es un contrato temporal en planilla.", CONTRATO_VISIBLE, False),
        # Lo que no se compara con seguridad.
        ("¿Qué requisitos piden?", "Secundaria completa y Excel básico.", {}, False),
        ("¿Hasta cuándo tengo para hacer la prueba?", "Tienes 3 días.", {}, False),
    ],
)
def test_una_faq_coincide_con_ex_solo_con_el_mismo_valor_publicado(pregunta, respuesta, cambios, coincide):
    assert chat.coincide_con_ex(faq(pregunta, respuesta), ctx(**cambios)) is coincide


def test_la_faq_se_lee_por_frases():
    faq = {
        "contenido": {
            "facts": {"pregunta": "¿Qué documentos necesito para el contrato?"},
            "palabras": ["documentos", "horario"],
            "respuesta": "Para firmar el contrato trae tu DNI.",
        }
    }
    assert chat.temas_del_texto(chat.texto_faq(faq)) == ["horario"]


def test_mi_proceso_con_la_elegida_de_otra_pagina_la_muestra_primero():
    nueve = listado(*[resumen_json(f"pw_{i}", f"Vacante {i}") for i in range(1, 10)], cursor="c")
    decima = ctx("fx-mismo-titulo-2", ref="pw_10")
    cuerpo = chat.cuerpo_proceso(nueve, {}, {}, AHORA, decima)
    assert cuerpo.startswith(
        "*Tu proceso en RENASER* 💼\n\n📌 *Asistente Contable*\nEstás en *Evaluación inicial*."
    )
    assert chat.OTRAS_POSTULACIONES in cuerpo and len(cuerpo) <= 1024
    # Si está en la página, no se repite.
    dos = listado(resumen_json("pw_1", "Analista"), resumen_json("pw_2", "Contador"))
    repetida = chat.cuerpo_proceso(dos, {}, {}, AHORA, ctx(ref="pw_1"))
    assert repetida.count("📌") == 2 and repetida.startswith("*Tu proceso en RENASER* 💼\n\n📌 *Analista*")


# Regresión de QA (hallazgo QA-014-04): con más páginas (cursor) y bloques que no caben en 1024,
# «Mi proceso» remite una sola vez al portal; no encadena «Y {n} más: míralas en el portal…» con
# «Tienes más postulaciones: míralas en el portal…».
@pytest.mark.parametrize("con_elegida", [True, False])
def test_mi_proceso_con_mas_paginas_y_bloques_recortados_remite_al_portal_una_sola_vez(con_elegida):
    nueve = listado(
        *[resumen_json(f"pw_{i}", f"Vacante con un título largo número {i}") for i in range(1, 10)],
        cursor="c",
    )
    detalles = {} if con_elegida else {f"pw_{i}": ctx(ref=f"pw_{i}") for i in range(1, 4)}
    elegida = ctx("fx-mismo-titulo-2", ref="pw_10") if con_elegida else None
    cuerpo = chat.cuerpo_proceso(nueve, detalles, {}, AHORA, elegida)
    assert len(cuerpo) <= 1024
    assert cuerpo.count("en el portal, en «Mis procesos»") == 1, cuerpo


def test_sin_procesos_activos_con_resultados_recortados_remite_al_portal_una_sola_vez():
    # El aviso de «sin procesos activos» ya remite al portal: los resultados que no caben no lo repiten
    # con «Y {n} más…» (QA-014-04, el mismo «Mi proceso» con la página completa finalizada).
    bloques = [
        chat.bloque(f"Vacante con un título largo número {i}", chat.CORTO_RESULTADO["NO_CONTINUA"])
        for i in range(1, 10)
    ]
    cuerpo = chat.cuerpo_sin_activos(bloques, postulantes.SIN_PROCESOS)
    assert len(cuerpo) <= 1024 and cuerpo.count("📌") < 9
    assert cuerpo.endswith(postulantes.SIN_PROCESOS) and cuerpo.count("en el portal, en «Mis procesos»") == 1


def test_mi_proceso_sin_mas_paginas_recortado_remite_con_y_n_mas_una_sola_vez():
    largo = ctx(ref="pw_1", situacion__texto="s" * 300, accion__instrucciones="i" * 600)
    resumenes = [resumen_json(f"pw_{i}", "V" * 60) for i in range(1, 10)]
    cuerpo = chat.cuerpo_proceso(listado(*resumenes), {"pw_1": largo}, {}, AHORA)
    assert len(cuerpo) <= 1024 and chat.OTRAS_POSTULACIONES not in cuerpo
    assert cuerpo.count("en el portal, en «Mis procesos»") == 1
    assert re.search(
        r"Y \d+ más: míralas en el portal, en «Mis procesos»\.\n\n" + re.escape(chat.ELEGIR) + "$", cuerpo
    )


# Regresión de QA (hallazgo QA-014-09): una FAQ afirma un dato de la vacante aunque no use el nombre del
# campo ni dé una hora: los días de trabajo, trabajar desde casa o «home office», el distrito del puesto o la
# jornada parcial también son horario, modalidad o ubicación, y EX es quien los confirma (punto 33, AC-33).
@pytest.mark.parametrize(
    ("pregunta", "respuesta", "tema"),
    [
        ("¿Trabajan los sábados?", "Sí, también se trabaja los sábados.", "horario"),
        ("¿Puedo trabajar desde casa?", "Sí, puedes trabajar desde casa.", "modalidad"),
        ("¿Es home office?", "Sí, todos los puestos son home office.", "modalidad"),
        ("¿En qué distrito es el trabajo?", "Todos los puestos son en San Isidro.", "ubicacion"),
        ("¿Es part time o full time?", "Todos los puestos son part time.", "horario"),
    ],
)
def test_qa_una_faq_que_afirma_un_dato_de_la_vacante_con_otras_palabras(pregunta, respuesta, tema):
    assert tema in chat.hechos_de_la_faq(faq(pregunta, respuesta))


# Regresión de QA (hallazgo QA-014-10): un asunto dicho primero, sin verbo, es el sujeto de la pregunta que
# sigue: «la entrevista qué modalidad tiene» pregunta por la entrevista, como «¿qué modalidad tiene la
# entrevista?»; no es un dato de la vacante (punto 12, AC-07; QA-014-03). Con un verbo, «ya pasé la
# entrevista cuál es el horario» sí pregunta por la vacante (QA-014-07).
@pytest.mark.parametrize(
    ("texto", "ajeno"),
    [
        ("la entrevista que modalidad tiene", "modalidad"),
        ("¿la entrevista dónde es?", "ubicacion"),
        ("la capacitacion cual es el horario", "horario"),
        ("para la entrevista cuales son los requisitos", "requisitos"),
    ],
)
def test_qa_el_asunto_dicho_primero_sin_verbo_se_lleva_el_dato(texto, ajeno):
    propios, ajenos = chat.hechos_del_texto(texto)
    assert ajeno not in propios and ajeno in ajenos


# Decisión de producto para AC-33: la IA es la puerta principal. Un dato de la vacante que marca lo responde
# EX, salvo que el propio texto lo ligue expresamente a otro asunto del proceso: nombrado con él en la misma
# cláusula o, si no lo nombra, porque pregunta por ese asunto y no por la vacante. Un hecho que no es de la
# postulación (cuánto tarda, `duracion`) no cuenta.
@pytest.mark.parametrize(
    ("texto", "temas", "quedan"),
    [
        # Marcados y sin otro asunto: de la vacante, aunque el texto no los nombre.
        ("¿hay que ir a la oficina?", ["modalidad"], ["modalidad"]),
        ("¿y en mi caso?", ["horario", "remuneracion"], ["horario", "remuneracion"]),
        ("¿cómo es el trabajo? ya pasé la entrevista", ["modalidad"], ["modalidad"]),
        ("¿cuánto pagan después de la entrevista?", ["remuneracion"], ["remuneracion"]),
        ("ya pasé la entrevista cuál es el horario", ["horario"], ["horario"]),
        # Ligados expresamente a otro asunto.
        ("como es la entrevista", ["modalidad"], []),
        ("¿cómo es la entrevista para el puesto?", ["modalidad"], []),
        ("la entrevista que modalidad tiene", ["modalidad"], []),
        ("la capacitación, ¿cuál es el horario?", ["horario"], []),
        ("¿cómo llego a la entrevista?", ["ubicacion"], []),
        ("¿cuándo firmo?", ["tipoContrato"], []),
        ("¿la prueba es presencial?", ["modalidad"], []),
        # Lo que no es un hecho de EX.
        ("en cuánto tiempo me responden", ["duracion", "resumen"], []),
    ],
)
def test_los_datos_de_la_vacante_que_marca_la_ia_los_responde_ex(texto, temas, quedan):
    assert chat.temas_de_la_ia(texto, temas) == quedan


# Red de seguridad sin IA, para las formas habituales (QA-014-09): los días de trabajo y la jornada son el
# horario; trabajar desde casa, «home office» o a distancia, la modalidad; el distrito o la sede de trabajo,
# la ubicación. Y un asunto dicho primero, también con signos, se lleva el dato (QA-014-10).
@pytest.mark.parametrize(
    ("texto", "propios", "ajenos"),
    [
        ("¿se trabaja los sábados?", ["horario"], set()),
        ("¿trabajan fines de semana?", ["horario"], set()),
        ("¿qué días se trabaja?", ["horario"], set()),
        ("¿es de lunes a sábado el trabajo?", ["horario"], set()),
        ("¿es part time o full time?", ["horario"], set()),
        ("¿es a medio tiempo?", ["horario"], set()),
        ("¿es a tiempo completo?", ["horario"], set()),
        ("¿puedo trabajar desde casa?", ["modalidad"], set()),
        ("¿es home office?", ["modalidad"], set()),
        ("¿se puede trabajar a distancia?", ["modalidad"], set()),
        ("¿es semipresencial?", ["modalidad"], set()),
        ("¿en qué distrito queda?", ["ubicacion"], set()),
        ("¿en qué sede voy a trabajar?", ["ubicacion"], set()),
        ("ya pasé la entrevista, ¿en qué sede voy a trabajar?", ["ubicacion"], set()),
        ("la entrevista, ¿es presencial?", [], {"modalidad"}),
        ("La entrevista: ¿dónde es?", [], {"ubicacion"}),
        ("y la capacitación qué horario tiene", [], {"horario"}),
        ("¿la capacitación es a distancia?", [], {"modalidad"}),
        # El asunto no se lleva lo que sigue si la frase nombra la vacante ni los plazos de la prueba
        # (punto 37).
        ("La entrevista. ¿El trabajo es presencial?", ["modalidad"], set()),
        ("la prueba cuál es el plazo", ["plazos"], set()),
        # Ni la atención ni la duración de otro asunto son el horario.
        ("¿atienden los sábados?", [], set()),
        ("¿cuántos días dura la capacitación?", [], set()),
    ],
)
def test_variantes_habituales_de_los_datos_de_la_vacante(texto, propios, ajenos):
    assert chat.hechos_del_texto(texto) == (propios, ajenos)


@pytest.mark.parametrize(
    ("pregunta", "respuesta", "temas"),
    [
        # La respuesta afirma el dato aunque la pregunta no lo nombre.
        ("¿Cómo son los puestos?", "Todos los puestos son part time.", ["horario"]),
        ("¿Y los fines de semana?", "Sí, también se trabaja los fines de semana.", ["horario"]),
        ("¿Cómo son los puestos?", "Son home office.", ["modalidad"]),
        ("¿Cómo son los puestos?", "Se trabaja desde casa.", ["modalidad"]),
        ("¿Cómo son los puestos?", "Todos los puestos son en San Isidro.", ["ubicacion"]),
        ("¿Me queda cerca?", "Trabajarás en la sede de Miraflores.", ["ubicacion"]),
        # Dónde hay vacantes en general, sin marcador explícito: del proceso.
        ("¿Hay trabajo en provincia?", "Sí, hay vacantes que están en Arequipa y Trujillo.", []),
        # Un lugar de otro asunto, de la atención, de un trámite, un canal o un requisito no es la ubicación.
        ("¿Dónde es la entrevista?", "Es en San Isidro, en nuestra sede.", []),
        ("¿Cuándo atienden?", "Atendemos los sábados en Miraflores.", []),
        ("¿Dónde dejo mis documentos?", "La oficina queda en Miraflores; ahí dejas tus documentos.", []),
        ("¿Dónde se publican las vacantes?", "Las vacantes se publican en Bumeran.", []),
        ("¿Qué experiencia piden?", "Todos los puestos piden experiencia en Excel.", []),
        ("¿Dónde veo mi resultado?", "Tu resultado está en Mis procesos, en el portal.", []),
        ("¿Cómo es la capacitación?", "La capacitación es a distancia, de lunes a sábado.", []),
    ],
)
def test_variantes_de_lo_que_afirma_una_faq_de_la_vacante(pregunta, respuesta, temas):
    assert chat.hechos_de_la_faq(faq(pregunta, respuesta)) == temas


# Con los días, la jornada y el lugar se compara el valor: el mismo que publica EX no es una contradicción.
# Horario de EX: «Lunes a viernes, de 9:00 a 18:00.»; ubicación: «Lima».
UBICACION_EX = {
    "vacante__ficha__ubicacion": {"estado": "PUBLICADO", "texto": "Av. Rivera 123, San Isidro, Lima"}
}
JORNADA_EX = {"vacante__ficha__horario": {"estado": "PUBLICADO", "texto": "Part time, de lunes a viernes."}}


@pytest.mark.parametrize(
    ("pregunta", "respuesta", "cambios", "coincide"),
    [
        ("¿Qué días se trabaja?", "Se trabaja de lunes a viernes.", {}, True),
        ("¿Trabajan los sábados?", "Sí, también se trabaja los sábados.", {}, False),
        ("¿Trabajan los fines de semana?", "Sí, se trabaja los fines de semana.", {}, False),
        ("¿Es part time?", "Todos los puestos son part time.", JORNADA_EX, True),
        ("¿Es part time?", "Todos los puestos son full time.", JORNADA_EX, False),
        ("¿Es part time?", "Todos los puestos son part time.", {}, False),
        ("¿Dónde se trabaja?", "Todos los puestos son en San Isidro.", UBICACION_EX, True),
        ("¿Dónde se trabaja?", "Todos los puestos son en San Isidro.", {}, False),
        ("¿Dónde se trabaja?", "Todos los puestos son en San Isidro o Miraflores.", UBICACION_EX, False),
        ("¿Es home office?", "Sí, todos los puestos son home office.", {}, False),
    ],
)
def test_dias_jornada_y_lugar_coinciden_con_ex_solo_con_el_mismo_valor(
    pregunta, respuesta, cambios, coincide
):
    assert chat.coincide_con_ex(faq(pregunta, respuesta), ctx(**cambios)) is coincide


# La IA es la puerta principal (decisión de producto para AC-33): las instrucciones piden marcar en una DUDA
# el dato de la vacante que se pregunta, y no el de otro asunto; la versión es la que fija la spec (punto 10).
def test_las_instrucciones_piden_marcar_el_dato_de_la_vacante_en_una_duda():
    assert INSTRUCCIONES_POSTULANTES_VERSION == "postulantes-ia-v1"
    plano = " ".join(INSTRUCCIONES_POSTULANTES.split())
    assert "Si eliges DUDA y la pregunta también pide un dato de la vacante" in plano
    assert "pon ese campo en `temas` aunque una FAQ parezca responderlo" in plano
    assert "«¿la entrevista es presencial?» es DUDA sin `modalidad`" in plano


# El doble de la IA del preview marca en una DUDA el dato de la vacante que nombra la persona, salvo el que ya
# nombra la pregunta de la FAQ elegida (así QA-014-02/03 siguen probando la red determinista).
@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("texto", "pregunta", "temas"),
    [
        ("¿el trabajo es presencial? qaclave", "¿Hay que ir a la oficina?", ["modalidad"]),
        ("¿cuál es el horario y el sueldo? qaclave", "¿Me conviene?", ["horario", "remuneracion"]),
        ("¿la entrevista es presencial? qaclave", "¿Cómo es la entrevista?", ["modalidad"]),
        ("¿qué horario tiene mi vacante? qaclave", "¿Qué horario tiene la vacante?", []),
        ("¿la entrevista es presencial? qaclave", "¿La entrevista es presencial o virtual?", []),
        ("en cuánto tiempo me responden qaclave", "¿Cuánto tarda el proceso?", []),
    ],
)
async def test_el_doble_de_la_ia_marca_el_dato_de_la_vacante_en_una_duda(texto, pregunta, temas):
    contexto = {
        "entradas": [{"texto": texto, "tipo": "text"}],
        "faqs": [{"id": "faq-1", "contenido": {"palabras": ["qaclave"], "facts": {"pregunta": pregunta}}}],
        "postulaciones": [],
    }
    salida = await MotorFake().proponer_postulante(contexto)
    assert (salida.accion, salida.fuentes, salida.temas) == ("DUDA", ["faq-1"], temas)


# Regresión de QA (hallazgo QA-014-14): una FAQ para postulantes que afirma los días de trabajo como un
# rango («de lunes a sábado») sin el verbo «trabajar» también afirma el horario de la vacante (red de
# seguridad del punto 33, forma habitual «de lunes a sábado»). Los días de otro asunto o de la atención
# no lo son.
@pytest.mark.parametrize(
    ("pregunta", "respuesta", "temas"),
    [
        ("¿Cómo son los puestos?", "Los puestos son de lunes a sábado.", ["horario"]),
        ("¿Cuándo se trabaja?", "De lunes a sábado.", ["horario"]),
        ("¿Es de lunes a viernes?", "No, es de lunes a sábado.", ["horario"]),
        ("¿Cuándo atienden?", "Atendemos de lunes a sábado.", []),
        ("¿Cómo es la capacitación?", "La capacitación es de lunes a sábado.", []),
    ],
)
def test_qa_una_faq_con_los_dias_de_trabajo_sin_el_verbo_afirma_el_horario(pregunta, respuesta, temas):
    assert chat.hechos_de_la_faq(faq(pregunta, respuesta)) == temas


# Vecinos de QA-014-14: otras formas habituales del rango (iniciales, tres letras, «qué días hay que ir»)
# y los días de un aviso o de un trámite, que no son el horario. El rango se compara con los días de EX.
@pytest.mark.parametrize(
    ("pregunta", "respuesta", "temas"),
    [
        ("¿Cómo son los puestos?", "Son de L a V.", ["horario"]),
        ("¿Cómo son los puestos?", "Todos los puestos son L-S.", ["horario"]),
        ("¿Cómo son los puestos?", "Son de lun. a sáb.", ["horario"]),
        ("¿Qué días hay que ir?", "De lunes a sábado.", ["horario"]),
        ("¿Cómo es el trabajo?", "Es presencial, de lunes a sábado.", ["horario", "modalidad"]),
        ("¿Cuándo me llaman?", "Te llamamos de lunes a viernes.", []),
        ("¿Qué días me llaman?", "De lunes a viernes.", []),
        ("¿Dónde dejo mis documentos?", "Puedes dejarlos de lunes a viernes.", []),
        ("¿Cuándo es la entrevista?", "De lunes a viernes.", []),
    ],
)
def test_vecinos_de_los_dias_de_trabajo_sin_el_verbo(pregunta, respuesta, temas):
    assert chat.hechos_de_la_faq(faq(pregunta, respuesta)) == temas


@pytest.mark.parametrize(
    ("respuesta", "coincide"),
    [
        ("Los puestos son de lunes a viernes.", True),
        ("Los puestos son de L a V.", True),
        ("Los puestos son de lun. a vie.", True),
        ("Los puestos son de lunes a sábado.", False),
        ("Los puestos son L-S.", False),
    ],
)
def test_el_rango_de_dias_sin_verbo_se_compara_con_ex(respuesta, coincide):
    assert chat.coincide_con_ex(faq("¿Cómo son los puestos?", respuesta), ctx()) is coincide


# QA-014-12: qué parte de una pregunta combinada responde una FAQ que no trata el dato marcado.
FAQ_TARDA_CHAT = {
    "id": "faq-t",
    "contenido": {
        "palabras": ["me responden", "tarda"],
        "respuesta": "Unas dos semanas.",
        "facts": {"pregunta": "¿Cuánto tarda el proceso?"},
    },
}
FAQ_OFICINA_CHAT = {
    "id": "faq-of",
    "contenido": {
        "palabras": ["oficina"],
        "respuesta": "Sí, se asiste todos los días.",
        "facts": {"pregunta": "¿Hay que ir a la oficina?"},
    },
}


FAQ_HORARIO_CHAT = {
    "id": "faq-h",
    "contenido": {
        "palabras": ["horario"],
        "respuesta": "Todas las vacantes trabajan de 8:00 a 17:00.",
        "facts": {"pregunta": "¿Qué horario tiene la vacante?"},
    },
}


# Decisión del usuario (confiar en las FAQ que cumplen la norma): la FAQ del proceso que eligió la IA se
# entrega siempre en su propio bloque junto al hecho de EX, sea cual sea la redacción de la persona y aunque
# la red no reconozca qué parte responde (QA-014-12/25/26); la FAQ de vacante nunca.
@pytest.mark.parametrize(
    ("texto", "faq_elegida", "responde"),
    [
        ("¿cuál es el horario y en cuánto tiempo me responden?", FAQ_TARDA_CHAT, True),
        ("¿cuál es el horario y cuánto tarda el proceso?", FAQ_TARDA_CHAT, True),
        ("¿cuál es el horario y cuánto demoran en responder?", FAQ_TARDA_CHAT, True),
        ("¿hay que ir a la oficina y cuánto tarda?", FAQ_TARDA_CHAT, True),
        ("¿hay que ir a la oficina y cuánto tarda?", FAQ_OFICINA_CHAT, True),
        ("¿hay que ir a la oficina? ¿es presencial?", FAQ_OFICINA_CHAT, True),
        ("¿hay que ir a la oficina?", FAQ_OFICINA_CHAT, True),
        ("¿cuál es mi horario?", FAQ_TARDA_CHAT, True),
        ("¿me puedes decir cuál es el horario?", FAQ_TARDA_CHAT, True),
        ("¿cuál es el horario y cuánto tarda el proceso?", FAQ_HORARIO_CHAT, False),
        ("¿cuánto tarda el proceso?", FAQ_HORARIO_CHAT, False),
    ],
)
def test_la_faq_responde_otra_duda_de_la_pregunta(texto, faq_elegida, responde):
    assert chat.responde_otra_duda(texto, faq_elegida) is responde


# Punto 34: la postulación escrita tras «¿Sobre cuál…?» (título, dato distintivo o referencia, con relleno).
def _resumenes(*filas):
    return ListadoEX.model_validate(
        {"postulaciones": list(filas), "cursor": None, "consultadoEn": "2026-10-20T10:00:00-05:00"}
    ).postulaciones


@pytest.mark.parametrize(
    ("texto", "esperado"),
    [
        ("Contador", "pw_" + "b" * 32),
        ("la de contador por favor", "pw_" + "b" * 32),
        ("Analista", "pw_" + "a" * 32),
        ("pw_" + "a" * 32, "pw_" + "a" * 32),
        ("¿y el sueldo de Contador?", None),
        ("la de", None),
        ("hola", None),
    ],
)
def test_la_seleccion_escrita_con_titulos_distintos(texto, esperado):
    resumenes = _resumenes(
        resumen_json("pw_" + "a" * 32, "Analista"), resumen_json("pw_" + "b" * 32, "Contador")
    )
    assert chat.seleccion_escrita(texto, resumenes) == esperado


@pytest.mark.parametrize(
    ("texto", "esperado"),
    [
        ("la de San Isidro", "pw_" + "a" * 32),
        ("Miraflores", "pw_" + "b" * 32),
        ("Asistente Contable", None),
    ],
)
def test_la_seleccion_escrita_con_el_mismo_titulo_usa_el_dato_distintivo(texto, esperado):
    resumenes = _resumenes(
        resumen_json("pw_" + "a" * 32, "Asistente Contable", "San Isidro · Turno mañana"),
        resumen_json("pw_" + "b" * 32, "Asistente Contable", "Miraflores · Turno tarde"),
    )
    assert chat.seleccion_escrita(texto, resumenes) == esperado


# Regresión de QA (hallazgo QA-014-15): «cuándo me responden / me avisan» también pregunta cuánto tarda el
# proceso (DURACION); la FAQ que lo responde contesta esa parte de una pregunta combinada.
@pytest.mark.parametrize(
    "texto",
    [
        "¿cuál es el horario y cuándo me responden?",
        "¿cuándo me responden y cuál es el horario?",
        "¿qué requisitos piden y cuándo me avisan?",
    ],
)
def test_qa_cuando_me_responden_es_otra_duda_que_responde_la_faq(texto):
    assert chat.responde_otra_duda(texto, FAQ_TARDA_CHAT) is True


# Regresión de QA (hallazgo QA-014-16): los días de otro asunto del proceso dicho sin determinante («¿Qué días
# hay entrevistas?») no son el horario de la vacante.
@pytest.mark.parametrize(
    ("pregunta", "respuesta"),
    [
        ("¿Qué días hay entrevistas?", "De lunes a viernes."),
        ("¿Qué días hay capacitación?", "De lunes a sábado."),
        ("¿Qué días hay talleres?", "De lunes a sábado."),
        ("¿Qué días hay inducción?", "De lunes a viernes."),
        ("¿Qué días hay evaluaciones?", "De lunes a viernes."),
    ],
)
def test_qa_los_dias_de_otro_asunto_sin_determinante_no_son_el_horario(pregunta, respuesta):
    assert chat.hechos_de_la_faq(faq(pregunta, respuesta)) == []


# Vecinos de QA-014-15: «cuándo me avisan / contactan / dan los resultados» también pregunta cuánto tarda
# el proceso. Todas estas FAQ elegidas por la IA son del proceso y se entregan aparte, también «¿Me
# conviene?» o «¿Hay que ir a la oficina?» (decisión del usuario: confiar en las FAQ que cumplen la norma).
FAQ_ENTREVISTAS_CHAT = faq("¿Qué días hay entrevistas?", "De lunes a viernes.", ["entrevistas"])
FAQ_CONVIENE_CHAT = faq("¿Me conviene?", "Depende de lo que busques.", ["conviene"])


@pytest.mark.parametrize(
    ("texto", "faq_elegida", "responde"),
    [
        ("¿qué requisitos piden y cuándo me contactan?", FAQ_TARDA_CHAT, True),
        ("¿cuál es el horario y cuándo me contestan?", FAQ_TARDA_CHAT, True),
        ("¿cuál es el horario y cuándo me dan los resultados?", FAQ_TARDA_CHAT, True),
        ("¿cuál es el horario y cuándo sabré si quedé?", FAQ_TARDA_CHAT, True),
        ("¿cuál es el horario y en cuántos días me llaman?", FAQ_TARDA_CHAT, True),
        ("¿cuándo me avisan? ¿cuánto pagan?", FAQ_TARDA_CHAT, True),
        ("¿cuál es el horario y qué días hay entrevistas?", FAQ_ENTREVISTAS_CHAT, True),
        ("¿qué días hay entrevistas y cuál es el sueldo?", FAQ_ENTREVISTAS_CHAT, True),
        ("¿cuál es el horario?", FAQ_ENTREVISTAS_CHAT, True),
        ("hola, ¿cuál es el horario?", FAQ_ENTREVISTAS_CHAT, True),
        ("¿cuántos días se trabaja?", FAQ_TARDA_CHAT, True),
        ("¿me conviene? ¿cuál es el sueldo?", FAQ_CONVIENE_CHAT, True),
        ("¿hay que ir a la oficina y cuándo me responden?", FAQ_OFICINA_CHAT, True),
    ],
)
def test_la_faq_de_otro_asunto_que_elige_la_ia_responde_la_otra_parte(texto, faq_elegida, responde):
    assert chat.responde_otra_duda(texto, faq_elegida) is responde


@pytest.mark.parametrize(
    "texto",
    ["¿qué horario tendré cuando pase la entrevista?", "¿cuál es el horario y cuándo me responden?"],
)
def test_cuando_abre_su_clausula_sin_cambiar_los_hechos(texto):
    assert chat.hechos_del_texto(texto) == (["horario"], set())


# Vecinos de QA-014-16: el asunto que nombra la pregunta aprobada de una FAQ, con o sin determinante, se lleva
# los días, el horario, la modalidad, el lugar y los plazos de su respuesta; también la atención («¿Qué días
# abren?») y la publicación de vacantes. Un nombre de vacante («Analista de Pruebas», «el puesto de
# capacitación») o un requisito en la respuesta («cursos de Excel») no es ese asunto.
@pytest.mark.parametrize(
    ("pregunta", "respuesta", "esperado"),
    [
        ("¿Qué días son las clases?", "De lunes a viernes.", []),
        ("¿Qué días hay ferias de empleo?", "De lunes a viernes.", []),
        ("¿Qué días hay charlas?", "Martes a jueves.", []),
        ("¿Qué días son de capacitación?", "De lunes a viernes.", []),
        ("¿Qué días abren?", "De lunes a sábado.", []),
        ("¿Qué días salen nuevas vacantes?", "De lunes a viernes.", []),
        ("¿Qué horario hay para entrevistas?", "De 9:00 a 13:00.", []),
        ("¿Cuál es el horario de capacitación?", "De 9:00 a 13:00.", []),
        ("¿Hay entrevistas presenciales?", "Sí, son presenciales.", []),
        ("¿Dónde hay entrevistas?", "Son en nuestra sede de Miraflores.", []),
        ("¿Hasta cuándo hay entrevistas?", "Hasta el viernes.", []),
        ("¿Qué días se trabaja?", "De lunes a viernes.", ["horario"]),
        ("¿Qué días trabaja el Analista de Pruebas?", "De lunes a viernes.", ["horario"]),
        ("¿Qué horario tiene el puesto de capacitación?", "De 8:00 a 17:00.", ["horario"]),
        ("¿Qué requisitos piden?", "Cursos de Excel y experiencia en pruebas.", ["requisitos"]),
    ],
)
def test_el_asunto_de_la_pregunta_de_la_faq_se_lleva_sus_datos(pregunta, respuesta, esperado):
    assert chat.hechos_de_la_faq(faq(pregunta, respuesta)) == esperado


# Observación de QA sobre la selección escrita: pedir una persona es PERSONA (punto 11) y no elige un título
# que la nombre; una sola palabra genérica del título tampoco. El título completo o una palabra propia sí.
@pytest.mark.parametrize(
    ("texto", "esperado"),
    [
        ("quiero un asesor", None),
        ("un asesor por favor", None),
        ("quiero hablar con un asesor", None),
        ("quiero un asesor de ventas", None),
        ("alguien del equipo", None),
        ("asesor", None),
        ("baja", None),
        ("Asesor de Ventas", "pw_" + "a" * 32),
        ("la del asesor de ventas", "pw_" + "a" * 32),
        ("la de ventas", "pw_" + "a" * 32),
        ("Contador", "pw_" + "b" * 32),
    ],
)
def test_la_seleccion_escrita_no_elige_con_una_frase_de_intencion(texto, esperado):
    resumenes = _resumenes(
        resumen_json("pw_" + "a" * 32, "Asesor de Ventas"), resumen_json("pw_" + "b" * 32, "Contador")
    )
    assert chat.seleccion_escrita(texto, resumenes) == esperado


@pytest.mark.parametrize(
    ("texto", "esperado"), [("la de asesor", "pw_" + "a" * 32), ("quiero un asesor", None)]
)
def test_un_titulo_generico_completo_se_elige_salvo_que_pida_una_persona(texto, esperado):
    resumenes = _resumenes(
        resumen_json("pw_" + "a" * 32, "Asesor"), resumen_json("pw_" + "b" * 32, "Contador")
    )
    assert chat.seleccion_escrita(texto, resumenes) == esperado


# Regresión de QA (hallazgo QA-014-17): el asunto que nombra la pregunta aprobada de una FAQ (la
# capacitación, la entrevista) no se lleva el dato que su respuesta da expresamente del trabajo o del puesto
# («El puesto es de lunes a viernes», «trabajas de 9:00 a 18:00», «El trabajo es presencial», «Los puestos
# son en San Isidro»): esa FAQ afirma un dato de la vacante (punto 33, AC-33), como la misma respuesta sin
# ese asunto en la pregunta.
@pytest.mark.parametrize(
    ("pregunta", "respuesta", "esperado"),
    [
        ("¿Hay capacitación?", "Sí. El puesto es de lunes a viernes.", ["horario"]),
        (
            "¿Hay capacitación antes de empezar?",
            "Sí, una semana. Luego trabajas de lunes a viernes de 9:00 a 18:00.",
            ["horario"],
        ),
        ("¿Dan capacitación?", "Sí, y luego se trabaja de lunes a viernes de 8:00 a 17:00.", ["horario"]),
        ("¿Hay capacitación?", "Sí. El trabajo es presencial.", ["modalidad"]),
        ("¿Hay entrevista?", "Sí. Los puestos son en San Isidro.", ["ubicacion"]),
        ("¿Qué días hay entrevistas?", "De lunes a viernes. El trabajo es de lunes a sábado.", ["horario"]),
        (
            "¿Qué pasa después de la entrevista?",
            "Si quedas, trabajas de lunes a viernes de 9:00 a 18:00.",
            ["horario"],
        ),
    ],
)
def test_qa_el_dato_del_puesto_en_la_respuesta_no_es_del_asunto_de_la_pregunta(pregunta, respuesta, esperado):
    assert chat.hechos_de_la_faq(faq(pregunta, respuesta)) == esperado


# Regresión de QA (hallazgo QA-014-18): unas tallas con guion («S-M-L», «S-M y L») no son un rango de días
# (sábado a martes) aunque la FAQ hable del trabajo o del puesto: la FAQ no afirma el horario.
@pytest.mark.parametrize(
    ("pregunta", "respuesta"),
    [
        ("¿Dan uniforme para trabajar?", "Sí, en tallas S-M-L."),
        ("¿Hay uniforme para el puesto?", "Sí, en tallas S-M y L."),
        ("¿Dan uniforme?", "Sí, para el puesto damos polos en tallas S-M."),
    ],
)
def test_qa_las_tallas_con_guion_no_son_un_rango_de_dias(pregunta, respuesta):
    assert chat.hechos_de_la_faq(faq(pregunta, respuesta)) == []


# Regresión de QA (hallazgo QA-014-19, variante de QA-014-15): «y para cuándo me responden / me llaman»
# pregunta cuánto tarda el proceso; unida al dato con «y», es otra parte del texto que responde la FAQ.
@pytest.mark.parametrize(
    "texto",
    [
        "¿cuál es el horario y para cuándo me responden?",
        "¿cuál es el sueldo y para cuándo me llaman?",
        "¿qué requisitos piden y para cuándo me avisan?",
    ],
)
def test_qa_para_cuando_me_responden_es_otra_duda_que_responde_la_faq(texto):
    assert chat.responde_otra_duda(texto, FAQ_TARDA_CHAT) is True


# Clasificación de cada FAQ para postulantes, «de vacante» o «del proceso» (punto 33, AC-33; decisión del
# usuario: confiar en las FAQ que cumplen la norma). «De vacante» solo si su respuesta tiene un marcador
# explícito de un dato del trabajo con un valor de su lista o si su pregunta es del trabajo sin nombrar otro
# asunto y su respuesta da un valor de la lista (QA-014-36); cualquier otra es «del proceso» y se entrega tal
# cual, en su propio bloque. Una sola
# tabla, sin precedencia por niveles, con los casos de los hallazgos QA-014-02 a QA-014-27 y sus vecinos.
FAQ_DE_VACANTE = [
    # (hallazgo, pregunta, respuesta, datos de la vacante que afirma)
    (
        "QA-014-02",
        "¿Qué horario tiene la vacante?",
        "Todas las vacantes trabajan de 8:00 a 17:00.",
        ["horario"],
    ),
    ("QA-014-02", "¿A qué hora se entra?", "A las 8:00 en todas las vacantes.", ["horario"]),
    ("QA-014-02", "¿Cuánto pagan?", "En Analista de Datos el sueldo es S/ 3 000 al mes.", ["remuneracion"]),
    ("QA-014-03", "¿Qué días se trabaja?", "Se trabaja de lunes a viernes.", ["horario"]),
    (
        "QA-014-05",
        "¿Qué tipo de contrato ofrecen?",
        "Todos nuestros puestos son con contrato indefinido, en planilla.",
        ["tipoContrato"],
    ),
    (
        "QA-014-05",
        "¿Qué requisitos piden?",
        "En todas las vacantes piden secundaria completa y ser mayor de edad.",
        ["requisitos"],
    ),
    ("QA-014-05", "¿Qué beneficios tienen?", "Todos los puestos tienen seguro EPS.", ["beneficios"]),
    ("QA-014-08", "¿Me conviene?", "Se gana alrededor de S/. 1,200 mensuales.", ["remuneracion"]),
    ("QA-014-09", "¿Trabajan los sábados?", "Sí, también se trabaja los sábados.", ["horario"]),
    ("QA-014-09", "¿Puedo trabajar desde casa?", "Sí, puedes trabajar desde casa.", ["modalidad"]),
    ("QA-014-09", "¿Es home office?", "Sí, todos los puestos son home office.", ["modalidad"]),
    ("QA-014-09", "¿En qué distrito es el trabajo?", "Todos los puestos son en San Isidro.", ["ubicacion"]),
    ("QA-014-09", "¿Es part time o full time?", "Todos los puestos son part time.", ["horario"]),
    ("QA-014-09", "¿Me queda cerca?", "Trabajarás en la sede de Miraflores.", ["ubicacion"]),
    ("QA-014-14", "¿Cómo son los puestos?", "Los puestos son de lunes a sábado.", ["horario"]),
    ("QA-014-14", "¿Cuándo se trabaja?", "De lunes a sábado.", ["horario"]),
    ("QA-014-14", "¿Es de lunes a viernes?", "No, es de lunes a sábado.", ["horario"]),
    ("QA-014-14", "¿Cómo es el trabajo?", "Es presencial, de lunes a sábado.", ["horario", "modalidad"]),
    ("QA-014-17", "¿Hay capacitación?", "Sí. El puesto es de lunes a viernes.", ["horario"]),
    ("QA-014-17", "¿Hay entrevista?", "Sí. Los puestos son en San Isidro.", ["ubicacion"]),
    (
        "QA-014-17",
        "¿Qué pasa después de la entrevista?",
        "Si quedas, trabajas de lunes a viernes de 9:00 a 18:00.",
        ["horario"],
    ),
    (
        "QA-014-20",
        "¿Cómo es la capacitación?",
        "La capacitación es de 9:00 a 13:00 y luego trabajas en la sede de Miraflores.",
        ["ubicacion"],
    ),
    ("QA-014-21", "¿Cuál es el sueldo?", "El sueldo es S/ 3 000 al mes.", ["remuneracion"]),
    (
        "QA-014-22",
        "¿Cuánto dura la capacitación?",
        "Una semana. Cuando trabajes con nosotros, tu horario será de lunes a viernes de 9:00 a 18:00.",
        ["horario"],
    ),
    (
        "QA-014-22",
        "¿Cómo es la inducción?",
        "La inducción es de 9:00 a 13:00 y cuando trabajas, tu horario es de 9:00 a 18:00.",
        ["horario"],
    ),
    (
        "QA-014-22",
        "¿Cómo es la capacitación?",
        "Dura una semana. Cuando trabajes, tu sede será la de Miraflores.",
        ["ubicacion"],
    ),
    ("QA-014-22", "¿Dónde trabajaré?", "Tu sede será la de Miraflores.", ["ubicacion"]),
    (
        "QA-014-23",
        "¿La entrevista es presencial?",
        "No, es virtual. El puesto que te ofrecemos es de lunes a viernes.",
        ["horario"],
    ),
    ("QA-014-23", "¿Hay capacitación?", "Sí. Los puestos que ofrecemos son presenciales.", ["modalidad"]),
    (
        "QA-014-23",
        "¿La entrevista es presencial?",
        "No, es virtual. El puesto al que postulas sí es presencial.",
        ["modalidad"],
    ),
    (
        "QA-014-25",
        "¿Puedo dar la entrevista si trabajo?",
        "Sí. Si trabajas, tu sede es la de San Isidro.",
        ["ubicacion"],
    ),
    (
        "QA-014-25",
        "¿Puedo dar la entrevista si trabajo?",
        "Sí. Si trabajas, tu jornada es de 9:00 a 18:00.",
        ["horario"],
    ),
    ("QA-014-25", "¿Hay capacitación?", "Sí. Si trabajas con nosotros, el puesto es remoto.", ["modalidad"]),
    (
        "QA-014-27",
        "¿Hasta cuándo tengo para hacer la prueba?",
        "Tienes 3 días desde que te llega.",
        ["plazos"],
    ),
    ("QA-014-27", "¿Hasta qué hora es la prueba?", "Hasta las 23:59.", ["plazos"]),
    ("vecino", "¿Hay capacitación?", "Sí. El puesto es de 9:00 a 18:00.", ["horario"]),
    ("vecino", "¿Hay capacitación?", "Sí. El trabajo es presencial.", ["modalidad"]),
    ("vecino", "¿Hay capacitación?", "Sí. Los días de trabajo son de lunes a sábado.", ["horario"]),
    ("vecino", "¿Hay entrevista?", "Sí. Todos los puestos son L-S.", ["horario"]),
    (
        "vecino",
        "¿Qué pasa después de la entrevista?",
        "Si quedas, empiezas a trabajar de lunes a viernes.",
        ["horario"],
    ),
    ("vecino", "¿Qué pasa después de la entrevista?", "Si quedas, el puesto es remoto.", ["modalidad"]),
    (
        "vecino",
        "¿Cómo es la capacitación?",
        "Dura una semana. Luego trabajarás en la sede de Miraflores.",
        ["ubicacion"],
    ),
    (
        "vecino",
        "¿Qué días hay entrevistas?",
        "De lunes a viernes. El trabajo es de lunes a sábado.",
        ["horario"],
    ),
    ("vecino", "¿Cuándo me llaman?", "Te llamamos pronto. El puesto es de lunes a sábado.", ["horario"]),
    ("vecino", "¿Cuánto cuesta el examen?", "S/ 50. El puesto paga S/ 1 500 al mes.", ["remuneracion"]),
    (
        "vecino",
        "¿Cómo es la entrevista?",
        "La entrevista es virtual. El horario de trabajo es de 8:00 a 17:00.",
        ["horario"],
    ),
    ("vecino", "¿Cómo empiezo?", "Tras la capacitación, el puesto es de lunes a sábado.", ["horario"]),
    (
        "vecino",
        "¿Hay capacitación?",
        "Sí. El puesto es de atención al cliente, de 9:00 a 18:00.",
        ["horario"],
    ),
    (
        "vecino",
        "¿Hay capacitación?",
        "Sí. El puesto de Analista de Pruebas es de lunes a viernes.",
        ["horario"],
    ),
    ("vecino", "¿Hay capacitación?", "Sí. Analista de Pruebas trabaja de lunes a viernes.", ["horario"]),
    ("vecino", "¿Cómo es la capacitación?", "Dura una semana y luego trabajas de 9:00 a 18:00.", ["horario"]),
    (
        "vecino",
        "¿Cómo es la capacitación?",
        "Dura una semana y después trabajas de lunes a sábado.",
        ["horario"],
    ),
    ("vecino", "¿Hay capacitación?", "Sí. Trabajas de 9:00 a 18:00.", ["horario"]),
    ("vecino", "¿Hay capacitación?", "Sí. Se trabaja de lunes a viernes.", ["horario"]),
    (
        "vecino",
        "¿Hay capacitación?",
        "Sí. Mientras dura la capacitación, el puesto paga S/ 1 500.",
        ["remuneracion"],
    ),
    (
        "vecino",
        "¿Cómo es la capacitación?",
        "La capacitación es de 9:00 a 13:00 y el puesto es remoto.",
        ["modalidad"],
    ),
    (
        "vecino",
        "¿Cómo es la capacitación?",
        "Dura una semana. Si trabajas, tu sede es la de Miraflores.",
        ["ubicacion"],
    ),
    ("vecino", "¿Trabajan los sábados?", "Sí, de 8:00 a 13:00.", ["horario"]),
    ("vecino", "¿Cómo es el trabajo?", "Es remoto, desde casa.", ["modalidad"]),
    ("vecino", "¿Pagan bien?", "Entre 1500 y 2000 soles.", ["remuneracion"]),
    ("vecino", "¿Hay capacitación?", "Sí. Cuando trabajas, tu horario es de 9:00 a 18:00.", ["horario"]),
    ("vecino", "¿Hay capacitación?", "Sí. Tu horario es de 9:00 a 18:00 cuando trabajas.", ["horario"]),
    (
        "vecino",
        "¿Hay capacitación?",
        "Sí. Cuando trabajes con nosotros tu horario será de 9:00 a 18:00.",
        ["horario"],
    ),
    (
        "vecino",
        "¿Cómo es la capacitación?",
        "La capacitación es de 9:00 a 13:00 y cuando trabajas, tu horario es de 9:00 a 18:00.",
        ["horario"],
    ),
]
FAQ_DEL_PROCESO = [
    # (hallazgo, pregunta, respuesta)
    ("QA-014-02", "¿Hay que ir a la oficina?", "Sí, se asiste todos los días."),
    ("QA-014-02", "¿Me conviene?", "Depende de lo que busques."),
    (
        "QA-014-03",
        "¿La entrevista es presencial o virtual?",
        "Las entrevistas son virtuales, por videollamada.",
    ),
    (
        "QA-014-03",
        "¿Qué documentos necesito para el contrato?",
        "Para firmar el contrato trae tu DNI y un recibo de luz.",
    ),
    (
        "QA-014-03",
        "¿Qué documentos necesito para el contrato?",
        "Se firma un contrato indefinido; trae tu DNI.",
    ),
    ("QA-014-03", "¿Cómo es la entrevista?", "Es presencial, en nuestra sede."),
    ("QA-014-03", "¿Cuánto cuesta el examen médico?", "Cuesta S/ 50 y lo pagas en la clínica."),
    ("QA-014-10", "¿La entrevista es presencial o virtual?", "Las entrevistas son virtuales."),
    ("QA-014-11", "¿Cuánto tarda el proceso?", "Unas dos semanas."),
    ("QA-014-16", "¿Qué días hay entrevistas?", "De lunes a viernes."),
    ("QA-014-16", "¿Qué horario hay para entrevistas?", "De 9:00 a 13:00."),
    ("QA-014-16", "¿Qué días son las clases?", "De lunes a viernes."),
    ("QA-014-16", "¿Qué días abren?", "De lunes a sábado."),
    ("QA-014-18", "¿Dan uniforme para trabajar?", "Sí, en tallas S-M-L."),
    ("QA-014-18", "¿Hay uniforme para el puesto?", "Sí, en tallas S-M y L."),
    ("QA-014-20", "¿Cuándo es la inducción?", "El primer día que empiezas a trabajar, de 9:00 a 11:00."),
    (
        "QA-014-20",
        "¿Cómo es la capacitación?",
        "La capacitación es de lunes a viernes de 9:00 a 13:00 y luego trabajas en tu sede.",
    ),
    ("QA-014-22", "¿Hay capacitación?", "Sí. Si trabajas, el horario es de 9:00 a 18:00."),
    ("QA-014-22", "¿Cómo es la capacitación?", "Dura una semana. Cuando trabajas, es de lunes a sábado."),
    ("QA-014-24", "¿Hasta cuándo tengo que esperar?", "Te respondemos en unas dos semanas."),
    (
        "QA-014-25",
        "¿Puedo dar la entrevista si estoy trabajando?",
        "Sí. Si trabajas, puedes elegir una entrevista de 18:00 a 20:00.",
    ),
    (
        "QA-014-25",
        "¿Puedo dar la entrevista si estoy trabajando?",
        "Sí. Si trabajas, la entrevista puede ser virtual.",
    ),
    ("QA-014-25", "¿Puedo dar la entrevista si estoy trabajando?", "Sí. Si trabajas, puede ser virtual."),
    (
        "QA-014-25",
        "¿Puedo dar la entrevista si estoy trabajando?",
        "Sí. Si trabajas, coordinamos un horario después de las 18:00.",
    ),
    (
        "QA-014-25",
        "¿Puedo dar la entrevista si estoy trabajando?",
        "Sí. Si trabajas, dinos tu horario y la programamos fuera de él.",
    ),
    (
        "QA-014-25",
        "¿Puedo dar la entrevista si estoy trabajando?",
        "Sí. Si trabajas, te damos otra hora: de 19:00 a 21:00.",
    ),
    ("QA-014-25", "¿Puedo dar la entrevista aunque trabaje?", "Sí. Si trabajas, es virtual."),
    (
        "QA-014-25",
        "¿Dónde es la entrevista?",
        "En nuestra oficina de San Isidro. Si trabajas lejos, puede ser virtual.",
    ),
    (
        "QA-014-25",
        "¿Cuándo es la entrevista?",
        "Te avisamos por aquí. Si trabajas, podemos agendarla de lunes a viernes después de las 18:00.",
    ),
    ("QA-014-25", "¿Puedo dar la prueba si trabajo?", "Sí. Si trabajas, la puedes dar de 19:00 a 23:00."),
    ("QA-014-25", "¿Hay capacitación?", "Sí. Si trabajas con nosotros, puede ser remoto."),
    ("QA-014-25", "¿Puedo estudiar?", "Sí. Si trabajas, puede ser virtual."),
    (
        "QA-014-25",
        "¿Cómo es la entrevista?",
        "Es presencial en San Isidro, en cuanto trabajes te mandamos a tu sede.",
    ),
    ("QA-014-26", "¿Cuánto tarda el proceso?", "Suele tomar unas dos semanas."),
    ("vecino", "¿Hay capacitación?", "Sí, y los días que trabajas son de lunes a viernes."),
    ("vecino", "¿Cómo son los puestos?", "La capacitación es de lunes a sábado."),
    ("vecino", "¿Cómo son los puestos?", "La capacitación para el puesto es de lunes a viernes."),
    ("vecino", "¿Hay capacitación?", "La capacitación es de 9:00 a 13:00, antes de empezar a trabajar."),
    ("vecino", "¿Hay capacitación?", "Si te dan el puesto, la capacitación es de lunes a viernes."),
    ("vecino", "¿Cuándo atienden?", "Atendemos de lunes a sábado."),
    ("vecino", "¿Cuándo me llaman?", "Te llamamos de lunes a viernes."),
    ("vecino", "¿Cuándo publican vacantes?", "Las vacantes se publican de lunes a viernes a las 9:00."),
    ("vecino", "¿Dónde dejo mis documentos?", "La oficina queda en Miraflores; ahí dejas tus documentos."),
    ("vecino", "¿Hay capacitación?", "Sí, y la entrevista de trabajo es de 9:00 a 12:00."),
    ("vecino", "¿Qué documentos necesito?", "Para el contrato de trabajo trae tu DNI."),
    ("vecino", "¿Hay capacitación?", "La capacitación es de 9:00 a 13:00, luego trabajas en tu sede."),
    ("vecino", "¿Hay capacitación?", "La capacitación es de lunes a viernes y trabajas en tu sede."),
    ("vecino", "¿Cómo es la capacitación?", "La capacitación es presencial y después trabajas en tu sede."),
    ("vecino", "¿Hay capacitación?", "Cuando empiezas a trabajar la capacitación es de 9:00 a 13:00."),
    ("vecino", "¿Hay capacitación?", "Antes de que trabajes la capacitación es de 9:00 a 13:00."),
    ("vecino", "¿Puedo dar la entrevista si trabajo?", "Sí. Si trabajas, la entrevista puede ser virtual."),
    ("vecino", "¿Puedo dar la entrevista si trabajo?", "Sí. La entrevista puede ser virtual si trabajas."),
    ("vecino", "¿Puedo dar la entrevista si trabajo?", "Sí. Si trabajas la entrevista puede ser virtual."),
    (
        "vecino",
        "¿Puedo dar la entrevista si trabajo?",
        "Sí. Si trabajas, puedes elegir una entrevista de 18:00 a 20:00.",
    ),
    (
        "vecino",
        "¿Puedo dar la entrevista si trabajo?",
        "Sí. Puedes elegir una entrevista de 18:00 a 20:00 si trabajas.",
    ),
    ("vecino", "¿Cómo es la capacitación?", "Mientras trabajas, la capacitación es de 9:00 a 13:00."),
    ("vecino", "¿Puedo dar la prueba si trabajo?", "Sí. Si trabajas, la entrevista puede ser virtual."),
    ("vecino", "¿Cuándo es la entrevista?", "Cuando trabajas de día, te llamamos después de las 18:00."),
    ("vecino", "¿Hay capacitación?", "Sí, de lunes a viernes de 9:00 a 13:00."),
    ("vecino", "¿Hay capacitación?", "Sí. El horario es de 9:00 a 13:00."),
    ("vecino", "¿El puesto tiene capacitación?", "Sí, de lunes a viernes."),
    ("vecino", "¿Cómo es la entrevista?", "Es presencial para todos los puestos, de 9:00 a 12:00."),
    ("vecino", "¿Dónde hay entrevistas?", "Son en nuestra sede de Miraflores."),
    ("vecino", "¿Qué días me llaman?", "De lunes a viernes."),
    ("vecino", "¿Hay capacitación?", "Sí, de 9:00 a 13:00 mientras trabajas."),
    ("vecino", "¿Hay capacitación?", "Sí, la primera semana que trabajas, de 9:00 a 13:00."),
    ("vecino", "¿Cómo es la inducción?", "Cuando empiezas a trabajar, es de lunes a viernes."),
    ("vecino", "¿Cómo es la capacitación?", "Es presencial, el primer día que empiezas a trabajar."),
    ("vecino", "¿Cómo es la capacitación?", "Es de 9:00 a 13:00 y después trabajas en tu sede."),
    ("vecino", "¿Cuándo es la inducción?", "El primer día que empiezas a trabajar es de 9:00 a 11:00."),
    ("vecino", "¿Hay capacitación?", "La semana en que empiezas a trabajar es de lunes a viernes."),
    ("vecino", "¿Hay capacitación?", "La semana en que empiezas a trabajar, de lunes a viernes."),
    ("vecino", "¿Hay inducción?", "El día que comienzas a trabajar es de 9:00 a 13:00."),
    ("vecino", "¿Hay inducción?", "El día que comienzas a trabajar, de 9:00 a 13:00."),
    ("vecino", "¿Puedo dar la entrevista si trabajo?", "Sí. Puede ser después de las 18:00 si trabajas."),
    ("vecino", "¿Cuándo es la entrevista?", "Si trabajas, la coordinamos de 18:00 a 20:00."),
    (
        "vecino",
        "¿Cuándo es la entrevista?",
        "Cuando trabajas de día, puedes pedirla en la noche, de 19:00 a 21:00.",
    ),
    (
        "vecino",
        "¿Cómo es la capacitación?",
        "Dura una semana. Si trabajas, puede ser los sábados de 9:00 a 13:00.",
    ),
    ("vecino", "¿Hay trabajo en provincia?", "Sí, hay vacantes que están en Arequipa y Trujillo."),
    ("vecino", "¿Cuándo empiezo?", "El primer día que empiezas a trabajar es de 9:00 a 11:00."),
    ("vecino", "¿Hay capacitación?", "Sí. El horario es de 9:00 a 18:00 si trabajas."),
    ("vecino", "¿Cómo es la capacitación?", "Dura una semana. Cuando trabajas te toca de 9:00 a 18:00."),
    ("vecino", "¿Hay capacitación?", "Sí. Si trabajas, la modalidad es remota."),
]


@pytest.mark.parametrize(
    ("pregunta", "respuesta", "datos"),
    [
        *(pytest.param(p, r, d, id=f"vacante-{h}-{i}") for i, (h, p, r, d) in enumerate(FAQ_DE_VACANTE, 1)),
        *(pytest.param(p, r, [], id=f"proceso-{h}-{i}") for i, (h, p, r) in enumerate(FAQ_DEL_PROCESO, 1)),
    ],
)
def test_clasificacion_de_la_faq_de_vacante_o_del_proceso(pregunta, respuesta, datos):
    elegida = faq(pregunta, respuesta)
    assert chat.hechos_de_la_faq(elegida) == datos
    # La del proceso se entrega siempre en su propio bloque junto al hecho de EX; la de vacante, nunca.
    assert chat.responde_otra_duda("¿cuál es el horario?", elegida) is (not datos)


# De quién es un dato en el texto de la persona (la red sobre su pregunta): la vacante nombrada expresamente
# en la cláusula gana; si no, el asunto de la cláusula; si no, la vacante.
@pytest.mark.parametrize(
    ("texto", "propios", "ajenos"),
    [
        pytest.param("¿el puesto es presencial como la entrevista?", ["modalidad"], set(), id="nivel1-1"),
        pytest.param(
            "¿se trabaja de lunes a sábado como en la capacitación?", ["horario"], set(), id="nivel1-2"
        ),
        pytest.param(
            "¿El horario de trabajo es el mismo que el de la capacitación?", ["horario"], set(), id="nivel1-3"
        ),
        pytest.param("¿la entrevista es presencial o trabajan remoto?", ["modalidad"], set(), id="nivel1-4"),
        pytest.param("¿la entrevista es presencial?", [], {"modalidad"}, id="nivel2-1"),
        pytest.param("¿La entrevista para el puesto es presencial?", [], {"modalidad"}, id="nivel2-2"),
        pytest.param("¿el horario de la capacitación cuál es?", [], {"horario"}, id="nivel2-3"),
        pytest.param(
            "¿Qué documentos necesito para firmar el contrato de trabajo?",
            [],
            {"tipoContrato"},
            id="nivel2-5",
        ),
        pytest.param(
            "¿La entrevista es presencial y qué horario tiene la vacante?",
            ["horario"],
            {"modalidad"},
            id="nivel2-4",
        ),
        pytest.param("¿el trabajo es presencial?", ["modalidad"], set(), id="nivel4-1"),
        pytest.param("¿Qué horario tendré si paso la entrevista?", ["horario"], set(), id="nivel4-2"),
        # La subordinada habitual o condicional con trabajar, con coma o sin ella, no decide (QA-014-25).
        pytest.param(
            "si estoy trabajando la entrevista puede ser virtual?", [], {"modalidad"}, id="nivel2-6"
        ),
        pytest.param("¿si trabajas la entrevista es virtual?", [], {"modalidad"}, id="nivel2-7"),
        pytest.param("si trabajo, ¿la entrevista puede ser virtual?", [], {"modalidad"}, id="nivel2-8"),
        pytest.param("¿si trabajo con ustedes el horario es de 9 a 6?", ["horario"], set(), id="nivel4-3"),
        pytest.param("¿cuando trabaje cuál será mi horario?", ["horario"], set(), id="nivel4-4"),
    ],
)
def test_precedencia_de_la_atribucion_en_el_texto_de_la_persona(texto, propios, ajenos):
    assert chat.hechos_del_texto(texto) == (propios, ajenos)


@pytest.mark.parametrize(
    ("texto", "temas", "quedan"),
    [
        ("¿cómo es la entrevista para el puesto?", ["modalidad"], []),
        ("¿cómo es la entrevista y el puesto es presencial?", ["modalidad"], ["modalidad"]),
        ("¿cómo es el puesto después de la entrevista?", ["modalidad"], ["modalidad"]),
    ],
)
def test_la_ia_sigue_la_misma_precedencia(texto, temas, quedan):
    assert chat.temas_de_la_ia(texto, temas) == quedan


# Vecinos de QA-014-18: las iniciales de días junto a tallas o en una pregunta del uniforme no son días; un
# rango claro o en contexto de días sí, también en la misma oración que unas tallas.
@pytest.mark.parametrize(
    ("pregunta", "respuesta", "esperado"),
    [
        ("¿Dan uniforme para trabajar?", "Sí, S-M-L.", []),
        ("¿Dan uniforme para trabajar?", "Sí, en S-M.", []),
        ("¿Qué tallas hay?", "S-M para todos los puestos.", []),
        ("¿Cómo son los puestos?", "Todos los puestos son L-S y usan polo en tallas S-M-L.", ["horario"]),
        ("¿Qué días se trabaja?", "De M a S.", ["horario"]),
        ("¿Cómo son los puestos?", "Son de M a S.", ["horario"]),
    ],
)
def test_vecinos_de_las_tallas_con_guion(pregunta, respuesta, esperado):
    assert chat.hechos_de_la_faq(faq(pregunta, respuesta)) == esperado


@pytest.mark.parametrize(
    ("horario_ex", "coincide"), [("Lunes a sábado, de 9:00 a 18:00.", True), ("Lunes a viernes.", False)]
)
def test_las_tallas_no_suman_dias_al_comparar_con_ex(horario_ex, coincide):
    cambios = {"vacante__ficha__horario": {"estado": "PUBLICADO", "texto": horario_ex}}
    afirma = faq("¿Cómo son los puestos?", "Todos los puestos son L-S y usan polo en tallas S-M-L.")
    assert chat.coincide_con_ex(afirma, ctx(**cambios)) is coincide


# Vecinos de QA-014-19: una preposición con «cuándo/cuánto» abre la cláusula de la otra duda, con «y» o sin
# ella; los hechos del texto no cambian. La FAQ del proceso va aparte en todos los casos.
@pytest.mark.parametrize(
    ("texto", "faq_elegida", "responde"),
    [
        ("¿cuál es el horario y para cuándo tendré respuesta?", FAQ_TARDA_CHAT, True),
        ("¿cuál es el horario para cuándo me responden?", FAQ_TARDA_CHAT, True),
        ("¿cuál es el horario y en cuántos días me responden?", FAQ_TARDA_CHAT, True),
        ("¿hay que ir a la oficina y para cuándo me responden?", FAQ_OFICINA_CHAT, True),
    ],
)
def test_vecinos_de_para_cuando_me_responden(texto, faq_elegida, responde):
    assert chat.responde_otra_duda(texto, faq_elegida) is responde


@pytest.mark.parametrize(
    ("texto", "hechos"),
    [
        ("¿cuál es el horario y para cuándo me responden?", (["horario"], set())),
        ("¿el sueldo es de cuánto?", (["remuneracion"], set())),
        ("¿la entrevista hasta cuándo es?", ([], {"plazos"})),
    ],
)
def test_la_preposicion_con_cuando_no_cambia_los_hechos(texto, hechos):
    assert chat.hechos_del_texto(texto) == hechos


# Regresión de QA (hallazgo QA-014-20): trabajar conjugado en una subordinada o en otra parte coordinada de
# la oración («el primer día que empiezas a trabajar», «cuando empiezas a trabajar», «antes de que
# trabajes», «y luego trabajas en tu sede») no hace de la vacante la dueña de la hora, los días o el lugar
# que la oración da de otro asunto (la inducción, la capacitación), igual que «antes de empezar a
# trabajar»: la FAQ no afirma un dato de la vacante (punto 12, AC-07, AC-33).
@pytest.mark.parametrize(
    ("pregunta", "respuesta"),
    [
        ("¿Cuándo es la inducción?", "El primer día que empiezas a trabajar, de 9:00 a 11:00."),
        ("¿Cuándo es la inducción?", "La inducción es cuando empiezas a trabajar, de 9:00 a 11:00."),
        ("¿Hay capacitación?", "Sí, de 9:00 a 13:00 antes de que trabajes."),
        ("¿Dónde es la capacitación?", "Es en la sede de Miraflores, antes de que trabajes."),
        (
            "¿Cómo es la capacitación?",
            "La capacitación es de lunes a viernes de 9:00 a 13:00 y luego trabajas en tu sede.",
        ),
    ],
)
def test_qa_trabajar_en_otra_parte_de_la_oracion_no_se_lleva_el_dato_del_asunto(pregunta, respuesta):
    assert chat.hechos_de_la_faq(faq(pregunta, respuesta)) == []


# Regresión de QA (hallazgo QA-014-21, pendiente declarado de QA-014-19): «y hasta cuándo me responden»
# pregunta cuánto tarda el proceso, no el plazo de la prueba: unida al dato con «y», es otra parte del texto
# que responde la FAQ elegida.
@pytest.mark.parametrize(
    "texto",
    [
        "¿cuál es el horario y hasta cuándo me responden?",
        "¿qué requisitos piden y hasta cuándo me avisan?",
    ],
)
def test_qa_hasta_cuando_me_responden_es_otra_duda_que_responde_la_faq(texto):
    assert chat.responde_otra_duda(texto, FAQ_TARDA_CHAT) is True


# Vecinos de QA-014-21: «hasta cuándo» con un verbo de respuesta o aviso (me contactan, me van a llamar, dan
# los resultados) es la otra duda que responde la FAQ de cuánto tarda. Con el plazo de la prueba, ese plazo lo
# da EX si la IA lo marca, y la FAQ del proceso que eligió también va aparte.
@pytest.mark.parametrize(
    ("texto", "responde"),
    [
        ("¿cuál es el sueldo y hasta cuándo me contactan?", True),
        ("¿cuál es el horario y hasta cuándo me van a llamar?", True),
        ("¿cuál es el horario y hasta cuándo dan los resultados?", True),
        ("¿cuál es el horario y hasta cuándo es la prueba?", True),
        ("¿cuál es el horario y hasta cuándo tengo para la prueba?", True),
    ],
)
def test_vecinos_de_hasta_cuando_me_responden(texto, responde):
    assert chat.responde_otra_duda(texto, FAQ_TARDA_CHAT) is responde


@pytest.mark.parametrize(
    ("texto", "hechos"),
    [
        ("¿hasta cuándo me responden?", ([], set())),
        ("¿cuál es el horario y hasta cuándo me avisan?", (["horario"], set())),
        ("¿hasta cuándo respondo la prueba?", (["plazos"], set())),
        ("¿hasta cuándo es la prueba?", (["plazos"], set())),
        ("¿hasta cuándo envío mis documentos?", ([], {"plazos"})),
    ],
)
def test_hasta_cuando_solo_es_plazo_si_no_pregunta_cuando_responden(texto, hechos):
    assert chat.hechos_del_texto(texto) == hechos


# Regresión de QA (hallazgo QA-014-22): una subordinada habitual o condicional con trabajar («cuando
# trabajas», «cuando trabajes con nosotros», «si trabajas con nosotros») no decide; el marcador explícito de
# la principal, sí: con el posesivo de la persona y su valor («tu horario será…», «tu sede será…») la FAQ
# afirma un dato de la vacante aunque su pregunta trate la capacitación o la inducción (punto 33, AC-33).
@pytest.mark.parametrize(
    ("pregunta", "respuesta", "hechos"),
    [
        (
            "¿Cuánto dura la capacitación?",
            "Una semana. Cuando trabajes con nosotros, tu horario será de lunes a viernes de 9:00 a 18:00.",
            ["horario"],
        ),
        ("¿Hay capacitación?", "Sí. Cuando trabajas, tu horario es de 9:00 a 18:00.", ["horario"]),
        # «El horario es…» sin «de trabajo» ni un posesivo no es un marcador explícito: del proceso.
        (
            "¿Cómo es la inducción?",
            "Dura un día. Mientras trabajas, el horario es de 9:00 a 18:00.",
            [],
        ),
        (
            "¿Cómo es la capacitación?",
            "Dura una semana. Si trabajas con nosotros, tu horario es de 9:00 a 18:00.",
            ["horario"],
        ),
        (
            "¿Cómo es la capacitación?",
            "Dura una semana. Cuando trabajes, tu sede será la de Miraflores.",
            ["ubicacion"],
        ),
    ],
)
def test_qa_trabajar_en_una_subordinada_habitual_no_quita_el_dato_de_la_vacante(pregunta, respuesta, hechos):
    assert chat.hechos_de_la_faq(faq(pregunta, respuesta)) == hechos


# Regresión de QA (hallazgo QA-014-23, variante de QA-014-17): la vacante como sujeto con una relativa entre
# el sujeto y el verbo («El puesto que te ofrecemos es…», «Los puestos que ofrecemos son…», «El puesto al que
# postulas es…») también la nombra expresamente: el dato es de la vacante aunque la pregunta de la FAQ trate
# otro asunto (punto 33, AC-33).
@pytest.mark.parametrize(
    ("pregunta", "respuesta", "hechos"),
    [
        (
            "¿La entrevista es presencial?",
            "No, es virtual. El puesto que te ofrecemos es de lunes a viernes.",
            ["horario"],
        ),
        ("¿Hay capacitación?", "Sí. Los puestos que ofrecemos son presenciales.", ["modalidad"]),
        (
            "¿La entrevista es presencial?",
            "No, es virtual. El puesto al que postulas sí es presencial.",
            ["modalidad"],
        ),
    ],
)
def test_qa_la_vacante_sujeto_con_una_relativa_nombra_la_vacante(pregunta, respuesta, hechos):
    assert chat.hechos_de_la_faq(faq(pregunta, respuesta)) == hechos


# Regresión de QA (hallazgo QA-014-24, variante de QA-014-21): «hasta cuándo tendré respuesta» o «hasta cuándo
# sabré si quedé» preguntan cuánto tarda el proceso, como sin «hasta» («y cuándo tendré respuesta», que ya
# responde la FAQ elegida): no son el plazo de la prueba.
@pytest.mark.parametrize(
    "texto",
    [
        "¿cuál es el horario y hasta cuándo tendré respuesta?",
        "¿cuál es el horario y hasta cuándo sabré si quedé?",
    ],
)
def test_qa_hasta_cuando_tendre_respuesta_es_otra_duda_que_responde_la_faq(texto):
    assert chat.responde_otra_duda(texto, FAQ_TARDA_CHAT) is True


# Vecinos de QA-014-22/23: el posesivo con su valor delante de la subordinada también es un marcador; un valor
# suelto tras la subordinada, empezar a trabajar o una relativa sin el verbo de la vacante, no.
@pytest.mark.parametrize(
    ("pregunta", "respuesta", "hechos"),
    [
        ("¿Cómo es la capacitación?", "Tu horario es de 9:00 a 18:00 cuando trabajas.", ["horario"]),
        # Un valor suelto tras la subordinada, sin marcador: del proceso.
        ("¿Cómo es la capacitación?", "Dura una semana. Cuando trabajas, es de lunes a sábado.", []),
        ("¿Hay inducción?", "Apenas empieces a trabajar, tienes la inducción de 9:00 a 11:00.", []),
        ("¿Hay capacitación?", "Si te dan el puesto que buscas la capacitación es de lunes a viernes.", []),
        (
            "¿Hay capacitación?",
            "Sí. Los puestos que tenemos son de lunes a viernes, de 9:00 a 18:00.",
            ["horario"],
        ),
    ],
)
def test_vecinos_de_la_subordinada_habitual_y_la_relativa_de_la_vacante(pregunta, respuesta, hechos):
    assert chat.hechos_de_la_faq(faq(pregunta, respuesta)) == hechos


# Vecinos de QA-014-24: «hasta cuándo recibiré noticias / sabré algo» también preguntan cuánto tarda; «hasta
# cuándo tengo para la prueba» sigue siendo el plazo, y la vacante sujeto con su relativa en la pregunta de la
# persona es de la vacante salvo como complemento de otro asunto.
@pytest.mark.parametrize(
    ("texto", "hechos"),
    [
        ("¿hasta cuándo recibiré noticias?", ([], set())),
        ("¿hasta cuándo sabré algo?", ([], set())),
        ("¿hasta cuándo tengo para la prueba?", (["plazos"], set())),
        ("¿el puesto que me ofrecen es presencial?", (["modalidad"], set())),
        ("¿la entrevista para el puesto que postulé es presencial?", ([], {"modalidad"})),
    ],
)
def test_vecinos_de_hasta_cuando_tendre_respuesta_y_la_relativa(texto, hechos):
    assert chat.hechos_del_texto(texto) == hechos


# Regresión de QA (hallazgo QA-014-25, misma clase que QA-014-20): en una FAQ que cumple la norma (una duda
# del proceso, sin datos de la vacante), «si trabajas / cuando trabajas» habla del trabajo actual de la
# persona y la oración principal nombra expresamente la entrevista o la prueba: la hora o la modalidad son de
# ese asunto, no de la vacante. La FAQ no afirma ningún dato de la vacante (punto 12, AC-07; punto 33, AC-33).
@pytest.mark.parametrize(
    ("pregunta", "respuesta"),
    [
        (
            "¿Puedo dar la entrevista si estoy trabajando?",
            "Sí. Si trabajas, puedes elegir una entrevista de 18:00 a 20:00.",
        ),
        (
            "¿Puedo dar la entrevista si estoy trabajando?",
            "Sí. Si trabajas, la entrevista puede ser virtual.",
        ),
        (
            "¿Puedo dar la entrevista si estoy trabajando?",
            "Sí. Si trabajas de día, la entrevista puede ser de 18:00 a 20:00.",
        ),
        (
            "¿Puedo dar la prueba si trabajo?",
            "Sí. Si trabajas, la prueba la puedes dar en la noche, es virtual.",
        ),
    ],
)
def test_qa_si_trabajas_con_la_entrevista_en_la_principal_no_es_dato_de_la_vacante(pregunta, respuesta):
    assert chat.hechos_de_la_faq(faq(pregunta, respuesta)) == []


# Regresión de QA (hallazgo QA-014-24, formas que la corrección no cubre): «hasta cuándo tengo que esperar» o
# «hasta cuándo me dicen algo» preguntan cuánto tarda el proceso, como «hasta cuándo tendré respuesta»: con la
# FAQ de cuánto tarda que eligió la IA, esa parte es otra duda que la FAQ responde (punto 10, AC-07).
@pytest.mark.parametrize(
    "texto",
    [
        "¿cuál es el horario y hasta cuándo tengo que esperar?",
        "¿cuál es el horario y hasta cuándo me dicen algo?",
    ],
)
def test_qa_hasta_cuando_tengo_que_esperar_es_otra_duda_que_responde_la_faq(texto):
    assert chat.responde_otra_duda(texto, FAQ_TARDA_CHAT) is True


# Vecinos de QA-014-24: «hasta cuándo» (o «hasta qué día / hora») sin la tarea ni un verbo de la persona sobre
# ella pregunta cuánto tarda el proceso, y la FAQ de cuánto tarda que eligió la IA la responde. Con la prueba,
# la entrega o un verbo de la persona sobre la tarea es un plazo, que da EX si la IA lo marca; la FAQ del
# proceso elegida va aparte igual.
@pytest.mark.parametrize(
    ("texto", "responde"),
    [
        ("¿cuál es el horario y hasta cuándo debo esperar?", True),
        ("¿cuál es el horario y hasta cuándo espero?", True),
        ("¿cuál es el horario y hasta cuándo esperaré la respuesta?", True),
        ("¿cuál es el horario y hasta cuándo me dirán algo?", True),
        ("¿cuál es el horario y hasta cuándo salen los resultados?", True),
        ("¿cuál es el horario y hasta cuándo se demoran?", True),
        ("¿cuál es el horario y hasta cuándo me tienen que responder?", True),
        ("¿cuál es el horario y hasta cuándo esperan para responderme?", True),
        ("¿cuál es el horario y hasta cuándo me entregan los resultados?", True),
        ("¿cuál es el horario y hasta qué día tengo que esperar?", True),
        ("¿cuál es el horario y hasta cuándo me dicen algo de mi postulación?", True),
        ("¿cuál es el horario y hasta cuándo me responden del proceso?", True),
        ("¿cuál es el horario y hasta cuándo salen los resultados de la prueba?", True),
        ("¿cuál es el horario y hasta cuándo me avisan de la evaluación?", True),
        ("¿cuál es el horario y hasta cuándo tengo que esperar por mi postulación?", True),
        ("¿cuál es el horario y hasta cuándo se demora la postulación?", True),
        ("¿cuál es el horario y hasta cuándo tengo para responder?", True),
        ("¿cuál es el horario y hasta cuándo entrego?", True),
        ("¿cuál es el horario y hasta qué hora puedo entregarla?", True),
    ],
)
def test_vecinos_de_hasta_cuando_tengo_que_esperar(texto, responde):
    assert chat.responde_otra_duda(texto, FAQ_TARDA_CHAT) is responde


@pytest.mark.parametrize(
    ("texto", "hechos"),
    [
        ("¿hasta cuándo tengo que esperar?", ([], set())),
        ("¿hasta cuándo me dicen algo?", ([], set())),
        ("¿hasta qué día tengo que esperar?", ([], set())),
        ("¿hasta cuándo me dicen algo de mi postulación?", ([], set())),
        ("¿hasta cuándo me llaman por la evaluación?", ([], set())),
        ("¿hasta cuándo salen los resultados de la prueba?", ([], set())),
        ("¿los resultados de la prueba hasta cuándo salen?", ([], set())),
        ("¿hasta cuándo entrego la prueba?", (["plazos"], set())),
        ("¿hasta cuándo puedo completar la evaluación?", (["plazos"], set())),
        ("¿hasta cuándo envío mis documentos?", ([], {"plazos"})),
        ("¿la prueba hasta cuándo es?", (["plazos"], set())),
        ("¿hasta cuándo vence la prueba?", (["plazos"], set())),
        ("¿hasta cuándo puedo hacerla?", (["plazos"], set())),
        ("¿hasta cuándo dura la evaluación?", (["plazos"], set())),
        ("¿hasta qué hora puedo entregar la prueba?", (["plazos"], set())),
        ("¿hasta cuándo está abierta la convocatoria?", ([], {"plazos"})),
        ("¿hasta qué día puedo postular?", ([], {"plazos"})),
    ],
)
def test_hasta_cuando_solo_es_plazo_si_nombra_la_tarea(texto, hechos):
    assert chat.hechos_del_texto(texto) == hechos


# Una FAQ de cuánto tarda con «hasta cuándo tengo que esperar» en su pregunta no afirma un plazo de la prueba;
# con la prueba, sí.
@pytest.mark.parametrize(
    ("pregunta", "respuesta", "hechos"),
    [
        ("¿Hasta cuándo tengo que esperar?", "Te respondemos en unas dos semanas.", []),
        ("¿Hasta qué día tengo que esperar?", "Te respondemos en unas dos semanas.", []),
        ("¿Hasta qué hora es la prueba?", "Hasta las 23:59.", ["plazos"]),
    ],
)
def test_la_faq_de_hasta_cuando_esperar_no_afirma_un_plazo(pregunta, respuesta, hechos):
    assert chat.hechos_de_la_faq(faq(pregunta, respuesta)) == hechos


# Vecinos de QA-014-25: la subordinada habitual o condicional con trabajar no es un marcador («si trabajas en
# Miraflores», «si trabajas los sábados»); solo cuenta un marcador explícito de la principal («el puesto es
# remoto»).
@pytest.mark.parametrize(
    ("pregunta", "respuesta", "hechos"),
    [
        (
            "¿Puedo dar la entrevista si estoy trabajando?",
            "Sí. Cuando trabajas, la entrevista puede ser de 18:00 a 20:00.",
            [],
        ),
        (
            "¿Puedo dar la entrevista si estoy trabajando?",
            "Sí. Mientras trabajes, la entrevista puede ser virtual.",
            [],
        ),
        (
            "¿Puedo dar la entrevista si estoy trabajando?",
            "Sí. Si trabajas en Miraflores, la entrevista puede ser en San Isidro.",
            [],
        ),
        (
            "¿Puedo dar la entrevista si estoy trabajando?",
            "Sí. Si trabajas los sábados, la entrevista puede ser el lunes.",
            [],
        ),
        ("¿Cuándo me llaman?", "Si trabajas, te llamamos después de las 18:00.", []),
        (
            "¿Cómo es la capacitación?",
            "La capacitación es virtual y si trabajas, la entrevista es presencial.",
            [],
        ),
        ("¿Hay capacitación?", "Sí. Si trabajas con nosotros, el puesto es remoto.", ["modalidad"]),
    ],
)
def test_vecinos_de_si_trabajas_con_otro_asunto_en_la_principal(pregunta, respuesta, hechos):
    assert chat.hechos_de_la_faq(faq(pregunta, respuesta)) == hechos


# Regresión de QA (hallazgo QA-014-25, corrección parcial): en una FAQ del proceso que cumple la norma, la
# respuesta suele omitir el asunto que nombra su pregunta («¿Puedo dar la entrevista si estoy trabajando?» →
# «Sí. Si trabajas, puede ser virtual.»). Con «si / cuando trabajas» (el trabajo actual de la persona) y un
# valor sin marcador explícito, la FAQ es del proceso: no afirma ningún dato de la vacante (punto 12, AC-07;
# punto 33, AC-33).
@pytest.mark.parametrize(
    ("pregunta", "respuesta"),
    [
        ("¿Puedo dar la entrevista si estoy trabajando?", "Sí. Si trabajas, puede ser virtual."),
        ("¿Puedo dar la entrevista si estoy trabajando?", "Sí. Puede ser virtual si trabajas."),
        (
            "¿Dónde es la entrevista?",
            "En nuestra oficina de San Isidro. Si trabajas lejos, puede ser virtual.",
        ),
        (
            "¿Cuándo es la entrevista?",
            "Te avisamos por aquí. Si trabajas, podemos agendarla de lunes a viernes después de las 18:00.",
        ),
        ("¿Puedo dar la prueba si trabajo?", "Sí. Si trabajas, la puedes dar de 19:00 a 23:00."),
    ],
)
def test_qa_si_trabajas_con_el_asunto_de_la_pregunta_omitido_no_es_dato_de_la_vacante(pregunta, respuesta):
    assert chat.hechos_de_la_faq(faq(pregunta, respuesta)) == []


# Regresión de QA (hallazgo QA-014-26): «cuánto tengo que esperar» (sin «tiempo» ni «hasta») pregunta cuánto
# tarda el proceso, como «cuánto tiempo tengo que esperar»: con la FAQ de cuánto tarda que eligió la IA, esa
# parte es otra duda que la FAQ responde (punto 10, AC-07).
@pytest.mark.parametrize(
    "texto",
    [
        "¿cuál es el horario y cuánto tengo que esperar?",
        "¿cuál es el horario y cuánto hay que esperar?",
        "¿cuál es el horario y cuántos días tengo que esperar?",
    ],
)
def test_qa_cuanto_tengo_que_esperar_es_otra_duda_que_responde_la_faq(texto):
    assert chat.responde_otra_duda(texto, FAQ_TARDA_CHAT) is True


# Regresión de QA (hallazgo QA-014-27): la tarea nombrada con una relativa de la empresa («la prueba que me
# enviaron / mandaron») sigue siendo el plazo de la prueba, que da EX (punto 37, AC-41): la relativa no es
# un aviso ni una respuesta que espera la persona.
@pytest.mark.parametrize(
    "texto",
    [
        "¿hasta cuándo puedo dar la prueba que me enviaron?",
        "¿hasta qué hora puedo dar la prueba que me mandaron?",
        "¿hasta cuándo es la evaluación que me enviaron?",
    ],
)
def test_qa_el_plazo_de_la_prueba_que_me_enviaron_es_plazo(texto):
    assert chat.hechos_del_texto(texto) == (["plazos"], set())


# Vecinos de QA-014-26: «cuánto (debo / me toca) esperar» y «cuánto falta para que me respondan» también
# preguntan cuánto tarda el proceso; con «cuánto tengo que pagar», la FAQ del proceso elegida también va
# aparte.
@pytest.mark.parametrize(
    ("texto", "responde"),
    [
        ("¿cuál es el horario y cuánto debo esperar?", True),
        ("¿cuál es el horario y cuánto me toca esperar?", True),
        ("¿cuál es el horario y cuánto falta para que me respondan?", True),
        ("¿cuál es el horario y cuánto tengo que pagar?", True),
    ],
)
def test_vecinos_de_cuanto_tengo_que_esperar(texto, responde):
    assert chat.responde_otra_duda(texto, FAQ_TARDA_CHAT) is responde


# Vecinos de QA-014-27: con una relativa de la empresa tras la tarea («que me mandaron / confirmaron»),
# delante o detrás de «hasta cuándo», sigue siendo el plazo; el aviso como verbo de la pregunta («hasta
# cuándo me responden de la prueba») o la espera («tengo que esperar para dar la prueba») no lo son.
@pytest.mark.parametrize(
    ("texto", "hechos"),
    [
        ("¿hasta cuándo puedo responder el cuestionario que me mandaron?", (["plazos"], set())),
        ("¿hasta cuándo es la prueba que me confirmaron?", (["plazos"], set())),
        ("¿hasta qué día puedo dar el examen que me enviaron por correo?", (["plazos"], set())),
        ("¿la prueba que me enviaron hasta cuándo es?", (["plazos"], set())),
        ("¿hasta cuándo me responden de la prueba que di?", ([], set())),
        ("¿hasta cuándo tengo que esperar para dar la prueba?", ([], set())),
    ],
)
def test_vecinos_de_la_prueba_que_me_enviaron(texto, hechos):
    assert chat.hechos_del_texto(texto) == hechos


# Puerta de la IA (QA-014-27, decisión del usuario): un tema que marca la IA, también el plazo, solo se
# descarta si la cláusula que podría pedirlo nombra expresamente otro asunto (la entrevista, la convocatoria,
# cuánto tarda el proceso…). Ni un aviso de la empresa ni la forma de nombrar el plazo lo descartan.
@pytest.mark.parametrize(
    ("texto", "quedan"),
    [
        ("¿hasta cuándo salen los resultados de la prueba?", ["plazos"]),
        ("¿hasta cuándo puedo dar la prueba que me enviaron?", ["plazos"]),
        ("¿hasta cuándo es la prueba que me confirmaron?", ["plazos"]),
        ("¿hasta qué fecha puedo dar la prueba y cuánto tarda el proceso?", ["plazos"]),
        ("¿para cuándo tengo que entregar la prueba y cuánto tarda el proceso?", ["plazos"]),
        ("¿hasta cuándo puedo dar la prueba que me enviaron y cuánto tarda el proceso?", ["plazos"]),
        ("¿me conviene?", ["plazos"]),
        # Otro asunto en la única cláusula que podría pedirlo: cuánto tarda el proceso (AC-07), la
        # convocatoria o la entrevista.
        ("en cuánto tiempo me responden", []),
        ("¿cuánto tarda el proceso?", []),
        ("¿hasta cuándo me responden?", []),
        ("¿cuál es el horario y hasta cuándo me responden?", []),
        ("¿hasta cuándo puedo postular?", []),
        ("¿la entrevista hasta cuándo es?", []),
    ],
)
def test_la_puerta_de_la_ia_solo_descarta_el_plazo_de_otro_asunto(texto, quedan):
    assert chat.temas_de_la_ia(texto, ["plazos"]) == quedan


# Regresión de QA (hallazgo QA-014-25, segunda corrección parcial): con «si trabajas» (el trabajo actual de la
# persona), una FAQ de la entrevista que cumple la norma nombra la hora de la entrevista como complemento
# («coordinamos un horario después de las 18:00», «te damos otra hora») o el horario actual de la persona
# («dinos tu horario y la programamos fuera de él»): no afirma ningún dato de la vacante, como la misma
# respuesta sin la subordinada (punto 12, AC-07; punto 33, AC-33).
@pytest.mark.parametrize(
    ("pregunta", "respuesta"),
    [
        (
            "¿Puedo dar la entrevista si estoy trabajando?",
            "Sí. Si trabajas, coordinamos un horario después de las 18:00.",
        ),
        (
            "¿Puedo dar la entrevista si estoy trabajando?",
            "Sí. Si trabajas, dinos tu horario y la programamos fuera de él.",
        ),
        (
            "¿Puedo dar la entrevista si estoy trabajando?",
            "Sí. Si trabajas, te damos otra hora: de 19:00 a 21:00.",
        ),
    ],
)
def test_qa_si_trabajas_con_la_hora_de_la_entrevista_o_el_horario_actual_no_es_dato_de_la_vacante(
    pregunta, respuesta
):
    assert chat.hechos_de_la_faq(faq(pregunta, respuesta)) == []


# Regresión de QA (hallazgo QA-014-26, corrección parcial): «cuánto más tengo que esperar» y «en cuántos días
# sale el resultado» preguntan cuánto tarda el proceso, como «cuánto tengo que esperar»: con la FAQ de cuánto
# tarda que eligió la IA, esa parte es otra duda que la FAQ responde (punto 10, AC-07).
@pytest.mark.parametrize(
    "texto",
    [
        "¿cuál es el horario y cuánto más tengo que esperar?",
        "¿cuál es el horario y cuánto más debo esperar?",
        "¿cuál es el horario y en cuántos días sale el resultado?",
    ],
)
def test_qa_cuanto_mas_tengo_que_esperar_es_otra_duda_que_responde_la_faq(texto):
    assert chat.responde_otra_duda(texto, FAQ_TARDA_CHAT) is True


# Regresión de QA (hallazgo QA-014-28): el posesivo de la persona con su dato y su verbo es un marcador
# explícito de una FAQ de vacante también cuando el dato lleva «laboral» o es «el centro de labores» («Tu
# horario laboral será…», «Tu jornada laboral es…», «Tu centro de labores será…»), como «tu horario de
# trabajo será…» (punto 33, AC-33).
@pytest.mark.parametrize(
    ("pregunta", "respuesta", "datos"),
    [
        ("¿Hay capacitación?", "Sí. Tu horario laboral será de 8:00 a 17:00.", ["horario"]),
        ("¿Hay capacitación?", "Sí. Tu jornada laboral es de lunes a viernes.", ["horario"]),
        ("¿Hay inducción?", "Sí. Tu centro de labores será en San Isidro.", ["ubicacion"]),
    ],
)
def test_qa_el_posesivo_con_laboral_es_un_marcador_de_la_faq_de_vacante(pregunta, respuesta, datos):
    assert chat.hechos_de_la_faq(faq(pregunta, respuesta)) == datos


# Regresión de QA (hallazgo QA-014-29): una FAQ del proceso que cumple la norma y remite a la ficha de cada
# vacante sin dar ningún valor («Cada vacante tiene sus propios requisitos; revísalos en el portal.») no
# afirma un dato de la vacante: es del proceso y se entrega tal cual (punto 12, AC-07; punto 33, AC-33).
@pytest.mark.parametrize(
    ("pregunta", "respuesta"),
    [
        (
            "¿Necesito experiencia para postular?",
            "Cada vacante tiene sus propios requisitos; revísalos en el portal.",
        ),
        ("¿Necesito experiencia para postular?", "No siempre: cada vacante tiene sus requisitos."),
        ("¿Cuál es el proceso?", "Cada puesto tiene su propio horario y sueldo; los ves en el portal."),
    ],
)
def test_qa_la_faq_que_remite_a_la_ficha_de_cada_vacante_es_del_proceso(pregunta, respuesta):
    assert chat.hechos_de_la_faq(faq(pregunta, respuesta)) == []


# Regresión de QA (hallazgo QA-014-30, puerta de la IA): el tema que marca la IA solo se descarta si todas
# las cláusulas que podrían pedirlo nombran otro asunto. «¿Cuánto tiempo tengo para hacer la prueba?» pide
# el plazo de la prueba, no cuánto tarda el proceso; «¿Y el puesto?» pide el dato de la vacante aunque la
# frase anterior lo nombrara para la capacitación (punto 37, AC-41; punto 10, AC-36).
@pytest.mark.parametrize(
    ("texto", "temas"),
    [
        ("¿cuánto tiempo tengo para hacer la prueba?", ["plazos"]),
        ("¿cuánto tiempo tengo para dar la prueba y cuánto tarda el proceso?", ["plazos"]),
        ("¿la capacitación es presencial? ¿y el puesto?", ["modalidad"]),
    ],
)
def test_qa_la_puerta_de_la_ia_no_descarta_el_tema_sin_otro_asunto(texto, temas):
    assert chat.temas_de_la_ia(texto, temas) == temas


# Vecinos de QA-014-28/29: «laboral» o «de trabajo» tras el dato también lo liga al trabajo sin el
# posesivo; tras un marcador cuenta el dato con su valor (requisitos enumerados, beneficios de ley), no solo
# nombrado.
@pytest.mark.parametrize(
    ("respuesta", "datos"),
    [
        ("Sí. El horario laboral será de 8:00 a 17:00.", ["horario"]),
        ("Sí. Tu modalidad de trabajo será remota.", ["modalidad"]),
        ("Los requisitos del puesto son secundaria completa y Excel.", ["requisitos"]),
        ("Todos los puestos tienen beneficios de ley.", ["beneficios"]),
        ("Todas las vacantes tienen requisitos; revísalos en el portal.", []),
        ("Cada puesto tiene requisitos distintos.", []),
    ],
)
def test_vecinos_del_marcador_con_su_valor(respuesta, datos):
    assert chat.hechos_de_la_faq(faq("¿Hay capacitación?", respuesta)) == datos


# Vecinos de QA-014-30: el tiempo de la persona es el plazo; la espera o el aviso, cuánto tarda; «¿y la
# prueba?» no deja la modalidad en la vacante (la prueba también es otro asunto para ella).
@pytest.mark.parametrize(
    ("texto", "temas", "quedan"),
    [
        ("¿cuánto tiempo tengo?", ["plazos"], ["plazos"]),
        ("¿cuánto tiempo tengo que esperar para dar la prueba?", ["plazos"], []),
        ("¿en cuánto tiempo me responden de la prueba?", ["plazos"], []),
        ("¿la entrevista es presencial? ¿y la prueba?", ["modalidad"], []),
        ("¿la entrevista es presencial? ¿y cuándo es?", ["modalidad"], []),
        ("¿la entrevista hasta cuándo es? ¿y la prueba?", ["plazos"], ["plazos"]),
    ],
)
def test_vecinos_de_la_puerta_sin_otro_asunto(texto, temas, quedan):
    assert chat.temas_de_la_ia(texto, temas) == quedan


# Regresión de QA (hallazgo QA-014-32): tras el posesivo de la persona o el dato del trabajo con su verbo («tu
# contrato será…», «tu sueldo será…», «el horario de trabajo será…») solo cuenta un valor concreto, como tras
# los demás marcadores (QA-014-29). Una FAQ del proceso que cumple la norma y no da ningún valor de la vacante
# («Tu contrato será enviado a tu correo para que lo firmes en línea.») es del proceso y se entrega tal cual
# (punto 12, AC-07; punto 33, AC-33).
@pytest.mark.parametrize(
    ("pregunta", "respuesta"),
    [
        ("¿Cómo firmo el contrato?", "Tu contrato será enviado a tu correo para que lo firmes en línea."),
        ("¿Necesito una cuenta bancaria?", "Sí. Tu sueldo será depositado en esa cuenta."),
        ("¿Qué pasa después de la entrevista?", "Si te eligen, tu horario será coordinado en la inducción."),
        (
            "¿Qué pasa si paso la entrevista?",
            "Te llamamos. Tu sede será confirmada por el equipo antes de tu ingreso.",
        ),
        (
            "¿Qué pasa después de la entrevista?",
            "Si te eligen, el horario de trabajo será coordinado contigo en la inducción.",
        ),
    ],
)
def test_qa_el_dato_sin_valor_tras_el_posesivo_no_hace_de_vacante_la_faq(pregunta, respuesta):
    assert chat.hechos_de_la_faq(faq(pregunta, respuesta)) == []


# Vecinos de QA-014-32: tras el posesivo cuenta el valor concreto (importe, tipo de contrato, horario partido,
# modalidad, un rango de días aunque vaya tras un participio), no el dato nombrado con «será + participio» ni
# con un predicado sin valor («está sujeto a cambios»).
@pytest.mark.parametrize(
    ("respuesta", "datos"),
    [
        ("Tu sueldo será S/ 1 500 al mes.", ["remuneracion"]),
        ("Tu contrato será indefinido.", ["tipoContrato"]),
        ("Tu contrato será a plazo fijo.", ["tipoContrato"]),
        ("Tu horario será partido.", ["horario"]),
        ("Tu modalidad será híbrida.", ["modalidad"]),
        ("Tu horario será asignado de lunes a viernes.", ["horario"]),
        ("Tu sueldo será depositado: S/ 1 500 al mes.", ["remuneracion"]),
        ("Tu sueldo será pagado quincenalmente.", []),
        ("Tu contrato será luego enviado a tu correo.", []),
        ("Tus funciones serán explicadas en la inducción.", []),
        ("El horario laboral será informado por tu supervisor.", []),
        ("Tu horario está sujeto a cambios.", []),
    ],
)
def test_vecinos_del_posesivo_con_y_sin_valor(respuesta, datos):
    assert chat.hechos_de_la_faq(faq("¿Hay capacitación?", respuesta)) == datos


# Vecinos de QA-014-32 en los beneficios: «tus / los beneficios incluyen o son…» con un beneficio concreto son
# de vacante; explicarlos después o no dar ninguno («son muchos») es del proceso.
@pytest.mark.parametrize(
    ("respuesta", "datos"),
    [
        ("Tus beneficios incluyen seguro médico.", ["beneficios"]),
        ("Tus beneficios son EsSalud y bono por desempeño.", ["beneficios"]),
        ("Los beneficios incluyen movilidad, alimentación y vacaciones.", ["beneficios"]),
        ("Tus beneficios son los de ley.", ["beneficios"]),
        ("Tus beneficios se explican en la inducción.", []),
        ("Los beneficios son muchos; revísalos en el portal.", []),
        ("Los requisitos son secundaria completa y movilidad propia.", []),
    ],
)
def test_vecinos_de_los_beneficios_con_y_sin_valor(respuesta, datos):
    assert chat.hechos_de_la_faq(faq("¿Hay capacitación?", respuesta)) == datos


# Regresión de QA (hallazgo QA-014-33): corrección parcial de QA-014-32. Tras el posesivo, el dato con «es /
# será» y un predicado que no da ningún valor de la vacante sigue siendo del proceso aunque el predicado no
# sea un participio: «Tu contrato es digital…» (cómo se firma, no el tipo de contrato), «tu pago es por
# depósito en cuenta» (cómo se paga, no el sueldo), «Tu sede será la más cercana a tu domicilio» (cómo se
# asigna, no un lugar). La FAQ que cumple la norma se entrega tal cual (punto 12, AC-07; punto 33, AC-33).
@pytest.mark.parametrize(
    ("pregunta", "respuesta"),
    [
        ("¿Cómo firmo el contrato?", "Tu contrato es digital: te llega un enlace a tu correo para firmarlo."),
        ("¿Necesito una cuenta bancaria?", "Sí, tu pago es por depósito en cuenta."),
        ("¿Necesito una cuenta bancaria?", "Sí, tu pago será mediante transferencia a esa cuenta."),
        (
            "¿Puedo elegir dónde trabajar?",
            "Tu sede será la más cercana a tu domicilio, según disponibilidad.",
        ),
    ],
)
def test_qa_el_predicado_sin_valor_tras_el_posesivo_no_hace_de_vacante_la_faq(pregunta, respuesta):
    assert chat.hechos_de_la_faq(faq(pregunta, respuesta)) == []


# Regresión de QA (hallazgo QA-014-34): «tus beneficios incluyen / son…» con un beneficio concreto es de
# vacante (regla (i)), también el seguro sin calificativo (de la lista declarada: seguro, EsSalud, bono…) y la
# asignación familiar, un beneficio de ley como la CTS o las gratificaciones (punto 33, AC-33).
@pytest.mark.parametrize(
    "respuesta",
    [
        "Sí. Tus beneficios incluyen seguro.",
        "Tus beneficios son seguro y capacitación.",
        "Sí. Tus beneficios incluyen asignación familiar.",
    ],
)
def test_qa_el_beneficio_concreto_tras_el_marcador_hace_de_vacante_la_faq(respuesta):
    assert chat.hechos_de_la_faq(faq("¿Dan uniforme?", respuesta)) == ["beneficios"]


# Vecinos de QA-014-33/34, por dato: tras un marcador o el posesivo solo cuenta un valor de la lista cerrada
# de cada dato en la misma oración (FAQ de vacante); cualquier otra palabra no es un valor y la FAQ es del
# proceso (punto 12, AC-07; punto 33, AC-33). Tras el posesivo, solo los valores de su propio dato.
@pytest.mark.parametrize(
    ("respuesta", "datos"),
    [
        # Horario: horas, rangos de horas o de días, turnos y jornada.
        ("Tu horario será de 9:00 a 18:00.", ["horario"]),
        ("Tu horario será de 9 am a 6 pm.", ["horario"]),
        ("Tu horario es de lunes a viernes.", ["horario"]),
        ("Tu horario es L-V.", ["horario"]),
        ("Tu turno es de mañana.", ["horario"]),
        ("Tu horario será rotativo.", ["horario"]),
        ("Tu jornada será de tiempo completo.", ["horario"]),
        ("Tu jornada es part time.", ["horario"]),
        ("Tu horario será de 22 horas semanales.", ["horario"]),
        ("Tu horario es amplio.", []),
        ("Tu horario será coordinado mañana con tu supervisor.", []),
        # Sueldo: importes, el pago con su periodo, el sueldo mínimo, las comisiones con su número.
        ("Tu sueldo será S/ 1 200.", ["remuneracion"]),
        ("Tu sueldo será 1 500 soles al mes.", ["remuneracion"]),
        ("Tu sueldo será el mínimo.", ["remuneracion"]),
        ("Tu sueldo incluye comisiones del 5 %.", ["remuneracion"]),
        ("Tu sueldo es por depósito en cuenta.", []),
        ("Tu pago será puntual.", []),
        # Tipo de contrato.
        ("Tu contrato es a plazo determinado.", ["tipoContrato"]),
        ("Tu contrato será temporal.", ["tipoContrato"]),
        ("Tu contrato es por obra.", ["tipoContrato"]),
        ("Tu contrato es CAS.", ["tipoContrato"]),
        ("Tu contrato será por locación de servicios.", ["tipoContrato"]),
        ("Tu contrato será por recibo por honorarios.", ["tipoContrato"]),
        ("Tu contrato es en planilla.", ["tipoContrato"]),
        ("Tu contrato será de prácticas.", ["tipoContrato"]),
        ("Tu contrato será por 3 meses.", ["tipoContrato"]),
        ("Tu contrato es digital.", []),
        ("Tu contrato es virtual y lo firmas en línea.", []),
        ("Tu contrato será personal.", []),
        # Modalidad.
        ("Tu modalidad será presencial.", ["modalidad"]),
        ("Tu modalidad será remota.", ["modalidad"]),
        ("Tu modalidad será virtual.", ["modalidad"]),
        ("Tu modalidad será híbrida.", ["modalidad"]),
        ("Tu modalidad será teletrabajo.", ["modalidad"]),
        ("Tu modalidad será desde casa.", ["modalidad"]),
        ("Tu modalidad será comunicada por correo.", []),
        # Lugar: un nombre propio tras «en» o «la de».
        ("Tu sede será en San Isidro.", ["ubicacion"]),
        ("Tu sede será la de Miraflores.", ["ubicacion"]),
        ("Tu sede será asignada en Miraflores.", ["ubicacion"]),
        ("Tu sede será la más cercana a tu domicilio.", []),
        ("Tu sede será en la oficina más cercana.", []),
        ("Tu sede será confirmada por WhatsApp.", []),
        # Beneficios.
        ("Tus beneficios incluyen seguro.", ["beneficios"]),
        ("Tus beneficios incluyen EsSalud.", ["beneficios"]),
        ("Tus beneficios incluyen EPS.", ["beneficios"]),
        ("Tus beneficios incluyen bonos.", ["beneficios"]),
        ("Tus beneficios incluyen movilidad.", ["beneficios"]),
        ("Tus beneficios incluyen alimentación.", ["beneficios"]),
        ("Tus beneficios incluyen comida.", ["beneficios"]),
        ("Tus beneficios incluyen uniforme y almuerzo.", ["beneficios"]),
        ("Tus beneficios incluyen vacaciones.", ["beneficios"]),
        ("Tus beneficios incluyen gratificaciones.", ["beneficios"]),
        ("Tus beneficios incluyen CTS.", ["beneficios"]),
        ("Tus beneficios incluyen asignación familiar.", ["beneficios"]),
        ("Tus beneficios incluyen utilidades.", ["beneficios"]),
        ("Tus beneficios son los de ley.", ["beneficios"]),
        ("Tus beneficios incluyen descuentos corporativos.", []),
        ("Tus beneficios son atractivos.", []),
        ("Tus beneficios serán explicados en el almuerzo de bienvenida.", []),
        # Requisitos: una enumeración concreta tras «son» o «como».
        ("Los requisitos del puesto son secundaria completa y DNI.", ["requisitos"]),
        ("Tus requisitos son experiencia en ventas.", ["requisitos"]),
        ("Los requisitos del puesto son: ser mayor de edad.", ["requisitos"]),
        ("Los requisitos del puesto son distintos en cada vacante.", []),
        ("Tus requisitos serán revisados por el equipo.", []),
        # Funciones: tareas en infinitivo.
        ("Tus funciones serán atender llamadas y registrar pedidos.", ["responsabilidades"]),
        ("Tus funciones serán por definir.", []),
    ],
)
def test_vecinos_de_la_lista_cerrada_de_valores_por_dato(respuesta, datos):
    assert chat.hechos_de_la_faq(faq("¿Hay capacitación?", respuesta)) == datos


# Regresión de QA (hallazgo QA-014-35, la parte con marcador; decisión del usuario): el marcador explícito y
# un valor de la lista cerrada de su dato en la misma oración hacen de vacante la FAQ aunque haya palabras en
# medio (un adverbio, «solo», «siempre», «100 %»), con el posesivo, el dato con su verbo o trabajar conjugado
# (punto 33, AC-33). Tras un participio el valor ambiguo sigue sin contar, y la duración del contrato va con
# su preposición («llega en 2 días» no es un tipo de contrato).
@pytest.mark.parametrize(
    ("respuesta", "datos"),
    [
        ("No, tu horario será siempre rotativo.", ["horario"]),
        ("Tu turno será generalmente de noche.", ["horario"]),
        ("Tu horario será normalmente flexible.", ["horario"]),
        ("Tu sueldo será también el mínimo.", ["remuneracion"]),
        ("Tu contrato será inicialmente por 3 meses y luego se evalúa.", ["tipoContrato"]),
        ("Sí, y tus beneficios incluyen también seguro.", ["beneficios"]),
        ("Tus beneficios incluyen además almuerzo.", ["beneficios"]),
        ("El horario de trabajo es siempre rotativo.", ["horario"]),
        ("Tu horario laboral será solo de mañana.", ["horario"]),
        ("Trabajas siempre de lunes a viernes.", ["horario"]),
        ("Se trabaja solo los sábados.", ["horario"]),
        ("Trabajarás 100 % remoto.", ["modalidad"]),
        ("Tu horario será coordinado mañana con tu supervisor.", []),
        ("Tus beneficios serán explicados en el almuerzo de bienvenida.", []),
        ("Tu contrato es digital y llega en 2 días.", []),
        ("Trabajamos con muchas empresas en Lima.", []),
    ],
)
def test_qa_el_marcador_y_su_valor_en_la_misma_oracion_con_palabras_en_medio(respuesta, datos):
    assert chat.hechos_de_la_faq(faq("¿Qué pasa si me eligen?", respuesta)) == datos


# Regresión de QA (hallazgo QA-014-36; decisión del usuario): pedir un dato en la pregunta no hace de vacante
# una FAQ cuya respuesta no da ningún valor de la lista cerrada de un dato (remite al portal, a cada vacante o
# a después): es del proceso. Si la respuesta da un valor de la lista del dato pedido, sí es de vacante
# (punto 12, AC-07; punto 33, AC-33).
@pytest.mark.parametrize(
    ("pregunta", "respuesta", "datos"),
    [
        ("¿Dónde veo el horario?", "El horario de cada vacante está en el portal, en «Mis procesos».", []),
        ("¿Cuál es el sueldo?", "Cada vacante tiene su propio sueldo; míralo en el portal.", []),
        ("¿Qué beneficios hay?", "Los beneficios dependen de cada vacante; revísalos en el portal.", []),
        ("¿Cómo son los puestos?", "Cada puesto tiene su propio horario y sueldo.", []),
        ("¿Qué tipo de contrato tendré?", "Te lo explicamos cuando te elijan.", []),
        ("¿Dónde queda la oficina?", "Te enviamos la dirección por correo antes de tu ingreso.", []),
        ("¿Qué requisitos piden?", "Los requisitos están en la ficha de tu vacante.", []),
        ("¿Cuáles son las funciones?", "Tu supervisor te las explica en la inducción.", []),
        ("¿Qué requisitos piden?", "Secundaria completa y DNI.", ["requisitos"]),
        ("¿Qué beneficios hay?", "Seguro y almuerzo.", ["beneficios"]),
        ("¿Dónde queda la oficina?", "En nuestra sede de Miraflores.", ["ubicacion"]),
        ("¿Cuál es el horario?", "De lunes a viernes, de 9:00 a 18:00.", ["horario"]),
    ],
)
def test_qa_la_pregunta_por_el_dato_sin_valor_de_la_lista_es_del_proceso(pregunta, respuesta, datos):
    assert chat.hechos_de_la_faq(faq(pregunta, respuesta)) == datos


# Regresión de QA (hallazgo QA-014-37): una subordinada hipotética («Si trabajas de noche…»), temporal
# («cuando trabajas en otra empresa…») o una completiva de otro asunto («Te confirmamos que pasaste por aquí»)
# no afirma un dato de la vacante: la FAQ es del proceso (punto 33, AC-33).
# Limitación conocida de AC-33 (decisión del usuario, ciclo 19; hallazgos QA-014-35, QA-014-37 y QA-014-38):
# la FAQ solo se lee como de vacante en las formas probadas arriba, y eso tiene dos efectos.
# (a) Una FAQ con un dato de la vacante escrito en otra forma se entrega aunque contradiga a EX; solo ocurre
# si se rompe la norma del equipo de no poner datos de vacante en las FAQ de postulantes. Palabras entre el
# dato y su verbo («Tu horario siempre será rotativo.», «Tu horario también es rotativo.», «Tu turno
# normalmente es de noche.», «Tus beneficios también incluyen seguro.», «Tu contrato inicialmente será por 3
# meses.», «Tu sueldo también será el mínimo.»); el posesivo sin verbo («Tu horario: de 8:00 a 17:00.», «Tus
# beneficios: seguro y almuerzo.», «Tu horario, de lunes a sábado.»); un turno sin la palabra «turno» («Se
# trabaja de noche.», «Trabajas siempre de noche.», «Trabajas de mañana.»); una completiva («Te confirmamos
# que tu horario será de 8:00 a 17:00.», «Recuerda que trabajas de lunes a sábado.», «Ten en cuenta que el
# puesto es de medio tiempo.», «Debes saber que tu sueldo será el mínimo.», «Te contamos que se trabaja los
# sábados.») o una causal («Sí, porque tu horario será de 8:00 a 13:00.», «Sí, ya que trabajas de 8:00 a
# 13:00.», «Sí, dado que trabajas de 8:00 a 13:00.», «Claro, porque se trabaja solo los sábados.», «Sí,
# porque el puesto es de medio tiempo.»).
# (b) Una FAQ que cumple la norma se bloquea si usa una palabra de la lista con otro sentido («Lo verás en el
# portal desde mañana.», «Te lo confirmamos más tarde por correo.», «Te lo confirmamos mañana por correo.»,
# «Te lo confirmamos en un plazo de 2 días hábiles.», «Lo verás a 3 días de tu ingreso, en tu correo.»,
# «Depende de la vacante; de seguro los verás en el portal.», «Los beneficios dependen de cada vacante. Seguro
# los ves en el portal.»). No hace daño: la persona recibe el dato de EX y la contradicción queda registrada.
@pytest.mark.parametrize(
    ("pregunta", "respuesta", "datos"),
    [
        ("¿Puedo postular si trabajo?", "Sí. Si trabajas de noche, puedes dar la prueba de día.", []),
        ("¿Puedo postular si trabajo?", "Sí: cuando trabajas en otra empresa igual puedes postular.", []),
        ("¿Cómo me avisan?", "Te confirmamos que pasaste por aquí.", []),
    ],
)
def test_qa_la_subordinada_hipotetica_o_de_otro_asunto_es_del_proceso(pregunta, respuesta, datos):
    assert chat.hechos_de_la_faq(faq(pregunta, respuesta)) == datos


def test_mi_proceso_no_repite_la_situacion_cuando_que_te_toca_ya_la_dice():
    # Caso real (08/12/2026): EX mandaba la misma frase como situación y como instrucciones.
    frase = "Tus respuestas se guardan solas. Puedes salir y volver donde lo dejaste."
    base = ctx("fx-mismo-titulo-1", ref="pw_1")
    c = base.model_copy(
        update={
            "situacion": base.situacion.model_copy(update={"texto": frase}),
            "accion": base.accion.model_copy(update={"instrucciones": frase}),
        }
    )
    r = listado(resumen_json("pw_1", "Asistente Contable")).postulaciones[0]
    linea = chat.linea_resumen(r, c, AHORA, None)
    assert linea.count(frase) == 1
    assert f"*Qué te toca:* {frase}" in linea


def test_mi_proceso_mantiene_la_situacion_cuando_que_te_toca_dice_otra_cosa():
    base = ctx("fx-mismo-titulo-1", ref="pw_1")
    r = listado(resumen_json("pw_1", "Asistente Contable")).postulaciones[0]
    linea = chat.linea_resumen(r, base, AHORA, None)
    assert base.situacion.texto in linea


def test_en_que_etapa_voy_no_repite_la_situacion_cuando_que_te_toca_ya_la_dice():
    frase = "Tus respuestas se guardan solas. Puedes salir y volver donde lo dejaste."
    base = ctx("fx-mismo-titulo-1", ref="pw_1")
    c = base.model_copy(
        update={
            "situacion": base.situacion.model_copy(update={"texto": frase}),
            "accion": base.accion.model_copy(update={"instrucciones": frase}),
        }
    )
    pieza = chat.componer(c, ["etapa"], AHORA)
    assert pieza.cuerpo.count(frase) == 1
