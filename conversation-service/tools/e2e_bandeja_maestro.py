"""Maestro contra la bandeja Angular compilada, API real y schema propio efímero."""

import json
import mimetypes
import os
import shutil
import subprocess
import sys
import threading
import time
from datetime import UTC, datetime
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse
from uuid import uuid4

import httpx
from e2e_maestro import CASOS, RAIZ, Ensayo

from renaser_conversacion.infraestructura.autenticacion import Autenticacion

UI = RAIZ.parent / "conversation-ui"
DIST = UI / "dist/conversation-ui/browser"
MANUAL = "Rosa, revisaremos tu registro desde el equipo de RENASER."
ENTRADA_TOMADA = "Necesito apoyo con mi registro, sigo aquí."


class BandejaEnsayo(Ensayo):
    def __init__(self, artifacts):
        super().__init__(artifacts)
        self.control = {"entrada_durante_toma": False, "errores": []}
        self.stop = threading.Event()
        self.vigilante = None

    def preparar(self):
        super().preparar()
        with self.store.conexion() as conn:
            rosa = conn.execute("SELECT id,cuentas FROM operador WHERE login='rosa-e2e'").fetchone()
        Autenticacion(self.store).roles(
            rosa["id"], ["chat:read", "chat:assign", "chat:send"], list(rosa["cuentas"])
        )
        self.accion("autonomia", "enviar", "Me llamo Rosa")
        self.accion("duplicados", "horario", "")
        self.accion("derivacion", "enviar", "Necesito ayuda con una duda no publicada")
        with self.store.conexion() as conn:
            conn.execute(
                """UPDATE conversacion SET ultima_entrada=now()-interval '25 hours',
                revision=revision+1 WHERE identidad_id IN (
                SELECT id FROM identidad_canal WHERE interlocutor=%s)""",
                (CASOS["duplicados"],),
            )
        self.vigilante = threading.Thread(target=self.vigilar_toma, daemon=True)
        self.vigilante.start()

    def vigilar_toma(self):
        try:
            while not self.stop.wait(0.1):
                with self.store.conexion() as conn:
                    row = conn.execute(
                        """SELECT c.id,c.atencion,(SELECT count(*) FROM envio e
                        WHERE e.conversacion_id=c.id AND e.origen='MANUAL' AND e.estado='ACEPTADO') AS n
                        FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
                        WHERE i.interlocutor=%s""",
                        (CASOS["autonomia"],),
                    ).fetchone()
                if row and row["atencion"] == "TOMADA" and row["n"] == 1:
                    self.accion("autonomia", "enviar", ENTRADA_TOMADA)
                    self.control["entrada_durante_toma"] = True
                    return
        except Exception as exc:
            self.control["errores"].append(type(exc).__name__)

    def verificar(self):
        with self.store.conexion() as conn:
            registros = conn.execute(
                """SELECT i.interlocutor,c.atencion,
                (SELECT count(*) FROM envio e WHERE e.conversacion_id=c.id AND e.origen='MANUAL') manuales,
                (SELECT count(*) FROM envio e WHERE e.conversacion_id=c.id
                AND e.origen='RESPUESTA') automaticos,
                (SELECT count(*) FROM envio e WHERE e.conversacion_id=c.id AND e.origen='MANUAL'
                AND e.estado='ACEPTADO') manuales_aceptados
                FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
                ORDER BY i.interlocutor"""
            ).fetchall()
            sesiones = conn.execute("SELECT count(*) AS n FROM sesion WHERE NOT revocada").fetchone()["n"]
        por_numero = {r["interlocutor"]: r for r in registros}
        humano = por_numero[CASOS["autonomia"]]
        cerrado = por_numero[CASOS["duplicados"]]
        pendiente = por_numero[CASOS["derivacion"]]
        assert self.control["entrada_durante_toma"], "No se inyectó la entrada HMAC durante la toma"
        assert not self.control["errores"], "Falló la verificación de toma"
        assert humano["manuales"] == humano["manuales_aceptados"] == 1, "Envío manual no fue único"
        assert humano["automaticos"] == 1, "Se respondió automáticamente después de la toma"
        assert humano["atencion"] == "CERRADA", "El cierre no se persistió"
        assert cerrado["manuales"] == 0, "Hubo un envío con ventana vencida"
        assert pendiente["atencion"] == "PENDIENTE_HUMANO", "Se perdió la derivación pendiente"
        assert sesiones == 0, "Quedaron sesiones de operadores sin revocar"
        return registros

    def cerrar(self):
        self.stop.set()
        if self.vigilante:
            self.vigilante.join(timeout=5)
        super().cerrar()


