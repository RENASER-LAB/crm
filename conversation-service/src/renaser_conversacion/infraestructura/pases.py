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


class AlertasPostgres:
    """El SQL de las alertas de un pase (spec 042): una fila por nivel, que se reclama una sola vez."""

    @staticmethod
    def abiertos(conn, limite: int) -> list[dict]:
        return conn.execute(
            "SELECT * FROM pase_humano WHERE estado='ABIERTO' ORDER BY abierto_en LIMIT %s", (limite,)
        ).fetchall()

    @staticmethod
    def programar(conn, pase_id, programadas: dict) -> None:
        for nivel, cuando in programadas.items():
            conn.execute(
                """INSERT INTO alerta_pase(id,pase_id,nivel,responsable_nombre,estado,programada_para)
                VALUES(%s,%s,%s,'','PROGRAMADA',%s) ON CONFLICT(pase_id,nivel) DO NOTHING""",
                (nuevo_id(), pase_id, nivel, cuando),
            )

    @staticmethod
    def de_pase(conn, pase_id) -> list[dict]:
        return conn.execute(
            "SELECT * FROM alerta_pase WHERE pase_id=%s ORDER BY nivel", (pase_id,)
        ).fetchall()

    @staticmethod
    def reclamar(conn, pase_id, nivel: int, estado: str, motivo: str | None, responsable, t) -> bool:
        """Pasa la alerta de PROGRAMADA a `estado`; solo uno lo logra, así que nunca sale dos veces."""
        return (
            conn.execute(
                """UPDATE alerta_pase SET estado=%s,motivo=%s,responsable_nombre=%s,destino=%s,
                enviada_en=CASE WHEN %s='ENVIADA' THEN %s END
                WHERE pase_id=%s AND nivel=%s AND estado='PROGRAMADA' RETURNING id""",
                (
                    estado,
                    motivo,
                    responsable.nombre if responsable else "",
                    responsable.telefono if responsable else None,
                    estado,
                    t,
                    pase_id,
                    nivel,
                ),
            ).fetchone()
            is not None
        )

    @staticmethod
    def anotar_envio(conn, pase_id, nivel: int, envio_id) -> None:
        conn.execute(
            "UPDATE alerta_pase SET envio_id=%s WHERE pase_id=%s AND nivel=%s", (envio_id, pase_id, nivel)
        )

    @staticmethod
    def cancelar_las_de_pases_resueltos(conn) -> int:
        """Tomar, cerrar o devolver cancela las alertas que faltan; las ya enviadas quedan en el historial."""
        return len(
            conn.execute(
                """UPDATE alerta_pase a SET estado='OMITIDA',motivo='atendido'
                FROM pase_humano p WHERE a.pase_id=p.id AND a.estado='PROGRAMADA' AND p.estado<>'ABIERTO'
                RETURNING a.id"""
            ).fetchall()
        )

    @staticmethod
    def cancelar_las_programadas(conn, motivo: str) -> int:
        """Alertas apagadas: las que faltan se omiten y el pase puede volver al bot."""
        return len(
            conn.execute(
                "UPDATE alerta_pase SET estado='OMITIDA',motivo=%s WHERE estado='PROGRAMADA' RETURNING id",
                (motivo,),
            ).fetchall()
        )

    @staticmethod
    def marcar_fallidas(conn) -> int:
        """Un envío que el canal rechazó deja la alerta FALLIDA; la cadena sigue."""
        return len(
            conn.execute(
                """UPDATE alerta_pase a SET estado='FALLIDA',motivo=coalesce(e.motivo,'rechazado')
                FROM envio e WHERE a.envio_id=e.id AND a.estado='ENVIADA' AND e.estado='RECHAZADO'
                RETURNING a.id"""
            ).fetchall()
        )


def pases():
    """Los pases con su SQL en Postgres: lo que usan el cierre del turno, el portero y la atención humana."""
    from renaser_conversacion.dominio.pase import Pases

    return Pases(PasesPostgres())
