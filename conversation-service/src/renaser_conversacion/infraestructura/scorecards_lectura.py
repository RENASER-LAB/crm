"""Lo que se lee de las calificaciones del coach (spec 043, FR-08, FR-18). Solo lectura y con permiso.

Cada consulta se limita a las cuentas de la credencial y exige su permiso: `metrics:read` para la vista de
promedios, `chat:read` para la de una conversación y `crm:coach` para el resumen de la semana, que sale sin
teléfonos ni texto de mensajes (solo cifras y las mejoras que sugirió el coach).
"""

from datetime import date, datetime, time, timedelta
from uuid import UUID

from renaser_conversacion.agentes.conocimiento import publicaciones
from renaser_conversacion.dominio.ganadora import BorradorGanadora, borrador_de
from renaser_conversacion.dominio.modelos import ErrorDominio
from renaser_conversacion.dominio.presupuesto import LIMA
from renaser_conversacion.dominio.scorecard import Puntaje
from renaser_conversacion.infraestructura.scorecards import ScorecardsPostgres

LIMITE = 100
TOP_MEJORAS = 5
_FILTRO = """estado='CALIFICADA' AND cuenta_id=ANY(%(cuentas)s::uuid[]) AND ambito=%(ambito)s
AND calificada_en>=%(desde)s AND calificada_en<%(hasta)s"""


def _prohibido() -> ErrorDominio:
    return ErrorDominio("fuera_de_ambito", "Permiso o cuenta no autorizados", 403)


def lunes_de(dia: date) -> date:
    return dia - timedelta(days=dia.weekday())


def rango_de_semana(dia: date) -> tuple[datetime, datetime]:
    lunes = datetime.combine(lunes_de(dia), time.min, tzinfo=LIMA)
    return lunes, lunes + timedelta(days=7)


def rango_de_dias(desde: date, hasta: date) -> tuple[datetime, datetime]:
    """`hasta` es inclusive."""
    return (
        datetime.combine(desde, time.min, tzinfo=LIMA),
        datetime.combine(hasta + timedelta(days=1), time.min, tzinfo=LIMA),
    )


