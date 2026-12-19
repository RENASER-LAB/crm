"""Las calificaciones del coach en PostgreSQL (spec 043, FR-01, FR-02). Solo SQL: no decide nada.

Un ciclo es `(conversación, última secuencia)` y tiene a lo más una fila (`UNIQUE`): dos workers no califican
lo mismo. Una fila `RECLAMADA` que nadie cerró (el worker cayó) se vuelve a tomar pasado `VIGENCIA_RECLAMO`, y
una `OMITIDA` por el tope diario se vuelve a tomar al día siguiente.
"""

from datetime import datetime, timedelta

from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.coach_calificacion import VERSION_RUBRICA, Calificado
from renaser_conversacion.dominio.coach_cierre import ESPERA
from renaser_conversacion.dominio.modelos import nuevo_id

VIGENCIA_RECLAMO = timedelta(minutes=10)
VENTANA_DE_REVISION = timedelta(
    days=7
)  # no se califica lo anterior: encender el coach no recorre la historia
TOPE_DIARIO = "tope_diario"

_LIBRES = """(s.id IS NULL
    OR (s.estado='RECLAMADA' AND s.created_at < %(vencida)s)
    OR (s.estado='OMITIDA' AND s.motivo=%(tope)s AND s.created_at < %(hoy)s))"""


# La cola y los borradores del informe deben tener el mismo límite de atribución.
_ENTREGADAS = """LEFT JOIN envio e ON e.mensaje_id=m.id AND e.conversacion_id=m.conversacion_id
    AND e.origen='RESPUESTA' AND e.estado='ACEPTADO' AND e.delivery IN ('read','delivered')"""
_CORTE = """coalesce(max(m.secuencia) FILTER (WHERE m.direccion='SALIENTE' AND e.id IS NULL), 0)"""


