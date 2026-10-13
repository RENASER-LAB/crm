"""T041: reserva atómica entre workers, alertas 80/100 %, detención, circuito y proveedor apagado."""

from concurrent.futures import ThreadPoolExecutor
from datetime import timedelta
from decimal import Decimal

import pytest
from conftest import entrada
from pydantic_ai.models.test import TestModel

from renaser_conversacion.agentes.coordinador import Coordinador, MotorFake, MotorPydantic
from renaser_conversacion.dominio.modelos import ErrorDominio, Propuesta, ahora
from renaser_conversacion.dominio.presupuesto import Consumo, Presupuestos
from renaser_conversacion.workers.turnos import Turnos


@pytest.fixture
def presupuestos(almacen):
    return Presupuestos(almacen, fallos_circuito=3, abierto_s=60)


def configurar(presupuestos, ambito, limite="1.0", recurso="modelo", **kw):
    return presupuestos.configurar(
        ambito,
        recurso,
        ahora() - timedelta(days=1),
        ahora() + timedelta(days=30),
        Decimal(limite),
        "administrador-demo",
        **kw,
    )


def fila(almacen, tabla="presupuesto"):
    with almacen.conexion() as conn:
        return conn.execute(f"SELECT * FROM {tabla} ORDER BY created_at DESC LIMIT 1").fetchone()


def alertas(almacen):
    with almacen.conexion() as conn:
        return [r["umbral"] for r in conn.execute("SELECT umbral FROM alerta_presupuesto ORDER BY umbral")]


def test_sin_presupuesto_vigente_el_proveedor_queda_apagado(presupuestos):
    with pytest.raises(ErrorDominio) as error:
        presupuestos.reservar("renaser-demo", "modelo", "r1", Decimal("0.01"))
    assert error.value.code == "proveedor_sin_presupuesto"


def test_reserva_concurrente_nunca_supera_el_limite_y_detiene_al_100(almacen, presupuestos):
    configurar(presupuestos, "renaser-demo", "1.0")

    def intentar(i):
        try:
            return presupuestos.reservar("renaser-demo", "modelo", f"r{i}", Decimal("0.1"), tokens=10)
        except ErrorDominio as error:
            return error.code

    with ThreadPoolExecutor(max_workers=8) as pool:
        resultados = list(pool.map(intentar, range(25)))
    aceptadas = [r for r in resultados if isinstance(r, dict)]
    assert len(aceptadas) == 10
    assert set(r for r in resultados if isinstance(r, str)) == {"presupuesto_agotado"}
    p = fila(almacen)
    assert p["costo_reservado"] == Decimal("1.0") and p["llamadas"] == 10 and p["detenido"]
    assert alertas(almacen) == [80, 100]


def test_confirmar_libera_diferencia_y_costo_desconocido_imputa_la_reserva(almacen, presupuestos):
    configurar(presupuestos, "renaser-demo", "1.0")
    a = presupuestos.reservar("renaser-demo", "modelo", "a", Decimal("0.3"), tokens=300)
    b = presupuestos.reservar("renaser-demo", "modelo", "b", Decimal("0.3"), tokens=300)
    c = presupuestos.reservar("renaser-demo", "modelo", "c", Decimal("0.2"), tokens=200)
    assert presupuestos.confirmar(a, Consumo(tokens=100, costo=Decimal("0.1")))
    assert not presupuestos.confirmar(a, Consumo(tokens=100, costo=Decimal("0.1")))
    assert presupuestos.confirmar(b, Consumo(tokens=None, costo=None))
    assert presupuestos.liberar(c)
    p = fila(almacen)
    assert p["costo_consumido"] == Decimal("0.4") and p["costo_reservado"] == 0
    assert p["tokens_consumidos"] == 400 and p["llamadas"] == 2
    with almacen.conexion() as conn:
        b_real = conn.execute("SELECT * FROM reserva_presupuesto WHERE referencia='b'").fetchone()
    assert b_real["estado"] == "CONFIRMADA" and b_real["costo_real"] is None


def test_reserva_idempotente_por_referencia(presupuestos):
    configurar(presupuestos, "renaser-demo", "1.0")
    r = presupuestos.reservar("renaser-demo", "modelo", "turno:1", Decimal("0.1"))
    assert presupuestos.reservar("renaser-demo", "modelo", "turno:1", Decimal("0.1"))["id"] == r["id"]
    with pytest.raises(ErrorDominio) as error:
        presupuestos.reservar("renaser-demo", "modelo", "turno:1", Decimal("0.2"))
    assert error.value.code == "idempotencia_conflicto"


def test_reserva_abandonada_vence_y_se_imputa(almacen, presupuestos):
    configurar(presupuestos, "renaser-demo", "1.0")
    presupuestos.reservar("renaser-demo", "modelo", "caido", Decimal("0.85"), vigencia_s=0)
    assert presupuestos.vencer_reservas() == 1
    p = fila(almacen)
    assert p["costo_consumido"] == Decimal("0.85") and p["costo_reservado"] == 0
    assert alertas(almacen) == [80]


def test_limites_de_tokens_y_llamadas(almacen, presupuestos):
    configurar(presupuestos, "renaser-demo", "100", limite_tokens=1000, limite_llamadas=2)
    presupuestos.reservar("renaser-demo", "modelo", "t1", Decimal("0.01"), tokens=900)
    with pytest.raises(ErrorDominio):
        presupuestos.reservar("renaser-demo", "modelo", "t2", Decimal("0.01"), tokens=200)
    assert fila(almacen)["detenido"]


