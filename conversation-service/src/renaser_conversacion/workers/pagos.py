"""Mantenimiento de «elegir cómo pagar» (spec 022).

- **Un solo recordatorio**: a quien vio el menú de pagos y no eligió nada en 30 minutos se le recuerda UNA
vez, solo si
  sigue dentro de la ventana de 24 h de su último mensaje, de 8:00 a 20:00 hora de Lima, sin baja ni atención
  humana. Va
  como respuesta de servicio con la revisión de la conversación: si la persona escribe antes de que salga, el
  envío
  se descarta solo. Nunca se repite (`recordada_en`).
- **El código de Yape no se queda**: cualquier `secreto` que un turno no llegó a usar se vacía a los 5
minutos, y las
  esperas vencidas se borran.
"""

import asyncio
import logging
import time
from datetime import timedelta
from zoneinfo import ZoneInfo

from psycopg.types.json import Jsonb

from renaser_conversacion.dominio import pagos_metodos
from renaser_conversacion.dominio.modelos import ahora, digest, nuevo_id
from renaser_conversacion.dominio.vinculo_red import suprimida
from renaser_conversacion.infraestructura.postgres import bloquear_sujeto

logger = logging.getLogger("renaser.worker.pagos")
LIMA = ZoneInfo("America/Lima")


