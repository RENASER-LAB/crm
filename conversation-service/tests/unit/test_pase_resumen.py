"""B-02 (spec 042, FR-02 a FR-04): el resumen de 3 líneas del pase, función pura y de propiedad."""

import random
import re

from renaser_conversacion.dominio.pase_motivos import MOTIVOS, clasificar
from renaser_conversacion.dominio.pase_resumen import resumen_de_pase

FRAGMENTOS = [
    "quiero hablar con alguien " * 12,
    "mi celular es 999 888 777",
    "escríbeme al +51 999-888-777",
    "mi DNI es 45678912",
    "tarjeta 4111 1111 1111 1111",
    "tengo cáncer y estoy deprimida",
    "correo ana@ejemplo.pe",
    "línea uno\nlínea dos\r\nlínea tres\n\n\n",
    "x" * 500,
    "",
    "   ",
    "¿Cuánto cuesta? Pagué S/ 30 por Yape. Quiero mi entrada.",
]
TELEFONO = re.compile(r"\d{6,}")


def _lineas(texto):
    return texto.split("\n")


def test_son_tres_lineas_de_a_lo_mas_140_sin_telefono_ni_documento_ni_delicado_para_cualquier_entrada():
    azar = random.Random(42)
    for _ in range(400):
        ultimo = " ".join(azar.choices(FRAGMENTOS, k=azar.randint(0, 4)))
        agente = " ".join(azar.choices(FRAGMENTOS, k=azar.randint(0, 4))) if azar.random() < 0.5 else None
        motivo = azar.choice([*MOTIVOS, "algo_raro"])
        texto = resumen_de_pase(
            motivo=motivo,
            nombre=azar.choice([None, "Ana", "x" * 300]),
            marca=azar.choice([None, "Marca de ensayo"]),
            ultimo=ultimo,
            resumen_agente=agente,
        )
        lineas = _lineas(texto)
        assert len(lineas) == 3, texto
        assert all(0 < len(linea) <= 140 for linea in lineas), texto
        assert not TELEFONO.search(re.sub(r"[\s().+-]", "", texto)), texto
        assert "cáncer" not in texto.lower() and "deprimid" not in texto.lower()
        assert "@" not in texto


def test_sin_agente_el_codigo_arma_quien_que_pidio_y_por_que_pasa():
    texto = resumen_de_pase(
        motivo="menu_pide_persona",
        nombre="Ana",
        marca="Marca de ensayo",
        ultimo="Quiero hablar con alguien por favor",
    )
    l1, l2, l3 = _lineas(texto)
    assert "Ana" in l1 and "Marca de ensayo" in l1
    assert "Quiero hablar con alguien por favor" in l2
    assert MOTIVOS["menu_pide_persona"].texto.lower() in l3.lower()


def test_con_resumen_del_agente_se_parte_en_frases_y_reemplaza_las_dos_ultimas_lineas():
    texto = resumen_de_pase(
        motivo="pidio_persona",
        nombre="Ana",
        marca=None,
        ultimo="hola",
        resumen_agente="Quiere el precio del taller. Pide que la llamen hoy. Tercera frase sobrante.",
    )
    l1, l2, l3 = _lineas(texto)
    assert l1.startswith("Ana")
    assert l2 == "Quiere el precio del taller."
    assert l3 == "Pide que la llamen hoy."


def test_si_el_agente_trae_una_sola_frase_la_tercera_linea_es_la_del_codigo():
    texto = resumen_de_pase(
        motivo="pidio_persona", nombre="Ana", marca=None, ultimo="hola", resumen_agente="Quiere el precio."
    )
    assert _lineas(texto)[1] == "Quiere el precio."
    assert MOTIVOS["pidio_persona"].texto.lower() in _lineas(texto)[2].lower()


def test_un_resumen_delicado_o_vacio_del_agente_se_ignora_y_usa_el_del_codigo():
    sin_agente = resumen_de_pase(motivo="respaldo", nombre="Ana", marca=None, ultimo="hola")
    for malo in ("Tiene cáncer y quiere hablar.", "", "   "):
        assert (
            resumen_de_pase(motivo="respaldo", nombre="Ana", marca=None, ultimo="hola", resumen_agente=malo)
            == sin_agente
        )


def test_el_ultimo_mensaje_delicado_no_se_copia():
    texto = resumen_de_pase(motivo="delicado", nombre="Ana", marca=None, ultimo="Tengo cáncer")
    assert "cáncer" not in texto.lower()


def test_clasificar_lleva_el_motivo_crudo_a_la_lista_cerrada():
    assert clasificar("menu_pide_persona") == "menu_pide_persona"
    assert clasificar("agente_pase:pidio_persona") == "pidio_persona"
    assert clasificar("agente_pase:inventado") == "respaldo"
    assert clasificar("accion_reclamo") == "reclamo"
    assert clasificar("accion_persona") == "menu_pide_persona"
    assert clasificar("cita:sin_horarios") == "cita_sin_horarios"
    assert clasificar("red_generico_sin_dato") == "sin_dato"
    assert clasificar("sin_fuente_verificable") == "sin_dato"
    assert clasificar("cosa_nunca_vista") == "otro"
    assert clasificar("") == "otro"
