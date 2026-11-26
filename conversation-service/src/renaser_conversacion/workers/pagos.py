"""Mantenimiento de «elegir cómo pagar» y aviso de pago (spec 022).

- **Un solo recordatorio**: a quien vio el menú de pagos y no eligió nada en 30 minutos se le recuerda
UNA vez,
  solo si sigue dentro de la ventana de 24 h de su último mensaje, de 8:00 a 20:00 hora de Lima, sin baja
  ni
  atención humana. Va como respuesta de servicio con la revisión de la conversación: si la persona
  escribe antes
  de que salga, el envío se descarta solo. Nunca se repite (`recordada_en`).
- **«¡Tu pago de S/ X llegó con éxito! ✅»**: cuando el CRM tiene la orden PAGADA (llegó el webhook, la
conciliación
  con Niubiz o la respuesta síncrona de Yape), la persona recibe ese aviso UNA vez. El hecho es el del CRM
  (`pago_confirmado`); la marca `PAGADO` evita que se repita llegue por el camino que llegue. Después
  sigue todo lo
  que ya existe (entrada, bienvenida, recordatorios).
- **El código de Yape no se queda**: cualquier `secreto` que un turno no llegó a usar se vacía a los 5
minutos, y
  las esperas vencidas se borran.
"""

import asyncio
import logging
import time
from datetime import timedelta
from zoneinfo import ZoneInfo

from psycopg.types.json import Jsonb

from renaser_conversacion.dominio import acceso_vip, pagos_metodos
from renaser_conversacion.dominio.contratos import ResolverIdentidad, SujetoCanal
from renaser_conversacion.dominio.grupos import Grupos
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, digest, nuevo_id
from renaser_conversacion.dominio.numero_catalogo import separar_marca
from renaser_conversacion.dominio.vinculo_red import suprimida
from renaser_conversacion.infraestructura.postgres import bloquear_sujeto
from renaser_conversacion.infraestructura.responsables import ResponsablesPublicados
from renaser_conversacion.workers.cola import Cola

logger = logging.getLogger("renaser.worker.pagos")
LIMA = ZoneInfo("America/Lima")


