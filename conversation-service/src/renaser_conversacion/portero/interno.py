"""API interna del portero (solo red de Docker; Caddy no la publica): envíos del bot y salud para el CRM.

Credencial de servicio `PORTERO_SERVICIO_TOKEN` en `Authorization: Bearer`. Sin token configurado, todo es
401.
"""

from __future__ import annotations

import hmac
from typing import Any
from uuid import UUID

from fastapi import APIRouter, Depends, HTTPException, Request
from pydantic import BaseModel, ConfigDict, Field
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.portero import datos
from renaser_conversacion.portero.workers import envios, salud

router = APIRouter(prefix="/interno/v1")


def servicio(request: Request) -> None:
    esperado = request.app.state.ajustes.servicio_token.get_secret_value()
    cab = request.headers.get("authorization", "")
    dado = cab[7:] if cab.lower().startswith("bearer ") else ""
    if not esperado or not hmac.compare_digest(dado.encode(), esperado.encode()):
        raise HTTPException(401, "Credencial de servicio requerida")


class EnvioIn(BaseModel):
    model_config = ConfigDict(extra="forbid")
    envio_id: UUID
    cuenta_externa: str = Field(min_length=1, max_length=100)
    red: str | None = Field(default=None, pattern="^(instagram|messenger|tiktok)$")
    persona: str | None = Field(default=None, max_length=128)
    persona_id: str | None = Field(default=None, max_length=128)
    comentario_id: str | None = Field(default=None, max_length=256)
    # Del bot: {type, body, buttons[{id, title}]}; propio: {texto, botones[{titulo, url|payload}]}
    contenido: dict[str, Any]
    ventana: str | None = Field(default=None, pattern="^(PRIVADA_7D|MENSAJERIA_24H)$")
    prioridad: int = Field(default=envios.PRIORIDAD_DEFECTO, ge=0, le=1000)


@router.post("/envios", status_code=202, dependencies=[Depends(servicio)])
async def recibir_envio(cuerpo: EnvioIn, request: Request) -> dict[str, Any]:
    def guardar() -> dict:
        with request.app.state.almacen.conexion() as conn:
            return envios.encolar(
                conn,
                envio_id=cuerpo.envio_id,
                red=cuerpo.red,
                cuenta_externa=cuerpo.cuenta_externa,
                persona_id=cuerpo.persona or cuerpo.persona_id,
                comentario_id=cuerpo.comentario_id,
                contenido=cuerpo.contenido,
                ventana=cuerpo.ventana,
                prioridad=cuerpo.prioridad,
            )

    try:
        resultado = await run_in_threadpool(guardar)
    except envios.ErrorEnvio as e:
        raise HTTPException(e.status, {"code": e.codigo, "message": e.mensaje}) from e
    return {"envio_id": str(cuerpo.envio_id), **resultado}


@router.post("/simular", dependencies=[Depends(servicio)])
async def simular_regla(cuerpo: dict[str, Any]) -> dict[str, Any]:
    """Simulador de la consola: una regla y un evento, con canal falso. No envía ni guarda nada."""
    from renaser_conversacion.portero import simulacion

    try:
        return await run_in_threadpool(simulacion.simular, cuerpo)
    except (KeyError, TypeError, ValueError) as e:
        raise HTTPException(
            422, {"code": "simulacion_invalida", "message": "No se pudo simular esa regla"}
        ) from e


@router.get("/salud", dependencies=[Depends(servicio)])
async def panel_salud(request: Request) -> dict[str, Any]:
    def leer() -> dict:
        with request.app.state.almacen.conexion() as conn:
            return salud.panel(conn, request.app.state.latidos, request.app.state.contadores)

    return await run_in_threadpool(leer)


@router.post("/cuentas/{cuenta:path}/importar-recientes", dependencies=[Depends(servicio)])
async def importar_recientes(cuenta: str, request: Request) -> dict[str, Any]:
    """Trae las conversaciones recientes de la cuenta (solo lectura en Meta) y las deja en la Bandeja como
    historia importada. Funciona con la cuenta apagada. Nunca dispara reglas, bot, envíos ni cupo. Responde
    siempre 200 con `estado` OK | ERROR | ESPERA y un `aviso` en lenguaje simple; 404 si no existe."""
    red, id_externo = _partes_cuenta(cuenta)

    def importar() -> dict | None:
        with request.app.state.almacen.conexion() as conn:
            fila = datos.cuenta_por_externa(conn, red, id_externo)
        return request.app.state.importador.importar(fila["id"]) if fila else None

    r = await run_in_threadpool(importar)
    if r is None:
        raise HTTPException(404, {"code": "cuenta_desconocida", "message": "Cuenta de red desconocida"})
    return {k: v for k, v in r.items() if k != "transitorio"}


def _partes_cuenta(cuenta: str) -> tuple[str, str]:
    """`cuenta:<red>:<id_externo>` (el `source_id` del CRM) o `<red>/<id_externo>`."""
    partes = cuenta.split(":", 2) if cuenta.startswith("cuenta:") else cuenta.split("/", 1)
    red, id_externo = (partes[1], partes[2]) if len(partes) == 3 else (partes + ["", ""])[:2]
    return ("messenger" if red == "facebook" else red), id_externo


@router.get("/cuentas/{cuenta:path}/salud", dependencies=[Depends(servicio)])
async def salud_cuenta(cuenta: str, request: Request) -> dict[str, Any]:
    """`cuenta` = `cuenta:<red>:<id_externo>` (el `source_id` del CRM) o `<red>/<id_externo>`."""
    red, id_externo = _partes_cuenta(cuenta)

    def leer() -> dict | None:
        with request.app.state.almacen.conexion() as conn:
            fila = datos.cuenta_por_externa(conn, red, id_externo)
            return salud.instantanea_cuenta(conn, fila, request.app.state.latidos) if fila else None

    r = await run_in_threadpool(leer)
    if r is None:
        raise HTTPException(404, {"code": "cuenta_desconocida", "message": "Cuenta de red desconocida"})
    return r
