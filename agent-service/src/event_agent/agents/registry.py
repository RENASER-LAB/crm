"""Ensamblado de agentes: aquí (y solo aquí) se conectan settings → piezas reales → grafo.

Agregar un agente = una función `armar_<nombre>` + una entrada en `langgraph.json`.
Los grafos nunca leen settings ni crean modelos por su cuenta.
"""
from __future__ import annotations

import logging

from langgraph.checkpoint.base import BaseCheckpointSaver
from langgraph.graph.state import CompiledStateGraph

from event_agent.agents.asistente_equipo import (
    AsistenteEquipoDeps,
    build_flujos_graph,
    build_redaccion_graph,
    build_resumen_graph,
)
from event_agent.agents.asistente_equipo.redactor import Redactor, RedactorApagado, RedactorLLM
from event_agent.agents.chatbot import ChatbotDeps, build_chatbot_graph
from event_agent.agents.chatbot.classifier import Clasificador, ClasificadorApagado, ClasificadorLLM
from event_agent.agents.chatbot.nodes import ChatbotConfig
from event_agent.agents.feedback import FeedbackDeps, build_feedback_graph
from event_agent.agents.respuesta_con_contexto import ConContextoDeps, build_con_contexto_graph
from event_agent.agents.respuesta_con_contexto.respondedor import Respondedor, RespondedorApagado, RespondedorLLM
from event_agent.agents.feedback.analyst import AnalizadorLLM
from event_agent.agents.redactar_mensaje import RedactarMensajeDeps, build_redactar_mensaje_graph
from event_agent.agents.redactar_mensaje.redactor import (
    RedactorMensaje,
    RedactorMensajeApagado,
    RedactorMensajeLLM,
)
from event_agent.agents.corregir_flyer import CorregirFlyerDeps, build_corregir_flyer_graph
from event_agent.agents.corregir_flyer.corrector import CorrectorFlyer, CorrectorFlyerApagado, CorrectorFlyerLLM
from event_agent.agents.redactar_flyer import RedactarFlyerDeps, build_redactar_flyer_graph
from event_agent.agents.redactar_flyer.redactor import RedactorFlyer, RedactorFlyerApagado, RedactorFlyerLLM
from event_agent.agents.revisar_landing import RevisarLandingDeps, build_revisar_landing_graph
from event_agent.agents.revisar_landing.revisor import Revisor, RevisorApagado, RevisorLLM
from event_agent.knowledge import VaultMarkdown
from event_agent.llm import crear_modelo, problema_con_la_clave
from event_agent.settings import Settings, get_settings

log = logging.getLogger(__name__)

FEEDBACK_TIMEOUT_S = 60.0  # no tiene el presupuesto de 5 s: corre después del evento


def modelo_disponible(settings: Settings) -> str | None:
    """None si se puede crear el modelo; si no, el motivo (para /health y logs)."""
    return problema_con_la_clave(settings)


def armar_clasificador(settings: Settings) -> Clasificador:
    motivo = modelo_disponible(settings)
    if motivo:
        log.warning("Clasificador apagado (%s): todo será FUERA_DE_ALCANCE hasta configurarlo", motivo)
        return ClasificadorApagado(motivo)
    return ClasificadorLLM(crear_modelo(settings), timeout_s=settings.agent_llm_timeout_s)


def armar_chatbot(settings: Settings, checkpointer: BaseCheckpointSaver | None) -> CompiledStateGraph:
    deps = ChatbotDeps(
        clasificador=armar_clasificador(settings),
        conocimiento=VaultMarkdown(settings.agent_vault_path),
        config=ChatbotConfig(
            min_confianza=settings.agent_min_confidence,
            turnos_historial=settings.agent_history_turns,
        ),
    )
    return build_chatbot_graph(deps, checkpointer=checkpointer)