class ScorecardsPostgres:
    @staticmethod
    def cuentas(conn) -> list[dict]:
        return conn.execute("SELECT id, ambito, principal FROM cuenta_canal").fetchall()

    @staticmethod
    def candidatas(conn, t: datetime, inicio_del_dia: datetime, limite: int, cuentas: list) -> list[dict]:
        """Solo el tramo del bot posterior a la última intervención ajena o salida sin entrega."""
        if not cuentas:
            return []
        return conn.execute(
            f"""WITH tramos AS (
              SELECT c.id, c.secuencia, max(m.occurred_at) AS ultimo,
                {_CORTE} AS corte
              FROM conversacion c JOIN mensaje m ON m.conversacion_id=c.id AND m.secuencia<=c.secuencia
              {_ENTREGADAS}
              LEFT JOIN scorecard s ON s.conversacion_id=c.id AND s.hasta_secuencia=c.secuencia
              WHERE c.cuenta_id=ANY(%(cuentas)s) AND NOT c.equipo AND NOT c.postulante AND c.secuencia>0
                AND m.procedencia='VIVO' AND {_LIBRES}
              GROUP BY c.id
              HAVING max(m.occurred_at) BETWEEN %(desde)s AND %(hasta)s
            )
            SELECT c.id, c.ambito, c.cuenta_id, c.secuencia, c.equipo, i.interlocutor,
              t.ultimo AS ultimo_mensaje_en,
              count(*) FILTER (WHERE m.direccion='ENTRANTE') AS mensajes_de_la_persona,
              count(*) FILTER (WHERE m.direccion='SALIENTE') AS respuestas
            FROM tramos t JOIN conversacion c ON c.id=t.id JOIN identidad_canal i ON i.id=c.identidad_id
            JOIN mensaje m ON m.conversacion_id=t.id AND m.secuencia>t.corte AND m.secuencia<=t.secuencia
            WHERE m.procedencia='VIVO' AND m.texto<>''
            GROUP BY c.id, i.interlocutor, t.ultimo, t.corte
            HAVING min(m.secuencia) FILTER (WHERE m.direccion='ENTRANTE')
                 < max(m.secuencia) FILTER (WHERE m.direccion='SALIENTE')
            ORDER BY t.ultimo, c.id LIMIT %(limite)s""",  # noqa: S608
            {
                "vencida": t - VIGENCIA_RECLAMO,
                "tope": TOPE_DIARIO,
                "hoy": inicio_del_dia,
                "desde": t - VENTANA_DE_REVISION,
                "hasta": t - ESPERA,
                "cuentas": cuentas,
                "limite": limite,
            },
        ).fetchall()

    @staticmethod
    def reclamar(conn, c: dict, t: datetime, inicio_del_dia: datetime) -> str | None:
        """El id de la fila si este worker se quedó con el ciclo; `None` si otro ya lo tiene o lo calificó."""
        fila = conn.execute(
            """INSERT INTO scorecard AS s(id,ambito,cuenta_id,conversacion_id,hasta_secuencia,estado,
            version_rubrica,created_at) VALUES(%(id)s,%(ambito)s,%(cuenta)s,%(conv)s,%(sec)s,'RECLAMADA',
            %(version)s,%(t)s)
            ON CONFLICT (conversacion_id,hasta_secuencia) DO UPDATE
            SET estado='RECLAMADA', motivo=NULL, created_at=%(t)s, version_rubrica=%(version)s
            WHERE (s.estado='RECLAMADA' AND s.created_at < %(vencida)s)
            OR (s.estado='OMITIDA' AND s.motivo=%(tope)s AND s.created_at < %(hoy)s)
            RETURNING id""",  # noqa: S608
            {
                "id": nuevo_id(),
                "ambito": c["ambito"],
                "cuenta": c["cuenta_id"],
                "conv": c["id"],
                "sec": c["secuencia"],
                "version": VERSION_RUBRICA,
                "t": t,
                "vencida": t - VIGENCIA_RECLAMO,
                "tope": TOPE_DIARIO,
                "hoy": inicio_del_dia,
            },
        ).fetchone()
        return fila["id"] if fila else None

    @staticmethod
    def con_modelo_hoy(conn, inicio_del_dia: datetime) -> int:
        return conn.execute(
            "SELECT count(*) AS n FROM scorecard WHERE estado='CALIFICADA' AND proveedor<>'REGLAS' "
            "AND calificada_en>=%s",
            (inicio_del_dia,),
        ).fetchone()["n"]

    @staticmethod
    def omitir(conn, fila_id: str, motivo: str, t: datetime) -> None:
        conn.execute(
            "UPDATE scorecard SET estado='OMITIDA', motivo=%s, calificada_en=%s WHERE id=%s",
            (motivo, t, fila_id),
        )

    @staticmethod
    def guardar(conn, fila_id: str, r: Calificado, motivo: str | None, t: datetime) -> None:
        conn.execute(
            """UPDATE scorecard SET estado='CALIFICADA', motivo=%s, puntaje_total=%s, puntaje_por_criterio=%s,
            evaluados=%s, vetos=%s, momento_clave=%s, mejoras=%s, proveedor=%s, ganadora=%s, calificada_en=%s
            WHERE id=%s""",
            (
                motivo,
                r.puntaje.total,
                Jsonb(r.criterios),
                r.puntaje.evaluados,
                Jsonb(list(r.puntaje.vetos)),
                r.momento_clave,
                Jsonb(list(r.mejoras)),
                r.proveedor,
                r.puntaje.ganadora,
                t,
                fila_id,
            ),
        )

    @staticmethod
    def mensajes(conn, conversacion_id, hasta_secuencia: int) -> list[dict]:
        """Recalcula el corte también al leer borradores antiguos. Un cierre deja al chat sin campaña."""
        return conn.execute(
            f"""WITH corte AS (
                SELECT {_CORTE} AS desde FROM mensaje m {_ENTREGADAS}
                WHERE m.conversacion_id=%(cid)s AND m.secuencia<=%(fin)s AND m.procedencia='VIVO'
            )
            SELECT m.direccion,m.texto,m.occurred_at, contexto.campana_id,contexto.estado
            FROM mensaje m CROSS JOIN corte
            LEFT JOIN LATERAL (
              SELECT CASE WHEN ev.tipo<>'CERRADO' THEN r.campana_id END AS campana_id,
                     CASE WHEN ev.tipo='ESTADO' THEN ev.accion END AS estado
              FROM recorrido r JOIN recorrido_evento ev ON ev.recorrido_id=r.id
              WHERE r.conversacion_id=m.conversacion_id AND ev.created_at<=m.occurred_at
                AND ev.tipo IN ('ABIERTO','REABIERTO','ESTADO','CERRADO')
              ORDER BY ev.created_at DESC, ev.id DESC LIMIT 1
            ) contexto ON m.direccion='SALIENTE'
            WHERE m.conversacion_id=%(cid)s AND m.secuencia<=%(fin)s AND m.secuencia>corte.desde
              AND m.procedencia='VIVO' AND m.texto<>'' ORDER BY m.secuencia""",  # noqa: S608
            {"cid": conversacion_id, "fin": hasta_secuencia},
        ).fetchall()
