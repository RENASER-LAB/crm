"""Seguimiento a quien no responde (spec 036, R5–R9): programar, detener y enviar.

Cada recorrido abierto cuya definición vigente trae `seguimiento.activo` programa sus pasos contando desde
la ancla: el último mensaje SALIENTE que no es del propio seguimiento. La tabla `seguimiento_envio` es la
agenda y, a la vez, la garantía de que un paso no sale dos veces (R9): su clave única (recorrido, ancla,
paso) y el hecho de marcar ENVIADO en la misma transacción que encola el envío.

- R5 programar: `programar` inserta los pasos de la ancla y cancela los de otras anclas.
- R6 detener: `detener` cancela lo pendiente si la persona escribió, pidió la baja, pagó o se inscribió. El
  envío vuelve a comprobarlo bajo el bloqueo de la conversación, así que un mensaje que llega entre dos
  vueltas tampoco recibe el paso siguiente.
- R7 ventana: un TEXTO fuera de las 24 h queda OMITIDO; solo la plantilla aprobada sale fuera de ellas.
- R8 horario y topes: cada envío pasa por la política común del bot (`rechazar` y el calendario de contacto);
  si el calendario lo rechaza, el paso vuelve a PENDIENTE con la fecha que da (`retry_after`).
- R9: el paso se marca ENVIADO con su `envio_id` en la misma transacción que crea el envío; lo demás lo hace
  el despachador común. Ni un reinicio ni dos workers lo repiten.
"""

import re
from dataclasses import dataclass
from datetime import datetime, timedelta
from typing import NamedTuple
from uuid import UUID

from psycopg.types.json import Jsonb
from pydantic import ValidationError

from renaser_conversacion.agentes.conocimiento import publicaciones
from renaser_conversacion.dominio import calendario, recorridos
from renaser_conversacion.dominio.atencion import auditar
from renaser_conversacion.dominio.contratos import PasoSeguimiento, SeguimientoRecorrido
from renaser_conversacion.dominio.envios_crm import configuracion_calendario, conteos_calendario
from renaser_conversacion.dominio.experimento import EnvioAB, elegir_texto
from renaser_conversacion.dominio.gestos import sin_respuesta_sql
from renaser_conversacion.dominio.modelos import ahora, digest, nuevo_id
from renaser_conversacion.dominio.politica import decision_calendario, rechazar
from renaser_conversacion.dominio.vinculo_red import suprimida
from renaser_conversacion.infraestructura.experimentos import ExperimentosPostgres
from renaser_conversacion.infraestructura.postgres import bloquear_sujeto

ORIGEN = "SEGUIMIENTO"
# A-03: el seguimiento es para quien está en el recorrido y todavía no se inscribió.
ESTADOS_ACTIVOS = ("INTERES", "INSCRIPCION", "CONDICIONES", "CHECKOUT")
ESTADOS_DE_PAGO = ("PAGO_CONFIRMADO", "PREPARACION")
VENTANA = timedelta(hours=24)
HORIZONTE = timedelta(days=8)  # una ancla más vieja que el paso más lejano (7 días) ya no programa nada

REINTENTO_TOPE = timedelta(minutes=10)  # el tope de envíos por hora se libera solo
VIGENCIA_ENVIO = timedelta(minutes=10)
VIGENCIA_PERMISO_CAMPANA = timedelta(minutes=30)
# Un paso que ya se pasó más de esto (se encendió el seguimiento tarde, o el worker estuvo caído) no sale:
# sin esta guarda saldrían juntos todos los atrasados.
ATRASO_MAXIMO = timedelta(hours=2)


SIN_NOMBRE = "amigo(a)"  # la plantilla no admite una variable vacía

MOTIVO_ESTADO = """CASE WHEN r.estado_canonico IN ('PAGO_CONFIRMADO','PREPARACION') THEN 'pago'
                   ELSE 'inscrito' END"""


def primer_nombre(nombre: str | None) -> str:
    partes = (nombre or "").split()
    return partes[0] if partes else ""


def poner_nombre(texto: str, nombre: str) -> str:
    """Llena `{nombre}`. Sin nombre se quita junto con su coma («{nombre}, ¿te llegó?» → «¿Te llegó?»)."""
    if nombre:
        return texto.replace("{nombre}", nombre)
    quitado = re.sub(r"\{nombre\}\s*[,:;]?\s*", "", texto).strip()
    # La primera letra pasa a mayúscula aunque la preceda «¿» o «¡».
    return re.sub(r"[^\W\d_]", lambda m: m.group(0).upper(), quitado, count=1)


