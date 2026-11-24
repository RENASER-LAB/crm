"""`{asistente}` se resuelve en los textos que salen por un número y en nada más (spec 038, C3)."""

from renaser_conversacion.dominio import asistente

MIA = {"asistente_nombre": "Mía", "asistente_tono": "cercano"}
SIN_NOMBRE = {"asistente_nombre": None}


def test_texto_y_pie():
    assert asistente.aplicar({"type": "text", "body": "Soy {asistente}"}, MIA) == {
        "type": "text",
        "body": "Soy Mía",
    }
    medio = {
        "type": "media",
        "kind": "image",
        "url": "https://x/{asistente}.png",
        "caption": "De {asistente}",
    }
    resuelto = asistente.aplicar(medio, MIA)
    assert resuelto["caption"] == "De Mía" and resuelto["url"] == "https://x/{asistente}.png"


def test_cuerpo_botones_y_filas_de_un_interactivo():
    botones = {
        "type": "interactive",
        "body": "Hola, soy {asistente}",
        "buttons": [{"id": "b-{asistente}", "title": "Con {asistente}"}],
    }
    resuelto = asistente.aplicar(botones, MIA)
    assert resuelto["body"] == "Hola, soy Mía" and resuelto["buttons"] == [
        {"id": "b-{asistente}", "title": "Con Mía"}
    ]
    lista = {
        "type": "interactive",
        "body": "x",
        "button_text": "Ver",
        "rows": [{"id": "r", "title": "A", "description": "Habla {asistente}"}],
    }
    assert asistente.aplicar(lista, MIA)["rows"][0]["description"] == "Habla Mía"


def test_sin_nombre_queda_el_asistente():
    assert (
        asistente.aplicar({"type": "text", "body": "Soy {asistente}"}, SIN_NOMBRE)["body"]
        == "Soy el asistente"
    )
    assert (
        asistente.aplicar({"type": "text", "body": "Soy {asistente}"}, {"asistente_nombre": "  "})["body"]
        == "Soy el asistente"
    )


def test_una_plantilla_de_meta_no_se_toca():
    plantilla = {"type": "template", "name": "bienvenida", "language": "es", "body": ["{asistente}"]}
    assert asistente.aplicar(plantilla, MIA) is plantilla


def test_sin_la_variable_el_contenido_es_identico():
    contenido = {"type": "text", "body": "Valeria te saluda"}
    assert asistente.aplicar(contenido, MIA) is contenido
    assert asistente.reemplazar("Valeria", MIA) == "Valeria"


def test_el_original_no_se_modifica():
    contenido = {"type": "text", "body": "Soy {asistente}"}
    asistente.aplicar(contenido, MIA)
    assert contenido["body"] == "Soy {asistente}"


def test_contexto_del_asistente():
    assert asistente.contexto(MIA) == {"nombre": "Mía", "tono": "cercano"}
    assert asistente.contexto(SIN_NOMBRE) == {"nombre": "el asistente", "tono": None}