def handler_para(ensayo):
    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass

        def responder(self, status, raw, content_type, headers=()):
            self.send_response(status)
            self.send_header("Content-Type", content_type)
            self.send_header("Content-Length", str(len(raw)))
            self.send_header("Cache-Control", "no-store")
            for key, value in headers:
                self.send_header(key, value)
            self.end_headers()
            self.wfile.write(raw)

        def proxy(self):
            length = int(self.headers.get("Content-Length", "0"))
            if not 0 <= length <= 65536:
                return self.responder(413, b"{}", "application/json")
            headers = {
                key: self.headers[key]
                for key in ("Content-Type", "Cookie", "X-CSRF-Token", "Idempotency-Key", "Accept")
                if key in self.headers
            }
            try:
                # Un cliente por petición: el proxy no comparte cookies entre operadores.
                response = httpx.request(
                    self.command,
                    ensayo.api_url + self.path,
                    headers=headers,
                    content=self.rfile.read(length),
                    timeout=10,
                )
                return self.responder(
                    response.status_code,
                    response.content,
                    response.headers.get("content-type", "application/json"),
                    [("Set-Cookie", value) for value in response.headers.get_list("set-cookie")],
                )
            except httpx.TransportError:
                return self.responder(503, b'{"code":"proxy_local_indisponible"}', "application/json")

        def do_GET(self):
            path = urlparse(self.path).path
            if path.startswith(("/v1/", "/health/")):
                return self.proxy()
            target = (DIST / path.lstrip("/")).resolve()
            if not target.is_relative_to(DIST.resolve()):
                return self.responder(404, b"", "text/plain")
            if target.is_dir() or not target.is_file():
                target = DIST / "index.html"
            self.responder(
                200, target.read_bytes(), mimetypes.guess_type(str(target))[0] or "application/octet-stream"
            )

        def do_POST(self):
            if urlparse(self.path).path.startswith("/v1/"):
                return self.proxy()
            self.responder(404, b"{}", "application/json")

        def do_DELETE(self):
            if urlparse(self.path).path.startswith("/v1/"):
                return self.proxy()
            self.responder(404, b"{}", "application/json")

    return Handler


def main():
    if not shutil.which("maestro"):
        raise SystemExit("Maestro debe estar instalado")
    if not (DIST / "index.html").is_file():
        raise SystemExit("Primero ejecuta npm run build en conversation-ui")
    stamp = datetime.now(UTC).strftime("%Y%m%dT%H%M%SZ") + "-" + uuid4().hex[:6]
    artifacts = RAIZ / ".e2e-artifacts" / ("bandeja-" + stamp)
    artifacts.mkdir(parents=True)
    ensayo = BandejaEnsayo(artifacts)
    server = None
    started = time.monotonic()
    summary = {"ui": "Angular compilado", "crm_client": False, "modelo": "fake", "canal": "fake"}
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
        print(f"Bandeja Angular real: {base_url}; schema exclusivo {ensayo.schema}", flush=True)
        result = subprocess.run(
            [
                "maestro",
                "--platform",
                "web",
                "test",
                "--headless",
                "--screen-size",
                "1366x900",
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
                str(RAIZ / "e2e/bandeja-maestro"),
            ],
            cwd=RAIZ,
            env=env,
            check=False,
        )
        summary.update({"maestro_exit_code": result.returncode, "control": ensayo.control})
        if result.returncode == 0:
            summary["verificacion_postgres"] = ensayo.verificar()
        return result.returncode
    except Exception as exc:
        summary["error"] = str(exc)
        raise
    finally:
        summary.update(
            {
                "duracion_s": round(time.monotonic() - started, 2),
                "procesos": ensayo.pids,
                "eventos": ensayo.eventos,
            }
        )
        (artifacts / "resumen.json").write_text(json.dumps(summary, indent=2, ensure_ascii=False))
        print(f"Evidencia de la bandeja: {artifacts}", flush=True)
        if server:
            server.shutdown()
            server.server_close()
        ensayo.cerrar()


if __name__ == "__main__":
    sys.exit(main())
