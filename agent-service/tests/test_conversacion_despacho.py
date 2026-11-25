"""Admisión, cola y pausa por límite (spec 041, A-04): reloj falso, sin dormir. Promedio móvil, `saturado` rápido, cola
máxima 3, FIFO, pausa de 30 min con respuesta inmediata y rearme con una sola petición."""
from __future__ import annotations

import asyncio
import time

import pytest

from event_agent.agents.conversacion.despacho import Despacho
from event_agent.proveedores.base import ErrorIA, Motivo, Proveedor, RespuestaIA

pytestmark = pytest.mark.anyio


@pytest.fixture
def anyio_backend():
    return "asyncio"


class Reloj:
    def __init__(self):
        self.t = 1000.0

    def __call__(self):
        return self.t


class ModeloLento:
    """Cada llamada «dura» `duracion` s del reloj falso: avanza el reloj y cede el paso, sin dormir de verdad."""

    def __init__(self, reloj: Reloj, duracion: float = 8.0, errores: list | None = None, puerta: asyncio.Event | None = None):
        self.reloj, self.duracion, self.errores, self.puerta = reloj, duracion, list(errores or []), puerta
        self.llamadas: list[str] = []
        self.timeouts: list[float] = []

    async def generar(self, sistema, usuario, *, timeout_s):
        self.llamadas.append(usuario)
        self.timeouts.append(timeout_s)
        await asyncio.sleep(0)
        if self.puerta is not None:  # la llamada «sigue en curso» hasta que la prueba abre la puerta
            await self.puerta.wait()
        if self.errores:
            e = self.errores.pop(0)
            if e is not None:
                raise e
        self.reloj.t += self.duracion
        return RespuestaIA(texto="{}", proveedor=Proveedor.SUSCRIPCION, modelo="m")


class Clave:
    hay_clave = True

    def __init__(self):
        self.llamadas = 0

    async def generar(self, sistema, usuario, *, timeout_s):
        self.llamadas += 1
        return RespuestaIA(texto="{}", proveedor=Proveedor.CLAVE_API, modelo="k")


def despacho(modelo, reloj, **kw):
    base = dict(tope_s=18.0, margen_s=1.5, cola_max=3, s_inicial_s=8.0, pausa_limite_s=1800.0, reloj=reloj)
    base.update(kw)
    return Despacho(modelo, **base)


async def test_una_peticion_sola_se_atiende_y_mide_el_servicio():
    reloj = Reloj()
    d = despacho(ModeloLento(reloj, 5.0), reloj)
    r = await d.ejecutar("s", "u")
    assert r.ms_modelo == 5000 and r.ms_cola == 0 and d.s_promedio_s == 5.0
    assert d.estado()["s_promedio_ms"] == 5000 and d.estado()["en_curso"] == 0


async def test_el_promedio_movil_guarda_las_ultimas_20():
    reloj = Reloj()
    modelo = ModeloLento(reloj, 1.0)
    d = despacho(modelo, reloj)
    for _ in range(20):
        await d.ejecutar("s", "u")
    modelo.duracion = 3.0
    for _ in range(20):
        await d.ejecutar("s", "u")
    assert d.s_promedio_s == 3.0


async def test_lo_que_no_cabe_sale_saturado_en_menos_de_100_ms():
    reloj = Reloj()
    puerta = asyncio.Event()
    modelo = ModeloLento(reloj, 8.0, puerta=puerta)
    d = despacho(modelo, reloj)  # S = 8 s: 1 en curso + 1 en cola ya no caben (2 × 8 + 8 = 24 > 16,5)
    primeras = [asyncio.create_task(d.ejecutar("s", f"u{i}")) for i in range(2)]
    for _ in range(3):
        await asyncio.sleep(0)
    inicio = time.perf_counter()
    with pytest.raises(ErrorIA) as e:
        await d.ejecutar("s", "u-rechazada")
    assert e.value.motivo is Motivo.SATURADO and time.perf_counter() - inicio < 0.1
    assert "u-rechazada" not in modelo.llamadas
    puerta.set()
    for t in primeras:
        await t


