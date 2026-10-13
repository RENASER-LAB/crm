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
