"""Fábrica de la aplicación FastAPI.

`lifespan` arma lo que vive tanto como el proceso (los grafos) y lo cuelga de
`app.state`. Los grafos se pueden inyectar para probar la API con dobles.

Ninguno guarda memoria entre llamadas: la memoria por hilo en Postgres (esquema `langgraph`) era del
grafo `chatbot` del bot de Spring, que se quitó (docs/limpieza-bot-antiguo.md).
"""
from __future__ import annotations

import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI
from langgraph.graph.state import CompiledStateGraph

from event_agent.agents.registry import (
    armar_analisis_contenido,
    armar_analisis_proyecto,
    armar_coach_calificar,
    armar_coach_informe,
    armar_conversacion,
    armar_despacho_chat,
    armar_seguimiento,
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
from event_agent.agents.conversacion.despacho import Despacho
from event_agent.api.routes import router
from event_agent.proveedores import crear_suscripcion, estado_proveedor, estado_proveedor_chat
from event_agent.settings import Settings, get_settings

log = logging.getLogger(__name__)


def create_app(
    settings: Settings | None = None,
    *,
    feedback: CompiledStateGraph | None = None,
    resumen: CompiledStateGraph | None = None,
    redaccion: CompiledStateGraph | None = None,
    flujos: CompiledStateGraph | None = None,
    revisar_landing: CompiledStateGraph | None = None,
    redactar_mensaje: CompiledStateGraph | None = None,
    redactar_flyer: CompiledStateGraph | None = None,
    corregir_flyer: CompiledStateGraph | None = None,
    analisis_proyecto: CompiledStateGraph | None = None,
    analisis_contenido: CompiledStateGraph | None = None,
    seguimiento: CompiledStateGraph | None = None,
    conversacion: CompiledStateGraph | None = None,
    coach_calificar: CompiledStateGraph | None = None,
    coach_informe: CompiledStateGraph | None = None,
    despacho_chat: Despacho | None = None,
) -> FastAPI:
    settings = settings or get_settings()

    @asynccontextmanager
    async def lifespan(app: FastAPI):
        app.state.settings = settings
        app.state.feedback = feedback or armar_feedback(settings)
        # Asistente del equipo (consola). Un solo modelo para los tres grafos.
        redactor = None if (resumen and redaccion and flujos) else armar_redactor(settings)
        app.state.resumen = resumen or armar_resumen(settings, redactor)
        app.state.redaccion = redaccion or armar_redaccion(settings, redactor)
        app.state.flujos = flujos or armar_flujos(settings, redactor)
        # Revisión de landings de campañas: en segundo plano, presupuesto propio de 45 s.
        app.state.revisar_landing = revisar_landing or armar_revisar_landing(settings)
        # Recordatorio o encuesta como texto libre: presupuesto corto, Spring tiene respaldo.
        app.state.redactar_mensaje = redactar_mensaje or armar_redactar_mensaje(settings)
        # Contenido del flyer de una campaña: una persona espera en la consola, 45 s.
        app.state.redactar_flyer = redactar_flyer or armar_redactar_flyer(settings)
        # El chat del flyer: una persona espera en la consola, 45 s como el redactor.
        app.state.corregir_flyer = corregir_flyer or armar_corregir_flyer(settings)
        # Reporte semanal de un proyecto (spec 028): con la suscripción de ChatGPT, puede tardar minutos.
        # La suscripción es UNA: la comparten el reporte y el análisis de contenido (spec 050) para que Codex corra de a uno por sesión.
        suscripcion = crear_suscripcion(settings)
        app.state.analisis_proyecto = analisis_proyecto or armar_analisis_proyecto(settings, suscripcion=suscripcion)
        # Análisis de contenido de redes (spec 050): solo la suscripción, nunca la clave pagada.
        app.state.analisis_contenido = analisis_contenido or armar_analisis_contenido(settings, suscripcion=suscripcion)
        # Seguimiento de interesados (spec 031): etiquetas con frase real y borrador, con el mismo proveedor.
        app.state.seguimiento = seguimiento or armar_seguimiento(settings)
        # Chat de ventas (spec 041): sesión de ChatGPT propia, cola de admisión y respaldo. Todo lo decide el bot.
        app.state.despacho_chat = despacho_chat or (None if conversacion else armar_despacho_chat(settings))
        app.state.conversacion = conversacion or armar_conversacion(settings, app.state.despacho_chat)
        # Coach (spec 043): califica conversaciones y propone cambios; el proveedor es el del chat, sin respaldo de clave.
        app.state.coach_calificar = coach_calificar or armar_coach_calificar(settings)
        app.state.coach_informe = coach_informe or armar_coach_informe(settings)
        app.state.info = {
            "modelo": settings.agent_llm_model,
            "modelo_disponible": modelo_disponible(settings) or "sí",
            "vault": str(settings.agent_vault_path.resolve()),
            "vault_existe": settings.agent_vault_path.is_dir(),
            "agentes": estado_proveedor(settings),
            "agente_chat_base": estado_proveedor_chat(settings),
        }
        log.info("agent-service listo: %s", app.state.info)
        yield

    app = FastAPI(title="Agent Service", version="1.0", lifespan=lifespan)
    app.include_router(router)
    return app
