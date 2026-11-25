"""Hechos del CRM que mueven el estado de un recorrido (spec 012, R4).

«Inscripción», «confirmación», «pago confirmado» y «check-in» no los produce ningún clic ni unirse al
grupo: solo un hecho que el CRM confirma por `/registros` y `/asistencias`. Este worker los consulta
para los recorridos abiertos y los aplica:

- el estado solo avanza (excepción: una compra de Hotmart anulada devuelve `PAGO_CONFIRMADO` a `CHECKOUT`);
- al llegar a un estado que tiene un paso `alcanza_por_hecho`, el recorrido se coloca en ese paso. No se
  le escribe a nadie por esto: lo que sigue ocurre cuando la persona escriba (nada proactivo), salvo un flujo
  ENCENDIDO de la campaña (spec 039), que se programa aquí y sale con sus propias reglas;
- el check-in cancela el recordatorio pendiente;
- sin CRM no se pierde nada: se reintenta en la siguiente vuelta;
- la BAJA cierra el recorrido (`BAJA`) sin consultar al CRM.
"""

import asyncio
import logging
import time
from uuid import UUID

from renaser_conversacion.dominio.contratos import (
    AsistenciaCRM,
    DefinicionRecorrido,
    RegistroCRM,
    ResolverIdentidad,
    SujetoCanal,
)
from renaser_conversacion.dominio.flujos_recorrido import FlujosRecorrido
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora
from renaser_conversacion.dominio.recorridos import ORDEN, Recorridos
from renaser_conversacion.infraestructura.postgres import bloquear_sujeto

logger = logging.getLogger("renaser.worker.recorridos")
ANULADOS = ("CANCELADO", "BAJA")


def estado_por_hechos(
    tipo: str, actual: str, registros: list[RegistroCRM], asistencias: list[AsistenciaCRM]
) -> str | None:
    """El estado al que llevan los hechos del CRM, o None si no cambia nada. Función pura."""
    orden = ORDEN[tipo]
    vigentes = [r for r in registros if r.estado not in ANULADOS]
    alcanzados = []
    if any(a.presente for a in asistencias) or any(r.estado == "ASISTIO" for r in vigentes):
        alcanzados.append("CHECKIN")
    if tipo == "GRATUITO":
        if vigentes:
            alcanzados.append("INSCRIPCION")
        if any(r.estado in ("CONFIRMADO", "ASISTIO") for r in vigentes):
            alcanzados.append("CONFIRMACION")
    elif any(r.pago_confirmado is True for r in vigentes):
        alcanzados.append("PAGO_CONFIRMADO")
    if not alcanzados and (
        tipo == "PAGADO"
        and actual in ("PAGO_CONFIRMADO", "PREPARACION")
        and any(r.pago_confirmado is False for r in registros)
    ):
        return "CHECKOUT"  # la compra se anuló: el pago deja de estar confirmado
    mejor = max(alcanzados, key=orden.index, default=None)
    if mejor and orden.index(mejor) > (orden.index(actual) if actual in orden else 0):
        return mejor
    return None


def paso_del_estado(definicion: DefinicionRecorrido, estado: str, actual: str) -> str:
    """El paso al que lleva un estado: el que solo se alcanza por hecho (o, en CHECKOUT, el de pago)."""
    paso = next(
        (p for p in definicion.pasos if p.estado == estado and (p.alcanza_por_hecho or estado == "CHECKOUT")),
        None,
    )
    return paso.id if paso else actual


