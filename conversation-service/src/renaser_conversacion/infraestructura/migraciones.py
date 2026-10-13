import argparse
import hashlib
from importlib.resources import files
from pathlib import Path

import psycopg
from psycopg import sql

from renaser_conversacion.settings import Settings


def aplicar(settings: Settings) -> None:
    esquema = sql.Identifier(settings.database_schema)
    root = Path(__file__).resolve().parents[3] / "migrations"
    recursos = root if root.exists() else files("renaser_conversacion").joinpath("sql")
    scripts = sorted(p for p in recursos.iterdir() if p.name.endswith(".sql"))
    with psycopg.connect(settings.database_url.get_secret_value(), connect_timeout=2) as conn:
        conn.execute("SELECT pg_advisory_xact_lock(77291101)")
        # Con base propia el bot crea su esquema. En la base del CRM lo crea antes el dueño
        # (deploy/conversation-db-init.sql) y el rol del bot no tiene CREATE sobre la base:
        # CREATE SCHEMA IF NOT EXISTS lo exigiría aunque el esquema ya exista.
        existe = conn.execute(
            "SELECT 1 FROM pg_namespace WHERE nspname=%s", (settings.database_schema,)
        ).fetchone()
        if not existe:
            conn.execute(sql.SQL("CREATE SCHEMA {}").format(esquema))
        conn.execute(sql.SQL("SET LOCAL search_path TO {}, public").format(esquema))
        conn.execute("SET LOCAL TIME ZONE 'UTC'")
        conn.execute("""CREATE TABLE IF NOT EXISTS schema_migrations
            (version text PRIMARY KEY, checksum text NOT NULL,
             applied_at timestamptz NOT NULL DEFAULT now())""")
        for script in scripts:
            contenido = script.read_text(encoding="utf-8")
            checksum = hashlib.sha256(contenido.encode()).hexdigest()
            anterior = conn.execute(
                "SELECT checksum FROM schema_migrations WHERE version=%s", (script.name,)
            ).fetchone()
            if anterior:
                if anterior[0] != checksum:
                    raise RuntimeError("Una migración aplicada cambió; crear una versión nueva")
                continue
            conn.execute(contenido)
            conn.execute(
                "INSERT INTO schema_migrations(version,checksum) VALUES(%s,%s)", (script.name, checksum)
            )


if __name__ == "__main__":
    argparse.ArgumentParser(description="Aplica migraciones solo a la base propia configurada").parse_args()
    aplicar(Settings())
    print("Migraciones aplicadas")
