"""Guardarraíl del análisis de contenido (spec 050): funciones puras, sin red ni modelo."""
from __future__ import annotations

import json

import pytest
from pydantic import ValidationError

from event_agent.agents.analisis_contenido import guards
from event_agent.proveedores import Proveedor, RespuestaIA
from event_agent.schemas import AnalisisContenidoRequest

PETICION = {
    "explicacionId": "7b0f9f1e-5a8e-4c43-9d77-0a6f6f3a2b11", "red": "INSTAGRAM", "formato": "FLYER", "cuenta": "@cuenta",
    "desde": "2025-12-14", "hasta": "2026-12-14", "medianas": {"interes": 2.0, "alcance": 150},
    "publicaciones": [
        {"ref": "P1", "grupo": "MEJOR", "fecha": "2026-11-12", "texto": "Último cupo, evento el 20 de enero",
         "cifras": {"interes": 5.0, "vecesLoNormal": 2.5, "alcance": 200, "guardados": 6, "compartidos": 3, "comentarios": 1}},
        {"ref": "P2", "grupo": "PEOR", "fecha": "2026-10-01", "texto": "", "cifras": {"interes": 0.5, "alcance": 400}},
    ],
}


def req(**cambios) -> AnalisisContenidoRequest:
    return AnalisisContenidoRequest.model_validate({**PETICION, **cambios})


def resp(cuerpo, **kw) -> RespuestaIA:
    texto = cuerpo if isinstance(cuerpo, str) else json.dumps(cuerpo, ensure_ascii=False)
    return RespuestaIA(texto=texto, proveedor=Proveedor.SUSCRIPCION, modelo="m", esfuerzo="xhigh", tokens_entrada=10,
                       tokens_salida=20, **kw)


BUENA = {"mejores": [{"texto": "Tienen un interés de 5, 2.5 veces lo normal.", "refs": ["P1"]}],
         "peores": [{"texto": "Llegaron a 400 personas y casi nadie reaccionó.", "refs": ["P2"]}],
         "acciones": [{"texto": "Repetir el estilo de P1 con el cupo a la vista.", "refs": ["P1"]}, {"texto": "Probar un flyer nuevo.", "refs": []}],
         "suposiciones": ["Podría ser que el cupo limitado empuje a guardar."]}


def mala(**cambio):
    return {**BUENA, **cambio}


def test_una_salida_buena_pasa_y_trae_el_uso():
    r = guards.salida(resp(BUENA), req(), 2)
    assert r.disponible and r.motivo is None and r.imagenesVistas == 2
    assert [p.refs for p in r.mejores] == [["P1"]] and r.acciones[1].refs == []
    assert (r.proveedor, r.modelo, r.esfuerzo, r.tokensEntrada, r.tokensSalida) == ("SUSCRIPCION", "m", "xhigh", 10, 20)


def test_acepta_json_con_vallas_y_con_texto_alrededor():
    assert guards.salida(resp("```json\n" + json.dumps(BUENA) + "\n```"), req(), 0).disponible
    assert guards.salida(resp("Aquí va: " + json.dumps(BUENA) + " listo."), req(), 0).disponible


@pytest.mark.parametrize("texto", ["no es json", "[1, 2]", "", "{roto"])
def test_si_no_es_json_es_salida_invalida_con_el_uso(texto):
    r = guards.salida(resp(texto), req(), 1)
    assert (r.disponible, r.motivo, r.proveedor, r.tokensSalida, r.imagenesVistas) == (False, "salida_invalida", "NINGUNO", 20, 1)


@pytest.mark.parametrize("texto", [
    "Llegaron a 999 personas.",              # número inventado
    "Subió 12.5 por ciento.",                # otro inventado
    "Las 7 mejores comparten el cupo.",       # un conteo también es un número
    "Escribe a ventas@renaser.pe.",           # correo
    "Llama al 987 654 321 hoy.",              # teléfono
    "x" * 281,                                # largo
    "   ",                                    # vacío
])
def test_un_punto_que_no_cumple_tumba_la_salida(texto):
    assert not guards.salida(resp(mala(mejores=[{"texto": texto, "refs": ["P1"]}])), req(), 0).disponible
    assert not guards.salida(resp(mala(acciones=[{"texto": texto, "refs": []}])), req(), 0).disponible
    assert not guards.salida(resp(mala(suposiciones=[texto])), req(), 0).disponible


