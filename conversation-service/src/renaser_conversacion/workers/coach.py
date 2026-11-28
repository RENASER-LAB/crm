"""El coach califica las conversaciones cerradas (spec 043, R24). Solo orquesta.

Qué ciclo cerró lo decide `coach_cierre`; qué se limpia, `conversacion_limpia`; cómo se puntúa,
`coach_calificacion` y `scorecard`; el modelo es un puerto (`coach_modelo`). Apagado no lee ni escribe.
Cada ciclo se reclama una sola vez por `(conversación, secuencia)`, y el modelo se llama fuera de toda
transacción.
"""

import asyncio
import logging
from datetime import datetime

from renaser_conversacion.dominio.coach_calificacion import calificar_ciclo
from renaser_conversacion.dominio.coach_cierre import EstadoDeConversacion, ciclo_cerrado
from renaser_conversacion.dominio.coach_evidencia import evidencia_de
from renaser_conversacion.dominio.conversacion_limpia import limpiar_conversacion
from renaser_conversacion.dominio.modelos import ahora
from renaser_conversacion.dominio.presupuesto import LIMA
from renaser_conversacion.infraestructura.responsables import ResponsablesPublicados
from renaser_conversacion.infraestructura.scorecards import TOPE_DIARIO, ScorecardsPostgres

LIMITE_POR_VUELTA = 20
INTERVALO_S = 60

logger = logging.getLogger("renaser.coach")


class Coach:
    def __init__(self, almacen, modelo, reloj=ahora):
        self.almacen, self.modelo, self.reloj = almacen, modelo, reloj
        self.scorecards = ScorecardsPostgres()

    async def correr(self, intervalo_s: float = INTERVALO_S) -> None:
        """Su propio ciclo: llamar al modelo tarda segundos y no debe frenar a los demás workers."""
        while True:
            try:
                await asyncio.to_thread(self.una_vez)
            except asyncio.CancelledError:
                raise
            except Exception:
                logger.warning("Coach detenido temporalmente; reintento en la próxima vuelta")
            await asyncio.sleep(intervalo_s)

    def una_vez(self) -> bool:
        """Una vuelta: califica los ciclos que cerraron. Si hizo algo."""
        if self.almacen.settings.coach_modo == "apagado" or self.modelo is None:
            return False
        t = self.reloj()
        hoy = t.astimezone(LIMA).replace(hour=0, minute=0, second=0, microsecond=0)
        with self.almacen.conexion() as conn:
            candidatas = self.scorecards.candidatas(conn, t, hoy, LIMITE_POR_VUELTA)
        encendidas: dict = {}
        hubo = False
        for c in candidatas:
            estado = EstadoDeConversacion(**{k: c[k] for k in EstadoDeConversacion.__annotations__})
            if ciclo_cerrado(estado, t) is None or not self._encendida(c, encendidas):
                continue
            hubo = self._calificar(c, t, hoy) or hubo
        return hubo

    def _encendida(self, c: dict, cache: dict) -> bool:
        """El interruptor del número: `facts.coach.califica` de la marca publicada que lo ve. Nace apagado."""
        if c["cuenta_id"] not in cache:
            with self.almacen.conexion() as conn:
                cuenta = conn.execute("SELECT * FROM cuenta_canal WHERE id=%s", (c["cuenta_id"],)).fetchone()
                marca = ResponsablesPublicados.marca_de(conn, cuenta) or {}
            cache[c["cuenta_id"]] = (marca.get("coach") or {}).get("califica") is True
        return cache[c["cuenta_id"]]

    def _calificar(self, c: dict, t: datetime, hoy: datetime) -> bool:
        with self.almacen.conexion() as conn:
            fila = self.scorecards.reclamar(conn, c, t, hoy)
            if fila is None:
                return False
            mensajes = self.scorecards.mensajes(conn, c["id"], c["secuencia"])
            estados = self.scorecards.estados_del_recorrido(conn, c["id"])
            cuenta = conn.execute("SELECT * FROM cuenta_canal WHERE id=%s", (c["cuenta_id"],)).fetchone()
            publicaciones = ResponsablesPublicados.visibles(conn, cuenta)
            con_modelo = self.scorecards.con_modelo_hoy(conn, hoy)
        limpia = limpiar_conversacion(mensajes)
        respuesta, motivo = None, None
        if limpia.delicado:
            motivo = "tema_delicado"
        elif con_modelo >= self.almacen.settings.coach_tope_diario:
            with self.almacen.conexion() as conn:
                self.scorecards.omitir(conn, fila, TOPE_DIARIO, t)
            return True
        else:
            respuesta = self.modelo.calificar(limpia)
            motivo = None if respuesta.disponible else respuesta.motivo
        evidencia = evidencia_de(mensajes, publicaciones, estados, c["interlocutor"])
        with self.almacen.conexion() as conn:
            self.scorecards.guardar(conn, fila, calificar_ciclo(evidencia, respuesta), motivo, t)
        return True
