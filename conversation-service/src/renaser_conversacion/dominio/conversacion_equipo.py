"""El cuarto del equipo (spec 042, FR-15): la conversación de un responsable, que no es un lead.

Es lo único que sabe que un responsable «es» una conversación: el bot no la toma, la Bandeja y las métricas
no la cuentan, y su mensaje no abre un pase.
"""

from renaser_conversacion.dominio.modelos import nuevo_id


class CuartoDelEquipo:
    @staticmethod
    def de(conn, cuenta: dict, telefono: str) -> dict:
        """La conversación del responsable `telefono` en este número, marcada del equipo. Idempotente."""
        identidad = conn.execute(
            """INSERT INTO identidad_canal(id,ambito,cuenta_id,interlocutor) VALUES(%s,%s,%s,%s)
            ON CONFLICT(ambito,cuenta_id,interlocutor) DO UPDATE SET interlocutor=EXCLUDED.interlocutor
            RETURNING id""",
            (nuevo_id(), cuenta["ambito"], cuenta["id"], telefono),
        ).fetchone()
        conn.execute(
            """INSERT INTO conversacion(id,ambito,cuenta_id,identidad_id) VALUES(%s,%s,%s,%s)
            ON CONFLICT(ambito,cuenta_id,identidad_id) DO NOTHING""",
            (nuevo_id(), cuenta["ambito"], cuenta["id"], identidad["id"]),
        )
        conn.execute(
            """UPDATE conversacion SET equipo=true,revision=revision+1
            WHERE identidad_id=%s AND NOT equipo""",
            (identidad["id"],),
        )
        return conn.execute(
            """SELECT c.*,i.interlocutor FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
            WHERE c.identidad_id=%s FOR UPDATE OF c""",
            (identidad["id"],),
        ).fetchone()
