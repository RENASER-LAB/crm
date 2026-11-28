"""Los envíos de un paso A/B en PostgreSQL (spec 043, FR-12). Solo SQL: no decide nada.

La fila nace en la misma transacción que el envío y es única por `(ámbito, experimento, interlocutor)`: una
persona, una variante por experimento; repetir el envío no la duplica. `entregado_en` queda vacío hasta que
el CRM acepta el registro (`workers/experimentos.py`).
"""

from datetime import datetime

from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.experimento import EnvioAB
from renaser_conversacion.dominio.modelos import nuevo_id


class ExperimentosPostgres:
    @staticmethod
    def registrar(conn, c: dict, ab: EnvioAB, envio_id, t: datetime) -> bool:
        """Guarda qué variante recibió la persona; `False` si ya tenía una en este experimento."""
        fila = conn.execute(
            """INSERT INTO experimento_envio(id,ambito,cuenta_id,conversacion_id,experimento,variante,
            interlocutor,envio_id,enviado_en,campana_id,flujo,paso,textos)
            VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s)
            ON CONFLICT (ambito,experimento,interlocutor) DO NOTHING RETURNING id""",
            (
                nuevo_id(),
                c["ambito"],
                c["cuenta_id"],
                c["id"],
                ab.experimento,
                ab.variante,
                c["interlocutor"],
                envio_id,
                t,
                ab.campana_id,
                ab.flujo,
                ab.paso,
                Jsonb(list(ab.textos)),
            ),
        ).fetchone()
        return fila is not None
