"""Maestro web contra el servicio real en loopback y un schema E2E exclusivo y efímero."""

import argparse
import hashlib
import hmac
import json
import os
import shutil
import socket
import subprocess
import sys
import threading
import time
from datetime import UTC, datetime
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlparse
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

RAIZ = Path(__file__).resolve().parents[1]
BASE_LOCAL = "postgresql://conversation:solo-desarrollo@127.0.0.1:15434/renaser_conversation"
CASOS = {
    caso: f"51999999{n:03}"
    for n, caso in enumerate(("autonomia", "duplicados", "firma", "baja", "derivacion", "sesion"), start=1)
}
SECRETO = "solo-desarrollo-firma-e2e"


def puerto_local():
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        return listener.getsockname()[1]


class Ensayo:
    def __init__(self, artifacts):
        self.artifacts = artifacts
        self.schema = "e2e_" + uuid4().hex
        self.settings = Settings(
            _env_file=None,
            environment="test",
            database_url=SecretStr(BASE_LOCAL),
            database_schema=self.schema,
            model_mode="fake",
            channel_mode="fake",
            burst_seconds=0,
            session_secure=False,
            meta_app_secret=SecretStr(SECRETO),
            crm_base_url="",
            crm_token=SecretStr(""),
            crm_cuentas=frozenset(),
        )
        self.store = Almacen(self.settings)
        self.api_url = f"http://127.0.0.1:{puerto_local()}"
        self.procesos, self.pids = [], []
        self.ultimos, self.eventos = {}, []
        self.reinicios, self.contador = 0, 0
        self.lock = threading.RLock()
        self.client = httpx.Client(base_url=self.api_url, timeout=3)
        self.log = (artifacts / "servicios.log").open("wb")

    def preparar(self):
        aplicar(self.settings)
        self.store.abrir()
        cuenta = self.store.crear_cuenta("renaser-e2e", "111", "NUEVO")
        with self.store.conexion() as conn:
            conn.execute(
                """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,
                contenido,published_at,approved_by) VALUES(%s,'renaser-e2e','fixture','horario',1,
                '{"palabras":["horario"],"respuesta":"Horario ficticio de prueba: 09:00 a 17:00."}',
                %s,'e2e-local')""",
                (nuevo_id(), ahora()),
            )
        Autenticacion(self.store).alta_operador(
            "renaser-e2e", "rosa-e2e", "solo-e2e-rosa-12345", ["chat:read"], [cuenta["id"]]
        )
        self.iniciar()

    def iniciar(self):
        env = os.environ | {
            "CONVERSATION_DATABASE_URL": BASE_LOCAL,
            "CONVERSATION_DATABASE_SCHEMA": self.schema,
            "CONVERSATION_ENVIRONMENT": "test",
            "CONVERSATION_MODEL_MODE": "fake",
            "CONVERSATION_CHANNEL_MODE": "fake",
            "CONVERSATION_BURST_SECONDS": "0",
            "CONVERSATION_META_APP_SECRET": SECRETO,
            "CONVERSATION_SESSION_SECURE": "false",
            "PYDANTIC_AI_NO_BANNER": "1",
            # El ensayo nunca hereda un CRM configurado en la sesión.
            "CONVERSATION_CRM_BASE_URL": "",
            "CONVERSATION_CRM_TOKEN": "",
            "CONVERSATION_CRM_CUENTAS": "[]",
        }
        api = subprocess.Popen(
            [
                sys.executable,
                "-m",
                "uvicorn",
                "renaser_conversacion.api.app:app",
                "--host",
                "127.0.0.1",
                "--port",
                str(urlparse(self.api_url).port),
            ],
            cwd=RAIZ,
            env=env,
            stdout=self.log,
            stderr=self.log,
        )
        worker = subprocess.Popen(
            [sys.executable, "-m", "renaser_conversacion.workers.main"],
            cwd=RAIZ,
            env=env,
            stdout=self.log,
            stderr=self.log,
        )
        self.procesos.extend([api, worker])
        self.pids.append({"api": api.pid, "worker": worker.pid})
        limite = time.monotonic() + 20
        while time.monotonic() < limite:
            if any(p.poll() is not None for p in self.procesos):
                raise RuntimeError("Un proceso de ensayo terminó; revisar servicios.log")
            try:
                if self.client.get("/health/ready").status_code == 200:
                    return
            except httpx.TransportError:
                pass
            time.sleep(0.1)
        raise RuntimeError("La API del ensayo no inició")

    def detener(self):
        for proceso in self.procesos:
            if proceso.poll() is None:
                proceso.terminate()
                try:
                    proceso.wait(timeout=5)
                except subprocess.TimeoutExpired:
                    proceso.kill()
                    proceso.wait(timeout=5)
        self.procesos.clear()

    def estado(self, caso):
        with self.lock, self.store.conexion() as conn:
            convo = conn.execute(
                """SELECT c.* FROM conversacion c JOIN identidad_canal i
                ON i.id=c.identidad_id WHERE i.interlocutor=%s""",
                (CASOS[caso],),
            ).fetchone()
            cid = convo["id"] if convo else None
            mensajes = conn.execute(
                """SELECT direccion,texto FROM mensaje WHERE conversacion_id=%s
                ORDER BY secuencia""",
                (cid,),
            ).fetchall()
            envios = conn.execute("SELECT estado FROM envio WHERE conversacion_id=%s", (cid,)).fetchall()
            datos = conn.execute(
                "SELECT campo,valor FROM observacion WHERE conversacion_id=%s", (cid,)
            ).fetchall()
            pendientes = conn.execute(
                """SELECT count(*) AS n FROM trabajo_integracion
                WHERE estado='PENDIENTE' AND payload->'subject_ref'->>'conversation_id'=%s""",
                (str(cid) if cid else "",),
            ).fetchone()["n"]
            baja = bool(
                conn.execute("SELECT 1 FROM supresion WHERE interlocutor=%s", (CASOS[caso],)).fetchone()
            )
            sesiones = conn.execute(
                "SELECT count(*) AS n FROM sesion WHERE NOT revocada AND expires_at>now()"
            ).fetchone()["n"]
            listo = (
                not convo
                or baja
                or convo["atencion"] != "AUTOMATICA"
                or convo["procesada_hasta"] >= convo["ultima_entrada_secuencia"]
            )
            listo = listo and not any(e["estado"] in ("PENDIENTE", "DESPACHANDO") for e in envios)
            return {
                "entradas": sum(m["direccion"] == "ENTRANTE" for m in mensajes),
                "respuestas": sum(e["estado"] == "ACEPTADO" for e in envios),
                "mensajes": mensajes,
                "nombre": next((d["valor"] for d in datos if d["campo"] == "nombre"), None),
                "capturas_pendientes": pendientes,
                "atencion": convo["atencion"] if convo else "sin conversación",
                "baja": baja,
                "reinicios": self.reinicios,
                "sesiones_activas": sesiones,
                "listo": listo,
            }

    def accion(self, caso, accion, texto):
        with self.lock:
            if accion == "reiniciar":
                self.detener()
                self.iniciar()
                self.reinicios += 1
                return {"estado": self.estado(caso)}
            if accion in ("repetir", "alterar"):
                raw = self.ultimos[caso]
                if accion == "alterar":
                    data = json.loads(raw)
                    data["entry"][0]["changes"][0]["value"]["messages"][0]["text"]["body"] = "Alterado"
                    raw = json.dumps(data).encode()
            else:
                texto = {"horario": "¿Cuál es el horario?", "baja": "BAJA"}.get(accion, texto)
                self.contador += 1
                value = {
                    "metadata": {"phone_number_id": "ajena" if accion == "cuenta" else "111"},
                    "messages": [
                        {
                            "id": f"{caso}-{self.contador}",
                            "from": CASOS[caso],
                            "timestamp": str(int(time.time())),
                            "type": "text",
                            "text": {"body": texto},
                        }
                    ],
                }
                raw = json.dumps(
                    {
                        "object": "whatsapp_business_account",
                        "entry": [{"changes": [{"field": "messages", "value": value}]}],
                    }
                ).encode()
                if accion not in ("firma", "cuenta"):
                    self.ultimos[caso] = raw
            signature = "sha256=" + hmac.new(SECRETO.encode(), raw, hashlib.sha256).hexdigest()
            if accion == "firma":
                signature = "sha256=" + "0" * 64
            response = self.client.post(
                "/webhooks/whatsapp", content=raw, headers={"x-hub-signature-256": signature}
            )
            self.eventos.append({"caso": caso, "accion": accion, "http": response.status_code})
            limite = time.monotonic() + 10
            while time.monotonic() < limite:
                estado = self.estado(caso)
                if estado["listo"]:
                    return {
                        "http": response.status_code,
                        "duplicados": response.json().get("duplicados", 0),
                        "estado": estado,
                    }
                time.sleep(0.05)
            raise TimeoutError("El worker no terminó el turno")

    def cerrar(self):
        self.detener()
        self.client.close()
        self.store.cerrar()
        self.log.close()
        # Únicamente el schema generado por esta instancia; nunca el schema conversacion ni CRM.
        with psycopg.connect(BASE_LOCAL) as conn:
            conn.execute(sql.SQL("DROP SCHEMA IF EXISTS {} CASCADE").format(sql.Identifier(self.schema)))


