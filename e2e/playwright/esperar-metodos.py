"""Espera la definición publicada por el CRM local en el catálogo de la pila E2E."""
import os
import sys
import time
from urllib.parse import urlsplit
from uuid import UUID

import psycopg
from psycopg import sql

url = os.environ["E2E_BOT_DB_URL"]
esquema = os.environ["E2E_BOT_ESQUEMA"]
if urlsplit(url).hostname != "127.0.0.1" or urlsplit(url).port != 15434 or not esquema.startswith("e2e_grupos_"):
    raise SystemExit("Solo para la pila local de ensayo")
with psycopg.connect(url, autocommit=True) as conn:
    conn.execute(sql.SQL("SET search_path TO {}, public").format(sql.Identifier(esquema)))
    # El catálogo se refresca cada 60 s. Debe caber una vuelta completa y un reintento.
    limite = time.monotonic() + 90
    while time.monotonic() < limite:
        if conn.execute(
            "SELECT 1 FROM recorrido_version WHERE campana_id=%s AND vigente", (UUID(sys.argv[1]),)
        ).fetchone():
            break
        time.sleep(0.4)
    else:
        raise SystemExit("El bot no recibió la publicación de la campaña")