class Hechos:
    INTERVALO_S = 30  # entre vueltas
    REVISAR_CADA_S = 60  # un mismo recorrido no se consulta más seguido
    LOTE = 10  # recorridos por vuelta
    ACTIVIDAD = "60 days"  # no se consulta por recorridos abandonados hace más de esto

    def __init__(self, almacen, crm=None):
        self.almacen, self.crm = almacen, crm
        self.flujos = FlujosRecorrido(almacen)
        self.vistos: dict[UUID, float] = {}
        self.proxima = 0.0

    # ---- lectura ----
    def _abiertos(self) -> list[dict]:
        ahora = time.monotonic()
        self.vistos = {k: v for k, v in self.vistos.items() if v > ahora}
        with self.almacen.conexion() as conn:
            filas = conn.execute(
                """SELECT r.id,r.ambito,r.conversacion_id,r.campana_id,i.interlocutor,c.cuenta_id,
                cc.proveedor FROM recorrido r JOIN conversacion c ON c.id=r.conversacion_id
                JOIN identidad_canal i ON i.id=c.identidad_id JOIN cuenta_canal cc ON cc.id=c.cuenta_id
                WHERE r.abierto AND r.actualizado_en > now() - %s::interval
                ORDER BY r.actualizado_en LIMIT 200""",
                (self.ACTIVIDAD,),
            ).fetchall()
        return [f for f in filas if f["id"] not in self.vistos][: self.LOTE]

    def _contexto(self, f: dict) -> dict | None:
        """Qué consultar: la baja, el evento de la campaña y la persona acreditada por su último mensaje."""
        with self.almacen.conexion() as conn:
            baja = conn.execute(
                "SELECT 1 FROM supresion WHERE ambito=%s AND interlocutor=%s",
                (f["ambito"], f["interlocutor"]),
            ).fetchone()
            publicada = conn.execute(
                """SELECT contenido FROM publicacion WHERE ambito=%s AND entidad_externa=%s
                ORDER BY revision DESC LIMIT 1""",
                (f["ambito"], f"campana:{f['campana_id']}"),
            ).fetchone()
            mensaje = conn.execute(
                """SELECT * FROM mensaje WHERE conversacion_id=%s AND direccion='ENTRANTE'
                AND procedencia='VIVO'
                ORDER BY secuencia DESC LIMIT 1""",
                (f["conversacion_id"],),
            ).fetchone()
        evento = ((publicada or {}).get("contenido") or {}).get("facts", {}).get("evento_id")
        return {"baja": bool(baja), "evento_id": evento, "mensaje": mensaje}

    async def _hechos(self, f: dict, ctx: dict):
        m = ctx["mensaje"]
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
            return [], []
        evento = UUID(str(ctx["evento_id"]))
        registros = (await self.crm.registros(identidad, evento_id=evento, limit=100))["items"]
        # El CRM liga cada vínculo a su propósito: las asistencias piden el suyo, no el de los registros.
        para_asistencias = await self.crm.resolver_identidad(
            ResolverIdentidad(subject_ref=sujeto, proposito="CONSULTAR_ASISTENCIA")
        )
        if para_asistencias.estado != "VINCULADA":
            return registros, []
        asistencias = (await self.crm.asistencias(para_asistencias, evento_id=evento, limit=100))["items"]
        propios = {r.registro_id for r in registros}
        return registros, [a for a in asistencias if a.registro_id in propios]

    # ---- escritura ----
    def _cerrar_por_baja(self, f: dict):
        with self.almacen.conexion() as conn:
            bloquear_sujeto(conn, f["ambito"], f["interlocutor"])
            conn.execute("SELECT 1 FROM conversacion WHERE id=%s FOR UPDATE", (f["conversacion_id"],))
            Recorridos._absorber_datos(conn, f["id"])
            cerrado = conn.execute(
                """UPDATE recorrido SET abierto=false,motivo_cierre='BAJA',revision=revision+1,
                actualizado_en=now() WHERE id=%s AND abierto RETURNING id""",
                (f["id"],),
            ).fetchone()
            if cerrado:
                Recorridos.registrar(conn, f["id"], "CERRADO", accion="BAJA")

    def _aplicar(self, f: dict, registros: list, asistencias: list) -> bool:
        with self.almacen.conexion() as conn:
            bloquear_sujeto(conn, f["ambito"], f["interlocutor"])
            conn.execute("SELECT 1 FROM conversacion WHERE id=%s FOR UPDATE", (f["conversacion_id"],))
            rec = conn.execute(
                """SELECT r.*,v.definicion,v.tipo FROM recorrido r JOIN recorrido_version v
                ON v.campana_id=r.campana_id AND v.version=r.version WHERE r.id=%s AND r.abierto""",
                (f["id"],),
            ).fetchone()
            if rec is None:
                return False
            nuevo = estado_por_hechos(rec["tipo"], rec["estado_canonico"], registros, asistencias)
            if nuevo is None:
                return False
            definicion = DefinicionRecorrido.model_validate(rec["definicion"])
            paso = paso_del_estado(definicion, nuevo, rec["paso"])
            referencia = next(
                (f"registro:{r.registro_id}" for r in registros if r.estado not in ANULADOS), None
            )
            conn.execute(
                """UPDATE recorrido SET estado_canonico=%s,paso=%s,
                recordatorio_en=CASE WHEN %s='CHECKIN' THEN NULL ELSE recordatorio_en END,
                ultima_accion='HECHO_CRM',revision=revision+1,actualizado_en=now() WHERE id=%s""",
                (nuevo, paso, nuevo, rec["id"]),
            )
            Recorridos.registrar(
                conn, rec["id"], "ESTADO", de=rec["paso"], a=paso, accion=nuevo, hecho=referencia
            )
            # Spec 039: la inscripción o el pago confirmados por el CRM disparan los flujos encendidos, una
            # sola vez por hecho (la ancla sale del registro). Sin `flujos` no se programa nada.
            self.flujos.disparar_por_hecho(conn, rec, nuevo, referencia, ahora())
            return True

    # ---- vuelta ----
    async def una_vez(self) -> bool:
        if time.monotonic() < self.proxima:
            return False
        self.proxima = time.monotonic() + self.INTERVALO_S
        hubo = False
        for f in await asyncio.to_thread(self._abiertos):
            self.vistos[f["id"]] = time.monotonic() + self.REVISAR_CADA_S
            ctx = await asyncio.to_thread(self._contexto, f)
            if ctx["baja"]:
                await asyncio.to_thread(self._cerrar_por_baja, f)
                hubo = True
                continue
            if f["proveedor"] != "whatsapp":
                continue  # una persona de red no tiene teléfono verificado: el CRM no puede acreditarla (016)
            if self.crm is None or not ctx["evento_id"] or ctx["mensaje"] is None:
                continue  # sin CRM los hechos esperan; nada se pierde
            try:
                registros, asistencias = await self._hechos(f, ctx)
            except ErrorDominio as error:
                logger.warning("recorridos.hechos_no_disponibles motivo=%s", error.code)
                self.vistos.pop(f["id"], None)
                break  # el CRM no responde: se vuelve a intentar en la próxima vuelta
            if registros or asistencias:
                hubo = await asyncio.to_thread(self._aplicar, f, registros, asistencias) or hubo
        return hubo