async def test_con_s_chico_caben_hasta_la_cola_maxima_y_el_resto_es_saturado():
    reloj = Reloj()
    modelo = ModeloLento(reloj, 0.5)
    d = despacho(modelo, reloj, s_inicial_s=0.5, cola_max=3)
    tareas = [asyncio.create_task(d.ejecutar("s", f"u{i}")) for i in range(6)]
    resultados = await asyncio.gather(*tareas, return_exceptions=True)
    atendidas = [r for r in resultados if not isinstance(r, Exception)]
    rechazadas = [r for r in resultados if isinstance(r, ErrorIA)]
    # 1 en curso + 3 en cola = 4 caben; las otras 2 son `saturado`.
    assert len(atendidas) == 4 and len(rechazadas) == 2 and all(r.motivo is Motivo.SATURADO for r in rechazadas)


async def test_la_cola_es_fifo():
    reloj = Reloj()
    modelo = ModeloLento(reloj, 0.5)
    d = despacho(modelo, reloj, s_inicial_s=0.5)
    tareas = []
    for i in range(4):
        tareas.append(asyncio.create_task(d.ejecutar("s", f"u{i}")))
        await asyncio.sleep(0)
    await asyncio.gather(*tareas)
    assert modelo.llamadas == ["u0", "u1", "u2", "u3"]


async def test_el_modelo_recibe_el_tiempo_que_queda_no_el_tope_entero():
    reloj = Reloj()
    modelo = ModeloLento(reloj, 4.0)
    d = despacho(modelo, reloj, s_inicial_s=4.0)
    a = asyncio.create_task(d.ejecutar("s", "a"))
    b = asyncio.create_task(d.ejecutar("s", "b"))
    await asyncio.gather(a, b)
    assert modelo.timeouts[0] == 18.0 and modelo.timeouts[1] == pytest.approx(14.0)


async def test_si_tras_la_cola_no_queda_tiempo_es_timeout_sin_llamar_al_modelo():
    reloj = Reloj()
    modelo = ModeloLento(reloj, 17.5)
    d = despacho(modelo, reloj, s_inicial_s=0.1)
    a = asyncio.create_task(d.ejecutar("s", "a"))
    b = asyncio.create_task(d.ejecutar("s", "b"))
    resultados = await asyncio.gather(a, b, return_exceptions=True)
    assert isinstance(resultados[1], ErrorIA) and resultados[1].motivo is Motivo.TIMEOUT
    assert modelo.llamadas == ["a"]


async def test_limite_del_plan_pausa_y_responde_al_instante_sin_gastar_modelo():
    reloj = Reloj()
    modelo = ModeloLento(reloj, 1.0, errores=[ErrorIA(Motivo.LIMITE_PLAN, "límite")])
    d = despacho(modelo, reloj)
    with pytest.raises(ErrorIA) as e:
        await d.ejecutar("s", "u1")
    assert e.value.motivo is Motivo.LIMITE_PLAN and d.estado()["pausado_por_limite"] is True
    llamadas = len(modelo.llamadas)
    reloj.t += 600  # 10 minutos después, sigue pausado
    inicio = time.perf_counter()
    with pytest.raises(ErrorIA) as e2:
        await d.ejecutar("s", "u2")
    assert e2.value.motivo is Motivo.LIMITE_PLAN and time.perf_counter() - inicio < 0.1 and len(modelo.llamadas) == llamadas
    assert d.estado()["pausa_limite_segundos"] == 1200


