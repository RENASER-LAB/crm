"""El ResolutorDeFlujo (spec 016): los mismos casos que pasa el espejo de Java, más lo propio de Python."""

import json
from pathlib import Path

import pytest

from renaser_conversacion.dominio.campanas import campana_de_la_cuenta, recortar_a_campana
from renaser_conversacion.portero.dominio import proposito as pr
from renaser_conversacion.portero.dominio.tipos import Regla
from renaser_conversacion.portero.workers.propositos import ESTRATEGIAS

CASOS = Path(__file__).resolve().parents[3] / "specs/016-proposito-por-cuenta/contracts/resolucion-casos.json"
CASOS_COMPARTIDOS = json.loads(CASOS.read_text())["casos"]


def cuenta_de(c: dict) -> pr.CuentaProposito:
    return pr.CuentaProposito(tipo=c["tipo"], valido=c["valido"], campana=c["campana"])


@pytest.mark.parametrize("caso", CASOS_COMPARTIDOS, ids=[c["id"] for c in CASOS_COMPARTIDOS])
def test_casos_compartidos_con_java(caso):
    cuenta, r, esperado = cuenta_de(caso["cuenta"]), caso["regla"], caso["esperado"]
    if r is None:
        flujo = pr.flujo_de_cuenta(cuenta)
    else:
        regla = pr.ReglaCampana(r["campana_modo"], r["campana"])
        efectiva = pr.campana_efectiva(regla, cuenta)
        if esperado["campana"] is None:
            assert efectiva is None
        else:
            assert (efectiva.codigo, efectiva.origen) == (
                esperado["campana"]["codigo"],
                esperado["campana"]["origen"],
            )
        flujo = pr.flujo_tras_regla(regla, cuenta)
    f = esperado["flujo"]
    assert (flujo.tipo, flujo.campana, flujo.origen) == (f["tipo"], f["campana"], f["origen"])


def test_hay_casos_suficientes_y_cubren_todos_los_tipos():
    assert len(CASOS_COMPARTIDOS) >= 25
    tipos = {c["cuenta"]["tipo"].upper() for c in CASOS_COMPARTIDOS}
    assert pr.TIPOS <= tipos


def test_todo_ninguno_trae_el_porque_en_llano():
    assert "propósito" in pr.flujo_de_cuenta(None).motivo
    assert "no se reconoce" in pr.flujo_de_cuenta(pr.CuentaProposito("RARO")).motivo
    assert (
        "archivada"
        in pr.flujo_de_cuenta(pr.CuentaProposito("EVENTO", False, "k", "La campaña está archivada.")).motivo
    )
    assert "no tiene campaña" in pr.flujo_de_cuenta(pr.CuentaProposito("EVENTO", True, None)).motivo
    assert pr.flujo_de_cuenta(pr.CuentaProposito("EVENTO", True, "k3m9x2ab")).motivo is None


def test_el_registro_cae_en_ninguno_para_un_tipo_sin_estrategia():
    assert ESTRATEGIAS.obtener("INVENTADO").tipo == pr.NINGUNO
    assert {pr.NINGUNO, pr.EVENTO, pr.SOLO_ENLACE, pr.HUMANO} <= ESTRATEGIAS.tipos()


def test_cuenta_de_fila_lee_las_columnas_de_la_migracion_024():
    fila = {
        "proposito": "GENERICO",
        "proposito_valido": True,
        "proposito_campana_codigo": None,
        "proposito_guia": "Asesoría para empresas.",
        "proposito_preguntas": [
            {"pregunta": "¿Atienden pymes?", "respuesta": "Sí."},
            {"pregunta": "", "respuesta": "x"},
        ],
    }
    c = pr.cuenta_de_fila(fila)
    assert c.tipo == "GENERICO" and c.guia == "Asesoría para empresas."
    assert c.preguntas == (("¿Atienden pymes?", "Sí."),)
    assert pr.flujo_de_cuenta(pr.cuenta_de_fila({})).tipo == pr.NINGUNO


