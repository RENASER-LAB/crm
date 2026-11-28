"""B-09 (spec 043, FR-10, FR-12): un paso de texto con A/B guarda su variante junto al envío."""

import pytest
from flujos_util import (
    MIN,
    H,
    calendario_abierto,
    estados,
    lima,
    plantillas,
    salidas,
)
from pydantic import ValidationError
from recorridos_util import Mundo
from test_flujos_recorrido import disparado
from test_flujos_recorrido import en as flujos_en
from test_seguimiento_no_responde import arrancar, con_seguimiento
from test_seguimiento_no_responde import en as seguimiento_en
from test_seguimiento_no_responde import salidas as salidas_seguimiento

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.dominio.contrato_flujos import EnviarTexto
from renaser_conversacion.dominio.contratos import PasoSeguimiento
from renaser_conversacion.dominio.experimento import clave_experimento
from renaser_conversacion.settings import Settings

DOS = ["Hola, ¿te cuento del taller?", "¡Hola! Tenemos un taller para ti."]
AB = {"tipo": "ENVIAR_TEXTO", "variantes": DOS, "ab": True}
ESPERA = {"tipo": "ESPERAR", "minutos": 15}


@pytest.fixture
def mundo(almacen, cuenta):
    return Mundo(almacen, cuenta, coordinador=Coordinador(Settings(_env_file=None, environment="test")))


@pytest.fixture
def listo(almacen, cuenta):
    plantillas(almacen, cuenta, "recordatorio_evento", "invitacion_evento", "ultimo_aviso_evento")
    calendario_abierto(almacen, cuenta)


def campana_de(almacen) -> str:
    with almacen.conexion() as conn:
        return str(conn.execute("SELECT campana_id FROM recorrido").fetchone()["campana_id"])


def registrados(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM experimento_envio ORDER BY enviado_en").fetchall()


def test_ab_exige_exactamente_dos_variantes_en_los_dos_contratos():
    EnviarTexto.model_validate(AB)
    with pytest.raises(ValidationError):
        EnviarTexto.model_validate(AB | {"variantes": DOS + ["¡Qué tal!"]})
    with pytest.raises(ValidationError):
        EnviarTexto.model_validate(AB | {"variantes": DOS[:1]})
    PasoSeguimiento.model_validate({"tras_minutos": 15, "tipo": "TEXTO", "variantes": DOS, "ab": True})
    with pytest.raises(ValidationError):
        PasoSeguimiento.model_validate(
            {"tras_minutos": 15, "tipo": "TEXTO", "variantes": DOS + ["otra"], "ab": True}
        )
    with pytest.raises(ValidationError):
        PasoSeguimiento.model_validate(
            {"tras_minutos": 15, "tipo": "PLANTILLA", "plantilla": "x", "ab": True}
        )


def test_sin_ab_el_contrato_es_el_de_siempre():
    assert EnviarTexto.model_validate({"tipo": "ENVIAR_TEXTO", "variantes": DOS + ["tres"]}).ab is False


async def test_un_paso_de_flujo_con_ab_guarda_la_variante_junto_al_envio(mundo, almacen, listo):
    t0 = lima(h=10)
    w = await disparado(mundo, [ESPERA, AB], t0)
    flujos_en(w, t0 + 20 * MIN)
    [envio] = salidas(almacen)
    [fila] = registrados(almacen)
    assert envio["contenido"]["body"] == DOS[fila["variante"]]
    assert fila["envio_id"] == envio["id"] and fila["entregado_en"] is None
    # el paso es el índice de primer nivel: la espera cuenta
    assert fila["experimento"] == clave_experimento(campana_de(almacen), "gracias", "1", DOS)
    assert fila["interlocutor"] == "51999999001"
    flujos_en(w, t0 + 25 * H)  # repetir no duplica ni el envío ni la fila
    assert len(salidas(almacen)) == 1 and len(registrados(almacen)) == 1


async def test_un_paso_sin_ab_se_envia_exactamente_como_hoy(mundo, almacen, listo):
    t0 = lima(h=10)
    w = await disparado(mundo, [ESPERA, {"tipo": "ENVIAR_TEXTO", "variantes": DOS}], t0)
    flujos_en(w, t0 + 20 * MIN)
    assert estados(almacen) == [(0, "ENVIADO", None)]
    assert len(salidas(almacen)) == 1 and registrados(almacen) == []


async def test_si_el_envio_no_sale_no_queda_registro(mundo, almacen, cuenta):
    plantillas(almacen, cuenta, "recordatorio_evento")  # sin calendario abierto: a las 22 h no sale
    t0 = lima(h=22)
    w = await disparado(mundo, [ESPERA, AB], t0)
    flujos_en(w, t0 + 20 * MIN)
    assert salidas(almacen) == [] and registrados(almacen) == []


async def test_un_paso_de_seguimiento_con_ab_tambien(mundo, almacen, listo):
    paso = {"tras_minutos": 15, "tipo": "TEXTO", "variantes": DOS, "ab": True}
    t0 = lima(h=10)
    w = await arrancar(mundo, con_seguimiento([paso]), t0)
    seguimiento_en(w, t0 + MIN)
    seguimiento_en(w, t0 + 16 * MIN)
    [envio] = salidas_seguimiento(almacen)
    [fila] = registrados(almacen)
    assert envio["contenido"]["body"] == DOS[fila["variante"]]
    assert fila["experimento"] == clave_experimento(campana_de(almacen), "seguimiento", "0", DOS)
