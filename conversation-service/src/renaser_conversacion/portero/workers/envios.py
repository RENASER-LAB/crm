"""Cola de envíos por cuenta del portero (T024).

El bot es el único emisor de cada conversación; el portero solo ejecuta. Cada cuenta tiene su propia cola
(`portero_envio`) y su propio cupo por hora (`portero_cupo`): una cuenta viral agota SU cupo, no el de otras.
Cada pasada toma como máximo UN envío por cuenta (rotación justa).

Garantías:
- Un envío se reclama (`DESPACHANDO`) antes de llamar a Meta; un fallo de red o un lease vencido lo deja
  `INCIERTO` y NUNCA se reintenta: preferimos un mensaje perdido a uno duplicado.
- Solo un rechazo explícito devuelve el cupo.
- Límites o bloqueos de Meta reintentan con espera creciente (máx. 3) y frenan la cuenta si se repiten.
- Una cuenta que no está `ACTIVA` (pausada, limitada, por reconectar) no envía; su cola se conserva.
"""

from __future__ import annotations

import logging
from collections.abc import Mapping
from datetime import datetime
from typing import Any
from uuid import UUID

from psycopg.types.json import Jsonb

from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.portero import datos
from renaser_conversacion.portero.ajustes import AjustesPortero
from renaser_conversacion.portero.canales.errores import TOPE_INTENTOS, espera_para
from renaser_conversacion.portero.canales.puerto import (
    Boton,
    Contenido,
    ContextoEnvio,
    Destino,
    EfectoCuenta,
    EstadoResultado,
    Resultado,
)
from renaser_conversacion.portero.canales.registro import RegistroCanales
from renaser_conversacion.portero.workers import cupos, sobre
from renaser_conversacion.portero.workers.bot import ClienteBot
from renaser_conversacion.portero.workers.latido import Latidos

log = logging.getLogger(__name__)

MAX_TEXTO = 2000
MAX_BOTONES = 3
PRIORIDAD_BOTON = 10  # la respuesta a un botón va antes que las de reglas
PRIORIDAD_DEFECTO = 100
MOTIVO_SIN_CREDENCIAL = "La cuenta no tiene una credencial utilizable: hay que reconectarla"
MOTIVO_LEASE = "El envío quedó a medias (el proceso se detuvo): no se reintenta; mira el mensaje directo"
ACUSE = {"ENTREGADO": "ENTREGADO", "RECHAZADO_DEFINITIVO": "RECHAZADO", "INCIERTO": "INCIERTO"}
PIERNA = {"ENTREGADO": "ENVIADA", "RECHAZADO": "FALLIDA", "INCIERTO": "INCIERTA"}


class ErrorEnvio(Exception):
    def __init__(self, codigo: str, mensaje: str, status: int = 422) -> None:
        super().__init__(mensaje)
        self.codigo, self.mensaje, self.status = codigo, mensaje, status


def clase_de(cuerpo: Mapping[str, Any]) -> str:
    if cuerpo.get("publica"):
        return "PUBLICA"
    return "PRIVADA" if cuerpo.get("comentario_id") else "DM"


def contenido_normalizado(raw: Mapping[str, Any]) -> dict[str, Any]:
    """Acepta el contenido del bot (`{type, body, buttons[{id, title}]}`) o el propio (`{texto, botones}`)."""
    if "type" in raw:
        texto = str(raw.get("body") or raw.get("caption") or "")
        botones = [
            {"titulo": str(b.get("title", ""))[:20], "payload": str(b.get("id", ""))[:256]}
            for b in (raw.get("buttons") or ())
            if isinstance(b, Mapping)
        ]
        return {"texto": texto, **({"botones": botones} if botones else {})}
    return dict(raw)