def armar_feedback(settings: Settings) -> CompiledStateGraph:
    vault = VaultMarkdown(settings.agent_vault_path)
    if modelo_disponible(settings):
        from event_agent.agents.feedback.analyst import Analizador

        class _Apagado:
            async def analizar(self, estadisticas, respuestas):
                raise RuntimeError("analista apagado: sin modelo")

        analizador: Analizador = _Apagado()
    else:
        modelo = crear_modelo(settings, timeout_s=FEEDBACK_TIMEOUT_S, temperature=0.3)
        analizador = AnalizadorLLM(modelo, timeout_s=FEEDBACK_TIMEOUT_S)
    return build_feedback_graph(FeedbackDeps(analizador=analizador, almacen=vault))


def armar_redactor(settings: Settings) -> Redactor:
    """El modelo del asistente del equipo: con más margen que el del chatbot y algo de temperatura
    (redacta para personas, no clasifica)."""
    motivo = modelo_disponible(settings)
    if motivo:
        log.warning("Asistente del equipo apagado (%s): /agent/conversacion/resumen y /agent/bot/redactar dan 503", motivo)
        return RedactorApagado(motivo)
    modelo = crear_modelo(settings, timeout_s=settings.agent_consola_timeout_s, temperature=0.3)
    return RedactorLLM(modelo, timeout_s=settings.agent_consola_timeout_s)


def armar_resumen(settings: Settings, redactor: Redactor | None = None) -> CompiledStateGraph:
    return build_resumen_graph(AsistenteEquipoDeps(redactor or armar_redactor(settings)))


def armar_redaccion(settings: Settings, redactor: Redactor | None = None) -> CompiledStateGraph:
    return build_redaccion_graph(AsistenteEquipoDeps(redactor or armar_redactor(settings)))


def armar_flujos(settings: Settings, redactor: Redactor | None = None) -> CompiledStateGraph:
    return build_flujos_graph(AsistenteEquipoDeps(redactor or armar_redactor(settings)))


def armar_respondedor(settings: Settings) -> Respondedor:
    """Mismo presupuesto que el chatbot: esto corre dentro de los 5 s de WhatsApp."""
    motivo = modelo_disponible(settings)
    if motivo:
        log.warning("Respuesta con contexto apagada (%s): /agent/responder-con-contexto siempre hace handoff", motivo)
        return RespondedorApagado(motivo)
    return RespondedorLLM(crear_modelo(settings), timeout_s=settings.agent_llm_timeout_s)


def armar_con_contexto(settings: Settings, respondedor: Respondedor | None = None) -> CompiledStateGraph:
    deps = ConContextoDeps(respondedor or armar_respondedor(settings), min_confianza=settings.agent_min_confidence)
    return build_con_contexto_graph(deps)


def armar_revisor(settings: Settings) -> Revisor:
    """Corre en segundo plano (nadie espera en un chat): el modelo tiene casi todo el presupuesto de
    45 s, con margen para que la ruta responda disponible=false antes de que Spring corte."""
    motivo = modelo_disponible(settings)
    if motivo:
        log.warning("Revisar landing apagado (%s): /agent/revisar-landing responde disponible=false", motivo)
        return RevisorApagado(motivo)
    timeout_s = max(settings.revision_budget_s - 3.0, 1.0)
    return RevisorLLM(crear_modelo(settings, timeout_s=timeout_s), timeout_s=timeout_s)


def armar_revisar_landing(settings: Settings, revisor: Revisor | None = None) -> CompiledStateGraph:
    return build_revisar_landing_graph(RevisarLandingDeps(revisor or armar_revisor(settings)))


def armar_redactor_mensaje(settings: Settings) -> RedactorMensaje:
    """Corre dentro del presupuesto corto de la agenda (~4 s en Spring): el modelo tiene medio
    segundo menos que la ruta, para que esta conteste disponible=false a tiempo. Algo de
    temperatura: escribe para una persona, no clasifica."""
    motivo = modelo_disponible(settings)
    if motivo:
        log.warning("Redactar mensaje apagado (%s): /agent/redactar-mensaje responde disponible=false", motivo)
        return RedactorMensajeApagado(motivo)
    timeout_s = max(settings.mensaje_budget_s - 0.5, 0.5)
    return RedactorMensajeLLM(crear_modelo(settings, timeout_s=timeout_s, temperature=0.5), timeout_s=timeout_s)


