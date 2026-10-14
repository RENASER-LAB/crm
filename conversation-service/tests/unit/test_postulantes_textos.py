"""Textos fijos del paso de postulantes (spec 007, puntos 15 a 18) y cuándo cede el paso."""

from renaser_conversacion.dominio import postulantes
from renaser_conversacion.dominio.contrato_ex import NovedadEX
from renaser_conversacion.dominio.modelos import Propuesta

CALIFICANDO = NovedadEX(
    vacante="Asistente Contable",
    titulo="Calificando",
    texto="Estamos calificando tus respuestas. Suele tardar poco.",
)


def test_bienvenida_como_el_ejemplo_de_la_spec():
    assert postulantes.bienvenida("Ana", [CALIFICANDO]) == (
        "¡Hola, Ana! Ya estamos conectados.\n"
        "Tu postulación a Asistente Contable: Estamos calificando tus respuestas. Suele tardar poco.\n"
        "Escríbenos cuando quieras para saber cómo va. Y cuando te toque hacer algo, te lo diremos por "
        "aquí. Si quieres dejar de recibir estos mensajes, escribe BAJA."
    )


def test_novedades_en_el_orden_de_ex_y_texto_para_otras_dudas():
    otra = NovedadEX(vacante="Analista", titulo="Prueba", texto="Tu prueba del puesto ya está disponible.")
    assert postulantes.novedades_texto([CALIFICANDO, otra]) == (
        "Tu postulación a Asistente Contable: Estamos calificando tus respuestas. Suele tardar poco.\n"
        "Tu postulación a Analista: Tu prueba del puesto ya está disponible.\n"
        "Para otras dudas sobre tu proceso, responde al último correo que te enviamos."
    )
    assert postulantes.novedades_texto([]) == (
        "No tienes procesos activos con avisos por WhatsApp. Puedes ver todo en el portal, en «Mis procesos»."
    )
    assert postulantes.SIN_EX == (
        "Ahora no podemos consultar tu proceso. Inténtalo en unos minutos o revisa el portal."
    )


def test_con_los_limites_del_contrato_la_respuesta_mas_larga_cabe():
    maxima = NovedadEX(vacante="V" * 60, titulo="T" * 80, texto="x" * 300)
    texto = postulantes.bienvenida("N" * 60, [maxima] * 8)
    assert len(texto) < 4096 and Propuesta(respuesta=texto).respuesta == texto
    assert len(postulantes.novedades_texto([maxima] * 8)) < 4096


def test_cede_con_botones_plantillas_y_flows_pero_no_con_texto():
    assert postulantes.cede([{"tipo": "text"}, {"tipo": "interactive"}])
    assert postulantes.cede([{"tipo": "button"}])
    assert not postulantes.cede([{"tipo": "text"}, {"tipo": "audio"}])


def test_telefono_e164_e_interlocutor():
    assert postulantes.telefono_de("51987654321") == "+51987654321"
    assert postulantes.interlocutor_de("+51987654321") == "51987654321"