async def test_pasada_la_pausa_se_rearma_con_una_sola_peticion():
    reloj = Reloj()
    modelo = ModeloLento(reloj, 1.0, errores=[ErrorIA(Motivo.LIMITE_PLAN, "límite")])
    d = despacho(modelo, reloj)
    with pytest.raises(ErrorIA):
        await d.ejecutar("s", "u1")
    reloj.t += 1801
    # Dos peticiones a la vez: UNA prueba el plan; la otra sigue recibiendo limite_plan.
    a = asyncio.create_task(d.ejecutar("s", "prueba"))
    await asyncio.sleep(0)
    with pytest.raises(ErrorIA) as e:
        await d.ejecutar("s", "otra")
    assert e.value.motivo is Motivo.LIMITE_PLAN
    await a
    assert d.estado()["pausado_por_limite"] is False
    assert (await d.ejecutar("s", "ya normal")).respuesta.proveedor is Proveedor.SUSCRIPCION


async def test_si_la_prueba_del_rearme_vuelve_a_dar_limite_la_pausa_se_reinicia():
    reloj = Reloj()
    modelo = ModeloLento(reloj, 1.0, errores=[ErrorIA(Motivo.LIMITE_PLAN, "x"), ErrorIA(Motivo.LIMITE_PLAN, "x")])
    d = despacho(modelo, reloj)
    for paso in range(2):
        with pytest.raises(ErrorIA):
            await d.ejecutar("s", f"u{paso}")
        reloj.t += 1801 if paso == 0 else 0
    assert d.estado()["pausado_por_limite"] is True


async def test_con_clave_el_limite_y_la_saturacion_se_atienden_con_ella_solo_si_se_configuro():
    reloj = Reloj()
    clave = Clave()
    modelo = ModeloLento(reloj, 1.0, errores=[ErrorIA(Motivo.LIMITE_PLAN, "x")])
    d = despacho(modelo, reloj, respaldo_clave=clave)
    with pytest.raises(ErrorIA):
        await d.ejecutar("s", "u1")
    r = await d.ejecutar("s", "u2")  # pausado: va directo por la clave, sin esperar
    assert r.respuesta.proveedor is Proveedor.CLAVE_API and r.respuesta.motivo is Motivo.LIMITE_PLAN and clave.llamadas == 1


async def _con_dos_en_vuelo(modo, clave):
    reloj, puerta = Reloj(), asyncio.Event()
    d = despacho(ModeloLento(reloj, 8.0, puerta=puerta), reloj, respaldo_clave=clave, respaldo_saturacion=modo)
    fondo = [asyncio.create_task(d.ejecutar("s", f"u{i}")) for i in range(2)]
    for _ in range(3):
        await asyncio.sleep(0)
    return d, puerta, fondo


async def test_saturado_con_respaldo_clave_usa_la_clave():
    clave = Clave()
    d, puerta, fondo = await _con_dos_en_vuelo("clave", clave)
    r = await d.ejecutar("s", "exceso")
    assert r.respuesta.proveedor is Proveedor.CLAVE_API and r.respuesta.motivo is Motivo.SATURADO and clave.llamadas == 1
    puerta.set()
    await asyncio.gather(*fondo)


async def test_saturado_con_respaldo_botones_no_toca_la_clave():
    clave = Clave()
    d, puerta, fondo = await _con_dos_en_vuelo("botones", clave)
    with pytest.raises(ErrorIA) as e:
        await d.ejecutar("s", "exceso")
    assert e.value.motivo is Motivo.SATURADO and clave.llamadas == 0
    puerta.set()
    await asyncio.gather(*fondo)


async def test_sin_clave_configurada_el_exceso_nunca_va_a_la_clave():
    class SinClave(Clave):
        hay_clave = False

    clave = SinClave()
    d, puerta, fondo = await _con_dos_en_vuelo("clave", clave)
    with pytest.raises(ErrorIA) as e:
        await d.ejecutar("s", "exceso")
    assert e.value.motivo is Motivo.SATURADO and clave.llamadas == 0
    puerta.set()
    await asyncio.gather(*fondo)


async def test_el_estado_no_lleva_secretos_ni_texto():
    reloj = Reloj()
    d = despacho(ModeloLento(reloj), reloj)
    await d.ejecutar("s", "texto-del-lead")
    assert set(d.estado()) == {"cola", "cola_max", "en_curso", "s_promedio_ms", "pausa_limite_segundos", "pausado_por_limite"}
