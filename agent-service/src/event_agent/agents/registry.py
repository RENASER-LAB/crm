"""Ensamblado de agentes: aquí (y solo aquí) se conectan settings → piezas reales → grafo.

Agregar un agente = una función `armar_<nombre>` + una entrada en `langgraph.json`.
Los grafos nunca leen settings ni crean modelos por su cuenta.
"""
from __future__ import annotations

import logging

from langgraph.graph.state import CompiledStateGraph

from event_agent.agents.asistente_equipo import (
    AsistenteEquipoDeps,
    build_flujos_graph,
    build_redaccion_graph,
    build_resumen_graph,
)
from event_agent.agents.asistente_equipo.redactor import Redactor, RedactorApagado, RedactorLLM
from event_agent.agents.analisis_contenido import AnalisisContenidoDeps, build_analisis_contenido_graph
from event_agent.agents.analisis_proyecto import AnalisisProyectoDeps, build_analisis_proyecto_graph
from event_agent.agents.coach import CoachDeps, build_calificar_graph, build_informe_graph
from event_agent.agents.conversacion import ConversacionDeps, build_conversacion_graph
from event_agent.agents.conversacion.despacho import Despacho
from event_agent.agents.seguimiento import SeguimientoDeps, build_seguimiento_graph
from event_agent.agents.feedback import FeedbackDeps, build_feedback_graph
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
from event_agent.proveedores import (
    ProveedorIA,
    crear_proveedor,
    crear_proveedor_chat,
    crear_proveedor_coach,
    crear_proveedor_contenido,
)
from event_agent.proveedores.base import ProveedorIAConImagenes
from event_agent.proveedores.suscripcion_chatgpt import ProveedorSuscripcionChatGPT
from event_agent.settings import Settings, get_settings

log = logging.getLogger(__name__)

FEEDBACK_TIMEOUT_S = 60.0  # no tiene el presupuesto de 5 s: corre después del evento


