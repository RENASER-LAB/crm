"""Procesador de eventos guardados (`portero_evento` PENDIENTE): comentarios por las reglas, lo demás al bot.

- COMENTARIO: se resuelve con el motor de reglas (`flujo.planificar`). Cada regla evaluada deja una
  interacción con su motivo (el «Registro» de la consola); la ganadora ejecuta sus efectos: respuesta pública
  (cola del portero), respuesta privada (se entrega al bot como DISPARO: el bot es el único emisor desde ahí),
  etiqueta y contacto de red (sobre al CRM).
- MENSAJE / BOTON / LEIDO: se entregan al bot tal cual, en orden por persona.
- Cuenta pausada o por reconectar: no contesta nada y lo deja dicho (el interruptor por cuenta).

Todo el trabajo de un evento va en UNA transacción: si el bot no responde, se deshace y el evento sigue
PENDIENTE (la entrega al bot es idempotente por `evento_id`, así que repetirla no duplica).
"""

from __future__ import annotations

import hashlib
import json
import logging
from collections.abc import Callable
from datetime import UTC, date, datetime, timedelta
from uuid import uuid4

from renaser_conversacion.dominio.modelos import nuevo_id
from renaser_conversacion.dominio.vinculo_red import emitir_token
from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.portero import datos, flujo
from renaser_conversacion.portero.ajustes import AjustesPortero
from renaser_conversacion.portero.canales.puerto import EventoEntrante, TipoEvento
from renaser_conversacion.portero.canales.serial import evento_de_dict
from renaser_conversacion.portero.dominio import vinculo
from renaser_conversacion.portero.dominio.reglas import Estado
from renaser_conversacion.portero.workers import envios, sobre
from renaser_conversacion.portero.workers.bot import ClienteBot
from renaser_conversacion.portero.workers.latido import Latidos

log = logging.getLogger(__name__)
REINTENTABLES = {401, 403, 408, 425, 429}  # + todo 5xx y la falta de respuesta
MOTIVO_PAUSADA = "La cuenta está pausada: el interruptor está apagado"
MOTIVO_RECONEXION = "La cuenta necesita reconectarse: no se contesta hasta entonces"
MAX_TEXTO_INTERACCION = 500


class BotNoResponde(Exception):
    """El bot no aceptó el evento por ahora: se deshace y se reintenta en la próxima pasada."""


def crudo_hash(ev: EventoEntrante, payload: dict) -> str:
    return hashlib.sha256(json.dumps(payload, sort_keys=True, default=str).encode()).hexdigest()


def evento_para_bot(ev: EventoEntrante, payload: dict) -> dict:
    """El evento normalizado como lo espera `POST /v1/redes/eventos` (nunca el nombre real, solo el id)."""
    base = {
        "evento_id": ev.evento_id,
        "red": ev.red.upper(),
        "cuenta_externa": ev.cuenta_externa,
        "ocurrio_en": ev.ocurrio_en.isoformat(),
        "persona": {
            "id_externo": ev.persona.id_externo,
            **({"usuario": ev.persona.usuario[:64]} if ev.persona.usuario else {}),
        },
        "crudo_hash": crudo_hash(ev, payload),
        "tipo": ev.tipo.value,
    }
    if ev.tipo == TipoEvento.MENSAJE:
        base |= {
            "mensaje_id": ev.mensaje_id or ev.id_proveedor,
            "texto": ev.texto,
            "adjuntos": [{"tipo": str(a.get("tipo", "desconocido"))[:32]} for a in ev.adjuntos],
            "respuesta_a_historia": ev.respuesta_a_historia,
            "mencion_historia": ev.mencion_historia,
            "ref": ev.ref,
        }
    elif ev.tipo == TipoEvento.BOTON:
        base |= {"payload": ev.payload, "mid": ev.mensaje_id}
    elif ev.tipo == TipoEvento.LEIDO:
        base |= {"marca": ev.marca}
    return {k: v for k, v in base.items() if v is not None}


