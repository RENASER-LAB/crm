"""B-03 (spec 041): ninguna burbuja supera 3 líneas ni 300 caracteres; pausa de 2 a 6 s."""

import random
from datetime import UTC, datetime

import pytest

from renaser_conversacion.dominio.agente_burbujas import (
    MAX_BURBUJAS,
    MAX_CARACTERES,
    MAX_LINEA,
    MAX_LINEAS,
    horarios,
    partir,
    pausa,
)

DESDE = datetime(2026, 11, 25, 12, 0, tzinfo=UTC)


def cumple(burbujas):
    for b in burbujas:
        lineas = b.split("\n")
        assert 1 <= len(lineas) <= MAX_LINEAS, b
        assert len(b) <= MAX_CARACTERES, b
        assert all(0 < len(x) <= MAX_LINEA for x in lineas), b
        assert b == b.strip()


@pytest.mark.parametrize("entrada", [[], [""], ["   "], ["\n\n \t "], [" ", "\n"]])
def test_entrada_vacia_o_solo_espacios_no_produce_burbujas(entrada):
    assert partir(entrada) == ([], False)


def test_un_texto_corto_queda_igual():
    assert partir(["Hola, ¿cómo estás?"]) == (["Hola, ¿cómo estás?"], False)


def test_una_linea_larga_se_parte_en_un_espacio():
    texto = " ".join(["palabra"] * 40)  # 319 caracteres
    burbujas, _ = partir([texto])
    cumple(burbujas)
    assert " ".join(" ".join(b.split("\n")) for b in burbujas) == texto
    assert all(not x.startswith(" ") for b in burbujas for x in b.split("\n"))


def test_una_palabra_interminable_se_corta_duro():
    burbujas, _ = partir(["x" * 450])
    cumple(burbujas)
    assert "".join(b.replace("\n", "") for b in burbujas) == "x" * 450


def test_las_viñetas_pasan_a_frases_y_la_negrita_se_quita():
    texto = "**Incluye:**\n- Material de apoyo\n* Certificado\n1. Acceso al grupo\n2) Una asesoría"
    burbujas, _ = partir([texto])
    cumple(burbujas)
    plano = "\n".join(burbujas)
    assert "**" not in plano and "- " not in plano and "* " not in plano
    assert "Material de apoyo." in plano and "Una asesoría." in plano


def test_maximo_cinco_burbujas_y_dice_que_recorto():
    burbujas, recortado = partir([f"Mensaje número {i}" for i in range(9)])
    assert len(burbujas) == MAX_BURBUJAS == 5 and recortado is True
    assert burbujas[0] == "Mensaje número 0"


def test_cinco_exactas_no_son_recorte():
    assert partir([f"m{i}" for i in range(5)])[1] is False


def test_se_respeta_el_corte_del_modelo_entre_burbujas():
    burbujas, _ = partir(["Primera idea.", "Segunda idea."])
    assert burbujas == ["Primera idea.", "Segunda idea."]


def test_tres_lineas_cortas_caben_en_una_burbuja_y_la_cuarta_abre_otra():
    burbujas, _ = partir(["uno\ndos\ntres\ncuatro"])
    assert burbujas == ["uno\ndos\ntres", "cuatro"]


def test_tres_lineas_de_100_superan_300_con_los_saltos_y_se_parten():
    linea = "a" * 99 + "b"
    burbujas, _ = partir([f"{linea}\n{linea}\n{linea}"])
    cumple(burbujas)
    assert len(burbujas) == 2


def test_propiedad_con_salidas_largas_al_azar():
    azar = random.Random(41)
    palabras = ["hola", "taller", "inscripción", "S/ 30.00", "mañana", "6 p. m.", "a" * 70, "evento", "!"]
    for _ in range(600):
        textos = []
        for _ in range(azar.randint(1, 4)):
            partes = []
            for _ in range(azar.randint(0, 60)):
                partes.append(azar.choice(palabras))
                partes.append(azar.choice([" ", " ", " ", "\n", "\n- ", "\n\n", "  "]))
            textos.append("".join(partes))
        burbujas, _ = partir(textos)
        cumple(burbujas)
        assert len(burbujas) <= MAX_BURBUJAS


def test_pausa_proporcional_acotada_y_con_variacion():
    azar = random.Random(7)
    assert pausa("", azar) >= 2
    assert pausa("x" * 300, azar) <= 6
    corta = {pausa("hola", random.Random(i)) for i in range(50)}
    assert len(corta) > 10  # varía
    assert all(2 <= p <= 6 for p in corta)
    base = 2 + 0.04 * 50
    assert all(
        base * 0.85 - 0.001 <= pausa("x" * 50, random.Random(i)) <= base * 1.15 + 0.001 for i in range(50)
    )


def test_rango_configurable():
    azar = random.Random(1)
    assert all(3 <= pausa("x" * 10, azar, 3, 4) <= 4 for _ in range(50))


def test_horarios_crecientes_con_pausa_de_2_a_6_y_primera_de_al_menos_2():
    for semilla in range(200):
        azar = random.Random(semilla)
        burbujas = ["x" * azar.randint(1, 300) for _ in range(azar.randint(1, 5))]
        horas = horarios(burbujas, DESDE, azar)
        assert (horas[0] - DESDE).total_seconds() >= 2
        pasos = [(b - a).total_seconds() for a, b in zip(horas, horas[1:], strict=False)]
        assert all(2 <= p <= 6 for p in pasos)
        assert (horas[0] - DESDE).total_seconds() <= 6


def test_sin_burbujas_no_hay_horas():
    assert horarios([], DESDE) == []
