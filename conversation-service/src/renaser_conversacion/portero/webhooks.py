"""Webhooks públicos de Meta (contracts/canales.md): verificación GET y entrega POST con firma.

POST: la firma se comprueba sobre el cuerpo CRUDO; si falla, 401 sin copiar el cuerpo (solo se registran la
longitud y si venía la cabecera). Los eventos normalizados se guardan en `portero_evento` ANTES de procesarse
y la respuesta es 200 solo si quedaron guardados; si la base falla, 500 y Meta reintenta. La deduplicación por
`(cuenta, id, tipo)` hace que el mismo evento entregado varias veces tenga un solo efecto.
"""

from __future__ import annotations

import hmac
import json
import logging
from collections import Counter

from fastapi import APIRouter, Request
from fastapi.responses import JSONResponse, PlainTextResponse
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.portero import datos
from renaser_conversacion.portero.canales.firma import CABECERA

log = logging.getLogger("renaser.portero.webhooks")
router = APIRouter()
MAX_CUERPO = 1024 * 1024
REDES_WEBHOOK = ("instagram", "messenger")


def _error(status: int, codigo: str, mensaje: str) -> JSONResponse:
    return JSONResponse(status_code=status, content={"code": codigo, "message": mensaje})


@router.get("/webhooks/{red}", response_class=PlainTextResponse)
def verificar(red: str, request: Request):
    if red not in REDES_WEBHOOK:
        return _error(404, "red_desconocida", "Red sin webhook")
    q = request.query_params
    esperado = request.app.state.ajustes.token_verificacion.get_secret_value()
    # Sin token configurado nada verifica (falla cerrado); comparación en tiempo constante.
    ok = bool(esperado) and hmac.compare_digest(q.get("hub.verify_token", "").encode(), esperado.encode())
    if q.get("hub.mode") != "subscribe" or not ok:
        return _error(403, "verificacion_invalida", "Verificación del webhook inválida")
    return PlainTextResponse(q.get("hub.challenge", ""))


def guardar(almacen, eventos) -> tuple[int, Counter]:
    """Guarda en una sola transacción. Devuelve (nuevos, ignorados por motivo)."""
    nuevos, ignorados = 0, Counter()
    with almacen.conexion() as conn:
        cuentas: dict[tuple[str, str], dict | None] = {}
        for ev in eventos:
            clave = (ev.red, ev.cuenta_externa)
            if clave not in cuentas:
                cuentas[clave] = datos.cuenta_por_externa(conn, ev.red, ev.cuenta_externa)
            cuenta = cuentas[clave]
            if cuenta is None:
                ignorados["cuenta_no_registrada"] += 1
                continue
            if datos.guardar_evento(conn, cuenta["id"], ev):
                nuevos += 1
            else:
                ignorados["repetido"] += 1
    return nuevos, ignorados


@router.post("/webhooks/{red}")
async def recibir(red: str, request: Request):
    if red not in REDES_WEBHOOK:
        return _error(404, "red_desconocida", "Red sin webhook")
    app = request.app
    canal = app.state.canales.de(red)
    if canal is None:
        return _error(404, "red_desconocida", "Red sin adaptador")
    anunciado = request.headers.get("content-length")
    if anunciado and anunciado.isdigit() and int(anunciado) > MAX_CUERPO:
        return _error(413, "cuerpo_grande", "Cuerpo demasiado grande")
    # Sin confiar en Content-Length (puede faltar): se corta al pasar el tope y no se lee el resto.
    partes: list[bytes] = []
    total = 0
    async for trozo in request.stream():
        total += len(trozo)
        if total > MAX_CUERPO:
            return _error(413, "cuerpo_grande", "Cuerpo demasiado grande")
        partes.append(trozo)
    crudo = b"".join(partes)
    if not canal.verificar(request.headers, crudo):
        app.state.contadores["firma_invalida"] += 1
        # Ni cuerpo ni valor de la cabecera: solo si venía y cuánto pesaba.
        log.warning(
            "firma inválida red=%s cuerpo=%d bytes cabecera=%s", red, len(crudo), CABECERA in request.headers
        )
        return _error(401, "firma_invalida", "Firma inválida")
    try:
        carga = json.loads(crudo)
    except ValueError:
        return _error(400, "json_invalido", "Cuerpo no es JSON")
    try:
        eventos = canal.normalizar(carga)
        nuevos, ignorados = await run_in_threadpool(guardar, app.state.almacen, eventos)
    except Exception as exc:  # no guardado = no se confirma: Meta reintenta
        log.error("no se pudo guardar el webhook de %s: %s", red, type(exc).__name__)
        app.state.contadores["fallo_guardado"] += 1
        return _error(500, "no_guardado", "No se pudo guardar el evento")
    app.state.contadores.update({f"ignorado_{k}": v for k, v in ignorados.items()})
    app.state.contadores["eventos_guardados"] += nuevos
    return {"recibidos": len(eventos), "nuevos": nuevos, "ignorados": sum(ignorados.values())}
