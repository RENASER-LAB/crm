"""Las calificaciones del coach en PostgreSQL (spec 043, FR-01, FR-02). Solo SQL: no decide nada.

Un ciclo es `(conversación, última secuencia)` y tiene a lo más una fila (`UNIQUE`): dos workers no califican
lo mismo. Una fila `RECLAMADA` que nadie cerró (el worker cayó) se vuelve a tomar pasado `VIGENCIA_RECLAMO`, y
una `OMITIDA` por el tope diario se vuelve a tomar al día siguiente.
"""

from datetime import datetime, timedelta

from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.coach_calificacion import VERSION_RUBRICA, Calificado
from renaser_conversacion.dominio.modelos import nuevo_id

VIGENCIA_RECLAMO = timedelta(minutes=10)
VENTANA_DE_REVISION = timedelta(
    days=7
)  # no se califica lo anterior: encender el coach no recorre la historia
TOPE_DIARIO = "tope_diario"

_LIBRES = """(s.id IS NULL
    OR (s.estado='RECLAMADA' AND s.created_at < %(vencida)s)
    OR (s.estado='OMITIDA' AND s.motivo=%(tope)s AND s.created_at < %(hoy)s))"""


class ScorecardsPostgres:
    @staticmethod
    def candidatas(conn, t: datetime, inicio_del_dia: datetime, limite: int) -> list[dict]:
        """Conversaciones cuyo último mensaje ya pasó la espera, con lo que `coach_cierre` necesita."""
        return conn.execute(
            f"""SELECT c.id, c.ambito, c.cuenta_id, c.secuencia, c.equipo, i.interlocutor,
            max(m.occurred_at) AS ultimo_mensaje_en,
            count(*) FILTER (WHERE m.direccion='ENTRANTE') AS mensajes_de_la_persona,
            count(*) FILTER (WHERE m.direccion='SALIENTE') AS respuestas
            FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
            JOIN mensaje m ON m.conversacion_id=c.id AND m.secuencia<=c.secuencia
            LEFT JOIN scorecard s ON s.conversacion_id=c.id AND s.hasta_secuencia=c.secuencia
            WHERE NOT c.equipo AND NOT c.postulante AND c.secuencia>0 AND {_LIBRES}
            GROUP BY c.id, i.interlocutor
            HAVING max(m.occurred_at) BETWEEN %(desde)s AND %(hasta)s
            ORDER BY max(m.occurred_at) LIMIT %(limite)s""",  # noqa: S608
            {
                "vencida": t - VIGENCIA_RECLAMO,
                "tope": TOPE_DIARIO,
                "hoy": inicio_del_dia,
                "desde": t - VENTANA_DE_REVISION,
                "hasta": t,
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
            SET estado='RECLAMADA', motivo=NULL, created_at=%(t)s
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
    def mensajes(conn, conversacion_id, hasta_secuencia: int) -> list[tuple[str, str]]:
        filas = conn.execute(
            """SELECT direccion, texto FROM mensaje WHERE conversacion_id=%s AND secuencia<=%s
            AND texto<>'' ORDER BY secuencia""",
            (conversacion_id, hasta_secuencia),
        ).fetchall()
        return [(f["direccion"], f["texto"]) for f in filas]

    @staticmethod
    def estados_del_recorrido(conn, conversacion_id) -> list[str]:
        filas = conn.execute(
            "SELECT estado_canonico FROM recorrido WHERE conversacion_id=%s", (conversacion_id,)
        ).fetchall()
        return [f["estado_canonico"] for f in filas]