class Pagos:
    INTERVALO_S = 30
    ESPERA_MIN = 30  # sin elegir, se recuerda a los 30 minutos
    VENTANA_H = 23  # una hora antes de que se cierre la ventana de 24 h
    LOTE = 5

    def __init__(self, almacen):
        self.almacen = almacen
        self.proxima = 0.0

    def vaciar_secretos(self) -> int:
        """Ningún código de Yape sobrevive a su turno: lo que quedó de más de 5 minutos se borra."""
        with self.almacen.conexion() as conn:
            n = conn.execute(
                """UPDATE pago_yape_espera SET secreto=NULL,secreto_en=NULL
                WHERE secreto IS NOT NULL AND secreto_en < now() - interval '5 minutes'"""
            ).rowcount
            conn.execute("DELETE FROM pago_yape_espera WHERE expira_en < now() - interval '1 hour'")
        return n

    @staticmethod
    def _en_horario() -> bool:
        return 8 <= ahora().astimezone(LIMA).hour < 20

    def recordar(self) -> int:
        if not self._en_horario():
            return 0
        enviados = 0
        with self.almacen.conexion() as conn:
            candidatos = conn.execute(
                """SELECT e.conversacion_id,c.ambito,i.interlocutor
                FROM pago_eleccion e JOIN conversacion c ON c.id=e.conversacion_id
                JOIN identidad_canal i ON i.id=c.identidad_id JOIN cuenta_canal a ON a.id=c.cuenta_id
                WHERE e.estado='ELEGIR' AND e.recordada_en IS NULL AND e.contenido IS NOT NULL
                AND e.creada_en < now() - make_interval(mins => %s)
                AND c.atencion='AUTOMATICA' AND NOT a.bot_pausado AND a.proveedor='whatsapp'
                AND c.ultima_entrada > now() - make_interval(hours => %s)
                AND (c.lease_until IS NULL OR c.lease_until < now())
                ORDER BY e.creada_en LIMIT %s""",
                (self.ESPERA_MIN, self.VENTANA_H, self.LOTE),
            ).fetchall()
        for candidato in candidatos:
            with self.almacen.conexion() as conn:
                enviados += self._recordar_a(conn, candidato)
        return enviados

    def _recordar_a(self, conn, candidato) -> int:
        # Mismo orden de bloqueo que el ingreso y los turnos: sujeto, conversación y envío.
        bloquear_sujeto(conn, candidato["ambito"], candidato["interlocutor"])
        f = conn.execute(
            """SELECT e.conversacion_id,e.contenido,e.estado,e.recordada_en,c.ambito,c.cuenta_id,c.secuencia,
            c.revision,c.ultima_entrada,c.atencion,c.lease_until
            FROM pago_eleccion e JOIN conversacion c ON c.id=e.conversacion_id
            WHERE e.conversacion_id=%s FOR UPDATE OF e,c""",
            (candidato["conversacion_id"],),
        ).fetchone()
        vigente = (
            f
            and f["estado"] == "ELEGIR"
            and f["recordada_en"] is None
            and f["atencion"] == "AUTOMATICA"
            and (f["lease_until"] is None or f["lease_until"] < ahora())
            and f["ultima_entrada"] > ahora() - timedelta(hours=self.VENTANA_H)
        )
        if not vigente:
            return 0
        conn.execute(
            "UPDATE pago_eleccion SET recordada_en=now() WHERE conversacion_id=%s", (f["conversacion_id"],)
        )
        if suprimida(conn, candidato["ambito"], candidato["interlocutor"]):
            return 0
        self._encolar(conn, f | {"interlocutor": candidato["interlocutor"]})
        return 1

    @staticmethod
    def _encolar(conn, f) -> None:
        menu = f["contenido"]
        cuerpo = pagos_metodos.RECORDATORIO.format(monto=menu.get("monto", "")) + " ¿Cómo prefieres pagar?"
        contenido = {"type": "interactive", "body": cuerpo[:1024], "buttons": menu["buttons"]}
        autorizacion, mensaje, envio = nuevo_id(), nuevo_id(), nuevo_id()
        revision, secuencia = f["revision"] + 1, f["secuencia"] + 1
        conn.execute(
            """INSERT INTO autorizacion_envio(id,ambito,cuenta_id,interlocutor,finalidad,evidencia,
            valid_until)
            VALUES(%s,%s,%s,%s,'SERVICIO',%s,%s)""",
            (
                autorizacion,
                f["ambito"],
                f["cuenta_id"],
                f["interlocutor"],
                Jsonb({"origen": "WHATSAPP", "proposito": "recordatorio_de_pago"}),
                f["ultima_entrada"] + timedelta(hours=24),
            ),
        )
        conn.execute(
            """INSERT INTO mensaje(id,ambito,cuenta_id,conversacion_id,secuencia,direccion,tipo,texto,
            contenido,payload_hash,occurred_at)
            VALUES(%s,%s,%s,%s,%s,'SALIENTE','interactive',%s,%s,%s,%s)""",
            (
                mensaje,
                f["ambito"],
                f["cuenta_id"],
                f["conversacion_id"],
                secuencia,
                contenido["body"],
                Jsonb(contenido),
                digest(contenido),
                ahora(),
            ),
        )
        conn.execute(
            """INSERT INTO envio(id,ambito,cuenta_id,conversacion_id,mensaje_id,idempotency_key,payload_hash,
            origen,contenido,autorizacion,expected_revision,valid_until,derivacion)
            VALUES(%s,%s,%s,%s,%s,%s,%s,'RESPUESTA',%s,%s,%s,%s,false)""",
            (
                envio,
                f["ambito"],
                f["cuenta_id"],
                f["conversacion_id"],
                mensaje,
                f"pago-recordatorio:{f['conversacion_id']}",
                digest(contenido),
                Jsonb(contenido),
                Jsonb({"id": str(autorizacion), "revision": 1}),
                revision,
                ahora() + timedelta(minutes=5),
            ),
        )
        conn.execute(
            "UPDATE conversacion SET secuencia=%s,revision=%s WHERE id=%s",
            (secuencia, revision, f["conversacion_id"]),
        )

    async def una_vez(self) -> bool:
        if time.monotonic() < self.proxima:
            return False
        self.proxima = time.monotonic() + self.INTERVALO_S
        await asyncio.to_thread(self.vaciar_secretos)
        return bool(await asyncio.to_thread(self.recordar))
