"""Aplicación FastAPI del portero de redes: webhooks públicos, API interna y los trabajadores en segundo
plano."""

from __future__ import annotations

import asyncio
import logging
from collections import Counter
from collections.abc import Callable
from contextlib import asynccontextmanager
from dataclasses import dataclass
from uuid import uuid4

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse

from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.portero import interno, webhooks
from renaser_conversacion.portero.ajustes import AjustesPortero
from renaser_conversacion.portero.canales.registro import RegistroCanales
from renaser_conversacion.portero.catalogo import Catalogo
from renaser_conversacion.portero.workers import cupos
from renaser_conversacion.portero.workers.bot import ClienteBot
from renaser_conversacion.portero.workers.envios import Despachador
from renaser_conversacion.portero.workers.eventos import Procesador
from renaser_conversacion.portero.workers.historial import Importador
from renaser_conversacion.portero.workers.latido import Latidos
from renaser_conversacion.portero.workers.perfiles import Perfiles
from renaser_conversacion.portero.workers.renovacion import Renovador
from renaser_conversacion.portero.workers.salud import Verificador
from renaser_conversacion.portero.workers.sobre import ClienteSobre, EntregaSobre
from renaser_conversacion.portero.workers.sondeo import Sondeo
from renaser_conversacion.settings import Settings

log = logging.getLogger("renaser.portero")
RETENCION_EVENTOS_DIAS = 30


@dataclass(frozen=True)
class Tarea:
    nombre: str
    cada_s: float
    paso: Callable[[], object]


def mantenimiento(almacen: Almacen) -> Callable[[], object]:
    def paso():
        with almacen.conexion() as conn:
            conn.execute(
                "DELETE FROM portero_evento WHERE recibido_en < now() - make_interval(days => %s)",
                (RETENCION_EVENTOS_DIAS,),
            )
            cupos.purgar(conn)

    return paso


def construir_tareas(
    almacen, canales, bot, crm_sobre, ajustes, latidos, catalogo: Catalogo | None
) -> list[Tarea]:
    procesador = Procesador(
        almacen,
        bot,
        ajustes,
        latidos,
        numero_whatsapp=ajustes.numero_whatsapp,
        perfiles=Perfiles(almacen, canales, ajustes),
    )
    tareas = [
        Tarea("eventos", 2, procesador.pasar),
        Tarea("envios", 2, Despachador(almacen, canales, bot, ajustes, latidos).pasar),
        Tarea("agregados", 600, procesador.agregados_para_el_crm),
        Tarea("sobre", 10, EntregaSobre(almacen, crm_sobre, latidos).pasar),
        Tarea("sondeo", 300, Sondeo(almacen, canales, ajustes, latidos).pasar),
        Tarea("historial", 120, Importador(almacen, canales, bot, ajustes, latidos).pasar),
        Tarea("salud", 3600, Verificador(almacen, canales, ajustes, latidos).pasar),
        Tarea("renovacion", 3600, Renovador(almacen, canales, ajustes, latidos).pasar),
        Tarea("mantenimiento", 3600, mantenimiento(almacen)),
    ]
    if catalogo:
        tareas.insert(0, Tarea("catalogo", 60, catalogo.sincronizar))
    return tareas


async def _bucle(t: Tarea, latidos: Latidos, parar: asyncio.Event) -> None:
    while not parar.is_set():
        try:
            await asyncio.to_thread(t.paso)
        except Exception as exc:  # un trabajador caído no tumba al portero; queda a la vista en el panel
            log.error("trabajador %s falló: %s", t.nombre, type(exc).__name__)
            latidos.fallo(t.nombre, type(exc).__name__)
        try:
            await asyncio.wait_for(parar.wait(), timeout=t.cada_s)
        except TimeoutError:
            pass


def crear_app_portero(
    settings: Settings | None = None,
    ajustes: AjustesPortero | None = None,
    almacen: Almacen | None = None,
    canales: RegistroCanales | None = None,
    *,
    tareas: list[Tarea] | None = None,
    bot: ClienteBot | None = None,
    crm_sobre: ClienteSobre | None = None,
    latidos: Latidos | None = None,
    con_trabajadores: bool = True,
) -> FastAPI:
    settings = settings or Settings()
    ajustes = ajustes or AjustesPortero()
    propio = almacen is None
    store = almacen or Almacen(settings)
    if canales is None:
        if ajustes.canales == "falsos":
            if settings.environment == "production":
                raise RuntimeError(
                    "PORTERO_CANALES=falsos no se admite en producción: los mensajes no saldrían"
                )
            canales = RegistroCanales.falsos(ajustes.secretos_instagram() + ajustes.secretos_facebook())
        else:
            canales = RegistroCanales.reales(ajustes)
    latidos = latidos or Latidos()
    from renaser_conversacion.portero.workers.bot import ClienteBotHttp

    bot = bot or ClienteBotHttp(ajustes.bot_url, ajustes.bot_token.get_secret_value())

    @asynccontextmanager
    async def lifespan(app):
        if propio:
            store.abrir()
        parar = asyncio.Event()
        lazos = []
        if con_trabajadores:
            lista = tareas
            if lista is None:
                from renaser_conversacion.portero.workers.sobre import ClienteSobreHttp

                # Hacia el CRM el portero se presenta con PORTERO_SERVICIO_TOKEN (la que el CRM espera para
                # /api/integraciones/redes/v1); no con la del bot, que es otra credencial y otra ruta.
                token_crm = ajustes.servicio_token.get_secret_value()
                cat = Catalogo(
                    store,
                    ajustes.catalogo_url or settings.crm_base_url,
                    token_crm,
                    ajustes.clave_transito.get_secret_value(),
                    latidos=latidos,
                    ambito=ajustes.ambito,
                    bot_token=ajustes.bot_token.get_secret_value(),
                )
                lista = construir_tareas(
                    store,
                    canales,
                    bot,
                    crm_sobre or ClienteSobreHttp(ajustes.catalogo_url or settings.crm_base_url, token_crm),
                    ajustes,
                    latidos,
                    cat,
                )
            lazos = [asyncio.create_task(_bucle(t, latidos, parar)) for t in lista]
        yield
        parar.set()
        for z in lazos:
            await z
        if propio:
            store.cerrar()

    app = FastAPI(title="Portero de redes RENASER", version="0.1.0", lifespan=lifespan)
    app.state.settings, app.state.ajustes, app.state.almacen = settings, ajustes, store
    app.state.canales, app.state.latidos, app.state.contadores = canales, latidos, Counter()
    app.state.importador = Importador(store, canales, bot, ajustes, latidos)

    @app.middleware("http")
    async def correlacion(request: Request, call_next):
        request.state.correlation_id = str(uuid4())
        response = await call_next(request)
        response.headers["X-Correlation-ID"] = request.state.correlation_id
        response.headers["Cache-Control"] = "no-store"
        return response

    @app.get("/salud")
    def vivo():
        return {"ok": True}

    @app.get("/listo")
    def listo():
        if not store.listo():
            return JSONResponse(status_code=503, content={"ok": False})
        return {"ok": True}

    app.include_router(webhooks.router)
    app.include_router(interno.router)
    return app
