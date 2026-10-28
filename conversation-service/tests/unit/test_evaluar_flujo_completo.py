"""La persona simulada de la evaluación del flujo completo toca lo que tocaría una persona razonable."""

import json
import sys
from pathlib import Path

RAIZ = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(RAIZ / "tools"))
import evaluar_flujo_completo as ev  # noqa: E402

DATOS = {
    "eventos": {
        "E1": {
            "fechas": ["2026-10-27", "2026-10-28", "2026-10-29"],
            "semana": ["martes", "miércoles", "jueves"],
        }
    }
}


def lista_de_dias():
    filas = [
        ("inscribir:P:D1", "mar 27/10"),
        ("inscribir:P:D2", "mié 28/10"),
        ("inscribir:P:D3", "jue 29/10"),
    ]
    return [*filas, ("inscribir:P", "Todos los días"), ("inscribir-sin:P", "Sin recibir mensajes")]


def persona(**extra):
    return {"evento_clave": "E1", "dias": [], **extra}


def test_sin_pedir_un_dia_toca_todos_los_dias_y_nunca_sin_recibir_mensajes():
    ident, titulo, _ = ev.elegir_boton(lista_de_dias(), persona(), DATOS, [])

    assert (ident, titulo) == ("inscribir:P", "Todos los días")


def test_pidiendo_un_dia_toca_la_fila_de_ese_dia():
    ident, titulo, _ = ev.elegir_boton(lista_de_dias(), persona(dias=["miércoles"]), DATOS, ["miércoles"])

    assert (ident, titulo) == ("inscribir:P:D2", "mié 28/10")


def test_con_un_solo_dia_toca_aceptar_y_no_sin_recibir_mensajes():
    botones = [("inscribir:P", "Acepto e inscribo"), ("inscribir-sin:P", "Sin recibir mensajes")]

    assert ev.elegir_boton(botones, persona(), DATOS, [])[:2] == ("inscribir:P", "Acepto e inscribo")


def test_el_escenario_de_sin_recibir_mensajes_si_toca_esa_opcion():
    ident, titulo, _ = ev.elegir_boton(lista_de_dias(), persona(sin_mensajes=True), DATOS, [])

    assert (ident, titulo) == ("inscribir-sin:P", "Sin recibir mensajes") and ev.es_sin_mensajes(ident)


def test_toca_cambiar_a_y_sumar_cuando_el_bot_los_ofrece():
    assert ev.elegir_boton([("cambiar:R:D", "Cambiar a sáb 31/10")], persona(), DATOS, [])[:2] == (
        "cambiar:R:D",
        "Cambiar a sáb 31/10",
    )
    assert ev.elegir_boton([("sumar:R:D", "Sumar vie 30/10")], persona(), DATOS, [])[1] == "Sumar vie 30/10"


def test_la_entrada_se_toca_solo_si_la_persona_la_pidio():
    botones = [("qr:R:D", "Entrada sáb 31/10")]

    assert ev.elegir_boton(botones, persona(), DATOS, []) is None
    assert ev.elegir_boton(botones, persona(pide_entrada=True), DATOS, [])[:2] == (
        "qr:R:D",
        "Entrada sáb 31/10",
    )


def test_los_escenarios_no_pasan_de_80_y_traen_los_de_la_spec_021():
    montajes = json.loads((RAIZ / "evals/escenarios-flujo-completo.json").read_text())["montajes"]
    ids = [e["id"] for m in montajes for e in m["escenarios"]]

    assert len(ids) <= 80 and len(ids) == len(set(ids))
    assert {"B8-gratis", "B8-pago", "B9-gratis", "B9-pago"} <= set(ids)
