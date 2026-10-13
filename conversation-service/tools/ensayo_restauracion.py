"""Ensayo local de respaldo y restauración (T053, SC-007) con datos ficticios.

Crea una base de origen desechable en el PostgreSQL del compose de desarrollo, aplica las
migraciones, carga un volumen sintético (conversaciones y mensajes), hace `pg_dump -Fc`, restaura
en otra base, compara conteos y huella de mensajes y arranca la API contra la base restaurada hasta
que `/health/ready` responde. Mide cada etapa: la suma es el RTO observado en esta máquina.
Al terminar borra ambas bases. Nunca toca la base del CRM ni otras bases.
"""

import argparse
import io
import json
import os
import socket
import subprocess
import sys
import time
from datetime import UTC, datetime, timedelta
from pathlib import Path
from uuid import uuid4

import httpx
import psycopg
from pydantic import SecretStr

from renaser_conversacion.dominio.modelos import nuevo_id
from renaser_conversacion.infraestructura.migraciones import aplicar
from renaser_conversacion.settings import Settings

RAIZ = Path(__file__).resolve().parents[1]
SERVIDOR = "postgresql://conversation:solo-desarrollo@127.0.0.1:15434"
CONTENEDOR = "renaser-conversation-dev-postgres-1"
ESQUEMA = "conversacion"


def puerto_libre() -> int:
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


def admin(sentencia: str):
    with psycopg.connect(SERVIDOR + "/renaser_conversation", autocommit=True) as conn:
        conn.execute(sentencia)


def cargar(url: str, conversaciones: int, por_conversacion: int):
    base = datetime.now(UTC) - timedelta(days=30)
    with psycopg.connect(url) as conn:
        conn.execute(f"SET search_path TO {ESQUEMA}")
        cuenta = nuevo_id()
        conn.execute(
            """INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase)
            VALUES(%s,'renaser-ensayo','999','SOMBRA')""",
            (cuenta,),
        )
        identidades, convos, mensajes = io.StringIO(), io.StringIO(), io.StringIO()
        for n in range(conversaciones):
            ident, convo = nuevo_id(), nuevo_id()
            identidades.write(f"{ident}\trenaser-ensayo\t{cuenta}\t519{n:08d}\n")
            convos.write(f"{convo}\trenaser-ensayo\t{cuenta}\t{ident}\t{por_conversacion}\n")
            for k in range(1, por_conversacion + 1):
                direccion = "ENTRANTE" if k % 2 else "SALIENTE"
                cuando = (base + timedelta(minutes=n + k)).isoformat()
                texto = f"Mensaje ficticio {k} de la conversación {n}"
                contenido = json.dumps({"type": "text", "body": texto})
                mensajes.write(
                    f"{nuevo_id()}\trenaser-ensayo\t{cuenta}\t{convo}\t{k}\t{direccion}\ttext\t{texto}\t"
                    f"{contenido}\tensayo\t{cuando}\n"
                )
        for tabla, columnas, datos in (
            ("identidad_canal", "id,ambito,cuenta_id,interlocutor", identidades),
            ("conversacion", "id,ambito,cuenta_id,identidad_id,secuencia", convos),
            (
                "mensaje",
                "id,ambito,cuenta_id,conversacion_id,secuencia,direccion,tipo,texto,contenido,payload_hash,occurred_at",
                mensajes,
            ),
        ):
            with conn.cursor().copy(f"COPY {tabla}({columnas}) FROM STDIN") as copia:
                copia.write(datos.getvalue())