def encolar(
    conn,
    *,
    envio_id: UUID | str,
    red: str | None,
    cuenta_externa: str,
    persona_id: str | None = None,
    comentario_id: str | None = None,
    contenido: Mapping[str, Any],
    ventana: str | None = None,
    prioridad: int = PRIORIDAD_DEFECTO,
    publica: bool = False,
    origen: str = "bot",
) -> dict:
    """Encola idempotente por `envio_id`. Devuelve {"estado", "duplicado"}. Lanza `ErrorEnvio`."""
    if not persona_id and not comentario_id:
        raise ErrorEnvio("destino_requerido", "Se necesita persona o comentario")
    if publica and not comentario_id:
        raise ErrorEnvio("destino_requerido", "Una respuesta pública necesita el comentario")
    contenido = contenido_normalizado(contenido)
    if not str(contenido.get("texto") or "").strip():
        raise ErrorEnvio("contenido_requerido", "El mensaje no puede ir vacío")
    if len(contenido["texto"]) > MAX_TEXTO or len(contenido.get("botones") or ()) > MAX_BOTONES:
        raise ErrorEnvio("contenido_excedido", "El mensaje pasa de 2000 caracteres o de 3 botones")
    cuentas = datos.cuentas_externas(conn, cuenta_externa, red)
    if not cuentas:
        raise ErrorEnvio("cuenta_desconocida", "Cuenta de red desconocida", 404)
    if len(cuentas) > 1:
        raise ErrorEnvio("cuenta_ambigua", "Indica la red de la cuenta")
    cuenta = cuentas[0]
    cuerpo = {
        "origen": origen,
        "persona_id": persona_id,
        "comentario_id": comentario_id,
        "publica": publica,
        "contenido": dict(contenido),
        "ventana": ventana,
    }
    clase = clase_de(cuerpo)
    fila = conn.execute(
        """INSERT INTO portero_envio(id, cuenta_id, clase, cuerpo, prioridad)
        VALUES (%s, %s, %s, %s, %s) ON CONFLICT (id) DO NOTHING RETURNING id""",
        (envio_id, cuenta["id"], clase, Jsonb(cuerpo), prioridad),
    ).fetchone()
    if fila:
        if comentario_id and not publica and origen == "bot":
            # La pierna privada de ese comentario ya tiene envío: así el resultado vuelve a su interacción.
            conn.execute(
                """UPDATE portero_interaccion SET envio_bot_id=%s WHERE cuenta_id=%s AND id_externo=%s
                AND tipo='COMENTARIO' AND pierna_privada='PENDIENTE' AND envio_bot_id IS NULL""",
                (envio_id, cuenta["id"], comentario_id),
            )
        elif persona_id and not comentario_id and not publica and origen == "bot":
            # El DM que abrió una regla de DM/mención/historia: su resultado vuelve a esa interacción.
            conn.execute(
                """UPDATE portero_interaccion SET envio_bot_id=%s WHERE id=(
                SELECT id FROM portero_interaccion WHERE cuenta_id=%s AND persona_externa=%s
                AND tipo<>'COMENTARIO' AND pierna_privada='PENDIENTE' AND envio_bot_id IS NULL
                ORDER BY creado_en DESC LIMIT 1)""",
                (envio_id, cuenta["id"], persona_id),
            )
        return {"estado": "PENDIENTE", "duplicado": False}
    actual = conn.execute("SELECT estado FROM portero_envio WHERE id=%s", (envio_id,)).fetchone()
    return {"estado": actual["estado"], "duplicado": True}


def _contenido(raw: Mapping[str, Any]) -> Contenido:
    botones = tuple(
        Boton(str(b.get("titulo", "")), url=b.get("url"), payload=b.get("payload"))
        for b in raw.get("botones") or ()
    )
    return Contenido(str(raw.get("texto", "")), botones)


