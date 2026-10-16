from datetime import date

import pytest

from renaser_conversacion.portero.dominio.embudo import (
    ETAPAS,
    Hecho,
    agregar,
    etapas_de_interaccion,
    porcentajes,
)

D = date(2026, 10, 15)


def hecho(persona, etapa, regla="r1", publicacion="reel-1", fecha=D):
    return Hecho(fecha, "c1", publicacion, regla, persona, etapa)


def test_las_etapas_son_las_que_lee_el_crm():
    assert ETAPAS == ("COMENTARIO", "RESPUESTA_PUBLICA", "DM", "WHATSAPP", "INSCRIPCION", "ASISTENCIA")


def test_solo_lo_que_salio_cuenta_como_etapa():
    assert etapas_de_interaccion("COINCIDIO", "ENVIADA", "ENVIADA") == [
        "COMENTARIO",
        "RESPUESTA_PUBLICA",
        "DM",
    ]
    assert etapas_de_interaccion("COINCIDIO", "SALTADA", "INCIERTA") == ["COMENTARIO"]
    assert etapas_de_interaccion("COINCIDIO", "PENDIENTE", "FALLIDA") == ["COMENTARIO"]
    assert etapas_de_interaccion("NO_COINCIDIO", "NA", "NA") == []
    assert etapas_de_interaccion("IGNORADO", "NA", "NA") == []


def test_personas_unicas_no_comentarios():
    # Tres comentarios de la misma persona son UNA persona; otra persona suma una más.
    hechos = [hecho("a", "COMENTARIO")] * 3 + [hecho("b", "COMENTARIO"), hecho("a", "DM")]
    c = agregar(hechos)
    assert c[(D, "c1", "reel-1", "r1", "COMENTARIO")] == 2
    assert c[(D, "c1", "reel-1", "r1", "DM")] == 1


def test_separa_por_dia_publicacion_y_regla():
    c = agregar(
        [
            hecho("a", "DM"),
            hecho("a", "DM", fecha=date(2026, 10, 16)),
            hecho("a", "DM", publicacion="reel-2"),
            hecho("a", "DM", regla="r2"),
        ]
    )
    assert len(c) == 4 and set(c.values()) == {1}


def test_etapa_desconocida_se_rechaza():
    with pytest.raises(ValueError):
        agregar([hecho("a", "CLIC")])


def test_porcentajes_sobre_la_primera_etapa():
    p = porcentajes({"COMENTARIO": 200, "DM": 150, "WHATSAPP": 30})
    assert p["DM"] == 75.0 and p["WHATSAPP"] == 15.0
    assert p["INSCRIPCION"] is None
    assert porcentajes({})["DM"] is None
