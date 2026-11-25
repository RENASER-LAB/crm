"""SQL del agente con IA (spec 041): acciones, ofertas de VIP, mediciones y tope diario.

Lo que NO está aquí se reutiliza: el envío sigue siendo `envio` + `Despachador`, la baja es `supresion`.
"""

from uuid import UUID

from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.modelos import nuevo_id

SELECT_MENSAJES = """SELECT m.id,m.cuenta_id,m.secuencia,m.direccion,m.texto,m.occurred_at,
    e.origen AS origen_envio
    FROM mensaje m JOIN conversacion c ON c.id=m.conversacion_id
    JOIN identidad_canal i ON i.id=c.identidad_id
    LEFT JOIN envio e ON e.mensaje_id=m.id
    WHERE m.ambito=%s AND m.cuenta_id=ANY(%s) AND i.interlocutor=%s AND coalesce(m.texto,'')<>''
    AND m.id<>ALL(%s) AND (m.direccion='ENTRANTE' OR e.id IS NULL OR e.estado IN ('ACEPTADO','INCIERTO'))
    ORDER BY m.occurred_at DESC,m.cuenta_id::text DESC,m.secuencia DESC LIMIT 400"""


class RegistroAgente:
    def __init__(self, almacen):
        self.almacen = almacen

    # ---- contexto ----
    def mensajes_de_persona(self, turno: dict, cuentas: list) -> list[dict]:
        """Los mensajes de la persona en TODOS los números de su marca (C8), sin los del turno. Solo lo que
        la persona recibió: un envío rechazado nunca salió."""
        # Las cuentas de la marca llegan como texto (JSON del feed) y la del turno como UUID: una lista mezclada no se envía.
        cuentas = list(dict.fromkeys(UUID(str(c)) for c in [*cuentas, turno["cuenta_id"]]))
        propios = [m["id"] for m in turno["entradas"]]
        with self.almacen.conexion() as conn:
            return conn.execute(
                SELECT_MENSAJES, (turno["ambito"], cuentas, turno["interlocutor"], propios)
            ).fetchall()

    def respuestas_de_hoy(self, turno: dict) -> int:
        """Turnos distintos en que el agente ya respondió en esta conversación durante el día (FR-50): los
        reintentos de un mismo turno no cuentan."""
        with self.almacen.conexion() as conn:
            return conn.execute(
                """SELECT count(*) AS n FROM agente_medicion WHERE conversacion_id=%s AND resultado='MODELO'
                AND created_at>=(date_trunc('day', now() AT TIME ZONE 'America/Lima')
                AT TIME ZONE 'America/Lima')""",
                (turno["id"],),
            ).fetchone()["n"]

    def descartes_seguidos(self, turno: dict) -> int:
        """Descartes consecutivos más recientes de la conversación (FR-20)."""
        with self.almacen.conexion() as conn:
            filas = conn.execute(
                """SELECT resultado FROM agente_medicion WHERE conversacion_id=%s
                ORDER BY created_at DESC LIMIT 5""",
                (turno["id"],),
            ).fetchall()
        n = 0
        for f in filas:
            if f["resultado"] != "DESCARTADO":
                break
            n += 1
        return n

    def vip_ofrecido(self, turno: dict, evento_ref: str) -> bool:
        with self.almacen.conexion() as conn:
            return (
                conn.execute(
                    "SELECT 1 FROM agente_vip_ofrecido WHERE ambito=%s AND interlocutor=%s AND evento_ref=%s",
                    (turno["ambito"], turno["interlocutor"], evento_ref),
                ).fetchone()
                is not None
            )

    # ---- acciones ----
    def accion_previa(self, turno: dict, clave: str) -> dict | None:
        with self.almacen.conexion() as conn:
            return conn.execute(
                "SELECT * FROM agente_accion WHERE ambito=%s AND idempotency_key=%s", (turno["ambito"], clave)
            ).fetchone()

    def anotar_accion(
        self,
        turno: dict,
        orden: int,
        herramienta: str,
        parametros: dict,
        estado: str,
        motivo,
        resultado,
        clave,
        version,
    ) -> None:
        """Una fila por acción; repetir la misma clave no duplica (UNIQUE ambito+clave)."""
        with self.almacen.conexion() as conn:
            conn.execute(
                """INSERT INTO agente_accion(id,ambito,cuenta_id,conversacion_id,turno,orden,herramienta,
                parametros,estado,motivo,resultado,config_version,idempotency_key)
                VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s)
                ON CONFLICT(ambito,idempotency_key) DO NOTHING""",
                (
                    nuevo_id(),
                    turno["ambito"],
                    turno["cuenta_id"],
                    turno["id"],
                    turno["ultima_entrada_secuencia"],
                    orden,
                    herramienta,
                    Jsonb(parametros),
                    estado,
                    motivo,
                    Jsonb(resultado) if resultado is not None else None,
                    version,
                    clave,
                ),
            )

    # ---- medición ----
    def medir(self, turno: dict, resultado: str, **medidas) -> None:
        with self.almacen.conexion() as conn:
            conn.execute(
                """INSERT INTO agente_medicion(id,ambito,cuenta_id,conversacion_id,turno,resultado,proveedor,
                motivo,ms_espera_cola,ms_modelo,ms_total,tokens_entrada,tokens_salida,burbujas,acciones)
                VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s)""",
                (
                    nuevo_id(),
                    turno["ambito"],
                    turno["cuenta_id"],
                    turno["id"],
                    turno["ultima_entrada_secuencia"],
                    resultado,
                    medidas.get("proveedor"),
                    medidas.get("motivo"),
                    medidas.get("ms_espera_cola"),
                    medidas.get("ms_modelo"),
                    medidas.get("ms_total"),
                    medidas.get("tokens_entrada"),
                    medidas.get("tokens_salida"),
                    medidas.get("burbujas"),
                    medidas.get("acciones"),
                ),
            )