class Despachador:
    def __init__(
        self,
        almacen: Almacen,
        canales: RegistroCanales,
        bot: ClienteBot,
        ajustes: AjustesPortero | None = None,
        latidos: Latidos | None = None,
    ) -> None:
        self.almacen = almacen
        self.canales = canales
        self.bot = bot
        self.aj = ajustes or AjustesPortero()
        self.latidos = latidos or Latidos()

    # --- una pasada ---
    def pasar(self) -> int:
        """Toma un envío por cuenta con cupo y lo ejecuta. Devuelve cuántos envió (o intentó)."""
        self.recuperar_vencidos()
        self.reanudar_cuentas_frenadas()
        lote = self._tomar_lote()
        for fila, ventana in lote:
            self._ejecutar(fila, ventana)
        self.reintentar_acuses()
        self.latidos.late("envios")
        return len(lote)

    def _tomar_lote(self) -> list[tuple[dict, datetime]]:
        tomados: list[tuple[dict, datetime]] = []
        with self.almacen.conexion() as conn:
            filas = conn.execute(
                """SELECT e.*, c.limites AS cuenta_limites FROM portero_cuenta c
                JOIN LATERAL (
                  SELECT e.* FROM portero_envio e
                  LEFT JOIN portero_cupo q ON q.cuenta_id = e.cuenta_id AND q.clase = e.clase
                       AND q.ventana = date_trunc('hour', now())
                  WHERE e.cuenta_id = c.id AND e.estado = 'PENDIENTE' AND e.no_antes_de <= now()
                    AND (q.usados IS NULL OR q.usados < q.tope)
                  ORDER BY e.prioridad, e.created_at LIMIT 1
                  FOR UPDATE OF e SKIP LOCKED
                ) e ON true
                WHERE c.estado = 'ACTIVA'"""
            ).fetchall()
            for fila in filas:
                ventana = cupos.reservar(
                    conn, fila["cuenta_id"], fila["clase"], fila["cuenta_limites"], self.aj.cupo_inicial_pct
                )
                if ventana is None:
                    continue  # otro proceso agotó el cupo entre la consulta y la reserva
                conn.execute(
                    """UPDATE portero_envio SET estado='DESPACHANDO', intentos=intentos+1,
                    lease_until = now() + make_interval(secs => %s) WHERE id=%s""",
                    (self.aj.lease_s, fila["id"]),
                )
                fila["intentos"] += 1
                tomados.append((fila, ventana))
        return tomados

    def _ejecutar(self, fila: dict, ventana: datetime) -> None:
        with self.almacen.conexion() as conn:
            cuenta_fila = datos.cuenta_por_id(conn, fila["cuenta_id"])
        canal = self.canales.de(cuenta_fila["red"])
        cuenta = datos.a_cuenta_red(cuenta_fila, self.aj.clave_transito.get_secret_value())
        cuerpo = fila["cuerpo"]
        if canal is None:
            res = Resultado.rechazado(f"No hay adaptador para {cuenta_fila['red']}")
        elif not cuenta.credencial:
            res = Resultado.rechazado(MOTIVO_SIN_CREDENCIAL, EfectoCuenta.REQUIERE_RECONEXION)
        else:
            try:
                if cuerpo.get("publica"):
                    res = canal.responder_comentario(
                        cuenta, cuerpo["comentario_id"], str(cuerpo["contenido"].get("texto", ""))
                    )
                else:
                    destino = Destino(
                        persona_id=cuerpo.get("persona_id"), comentario_id=cuerpo.get("comentario_id")
                    )
                    res = canal.enviar(
                        cuenta,
                        destino,
                        _contenido(cuerpo["contenido"]),
                        ContextoEnvio(str(fila["id"]), cuerpo.get("ventana"), fila["prioridad"]),
                    )
            except Exception as exc:  # el adaptador no debería lanzar; si lo hace, no sabemos si salió
                log.warning("adaptador %s lanzó %s", cuenta_fila["red"], type(exc).__name__)
                res = Resultado.incierto("Error inesperado del adaptador: no se reintenta")
        self._registrar(fila, ventana, res)

    # --- registrar el resultado ---
    def _registrar(self, fila: dict, ventana: datetime, res: Resultado) -> None:
        envio_id, cuenta_id, clase = fila["id"], fila["cuenta_id"], fila["clase"]
        with self.almacen.conexion() as conn:
            estado, detalle = self._estado_final(conn, fila, res)
            if res.estado == EstadoResultado.REINTENTABLE and estado == "PENDIENTE":
                conn.execute(
                    """UPDATE portero_envio SET estado='PENDIENTE', lease_until=NULL, resultado=%s,
                    no_antes_de = now() + make_interval(secs => %s) WHERE id=%s""",
                    (Jsonb(detalle), detalle["despues_s"], envio_id),
                )
            else:
                conn.execute(
                    "UPDATE portero_envio SET estado=%s, lease_until=NULL, resultado=%s WHERE id=%s",
                    (estado, Jsonb(detalle), envio_id),
                )
            # Solo un rechazo (o un reintento que no llegó a salir) devuelve el cupo; lo incierto lo conserva.
            if estado in ("RECHAZADO", "PENDIENTE"):
                cupos.devolver(conn, cuenta_id, clase, ventana)
            if res.efecto == EfectoCuenta.REQUIERE_RECONEXION:
                datos.registrar_error_cuenta(
                    conn, cuenta_id, res.motivo or "Reconectar", "REQUIERE_RECONEXION"
                )
            elif res.efecto == EfectoCuenta.FRENO:
                self._frenar_si_corresponde(conn, cuenta_id, res.motivo or "Límite de Meta")
            elif estado in ("RECHAZADO", "INCIERTO") and res.motivo:
                conn.execute(
                    "UPDATE portero_cuenta SET ultimo_error=%s, ultimo_error_en=now() WHERE id=%s",
                    (res.motivo[:300], cuenta_id),
                )
            if estado in ("ENTREGADO", "RECHAZADO", "INCIERTO"):
                self._anotar_pierna(conn, fila, estado)
        if estado in ("ENTREGADO", "RECHAZADO", "INCIERTO"):
            self._acusar(fila, estado, detalle)

    def _estado_final(self, conn, fila: dict, res: Resultado) -> tuple[str, dict]:
        detalle: dict[str, Any] = {
            "estado": res.estado.value,
            "motivo": res.motivo,
            "id_externo": res.id_externo,
        }
        if res.estado == EstadoResultado.ENTREGADO:
            return "ENTREGADO", detalle
        if res.estado == EstadoResultado.INCIERTO:
            return "INCIERTO", detalle
        if res.estado == EstadoResultado.REINTENTABLE:
            detalle["freno_en"] = conn.execute("SELECT now() AS t").fetchone()["t"].isoformat()
            if fila["intentos"] > TOPE_INTENTOS:  # 1 intento + máx. 3 reintentos
                detalle["estado"], detalle["motivo"] = "RECHAZADO_DEFINITIVO", "saltado: cupo"
                return "RECHAZADO", detalle
            detalle["despues_s"] = espera_para(fila["intentos"]).total_seconds()
            return "PENDIENTE", detalle
        return "RECHAZADO", detalle

    def _frenar_si_corresponde(self, conn, cuenta_id, motivo: str) -> None:
        n = conn.execute(
            """SELECT COALESCE(sum(intentos), 0) AS n FROM portero_envio WHERE cuenta_id=%s
            AND (resultado->>'freno_en')::timestamptz > now() - make_interval(mins => %s)""",
            (cuenta_id, self.aj.freno_minutos),
        ).fetchone()["n"]
        conn.execute(
            "UPDATE portero_cuenta SET ultimo_error=%s, ultimo_error_en=now() WHERE id=%s",
            (motivo[:300], cuenta_id),
        )
        if n >= self.aj.freno_rechazos:
            datos.registrar_error_cuenta(
                conn, cuenta_id, f"Cuenta frenada {self.aj.freno_minutos} min por límites de Meta", "LIMITADA"
            )

    def reanudar_cuentas_frenadas(self) -> int:
        with self.almacen.conexion() as conn:
            return conn.execute(
                """UPDATE portero_cuenta SET estado='ACTIVA'
                WHERE estado='LIMITADA' AND ultimo_error_en < now() - make_interval(mins => %s)""",
                (self.aj.freno_minutos,),
            ).rowcount

    def _anotar_pierna(self, conn, fila: dict, estado: str) -> None:
        pierna = PIERNA[estado]
        if fila["cuerpo"].get("publica"):
            cambiadas = conn.execute(
                "UPDATE portero_interaccion SET pierna_publica=%s WHERE envio_publico_id=%s RETURNING id",
                (pierna, fila["id"]),
            ).fetchall()
        else:
            cambiadas = conn.execute(
                "UPDATE portero_interaccion SET pierna_privada=%s WHERE envio_bot_id=%s RETURNING id",
                (pierna, fila["id"]),
            ).fetchall()
        # El «Registro» del CRM ve cómo terminó cada pierna (enviada, incierta, fallida).
        sobre.resumenes(conn, [c["id"] for c in cambiadas])

    # --- acuse al bot ---
    def _acusar(self, fila: dict, estado: str, detalle: Mapping[str, Any]) -> None:
        if fila["cuerpo"].get("origen") != "bot":
            return
        ok = self.bot.acusar(str(fila["id"]), estado, detalle.get("id_externo"), detalle.get("motivo"))
        if ok:
            with self.almacen.conexion() as conn:
                conn.execute(
                    'UPDATE portero_envio SET resultado = resultado || \'{"acuse":"OK"}\'::jsonb WHERE id=%s',
                    (fila["id"],),
                )

    def reintentar_acuses(self, limite: int = 50) -> int:
        with self.almacen.conexion() as conn:
            filas = conn.execute(
                """SELECT * FROM portero_envio WHERE estado IN ('ENTREGADO','RECHAZADO','INCIERTO')
                AND cuerpo->>'origen' = 'bot' AND COALESCE(resultado->>'acuse','') <> 'OK'
                ORDER BY created_at LIMIT %s""",
                (limite,),
            ).fetchall()
        for f in filas:
            self._acusar(f, f["estado"], f["resultado"] or {})
        return len(filas)

    # --- recuperación ---
    def recuperar_vencidos(self) -> int:
        """Un envío `DESPACHANDO` cuyo lease venció quedó a medias: `INCIERTO`, jamás se reenvía."""
        with self.almacen.conexion() as conn:
            filas = conn.execute(
                """UPDATE portero_envio SET estado='INCIERTO', lease_until=NULL,
                resultado=jsonb_build_object('estado','INCIERTO','motivo',%s::text)
                WHERE estado='DESPACHANDO' AND lease_until < now() RETURNING *""",
                (MOTIVO_LEASE,),
            ).fetchall()
            for f in filas:
                self._anotar_pierna(conn, f, "INCIERTO")
        for f in filas:
            self._acusar(f, "INCIERTO", {"motivo": MOTIVO_LEASE})
        return len(filas)
