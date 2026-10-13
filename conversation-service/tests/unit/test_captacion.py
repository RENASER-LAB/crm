from renaser_conversacion.dominio import captacion

ENLACE = "https://chat.whatsapp.com/AbCdEfGhIjKlMnOp"


def _msg(direccion, texto, tipo="text"):
    return {"direccion": direccion, "texto": texto, "tipo": tipo, "contenido": {}}


def _turno(historial, entrada):
    nueva = _msg("ENTRANTE", entrada)
    return {"historial": [*historial, nueva], "entradas": [nueva]}


def _conversar(*textos, enlace=ENLACE):
    """Hace la conversación entera y devuelve cada propuesta del bot."""
    historial, propuestas = [], []
    for texto in textos:
        propuesta = captacion.atender(_turno(historial, texto), enlace)
        propuestas.append(propuesta)
        historial += [_msg("ENTRANTE", texto)]
        if propuesta:
            historial += [_msg("SALIENTE", propuesta.respuesta)]
    return propuestas


def test_recorrido_completo_desde_instagram():
    saludo, ciudad, grupo = _conversar(
        "Hola, soy Natalia y vengo de Instagram", "Natalia Pérez Quispe", "Soy de Arequipa"
    )
    assert "desde Instagram" in saludo.respuesta and "nombre completo" in saludo.respuesta
    assert [(d.campo, d.valor) for d in saludo.datos] == [("interes", "Instagram")]
    assert ciudad.respuesta.startswith("¡Gracias, Natalia!")
    assert [(d.campo, d.valor) for d in ciudad.datos] == [("nombre", "Natalia Pérez Quispe")]
    assert grupo.respuesta.startswith("¡Listo, Natalia!") and ENLACE in grupo.respuesta
    assert [(d.campo, d.valor) for d in grupo.datos] == [("ciudad", "Arequipa")]
    assert not any(p.derivar for p in (saludo, ciudad, grupo))


def test_cada_red_se_nombra_bien():
    for texto, red in [
        ("hola vengo de tiktok", "TikTok"),
        ("Hola vengo de Tik Tok", "TikTok"),
        ("hola, los vi en facebook", "Facebook"),
        ("hola vengo de fb", "Facebook"),
        ("Hola! vengo de insta", "Instagram"),
    ]:
        assert f"desde {red}" in captacion.atender(_turno([], texto), ENLACE).respuesta


def test_sin_red_no_es_de_este_recorrido():
    assert captacion.atender(_turno([], "hola, ¿cuál es el horario?"), ENLACE) is None
    assert captacion.atender(_turno([], "quiero instalar la app"), ENLACE) is None


def test_un_solo_nombre_se_repregunta_una_vez_y_luego_se_acepta():
    _, repregunta, ciudad = _conversar("vengo de tiktok", "Natalia", "Natalia")
    assert repregunta.respuesta == captacion.PIDE_NOMBRE_OTRA_VEZ and not repregunta.datos
    assert [(d.campo, d.valor) for d in ciudad.datos] == [("nombre", "Natalia")]


def test_me_llamo_y_ciudad_con_prefijo():
    _, ciudad, grupo = _conversar("vengo de facebook", "Me llamo Rosa Díaz", "vivo en San Juan de Lurigancho")
    assert [(d.campo, d.valor) for d in ciudad.datos] == [("nombre", "Rosa Díaz")]
    assert [(d.campo, d.valor) for d in grupo.datos] == [("ciudad", "San Juan de Lurigancho")]


def test_ciudad_rara_se_repregunta_y_luego_suelta_al_flujo_normal():
    _, _, repregunta, suelto = _conversar("vengo de instagram", "Ana Ruiz", "123", "456")
    assert repregunta.respuesta == captacion.PIDE_CIUDAD_OTRA_VEZ
    assert suelto is None


def test_sin_enlace_configurado_avisa_que_el_equipo_lo_pasa_y_sigue_con_el_bot():
    *_, final = _conversar("vengo de instagram", "Ana Ruiz", "Cusco", enlace="")
    # Sin enlace no se inventa uno, pero la conversación no queda esperando a una persona.
    assert not final.derivar and "chat.whatsapp.com" not in final.respuesta
    assert [(d.campo, d.valor) for d in final.datos] == [("ciudad", "Cusco")]