def test_circuito_abre_tras_fallos_y_permite_una_sola_prueba(almacen, presupuestos):
    configurar(presupuestos, "renaser-demo", "10")
    for _ in range(3):
        presupuestos.registrar_resultado("renaser-demo", "modelo", False)
    # La fila del circuito se crea en la primera reserva; los fallos previos se cuentan después.
    presupuestos.reservar("renaser-demo", "modelo", "p0", Decimal("0.01"))
    for _ in range(3):
        presupuestos.registrar_resultado("renaser-demo", "modelo", False)
    with pytest.raises(ErrorDominio) as error:
        presupuestos.reservar("renaser-demo", "modelo", "p1", Decimal("0.01"))
    assert error.value.code == "circuito_abierto" and error.value.retryable
    with almacen.conexion() as conn:
        conn.execute(
            """UPDATE circuito_proveedor SET abierto_hasta=now()-interval '1 second',
            revision=revision+1"""
        )
    presupuestos.reservar("renaser-demo", "modelo", "prueba", Decimal("0.01"))
    assert fila(almacen, "circuito_proveedor")["estado"] == "SEMIABIERTO"
    with pytest.raises(ErrorDominio):
        presupuestos.reservar("renaser-demo", "modelo", "p2", Decimal("0.01"))
    presupuestos.registrar_resultado("renaser-demo", "modelo", True)
    assert fila(almacen, "circuito_proveedor")["estado"] == "CERRADO"
    presupuestos.reservar("renaser-demo", "modelo", "p3", Decimal("0.01"))


class MotorMedido:
    """Doble de un proveedor con costo; no llama a ninguna red."""

    nombre = "proveedor-medido-ficticio"
    requiere_presupuesto = True

    def __init__(self, tokens=120):
        self.tokens = tokens
        self.llamadas = 0

    async def proponer_con_uso(self, contexto):
        self.llamadas += 1
        return await MotorFake().proponer(contexto), self.tokens


@pytest.mark.asyncio
async def test_modelo_con_costo_sin_presupuesto_no_se_llama(almacen, cuenta, faq):
    motor = MotorMedido()
    almacen.ingresar([entrada()])
    assert await Turnos(almacen, Coordinador(almacen.settings, motor)).una_vez()
    assert motor.llamadas == 0
    with almacen.conexion() as conn:
        assert conn.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "AUTOMATICA"
        assert (
            conn.execute("SELECT motivo FROM ejecucion_ia").fetchone()["motivo"]
            == "menu_no_lo_se: proveedor_sin_presupuesto"
        )


@pytest.mark.asyncio
async def test_modelo_con_presupuesto_registra_tokens_y_costo_y_se_detiene_al_agotarse(
    almacen, cuenta, faq, presupuestos
):
    almacen.settings = almacen.settings.model_copy(
        update={"model_precio_1k_tokens": Decimal("0.5"), "model_token_limit": 1000}
    )
    configurar(presupuestos, cuenta["ambito"], "0.9")
    motor = MotorMedido(tokens=120)
    coordinador = Coordinador(almacen.settings, motor, presupuestos)
    almacen.ingresar([entrada()])
    assert await Turnos(almacen, coordinador).una_vez()
    with almacen.conexion() as conn:
        e = conn.execute("SELECT tokens,costo,modelo FROM ejecucion_ia").fetchone()
    assert e == {"tokens": 120, "costo": Decimal("0.06"), "modelo": "proveedor-medido-ficticio"}
    assert fila(almacen)["costo_consumido"] == Decimal("0.06")
    # Reserva de 1000 tokens = 0,5; con 0,06 consumido la siguiente aún cabe, la tercera no.
    motor.tokens = None
    almacen.ingresar([entrada("m2", "¿Y el horario?")])
    assert await Turnos(almacen, coordinador).una_vez()
    with almacen.conexion() as conn:
        e = conn.execute("SELECT tokens,costo FROM ejecucion_ia ORDER BY created_at DESC LIMIT 1").fetchone()
    assert e == {"tokens": None, "costo": None}  # desconocido, no cero
    assert fila(almacen)["costo_consumido"] == Decimal("0.56")
    almacen.ingresar([entrada("m3", "¿Horario del sábado?")])
    assert await Turnos(almacen, coordinador).una_vez()
    assert motor.llamadas == 2
    with almacen.conexion() as conn:
        ultima = conn.execute("SELECT motivo FROM ejecucion_ia ORDER BY created_at DESC LIMIT 1").fetchone()
    assert ultima["motivo"] == "menu_no_lo_se: presupuesto_agotado"
    # El saldo (0,34) no cubre la reserva máxima (0,5): se detiene aunque lo consumido sea 62 %.
    assert alertas(almacen) == [100] and fila(almacen)["detenido"]


@pytest.mark.asyncio
async def test_dobles_de_pydantic_ai_no_consumen_presupuesto(almacen):
    motor = MotorPydantic(TestModel(custom_output_args={"respuesta": "texto"}), almacen.settings)
    assert motor.requiere_presupuesto is False
    resultado = await Coordinador(almacen.settings, motor).responder(
        {"entradas": [], "publicaciones": [], "historial": []}
    )
    assert isinstance(resultado, Propuesta) and resultado.motivo != "proveedor_sin_presupuesto"
