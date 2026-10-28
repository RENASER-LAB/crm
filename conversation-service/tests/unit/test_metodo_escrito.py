"""Detector determinista del método de pago escrito (vocabulario peruano) y de la pregunta por el pago."""

import pytest

from renaser_conversacion.dominio.pagos_metodos import metodo_escrito, pregunta_por_el_pago


@pytest.mark.parametrize(
    ("texto", "esperado"),
    [
        ("con yape nomás", ["YAPE"]),
        ("te yapeo ahorita", ["YAPE"]),
        ("prefiero yapear", ["YAPE"]),
        ("prefiero pagar en un agente o por la app de mi banco", ["CIP"]),
        ("por transferencia nomás", ["CIP"]),
        ("dame el código para pagar", ["CIP"]),
        ("pago por BCP", ["CIP"]),
        ("con Interbank", ["CIP"]),
        ("BBVA", ["CIP"]),
        ("Scotiabank", ["CIP"]),
        ("por pagoefectivo", ["CIP"]),
        ("mejor con tarjeta de crédito, mándame el link", ["TARJETA"]),
        ("tarjeta de débito", ["TARJETA"]),
        ("con mi visa", ["TARJETA"]),
        ("mastercard", ["TARJETA"]),
        ("mándame el enlace", ["TARJETA"]),
        ("yape o tarjeta, no sé", ["YAPE", "TARJETA"]),
        ("con yape o por transferencia", ["YAPE", "CIP"]),
    ],
)
def test_nombra_el_metodo(texto, esperado):
    dicho = metodo_escrito(texto)
    assert dicho is not None and dicho.metodos == esperado and not dicho.plin


def test_plin_se_detecta_aparte_porque_no_existe():
    dicho = metodo_escrito("¿puedo pagar con plin?")
    assert dicho.plin and dicho.metodos == []


def test_una_negacion_se_marca_para_no_adivinar():
    assert metodo_escrito("yape no, mejor tarjeta").negado


@pytest.mark.parametrize(
    "texto",
    [
        "hola",
        "¿a qué hora empieza?",
        "quiero hablar con un agente",
        "pásame con una persona o un agente",
        "",
        None,
        "x " * 200 + "yape",
    ],
)
def test_lo_que_no_nombra_un_metodo_no_se_atrapa(texto):
    assert metodo_escrito(texto) is None


@pytest.mark.parametrize(
    "texto",
    [
        "¿ya me llegó el pago?",
        "oye ya pagué hace un ratito, ¿ya me llegó el pago?",
        "y mi entrada? ya está lista?",
        "entonces ya estoy confirmada no? me mandas mi entrada",
        "ya pagué",
        "ya yapeé",
        "ya hice la transferencia, ¿llegó?",
    ],
)
def test_pregunta_por_el_pago(texto):
    assert pregunta_por_el_pago(texto)


@pytest.mark.parametrize("texto", ["con yape nomás", "hola", "¿cuánto cuesta?", "gracias", None])
def test_no_es_pregunta_por_el_pago(texto):
    assert not pregunta_por_el_pago(texto)
