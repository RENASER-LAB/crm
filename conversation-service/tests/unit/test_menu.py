from uuid import uuid4

import pytest

from renaser_conversacion.agentes.validadores import validar
from renaser_conversacion.dominio import captacion, menu
from renaser_conversacion.dominio.modelos import DatoCaptado, Propuesta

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
    """Como turnos.py sin modelo: captación y luego la interfaz del menú."""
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


def _accion(accion, texto, datos=(), publicaciones=(), historial=(), con_inscripcion=True):
    """Lo que eligió el modelo, pasado por el validador y resuelto por la acción."""
    entrada = _msg("ENTRANTE", texto)
    turno = {"historial": [*historial, entrada], "entradas": [entrada], "publicaciones": list(publicaciones)}
    propuesta = validar(Propuesta(respuesta="-", accion=accion, datos=list(datos)), turno)
    return menu.por_accion(propuesta, turno, con_inscripcion), turno


def test_un_hola_recibe_la_bienvenida_con_tres_botones_sin_modelo():
    (bienvenida,), _ = _conversar("Hola")
    assert bienvenida.respuesta.startswith("¡Hola! 👋") and not bienvenida.derivar
    assert [b.id for b in bienvenida.contenido.buttons] == ["menu:eventos", "menu:inscribir", "menu:persona"]
    assert all(len(b.title.encode("utf-16-le")) // 2 <= 20 for b in bienvenida.contenido.buttons)


def test_el_saludo_sin_modelo_es_solo_un_saludo():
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


def test_botones_y_numeros_del_menu():
    (_, sin_eventos, ciudad, grupo), _ = _conversar("Hola", "1", "Ana Torres", "Arequipa")
    assert sin_eventos.respuesta.endswith(captacion.PIDE_NOMBRE)
    assert [(d.campo, d.valor) for d in ciudad.datos] == [("nombre", "Ana Torres")]
    assert ENLACE in grupo.respuesta
    (_, eventos), _ = _conversar("Buenas", _boton("menu:eventos"), publicaciones=[EVENTO])
    assert "Taller ficticio" in eventos.respuesta and eventos.fuentes == [str(EVENTO["id"])]
    (_, inscribir), turnos = _conversar("Hola", "2", publicaciones=[EVENTO])
    assert inscribir is None and turnos[-1]["intencion"] == "inscribir"
    for eleccion in ("3", _boton("menu:persona")):
        (_, persona), _ = _conversar("Hola", eleccion)
        assert persona.derivar and persona.motivo == "menu_pide_persona"
    # Un número fuera del menú no es una opción.
    (suelto,), _ = _conversar("1")
    assert suelto is None


@pytest.mark.parametrize(
    "accion,motivo,deriva",
    [
        ("SALUDO", "accion_saludo", False),
        ("TERCERO", "accion_tercero", False),
        ("PERSONA", "accion_persona", True),
        ("RECLAMO", "accion_reclamo", True),
        ("CORTESIA", "accion_cortesia", False),
        ("BAJA", "accion_baja", False),
    ],
)
def test_cada_accion_tiene_su_texto_fijo(accion, motivo, deriva):
    propuesta, _ = _accion(accion, "cualquier forma de decirlo")
    assert propuesta.motivo == motivo and propuesta.derivar is deriva
    assert propuesta.respuesta != accion  # nunca el texto del modelo


def test_eventos_sin_publicar_sigue_con_la_captacion_y_con_eventos_los_lista():
    sin, _ = _accion("EVENTOS", "¿qué fechas tienen?")
    assert sin.respuesta.endswith(captacion.PIDE_NOMBRE) and sin.motivo == "accion_eventos_sin_eventos"
    con, _ = _accion("EVENTOS", "¿qué fechas tienen?", publicaciones=[EVENTO])
    assert "Taller ficticio" in con.respuesta and con.fuentes == [str(EVENTO["id"])]


def test_inscribir_va_a_operaciones_si_hay_inscripcion_abierta_y_si_no_toma_los_datos():
    abierta, turno = _accion("INSCRIBIR", "apúntame porfa", publicaciones=[EVENTO])
    assert abierta is None and turno["intencion"] == "inscribir"
    cerrada, _ = _accion("INSCRIBIR", "apúntame porfa")
    assert cerrada.respuesta.endswith(captacion.PIDE_NOMBRE) and not cerrada.derivar
    sin_crm, _ = _accion("INSCRIBIR", "apúntame porfa", publicaciones=[EVENTO], con_inscripcion=False)
    assert sin_crm.respuesta.endswith(captacion.PIDE_NOMBRE)


KELIN = (
    "Hola Renaser 🙂 Estoy en Arequipa y quiero asistir al evento del día sábado 24, "
    "mi nombre es Kelin Merma."
)


def test_sin_inscripcion_abierta_no_vuelve_a_pedir_el_nombre_que_ya_dio():
    # Producción, 20 oct: el bot le pidió el nombre a quien ya lo había escrito en su primer mensaje.
    cerrada, turno = _accion("INSCRIBIR", KELIN)
    assert cerrada.respuesta.startswith("¡Gracias, Kelin!") and cerrada.respuesta.endswith(
        captacion.PIDE_CIUDAD
    )
    assert [(d.campo, d.valor) for d in cerrada.datos] == [("nombre", "Kelin Merma")]
    # El siguiente mensaje es su ciudad: cierra con el grupo y la llama por su nombre.
    historial = [*turno["historial"], _msg("SALIENTE", cerrada.respuesta)]
    ciudad = _msg("ENTRANTE", "Arequipa")
    grupo = captacion.atender({"historial": [*historial, ciudad], "entradas": [ciudad]}, ENLACE)
    assert grupo.motivo == "captacion_envia_grupo" and grupo.respuesta.startswith("¡Listo, Kelin!")
    assert ENLACE in grupo.respuesta


def test_el_nombre_dentro_de_una_frase_solo_cuenta_si_cierra_la_oracion():
    for texto in (
        "Quiero ir al evento, me llamo Ana y mi hermana también",
        "mi nombre es Ana",
        "soy de Lima",
    ):
        sin_nombre, _ = _accion("INSCRIBIR", texto)
        assert sin_nombre.respuesta.endswith(captacion.PIDE_NOMBRE), texto


def test_la_promesa_del_enlace_dice_cuando_llega():
    (_, pregunta), _ = _conversar("Hola, vengo de Instagram", "¿cuánto cuesta?")
    assert pregunta.motivo == "captacion_pregunta_en_registro"
    assert "apenas completemos tus datos" in pregunta.respuesta and "en un momento" not in pregunta.respuesta


def test_los_datos_se_guardan_dichos_de_cualquier_forma():
    texto = "Hola, soy Ana Torres de Cusco"
    datos = [
        DatoCaptado(campo="nombre", valor="Ana Torres", evidencia="soy Ana Torres"),
        DatoCaptado(campo="ciudad", valor="Cusco", evidencia="de Cusco"),
    ]
    saludo, _ = _accion("SALUDO", texto, datos)
    assert saludo.respuesta.startswith("¡Hola, Ana!")
    assert [(d.campo, d.valor, d.evidencia) for d in saludo.datos] == [
        ("nombre", "Ana Torres", texto),
        ("ciudad", "Cusco", texto),
    ]
    nombre = [DatoCaptado(campo="nombre", valor="Ana Torres", evidencia="Ana Torres")]
    solo_datos, _ = _accion("OTRO", "Ana Torres, de Lima", nombre)
    assert solo_datos.motivo == "accion_datos" and solo_datos.respuesta.startswith("¡Gracias, Ana!")


def test_no_se_guarda_lo_de_otra_persona_ni_lo_que_no_dijo():
    de_otra = [DatoCaptado(campo="nombre", valor="Ana", evidencia="mi hermana Ana")]
    tercero, _ = _accion("TERCERO", "mi hermana Ana quiere ir", de_otra)
    assert tercero.datos == []
    inventado = [DatoCaptado(campo="ciudad", valor="Lima", evidencia="hola")]
    saludo, _ = _accion("SALUDO", "hola", inventado)
    assert saludo.datos == []


def test_cortesia_de_entrada_es_bienvenida_y_despues_es_con_gusto():
    primero, _ = _accion("CORTESIA", "👍")
    assert primero.respuesta.startswith("¡Hola! 👋")
    despues, _ = _accion("CORTESIA", "gracias", historial=[_msg("SALIENTE", "algo")])
    assert despues.respuesta.startswith("¡Con gusto!")


def test_lo_que_no_sabe_no_pasa_solo_a_una_persona():
    propuesta = menu.no_lo_se("sin_fuente_verificable")
    assert not propuesta.derivar and menu.MARCA in propuesta.respuesta
    assert propuesta.motivo == "menu_no_lo_se: sin_fuente_verificable"
    assert [b.id for b in propuesta.contenido.buttons][-1] == "menu:persona"
    # OTRO sin datos: el validador da el respaldo y por_accion lo deja (turnos lo cambia por esto).
    respaldo, _ = _accion("OTRO", "¿capital de Francia?")
    assert respaldo is None


def test_con_inscripcion_abierta_el_nombre_de_la_frase_sirve_para_inscribir():
    from renaser_conversacion.dominio.operaciones import HerramientasNegocio

    entrada = _msg("ENTRANTE", KELIN)
    assert HerramientasNegocio._nombre_literal([entrada], False) == ("Kelin Merma", KELIN)
    assert HerramientasNegocio._nombre_literal([_msg("ENTRANTE", "me llamo Ana y quiero ir")], False) is None


def test_el_nombre_escrito_a_la_carrera_se_capta_y_lo_que_no_es_nombre_no():
    from renaser_conversacion.dominio.operaciones import HerramientasNegocio

    def literal(texto):
        resultado = HerramientasNegocio._nombre_literal([_msg("ENTRANTE", texto)], True)
        return resultado[0] if resultado else None

    assert literal("Ismael Contreras 78") == "Ismael Contreras"
    assert literal("ismael contreras 🙂") == "ismael contreras"
    assert literal("Me llamo Ismael Contreras 78") == "Ismael Contreras"
    for no in ("gg", "gg wp", "xd", "123", "jjjj kkk"):
        assert literal(no) is None, no
    assert captacion._nombre("Ismael Contreras 78", False) == "Ismael Contreras"
    assert captacion._nombre("gg", True) is None and captacion._nombre("Ana", True) == "Ana"


def test_los_eventos_salen_del_mas_proximo_al_mas_lejano():
    def evento(nombre, inicio):
        dia = {"dia_id": str(uuid4()), "fecha": inicio[:10], "inicio_utc": inicio}
        return {
            "id": uuid4(),
            "contenido": {
                "type": "EVENTO",
                "respuesta": f"{nombre}.",
                "facts": {**EVENTO["contenido"]["facts"], "nombre": nombre, "dias": [dia]},
            },
        }

    sabado = evento("Arquitectura de la libertad", "2026-10-24T22:00:00+00:00")
    jueves = evento("Mujeres que Crean Imperios", "2026-10-23T23:00:00+00:00")
    lista, _ = _accion("EVENTOS", "¿qué eventos tienen?", publicaciones=[sabado, jueves])
    assert lista.respuesta.index("Mujeres que Crean") < lista.respuesta.index("Arquitectura")
    assert lista.fuentes == [str(jueves["id"]), str(sabado["id"])]


# --- Bienvenida con el nombre del asistente (spec 038, FR-22) -----


def test_sin_nombre_de_asistente_la_bienvenida_es_la_de_siempre():
    assert menu.bienvenida({}).respuesta == menu.BIENVENIDA
    assert menu.bienvenida({"cuenta_asistente_nombre": None}).respuesta == menu.BIENVENIDA
    assert menu.bienvenida({"cuenta_asistente_nombre": "  "}).respuesta == menu.BIENVENIDA


def test_con_nombre_de_asistente_la_bienvenida_lo_dice_y_conserva_el_menu():
    propuesta = menu.bienvenida({"cuenta_asistente_nombre": "Mía"})
    assert propuesta.respuesta == "¡Hola! 👋 Soy {asistente}. ¿En qué te ayudo?\n\n" + menu.MARCA
    assert [b.id for b in propuesta.contenido.buttons] == ["menu:eventos", "menu:inscribir", "menu:persona"]


def test_la_bienvenida_propia_manda_sobre_el_nombre_del_asistente():
    turno = {"cuenta_asistente_nombre": "Mía", "cuenta_bienvenida": "Hola, bienvenida a Kelin."}
    assert menu.bienvenida(turno).respuesta == "Hola, bienvenida a Kelin.\n\n" + menu.MARCA


def test_el_saludo_con_nombre_de_la_persona_tambien_usa_al_asistente():
    turno = {"cuenta_asistente_nombre": "Mía"}
    assert menu.bienvenida_por_defecto(turno, "Ana").startswith("¡Hola, Ana! 👋 Soy {asistente}.")
    assert menu.bienvenida_por_defecto({}, "Ana") == menu.SALUDO_CON_NOMBRE.format(nombre="Ana")


def test_un_saludo_en_un_numero_con_asistente_y_la_bienvenida_resuelta_al_despachar():
    from renaser_conversacion.dominio import asistente

    (propuesta,), [turno] = _conversar("Hola")
    assert propuesta.respuesta == menu.BIENVENIDA  # el turno de prueba no trae asistente
    turno["cuenta_asistente_nombre"] = "Mía"
    nueva = menu.atender(turno, True)
    contenido = asistente.aplicar(nueva.contenido.model_dump(), {"asistente_nombre": "Mía"})
    assert contenido["body"].startswith("¡Hola! 👋 Soy Mía.")