def handler_para(ensayo):
    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass

        def responder(self, status, body, content_type="application/json", headers=()):
            raw = body if isinstance(body, bytes) else json.dumps(body, ensure_ascii=False).encode()
            self.send_response(status)
            self.send_header("Content-Type", content_type)
            self.send_header("Content-Length", str(len(raw)))
            self.send_header("Cache-Control", "no-store")
            for k, v in headers:
                self.send_header(k, v)
            self.end_headers()
            self.wfile.write(raw)

        def do_GET(self):
            route = urlparse(self.path)
            caso = parse_qs(route.query).get("caso", ["autonomia"])[0]
            if caso not in CASOS:
                self.responder(404, {"error": "Caso no previsto"})
            elif route.path == "/":
                self.responder(200, (RAIZ / "e2e/simulador.html").read_bytes(), "text/html; charset=utf-8")
            elif route.path == "/estado":
                self.responder(200, ensayo.estado(caso))
            else:
                self.responder(404, {"error": "Ruta no prevista"})

        def do_POST(self):
            self.escritura()

        def do_DELETE(self):
            self.escritura()

        def escritura(self):
            origin = self.headers.get("Origin")
            if origin and origin != f"http://127.0.0.1:{self.server.server_port}":
                return self.responder(403, {"error": "Origen no autorizado"})
            length = int(self.headers.get("Content-Length", "0"))
            if not 0 <= length <= 8192:
                return self.responder(413, {"error": "Cuerpo fuera de límite"})
            body = self.rfile.read(length)
            try:
                if self.path == "/v1/sesion":
                    response = ensayo.client.request(
                        self.command,
                        self.path,
                        content=body,
                        headers={
                            k: self.headers[k]
                            for k in ("Content-Type", "Cookie", "X-CSRF-Token")
                            if k in self.headers
                        },
                    )
                    # Cookies viajan al navegador; evitar que el proxy actúe como sesión compartida.
                    ensayo.client.cookies.clear()
                    return self.responder(
                        response.status_code,
                        response.content,
                        headers=[("Set-Cookie", v) for v in response.headers.get_list("set-cookie")],
                    )
                if self.path != "/accion" or self.command != "POST":
                    return self.responder(404, {"error": "Ruta no prevista"})
                data = json.loads(body)
                if data.get("caso") not in CASOS or data.get("accion") not in (
                    "enviar",
                    "horario",
                    "repetir",
                    "alterar",
                    "firma",
                    "cuenta",
                    "baja",
                    "reiniciar",
                ):
                    return self.responder(422, {"error": "Acción no prevista"})
                texto = data.get("texto", "")
                if not isinstance(texto, str) or len(texto) > 4096:
                    return self.responder(422, {"error": "Texto inválido"})
                self.responder(200, ensayo.accion(data["caso"], data["accion"], texto))
            except (ValueError, KeyError):
                self.responder(422, {"error": "Petición de ensayo inválida"})
            except Exception:
                self.responder(500, {"error": "Falló el ensayo; revisar servicios.log"})

    return Handler


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--screen-size", choices=("1366x900",), default="1366x900")
    args = parser.parse_args()
    if not shutil.which("maestro"):
        raise SystemExit("Maestro debe estar instalado en PATH")
    stamp = datetime.now(UTC).strftime("%Y%m%dT%H%M%SZ") + "-" + uuid4().hex[:6]
    artifacts = RAIZ / ".e2e-artifacts" / (stamp + "-" + args.screen_size)
    artifacts.mkdir(parents=True)
    ensayo, server = Ensayo(artifacts), None
    started = time.monotonic()
    try:
        ensayo.preparar()
        server = ThreadingHTTPServer(("127.0.0.1", 0), handler_para(ensayo))
        threading.Thread(target=server.serve_forever, daemon=True).start()
        base_url = f"http://127.0.0.1:{server.server_port}"
        env = os.environ | {
            "MAESTRO_CLI_NO_ANALYTICS": "true",
            "MAESTRO_DISABLE_UPDATE_CHECK": "true",
            "MAESTRO_CLI_ANALYSIS_NOTIFICATION_DISABLED": "true",
        }
        print(f"Maestro local: {base_url}; schema efímero {ensayo.schema}; proveedores falsos.", flush=True)
        result = subprocess.run(
            [
                "maestro",
                "--platform",
                "web",
                "test",
                "--headless",
                "--screen-size",
                args.screen_size,
                "--format",
                "JUNIT",
                "--output",
                str(artifacts / "reporte.xml"),
                "--test-output-dir",
                str(artifacts / "maestro"),
                "--debug-output",
                str(artifacts / "debug"),
                "-e",
                "BASE_URL=" + base_url,
                str(RAIZ / "e2e/maestro"),
            ],
            cwd=RAIZ,
            env=env,
            check=False,
        )
        summary = {
            "maestro_exit_code": result.returncode,
            "screen_size": args.screen_size,
            "duracion_s": round(time.monotonic() - started, 2),
            "procesos": ensayo.pids,
            "eventos": ensayo.eventos,
            "casos": {caso: ensayo.estado(caso) for caso in CASOS},
            "crm_client": False,
            "modelo": "fake",
            "canal": "fake",
        }
        (artifacts / "resumen.json").write_text(json.dumps(summary, indent=2, ensure_ascii=False))
        print(f"Reporte y capturas: {artifacts}", flush=True)
        return result.returncode
    finally:
        if server:
            server.shutdown()
            server.server_close()
        ensayo.cerrar()


if __name__ == "__main__":
    sys.exit(main())
