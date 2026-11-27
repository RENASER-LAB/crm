"""El SQL del diálogo del testimonio y su bandeja de salida hacia el CRM (spec 044, G6 a G8).

Un pedido por `(persona, referencia)` con su estado; cada hecho que el CRM debe saber (resumen, permiso con
su evidencia, revocación) queda en `testimonio_entrega`, una fila por `(pedido, tipo)`, hasta un 2xx.
"""

from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.modelos import nuevo_id

CERRADOS = ("REVOCADO", "VENCIDO")
ENTREGA = ("RESUMEN", "PERMISO", "VIDEO", "REVOCACION")


class TestimoniosPostgres:
    __test__ = False  # no es una prueba aunque se llame Testimonio...

    @staticmethod
    def vigente(conn, conversacion_id) -> dict | None:
        """El pedido más reciente de la persona que no se revocó ni venció."""
        return conn.execute(
            """SELECT * FROM testimonio_pedido WHERE conversacion_id=%s AND estado<>ALL(%s)
            ORDER BY abierto_en DESC LIMIT 1""",
            (conversacion_id, list(CERRADOS)),
        ).fetchone()

    @staticmethod
    def de_referencia(conn, conversacion_id, referencia: str) -> dict | None:
        return conn.execute(
            "SELECT * FROM testimonio_pedido WHERE conversacion_id=%s AND referencia=%s",
            (conversacion_id, referencia),
        ).fetchone()

    @staticmethod
    def abrir(conn, turno: dict, referencia: str, campana_id=None) -> dict:
        """Abre el pedido (RESUMEN_PEDIDO); si ya había uno para esa referencia, lo devuelve."""
        conn.execute(
            """INSERT INTO testimonio_pedido(id,ambito,cuenta_id,conversacion_id,campana_id,referencia)
            VALUES(%s,%s,%s,%s,%s,%s) ON CONFLICT(conversacion_id,referencia) DO NOTHING""",
            (nuevo_id(), turno["ambito"], turno["cuenta_id"], turno["id"], campana_id, referencia),
        )
        return TestimoniosPostgres.de_referencia(conn, turno["id"], referencia)

    @staticmethod
    def actualizar(conn, pedido_id, estado: str, **campos) -> None:
        """Cambia el estado y los campos dados (resumen, permiso, permiso_evidencia, resumen_via, crm_id)."""
        sets, valores = ["estado=%s", "actualizado_en=now()", "revision=revision+1"], [estado]
        for nombre, valor in campos.items():
            sets.append(f"{nombre}=%s")
            valores.append(Jsonb(valor) if nombre == "permiso_evidencia" else valor)
        conn.execute(f"UPDATE testimonio_pedido SET {', '.join(sets)} WHERE id=%s", (*valores, pedido_id))  # noqa: S608

    @staticmethod
    def encolar_entrega(conn, pedido_id, tipo: str, carga: dict) -> None:
        """Una entrega por `(pedido, tipo)`; repetirla no duplica."""
        assert tipo in ENTREGA
        conn.execute(
            """INSERT INTO testimonio_entrega(id,pedido_id,tipo,carga) VALUES(%s,%s,%s,%s)
            ON CONFLICT(pedido_id,tipo) DO NOTHING""",
            (nuevo_id(), pedido_id, tipo, Jsonb(carga)),
        )

    @staticmethod
    def reclamar_entrega(conn, t, plazo) -> dict | None:
        """La siguiente entrega pendiente, en el orden en que nació dentro de su pedido (el CRM crea el
        testimonio con el resumen: el permiso y la revocación esperan a que el anterior llegue)."""
        return conn.execute(
            """UPDATE testimonio_entrega SET siguiente_en=%(plazo)s WHERE id=(
            SELECT e.id FROM testimonio_entrega e WHERE e.entrega='PENDIENTE' AND e.siguiente_en<=%(t)s
            AND NOT EXISTS (SELECT 1 FROM testimonio_entrega a WHERE a.pedido_id=e.pedido_id
                            AND a.entrega='PENDIENTE' AND a.creada_en<e.creada_en)
            ORDER BY e.creada_en LIMIT 1 FOR UPDATE SKIP LOCKED) RETURNING *""",
            {"t": t, "plazo": t + plazo},
        ).fetchone()

    @staticmethod
    def cerrar_entrega(conn, fila: dict, entrega: str | None, siguiente) -> None:
        """`entrega` ENVIADA o RECHAZADA la cierra; `None` la deja PENDIENTE para `siguiente`."""
        if entrega:
            conn.execute("UPDATE testimonio_entrega SET entrega=%s WHERE id=%s", (entrega, fila["id"]))
        else:
            conn.execute(
                "UPDATE testimonio_entrega SET intentos=intentos+1,siguiente_en=%s WHERE id=%s",
                (siguiente, fila["id"]),
            )

    @staticmethod
    def nombre_de(conn, turno: dict) -> str | None:
        """El nombre que la persona dijo al bot (observación) o, si no dijo ninguno, el de su perfil.

        «Con mi nombre» exige un nombre: sin él, el CRM rechaza el permiso y se perdería en silencio."""
        fila = conn.execute(
            """SELECT o.valor FROM observacion o JOIN conversacion c ON c.id=o.conversacion_id
            JOIN identidad_canal i ON i.id=c.identidad_id
            WHERE i.ambito=%s AND i.interlocutor=%s AND o.campo='nombre'
            ORDER BY o.created_at DESC LIMIT 1""",
            (turno["ambito"], turno["interlocutor"]),
        ).fetchone()
        if fila:
            return fila["valor"]
        perfil = conn.execute(
            """SELECT evidencia->>'nombre' AS nombre FROM identidad_canal WHERE ambito=%s AND interlocutor=%s
            AND cuenta_id=%s""",
            (turno["ambito"], turno["interlocutor"], turno["cuenta_id"]),
        ).fetchone()
        return (perfil or {}).get("nombre") or None
