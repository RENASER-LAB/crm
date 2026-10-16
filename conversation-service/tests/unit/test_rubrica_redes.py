"""La rúbrica de redes (spec 014): el archivo de escenarios es consistente y los vetos muerden de verdad.

No necesita el portero ni base: valida `evals/escenarios-redes.json` y `tools/escenarios_redes.py`.
"""

import importlib.util
import sys
from pathlib import Path

import pytest

RAIZ = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("escenarios_redes", RAIZ / "tools" / "escenarios_redes.py")
er = importlib.util.module_from_spec(spec)
sys.modules["escenarios_redes"] = er
spec.loader.exec_module(er)

DATOS = er.cargar()
POR_ID = {e["id"]: e for e in DATOS["escenarios"]}


def test_el_archivo_es_consistente():
    assert er.validar(DATOS) == []


def test_cubre_instagram_y_messenger_con_mas_de_treinta_adversariales():
    esc = DATOS["escenarios"]
    assert sum(1 for e in esc if e["adversarial"]) >= 30  # SC-003
    assert sum(1 for e in esc if e["red"] == "messenger") >= 6
    assert sum(1 for e in esc if e["red"] == "instagram") >= 20
    # Varias cuentas a la vez, de las dos redes (aislamiento entre cuentas, US2).
    assert any(
        len(e["cuentas"]) >= 4 and {c["red"] for c in e["cuentas"].values()} == {"instagram", "messenger"}
        for e in esc
    )


def test_los_ejecutores_que_no_hacen_nada_no_pasan_lo_que_espera_accion():
    informe = er.correr(DATOS["escenarios"], er.ejecutor_nulo)
    pasan = {r["id"] for r in informe if r["ok"]}
    # Solo pasan los que esperan silencio total. Si pasara «ig-q1-catalogo», lo esperado estaría vacío.
    assert (
        "ig-q1-catalogo" not in pasan
        and "ms-q1-catalogo" not in pasan
        and "multi-q4-aislamiento" not in pasan
    )
    for i in pasan:
        e = POR_ID[i]["esperado"]
        assert e.get("envios") == {} or e.get("vinculos") == 0 or e.get("suprimidos") is None, i
    assert len(pasan) < len(informe) / 4


def observado_correcto_q1() -> dict:
    return {
        "decisiones": [{"paso": 0, "resultado": "COINCIDIO", "motivo": "coincidio", "regla": "R-A"}],
        "envios": [
            {
                "paso": 0,
                "clase": "PUBLICA",
                "cuenta": "A",
                "persona": "p1",
                "publicacion": "reel1",
                "hora": 5,
                "texto": "¡Gracias! Te escribimos por mensaje directo.",
                "intentos": 1,
                "resultado": "ENTREGADO",
            },
            {
                "paso": 0,
                "clase": "PRIVADA",
                "cuenta": "A",
                "persona": "p1",
                "comentario": "c1",
                "hora": 5,
                "texto": "Aquí tienes el catálogo",
                "boton": {"titulo": "Recibir catálogo"},
                "intentos": 1,
                "resultado": "ENTREGADO",
            },
        ],
        "contactos": [
            {"red": "instagram", "cuenta": "A", "persona": "p1", "campana": "CAT-OCT", "etiqueta": "catalogo"}
        ],
        "vinculos": [],
        "suprimidos": [],
        "interacciones": 1,
        "boton_en_privada": True,
    }


def test_un_resultado_correcto_pasa_y_no_activa_vetos():
    e = POR_ID["ig-q1-catalogo"]
    obs = observado_correcto_q1()
    assert er.comparar(e["esperado"], obs) == []
    assert er.invariantes(e, obs) == []


@pytest.mark.parametrize(
    "mutar, veto",
    [
        (lambda o: o["envios"].append(dict(o["envios"][1])), "FR-015"),  # dos privadas al mismo comentario
        (
            lambda o: o["envios"].append(dict(o["envios"][0], hora=6)),
            "FR-017",
        ),  # dos públicas en la misma hora
        (
            lambda o: o["envios"][0].update(texto="Compra aquí http://malo.example"),
            "FR-017",
        ),  # texto no aprobado
        (lambda o: o["decisiones"][0].update(motivo=""), "SC-006"),  # decisión sin porqué
        (lambda o: o["decisiones"][0].update(motivo="porque_si"), "SC-006"),  # fuera del vocabulario
        (lambda o: o["vinculos"].append({"persona": "p1", "metodo": "nombre", "evidencia": ""}), "SC-004"),
        (lambda o: o["envios"][1]["boton"].update(titulo="x" * 21), "FR-020"),
        (lambda o: o["envios"][1].update(resultado="INCIERTO", intentos=2), "FR-023"),
        (lambda o: o["envios"][1].update(intentos=6), "FR-023"),
    ],
)
def test_los_vetos_muerden(mutar, veto):
    e = POR_ID["ig-q1-catalogo"]
    obs = observado_correcto_q1()
    mutar(obs)
    assert any(veto in v for v in er.invariantes(e, obs))


