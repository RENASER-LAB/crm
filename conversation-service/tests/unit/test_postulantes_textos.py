"""Textos fijos y formato del chat de postulantes (spec 014, puntos 1 a 5, 12 y 18; AC-01, AC-02, AC-03 y
AC-08): la lista «Ver opciones», el cuerpo de novedades y bienvenida con su tope y cuándo cede el paso."""

import pytest

from renaser_conversacion.dominio import postulantes
from renaser_conversacion.dominio import postulantes_chat as chat
from renaser_conversacion.dominio.contrato_ex import NovedadEX
from renaser_conversacion.dominio.contratos import ContenidoInteractivo, Fila

CALIFICANDO = NovedadEX(
    vacante="Asistente Contable",
    titulo="Calificando",
    texto="Estamos calificando tus respuestas. Suele tardar poco.",
)
OTRA = NovedadEX(vacante="Analista", titulo="Prueba", texto="Tu prueba del puesto ya está disponible.")


def test_la_lista_tiene_las_siete_filas_en_orden_y_valida_con_fila():
    assert [(f.id, f.title, f.description) for f in chat.FILAS] == [
        ("postulante:proceso", "📋 Mi proceso", "Cómo va tu postulación"),
        ("postulante:vacante", "💼 Sobre la vacante", "Funciones, requisitos y condiciones"),
        ("postulante:etapas", "🧭 Etapas del proceso", "Qué sigue y qué te toca hacer"),
        ("postulante:eventos", "📅 Eventos de RENASER", "Talleres y eventos próximos"),
        ("postulante:dudas", "❓ Dudas del proceso", "Preguntas frecuentes"),
        ("postulante:persona", "🙋 Hablar con alguien", "Una persona del equipo te escribe"),
        ("postulante:baja", "🔕 Dejar de recibir", "Ya no te enviaremos avisos por aquí"),
    ]
    for fila in chat.FILAS:
        Fila.model_validate(fila.model_dump())
    propuesta = chat.con_lista("Cuerpo", "prueba")
    assert propuesta.contenido.button_text == "Ver opciones" and len(propuesta.contenido.rows) == 7
    assert all(len(b.title) <= 20 for b in chat.BOTON.values())


def test_novedades_con_vacante_en_negrita_una_tarjeta_por_proceso_en_el_orden_de_ex():
    assert chat.cuerpo_novedades([CALIFICANDO, OTRA]) == (
        "*Tu proceso en RENASER* 💼\n\n"
        "📌 *Asistente Contable*\nEstamos calificando tus respuestas. Suele tardar poco.\n\n"
        "📌 *Analista*\nTu prueba del puesto ya está disponible.\n\n"
        "Elige una opción en «Ver opciones» 👇"
    )


def test_bienvenida_al_vincular():
    assert chat.cuerpo_bienvenida("Ana", [CALIFICANDO]) == (
        "¡Hola, Ana! 👋 Ya estamos conectados.\n\n"
        "📌 *Asistente Contable*\nEstamos calificando tus respuestas. Suele tardar poco.\n\n"
        "Te avisaremos por aquí cuando te toque hacer algo.\n\n"
        "Elige una opción en «Ver opciones» 👇"
    )


@pytest.mark.parametrize("cantidad", [1, 3, 8])
def test_tope_de_1024_con_textos_al_maximo(cantidad):
    maxima = NovedadEX(vacante="V" * 60, titulo="T" * 80, texto="x" * 300)
    for cuerpo in (
        chat.cuerpo_novedades([maxima] * cantidad),
        chat.cuerpo_bienvenida("N" * 60, [maxima] * cantidad),
    ):
        assert len(cuerpo) <= 1024
        ContenidoInteractivo(
            type="interactive", body=cuerpo, button_text="Ver opciones", rows=list(chat.FILAS)
        )
        assert cuerpo.count("📌 *" + "V" * 60 + "*") >= 1
        assert cuerpo.endswith("Elige una opción en «Ver opciones» 👇")


def test_ocho_novedades_largas_entran_las_que_caben_y_el_resto_en_una_linea():
    novedades = [NovedadEX(vacante=f"Vacante {i}", titulo="T", texto=f"{i} " + "y" * 296) for i in range(8)]
    cuerpo = chat.cuerpo_novedades(novedades)
    assert len(cuerpo) <= 1024
    entraron = [i for i in range(8) if f"📌 *Vacante {i}*" in cuerpo]
    assert entraron == list(range(len(entraron))) and 1 <= len(entraron) < 8
    restantes = 8 - len(entraron)
    assert f"Y {restantes} más: míralas en el portal, en «Mis procesos»." in cuerpo
    uno = chat.ajustar("Cabecera", ["a" * 600, "b" * 600], [])
    assert uno.endswith("Y 1 más: mírala en el portal, en «Mis procesos».")