class Procesador:
    def __init__(
        self,
        almacen: Almacen,
        bot: ClienteBot,
        ajustes: AjustesPortero | None = None,
        latidos: Latidos | None = None,
        reloj: Callable[[], datetime] | None = None,
        numero_whatsapp: str = "",
    ) -> None:
        self.almacen, self.bot = almacen, bot
        self.aj = ajustes or AjustesPortero()
        self.latidos = latidos or Latidos()
        self.reloj = reloj or (lambda: datetime.now(UTC))
        self.numero = numero_whatsapp

    def pasar(self, limite: int = 100) -> int:
        with self.almacen.conexion() as conn:
            filas = conn.execute(
                """SELECT e.id, e.cuenta_id, e.payload FROM portero_evento e
                WHERE e.estado='PENDIENTE' ORDER BY e.recibido_en, e.id LIMIT %s""",
                (limite,),
            ).fetchall()
        hechos = 0
        bloqueadas: set[tuple] = set()  # personas con un evento que el bot no aceptó: se conserva su orden
        for f in filas:
            ev = evento_de_dict(f["payload"])
            clave_persona = (str(f["cuenta_id"]), ev.persona.id_externo if ev.persona else "")
            if clave_persona in bloqueadas:
                continue
            try:
                self._procesar(f, ev)
                hechos += 1
            except BotNoResponde:
                bloqueadas.add(clave_persona)
            except Exception as exc:
                log.error("evento %s falló: %s", f["id"], type(exc).__name__)
                with self.almacen.conexion() as conn:
                    conn.execute(
                        "UPDATE portero_evento SET estado='FALLIDO', error=%s WHERE id=%s",
                        (f"{type(exc).__name__}: {exc}"[:300], f["id"]),
                    )
        self.latidos.late("eventos")
        return hechos

    # --- un evento ---
    def _procesar(self, f: dict, ev: EventoEntrante) -> None:
        with self.almacen.conexion() as conn:
            cuenta = datos.cuenta_por_id(conn, f["cuenta_id"])
            nota = None
            if cuenta["estado"] in ("PAUSADA", "REQUIERE_RECONEXION"):
                nota = MOTIVO_PAUSADA if cuenta["estado"] == "PAUSADA" else MOTIVO_RECONEXION
                if ev.tipo == TipoEvento.COMENTARIO:
                    self._interaccion_sin_regla(conn, cuenta, ev, nota)
            elif ev.tipo == TipoEvento.COMENTARIO:
                self._comentario(conn, cuenta, ev)
            elif ev.tipo in (TipoEvento.MENSAJE, TipoEvento.BOTON, TipoEvento.LEIDO):
                self._al_bot(ev, f["payload"])
            conn.execute(
                "UPDATE portero_evento SET estado='PROCESADO', error=%s WHERE id=%s", (nota, f["id"])
            )

    def _al_bot(self, ev: EventoEntrante, payload: dict) -> None:
        cuerpo = evento_para_bot(ev, payload)
        self._entregar(cuerpo, ev.evento_id)

    def _entregar(self, cuerpo: dict, clave: str) -> None:
        codigo = self.bot.entregar(cuerpo, clave)
        if codigo is not None and 200 <= codigo < 300:
            return
        if codigo is None or codigo in REINTENTABLES or codigo >= 500:
            raise BotNoResponde(f"El bot respondió {codigo}")
        raise ValueError(f"El bot rechazó el evento ({codigo})")  # 4xx definitivo: queda FALLIDO

    # --- comentarios ---
    def _interaccion_sin_regla(self, conn, cuenta: dict, ev: EventoEntrante, motivo: str) -> None:
        conn.execute(
            """INSERT INTO portero_interaccion(id, cuenta_id, regla_id, persona_externa, tipo, id_externo,
            publicacion_externa, texto, resultado, motivo)
            VALUES (%s,%s,NULL,%s,'COMENTARIO',%s,%s,%s,'IGNORADO',%s)
            ON CONFLICT DO NOTHING""",
            (
                nuevo_id(),
                cuenta["id"],
                ev.persona.id_externo,
                ev.comentario_id,
                ev.publicacion,
                (ev.texto or "")[:MAX_TEXTO_INTERACCION],
                motivo,
            ),
        )

    def _estado(self, conn, cuenta_id, ev: EventoEntrante, ahora: datetime) -> tuple[Estado, frozenset[str]]:
        persona = ev.persona.id_externo
        privadas = {
            r["id_externo"]
            for r in conn.execute(
                """SELECT id_externo FROM portero_interaccion WHERE cuenta_id=%s AND id_externo=%s
                AND pierna_privada NOT IN ('NA','SALTADA')""",
                (cuenta_id, ev.comentario_id),
            )
        }
        publicas = {
            (r["persona_externa"], r["publicacion_externa"] or "")
            for r in conn.execute(
                """SELECT persona_externa, publicacion_externa FROM portero_interaccion
                WHERE cuenta_id=%s AND persona_externa=%s AND pierna_publica IN ('PENDIENTE','ENVIADA')
                AND creado_en > %s""",
                (cuenta_id, persona, ahora - timedelta(hours=1)),
            )
        }
        conteo = {
            str(r["regla_id"]): r["n"]
            for r in conn.execute(
                """SELECT regla_id, count(*) AS n FROM portero_interaccion
                WHERE cuenta_id=%s AND resultado='COINCIDIO' AND creado_en > %s AND regla_id IS NOT NULL
                GROUP BY regla_id""",
                (cuenta_id, ahora - timedelta(hours=1)),
            )
        }
        ya = frozenset(
            r["campana_codigo"]
            for r in conn.execute(
                """SELECT DISTINCT g.campana_codigo FROM portero_interaccion i
                JOIN portero_regla g ON g.id = i.regla_id
                WHERE i.cuenta_id=%s AND i.persona_externa=%s AND i.resultado='COINCIDIO'
                AND i.pierna_privada IN ('PENDIENTE','ENVIADA','INCIERTA')
                AND g.campana_codigo IS NOT NULL""",
                (cuenta_id, persona),
            )
        )
        return Estado(frozenset(privadas), frozenset(publicas), conteo), ya

    def _comentario(self, conn, cuenta: dict, ev: EventoEntrante) -> None:
        ahora = self.reloj()
        reglas = [
            flujo.regla_de_fila(r)
            for r in conn.execute(
                "SELECT * FROM portero_regla WHERE activa AND (cuenta_id=%s OR cuenta_id IS NULL)",
                (cuenta["id"],),
            )
        ]
        estado, ya = self._estado(conn, cuenta["id"], ev, ahora)
        er = flujo.evento_de_comentario(ev, str(cuenta["id"]), ya)
        plan = flujo.planificar(er, reglas, estado, ahora)
        nuevas = {}
        for d in plan.resolucion.visibles():
            fila = conn.execute(
                """INSERT INTO portero_interaccion(id, cuenta_id, regla_id, persona_externa, tipo, id_externo,
                publicacion_externa, texto, resultado, motivo, pierna_publica, pierna_privada)
                VALUES (%s,%s,%s,%s,'COMENTARIO',%s,%s,%s,%s,%s,%s,%s)
                ON CONFLICT (cuenta_id, id_externo, regla_id) DO NOTHING RETURNING id""",
                (
                    nuevo_id(),
                    cuenta["id"],
                    d.regla_id,
                    ev.persona.id_externo,
                    ev.comentario_id,
                    ev.publicacion,
                    (ev.texto or "")[:MAX_TEXTO_INTERACCION],
                    d.resultado,
                    d.motivo[:300],
                    d.pierna_publica,
                    d.pierna_privada,
                ),
            ).fetchone()
            nuevas[d.regla_id] = fila["id"] if fila else None
        g = plan.ganadora
        if g is None:
            if not plan.resolucion.visibles():
                self._interaccion_sin_regla(conn, cuenta, ev, "No hay ninguna regla para este comentario")
            return
        if nuevas.get(g.regla_id) is None:
            return  # ya estaba procesado: reprocesar no repite nada
        interaccion_id = nuevas[g.regla_id]
        if plan.vencida:
            conn.execute(
                """UPDATE portero_interaccion SET pierna_privada='VENCIDA', pierna_publica='SALTADA',
                motivo=%s WHERE id=%s""",
                (flujo.MOTIVO_VENTANA, interaccion_id),
            )
            return
        if g.resultado == "COINCIDIO":
            self._contacto(conn, cuenta, ev, plan, ahora)
        if plan.publica:
            envio_id = uuid4()
            envios.encolar(
                conn,
                envio_id=envio_id,
                red=cuenta["red"],
                cuenta_externa=cuenta["id_externo"],
                comentario_id=ev.comentario_id,
                contenido={"texto": plan.publica.datos["texto"]},
                publica=True,
                origen="portero",
            )
            conn.execute(
                "UPDATE portero_interaccion SET envio_publico_id=%s WHERE id=%s", (envio_id, interaccion_id)
            )
            self._embudo(conn, cuenta, ev, g.regla_id, "RESPUESTA_PUBLICA", ahora)
        if plan.privada:
            self._disparo(conn, cuenta, ev, plan)
            self._embudo(conn, cuenta, ev, g.regla_id, "DM", ahora)
        self._embudo(conn, cuenta, ev, g.regla_id, "COMENTARIO", ahora)

    def _disparo(self, conn, cuenta: dict, ev: EventoEntrante, plan: flujo.Plan) -> None:
        from renaser_conversacion.dominio.redes import interlocutor_red

        def enlace() -> str | None:
            if not self.numero or not cuenta["cuenta_canal_id"]:
                return None
            token = emitir_token(
                conn, cuenta["cuenta_canal_id"], interlocutor_red(cuenta["red"], ev.persona.id_externo)
            )
            if not token:
                return None
            return vinculo.enlace_whatsapp(
                self.numero, token, campana_codigo=plan.regla.campana_codigo if plan.regla else None
            )

        contenido = flujo.contenido_privado(plan.privada, enlace)
        payload = {"disparo": ev.evento_id}
        cuerpo = {
            "evento_id": f"{ev.evento_id}:disparo",
            "red": ev.red.upper(),
            "cuenta_externa": ev.cuenta_externa,
            "ocurrio_en": ev.ocurrio_en.isoformat(),
            "persona": {
                "id_externo": ev.persona.id_externo,
                **({"usuario": ev.persona.usuario[:64]} if ev.persona.usuario else {}),
            },
            "crudo_hash": crudo_hash(ev, payload),
            "tipo": "DISPARO",
            "comentario_id": ev.comentario_id,
            "regla_id": str(plan.regla.id),
            "contenido_inicial": contenido,
            "ventana": "PRIVADA_7D",
        }
        if ev.publicacion:
            cuerpo["publicacion"] = ev.publicacion
        if plan.regla.campana_codigo:
            cuerpo["campana_codigo"] = plan.regla.campana_codigo
        etiqueta = next((e.datos.get("etiqueta") for e in plan.etiquetas), plan.regla.etiqueta)
        if etiqueta:
            cuerpo["etiqueta"] = str(etiqueta)[:64]
        self._entregar(cuerpo, cuerpo["evento_id"])

    def _contacto(self, conn, cuenta: dict, ev: EventoEntrante, plan: flujo.Plan, ahora: datetime) -> None:
        etiqueta = next(
            (e.datos.get("etiqueta") for e in plan.etiquetas), plan.regla.etiqueta if plan.regla else None
        )
        sobre.encolar(
            conn,
            "interacciones",
            {
                "contactos": [
                    {
                        "red": cuenta["red"],
                        "cuenta": f"cuenta:{cuenta['red']}:{cuenta['id_externo']}",
                        "id_externo": ev.persona.id_externo,
                        "usuario": ev.persona.usuario,
                        "campana": plan.regla.campana_codigo if plan.regla else None,
                        "regla": plan.regla.id if plan.regla else None,
                        "publicacion": ev.publicacion,
                        "etiqueta": etiqueta,
                        "ocurrio_en": ev.ocurrio_en.isoformat(),
                    }
                ],
            },
        )

    def _embudo(
        self, conn, cuenta: dict, ev: EventoEntrante, regla_id: str, etapa: str, ahora: datetime
    ) -> None:
        conn.execute(
            """INSERT INTO portero_embudo_dia
            (fecha, cuenta_id, publicacion_externa, regla_id, etapa, personas)
            VALUES (%s,%s,%s,%s,%s,1)
            ON CONFLICT (fecha, cuenta_id, publicacion_externa, regla_id, etapa)
            DO UPDATE SET personas = portero_embudo_dia.personas + 1""",
            (_fecha_lima(ahora), cuenta["id"], ev.publicacion or "", regla_id, etapa),
        )

    def agregados_para_el_crm(self, dias: int = 2) -> int:
        """Sobre con los valores ABSOLUTOS del embudo de los últimos días (el CRM los reemplaza)."""
        with self.almacen.conexion() as conn:
            filas = conn.execute(
                """SELECT e.*, c.red, c.id_externo FROM portero_embudo_dia e
                JOIN portero_cuenta c ON c.id=e.cuenta_id
                WHERE e.fecha >= %s ORDER BY e.fecha""",
                (_fecha_lima(self.reloj()) - timedelta(days=dias),),
            ).fetchall()
            if not filas:
                return 0
            sobre.encolar(
                conn,
                "interacciones",
                {
                    "agregados": [
                        {
                            "fecha": f["fecha"].isoformat(),
                            "cuenta": f"cuenta:{f['red']}:{f['id_externo']}",
                            "publicacion": f["publicacion_externa"] or "sin-publicacion",
                            "regla": str(f["regla_id"]),
                            "etapa": f["etapa"],
                            "personas": f["personas"],
                        }
                        for f in filas
                    ]
                },
            )
        return len(filas)


def _fecha_lima(t: datetime) -> date:
    return (t.astimezone(UTC) - timedelta(hours=5)).date()
