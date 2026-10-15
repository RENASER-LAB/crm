from datetime import date

import pytest

from renaser_conversacion.portero.dominio.embudo import Hecho, agregar, etapas_de_interaccion, porcentajes

D = date(2026, 10, 15)


def hecho(persona, etapa, regla="r1", publicacion="reel-1", fecha=D):
    return Hecho(fecha, "c1", publicacion, regla, persona, etapa)


def test_solo_lo_que_salio_cuenta_como_etapa():
    assert etapas_de_interaccion("COINCIDIO", "ENVIADA", "ENVIADA") == [
        "COMENTARIO_COINCIDIO", "RESPUESTA_PUBLICA", "DM_ENTREGADO",
    ]  # fmt: skip
    assert etapas_de_interaccion("COINCIDIO", "SALTADA", "INCIERTA") == ["COMENTARIO_COINCIDIO"]
    assert etapas_de_interaccion("COINCIDIO", "PENDIENTE", "FALLIDA") == ["COMENTARIO_COINCIDIO"]
    assert etapas_de_interaccion("NO_COINCIDIO", "NA", "NA") == []
    assert etapas_de_interaccion("IGNORADO", "NA", "NA") == []


def test_personas_unicas_no_clics():
    hechos = [hecho("a", "BOTON_PULSADO")] * 3 + [hecho("b", "BOTON_PULSADO"), hecho("a", "DM_ENTREGADO")]
    c = agregar(hechos)
    assert c[(D, "c1", "reel-1", "r1", "BOTON_PULSADO")] == 2
    assert c[(D, "c1", "reel-1", "r1", "DM_ENTREGADO")] == 1


def test_separa_por_dia_publicacion_y_regla():
    c = agregar(
        [
            hecho("a", "DM_ENTREGADO"),
            hecho("a", "DM_ENTREGADO", fecha=date(2026, 10, 16)),
            hecho("a", "DM_ENTREGADO", publicacion="reel-2"),
            hecho("a", "DM_ENTREGADO", regla="r2"),
        ]
    )
    assert len(c) == 4 and set(c.values()) == {1}


def test_etapa_desconocida_se_rechaza():
    with pytest.raises(ValueError):
        agregar([hecho("a", "CLIC")])


def test_porcentajes_sobre_la_primera_etapa():
    p = porcentajes({"COMENTARIO_COINCIDIO": 200, "DM_ENTREGADO": 150, "PASO_A_WHATSAPP": 30})
    assert p["DM_ENTREGADO"] == 75.0 and p["PASO_A_WHATSAPP"] == 15.0
    assert p["BOTON_PULSADO"] is None
    assert porcentajes({})["DM_ENTREGADO"] is None
