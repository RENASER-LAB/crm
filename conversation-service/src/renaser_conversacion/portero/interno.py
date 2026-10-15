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


class Boton(BaseModel):
    model_config = ConfigDict(extra="forbid")
    titulo: str = Field(min_length=1, max_length=80)
    url: str | None = Field(default=None, max_length=2000)
    payload: str | None = Field(default=None, max_length=1000)


class Contenido(BaseModel):
    model_config = ConfigDict(extra="forbid")
    texto: str = Field(min_length=1, max_length=2000)
    botones: list[Boton] = Field(default_factory=list, max_length=3)


class EnvioIn(BaseModel):
    model_config = ConfigDict(extra="forbid")
    envio_id: UUID
    cuenta_externa: str = Field(min_length=1, max_length=100)
    red: str | None = Field(default=None, pattern="^(instagram|messenger|tiktok)$")
    persona_id: str | None = Field(default=None, max_length=100)
    comentario_id: str | None = Field(default=None, max_length=100)
    contenido: Contenido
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
                persona_id=cuerpo.persona_id,
                comentario_id=cuerpo.comentario_id,
                contenido=cuerpo.contenido.model_dump(exclude_none=True),
                ventana=cuerpo.ventana,
                prioridad=cuerpo.prioridad,
            )

    try:
        resultado = await run_in_threadpool(guardar)
    except envios.ErrorEnvio as e:
        raise HTTPException(e.status, {"code": e.codigo, "message": e.mensaje}) from e
    return {"envio_id": str(cuerpo.envio_id), **resultado}


@router.get("/salud", dependencies=[Depends(servicio)])
async def panel_salud(request: Request) -> dict[str, Any]:
    def leer() -> dict:
        with request.app.state.almacen.conexion() as conn:
            return salud.panel(conn, request.app.state.latidos, request.app.state.contadores)

    return await run_in_threadpool(leer)


@router.get("/cuentas/{red}/{id_externo}/salud", dependencies=[Depends(servicio)])
async def salud_cuenta(red: str, id_externo: str, request: Request) -> dict[str, Any]:
    def leer() -> dict | None:
        with request.app.state.almacen.conexion() as conn:
            fila = datos.cuenta_por_externa(conn, red, id_externo)
            return salud.instantanea_cuenta(conn, fila) if fila else None

    r = await run_in_threadpool(leer)
    if r is None:
        raise HTTPException(404, {"code": "cuenta_desconocida", "message": "Cuenta de red desconocida"})
    return r
