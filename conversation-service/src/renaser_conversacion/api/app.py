from contextlib import asynccontextmanager
from uuid import uuid4

import httpx
import psycopg
from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from psycopg_pool import PoolClosed, PoolTimeout

from renaser_conversacion.api import (
    agente,
    calendario,
    capturas,
    clientes,
    consola,
    contactos,
    conversaciones,
    difusion,
    ex,
    historial,
    integracion,
    interes,
    metricas,
    numeros,
    pases,
    plantillas,
    publicaciones,
    publicador,
    recorridos,
    salud,
    scorecards,
    seguimientos,
    sesion,
    webhook,
    webhook_ycloud,
)
from renaser_conversacion.api.esquemas import ErrorEstandar
from renaser_conversacion.dominio.medio_consola import CacheDeMedios
from renaser_conversacion.dominio.modelos import ErrorDominio
from renaser_conversacion.infraestructura.medios import MEDIOS_DE_ENSAYO, CanalMediosFake, CanalMediosMeta
from renaser_conversacion.infraestructura.meta_registro import registro_configurado
from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.infraestructura.ycloud import MediosYCloud
from renaser_conversacion.settings import Settings


def crear_app(settings: Settings | None = None, almacen: Almacen | None = None) -> FastAPI:
    settings = settings or Settings()
    owned = almacen is None
    store = almacen or Almacen(settings)

    @asynccontextmanager
    async def lifespan(app):
        if owned:
            store.abrir()
        yield
        if owned:
            store.cerrar()
        if http_medios := getattr(app.state, "http_medios", None):
            await http_medios.aclose()

    app = FastAPI(
        title="Conversación RENASER",
        version="0.1.0",
        lifespan=lifespan,
        responses={str(code): {"model": ErrorEstandar} for code in (401, 403, 409, 413, 422, 429, 503)},
    )
    app.state.settings, app.state.almacen = settings, store
    # Spec 048: los archivos de los clientes en la consola. Con Meta se baja por el canal de los audios;
    # sin él (o sin token) la ruta responde 503. Las pruebas ponen aquí un canal falso.
    app.state.http_medios, app.state.canal_medios = None, None
    if settings.channel_mode == "meta" and settings.meta_token.get_secret_value():
        app.state.http_medios = httpx.AsyncClient(timeout=settings.meta_timeout_s)
        app.state.canal_medios = CanalMediosMeta(
            settings.meta_token.get_secret_value(), settings.meta_api_version, app.state.http_medios
        )
    elif settings.channel_mode == "fake":
        app.state.canal_medios = CanalMediosFake(dict(MEDIOS_DE_ENSAYO))
    app.state.cache_medios = CacheDeMedios()
    # Spec 051: los números de YCloud dejan cada archivo en un enlace propio; se baja con la clave de YCloud.
    app.state.ycloud_medios = None
    if settings.channel_mode == "meta" and settings.ycloud_api_key.get_secret_value():
        app.state.http_medios = app.state.http_medios or httpx.AsyncClient(timeout=settings.meta_timeout_s)
        app.state.ycloud_medios = MediosYCloud(
            settings.ycloud_api_key.get_secret_value(), settings.ycloud_base_url, app.state.http_medios
        )
    elif settings.channel_mode == "fake":
        app.state.ycloud_medios = app.state.canal_medios
    # Alta y revisión de números en Meta (spec 025): el de ensayo salvo channel_mode=meta.
    app.state.registro = registro_configurado(settings)

    @app.middleware("http")
    async def correlacion(request: Request, call_next):
        request.state.correlation_id = str(uuid4())
        response = await call_next(request)
        response.headers["X-Correlation-ID"] = request.state.correlation_id
        response.headers["Cache-Control"] = "no-store"
        return response

    @app.exception_handler(ErrorDominio)
    async def dominio(request, error):
        return JSONResponse(
            status_code=error.status,
            content={
                "code": error.code,
                "message": error.message,
                "retryable": error.retryable,
                "correlation_id": request.state.correlation_id,
            },
        )

    async def sin_almacen(request, error):
        return JSONResponse(
            status_code=503,
            content={
                "code": "persistencia_no_disponible",
                "message": "Almacenamiento durable no disponible",
                "retryable": True,
                "correlation_id": request.state.correlation_id,
            },
        )

    for tipo in (psycopg.Error, PoolTimeout, PoolClosed):
        app.add_exception_handler(tipo, sin_almacen)

    @app.exception_handler(RequestValidationError)
    async def validacion(request, error):
        return JSONResponse(
            status_code=422,
            content={
                "code": "peticion_invalida",
                "message": "Revise los campos de la petición",
                "retryable": False,
                "correlation_id": request.state.correlation_id,
            },
        )

    app.include_router(salud.router)
    app.include_router(webhook.router)
    app.include_router(webhook_ycloud.router)
    app.include_router(sesion.router)
    app.include_router(conversaciones.router)
    app.include_router(pases.router)
    app.include_router(capturas.router)
    app.include_router(contactos.router)
    app.include_router(numeros.router)
    app.include_router(consola.router)
    app.include_router(integracion.router)
    app.include_router(interes.router)
    app.include_router(difusion.router)
    app.include_router(publicaciones.router)
    app.include_router(seguimientos.router)
    app.include_router(metricas.router)
    app.include_router(plantillas.router)
    app.include_router(ex.router)
    app.include_router(recorridos.router)
    app.include_router(calendario.router)
    app.include_router(clientes.router)
    app.include_router(historial.router)
    app.include_router(agente.router)
    app.include_router(scorecards.router)
    app.include_router(publicador.router)
    return app


app = crear_app()