class ScorecardsLectura:
    def __init__(self, almacen):
        self.almacen = almacen

    @staticmethod
    def _cuentas(principal: dict, scope: str, cuenta_id: UUID | None = None) -> list[UUID]:
        if scope not in principal["scopes"]:
            raise _prohibido()
        if cuenta_id is not None:
            if cuenta_id not in principal["cuentas"]:
                raise _prohibido()
            return [cuenta_id]
        return list(principal["cuentas"])

    @staticmethod
    def _cuentas_de_marca(conn, ambito: str, marca_id: str) -> set[str]:
        """Los números de la marca, según lo que ella publica (`facts.cuentas`)."""
        cuentas: set[str] = set()
        for p in publicaciones(conn, ambito):
            contenido = p.get("contenido") or {}
            facts = contenido.get("facts") or {}
            if contenido.get("type") == "MARCA" and str(facts.get("marca_id")) == marca_id:
                cuentas |= {str(c) for c in facts.get("cuentas") or []}
        return cuentas

    def _alcance(self, conn, principal, scope, cuenta_id, marca_id) -> list[UUID]:
        cuentas = self._cuentas(principal, scope, cuenta_id)
        if marca_id is not None:
            de_la_marca = self._cuentas_de_marca(conn, principal["ambito"], str(marca_id))
            cuentas = [c for c in cuentas if str(c) in de_la_marca]
        return cuentas

    def lista(self, principal, cuenta_id, marca_id, semana: date | None, limite: int = LIMITE) -> dict:
        with self.almacen.conexion() as conn:
            cuentas = self._alcance(conn, principal, "metrics:read", cuenta_id, marca_id)
            desde, hasta = rango_de_semana(semana) if semana else (datetime(2000, 1, 1, tzinfo=LIMA),) * 2
            if not semana:
                hasta = datetime(2100, 1, 1, tzinfo=LIMA)
            p = {"cuentas": cuentas, "ambito": principal["ambito"], "desde": desde, "hasta": hasta}
            items = conn.execute(
                f"SELECT * FROM scorecard WHERE {_FILTRO} ORDER BY calificada_en DESC LIMIT %(limite)s",  # noqa: S608
                p | {"limite": limite},
            ).fetchall()
            promedio = conn.execute(
                f"""SELECT count(puntaje_total) AS calificadas, avg(puntaje_total) AS total
                FROM scorecard WHERE {_FILTRO}""",  # noqa: S608
                p,
            ).fetchone()
            por_numero = conn.execute(
                f"""SELECT cuenta_id AS account_id, count(puntaje_total) AS calificadas,
                avg(puntaje_total) AS total
                FROM scorecard WHERE {_FILTRO} GROUP BY cuenta_id ORDER BY cuenta_id""",  # noqa: S608
                p,
            ).fetchall()
            por_semana = conn.execute(
                f"""SELECT date_trunc('week', calificada_en AT TIME ZONE 'America/Lima')::date AS semana,
                count(puntaje_total) AS calificadas, avg(puntaje_total) AS total
                FROM scorecard WHERE {_FILTRO} GROUP BY 1 ORDER BY 1 DESC""",  # noqa: S608
                p,
            ).fetchall()
        return {"items": items, "promedios": promedio, "por_numero": por_numero, "por_semana": por_semana}

    def de_conversacion(self, principal, conversacion_id) -> dict:
        with self.almacen.conexion() as conn:
            c = conn.execute(
                "SELECT cuenta_id,ambito FROM conversacion WHERE id=%s", (conversacion_id,)
            ).fetchone()
            if c is None or c["ambito"] != principal["ambito"]:
                raise ErrorDominio("no_encontrado", "Conversación no encontrada", 404)
            self._cuentas(principal, "chat:read", c["cuenta_id"])
            fila = conn.execute(
                """SELECT * FROM scorecard WHERE conversacion_id=%s AND estado='CALIFICADA'
                ORDER BY hasta_secuencia DESC LIMIT 1""",
                (conversacion_id,),
            ).fetchone()
        if fila is None:
            raise ErrorDominio("sin_calificar", "La conversación no tiene calificación", 404)
        return fila

    def resumen(self, principal, marca_id, desde: date, hasta: date, incluir_ganadoras: bool) -> dict:
        d, h = rango_de_dias(desde, hasta)
        with self.almacen.conexion() as conn:
            cuentas = self._alcance(conn, principal, "crm:coach", None, marca_id)
            p = {"cuentas": cuentas, "ambito": principal["ambito"], "desde": d, "hasta": h}
            total = conn.execute(
                f"""SELECT count(puntaje_total) AS calificadas, avg(puntaje_total) AS promedio,
                count(*) FILTER (WHERE jsonb_array_length(vetos)>0) AS con_veto
                FROM scorecard WHERE {_FILTRO}""",  # noqa: S608
                p,
            ).fetchone()
            criterios = conn.execute(
                f"""SELECT e.key, avg(e.value::int) AS promedio FROM scorecard,
                jsonb_each_text(puntaje_por_criterio) e WHERE {_FILTRO} AND e.value IS NOT NULL
                GROUP BY e.key""",  # noqa: S608
                p,
            ).fetchall()
            claves = conn.execute(
                f"""SELECT DISTINCT k FROM scorecard, jsonb_object_keys(puntaje_por_criterio) k
                WHERE {_FILTRO}""",  # noqa: S608
                p,
            ).fetchall()
            vetos = conn.execute(
                f"""SELECT v AS nombre, count(*) AS n FROM scorecard, jsonb_array_elements_text(vetos) v
                WHERE {_FILTRO} GROUP BY v""",  # noqa: S608
                p,
            ).fetchall()
            mejoras = conn.execute(
                f"""SELECT m AS texto, count(*) AS veces FROM scorecard, jsonb_array_elements_text(mejoras) m
                WHERE {_FILTRO} GROUP BY m ORDER BY count(*) DESC, m LIMIT %(top)s""",  # noqa: S608
                p | {"top": TOP_MEJORAS},
            ).fetchall()
            ganadoras = self._ganadoras(conn, p) if incluir_ganadoras else []
        promedios = {c["key"]: float(c["promedio"]) for c in criterios}
        return {
            "total": total,
            "por_criterio": {c["k"]: promedios.get(c["k"]) for c in claves},
            "vetos": {v["nombre"]: v["n"] for v in vetos},
            "mejoras": mejoras,
            "ganadoras": ganadoras,
        }

    @staticmethod
    def _ganadoras(conn, p: dict) -> list[tuple[dict, BorradorGanadora]]:
        filas = conn.execute(
            f"SELECT * FROM scorecard WHERE {_FILTRO} AND ganadora ORDER BY puntaje_total DESC LIMIT 20",  # noqa: S608
            p,
        ).fetchall()
        unicas: dict[str, tuple[dict, BorradorGanadora]] = {}  # la misma conversación no se repite
        for f in filas:
            tramo = ScorecardsPostgres.mensajes(conn, f["conversacion_id"], f["hasta_secuencia"])
            mensajes = [(m["direccion"], m["texto"]) for m in tramo]
            puntaje = Puntaje(f["puntaje_total"], f["evaluados"], tuple(f["vetos"]), True)
            if (b := borrador_de(mensajes, puntaje)) and b.huella not in unicas:
                unicas[b.huella] = (f, b)
        return list(unicas.values())
