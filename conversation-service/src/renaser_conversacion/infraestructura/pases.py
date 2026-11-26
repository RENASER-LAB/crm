"""El SQL del pase a una persona (spec 042). Usa la conexión de quien lo llama: va en su transacción."""

from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.modelos import nuevo_id


class PasesPostgres:
    @staticmethod
    def abrir_o_actualizar(conn, convo: dict, origen: str, motivo: str, resumen: str):
        """Un pase abierto por conversación: otro derivar cambia motivo y resumen, no la hora de apertura."""
        return conn.execute(
            """INSERT INTO pase_humano(id,ambito,cuenta_id,conversacion_id,origen,motivo,resumen)
            VALUES(%s,%s,%s,%s,%s,%s,%s)
            ON CONFLICT (conversacion_id) WHERE estado='ABIERTO'
            DO UPDATE SET motivo=EXCLUDED.motivo,resumen=EXCLUDED.resumen
            RETURNING id,(xmax=0) AS nuevo""",
            (nuevo_id(), convo["ambito"], convo["cuenta_id"], convo["id"], origen, motivo, resumen),
        ).fetchone()

    @staticmethod
    def resolver(conn, conversacion_id, estado: str, desde: tuple[str, ...], por: str | None):
        """`ABIERTO`/`ATENDIDO` -> `estado`; repetirlo no cambia nada."""
        return conn.execute(
            """UPDATE pase_humano SET estado=%s,resuelto_en=now(),resuelto_por=%s
            WHERE conversacion_id=%s AND estado=ANY(%s) RETURNING id,ambito""",
            (estado, por, conversacion_id, list(desde)),
        ).fetchone()

    @staticmethod
    def nombre_de(conn, conversacion_id) -> str | None:
        fila = conn.execute(
            """SELECT valor FROM observacion WHERE conversacion_id=%s AND campo='nombre'
            ORDER BY created_at DESC LIMIT 1""",
            (conversacion_id,),
        ).fetchone()
        return fila["valor"] if fila else None

    @staticmethod
    def vigentes(conn, conversaciones: list) -> dict:
        """`{conversacion_id: (pase, alertas)}` del pase abierto o atendido más reciente de cada una."""
        pases = conn.execute(
            """SELECT DISTINCT ON (conversacion_id) * FROM pase_humano
            WHERE conversacion_id=ANY(%s::uuid[]) AND estado<>'CERRADO'
            ORDER BY conversacion_id,abierto_en DESC""",
            (conversaciones,),
        ).fetchall()
        alertas = conn.execute(
            "SELECT * FROM alerta_pase WHERE pase_id=ANY(%s::uuid[]) ORDER BY nivel",
            ([p["id"] for p in pases],),
        ).fetchall()
        return {p["conversacion_id"]: (p, [a for a in alertas if a["pase_id"] == p["id"]]) for p in pases}

    @staticmethod
    def auditar(conn, ambito: str, conversacion_id, actor: str, accion: str, datos: dict) -> None:
        conn.execute(
            "INSERT INTO auditoria(id,ambito,actor,accion,entidad,datos) VALUES(%s,%s,%s,%s,%s,%s)",
            (nuevo_id(), ambito, actor, accion, str(conversacion_id), Jsonb(datos)),
        )


def pases():
    """Los pases con su SQL en Postgres: lo que usan el cierre del turno, el portero y la atención humana."""
    from renaser_conversacion.dominio.pase import Pases

    return Pases(PasesPostgres())