def seguimiento_de(definicion: dict | None) -> SeguimientoRecorrido | None:
    """El seguimiento de una definición; None si no lo trae, está apagado o no es válido."""
    bruto = (definicion or {}).get("seguimiento")
    if not bruto:
        return None
    try:
        seguimiento = SeguimientoRecorrido.model_validate(bruto)
    except ValidationError:
        return None
    return seguimiento if seguimiento.activo and seguimiento.pasos else None


class Armado(NamedTuple):
    """Lo que sale de armar un envío: contenido, plantilla local, permiso nuevo y, si el paso mide A/B, su
    experimento (el cuarto campo es opcional: las alertas del equipo arman tuplas de tres)."""

    contenido: dict
    plantilla: dict | None
    permiso: dict | None
    experimento: EnvioAB | None = None


@dataclass(frozen=True)
class Salida:
    """Qué pasó al pedir un envío a la política: el envío encolado, o la razón por la que no salió."""

    envio_id: UUID | None
    razon: str | None = None
    decision: object | None = None


class Omitir(Exception):
    """El paso no puede salir sin romper una regla: queda OMITIDO con este motivo."""


class SeguimientoNoResponde:
    def __init__(self, almacen, reloj=ahora):
        self.almacen, self.reloj = almacen, reloj

    # ---- una vuelta (cada minuto) ----
    def una_vez(self, limite: int = 20) -> bool:
        """Detiene, programa y envía lo vencido. Devuelve si hizo algo."""
        t = self.reloj()
        hubo = self.detener(t) > 0
        hubo = self.programar(t) > 0 or hubo
        for sid in self._vencidos(t, limite):
            hubo = self.enviar(sid, t) or hubo
        return hubo

    # ---- R6: detener ----
    @staticmethod
    def _cancelar(conn, t: datetime, sid=None) -> int:
        """Cancela los pasos pendientes cuya persona respondió, pidió la baja, pagó o se inscribió."""
        return conn.execute(
            f"""UPDATE seguimiento_envio s SET estado='CANCELADO',motivo=x.motivo,revision=s.revision+1,
            updated_at=%(t)s
            FROM (SELECT p.id, CASE
                WHEN EXISTS(SELECT 1 FROM supresion b WHERE b.ambito=p.ambito
                    AND b.interlocutor=i.interlocutor) THEN 'baja'
                WHEN NOT r.abierto THEN CASE WHEN r.motivo_cierre='BAJA' THEN 'baja'
                    ELSE 'recorrido_cerrado' END
                WHEN NOT (r.estado_canonico = ANY(%(activos)s)) THEN {MOTIVO_ESTADO}
                WHEN COALESCE(vv.definicion, rv.definicion) #>> '{{seguimiento,activo}}'
                    IS DISTINCT FROM 'true' THEN 'apagado'
                WHEN a.id IS NULL THEN 'ancla_perdida'
                WHEN EXISTS(SELECT 1 FROM mensaje e WHERE e.conversacion_id=r.conversacion_id
                    AND e.direccion='ENTRANTE' AND e.secuencia>a.secuencia
                    AND NOT {sin_respuesta_sql("e")}) THEN 'respondio'
                END AS motivo
              FROM seguimiento_envio p JOIN recorrido r ON r.id=p.recorrido_id
              JOIN recorrido_version rv ON rv.campana_id=r.campana_id AND rv.version=r.version
              LEFT JOIN recorrido_version vv ON vv.campana_id=r.campana_id AND vv.vigente
              JOIN conversacion c ON c.id=r.conversacion_id JOIN identidad_canal i ON i.id=c.identidad_id
              LEFT JOIN mensaje a ON a.id=p.ancla_mensaje_id
              WHERE p.estado='PENDIENTE' AND p.flujo='seguimiento'
                AND (%(sid)s::uuid IS NULL OR p.id=%(sid)s::uuid)) x
            WHERE s.id=x.id AND x.motivo IS NOT NULL AND s.estado='PENDIENTE'""",
            {"t": t, "activos": list(ESTADOS_ACTIVOS), "sid": sid},
        ).rowcount

    def detener(self, t: datetime) -> int:
        with self.almacen.conexion() as conn:
            return self._cancelar(conn, t)

    # ---- R5: programar ----
    def _candidatos(self, conn, t: datetime) -> list[dict]:
        """Recorridos con seguimiento activo cuya última ancla todavía no tiene sus pasos programados."""
        return conn.execute(
            """SELECT r.id AS recorrido_id, r.ambito, r.conversacion_id,
              COALESCE(vv.definicion, rv.definicion) AS definicion,
              a.id AS ancla_id, a.occurred_at AS ancla_en
            FROM recorrido r
            JOIN recorrido_version rv ON rv.campana_id=r.campana_id AND rv.version=r.version
            LEFT JOIN recorrido_version vv ON vv.campana_id=r.campana_id AND vv.vigente
            JOIN conversacion c ON c.id=r.conversacion_id
            JOIN identidad_canal i ON i.id=c.identidad_id
            JOIN cuenta_canal cc ON cc.id=c.cuenta_id
            JOIN LATERAL (
              SELECT m.id, m.secuencia, m.occurred_at FROM mensaje m
              LEFT JOIN envio e ON e.mensaje_id=m.id
              WHERE m.conversacion_id=r.conversacion_id AND m.direccion='SALIENTE' AND m.procedencia='VIVO'
                AND (e.id IS NULL OR (e.estado<>'RECHAZADO' AND e.origen<>%(origen)s))
                AND m.secuencia > COALESCE((SELECT max(x.secuencia) FROM mensaje x
                  WHERE x.conversacion_id=r.conversacion_id AND x.direccion='ENTRANTE'
                  AND NOT """
            + sin_respuesta_sql("x")
            + """), 0)
              -- El PRIMER saliente tras el último entrante: otro mensaje nuestro (recordatorio, manual)
              -- no reinicia la serie; solo la reinicia que la persona responda (R5: exactamente 5).
              ORDER BY m.secuencia ASC LIMIT 1) a ON true
            WHERE r.abierto AND r.estado_canonico = ANY(%(activos)s) AND cc.proveedor='whatsapp'
              AND COALESCE(vv.definicion, rv.definicion) #>> '{seguimiento,activo}' = 'true'
              AND a.occurred_at > %(t)s - %(horizonte)s
              AND NOT EXISTS(SELECT 1 FROM mensaje x WHERE x.conversacion_id=r.conversacion_id
                AND x.direccion='ENTRANTE' AND x.secuencia>a.secuencia AND NOT """
            + sin_respuesta_sql("x")
            + """)
              AND NOT EXISTS(SELECT 1 FROM seguimiento_envio s WHERE s.recorrido_id=r.id
                AND s.flujo='seguimiento' AND s.ancla_mensaje_id=a.id)
              AND NOT EXISTS(SELECT 1 FROM supresion b WHERE b.ambito=r.ambito
                AND b.interlocutor=i.interlocutor)
            ORDER BY a.occurred_at LIMIT 200""",
            {"origen": ORIGEN, "activos": list(ESTADOS_ACTIVOS), "t": t, "horizonte": HORIZONTE},
        ).fetchall()

    def programar(self, t: datetime) -> int:
        """Inserta los pasos de cada ancla nueva y cancela los pendientes de las anteriores."""
        with self.almacen.conexion() as conn:
            candidatos = self._candidatos(conn, t)
        insertados = 0
        for f in candidatos:
            seguimiento = seguimiento_de(f["definicion"])
            if seguimiento is None:
                continue
            with self.almacen.conexion() as conn:
                conn.execute("SELECT 1 FROM recorrido WHERE id=%s FOR UPDATE", (f["recorrido_id"],))
                conn.execute(
                    """UPDATE seguimiento_envio SET estado='CANCELADO',motivo='nueva_ancla',
                    revision=revision+1,updated_at=%s
                    WHERE recorrido_id=%s AND flujo='seguimiento' AND estado='PENDIENTE'
                    AND ancla_mensaje_id<>%s""",
                    (t, f["recorrido_id"], f["ancla_id"]),
                )
                for indice, paso in enumerate(seguimiento.pasos):
                    insertados += conn.execute(
                        """INSERT INTO seguimiento_envio(id,ambito,recorrido_id,ancla_mensaje_id,paso,
                        programado_en,created_at,updated_at) VALUES(%s,%s,%s,%s,%s,%s,%s,%s)
                        ON CONFLICT(recorrido_id,ancla_mensaje_id,flujo,paso) DO NOTHING""",
                        (
                            nuevo_id(),
                            f["ambito"],
                            f["recorrido_id"],
                            f["ancla_id"],
                            indice,
                            f["ancla_en"] + timedelta(minutes=paso.tras_minutos),
                            t,
                            t,
                        ),
                    ).rowcount
        return insertados

    # ---- R7–R9: enviar ----
    def _vencidos(self, t: datetime, limite: int) -> list:
        with self.almacen.conexion() as conn:
            return [
                f["id"]
                for f in conn.execute(
                    """SELECT id FROM seguimiento_envio WHERE estado='PENDIENTE' AND flujo='seguimiento'
                    AND programado_en<=%s ORDER BY programado_en,id LIMIT %s""",
                    (t, limite),
                ).fetchall()
            ]

    @staticmethod
    def _cerrar(conn, s, estado: str, motivo: str | None, t: datetime, envio_id=None, programado_en=None):
        conn.execute(
            """UPDATE seguimiento_envio SET estado=%s,motivo=%s,envio_id=%s,programado_en=%s,
            revision=revision+1,updated_at=%s WHERE id=%s""",
            (estado, motivo, envio_id, programado_en or s["programado_en"], t, s["id"]),
        )

    def enviar(self, sid, t: datetime) -> bool:
        """Toma un paso vencido, lo vuelve a comprobar bajo bloqueo y lo marca ENVIADO al encolar su envío."""
        with self.almacen.conexion() as conn:
            f = conn.execute(
                """SELECT s.ambito,i.interlocutor,c.cuenta_id,c.id AS conversacion_id FROM seguimiento_envio s
                JOIN recorrido r ON r.id=s.recorrido_id JOIN conversacion c ON c.id=r.conversacion_id
                JOIN identidad_canal i ON i.id=c.identidad_id WHERE s.id=%s""",
                (sid,),
            ).fetchone()
            if f is None:
                return False
            # Orden común: sujeto -> cuenta -> conversación -> paso.
            bloquear_sujeto(conn, f["ambito"], f["interlocutor"])
            cuenta = conn.execute(
                "SELECT * FROM cuenta_canal WHERE id=%s FOR UPDATE", (f["cuenta_id"],)
            ).fetchone()
            c = conn.execute(
                """SELECT c.*,i.interlocutor FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
                WHERE c.id=%s FOR UPDATE OF c""",
                (f["conversacion_id"],),
            ).fetchone()
            s = conn.execute(
                "SELECT * FROM seguimiento_envio WHERE id=%s AND estado='PENDIENTE' FOR UPDATE SKIP LOCKED",
                (sid,),
            ).fetchone()
            if s is None or s["programado_en"] > t:
                return False  # otro worker lo tomó, o ya no toca todavía
            if self._cancelar(conn, t, sid):
                return True
            if t - s["programado_en"] > ATRASO_MAXIMO:
                self._cerrar(conn, s, "OMITIDO", "atrasado", t)
                return True
            try:
                self._encolar(conn, s, c, cuenta, t)
            except Omitir as o:
                self._cerrar(conn, s, "OMITIDO", str(o), t)
            return True

    def _definicion(self, conn, r: dict) -> dict:
        """La definición vigente de la campaña (así el texto que se cambia en el panel llega al siguiente
        envío, AC-08); si ya no hay vigente, la versión con la que empezó el recorrido."""
        v = conn.execute(
            """SELECT definicion FROM recorrido_version WHERE campana_id=%s
            ORDER BY vigente DESC, version DESC LIMIT 1""",
            (r["campana_id"],),
        ).fetchone()
        return v["definicion"] if v else {}

    @staticmethod
    def _nombre(conn, r: dict, c: dict) -> str:
        propio = (r["datos"] or {}).get("nombre")
        if not propio:
            f = conn.execute(
                """SELECT valor FROM observacion WHERE conversacion_id=%s AND campo='nombre'
                ORDER BY created_at DESC LIMIT 1""",
                (c["id"],),
            ).fetchone()
            propio = f["valor"] if f else None
        if not propio:
            f = conn.execute(
                "SELECT evidencia->>'nombre' AS nombre FROM identidad_canal WHERE id=%s", (c["identidad_id"],)
            ).fetchone()
            propio = f["nombre"] if f else None
        return primer_nombre(propio)

    def _contenido(
        self, conn, s: dict, paso: PasoSeguimiento, r: dict, c: dict, cuenta: dict, t: datetime
    ) -> Armado | tuple[dict, dict | None, dict | None]:
        """(contenido, plantilla_local, permiso nuevo, experimento). `Omitir` si no se puede armar sin romper
        reglas."""
        datos = recorridos.datos_de_campana(publicaciones(conn, s["ambito"]), r["campana_id"])
        if datos is None:
            raise Omitir("campana_no_publicada")
        nombre = self._nombre(conn, r, c)
        ventana = c["ultima_entrada"] is not None and c["ultima_entrada"] + VENTANA > t
        if paso.tipo == "TEXTO":
            if not ventana:
                raise Omitir("ventana_cerrada")  # R7: jamás texto libre fuera de las 24 h
            semilla = f"seguimiento:{r['id']}:{s['paso']}:{c['interlocutor']}"
            lugar = (str(r["campana_id"]), "seguimiento", str(s["paso"]))
            elegido, ab = elegir_texto(paso.variantes, paso.ab, semilla, lugar, c["interlocutor"])
            texto = recorridos.llenar(poner_nombre(elegido, nombre), datos)
            if texto is None or len(texto) > 1024:
                raise Omitir("sin_dato")
            return Armado(
                {"type": "text", "body": texto},
                None,
                {
                    "finalidad": "SERVICIO",
                    "valid_until": c["ultima_entrada"] + VENTANA,
                    "evidencia": {
                        "message_id": str(self._ultima_entrada(conn, c)["id"]),
                        "origen": "WHATSAPP",
                        "proposito": "seguimiento_sin_respuesta",
                    },
                },
                ab,
            )
        plantilla = conn.execute(
            """SELECT * FROM plantilla_autorizada WHERE ambito=%s AND cuenta_id=%s AND nombre=%s
            AND estado='APROBADA' ORDER BY (idioma='es') DESC, created_at DESC LIMIT 1 FOR SHARE""",
            (s["ambito"], cuenta["id"], paso.plantilla),
        ).fetchone()
        if plantilla is None:
            raise Omitir("plantilla_no_aprobada")
        valores = {"1": nombre or SIN_NOMBRE, "2": datos.get("evento"), "3": datos.get("fecha")}
        if any(valores.get(k) is None for k in plantilla["variables"]):
            raise Omitir("variables_plantilla_invalidas")
        entrante = self._ultima_entrada(conn, c)
        if entrante is None:
            raise Omitir("nunca_escribio")
        contenido = {
            "type": "template",
            "name": plantilla["nombre"],
            "language": plantilla["idioma"],
            "variables": {k: valores[k] for k in plantilla["variables"]},
        }
        permiso = {
            "finalidad": "CAMPANA",
            "valid_until": t + VIGENCIA_PERMISO_CAMPANA,
            "evidencia": {
                "texto": "La persona escribió al número y recibe el seguimiento de la campaña",
                "version": "seguimiento-v1",
                "origen": "ESCRIBIO_AL_NUMERO",
                "mensaje_id": str(entrante["id"]),
                "ultima_entrada": entrante["occurred_at"].isoformat(),
                "plantilla": paso.plantilla,
            },
        }
        return contenido, plantilla, permiso

    @staticmethod
    def _ultima_entrada(conn, c: dict) -> dict | None:
        return conn.execute(
            """SELECT id,occurred_at FROM mensaje WHERE conversacion_id=%s AND direccion='ENTRANTE'
            ORDER BY secuencia DESC LIMIT 1""",
            (c["id"],),
        ).fetchone()

    def _encolar(self, conn, s: dict, c: dict, cuenta: dict, t: datetime) -> None:
        r = conn.execute("SELECT * FROM recorrido WHERE id=%s", (s["recorrido_id"],)).fetchone()
        seguimiento = seguimiento_de(self._definicion(conn, r))
        if seguimiento is None:
            return self._cerrar_cancelado(conn, s, "apagado", t)
        if s["paso"] >= len(seguimiento.pasos):
            return self._cerrar_cancelado(conn, s, "paso_inexistente", t)
        paso = seguimiento.pasos[s["paso"]]
        self.emitir(
            conn,
            s,
            c,
            cuenta,
            r,
            self._contenido(conn, s, paso, r, c, cuenta, t),
            t,
            origen=ORIGEN,
            clave=f"seguimiento:{s['recorrido_id']}:{s['ancla_mensaje_id']}:{s['paso']}",
            accion="envio:seguimiento",
        )

    def emitir(
        self,
        conn,
        s: dict,
        c: dict,
        cuenta: dict,
        r: dict,
        armado: tuple,
        t: datetime,
        *,
        origen,
        clave,
        accion,
    ):
        """Encola el contenido ya armado por la política común y marca el paso ENVIADO; si la política lo
        rechaza, el paso sigue su regla (R8). Es lo que comparten el seguimiento y los flujos (spec 039):
        mismas reglas por envío, mismo calendario, misma garantía de «una vez por paso»."""
        salida = self.encolar(
            conn, c, cuenta, armado, t, origen=origen, clave=clave, campana_id=r["campana_id"]
        )
        if salida.razon:
            return self._rechazado(conn, s, c, cuenta, salida.razon, salida.decision, t, origen)
        if len(armado) > 3 and armado[3] is not None:  # el paso mide A/B: se guarda con el envío (spec 043)
            ExperimentosPostgres.registrar(conn, c, armado[3], salida.envio_id, t)
        self._cerrar(conn, s, "ENVIADO", None, t, envio_id=salida.envio_id)
        auditar(
            conn,
            c,
            "seguimiento",
            accion,
            {"envio_id": str(salida.envio_id), "recorrido_id": str(s["recorrido_id"]), "paso": s["paso"]},
        )
        return True

    def encolar(
        self,
        conn,
        c: dict,
        cuenta: dict,
        armado: tuple,
        t: datetime,
        *,
        origen,
        clave,
        campana_id=None,
        proposito: str | None = None,
        proposito_ref: str | None = None,
    ) -> "Salida":
        """Pasa el contenido ya armado por la política común y, si sale, escribe el mensaje y lo encola.

        No sabe de pasos: quien lo llama (el seguimiento, los flujos o las alertas del equipo, spec 042)
        decide qué hace con el resultado. `armado` es (contenido, plantilla local, permiso nuevo)."""
        contenido, plantilla, permiso, *_ = armado
        permiso_id = nuevo_id()
        aut = {
            "id": permiso_id,
            "revision": 1,
            "ambito": c["ambito"],
            "cuenta_id": cuenta["id"],
            "interlocutor": c["interlocutor"],
            "estado": "VIGENTE",
            **permiso,
        }
        revision = c["revision"] + 1
        config = configuracion_calendario(conn, cuenta["id"])
        enviados = conn.execute(
            """SELECT count(*) AS n FROM envio WHERE conversacion_id=%s
            AND estado IN ('DESPACHANDO','ACEPTADO','INCIERTO') AND origen<>'MANUAL'
            AND created_at>%s - interval '1 hour'""",
            (c["id"], t),
        ).fetchone()["n"]
        contexto = c | {
            "revision": revision,
            "expected_revision": revision,
            "fase": cuenta["fase"],
            "estado_cuenta": cuenta["estado"],
            "bot_pausado": cuenta["bot_pausado"],
            "suprimido": suprimida(conn, c["ambito"], c["interlocutor"]),
            "origen": origen,
            "operador_envio": None,
            "valid_until": t + VIGENCIA_ENVIO,
            "envios_hora": enviados,
            "limite": self.almacen.settings.response_limit,
            "derivacion": False,
            "contenido": contenido,
            "autorizacion_ref": {"id": str(permiso_id), "revision": 1},
            "autorizacion_local": aut,
            "plantilla_local": plantilla,
            "calendario": config,
            "conteos": conteos_calendario(conn, config, cuenta["id"], c["interlocutor"], t),
            "transaccional_pendiente": bool(
                conn.execute(
                    """SELECT 1 FROM envio WHERE conversacion_id=%s AND estado='PENDIENTE'
                    AND origen IN ('AGENDA','INSCRIPCION') LIMIT 1""",
                    (c["id"],),
                ).fetchone()
            ),
        }
        razon = rechazar(contexto, t)
        decision = decision_calendario(contexto, t)
        if razon:
            return Salida(None, razon, decision)
        envio_id, mensaje_id = nuevo_id(), nuevo_id()
        conn.execute(
            """INSERT INTO autorizacion_envio(id,ambito,cuenta_id,interlocutor,finalidad,evidencia,
            valid_until,created_at) VALUES(%s,%s,%s,%s,%s,%s,%s,%s)""",
            (
                permiso_id,
                c["ambito"],
                cuenta["id"],
                c["interlocutor"],
                aut["finalidad"],
                Jsonb(aut["evidencia"]),
                aut["valid_until"],
                t,
            ),
        )
        conn.execute(
            """INSERT INTO mensaje(id,ambito,cuenta_id,conversacion_id,secuencia,direccion,tipo,texto,
            contenido,payload_hash,occurred_at) VALUES(%s,%s,%s,%s,%s,'SALIENTE',%s,%s,%s,%s,%s)""",
            (
                mensaje_id,
                c["ambito"],
                cuenta["id"],
                c["id"],
                c["secuencia"] + 1,
                contenido["type"],
                contenido.get("body", ""),
                Jsonb(contenido),
                digest(contenido),
                t,
            ),
        )
        conn.execute(
            "UPDATE conversacion SET secuencia=secuencia+1,revision=%s WHERE id=%s", (revision, c["id"])
        )
        # Igual que un envío del CRM: no invalida los envíos del CRM ni los pasos del propio seguimiento que
        # ya esperaban en la cola (dos pasos reprogramados a las 08:00 salen juntos: sin esto el primero
        # se rechaza por `revision_obsoleta` en cuanto se encola el segundo). Lo mismo el mensaje y el botón
        # del publicador de grupos (`gpub:`, spec 044), que se encolan uno tras otro a la misma persona.
        conn.execute(
            """UPDATE envio SET expected_revision=%s,revision=revision+1
            WHERE conversacion_id=%s AND estado='PENDIENTE'
            AND (idempotency_key LIKE 'crm:%%' OR idempotency_key LIKE 'seguimiento:%%'
                 OR idempotency_key LIKE 'flujo:%%' OR idempotency_key LIKE 'gpub:%%')
            AND expected_revision=%s""",
            (revision, c["id"], c["revision"]),
        )
        conn.execute(
            """INSERT INTO envio(id,ambito,cuenta_id,conversacion_id,mensaje_id,idempotency_key,payload_hash,
            origen,contenido,autorizacion,expected_revision,valid_until,created_at,proposito,proposito_ref)
            VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s)""",
            (
                envio_id,
                c["ambito"],
                cuenta["id"],
                c["id"],
                mensaje_id,
                clave,
                digest(contenido),
                origen,
                Jsonb(contenido),
                Jsonb({"id": str(permiso_id), "revision": 1}),
                revision,
                t + VIGENCIA_ENVIO,
                t,
                proposito,
                proposito_ref,
            ),
        )
        self._decision(conn, cuenta, c, envio_id, campana_id, decision, t, origen)
        return Salida(envio_id)

    @staticmethod
    def _decision(conn, cuenta, c, envio_id, campana_id, decision, t, origen=ORIGEN) -> None:
        if decision is None:
            return
        conn.execute(
            """INSERT INTO calendario_decision(id,cuenta_id,interlocutor,envio_id,campana_id,clase,decision,
            motivo,retry_after,en) VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s)""",
            (
                nuevo_id(),
                cuenta["id"],
                c["interlocutor"],
                envio_id,
                campana_id,
                calendario.clase(origen),
                decision.decision,
                decision.motivo,
                decision.retry_after,
                t,
            ),
        )

    def _cerrar_cancelado(self, conn, s, motivo: str, t: datetime) -> None:
        self._cerrar(conn, s, "CANCELADO", motivo, t)

    def _rechazado(self, conn, s, c, cuenta, razon: str, decision, t: datetime, origen=ORIGEN) -> None:
        """R8: el calendario manda el paso a la fecha que da; la baja lo cancela; el resto lo omite."""
        if razon == "baja" or (origen == "FLUJO" and razon == "atencion_humana"):
            # Un flujo también se cancela si la conversación pasó a una persona (FR-25).
            return self._cerrar_cancelado(conn, s, razon, t)
        if razon.startswith("calendario_") and decision is not None and decision.retry_after:
            r = conn.execute("SELECT campana_id FROM recorrido WHERE id=%s", (s["recorrido_id"],)).fetchone()
            self._decision(conn, cuenta, c, None, r["campana_id"], decision, t, origen)
            return self._cerrar(conn, s, "PENDIENTE", razon, t, programado_en=decision.retry_after)
        if razon == "tope":
            return self._cerrar(conn, s, "PENDIENTE", razon, t, programado_en=t + REINTENTO_TOPE)
        return self._cerrar(conn, s, "OMITIDO", razon, t)
