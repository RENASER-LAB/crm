"""Admisión, cola y pausa por límite del plan del chat (spec 041, FR-48 y FR-49).

Codex atiende de a una ejecución por sesión. Para que ningún lead espere de más:
- Se guarda el promedio móvil `S` del tiempo de servicio (últimas 20 llamadas buenas).
- Al llegar una petición, `espera_estimada = (en_curso + en_cola) × S`. Si `espera_estimada + S` no cabe en el tope menos un
  margen, NO se encola: `saturado` en menos de 100 ms y el bot cae a sus botones. La cola máxima es dura (`cola_max`) y FIFO.
- Si el plan llega a su límite, la sesión queda «agotada» por N minutos: las peticiones siguientes responden `limite_plan` al
  instante; pasada la pausa se prueba con UNA sola petición.
- La clave de API entra solo si está configurada: para el exceso (`respaldo_saturacion="clave"`) y durante la pausa.
Nada de secretos ni texto de mensajes aquí: solo contadores y tiempos.
"""
from __future__ import annotations

import asyncio
import time
from collections import deque
from collections.abc import Callable
from dataclasses import dataclass

from event_agent.proveedores.base import ErrorIA, Motivo, ProveedorIA, RespuestaIA

VENTANA_PROMEDIO = 20


@dataclass(frozen=True)
class Despachado:
    respuesta: RespuestaIA
    ms_cola: int
    ms_modelo: int


class Despacho:
    def __init__(self, proveedor: ProveedorIA, *, respaldo_clave: ProveedorIA | None = None, tope_s: float = 18.0,
                 margen_s: float = 1.5, cola_max: int = 3, s_inicial_s: float = 8.0, pausa_limite_s: float = 1800.0,
                 respaldo_saturacion: str = "botones", reloj: Callable[[], float] = time.monotonic) -> None:
        self._proveedor, self._clave = proveedor, respaldo_clave
        self._tope, self._margen, self._cola_max = tope_s, margen_s, cola_max
        self._s_inicial, self._pausa = s_inicial_s, pausa_limite_s
        self._saturacion_con_clave = respaldo_saturacion == "clave"
        self._reloj = reloj
        self._candado = asyncio.Lock()  # FIFO: asyncio despierta a quien espera en orden de llegada
        self._muestras: deque[float] = deque(maxlen=VENTANA_PROMEDIO)
        self._en_curso = 0
        self._en_cola = 0
        self._pausa_hasta: float | None = None
        self._probando = False

    # ---- estado (para /health, sin secretos) --------------------------------------------------------
    @property
    def s_promedio_s(self) -> float:
        return sum(self._muestras) / len(self._muestras) if self._muestras else self._s_inicial

    def estado(self) -> dict:
        ahora = self._reloj()
        pausada = self._pausa_hasta is not None and ahora < self._pausa_hasta
        return {"cola": self._en_cola, "cola_max": self._cola_max, "en_curso": self._en_curso, "s_promedio_ms": round(self.s_promedio_s * 1000),
                "pausa_limite_segundos": round(self._pausa_hasta - ahora) if pausada and self._pausa_hasta else 0,
                "pausado_por_limite": pausada}

    def espera_estimada_s(self) -> float:
        return (self._en_curso + self._en_cola) * self.s_promedio_s

    # ---- el despacho --------------------------------------------------------------------------------
    async def ejecutar(self, sistema: str, usuario: str, *, tope_s: float | None = None) -> Despachado:
        """Una llamada al modelo con admisión. Lanza `ErrorIA` con motivo cerrado (`saturado`, `limite_plan`, `timeout`…)."""
        tope = min(tope_s, self._tope) if tope_s else self._tope
        inicio = self._reloj()

        if self._pausa_hasta is not None:
            if inicio < self._pausa_hasta or self._probando:
                return await self._por_la_clave_o(ErrorIA(Motivo.LIMITE_PLAN, "sesión agotada: pausa por límite del plan"),
                                                  sistema, usuario, tope)
            self._probando = True  # rearme: UNA petición prueba si el plan ya volvió

        if self._en_cola >= self._cola_max or self.espera_estimada_s() + self.s_promedio_s > tope - self._margen:
            if self._probando:
                self._probando = False
            if self._saturacion_con_clave:
                return await self._por_la_clave_o(ErrorIA(Motivo.SATURADO, "no cabe en el tope"), sistema, usuario, tope)
            raise ErrorIA(Motivo.SATURADO, f"espera estimada {self.espera_estimada_s():.1f} s no cabe en {tope:.0f} s")

        self._en_cola += 1
        try:
            await asyncio.wait_for(self._candado.acquire(), timeout=max(tope - (self._reloj() - inicio), 0.001))
        except TimeoutError as exc:
            if self._probando:
                self._probando = False
            raise ErrorIA(Motivo.TIMEOUT, "se agotó el tope esperando turno") from exc
        finally:
            self._en_cola -= 1
        self._en_curso += 1
        try:
            empezo = self._reloj()
            restante = tope - (empezo - inicio)
            if restante < min(1.0, self._margen):
                raise ErrorIA(Motivo.TIMEOUT, "no quedó tiempo tras la cola")
            try:
                respuesta = await self._proveedor.generar(sistema, usuario, timeout_s=restante)
            except ErrorIA as err:
                if err.motivo is Motivo.LIMITE_PLAN:
                    self._pausar()
                raise
            else:
                if respuesta.motivo is Motivo.LIMITE_PLAN:  # la suscripción llegó al límite y respondió la clave
                    self._pausar()
                elif self._probando:
                    self._pausa_hasta = None
                self._muestras.append(self._reloj() - empezo)
                return Despachado(respuesta, round((empezo - inicio) * 1000), round((self._reloj() - empezo) * 1000))
            finally:
                self._probando = False
        finally:
            self._en_curso -= 1
            self._candado.release()

    def _pausar(self) -> None:
        if self._pausa > 0:
            self._pausa_hasta = self._reloj() + self._pausa

    async def _por_la_clave_o(self, error: ErrorIA, sistema: str, usuario: str, tope: float) -> Despachado:
        """Con clave de API configurada, el exceso o la pausa se atienden con ella; sin clave, el error sale tal cual."""
        if self._clave is None or not getattr(self._clave, "hay_clave", False):
            raise error
        inicio = self._reloj()
        respuesta = await self._clave.generar(sistema, usuario, timeout_s=max(tope, 1.0))
        ms = round((self._reloj() - inicio) * 1000)
        return Despachado(respuesta if respuesta.motivo else _con_motivo(respuesta, error.motivo), 0, ms)


def _con_motivo(respuesta: RespuestaIA, motivo: Motivo) -> RespuestaIA:
    import dataclasses

    return dataclasses.replace(respuesta, motivo=motivo)