class Pagos:
    INTERVALO_S = 30
    ESPERA_MIN = 30  # sin elegir, se recuerda a los 30 minutos
    VENTANA_H = 23  # una hora antes de que se cierre la ventana de 24 h
    LOTE = 5
    REVISAR_CADA_S = 60  # una misma conversación no se consulta al CRM más seguido

    def __init__(self, almacen, crm=None):
        self.almacen = almacen
        self.crm = crm
        self.proxima = 0.0
        self.vistos: dict = {}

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

    # ---- recordatorio de una sola vez ----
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

    @staticmethod
    def _fila(conn, conversacion_id):
        return conn.execute(
            """SELECT e.conversacion_id,e.registro_id,e.contenido,e.estado,e.recordada_en,c.ambito,
            c.cuenta_id,
            c.secuencia,c.revision,c.ultima_entrada,c.atencion,c.lease_until
            FROM pago_eleccion e JOIN conversacion c ON c.id=e.conversacion_id
            WHERE e.conversacion_id=%s FOR UPDATE OF e,c""",
            (conversacion_id,),
        ).fetchone()

    def _libre(self, f) -> bool:
        return (
            f["atencion"] == "AUTOMATICA"
            and (f["lease_until"] is None or f["lease_until"] < ahora())
            and f["ultima_entrada"] > ahora() - timedelta(hours=self.VENTANA_H)
        )

    def _recordar_a(self, conn, candidato) -> int:
        # Mismo orden de bloqueo que el ingreso y los turnos: sujeto, conversación y envío.
        bloquear_sujeto(conn, candidato["ambito"], candidato["interlocutor"])
        f = self._fila(conn, candidato["conversacion_id"])
        if not (f and f["estado"] == "ELEGIR" and f["recordada_en"] is None and self._libre(f)):
            return 0
        conn.execute(
            "UPDATE pago_eleccion SET recordada_en=now() WHERE conversacion_id=%s", (f["conversacion_id"],)
        )
        if suprimida(conn, candidato["ambito"], candidato["interlocutor"]):
            return 0
        menu = f["contenido"]
        base = pagos_metodos.RECORDATORIO.format(monto=menu.get("monto", ""))
        cuerpo = base + " ¿Cómo prefieres pagar?"
        contenido = {"type": "interactive", "body": cuerpo[:1024], "buttons": menu["buttons"]}
        self._encolar(
            conn,
            f | {"interlocutor": candidato["interlocutor"]},
            contenido,
            "pago-recordatorio",
            "recordatorio_de_pago",
        )
        return 1

    # ---- «llegó con éxito» ----
    def _pendientes(self) -> list:
        ahora_m = time.monotonic()
        self.vistos = {k: v for k, v in self.vistos.items() if v > ahora_m}
        with self.almacen.conexion() as conn:
            filas = conn.execute(
                """SELECT e.conversacion_id,e.registro_id,c.ambito,c.cuenta_id,i.interlocutor
                FROM pago_eleccion e JOIN conversacion c ON c.id=e.conversacion_id
                JOIN identidad_canal i ON i.id=c.identidad_id JOIN cuenta_canal a ON a.id=c.cuenta_id
                WHERE e.estado IN ('ELEGIR','ELEGIDO') AND e.creada_en > now() - interval '48 hours'
                AND a.proveedor='whatsapp' ORDER BY e.creada_en LIMIT 50"""
            ).fetchall()
        return [f for f in filas if f["conversacion_id"] not in self.vistos][: self.LOTE]

    async def _confirmado(self, f) -> bool:
        """¿El CRM tiene ese registro con el pago confirmado? Es el único hecho que cuenta."""
        with self.almacen.conexion() as conn:
            m = conn.execute(
                """SELECT * FROM mensaje WHERE conversacion_id=%s AND direccion='ENTRANTE' AND
                procedencia='VIVO'
                ORDER BY secuencia DESC LIMIT 1""",
                (f["conversacion_id"],),
            ).fetchone()
        if m is None:
            return False
        sujeto = SujetoCanal(
            account_id=f["cuenta_id"],
            conversation_id=f["conversacion_id"],
            interlocutor=f["interlocutor"],
            message_id=m["id"],
            provider_message_id=m["provider_message_id"],
            occurred_at=m["occurred_at"],
            evidence_hash=m["payload_hash"],
        )
        identidad = await self.crm.resolver_identidad(
            ResolverIdentidad(subject_ref=sujeto, proposito="CONSULTAR_REGISTRO")
        )
        if identidad.estado != "VINCULADA":
            return False
        registros = (await self.crm.registros(identidad, limit=100))["items"]
        return any(r.registro_id == f["registro_id"] and r.pago_confirmado is True for r in registros)

    def _avisar_pagado(self, f) -> int:
        with self.almacen.conexion() as conn:
            bloquear_sujeto(conn, f["ambito"], f["interlocutor"])
            actual = self._fila(conn, f["conversacion_id"])
            if not actual or actual["estado"] == "PAGADO":
                return 0  # ya se le avisó (por Yape, o en otra vuelta): nunca dos veces
            conn.execute(
                "UPDATE pago_eleccion SET estado='PAGADO' WHERE conversacion_id=%s", (f["conversacion_id"],)
            )
            if not self._libre(actual) or suprimida(conn, f["ambito"], f["interlocutor"]):
                return 0  # sin ventana de 24 h no hay texto libre: la entrada sale por su plantilla
            importe = (actual["contenido"] or {}).get("importe")
            if importe:
                texto = pagos_metodos.PAGO_LLEGO.format(importe=importe)
            else:
                texto = pagos_metodos.PAGO_LLEGO_SIN_IMPORTE
            self._encolar(
                conn,
                actual | {"interlocutor": f["interlocutor"]},
                {"type": "text", "body": texto},
                "pago-llego",
                "pago_llego",
            )
            return 1

    async def avisar_pagados(self) -> int:
        if self.crm is None:
            return 0
        enviados = 0
        for f in await asyncio.to_thread(self._pendientes):
            self.vistos[f["conversacion_id"]] = time.monotonic() + self.REVISAR_CADA_S
            try:
                if await self._confirmado(f):
                    enviados += await asyncio.to_thread(self._avisar_pagado, f)
            except ErrorDominio as error:
                logger.warning("pagos.aviso_no_disponible motivo=%s", error.code)
                break  # el CRM no responde: se vuelve a intentar en la próxima vuelta
        return enviados

    # ---- acceso al grupo de quien pagó (spec 042, R21) ----
    def entregar_accesos(self) -> int:
        """A quien el CRM confirmó el pago (por cualquier camino) se le manda, una vez, el grupo de su
        campaña. Sale con la conversación libre (ventana de 24 h, sin baja ni atención); si no, espera."""
        with self.almacen.conexion() as conn:
            filas = conn.execute(
                """SELECT e.conversacion_id,e.campana_id,i.interlocutor FROM pago_eleccion e
                JOIN conversacion c ON c.id=e.conversacion_id JOIN identidad_canal i ON i.id=c.identidad_id
                JOIN cuenta_canal a ON a.id=c.cuenta_id
                WHERE e.estado='PAGADO' AND e.campana_id IS NOT NULL AND a.proveedor='whatsapp'
                AND e.creada_en > now() - interval '7 days' ORDER BY e.creada_en LIMIT 50"""
            ).fetchall()
        return sum(self._entregar_acceso(f) for f in filas)

    def _entregar_acceso(self, f) -> int:
        with self.almacen.conexion() as conn:
            conversacion = conn.execute(
                "SELECT ambito,cuenta_id FROM conversacion WHERE id=%s", (f["conversacion_id"],)
            ).fetchone()
            bloquear_sujeto(conn, conversacion["ambito"], f["interlocutor"])
            actual = self._fila(conn, f["conversacion_id"])
            if not self._libre(actual) or suprimida(conn, actual["ambito"], f["interlocutor"]):
                return 0
            if conn.execute(
                "SELECT 1 FROM envio WHERE conversacion_id=%s AND estado='PENDIENTE' LIMIT 1",
                (f["conversacion_id"],),
            ).fetchone():
                return 0  # hay un texto sin salir (p. ej. «llegó»): otro lo dejaría obsoleto
            cuenta = conn.execute("SELECT * FROM cuenta_canal WHERE id=%s", (actual["cuenta_id"],)).fetchone()
            publicaciones = ResponsablesPublicados.visibles(conn, cuenta)
            turno = {
                "ambito": actual["ambito"],
                "interlocutor": f["interlocutor"],
                "id": f["conversacion_id"],
                "publicaciones": publicaciones,
            }
            propuesta = acceso_vip.propuesta(
                Grupos(self.almacen).selector(turno, campana_id=f["campana_id"]),
                de_pago=True,
                marca=separar_marca(publicaciones)[1],
            )
            if propuesta is None:
                return 0
            self._encolar(
                conn,
                actual | {"interlocutor": f["interlocutor"]},
                {"type": "text", "body": propuesta.respuesta},
                f"acceso-vip-{f['campana_id']}",
                "acceso_vip",
            )
            Cola._anotar_grupo(conn, turno, propuesta.efecto_grupo)
            return 1

    # ---- salida común ----
    @staticmethod
    def _encolar(conn, f, contenido: dict, clave: str, proposito: str, derivacion: bool = False) -> None:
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
                Jsonb({"origen": "WHATSAPP", "proposito": proposito}),
                f["ultima_entrada"] + timedelta(hours=24),
            ),
        )
        conn.execute(
            """INSERT INTO mensaje(id,ambito,cuenta_id,conversacion_id,secuencia,direccion,tipo,texto,
            contenido,payload_hash,occurred_at)
            VALUES(%s,%s,%s,%s,%s,'SALIENTE',%s,%s,%s,%s,%s)""",
            (
                mensaje,
                f["ambito"],
                f["cuenta_id"],
                f["conversacion_id"],
                secuencia,
                contenido["type"],
                contenido["body"],
                Jsonb(contenido),
                digest(contenido),
                ahora(),
            ),
        )
        conn.execute(
            """INSERT INTO envio(id,ambito,cuenta_id,conversacion_id,mensaje_id,idempotency_key,payload_hash,
            origen,contenido,autorizacion,expected_revision,valid_until,derivacion)
            VALUES(%s,%s,%s,%s,%s,%s,%s,'RESPUESTA',%s,%s,%s,%s,%s)""",
            (
                envio,
                f["ambito"],
                f["cuenta_id"],
                f["conversacion_id"],
                mensaje,
                f"{clave}:{f['conversacion_id']}",
                digest(contenido),
                Jsonb(contenido),
                Jsonb({"id": str(autorizacion), "revision": 1}),
                revision,
                ahora() + timedelta(minutes=5),
                derivacion,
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
        hubo = bool(await asyncio.to_thread(self.recordar))
        hubo = bool(await self.avisar_pagados()) or hubo
        return bool(await asyncio.to_thread(self.entregar_accesos)) or hubo