def test_si_el_equipo_escribe_en_medio_el_recorrido_se_suelta():
    historial = [
        _msg("ENTRANTE", "vengo de instagram"),
        _msg("SALIENTE", captacion.SALUDO.format(red="Instagram")),
        _msg("SALIENTE", "Hola, soy Carla del equipo"),
    ]
    assert captacion.atender(_turno(historial, "Ana Ruiz"), ENLACE) is None


def test_un_boton_no_entra_al_recorrido():
    turno = {"historial": [], "entradas": [_msg("ENTRANTE", "", tipo="interactive")]}
    assert captacion.atender(turno, ENLACE) is None


def test_un_saludo_no_es_un_nombre_ni_a_la_segunda():
    _, repregunta, suelto = _conversar("vengo de instagram", "hola", "buenas tardes")
    assert repregunta.respuesta == captacion.PIDE_NOMBRE_OTRA_VEZ
    assert suelto is None


def test_la_red_en_cualquier_mensaje_del_turno():
    entradas = [_msg("ENTRANTE", "vengo de instagram"), _msg("ENTRANTE", "hola")]
    propuesta = captacion.atender({"historial": entradas, "entradas": entradas}, ENLACE)
    assert "desde Instagram" in propuesta.respuesta
    assert propuesta.datos[0].evidencia == "vengo de instagram"


def test_quien_ya_termino_recibe_otra_vez_el_enlace_sin_repetir_preguntas():
    *_, otra_vez = _conversar("vengo de instagram", "Ana Ruiz", "Cusco", "vengo de instagram")
    assert ENLACE in otra_vez.respuesta and not otra_vez.datos
    assert "nombre completo" not in otra_vez.respuesta


def test_pregunta_a_mitad_del_registro_va_al_grupo_y_repite_el_paso():
    _, pregunta, ciudad = _conversar("vengo de instagram", "¿cuánto cuesta?", "Ana Ruiz")
    assert "grupo de WhatsApp" in pregunta.respuesta and not pregunta.datos
    assert [(d.campo, d.valor) for d in ciudad.datos] == [("nombre", "Ana Ruiz")]


def test_tras_el_enlace_preguntas_y_gracias_tienen_respuesta_lo_demas_al_equipo():
    *_, pregunta, gracias, otra = _conversar(
        "vengo de instagram",
        "Ana Ruiz",
        "Cusco",
        "cuando es el evento",
        "muchas gracias!",
        "mi tarjeta fallo",
    )
    assert ENLACE in pregunta.respuesta
    assert gracias.respuesta == captacion.DESPEDIDA
    assert otra is None


def test_frases_no_son_nombre_ni_lugar():
    _, repregunta, suelto = _conversar("vengo de instagram", "quiero pedir una pizza", "eres un bot")
    assert repregunta.respuesta == captacion.PIDE_NOMBRE_OTRA_VEZ and suelto is None
    *_, ciudad = _conversar("vengo de fb", "Ana Ruiz", "estoy en mi casa")
    assert ciudad.respuesta == captacion.PIDE_CIUDAD_OTRA_VEZ
    *_, final = _conversar("vengo de fb", "Ana Ruiz", "Buenos Aires, Argentina")
    assert [(d.campo, d.valor) for d in final.datos] == [("ciudad", "Buenos Aires, Argentina")]


def test_nombre_y_ciudad_juntos_cierran_de_una():
    _, final = _conversar("vengo de fb", "Ana Ruiz, Lima")
    assert ENLACE in final.respuesta
    assert [(d.campo, d.valor) for d in final.datos] == [("nombre", "Ana Ruiz"), ("ciudad", "Lima")]


def test_pedir_una_persona_pasa_al_equipo():
    _, persona = _conversar("vengo de instagram", "quiero hablar con una persona")
    assert persona is None


def test_variantes_de_la_red():
    for texto, red in [
        ("te vi en face", "Facebook"),
        ("vengo de instagran", "Instagram"),
        ("tictoc", "TikTok"),
    ]:
        assert f"desde {red}" in captacion.atender(_turno([], texto), ENLACE).respuesta
