"""Siembra la elección de pago de una persona en la base del bot de la pila E2E (cierre.spec.ts, spec 042, R22).

El bot solo guarda una captura de pago de quien ya tiene un pago pendiente, y ese hecho (a qué registro y campaña
pertenece) lo deja el menú de pago. En la prueba de pantalla no se recorre ese menú: se anota aquí, una sola fila.

Uso: sembrar-eleccion.py <teléfono> <registro_id> <campana_id>   (con E2E_BOT_DB_URL y E2E_BOT_ESQUEMA)
"""

import os
import sys

import psycopg
from psycopg import sql
from psycopg.types.json import Jsonb


def main() -> None:
    telefono, registro, campana = sys.argv[1:4]
    with psycopg.connect(os.environ["E2E_BOT_DB_URL"], autocommit=True) as con:
        con.execute(sql.SQL("SET search_path TO {}, public").format(sql.Identifier(os.environ["E2E_BOT_ESQUEMA"])))
        fila = con.execute(
            """SELECT c.id FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
            WHERE i.interlocutor=%s ORDER BY c.created_at DESC LIMIT 1""",
            (telefono,),
        ).fetchone()
        if fila is None:
            raise SystemExit(f"el bot no tiene conversación con {telefono}")
        con.execute(
            """INSERT INTO pago_eleccion(conversacion_id,registro_id,campana_id,contenido) VALUES(%s,%s,%s,%s)
            ON CONFLICT(conversacion_id) DO UPDATE SET registro_id=EXCLUDED.registro_id,campana_id=EXCLUDED.campana_id""",
            (fila[0], registro, campana, Jsonb({})),
        )
        print(fila[0])


if __name__ == "__main__":
    main()
