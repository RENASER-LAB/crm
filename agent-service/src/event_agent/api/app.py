"""Fábrica de la aplicación FastAPI.

`lifespan` abre lo que vive tanto como el proceso (pool de Postgres, grafos) y
lo cuelga de `app.state`. Los grafos se pueden inyectar para probar la API con dobles.
"""
from __future__ import annotations

import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI
from langgraph.graph.state import CompiledStateGraph

from event_agent.agents.registry import (
    armar_chatbot,
    armar_con_contexto,
    armar_corregir_flyer,
    armar_feedback,
    armar_flujos,
    armar_redaccion,
    armar_redactar_flyer,
    armar_redactar_mensaje,
    armar_redactor,
    armar_resumen,
    armar_revisar_landing,
    modelo_disponible,
)
from event_agent.api.routes import router
from event_agent.checkpointer import abrir_checkpointer
from event_agent.settings import Settings, get_settings

log = logging.getLogger(__name__)


def create_app(
    settings: Settings | None = None,
    *,
    chatbot: CompiledStateGraph | None = None,
    feedback: CompiledStateGraph | None = None,
    resumen: CompiledStateGraph | None = None,
    redaccion: CompiledStateGraph | None = None,
    flujos: CompiledStateGraph | None = None,
    con_contexto: CompiledStateGraph | None = None,
    revisar_landing: CompiledStateGraph | None = None,
    redactar_mensaje: CompiledStateGraph | None = None,
    redactar_flyer: CompiledStateGraph | None = None,
    corregir_flyer: CompiledStateGraph | None = None,
) -> FastAPI:
    settings = settings or get_settings()

    @asynccontextmanager
    async def lifespan(app: FastAPI):
        async with abrir_checkpointer(settings.agent_database_url) as (checkpointer, memoria):
            app.state.settings = settings
            app.state.chatbot = chatbot or armar_chatbot(settings, checkpointer)
            app.state.feedback = feedback or armar_feedback(settings)
            # Asistente del equipo (consola). Un solo modelo para los tres grafos.
            redactor = None if (resumen and redaccion and flujos) else armar_redactor(settings)
            app.state.resumen = resumen or armar_resumen(settings, redactor)
            app.state.redaccion = redaccion or armar_redaccion(settings, redactor)
            app.state.flujos = flujos or armar_flujos(settings, redactor)
            # Respaldo del bot en WhatsApp: presupuesto de 5 s, como el chatbot.
            app.state.con_contexto = con_contexto or armar_con_contexto(settings)
            # Revisión de landings de campañas: en segundo plano, presupuesto propio de 45 s.
            app.state.revisar_landing = revisar_landing or armar_revisar_landing(settings)
            # Recordatorio o encuesta como texto libre: presupuesto corto, Spring tiene respaldo.
            app.state.redactar_mensaje = redactar_mensaje or armar_redactar_mensaje(settings)
            # Contenido del flyer de una campaña: una persona espera en la consola, 45 s.
            app.state.redactar_flyer = redactar_flyer or armar_redactar_flyer(settings)
            # El chat del flyer: una persona espera en la consola, 45 s como el redactor.
            app.state.corregir_flyer = corregir_flyer or armar_corregir_flyer(settings)
            app.state.info = {
                "modelo": settings.agent_llm_model,
                "modelo_disponible": modelo_disponible(settings) or "sí",
                "memoria": memoria,
                "vault": str(settings.agent_vault_path.resolve()),
                "vault_existe": settings.agent_vault_path.is_dir(),
            }
            log.info("agent-service listo: %s", app.state.info)
            yield

    app = FastAPI(title="Agent Service", version="1.0", lifespan=lifespan)
    app.include_router(router)
    return app
