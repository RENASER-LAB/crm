"""Worker con /health/live en loopback, para los servicios del harness local.

El worker no escucha en ningún puerto y el harness exige un health check por proceso. Esto no
cambia el worker: abre /health/live en 127.0.0.1:<puerto> y ejecuta el mismo main(). Si el
worker termina, el proceso termina y el health check deja de responder.
"""

import argparse
import asyncio
import logging
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

from renaser_conversacion.workers.main import main


class Salud(BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(200 if self.path == "/health/live" else 404)
        self.send_header("Content-Length", "0")
        self.end_headers()

    def log_message(self, *args):
        pass


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--puerto", type=int, required=True)
    args = parser.parse_args()
    servidor = ThreadingHTTPServer(("127.0.0.1", args.puerto), Salud)
    threading.Thread(target=servidor.serve_forever, daemon=True).start()
    logging.basicConfig(level=logging.INFO)
    asyncio.run(main())
