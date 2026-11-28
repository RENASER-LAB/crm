"""B-03 (spec 039, R4): el contrato de `flujos` del recorrido, una prueba por regla de FR-22."""

from copy import deepcopy

import pytest
from pydantic import ValidationError
from recorridos_util import gratuita, pagada

from renaser_conversacion.dominio import contrato_flujos, recorridos
from renaser_conversacion.dominio.contratos import DefinicionRecorrido
from renaser_conversacion.dominio.modelos import digest

TEXTO = {"tipo": "ENVIAR_TEXTO", "variantes": ["{nombre}, gracias por inscribirte a {{evento}}."]}
PLANTILLA = {"tipo": "ENVIAR_PLANTILLA", "plantilla": "recordatorio_evento"}


def flujo(pasos=None, disparador="INSCRIPCION_CONFIRMADA", **extra):
    if pasos is None:
        pasos = [
            {"tipo": "ESPERAR", "minutos": 15},
            {"tipo": "CONDICION", "condicion": "RESPONDIO", "si": [TEXTO], "no": [PLANTILLA]},
        ]
    return {"id": "gracias", "nombre": "Gracias", "disparador": {"tipo": disparador}, "pasos": pasos} | extra


def con(definicion, *flujos):
    return deepcopy(definicion) | {"flujos": list(flujos)}


def rechaza(definicion, parte):
    with pytest.raises(ValidationError, match=parte):
        DefinicionRecorrido.model_validate(definicion)


def test_un_flujo_valido_nace_apagado_y_con_sus_dos_ramas():
    d = DefinicionRecorrido.model_validate(con(gratuita(), flujo()))
    [f] = d.flujos
    assert f.activo is False
    assert f.pasos[1].si[0].tipo == "ENVIAR_TEXTO" and f.pasos[1].no[0].plantilla == "recordatorio_evento"


def test_una_definicion_sin_flujos_es_la_de_siempre_y_su_huella_no_cambia():
    for definicion in (gratuita(), pagada()):
        antes = digest(definicion)
        assert DefinicionRecorrido.model_validate(definicion).flujos is None
        assert digest(definicion) == antes  # la huella se calcula sobre lo publicado, no sobre el modelo


def test_los_marcadores_de_los_flujos_son_los_del_bot():
    assert contrato_flujos.MARCADORES == recorridos.MARCADORES


@pytest.mark.parametrize(
    ("definicion", "parte"),
    [
        (con(gratuita(), flujo(pasos=[])), "at least 1"),  # flujo sin pasos
        (con(gratuita(), flujo(pasos=[{"tipo": "ESPERAR", "minutos": 15}])), "ninguna acción"),
        (con(gratuita(), flujo([{"tipo": "ESPERAR", "minutos": 14}, TEXTO])), "greater than or equal to 15"),
        (
            con(gratuita(), flujo([{"tipo": "ESPERAR", "minutos": 10081}, TEXTO])),
            "less than or equal to 10080",
        ),
        (
            con(  # una condición dentro de otra
                gratuita(),
                flujo(
                    [
                        {
                            "tipo": "CONDICION",
                            "condicion": "RESPONDIO",
                            "si": [{"tipo": "CONDICION", "condicion": "RESPONDIO", "si": [TEXTO]}],
                        }
                    ]
                ),
            ),
            "CONDICION",
        ),
        (con(gratuita(), flujo(disparador="PAGO_CONFIRMADO")), "no corresponde a un recorrido gratuito"),
        (con(pagada(), flujo(disparador="INSCRIPCION_CONFIRMADA")), "no corresponde a un recorrido pagado"),
        (con(gratuita(), flujo([{"tipo": "ENVIAR_PASO", "paso": "fantasma"}])), "paso que no existe"),
        (con(gratuita(), flujo([{"tipo": "MARCAR_ETAPA", "etapa": "INVENTADA"}])), "etapa que no existe"),
        (
            con(  # 7 días + 7 días y 15 minutos por la rama larga: pasa de los 14 días
                gratuita(),
                flujo(
                    [
                        {"tipo": "ESPERAR", "minutos": 10080},
                        {
                            "tipo": "CONDICION",
                            "condicion": "RESPONDIO",
                            "si": [
                                {"tipo": "ESPERAR", "minutos": 10080},
                                {"tipo": "ESPERAR", "minutos": 15},
                                TEXTO,
                            ],
                        },
                    ]
                ),
            ),
            "14 días",
        ),
        (
            con(gratuita(), flujo([{"tipo": "ENVIAR_TEXTO", "variantes": ["Hola {{inventado}}"]}])),
            "Variables permitidas",
        ),
        (
            con(gratuita(), flujo([{"tipo": "ENVIAR_TEXTO", "variantes": ["Hola {persona}"]}])),
            "Variables permitidas",
        ),
        (con(gratuita(), flujo([TEXTO] * 11)), "10 pasos"),
        (con(gratuita(), *[flujo(id=f"f{i}") for i in range(6)]), "5 flujos"),
        (con(gratuita(), flujo(id="a"), flujo(id="a")), "distintos"),
        (con(gratuita(), flujo(extra_desconocido=1)), "extra_desconocido"),
    ],
)
def test_lo_que_el_contrato_rechaza(definicion, parte):
    rechaza(definicion, parte)


def test_los_diez_pasos_se_cuentan_con_las_dos_ramas_y_la_condicion():
    rama = [TEXTO] * 4
    ok = flujo([{"tipo": "CONDICION", "condicion": "RESPONDIO", "si": rama, "no": rama}, TEXTO])  # 1+4+4+1
    DefinicionRecorrido.model_validate(con(gratuita(), ok))
    de_mas = flujo([{"tipo": "CONDICION", "condicion": "RESPONDIO", "si": rama, "no": rama + [TEXTO]}, TEXTO])
    rechaza(con(gratuita(), de_mas), "10 pasos")


def test_los_catorce_dias_se_miden_por_el_camino_mas_largo_y_catorce_justos_valen():
    justo = flujo(
        [
            {"tipo": "ESPERAR", "minutos": 10080},
            {
                "tipo": "CONDICION",
                "condicion": "RESPONDIO",
                "si": [{"tipo": "ESPERAR", "minutos": 10080}, TEXTO],
                "no": [{"tipo": "ESPERAR", "minutos": 15}, TEXTO],
            },
        ]
    )
    DefinicionRecorrido.model_validate(con(gratuita(), justo))


def test_el_paso_y_la_etapa_existentes_valen():
    f = flujo(
        [{"tipo": "ENVIAR_PASO", "paso": "detalles"}, {"tipo": "MARCAR_ETAPA", "etapa": "CONFIRMACION"}]
    )
    DefinicionRecorrido.model_validate(con(gratuita(), f))
