"""B-07 (spec 043, FR-07): la conversación ganadora es un borrador sin datos personales ni repeticiones."""

import re

from renaser_conversacion.dominio.ganadora import borrador_de
from renaser_conversacion.dominio.rubrica import CRITERIOS_JUEZ, VETOS
from renaser_conversacion.dominio.scorecard import puntuar

MENSAJES = [
    ("persona", "Hola, soy Ana, mi celular es 987654321 y mi correo ana@correo.com"),
    ("bot", "¡Hola! El taller es el sábado, cuesta S/ 30.00. ¿Te inscribo?"),
]


def puntaje(valor=2, vetos=()):
    return puntuar({c: valor for c in CRITERIOS_JUEZ}, vetos)


def test_con_90_o_mas_y_sin_veto_genera_un_borrador_sin_datos_personales():
    borrador = borrador_de(MENSAJES, puntaje())
    assert borrador is not None and len(borrador.turnos) == 2
    texto = " ".join(t.texto for t in borrador.turnos)
    assert not re.search(r"\d{6,}|@", texto) and "S/ 30.00" in texto


def test_con_un_veto_no_hay_borrador():
    assert borrador_de(MENSAJES, puntaje(vetos=[VETOS[0]])) is None


def test_bajo_90_no_hay_borrador():
    assert borrador_de(MENSAJES, puntaje(valor=1)) is None


def test_un_tema_delicado_no_se_propone():
    delicado = [("persona", "Tengo depresión"), ("bot", "Te escucho")]
    assert borrador_de(delicado, puntaje()) is None


def test_repetir_no_duplica():
    a, b = borrador_de(MENSAJES, puntaje()), borrador_de(MENSAJES, puntaje())
    assert a.huella == b.huella and a == b
    assert len({a, b, a}) == 1


def test_sin_respuesta_util_despues_de_limpiar_un_enlace_no_hay_ejemplo():
    mensajes = [("persona", "Quiero pagar"), ("bot", "https://pago.invalid/?id=privado")]
    assert borrador_de(mensajes, puntaje()) is None