def test_las_reglas_heredan_la_campana_de_cada_cuenta():
    reglas = [
        Regla(id="r-cuenta", disparador="CUALQUIER_DM", campana_modo="CUENTA"),
        Regla(
            id="r-explicita", disparador="CUALQUIER_DM", campana_modo="EXPLICITA", campana_codigo="p7q2c4dd"
        ),
        Regla(id="r-ninguna", disparador="CUALQUIER_DM", campana_modo="NINGUNA", campana_codigo="zzzzzzzz"),
    ]
    a = pr.CuentaProposito(pr.EVENTO, True, "k3m9x2ab")
    b = pr.CuentaProposito(pr.EVENTO, True, "c4d5e6fg")
    ninguna = pr.CuentaProposito(pr.NINGUNO)
    por_a = {r.id: r.campana_codigo for r in pr.reglas_con_campana_efectiva(reglas, a)}
    por_b = {r.id: r.campana_codigo for r in pr.reglas_con_campana_efectiva(reglas, b)}
    por_n = {r.id: r.campana_codigo for r in pr.reglas_con_campana_efectiva(reglas, ninguna)}
    assert por_a == {"r-cuenta": "k3m9x2ab", "r-explicita": "p7q2c4dd", "r-ninguna": None}
    assert por_b == {"r-cuenta": "c4d5e6fg", "r-explicita": "p7q2c4dd", "r-ninguna": None}
    assert por_n == {"r-cuenta": None, "r-explicita": "p7q2c4dd", "r-ninguna": None}


# ---- el recorte de lo publicado a la campaña de la cuenta (lado del bot) ----
def pub(tipo, **facts):
    return {"id": facts.get("id", tipo), "contenido": {"type": tipo, "facts": facts}}


def publicaciones():
    return [
        pub("CAMPANA", campana_id="c1", evento_id="e1", codigo="K3M9X2AB"),
        pub("CAMPANA", campana_id="c2", evento_id="e2", codigo="p7q2c4dd"),
        pub("EVENTO", evento_id="e1", nombre="Taller de Lima"),
        pub("EVENTO", evento_id="e2", nombre="Retiro de Cusco"),
        pub("FAQ", id="faq"),
        pub("GRUPOS", id="grupos"),
    ]


def test_el_turno_se_recorta_a_la_campana_y_su_evento_y_conserva_lo_general():
    turno = {"publicaciones": publicaciones(), "entradas": []}
    recortado = recortar_a_campana(turno, "k3m9x2ab")
    nombres = [p["contenido"]["facts"].get("nombre") for p in recortado["publicaciones"]]
    assert "Retiro de Cusco" not in nombres and "Taller de Lima" in nombres
    assert {p["contenido"]["type"] for p in recortado["publicaciones"]} == {
        "CAMPANA",
        "EVENTO",
        "FAQ",
        "GRUPOS",
    }
    assert len(turno["publicaciones"]) == 6  # el original no se toca


def test_una_campana_que_no_esta_publicada_no_deja_ningun_evento():
    recortado = recortar_a_campana({"publicaciones": publicaciones()}, "zzzzzzzz")
    assert {p["contenido"]["type"] for p in recortado["publicaciones"]} == {"FAQ", "GRUPOS"}


def test_la_campana_de_la_cuenta_sale_del_ultimo_mensaje_y_solo_si_tiene_forma_de_codigo():
    def turno(codigo):
        return {"entradas": [{"contenido": {"campana_codigo": codigo}}]}

    assert campana_de_la_cuenta(turno("K3M9X2AB")) == "k3m9x2ab"
    assert campana_de_la_cuenta(turno("CAT-OCT")) is None
    assert campana_de_la_cuenta(turno(None)) is None
    assert campana_de_la_cuenta({"entradas": []}) is None