def modelo_disponible(settings: Settings) -> str | None:
    """None si se puede crear el modelo; si no, el motivo (para /health y logs)."""
    return problema_con_la_clave(settings)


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
    """El modelo del asistente del equipo: con margen de consola y algo de temperatura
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


def armar_analisis_proyecto(settings: Settings, proveedor: ProveedorIA | None = None,
                            suscripcion: ProveedorSuscripcionChatGPT | None = None) -> CompiledStateGraph:
    """El Analista de Proyecto (spec 028). Piensa con la suscripción de ChatGPT (o la clave, o el falso: AGENTES_AUTH).
    El proveedor vive tanto como el servicio: su candado de «un Codex a la vez» es del proceso. El tope por
    ejecución va dos segundos por debajo del de la ruta, para que conteste el proveedor y no el corte.
    `suscripcion`: la instancia que comparte con el análisis de contenido (spec 050), para que Codex corra de a uno por sesión."""
    proveedor = proveedor or crear_proveedor(settings, suscripcion)
    return build_analisis_proyecto_graph(
        AnalisisProyectoDeps(proveedor, timeout_s=max(settings.agentes_timeout_s - 2.0, 1.0)))


def armar_analisis_contenido(settings: Settings, proveedor: ProveedorIAConImagenes | None = None,
                             suscripcion: ProveedorSuscripcionChatGPT | None = None) -> CompiledStateGraph:
    """El análisis de contenido (spec 050). Piensa SOLO con la suscripción de ChatGPT (sin respaldo con clave de API) y, con
    `suscripcion`, comparte la instancia (y el candado) de los reportes. Mismo tope por ejecución que el analista de proyecto."""
    proveedor = proveedor or crear_proveedor_contenido(settings, suscripcion)
    return build_analisis_contenido_graph(
        AnalisisContenidoDeps(proveedor, timeout_s=max(settings.agentes_timeout_s - 2.0, 1.0)))


def armar_seguimiento(settings: Settings, proveedor: ProveedorIA | None = None) -> CompiledStateGraph:
    """El agente de Seguimiento (spec 031): mismo proveedor que el Analista (suscripción con respaldo, o el falso)."""
    proveedor = proveedor or crear_proveedor(settings)
    return build_seguimiento_graph(SeguimientoDeps(proveedor, timeout_s=max(settings.agentes_timeout_s - 2.0, 1.0)))


def armar_despacho_chat(settings: Settings, proveedor: ProveedorIA | None = None) -> Despacho:
    """La cola de admisión del chat de ventas (spec 041): vive tanto como el servicio, porque su candado y su promedio de
    servicio son del proceso. La clave de API solo entra si hay una configurada."""
    proveedor = proveedor or crear_proveedor_chat(settings)
    return Despacho(
        proveedor, respaldo_clave=getattr(proveedor, "respaldo", None), tope_s=settings.agente_chat_timeout_s,
        margen_s=settings.agente_chat_margen_s, cola_max=settings.agente_chat_cola_max,
        s_inicial_s=settings.agente_chat_s_inicial_s, pausa_limite_s=settings.agente_chat_pausa_limite_min * 60,
        respaldo_saturacion=settings.agente_chat_respaldo_saturacion)


def armar_conversacion(settings: Settings, despacho: Despacho | None = None) -> CompiledStateGraph:
    """El chat de ventas (spec 041): el modelo es la suscripción de ChatGPT con sesión propia, o el falso en pruebas."""
    despacho = despacho or armar_despacho_chat(settings)
    return build_conversacion_graph(ConversacionDeps(despacho, timeout_s=settings.agente_chat_timeout_s))


def armar_coach_calificar(settings: Settings, proveedor: ProveedorIA | None = None) -> CompiledStateGraph:
    """El coach que califica conversaciones (spec 043): el proveedor del chat de ventas (suscripción con sesión propia,
    respaldo de clave apagado) y el tope del chat. No lee ni cambia ninguna de las dos banderas."""
    return build_calificar_graph(CoachDeps(proveedor or crear_proveedor_coach(settings), timeout_s=settings.agente_chat_timeout_s))


def armar_coach_informe(settings: Settings, proveedor: ProveedorIA | None = None) -> CompiledStateGraph:
    """El informe semanal del coach (spec 043): el mismo proveedor que el chat de ventas. Puede tardar más que un turno de chat:
    lo llama el CRM desde un trabajo en segundo plano, con el tope de los agentes de segundo plano."""
    return build_informe_graph(CoachDeps(proveedor or crear_proveedor_coach(settings),
                                         timeout_s=max(settings.agentes_timeout_s - 2.0, 1.0)))


# --- Fábricas sin argumentos para `langgraph dev` / LangGraph Studio ---------

def feedback_para_studio() -> CompiledStateGraph:
    return armar_feedback(get_settings())


def resumen_para_studio() -> CompiledStateGraph:
    return armar_resumen(get_settings())


def redaccion_para_studio() -> CompiledStateGraph:
    return armar_redaccion(get_settings())


def flujos_para_studio() -> CompiledStateGraph:
    return armar_flujos(get_settings())


def revisar_landing_para_studio() -> CompiledStateGraph:
    return armar_revisar_landing(get_settings())


def redactar_mensaje_para_studio() -> CompiledStateGraph:
    return armar_redactar_mensaje(get_settings())


def redactar_flyer_para_studio() -> CompiledStateGraph:
    return armar_redactar_flyer(get_settings())


def corregir_flyer_para_studio() -> CompiledStateGraph:
    return armar_corregir_flyer(get_settings())


def analisis_proyecto_para_studio() -> CompiledStateGraph:
    return armar_analisis_proyecto(get_settings())


def analisis_contenido_para_studio() -> CompiledStateGraph:
    return armar_analisis_contenido(get_settings())


def seguimiento_para_studio() -> CompiledStateGraph:
    return armar_seguimiento(get_settings())


def coach_calificar_para_studio() -> CompiledStateGraph:
    return armar_coach_calificar(get_settings())


def coach_informe_para_studio() -> CompiledStateGraph:
    return armar_coach_informe(get_settings())
