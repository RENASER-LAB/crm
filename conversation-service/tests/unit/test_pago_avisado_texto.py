"""Cuándo un texto dice que la persona ya pagó por un enlace de afuera (la confirmación es manual)."""

import pytest

from renaser_conversacion.dominio.pago_avisado import (
    CONFIRMANDO,
    CONFIRMANDO_SIN_CAPTURA,
    dice_que_pago,
    pide_ayuda_para_pagar,
    vende_con_enlace,
)


@pytest.mark.parametrize(
    "texto",
    [
        "Ya pagué",
        "ya pague bro",
        "Hola, ya yapeé los S/ 29 de la masterclass del 19 y 20 de diciembre. Aquí va mi captura.",
        "Hola, ya pagué con tarjeta la masterclass del 19 y 20 de diciembre. Aquí va mi constancia.",
        "ya hice el pago",
        "Acabo de yapear",
        "recién deposité",
        "te mando la captura",
        "Les envío mi comprobante",
        "adjunto voucher",
        "¿recibieron mi pago?",
        "¿ya les llegó el yape?",
        "ya pagué pero no me llega el enlace",
    ],
)
def test_avisa_que_pago(texto):
    assert dice_que_pago(texto)


@pytest.mark.parametrize(
    "texto",
    [
        "",
        None,
        "Quiero pagar",
        "¿cuánto es el pago?",
        "todavía no pagué",
        "aún no he pagado",
        "cuando ya pague, ¿qué hago?",
        "¿a dónde les mando la captura?",
        "donde te envio el comprobante",
        "no puedo pagar con mi tarjeta",
        "ya cancelé mi asistencia",
        "¿qué incluye la entrada?",
        "ya me inscribí",
    ],
)
def test_no_es_un_aviso_de_pago(texto):
    assert not dice_que_pago(texto)


def test_solo_cuenta_una_campana_de_pago_con_enlace_externo():
    def campana(**facts):
        return [{"contenido": {"type": "CAMPANA", "facts": facts}}]

    assert vende_con_enlace(campana(acceso="PAGO"))
    assert not vende_con_enlace(campana(acceso="PAGO", cobra_el_crm=True))
    assert not vende_con_enlace(campana(acceso="GRATIS"))
    assert not vende_con_enlace([]) and not vende_con_enlace(None)


@pytest.mark.parametrize("texto", [CONFIRMANDO, CONFIRMANDO_SIN_CAPTURA])
def test_los_textos_nunca_dicen_que_el_pago_ya_esta_confirmado(texto):
    assert "Estamos confirmando tu pago" in texto
    assert "confirmado" not in texto and "recibimos" not in texto.lower()


@pytest.mark.parametrize(
    "texto,pide",
    [
        ("Hola, necesito ayuda con el pago de la masterclass del Alquimista (S/ 29).", True),
        ("no puedo pagar con mi tarjeta", True),
        ("no me deja yapear", True),
        ("me sale error al pagar", True),
        ("Hola, necesito ayuda con mi entrada para Riqueza con Propósito.", True),
        ("necesito ayuda con la entrada", True),
        ("Quiero pagar", False),
        ("¿me ayudas con mi inscripción?", False),
        ("mi entrada no llega a mi correo", False),
        ("¿hasta qué hora puedo ingresar con mi entrada?", False),
        ("ayuda con el horario del evento", False),
        ("no puedo ir el sábado", False),
        (None, False),
    ],
)
def test_pide_ayuda_para_pagar(texto, pide):
    assert pide_ayuda_para_pagar(texto) is pide
