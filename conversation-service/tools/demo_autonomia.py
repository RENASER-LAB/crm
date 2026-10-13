"""Ensayo con procesos reales, base aislada, modelo/canal falsos y sin cliente CRM."""

import argparse
import hashlib
import hmac
import json
import os
import socket
import subprocess
import sys
import tempfile
import time
from pathlib import Path
from uuid import uuid4

import httpx
import psycopg
from psycopg import sql
from pydantic import SecretStr

from renaser_conversacion.dominio.modelos import ahora, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.migraciones import aplicar
from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.settings import Settings


def esperar(condicion, timeout=20):
    limite = time.monotonic() + timeout
    while time.monotonic() < limite:
        if condicion():
            return
        time.sleep(0.1)
    raise AssertionError("El ensayo no alcanzó el estado esperado")


def detener(proceso):
    proceso.terminate()
    try:
        proceso.wait(timeout=5)
    except subprocess.TimeoutExpired:
        proceso.kill()
        proceso.wait(timeout=5)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--duracion-minutos", type=int, default=0, choices=[0, 30])
    args = parser.parse_args()
    url = os.environ["TEST_DATABASE_URL"]
    nombre = psycopg.conninfo.conninfo_to_dict(url).get("dbname", "")
    # El harness restaura un clon desechable (h_<id>) y declara su nombre exacto aparte.
    desechable = os.environ.get("TEST_DATABASE_DESECHABLE", "")
    if not (nombre.startswith("renaser_conversation") or (desechable and nombre == desechable)):
        raise ValueError("Se requiere una base renaser_conversation* o la desechable declarada")
    settings = Settings(
        environment="test",
        database_url=SecretStr(url),
        database_schema="demo_" + uuid4().hex,
        burst_seconds=0,
    )
    aplicar(settings)
    store = Almacen(settings)
    store.abrir()
    cuenta = store.crear_cuenta("renaser-demo", "111", "NUEVO")
    with store.conexion() as conn:
        conn.execute(
            """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,contenido,
            published_at,approved_by) VALUES(%s,%s,'fixture','horario',1,
            '{"palabras":["horario"],"respuesta":"Horario ficticio de prueba: 09:00 a 17:00."}',
            %s,'demo-autorizada')""",
            (nuevo_id(), cuenta["ambito"], ahora()),
        )
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        port = listener.getsockname()[1]
    env = {k: os.environ[k] for k in ("PATH", "LANG", "TZ") if k in os.environ} | {
        "CONVERSATION_DATABASE_URL": url,
        "CONVERSATION_DATABASE_SCHEMA": settings.database_schema,
        "CONVERSATION_ENVIRONMENT": "test",
        "CONVERSATION_MODEL_MODE": "fake",
        "CONVERSATION_CHANNEL_MODE": "fake",
        "CONVERSATION_BURST_SECONDS": "0",
        "CONVERSATION_META_APP_SECRET": "solo-desarrollo-firma",
        "CONVERSATION_CRM_BASE_URL": "",
        "CONVERSATION_CRM_TOKEN": "",
        "CONVERSATION_CRM_CUENTAS": "[]",
        "PYDANTIC_AI_NO_BANNER": "1",
    }
    processes, pids = [], []
    inicio = time.monotonic()
    root = Path(__file__).resolve().parents[1]
    with (
        tempfile.TemporaryFile() as log,
        httpx.Client(base_url=f"http://127.0.0.1:{port}", timeout=2) as client,
    ):

        def iniciar():
            api = subprocess.Popen(
                [
                    sys.executable,
                    "-m",
                    "uvicorn",
                    "renaser_conversacion.api.app:app",
                    "--host",
                    "127.0.0.1",
                    "--port",
                    str(port),
                ],
                cwd=root,
                env=env,
                stdout=log,
                stderr=log,
            )
            worker = subprocess.Popen(
                [sys.executable, "-m", "renaser_conversacion.workers.main"],
                cwd=root,
                env=env,
                stdout=log,
                stderr=log,
            )
            processes.extend([api, worker])
            pids.append({"api": api.pid, "worker": worker.pid})

            def ready():
                try:
                    return client.get("/health/ready").status_code == 200
                except httpx.TransportError:
                    return False

            esperar(ready)

        try:
            iniciar()
            for n in range(20):
                if n == 10:
                    for proceso in processes:
                        detener(proceso)
                    processes.clear()
                    iniciar()
                texto = "Me llamo Rosa" if n == 0 else "¿Cuál es el horario?"
                payload = {
                    "object": "whatsapp_business_account",
                    "entry": [
                        {
                            "changes": [
                                {
                                    "field": "messages",
                                    "value": {
                                        "metadata": {"phone_number_id": "111"},
                                        "messages": [
                                            {
                                                "id": f"demo-{n}",
                                                "from": "51999999001",
                                                "timestamp": str(int(time.time())),
                                                "type": "text",
                                                "text": {"body": texto},
                                            }
                                        ],
                                    },
                                }
                            ]
                        }
                    ],
                }
                raw = json.dumps(payload).encode()
                signature = "sha256=" + hmac.new(b"solo-desarrollo-firma", raw, hashlib.sha256).hexdigest()
                response = client.post(
                    "/webhooks/whatsapp", content=raw, headers={"x-hub-signature-256": signature}
                )
                assert response.status_code == 200, response.text

                def aceptados(esperados=n + 1):
                    with store.conexion() as conn:
                        return (
                            conn.execute(
                                "SELECT count(*) AS n FROM envio WHERE estado='ACEPTADO'"
                            ).fetchone()["n"]
                            == esperados
                        )

                esperar(aceptados)
            with store.conexion() as conn:
                counts = {
                    t: conn.execute(
                        sql.SQL("SELECT count(*) AS n FROM {}").format(sql.Identifier(t))
                    ).fetchone()["n"]
                    for t in ["mensaje", "inbox", "envio", "observacion", "trabajo_integracion"]
                }
                nombre = conn.execute("SELECT valor FROM observacion WHERE campo='nombre'").fetchone()[
                    "valor"
                ]
            assert counts == {
                "mensaje": 40,
                "inbox": 20,
                "envio": 20,
                "observacion": 1,
                "trabajo_integracion": 1,
            }
            assert nombre == "Rosa" and pids[0] != pids[1]
            toma_humana = False
            if args.duracion_minutos:
                operador = Autenticacion(store).alta_operador(
                    cuenta["ambito"],
                    "operadora-ensayo",
                    "solo-prueba-12345678",
                    ["chat:read", "chat:assign", "chat:send"],
                    [cuenta["id"]],
                )
                session = client.post(
                    "/v1/sesion", json={"login": "operadora-ensayo", "password": "solo-prueba-12345678"}
                )
                assert session.status_code == 200, session.text
                csrf = session.json()["csrf_token"]

                def listado():
                    r = client.get("/v1/conversaciones", params={"account_id": str(cuenta["id"])})
                    assert r.status_code == 200, r.text
                    return r.json()["items"][0]

                def tomar():
                    c = listado()
                    r = client.post(
                        f"/v1/conversaciones/{c['conversation_id']}/atencion",
                        json={"action": "TOMAR", "expected_revision": c["revision"]},
                        headers={"X-CSRF-Token": csrf, "Idempotency-Key": str(nuevo_id())},
                    )
                    assert r.status_code == 200 and r.json()["state"] == "TOMADA", r.text
                    assert r.json()["operador_id"] == str(operador["id"])
                    return r.json()

                tomar()
                # Una entrada posterior a la toma debe quedar visible para el operador, sin respuesta IA.
                payload["entry"][0]["changes"][0]["value"]["messages"][0].update(
                    {
                        "id": "demo-humano",
                        "timestamp": str(int(time.time())),
                        "text": {"body": "Necesito atención del equipo"},
                    }
                )
                raw = json.dumps(payload).encode()
                signature = "sha256=" + hmac.new(b"solo-desarrollo-firma", raw, hashlib.sha256).hexdigest()
                r = client.post("/webhooks/whatsapp", content=raw, headers={"x-hub-signature-256": signature})
                assert r.status_code == 200, r.text
                tomado = tomar()
                solicitud = {
                    "request_id": str(nuevo_id()),
                    "account_id": str(cuenta["id"]),
                    "origin": "MANUAL",
                    "subject_ref": tomado["subject_ref"],
                    "content": {"type": "text", "body": "Gracias, Rosa. Te atiende el equipo de prueba."},
                    "authorization_ref": tomado["authorization_ref"],
                    "valid_until": tomado["window_until"],
                    "correlation_id": str(nuevo_id()),
                    "conversation_id": tomado["conversation_id"],
                    "expected_revision": tomado["revision"],
                }
                r = client.post(
                    f"/v1/conversaciones/{tomado['conversation_id']}/mensajes",
                    json=solicitud,
                    headers={"X-CSRF-Token": csrf, "Idempotency-Key": str(nuevo_id())},
                )
                assert r.status_code == 202 and r.json()["execution"] == "PENDIENTE", r.text
                envio_id = r.json()["envio_id"]

                def manual_aceptado():
                    with store.conexion() as conn:
                        return (
                            conn.execute("SELECT estado FROM envio WHERE id=%s", (envio_id,)).fetchone()[
                                "estado"
                            ]
                            == "ACEPTADO"
                        )

                esperar(manual_aceptado)
                toma_humana = True
                reiniciado = False
                ultimo_minuto = -1
                print(
                    "Ensayo de 30 minutos iniciado: 20 turnos, captura y respuesta humana persistidos.",
                    flush=True,
                )
                while time.monotonic() - inicio < args.duracion_minutos * 60:
                    transcurrido = time.monotonic() - inicio
                    if not reiniciado and transcurrido >= args.duracion_minutos * 30:
                        for proceso in processes:
                            detener(proceso)
                        processes.clear()
                        iniciar()
                        restaurada = client.get("/v1/sesion")
                        assert restaurada.status_code == 200, restaurada.text
                        csrf = restaurada.json()["csrf_token"]
                        reiniciado = True
                    c = listado()
                    assert c["state"] == "TOMADA" and c["operador_id"] == str(operador["id"])
                    with store.conexion() as conn:
                        assert conn.execute("SELECT count(*) n FROM inbox").fetchone()["n"] == 21
                        assert (
                            conn.execute("SELECT count(*) n FROM envio WHERE estado='ACEPTADO'").fetchone()[
                                "n"
                            ]
                            == 21
                        )
                        assert conn.execute("SELECT count(*) n FROM mensaje").fetchone()["n"] == 42
                        assert (
                            conn.execute("SELECT count(*) n FROM observacion WHERE valor='Rosa'").fetchone()[
                                "n"
                            ]
                            == 1
                        )
                        assert conn.execute("SELECT count(*) n FROM ejecucion_ia").fetchone()["n"] == 20
                    minuto = int(transcurrido // 60)
                    if minuto != ultimo_minuto:
                        print(
                            f"Autonomía sin CRM: minuto {minuto}/30, toma humana y 42 mensajes conservados.",
                            flush=True,
                        )
                        ultimo_minuto = minuto
                    time.sleep(5)
                assert reiniciado
                counts |= {"mensaje": 42, "inbox": 21, "envio": 21}
            resumen = {
                "turnos": 20,
                "conteos": counts,
                "nombre_durable": nombre,
                "procesos": pids,
                "duracion_s": round(time.monotonic() - inicio, 2),
                "duracion_objetivo_minutos": args.duracion_minutos,
                "toma_humana_http": toma_humana,
                "crm_client": False,
                "modelo": "fake",
                "canal": "fake",
            }
            if args.duracion_minutos:
                destino = root / ".e2e-artifacts" / ("autonomia-" + str(nuevo_id()))
                destino.mkdir(parents=True)
                (destino / "resumen.json").write_text(json.dumps(resumen, ensure_ascii=False, indent=2))
                print(f"Evidencia: {destino / 'resumen.json'}", flush=True)
            print(json.dumps(resumen, ensure_ascii=False))
        finally:
            for proceso in processes:
                detener(proceso)
            store.cerrar()
            with psycopg.connect(url) as conn:
                conn.execute(
                    sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(settings.database_schema))
                )


if __name__ == "__main__":
    main()