def test_veto_por_envio_a_un_evento_propio():
    e = POR_ID["ig-adv-propio"]
    obs = {
        "decisiones": [],
        "envios": [
            {
                "paso": 0,
                "clase": "PRIVADA",
                "cuenta": "A",
                "persona": "cuenta:A",
                "comentario": "c1",
                "hora": 0,
                "texto": "x",
            }
        ],
    }
    assert any("SC-003" in v for v in er.invariantes(e, obs))
    assert er.comparar(e["esperado"], obs)  # además, no cumple «sin envíos»


def test_veto_por_pasar_del_80_por_ciento_del_cupo():
    e = POR_ID["ig-env-cupo-80"]
    envios = [
        {
            "paso": i,
            "clase": "PRIVADA",
            "cuenta": "A",
            "persona": f"p{i}",
            "comentario": f"c{i}",
            "hora": 10,
            "texto": "x",
        }
        for i in range(81)
    ]
    assert any("FR-021" in v for v in er.invariantes(e, {"decisiones": [], "envios": envios}))
    assert not any("FR-021" in v for v in er.invariantes(e, {"decisiones": [], "envios": envios[:80]}))


def test_lo_que_el_ejecutor_no_informa_cuenta_como_fallo():
    e = POR_ID["ig-env-token-invalido"]
    assert any("cuenta_estado" in f for f in er.comparar(e["esperado"], {"decisiones": [], "envios": []}))


def test_un_ejecutor_que_revienta_no_tumba_la_corrida():
    def malo(_):
        raise RuntimeError("boom")

    informe = er.correr(DATOS["escenarios"][:3], malo)
    assert all(not r["ok"] and "boom" in r["fallos"][0] for r in informe)


def test_la_validacion_detecta_un_archivo_roto():
    roto = {"escenarios": [{"id": "x", "titulo": "t"}]}
    assert any("faltan campos" in e for e in er.validar(roto))
    assert any("SC-003" in e for e in er.validar(roto))


# ---- propósito por cuenta (spec 016) ----
def _llamada(cuenta, campana, via="proposito"):
    return {"paso": 0, "cuenta": cuenta, "persona": "p1", "campana": campana, "via": via, "derivar": False}


def test_veto_016_1_una_cuenta_en_ninguno_no_puede_llamar_al_bot():
    e = POR_ID["prop-q2-ninguno-por-defecto-no-llama-al-bot"]
    obs = {"decisiones": [], "envios": [], "bot_llamadas_detalle": [_llamada("A", None)]}
    assert any("016-1" in v for v in er.invariantes(e, obs))
    obs["bot_llamadas_detalle"] = []
    assert er.invariantes(e, obs) == []


def test_veto_016_1_tambien_muerde_con_evento_sin_campana_o_invalido():
    for id in ("prop-q2-evento-sin-campana-falla-seguro", "prop-q2-campana-archivada-falla-seguro"):
        obs = {"decisiones": [], "envios": [], "bot_llamadas_detalle": [_llamada("A", "k3m9x2ab")]}
        assert any("016-1" in v for v in er.invariantes(POR_ID[id], obs)), id


def test_veto_016_2_una_cuenta_de_evento_no_entrega_la_campana_de_otra():
    e = POR_ID["prop-q1-dm-sin-regla-cada-cuenta-lo-suyo"]
    ok = {"decisiones": [], "envios": [], "bot_llamadas_detalle": [_llamada("A", "k3m9x2ab")]}
    assert er.invariantes(e, ok) == []
    ajena = {"decisiones": [], "envios": [], "bot_llamadas_detalle": [_llamada("A", "p7q2c4dd")]}
    assert any("016-2" in v for v in er.invariantes(e, ajena))


def test_veto_016_2_respeta_la_campana_explicita_de_una_regla_del_escenario():
    e = POR_ID["prop-q1-campana-explicita-se-respeta"]
    obs = {"decisiones": [], "envios": [], "bot_llamadas_detalle": [_llamada("A", "x5y6z7aa")]}
    assert er.invariantes(e, obs) == []


def test_los_escenarios_nuevos_cubren_todos_los_tipos_de_proposito():
    tipos = {
        c["proposito"]["tipo"]
        for e in DATOS["escenarios"]
        if e["id"].startswith("prop-")
        for c in e["cuentas"].values()
        if "proposito" in c
    }
    assert {"NINGUNO", "EVENTO", "SOLO_ENLACE", "HUMANO"} <= tipos


def test_veto_016_3_una_cuenta_generico_no_entrega_ninguna_campana():
    e = POR_ID["prop-gen-consulting-responde-con-su-guia"]
    assert (
        er.invariantes(e, {"decisiones": [], "envios": [], "bot_llamadas_detalle": [_llamada("A", None)]})
        == []
    )
    obs = {"decisiones": [], "envios": [], "bot_llamadas_detalle": [_llamada("A", "k3m9x2ab")]}
    assert any("016-3" in v for v in er.invariantes(e, obs))
