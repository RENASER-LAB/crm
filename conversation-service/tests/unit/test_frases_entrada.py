"""Spec 037 (R2): la frase de entrada decide la campaña cuando el cliente no escribe el código."""

from datetime import UTC, datetime, timedelta

from renaser_conversacion.dominio.frases import MINIMO, codigo_por_frase, normalizar

A, B, C = "abcd2345", "bcde3456", "cdef4567"


def camp(codigo, saludo, hace=0, tipo="CAMPANA"):
    hechos = {"codigo": codigo, "campana_id": codigo, "saludo_wa": saludo}
    return {
        "contenido": {"type": tipo, "facts": hechos},
        "published_at": datetime(2026, 11, 1, tzinfo=UTC) - timedelta(days=hace),
        "revision": 1,
    }


def test_normaliza_mayusculas_tildes_y_espacios():
    assert normalizar("  QUIERO   la  Experiencia\nVÍP ") == "quiero la experiencia vip"
    assert normalizar(None) == ""


def test_empieza_con_la_frase_sin_importar_mayusculas_ni_tildes():
    pub = [camp(A, "Quiero la experiencia VIP")]
    assert codigo_por_frase("QUIERO la EXPERIENCIA vip, gracias", pub) == A
    assert codigo_por_frase("Quiero la experiencia", pub) is None


def test_la_frase_en_medio_no_enruta():
    pub = [camp(A, "Hola, quiero información")]
    assert codigo_por_frase("Hola, quiero información del taller", pub) == A
    assert codigo_por_frase("Buenas, hola quiero información", pub) is None
    assert (
        codigo_por_frase("hola!! quiero la experiencia vip", [camp(A, "Quiero la experiencia VIP")]) is None
    )


def test_tolera_puntuacion_final_de_la_frase_y_exige_limite_de_palabra():
    assert codigo_por_frase("hola, quiero información", [camp(A, "Hola, quiero información.")]) == A
    assert codigo_por_frase("quiero mi entrada gratisimo", [camp(A, "Quiero mi entrada gratis")]) is None


def test_frase_corta_se_ignora():
    assert len("hola") < MINIMO
    assert codigo_por_frase("hola, buenas", [camp(A, "hola")]) is None
    assert codigo_por_frase("hola, buenas", [camp(A, "  ")]) is None


def test_gana_la_frase_mas_larga_y_luego_la_mas_reciente():
    largas = [camp(A, "Quiero mi entrada"), camp(B, "Quiero mi entrada gratis")]
    assert codigo_por_frase("Quiero mi entrada gratis", largas) == B
    iguales = [
        camp(A, "Quiero mi entrada", hace=5),
        camp(B, "quiero mi entrada", hace=0),
        camp(C, "Quiero MI entrada", hace=9),
    ]
    assert codigo_por_frase("quiero mi entrada", iguales) == B


def test_solo_campanas_con_codigo_valido():
    assert (
        codigo_por_frase("quiero mi entrada gratis", [camp(A, "Quiero mi entrada gratis", tipo="EVENTO")])
        is None
    )
    assert codigo_por_frase("quiero mi entrada gratis", [camp("xx", "Quiero mi entrada gratis")]) is None


def test_ignora_un_codigo_dentro_de_la_frase_guardada():
    assert codigo_por_frase("quiero mi entrada gratis", [camp(A, f"Quiero mi entrada gratis (c:{A})")]) == A