def armar_redactar_mensaje(settings: Settings, redactor: RedactorMensaje | None = None) -> CompiledStateGraph:
    return build_redactar_mensaje_graph(RedactarMensajeDeps(redactor or armar_redactor_mensaje(settings)))


def armar_redactor_flyer(settings: Settings) -> RedactorFlyer:
    """Cada llamada tiene casi todo el presupuesto de la ruta (45 s); con los reintentos, quien manda
    es el presupuesto total de la ruta. Temperatura media: escribe una pieza de marca."""
    motivo = modelo_disponible(settings)
    if motivo:
        log.warning("Redactar flyer apagado (%s): /agent/redactar-flyer responde disponible=false", motivo)
        return RedactorFlyerApagado(motivo)
    timeout_s = max(settings.flyer_budget_s - 1, 1)
    return RedactorFlyerLLM(crear_modelo(settings, timeout_s=timeout_s, temperature=0.7), timeout_s=timeout_s)


def armar_redactar_flyer(settings: Settings, redactor: RedactorFlyer | None = None) -> CompiledStateGraph:
    nombre_modelo = settings.agent_llm_model.split(":", 1)[-1]
    return build_redactar_flyer_graph(RedactarFlyerDeps(redactor or armar_redactor_flyer(settings), nombre_modelo))


def armar_corrector_flyer(settings: Settings) -> CorrectorFlyer:
    """Como el redactor: cada llamada tiene casi todo el presupuesto de la ruta (45 s). Temperatura
    baja: aplica un cambio sobre un texto que ya existe y deja lo demás igual."""
    motivo = modelo_disponible(settings)
    if motivo:
        log.warning("Corregir flyer apagado (%s): /agent/corregir-flyer responde disponible=false", motivo)
        return CorrectorFlyerApagado(motivo)
    timeout_s = max(settings.flyer_budget_s - 1, 1)
    return CorrectorFlyerLLM(crear_modelo(settings, timeout_s=timeout_s, temperature=0.3), timeout_s=timeout_s)


def armar_corregir_flyer(settings: Settings, corrector: CorrectorFlyer | None = None) -> CompiledStateGraph:
    nombre_modelo = settings.agent_llm_model.split(":", 1)[-1]
    return build_corregir_flyer_graph(CorregirFlyerDeps(corrector or armar_corrector_flyer(settings), nombre_modelo))


# --- Fábricas sin argumentos para `langgraph dev` / LangGraph Studio ---------
# Studio pone su propio checkpointer: por eso aquí va None.

def chatbot_para_studio() -> CompiledStateGraph:
    return armar_chatbot(get_settings(), checkpointer=None)


def feedback_para_studio() -> CompiledStateGraph:
    return armar_feedback(get_settings())


def resumen_para_studio() -> CompiledStateGraph:
    return armar_resumen(get_settings())


def redaccion_para_studio() -> CompiledStateGraph:
    return armar_redaccion(get_settings())


def flujos_para_studio() -> CompiledStateGraph:
    return armar_flujos(get_settings())


def con_contexto_para_studio() -> CompiledStateGraph:
    return armar_con_contexto(get_settings())


def revisar_landing_para_studio() -> CompiledStateGraph:
    return armar_revisar_landing(get_settings())


def redactar_mensaje_para_studio() -> CompiledStateGraph:
    return armar_redactar_mensaje(get_settings())


def redactar_flyer_para_studio() -> CompiledStateGraph:
    return armar_redactar_flyer(get_settings())


def corregir_flyer_para_studio() -> CompiledStateGraph:
    return armar_corregir_flyer(get_settings())