def huella(url: str) -> dict:
    with psycopg.connect(url) as conn:
        conn.execute(f"SET search_path TO {ESQUEMA}")
        tablas = [
            r[0]
            for r in conn.execute(
                "SELECT tablename FROM pg_tables WHERE schemaname=%s ORDER BY 1", (ESQUEMA,)
            ).fetchall()
        ]
        conteos = {t: conn.execute(f"SELECT count(*) FROM {t}").fetchone()[0] for t in tablas}
        md5 = conn.execute(
            "SELECT md5(string_agg(id::text||texto||occurred_at::text, ',' ORDER BY id)) FROM mensaje"
        ).fetchone()[0]
    return {"conteos": conteos, "md5_mensajes": md5}


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--conversaciones", type=int, default=5000)
    parser.add_argument("--mensajes", type=int, default=20, help="mensajes por conversación")
    args = parser.parse_args()
    sufijo = uuid4().hex[:8]
    origen_db, destino_db = (
        f"renaser_conversation_ensayo_{sufijo}",
        f"renaser_conversation_restaurada_{sufijo}",
    )
    origen, destino = f"{SERVIDOR}/{origen_db}", f"{SERVIDOR}/{destino_db}"
    volcado = Path(os.environ.get("TMPDIR", "/tmp")) / f"ensayo-{sufijo}.dump"
    etapas, api = {}, None
    resumen = {"inicio": datetime.now(UTC).isoformat(), "volumen": vars(args)}
    try:
        admin(f"CREATE DATABASE {origen_db}")
        aplicar(
            Settings(
                _env_file=None, environment="test", database_url=SecretStr(origen), database_schema=ESQUEMA
            )
        )
        t = time.monotonic()
        cargar(origen, args.conversaciones, args.mensajes)
        etapas["carga_s"] = round(time.monotonic() - t, 2)
        antes = huella(origen)

        t = time.monotonic()
        with volcado.open("wb") as salida:
            subprocess.run(
                ["docker", "exec", CONTENEDOR, "pg_dump", "-Fc", "-U", "conversation", origen_db],
                stdout=salida,
                check=True,
            )
        etapas["respaldo_s"] = round(time.monotonic() - t, 2)
        resumen["respaldo_bytes"] = volcado.stat().st_size

        # A partir de aquí empieza la recuperación: base nueva, restauración, migraciones, API lista.
        inicio_rto = time.monotonic()
        admin(f"CREATE DATABASE {destino_db}")
        with volcado.open("rb") as entrada:
            subprocess.run(
                [
                    "docker",
                    "exec",
                    "-i",
                    CONTENEDOR,
                    "pg_restore",
                    "--no-owner",
                    "-U",
                    "conversation",
                    "-d",
                    destino_db,
                ],
                stdin=entrada,
                check=True,
            )
        etapas["restauracion_s"] = round(time.monotonic() - inicio_rto, 2)
        t = time.monotonic()
        aplicar(
            Settings(
                _env_file=None, environment="test", database_url=SecretStr(destino), database_schema=ESQUEMA
            )
        )
        etapas["migraciones_s"] = round(time.monotonic() - t, 2)
        puerto = puerto_libre()
        env = os.environ | {
            "CONVERSATION_DATABASE_URL": destino,
            "CONVERSATION_DATABASE_SCHEMA": ESQUEMA,
            "CONVERSATION_ENVIRONMENT": "test",
            "CONVERSATION_MODEL_MODE": "fake",
            "CONVERSATION_CHANNEL_MODE": "fake",
            "CONVERSATION_CRM_BASE_URL": "",
            "CONVERSATION_CRM_TOKEN": "",
            "CONVERSATION_CRM_CUENTAS": "[]",
        }
        t = time.monotonic()
        api = subprocess.Popen(
            [sys.executable, "-m", "uvicorn", "renaser_conversacion.api.app:app", "--port", str(puerto)],
            cwd=RAIZ,
            env=env,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
        listo = False
        while time.monotonic() - t < 60 and not listo:
            try:
                listo = httpx.get(f"http://127.0.0.1:{puerto}/health/ready", timeout=1).status_code == 200
            except httpx.TransportError:
                time.sleep(0.2)
        etapas["api_lista_s"] = round(time.monotonic() - t, 2)
        resumen["rto_observado_s"] = round(time.monotonic() - inicio_rto, 2)
        despues = huella(destino)
        resumen.update(
            {
                "etapas": etapas,
                "api_lista": listo,
                "conteos": antes["conteos"],
                "identicos": antes == despues,
                "ok": listo and antes == despues,
            }
        )
    finally:
        if api:
            api.terminate()
            api.wait(timeout=10)
        volcado.unlink(missing_ok=True)
        for db in (destino_db, origen_db):
            admin(f"DROP DATABASE IF EXISTS {db} WITH (FORCE)")
    print(json.dumps(resumen, indent=2, ensure_ascii=False))
    return 0 if resumen.get("ok") else 1


if __name__ == "__main__":
    sys.exit(main())
