"""Un Niubiz de mentira para la prueba de punta a punta (spec 022). Ni Niubiz real ni dinero.

Habla las rutas de la documentación de Niubiz que usa el CRM: token, Pago Link (crear y consultar por
externalId), Yape (validar y autorizar) y PagoEfectivo (crear el CIP). Guarda lo cobrado para la prueba.
"""

import base64
import json
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

USUARIO, CLAVE, MERCHANT = "e2e@niubiz.prueba", "clave-e2e-niubiz", "456879852"
OTP_BUENO, OTP_MALO = "731905", "000000"
TRANSACCION = "990172014359425"


class NiubizFalso:
    def __init__(self):
        self.ordenes, self.cips, self.yape_cobros, self.yape_tokens = {}, {}, {}, {}
        # Números de CIP distintos en cada corrida: la base de ensayo se reusa y el CRM exige CIP único.
        # Caben en un int de Java, como los CIP reales (7 a 9 dígitos).
        self.base_cip = 10_000_000 + time.time_ns() // 1_000 % 900_000_000
        self.llamadas = {"yape": 0, "autorizacion": 0, "crear": 0, "cip": 0}
        self.token = None
        self.cuerpos = []
        estado = self

        class Manejador(BaseHTTPRequestHandler):
            def log_message(self, *args):  # silencioso
                pass

            def _responder(self, codigo, cuerpo, tipo="application/json"):
                datos = (cuerpo if isinstance(cuerpo, str) else json.dumps(cuerpo)).encode()
                self.send_response(codigo)
                self.send_header("Content-Type", tipo)
                self.send_header("Content-Length", str(len(datos)))
                self.end_headers()
                self.wfile.write(datos)

            def _cuerpo(self):
                largo = int(self.headers.get("Content-Length") or 0)
                return json.loads(self.rfile.read(largo) or b"{}")

            def do_GET(self):
                if self.path.startswith("/api.security/v1/security"):
                    esperado = "Basic " + base64.b64encode(f"{USUARIO}:{CLAVE}".encode()).decode()
                    if self.headers.get("Authorization") != esperado:
                        return self._responder(401, "Unauthorized access", "text/plain")
                    estado.token = "tok-" + str(len(estado.cuerpos))
                    return self._responder(201, estado.token, "text/plain")
                if not self._autorizado():
                    return
                if "/order/query/" in self.path:
                    orden = estado.ordenes.get(self.path.rsplit("/", 1)[1])
                    if not orden:
                        return self._responder(
                            400, {"responseCode": 404, "responseMessage": "Order not found", "data": {}}
                        )
                    return self._responder(200, orden | {"currencyId": "PEN"})
                self._responder(404, "")

            def _autorizado(self):
                if estado.token and self.headers.get("Authorization") == estado.token:
                    return True
                self._responder(401, "Unauthorized Access", "text/plain")
                return False

            def do_POST(self):
                if not self._autorizado():
                    return
                cuerpo = self._cuerpo()
                if "/order/create/" in self.path:
                    estado.llamadas["crear"] += 1
                    externo = cuerpo["externalId"]
                    if externo in estado.ordenes:
                        return self._responder(
                            200, {"externalId": externo, "status": "FAILED", "message": "ya existe"}
                        )
                    orden_id = f"{len(estado.ordenes) + 1:012d}"
                    estado.ordenes[externo] = {
                        "orderId": orden_id,
                        "externalId": externo,
                        "amount": cuerpo["amount"],
                        "status": "PENDING",
                        "link": "https://pagos.niubiz.prueba/l/" + orden_id,
                    }
                    return self._responder(200, estado.ordenes[externo] | {"message": "Successfully created"})
                if "/api.yape/" in self.path:
                    estado.llamadas["yape"] += 1
                    compra = cuerpo["order"]["purchaseNumber"]
                    if cuerpo["yape"]["otp"] != OTP_BUENO:
                        return self._responder(400, {"data": {"YAPE_ACTION_CODE": "410"}})
                    estado.yape_tokens["YT-" + compra] = compra
                    return self._responder(
                        200, {"data": {"YAPE_ACTION_CODE": "000", "YAPE_TRX_TOKEN": "YT-" + compra}}
                    )
                if "/api.authorization/" in self.path:
                    estado.llamadas["autorizacion"] += 1
                    orden = cuerpo["order"]
                    if estado.yape_tokens.get(orden["tokenId"]) != orden["purchaseNumber"]:
                        return self._responder(400, {"errorCode": 400})
                    estado.yape_cobros[orden["purchaseNumber"]] = orden["amount"]
                    return self._responder(
                        200,
                        {
                            "order": {
                                "purchaseNumber": orden["purchaseNumber"],
                                "amount": str(orden["amount"]),
                                "authorizedAmount": f"{orden['amount']:.2f}",
                                "currency": "PEN",
                                "actionCode": "000",
                                "transactionDate": "261027100000",
                                "transactionId": TRANSACCION,
                            },
                            "dataMap": {"STATUS": "Authorized", "ACTION_CODE": "000"},
                        },
                    )
                if "/api.pagoefectivo/" in self.path:
                    estado.llamadas["cip"] += 1
                    externo = cuerpo["externalTransactionId"]
                    cip = estado.cips.setdefault(externo, estado.base_cip + len(estado.cips))
                    return self._responder(
                        200,
                        {
                            "cip": cip,
                            "cipUrl": "https://pe.prueba/" + str(cip),
                            "expiryDate": "2099-01-01 23:59:59",
                        },
                    )
                self._responder(404, "")

        self.servidor = ThreadingHTTPServer(("127.0.0.1", 0), Manejador)
        self.puerto = self.servidor.server_address[1]
        threading.Thread(target=self.servidor.serve_forever, daemon=True).start()

    @property
    def url(self):
        return f"http://127.0.0.1:{self.puerto}"

    def pagar_link(self, externo):
        self.ordenes[externo]["status"] = "COMPLETED"

    def cerrar(self):
        self.servidor.shutdown()
