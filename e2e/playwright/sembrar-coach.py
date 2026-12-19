"""Adelanta el reloj de lo que la prueba de pantalla del coach (coach.spec.ts, spec 043) no puede esperar de verdad.

  envejecer-conversacion <teléfono>      el último mensaje pasó hace 3 h: el ciclo queda cerrado y el coach lo califica (base del bot)
  envejecer-envios <experimento>         los envíos del experimento fueron hace 49 h: el CRM los mide a las 48 h (base del CRM)
  cliente <teléfono con +> <evento_id>   la persona pasa a la etapa Cliente (una venta del tablero) (base del CRM)

Con E2E_BOT_DB_URL, E2E_BOT_ESQUEMA y E2E_CRM_DB_URL de la pila.
"""

import os
import sys

import psycopg
from psycopg import sql


def bot(sentencia: str, *params) -> int:
    with psycopg.connect(os.environ["E2E_BOT_DB_URL"], autocommit=True) as con:
        con.execute(sql.SQL("SET search_path TO {}, public").format(sql.Identifier(os.environ["E2E_BOT_ESQUEMA"])))
        return con.execute(sentencia, params).rowcount


def crm(sentencia: str, *params) -> int:
    with psycopg.connect(os.environ["E2E_CRM_DB_URL"], autocommit=True) as con:
        return con.execute(sentencia, params).rowcount


def main() -> None:
    orden, args = sys.argv[1], sys.argv[2:]
    if orden == "envejecer-conversacion":
        # El canal falso de la pila no manda el acuse de lectura de WhatsApp.
        bot(
            """UPDATE envio SET delivery='delivered', revision=revision+1
            WHERE estado='ACEPTADO' AND origen='RESPUESTA' AND provider_id LIKE 'fake-%%'
            AND conversacion_id IN (
            SELECT c.id FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id WHERE i.interlocutor=%s)""",
            args[0],
        )
        n = bot(
            """UPDATE mensaje SET occurred_at=occurred_at-interval '3 hours',revision=revision+1 WHERE conversacion_id IN (
            SELECT c.id FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id WHERE i.interlocutor=%s)""",
            args[0],
        )
    elif orden == "envejecer-envios":
        n = crm("UPDATE crm.experimento_envio SET enviado_en=now()-interval '49 hours' WHERE experimento_id=%s::uuid", args[0])
    elif orden == "cliente":
        n = crm(
            "INSERT INTO crm.oportunidad_etapa (telefono_normalizado, evento_id, etapa, autor, creado_en) "
            "VALUES (%s, %s::uuid, 'CLIENTE', 'e2e', now())",
            args[0],
            args[1],
        )
    else:
        raise SystemExit(f"orden desconocida: {orden}")
    if n < 1:
        raise SystemExit(f"{orden}: no cambió ninguna fila")


if __name__ == "__main__":
    main()
