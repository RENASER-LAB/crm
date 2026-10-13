from uuid import uuid4

from renaser_conversacion.dominio import captacion, menu

ENLACE = "https://chat.whatsapp.com/AbCdEfGhIjKlMnOp"
EVENTO = {
    "id": uuid4(),
    "contenido": {
        "type": "EVENTO",
        "respuesta": "Taller ficticio. Lugar: Hotel Ficticio, Arequipa. Fechas: 2026-10-16 de 09:00 a 13:00.",
        "facts": {
            "evento_id": str(uuid4()),
            "nombre": "Taller ficticio",
            "inscripcion_whatsapp": True,
            "consentimiento": {"texto": "Acepto que RENASER me escriba.", "version": "v1"},
        },
    },
}


def _msg(direccion, texto, contenido=None, tipo="text"):
    return {"direccion": direccion, "texto": texto, "tipo": tipo, "contenido": contenido or {}}


def _boton(id_boton):
    return _msg("ENTRANTE", "", {"interactive": {"button_reply": {"id": id_boton}}}, tipo="interactive")


def _conversar(*entradas, publicaciones=(), con_inscripcion=True):
    """Como turnos.py: captación primero y luego el menú. Devuelve cada propuesta y cada turno."""
    historial, propuestas, turnos = [], [], []
    for entrada in entradas:
        nueva = entrada if isinstance(entrada, dict) else _msg("ENTRANTE", entrada)
        turno = {"historial": [*historial, nueva], "entradas": [nueva], "publicaciones": list(publicaciones)}
        propuesta = captacion.atender(turno, ENLACE) or menu.atender(turno, con_inscripcion)
        propuestas.append(propuesta)
        turnos.append(turno)
        historial += [nueva]
        if propuesta:
            historial += [_msg("SALIENTE", propuesta.respuesta)]
    return propuestas, turnos


def test_un_hola_recibe_la_bienvenida_con_tres_botones_y_no_pasa_al_equipo():
    (bienvenida,), _ = _conversar("Hola")
    assert bienvenida.respuesta.startswith("¡Hola! 👋") and not bienvenida.derivar
    assert [b.id for b in bienvenida.contenido.buttons] == ["menu:eventos", "menu:inscribir", "menu:persona"]
    assert all(len(b.title.encode("utf-16-le")) // 2 <= 20 for b in bienvenida.contenido.buttons)


def test_saludos_e_informacion_generica_si_y_preguntas_concretas_no():
    for texto in (
        "hola",
        "Buenas tardes!",
        "buenos días 👋",
        "hola, ¿qué tal?",
        "Quiero información",
        "menú",
    ):
        assert menu.es_saludo(texto), texto
    for texto in ("Hola, ¿cuánto cuesta?", "hola soy Ana", "¿dónde es el evento?", "Ana Torres", ""):
        assert not menu.es_saludo(texto), texto


def test_sin_eventos_sigue_con_la_captacion_hasta_el_grupo():
    (_, eventos, ciudad, grupo), _ = _conversar("Hola", "1", "Ana Torres", "Arequipa")
    assert eventos.respuesta.endswith(captacion.PIDE_NOMBRE) and not eventos.derivar
    assert [(d.campo, d.valor) for d in ciudad.datos] == [("nombre", "Ana Torres")]
    assert ENLACE in grupo.respuesta and [(d.campo, d.valor) for d in grupo.datos] == [("ciudad", "Arequipa")]


def test_con_eventos_los_lista_desde_el_crm_y_vuelve_a_ofrecer_el_menu():
    (_, eventos), _ = _conversar("Buenas", _boton("menu:eventos"), publicaciones=[EVENTO])
    assert "Taller ficticio" in eventos.respuesta and menu.MARCA in eventos.respuesta
    assert eventos.fuentes == [str(EVENTO["id"])] and len(eventos.contenido.buttons) == 3


def test_inscribirme_con_inscripcion_abierta_pasa_a_operaciones():
    (_, propuesta), turnos = _conversar("Hola", "2", publicaciones=[EVENTO])
    assert propuesta is None and turnos[-1]["intencion"] == "inscribir"


def test_inscribirme_sin_inscripcion_abierta_toma_los_datos():
    (_, sin_inscripcion, ciudad), _ = _conversar("Hola", _boton("menu:inscribir"), "Ana Torres")
    assert sin_inscripcion.respuesta.endswith(captacion.PIDE_NOMBRE)
    assert ciudad.respuesta.startswith("¡Gracias, Ana!")
    # Sin cliente CRM no hay inscripción posible aunque haya eventos: también toma los datos.
    (_, sin_crm), _ = _conversar("Hola", "2", publicaciones=[EVENTO], con_inscripcion=False)
    assert sin_crm.motivo == "menu_sin_inscripcion"


def test_una_persona_pasa_al_equipo():
    for eleccion in ("3", _boton("menu:persona"), "quiero hablar con una persona"):
        (_, persona), _ = _conversar("Hola", eleccion)
        assert persona.derivar and persona.motivo == "menu_pide_persona"


def test_fuera_del_menu_un_numero_o_una_pregunta_siguen_su_camino():
    (sin_menu,), _ = _conversar("1")
    assert sin_menu is None
    (_, pregunta), _ = _conversar("Hola", "¿Cuánto cuesta el taller?")
    assert pregunta is None


def test_tras_la_captacion_un_hola_vuelve_a_dar_la_bienvenida():
    propuestas, _ = _conversar("vengo de Instagram", "Ana Torres", "Arequipa", "hola")
    assert propuestas[-1].motivo == "menu_bienvenida"
