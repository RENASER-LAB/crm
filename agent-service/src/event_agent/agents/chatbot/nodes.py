"""Nodos del grafo chatbot.

Cada nodo: recibe el estado, hace UNA cosa, devuelve solo lo que cambia.
Las dependencias (clasificador, conocimiento) entran por el constructor:
los nodos no saben si hay DeepSeek, Claude o un doble de prueba detrás.
"""
from __future__ import annotations

import logging
from collections.abc import Callable
from dataclasses import dataclass
from datetime import date, datetime
from zoneinfo import ZoneInfo

from langchain_core.messages import AIMessage, BaseMessage, HumanMessage

from event_agent.agents.chatbot import responses
from event_agent.agents.chatbot.classifier import Clasificacion, Clasificador
from event_agent.agents.chatbot.guards import input_guard, output_guard
from event_agent.agents.chatbot.state import ChatState
from event_agent.knowledge import Conocimiento, notas_del_contexto
from event_agent.schemas import Accion, AgentResult, Contexto, Intencion, TipoAccion

log = logging.getLogger(__name__)


@dataclass(frozen=True)
class ChatbotConfig:
    min_confianza: float = 0.6
    turnos_historial: int = 6


def hoy_en_lima() -> date:
    """Hoy en la zona de los eventos, no en la del servidor (que corre en UTC)."""
    return datetime.now(ZoneInfo("America/Lima")).date()


@dataclass(frozen=True)
class ChatbotDeps:
    clasificador: Clasificador
    conocimiento: Conocimiento
    config: ChatbotConfig = ChatbotConfig()
    # Inyectable para que los tests no dependan del calendario.
    hoy: Callable[[], date] = hoy_en_lima


def _ctx(state: ChatState) -> Contexto:
    return Contexto.model_validate(state["contexto"])


def _clasificacion(state: ChatState) -> Clasificacion:
    return Clasificacion.model_validate(state["clasificacion"])


def _resultado(intencion: Intencion, respuesta: str | None, acciones: list[Accion], confianza: float) -> dict:
    """Arma el AgentResult; sin texto ⇒ handoff (nunca se responde vacío sin avisar).

    Siempre mode="json": al estado van strings, no objetos Enum. El checkpointer
    los serializa a Postgres y debe poder leerlos aunque cambie una clase."""
    if not respuesta:
        return AgentResult.fuera_de_alcance(confianza).model_dump(mode="json")
    return AgentResult(
        intencion=intencion, respuesta=respuesta, acciones=acciones, handoff=False, confianza=confianza
    ).model_dump(mode="json")


