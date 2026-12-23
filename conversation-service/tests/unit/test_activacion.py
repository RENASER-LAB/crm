"""Número que solo habla de eventos (22 dic 2026): cuándo entra el bot en el 969."""

from datetime import timedelta

from renaser_conversacion.dominio.activacion import activado
from renaser_conversacion.dominio.modelos import ahora

PALABRAS = ["evento", "formulario", "vip"]


EVENTO = {"contenido": {"type": "EVENTO", "facts": {"nombre": "RENASER EXPERIENCE: Riqueza con Propósito"}}}


def turno(texto="Hola Kelin", tipo="text", palabras=PALABRAS, bot_hace=None, codigos=(), eventos=(EVENTO,)):
    historial = []
    if bot_hace is not None:
        historial.append(
            {"direccion": "SALIENTE", "contenido": {"type": "text"}, "occurred_at": ahora() - bot_hace}
        )
    return {
        "cuenta_palabras_activacion": palabras,
        "codigos": list(codigos),
        "entradas": [{"tipo": tipo, "texto": texto}],
        "historial": historial,
        "publicaciones": list(eventos),
    }


def test_sin_palabras_el_numero_responde_todo_como_siempre():
    assert activado(turno(palabras=[]))


def test_un_mensaje_que_no_es_del_evento_no_activa_al_bot():
    assert not activado(turno("Hola Kelin, se trata de trabajo"))


def test_una_palabra_del_evento_activa_sin_importar_mayusculas_ni_tildes():
    assert activado(turno("quiero info de RIQUEZA CON PROPOSITO"))
    assert activado(turno("¿Cuánto cuesta la VIP?"))


def test_el_formulario_de_la_landing_activa():
    assert activado(turno("¡Hola! Completé el formulario y me gustaría obtener más información"))


def test_la_frase_o_el_codigo_de_una_campana_activa():
    assert activado(turno("Hola", codigos=["exp-aqp-general"]))


def test_tocar_un_boton_del_bot_activa():
    assert activado(turno("Arequipa · General", tipo="interactive"))


def test_la_conversacion_con_el_bot_sigue_abierta_dos_dias():
    assert activado(turno("Arequipa", bot_hace=timedelta(minutes=5)))
    assert activado(turno("ya pagué", bot_hace=timedelta(hours=30)))
    assert not activado(turno("Arequipa", bot_hace=timedelta(days=3)))


def test_el_eco_del_celular_no_abre_la_conversacion():
    t = turno("Ok gracias")
    t["historial"].append(
        {"direccion": "SALIENTE", "contenido": {"type": "text", "eco": True}, "occurred_at": ahora()}
    )
    assert not activado(t)


def test_una_foto_o_un_audio_sin_texto_los_atiende_la_persona_del_numero():
    """23 dic: en un número solo de eventos el bot no responde audios ni fotos sin texto, aunque la
    conversación con él siga abierta; los atiende Kelin directamente."""
    assert not activado(turno("", tipo="image", bot_hace=timedelta(hours=20)))
    assert not activado(turno("", tipo="audio", bot_hace=timedelta(minutes=5)))
    assert not activado(turno("", tipo="image"))


def test_las_palabras_van_completas():
    evento = {"contenido": {"type": "EVENTO", "facts": {"nombre": "Masterclass - Lima"}}}
    assert not activado(turno("Kelin, ya llegué a Lima", palabras=["vip"], eventos=(evento,)))
    assert not activado(turno("hace un clima bonito", palabras=["vip"], eventos=(evento,)))
    assert not activado(turno("una vipera", palabras=["vip"], eventos=(evento,)))
    assert activado(turno("info de la masterclass - lima", palabras=["vip"], eventos=(evento,)))
    assert activado(turno("quiero inscribirme", palabras=["inscribirme"]))


def test_sin_evento_publicado_en_el_crm_el_bot_no_actua_aunque_hablen_de_eventos():
    assert not activado(turno("Quiero información del evento", eventos=()))
    assert not activado(turno("Arequipa · General", tipo="interactive", eventos=()))


def test_el_nombre_del_evento_publicado_activa_aunque_no_este_en_las_palabras():
    assert activado(turno("Me interesa RENASER EXPERIENCE", palabras=["formulario"]))
