"""B-02 (spec 043, FR-05): el texto a calificar sale sin datos personales, acotado y con el aviso de lo delicado."""

import random
import re

from renaser_conversacion.dominio.conversacion_limpia import (
    MAX_CARACTERES,
    MAX_TURNOS,
    limpiar_conversacion,
)

DATOS = ["+51 987 654 321", "987654321", "DNI 45678912", "ana.perez@correo.com", "4111 1111 1111 1111"]
PROHIBIDO = re.compile(r"\d{6,}|\d{3}[\s.-]\d{3}|@")


def _mensaje(azar: random.Random) -> tuple[str, str]:
    palabras = ["hola", "quiero", "info", "del", "evento", "gracias", "S/ 30.00", "ma\u00f1ana"]
    partes = [azar.choice(palabras + DATOS) for _ in range(azar.randint(1, 60))]
    return azar.choice(["persona", "bot"]), " ".join(partes)


def test_ninguna_entrada_deja_pasar_un_dato_personal_ni_pasa_los_topes():
    azar = random.Random(43)
    for _ in range(300):
        mensajes = [_mensaje(azar) for _ in range(azar.randint(0, 150))]
        limpia = limpiar_conversacion(mensajes)
        assert len(limpia.turnos) <= MAX_TURNOS
        assert sum(len(t.texto) for t in limpia.turnos) <= MAX_CARACTERES
        for turno in limpia.turnos:
            assert turno.rol in {"persona", "bot"}
            assert not PROHIBIDO.search(turno.texto), turno.texto
        assert limpia.delicado is False


def test_conserva_el_final_de_la_conversacion_y_los_precios():
    mensajes = [("persona", f"mensaje {i}") for i in range(100)] + [("bot", "Cuesta S/ 30.00")]
    limpia = limpiar_conversacion(mensajes)
    assert limpia.turnos[-1].texto == "Cuesta S/ 30.00"
    assert limpia.turnos[0].texto == f"mensaje {100 - MAX_TURNOS + 1}"


def test_tema_delicado_se_avisa_y_no_entrega_texto():
    limpia = limpiar_conversacion([("persona", "tengo depresion y no puedo pagar"), ("bot", "te escucho")])
    assert limpia.delicado is True
    assert limpia.turnos == ()


def test_texto_vacio_o_solo_datos_no_genera_turnos():
    limpia = limpiar_conversacion([("persona", "987654321"), ("bot", "   "), ("persona", None)])
    assert limpia.turnos == () and limpia.delicado is False


def test_sin_mensajes():
    assert limpiar_conversacion([]).turnos == ()