class ChatbotNodes:
    def __init__(self, deps: ChatbotDeps) -> None:
        self.deps = deps

    # 1 ------------------------------------------------------------------
    def input_guard(self, state: ChatState) -> dict:
        motivo = input_guard(state["mensaje"])
        if motivo:
            log.info("input_guard bloqueó el mensaje: %s", motivo)
        return {
            "messages": [HumanMessage(content=state["mensaje"])],
            # reset del trabajo del turno anterior (el estado persiste por thread)
            "bloqueo": motivo,
            "clasificacion": None,
            "notas": [],
        }

    # 2 ------------------------------------------------------------------
    async def clasificar(self, state: ChatState) -> dict:
        historial = self._historial(state)
        try:
            c = await self.deps.clasificador.clasificar(state["mensaje"], _ctx(state), historial)
        except Exception as exc:  # timeout, red, JSON roto: nunca tumba el turno
            log.warning("clasificador falló (%s): FUERA_DE_ALCANCE", type(exc).__name__)
            c = Clasificacion(intencion=Intencion.FUERA_DE_ALCANCE, confianza=0.0, motivo=f"error:{type(exc).__name__}")
        if c.intencion is not Intencion.FUERA_DE_ALCANCE and c.confianza < self.deps.config.min_confianza:
            log.info("confianza %.2f < %.2f: %s → FUERA_DE_ALCANCE", c.confianza, self.deps.config.min_confianza, c.intencion.value)
            c = c.model_copy(update={"intencion": Intencion.FUERA_DE_ALCANCE, "motivo": f"baja_confianza:{c.motivo}"})
        return {"clasificacion": c.model_dump(mode="json")}

    def _historial(self, state: ChatState) -> list[BaseMessage]:
        n = self.deps.config.turnos_historial * 2
        previos = list(state.get("messages", []))[:-1]  # el último es el mensaje actual
        return previos[-n:] if n else []

    # 3a -----------------------------------------------------------------
    def conocimiento(self, state: ChatState) -> dict:
        c, ctx = _clasificacion(state), _ctx(state)
        pasado = responses.evento_pasado(ctx, self.deps.hoy())
        if c.intencion is Intencion.SALUDO:
            # «gracias», «ok, chau»: se despide, no se le vuelve a ofrecer el menú.
            texto = responses.despedida(ctx) if responses.es_cierre(state["mensaje"]) else responses.saludo(ctx, pasado)
            return {"notas": [], "resultado": _resultado(c.intencion, texto, [], c.confianza)}
        # Dar la dirección de un evento que ya pasó es mandar a alguien a un sitio donde no hay
        # nada: se dice que pasó, sin dirección ni horario.
        if pasado:
            return {"notas": [], "resultado": _resultado(c.intencion, responses.ya_paso(ctx), [], c.confianza)}
        notas = self._notas(ctx, c.intencion)
        plantilla = {
            Intencion.CONSULTAR_UBICACION: responses.ubicacion,
            Intencion.CONSULTAR_HORARIO: responses.horario,
        }
        texto = responses.con_seguimiento(plantilla[c.intencion](ctx, notas), c.intencion, state["mensaje"])
        return {"notas": notas, "resultado": _resultado(c.intencion, texto, [], c.confianza)}

    def _notas(self, ctx: Contexto, intencion: Intencion) -> list[str]:
        """Manda lo cargado en el CRM; las notas del vault quedan para los eventos de antes."""
        del_crm = notas_del_contexto(ctx, intencion)
        if del_crm:
            return del_crm
        return [n.texto for n in self.deps.conocimiento.notas(ctx.evento.slug or "", intencion)]

    # 3b -----------------------------------------------------------------
    def accion(self, state: ChatState) -> dict:
        """Propone la acción. NUNCA la ejecuta: Spring valida y decide."""
        c, ctx = _clasificacion(state), _ctx(state)
        tipo = TipoAccion(c.intencion.value)
        # Sobre un evento que ya pasó no hay nada que confirmar, cancelar ni reenviar: decirlo es
        # mejor que prometer una entrada que no va a llegar. La baja se respeta siempre.
        if tipo is not TipoAccion.SOLICITAR_BAJA and responses.evento_pasado(ctx, self.deps.hoy()):
            return {"resultado": _resultado(c.intencion, responses.ya_paso(ctx), [], c.confianza)}
        if tipo is TipoAccion.ELEGIR_DIAS:
            ids = [d.id for d in ctx.dias if d.id and d.id in c.dias_elegidos]
            if not ids:  # no entendimos qué días: preguntamos con las opciones reales
                return {"resultado": _resultado(c.intencion, responses.preguntar_dias(ctx), [], c.confianza)}
            texto = responses.con_seguimiento(responses.dias_elegidos(ctx, ids), c.intencion, state["mensaje"])
            return {"resultado": _resultado(c.intencion, texto, [Accion(tipo=tipo, dias=ids)], c.confianza)}
        plantilla = {
            TipoAccion.CONFIRMAR_ASISTENCIA: responses.confirmar,
            TipoAccion.CANCELAR_ASISTENCIA: responses.cancelar,
            TipoAccion.REENVIAR_QR: responses.reenviar_qr,
            TipoAccion.SOLICITAR_BAJA: responses.baja,
        }
        # La baja no lleva seguimiento (no está en la tabla): quien se va no recibe más preguntas.
        texto = responses.con_seguimiento(plantilla[tipo](ctx), c.intencion, state["mensaje"])
        return {"resultado": _resultado(c.intencion, texto, [Accion(tipo=tipo)], c.confianza)}

    # 3c -----------------------------------------------------------------
    def feedback(self, state: ChatState) -> dict:
        c, ctx = _clasificacion(state), _ctx(state)
        texto = responses.con_seguimiento(responses.gracias_feedback(ctx), c.intencion, state["mensaje"])
        return {"resultado": _resultado(c.intencion, texto, [], c.confianza)}

    # 3d -----------------------------------------------------------------
    def handoff(self, state: ChatState) -> dict:
        """Callarse y pasar a una persona. Es la salida segura de todo lo demás."""
        c = state.get("clasificacion")
        confianza = c["confianza"] if c else 1.0
        return {"resultado": AgentResult.fuera_de_alcance(confianza).model_dump(mode="json")}

    # 4 ------------------------------------------------------------------
    def output_guard(self, state: ChatState) -> dict:
        resultado = AgentResult.model_validate(state["resultado"])
        fallos = output_guard(resultado, _ctx(state), state.get("notas", []))
        if fallos:
            log.warning("output_guard bloqueó la respuesta: %s", fallos)
            resultado = AgentResult.fuera_de_alcance(resultado.confianza)
        etiqueta = f"[{resultado.intencion}]" + (f" {resultado.respuesta}" if resultado.respuesta else " (handoff)")
        return {"resultado": resultado.model_dump(mode="json"), "messages": [AIMessage(content=etiqueta)]}