def test_ningun_texto_del_paso_menciona_el_ultimo_correo():
    textos = [
        chat.cuerpo_novedades([CALIFICANDO]),
        chat.cuerpo_bienvenida("Ana", [CALIFICANDO]),
        chat.cuerpo_sin_ex(),
        chat.NO_TE_ENTENDI,
        chat.BAJA,
        chat.CORTESIA,
        chat.SIN_DUDAS,
        chat.SIN_V2,
        chat.SIN_V2_RESULTADO,
        chat.EX_NO_CONFIRMA,
        postulantes.SIN_PROCESOS,
    ]
    assert not [t for t in textos if "último correo" in t]
    assert not hasattr(postulantes, "OTRAS_DUDAS") and not hasattr(postulantes, "CIERRE_BIENVENIDA")


def test_textos_fijos_de_cada_accion():
    assert chat.cuerpo_sin_ex() == (
        "Ahora no podemos consultar tu proceso 😕. Inténtalo en unos minutos o revisa el portal, en "
        "«Mis procesos».\n\nElige una opción en «Ver opciones» 👇"
    )
    assert (
        chat.NO_TE_ENTENDI
        == "No estoy seguro de haberte entendido 🤔. Elige una opción o escríbelo de otra forma."
    )
    assert chat.BAJA == (
        "Para dejar de recibir avisos de tu proceso por aquí, escribe BAJA o elige «🔕 Dejar de recibir» en "
        "«Ver opciones»."
    )
    assert chat.CORTESIA == "¡Con gusto! 😊 Si necesitas algo más, escríbeme."
    persona = chat.persona()
    assert persona.derivar and persona.motivo == "postulante_pide_persona"
    assert persona.respuesta.startswith("¡Claro! 🙋 Ya le aviso al equipo")


def faq(n: int, pregunta: str, respuesta="Respuesta aprobada.") -> dict:
    return {
        "id": f"00000000-0000-7000-8000-00000000000{n}",
        "entidad_externa": f"faq:{n}",
        "contenido": {
            "type": "FAQ",
            "publico": "POSTULANTES",
            "palabras": ["tarda"],
            "respuesta": respuesta,
            "facts": {"faq_id": f"0190{n}", "pregunta": pregunta},
        },
    }


def test_dudas_hasta_cinco_en_orden_de_alta_o_el_texto_sin_faq():
    faqs = [faq(n, f"¿Pregunta {n}?") for n in (6, 1, 3, 2, 5, 4)]
    propuesta = chat.dudas(faqs)
    assert propuesta.respuesta == (
        "❓ *Dudas frecuentes*\n\nPuedes preguntarme, por ejemplo:\n"
        "• ¿Pregunta 1?\n• ¿Pregunta 2?\n• ¿Pregunta 3?\n• ¿Pregunta 4?\n• ¿Pregunta 5?\n\n"
        "Escríbeme tu duda 👇"
    )
    assert len(propuesta.contenido.rows) == 7
    largas = [faq(n, "¿" + "p" * 290 + "?") for n in range(1, 6)]
    assert len(chat.dudas(largas).respuesta) <= 1024
    vacio = chat.dudas([])
    assert vacio.respuesta == chat.SIN_DUDAS and len(vacio.contenido.rows) == 7


def test_una_faq_va_tal_cual_con_la_lista_si_cabe_y_si_no_en_texto():
    corta = faq(1, "¿Cuánto tarda el proceso?", "Suele tardar dos semanas.")
    propuesta = chat.respuesta_faq([corta], [corta["id"]])
    assert propuesta.respuesta == "Suele tardar dos semanas.\n\nElige una opción en «Ver opciones» 👇"
    assert propuesta.contenido.rows and propuesta.fuentes == [corta["id"]]
    larga = faq(2, "¿Larga?", "z" * 1000)
    en_texto = chat.respuesta_faq([larga], [larga["id"]])
    assert en_texto.respuesta == "z" * 1000 and not hasattr(en_texto, "contenido")


def test_cede_con_botones_generales_pero_no_con_la_lista_de_postulantes():
    general = {
        "tipo": "interactive",
        "contenido": {"interactive": {"button_reply": {"id": "menu:inscribir"}}},
    }
    lista = {
        "tipo": "interactive",
        "contenido": {"interactive": {"list_reply": {"id": "postulante:proceso"}}},
    }
    assert postulantes.cede([{"tipo": "text"}, general])
    assert postulantes.cede([{"tipo": "button", "contenido": {"button": {"payload": "x"}}}])
    assert not postulantes.cede([lista])
    assert not postulantes.cede([{"tipo": "text"}, {"tipo": "audio"}])
    assert chat.opcion_postulante([general, lista]) == "proceso"


def test_telefono_e164_e_interlocutor():
    assert postulantes.telefono_de("51987654321") == "+51987654321"
    assert postulantes.interlocutor_de("+51987654321") == "51987654321"