def test_numeros_que_si_se_pueden_citar():
    ok = ("Interés 5 y 2.5 veces lo normal, mediana de 2 e interés de 0.5; alcance 200, 400 y 150; 6 guardados, 3 compartidos y "
          "1 comentario; del 12 de noviembre de 2026; el 20 de enero; periodo 2025.")
    assert guards.salida(resp(mala(mejores=[{"texto": ok[:280], "refs": ["P1"]}])), req(), 0).disponible


def test_las_refs_dentro_del_texto_no_cuentan_como_numeros():
    assert guards.salida(resp(mala(mejores=[{"texto": "La P1 y la P2 se parecen.", "refs": ["P1", "P2"]}])), req(), 0).disponible


def test_un_numero_del_texto_de_una_publicacion_si_vale():
    r = req(publicaciones=[{**PETICION["publicaciones"][0], "texto": "Solo 15 cupos"}, PETICION["publicaciones"][1]])
    assert guards.salida(resp(mala(mejores=[{"texto": "Dice que quedan 15 cupos.", "refs": ["P1"]}])), r, 0).disponible


@pytest.mark.parametrize("refs", [["P9"], ["P3"], ["x"], [1], "P1"])
def test_una_ref_que_no_existe_tumba_la_salida(refs):
    assert not guards.salida(resp(mala(mejores=[{"texto": "Algo.", "refs": refs}])), req(), 0).disponible


def test_mejores_y_peores_exigen_ref_pero_las_acciones_no():
    assert not guards.salida(resp(mala(peores=[{"texto": "Algo.", "refs": []}])), req(), 0).disponible
    assert guards.salida(resp(mala(acciones=[{"texto": "Algo general.", "refs": []}])), req(), 0).disponible


def test_mas_de_tres_puntos_se_recorta_a_tres_y_las_refs_repetidas_se_juntan():
    cuatro = [{"texto": f"Punto {chr(97 + i)}.", "refs": ["P1", "P1"]} for i in range(4)]
    r = guards.salida(resp(mala(acciones=cuatro)), req(), 0)
    assert r.disponible and len(r.acciones) == 3 and r.acciones[0].refs == ["P1"]


def test_sin_nada_de_mejores_ni_de_peores_no_hay_analisis():
    assert not guards.salida(resp({"mejores": [], "peores": [], "acciones": []}), req(), 0).disponible
    assert guards.salida(resp({"mejores": BUENA["mejores"], "peores": []}), req(), 0).disponible


def test_formas_raras_nunca_lanzan():
    for raro in ({"mejores": "x"}, {"mejores": [1]}, {"mejores": [{"texto": 5, "refs": []}]}, {"mejores": BUENA["mejores"], "suposiciones": "x"},
                 {"mejores": BUENA["mejores"], "acciones": {"a": 1}}):
        assert not guards.salida(resp(raro), req(), 0).disponible


def test_la_fecha_cuenta_pero_no_un_dia_que_nadie_envio():
    assert not guards.salida(resp(mala(mejores=[{"texto": "El 28 de febrero.", "refs": ["P1"]}])), req(), 0).disponible


# ---- La petición ----------------------------------------------------------------------------------
def test_el_texto_de_una_publicacion_se_recorta_a_600():
    r = req(publicaciones=[{**PETICION["publicaciones"][0], "texto": "a" * 900}])
    assert len(r.publicaciones[0].texto) == 600


@pytest.mark.parametrize("cambio", [
    {"publicaciones": []},
    {"publicaciones": [{**PETICION["publicaciones"][0], "ref": "P7"}]},
    {"publicaciones": [PETICION["publicaciones"][0]] * 2},
    {"desde": "2026-12-15"},
    {"red": "TIKTOK"},
    {"formato": "AUDIO"},
])
def test_una_entrada_que_no_vale_se_rechaza(cambio):
    with pytest.raises(ValidationError):
        req(**cambio)


def test_mas_de_seis_publicaciones_se_rechaza():
    base = PETICION["publicaciones"][0]
    with pytest.raises(ValidationError):
        req(publicaciones=[{**base, "ref": f"P{i}"} for i in range(1, 8)])
