"""Pedir la entrada de cualquier día (spec 021): lista de hasta diez filas y cuándo llega. Sin base."""

from types import SimpleNamespace
from uuid import uuid4

from renaser_conversacion.dominio.operaciones import ENTRADA_DE_CADA_DIA, HerramientasNegocio


def _solicitud(tipo):
    return SimpleNamespace(operation=SimpleNamespace(type=tipo))


def _aplicada(reason=None):
    return SimpleNamespace(estado="APLICADA", reason=reason, instruccion_pago=None)


def _entradas(n):
    dias = [str(uuid4()) for _ in range(n)]
    etiquetas = {d: f"vie {i + 1:02d}/10" for i, d in enumerate(dias)}
    return dias, etiquetas


def test_al_inscribirse_el_mensaje_dice_cuando_llega_cada_entrada_y_no_menciona_al_equipo():
    texto = HerramientasNegocio._texto_resultado(_solicitud("INSCRIBIR"), _aplicada())

    assert texto == ENTRADA_DE_CADA_DIA
    assert "víspera" in texto and "equipo" not in texto


def test_hasta_tres_dias_la_entrada_se_pide_con_botones():
    dias, etiquetas = _entradas(3)

    contenido = HerramientasNegocio._pedir_entrada("reg", dias, etiquetas, "Hola")

    assert [b["id"] for b in contenido["buttons"]] == [f"qr:reg:{d}" for d in dias]
    assert contenido["buttons"][0]["title"] == "Entrada vie 01/10"
    assert "rows" not in contenido


def test_con_mas_de_tres_dias_se_pide_con_una_lista_de_hasta_diez_filas():
    dias, etiquetas = _entradas(7)

    contenido = HerramientasNegocio._pedir_entrada("reg", dias, etiquetas, "Hola")

    assert [f["id"] for f in contenido["rows"]] == [f"qr:reg:{d}" for d in dias]
    assert "buttons" not in contenido and contenido["body"] == "Hola"
    assert contenido["button_text"] == "Pedir entrada"


def test_con_mas_de_diez_dias_la_lista_trae_diez_y_avisa_como_pedir_otro():
    dias, etiquetas = _entradas(12)

    contenido = HerramientasNegocio._pedir_entrada("reg", dias, etiquetas, "Hola")

    assert len(contenido["rows"]) == 10
    assert contenido["body"] == "Hola Para otro día, escríbeme cuál."
