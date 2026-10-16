"""Importar el historial reciente de una cuenta conectada para verlo en la Bandeja (spec 014).

REGLA CRÍTICA: lo importado es SOLO HISTORIA. Este módulo lee de Meta (`Canal.conversaciones_recientes`, solo
GET) y lo entrega al bot en `POST /v1/redes/historial`, que lo guarda marcado `IMPORTADO` con su fecha
original. Por diseño NO importa ni usa `eventos` (reglas, embudo, vínculo con WhatsApp), `envios` ni `cupos`:
no escribe en `portero_evento`, `portero_envio` ni en el cupo, así que ninguna regla se evalúa, nada se
responde y ningún contador de envíos se mueve. Una prueba verifica esa lista de imports.

Funciona con la cuenta apagada (PAUSADA): solo lee. Se dispara solo UNA vez al conectar (el trabajador mira
las cuentas con `historial_estado` vacío) y a mano con el botón «Traer conversaciones recientes» de la
consola (vía `POST /interno/v1/cuentas/{cuenta}/importar-recientes`). Entre dos importaciones de la misma
cuenta pasan al menos `ESPERA` segundos: es el freno que respeta el límite de llamadas de Meta, y a la vez
el candado contra dos importaciones a la vez.
"""

from __future__ import annotations

import logging
import re
from collections.abc import Callable
from datetime import UTC, datetime, timedelta
from typing import Any

from psycopg.types.json import Jsonb

from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.portero import datos
from renaser_conversacion.portero.ajustes import AjustesPortero
from renaser_conversacion.portero.canales.historia import (
    AVISO_ACCESO_INSTAGRAM,
    ConversacionHistoria,
    ErrorHistoria,
)
from renaser_conversacion.portero.canales.registro import RegistroCanales
from renaser_conversacion.portero.workers.bot import ClienteBot
from renaser_conversacion.portero.workers.latido import Latidos

log = logging.getLogger(__name__)

ESPERA = timedelta(minutes=5)  # entre dos importaciones de la misma cuenta
ESPERA_REINTENTO = timedelta(minutes=15)  # tras un fallo pasajero, antes de que el trabajador reintente
MAX_INTENTOS_AUTOMATICOS = 3
ID_PERSONA = re.compile(r"^[A-Za-z0-9_.:\-]{1,128}$")
ID_MENSAJE = re.compile(r"^[A-Za-z0-9_.:=\-]{1,200}$")
AVISO_VACIO = "Meta no devolvió ninguna conversación reciente de esta cuenta."


def _iso(f: datetime) -> str:
    return f.astimezone(UTC).isoformat()


def cuerpo_para_bot(fila: dict, conversaciones: list[ConversacionHistoria]) -> tuple[dict, int]:
    """La historia como la espera `POST /v1/redes/historial`. Devuelve también cuántos mensajes se descartaron
    por tener un id que el bot no acepta."""
    descartados = 0
    salida: list[dict[str, Any]] = []
    for c in conversaciones:
        if not ID_PERSONA.match(c.persona_id):
            descartados += len(c.mensajes)
            continue
        mensajes = []
        for m in c.mensajes:
            if not ID_MENSAJE.match(m.id):
                descartados += 1
                continue
            mensajes.append(
                {
                    "mensaje_id": m.id,
                    "de": m.de,
                    "texto": (m.texto or "")[:4096] or None,
                    "ocurrio_en": _iso(m.ocurrio_en),
                }
            )
        if mensajes:
            persona: dict[str, str] = {"id_externo": c.persona_id}
            if c.usuario:
                persona["usuario"] = c.usuario
            if c.nombre:
                persona["nombre"] = c.nombre
            salida.append({"persona": persona, "mensajes": mensajes})
    cuerpo = {"red": fila["red"].upper(), "cuenta_externa": fila["id_externo"], "conversaciones": salida}
    return cuerpo, descartados


class Importador:
    def __init__(
        self,
        almacen: Almacen,
        canales: RegistroCanales,
        bot: ClienteBot,
        ajustes: AjustesPortero,
        latidos: Latidos | None = None,
        reloj: Callable[[], datetime] | None = None,
    ) -> None:
        self.almacen, self.canales, self.bot, self.aj = almacen, canales, bot, ajustes
        self.latidos = latidos or Latidos()
        self.reloj = reloj or (lambda: datetime.now(UTC))

    # --- disparo automático: una vez al conectar ---
    def pendientes(self) -> list[dict]:
        with self.almacen.conexion() as conn:
            return conn.execute(
                """SELECT * FROM portero_cuenta
                WHERE credencial_cifrada IS NOT NULL AND cuenta_canal_id IS NOT NULL
                AND red IN ('instagram','messenger') AND estado IN ('ACTIVA','PAUSADA')
                AND historial_intentos < %s
                AND (historial_estado IS NULL
                     OR (historial_estado='ERROR'
                         AND coalesce((historial_resumen->>'transitorio')::boolean, false)
                         AND historial_en < now() - %s))
                ORDER BY created_at""",
                (MAX_INTENTOS_AUTOMATICOS, ESPERA_REINTENTO),
            ).fetchall()

    def pasar(self) -> int:
        hechas = 0
        for fila in self.pendientes():
            r = self.importar(fila["id"])
            hechas += bool(r) and r.get("estado") in ("OK", "ERROR")
        self.latidos.late("historial")
        return hechas

    # --- una importación ---
    def importar(self, cuenta_id) -> dict | None:
        """Importa una cuenta. None = la cuenta no existe. Nunca lanza por Meta ni por el bot: devuelve el
        resultado con `estado` OK | ERROR | ESPERA y un `aviso` en lenguaje simple."""
        with self.almacen.conexion() as conn:
            fila = datos.cuenta_por_id(conn, cuenta_id)
            if fila is None:
                return None
            reclamada = conn.execute(
                """UPDATE portero_cuenta SET historial_en=now(), historial_intentos=historial_intentos+1
                WHERE id=%s AND (historial_en IS NULL OR historial_en < now() - %s) RETURNING *""",
                (cuenta_id, ESPERA),
            ).fetchone()
        if reclamada is None:
            return {
                "estado": "ESPERA",
                "aviso": "Ya se trajeron las conversaciones hace un momento. Espera unos minutos.",
            }
        try:
            resultado = self._leer_y_entregar(reclamada)
        except ErrorHistoria as e:
            resultado = {
                "estado": "ERROR",
                "codigo": e.codigo,
                "aviso": e.aviso,
                "transitorio": e.transitorio,
            }
        except Exception as exc:  # nunca el mensaje: podría traer la URL
            log.warning("importación de %s lanzó %s", reclamada["red"], type(exc).__name__)
            resultado = {
                "estado": "ERROR",
                "codigo": "interno",
                "aviso": "No se pudieron traer las conversaciones. Vuelve a intentarlo en unos minutos.",
                "transitorio": True,
            }
        self._guardar(reclamada["id"], resultado)
        return resultado

    def _leer_y_entregar(self, fila: dict) -> dict:
        if fila["estado"] == "REQUIERE_RECONEXION":
            raise ErrorHistoria(
                "reconectar", "Esta cuenta necesita reconectarse antes de traer sus conversaciones."
            )
        if fila["estado"] == "LIMITADA":
            raise ErrorHistoria(
                "limitada",
                "Meta tiene frenada esta cuenta por límites. Espera a que se reanude.",
                transitorio=True,
            )
        canal = self.canales.de(fila["red"])
        if canal is None or not hasattr(canal, "conversaciones_recientes"):
            raise ErrorHistoria("sin_soporte", "Esta red todavía no permite traer conversaciones.")
        cuenta = datos.a_cuenta_red(fila, self.aj.clave_transito.get_secret_value())
        if not cuenta.credencial:
            raise ErrorHistoria(
                "reconectar", "Falta la credencial de la cuenta. Reconéctala para traer conversaciones."
            )
        conversaciones = canal.conversaciones_recientes(cuenta)
        if not conversaciones:
            aviso = AVISO_VACIO
            if fila["red"] == "instagram":
                aviso += " Si esperabas verlas, revisa que esté activado «Permitir acceso a los mensajes»: "
                aviso += AVISO_ACCESO_INSTAGRAM
            return {
                "estado": "OK",
                "conversaciones": 0,
                "mensajes_nuevos": 0,
                "mensajes_repetidos": 0,
                "aviso": aviso,
            }
        cuerpo, descartados = cuerpo_para_bot(fila, conversaciones)
        http, respuesta = self.bot.historial(cuerpo)
        if http is None or not 200 <= http < 300 or respuesta is None:
            raise ErrorHistoria(
                "bot",
                "Se leyeron las conversaciones, pero no se pudieron guardar. Inténtalo en unos minutos.",
                transitorio=True,
            )
        omitidas = int(respuesta.get("omitidas_con_trafico", 0))
        r: dict[str, Any] = {
            "estado": "OK",
            "conversaciones": int(respuesta.get("conversaciones", 0)),
            "mensajes_nuevos": int(respuesta.get("mensajes_nuevos", 0)),
            "mensajes_repetidos": int(respuesta.get("mensajes_repetidos", 0)),
            "omitidas_con_trafico": omitidas,
            "descartados": descartados + int(respuesta.get("descartados", 0)),
        }
        if omitidas:
            r["aviso"] = f"{omitidas} conversación(es) ya tenían mensajes en vivo y no se tocaron."
        return r

    def _guardar(self, cuenta_id, r: dict) -> None:
        with self.almacen.conexion() as conn:
            conn.execute(
                "UPDATE portero_cuenta SET historial_estado=%s, historial_resumen=%s WHERE id=%s",
                (r["estado"], Jsonb(r), cuenta_id),
            )
