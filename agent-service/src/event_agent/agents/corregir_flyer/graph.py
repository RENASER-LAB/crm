"""Corregir flyer: el chat del flyer (specs/003, historia 7, R17, T063).

    START → entrada ─(bloqueo o no se puede)→ END      (sin llamar al modelo)
                    └→ corregir → END                  (hasta 1 + 2 llamadas)

`entrada` no llama al modelo si falta el evento, o si lo que pide la persona ya trae un teléfono,
un enlace, un correo, un @usuario, un QR, una fecha, una hora o la sede: eso es NO_PERMITIDO de
antemano (FR-029, FR-041).

`corregir` pide la salida estructurada. RESPUESTA y NO_PERMITIDO salen tal cual, sin contenido. Un
CAMBIO pasa por las barreras de «redactar flyer», importadas y no copiadas, y por el techo del
titular, con el mismo bucle: hasta dos reintentos en total, compartidos (entrevista de T020). Un
CAMBIO que no cambia nada también vuelve al modelo. Si al final solo sobra titular, sale la mejor
propuesta con `titularSobra`. Si lo que queda son solo faltas de lo que la imagen no puede llevar,
la persona pidió algo que no se puede: sale NO_PERMITIDO con una explicación fija. Si queda otra
falta, disponible=false. El uso es la suma de todas las llamadas y va siempre que se llamó al modelo
(FR-031). Sin checkpointer: la conversación la guarda el CRM.
"""
from __future__ import annotations

import logging
from dataclasses import dataclass
from typing import Any, TypedDict

from langchain_core.messages import AIMessage, BaseMessage, HumanMessage, SystemMessage
from langgraph.graph import END, START, StateGraph
from langgraph.graph.state import CompiledStateGraph

from event_agent.agents.corregir_flyer.corrector import CorrectorFlyer
from event_agent.agents.corregir_flyer.prompts import SYSTEM, render_correccion, render_peticion
from event_agent.agents.redactar_flyer import guards
from event_agent.agents.redactar_flyer.graph import MAX_REINTENTOS
from event_agent.agents.redactar_flyer.modelo import FlyerModelo
from event_agent.agents.redactar_flyer.redactor import RedactorApagado, SalidaSinEstructura, Tokens
from event_agent.schemas import (
    LIMITE_RESPUESTA_CHAT,
    ContenidoFlyer,
    CorregirFlyerRequest,
    CorregirFlyerResult,
    RedactarFlyerRequest,
    TipoCorreccion,
    UsoFlyer,
)

log = logging.getLogger(__name__)

# Lo que la imagen nunca lleva, o que no sale del texto: si es lo único que falla, se pidió eso.
PROHIBIDAS = {"contacto", "fecha_u_hora", "sede", "cifra_inventada", "testimonio_sin_caso"}

_POR_QUE = {
    "contacto": "La imagen del flyer no lleva teléfonos, enlaces, correos, @usuarios ni QR: para escribir está el botón.",
    "fecha_u_hora": "Las fechas y las horas las pinta el sistema con los datos de la campaña: si cambiaron, se corrigen ahí.",
    "sede": "La sede la pinta el sistema con los datos de la campaña: si cambió, se corrige ahí.",
    "cifra_inventada": "Solo puedo usar las cifras que están en la información del evento.",
    "testimonio_sin_caso": "Solo puedo contar casos que estén en la información del evento.",
}
_SI_SE_PUEDE = "Sí puedo cambiar el texto: el titular, la bajada, la pregunta, los puntos o el botón."
_PEDIR_NO_PERMITIDO = ("Si eso es justo lo que pidió la persona, no se puede: responde con tipo NO_PERMITIDO y "
                       "explícale por qué.")


class EstadoCorregirFlyer(TypedDict, total=False):
    peticion: dict[str, Any]
    bloqueo: str | None
    resultado: dict[str, Any]


@dataclass(frozen=True)
class CorregirFlyerDeps:
    corrector: CorrectorFlyer
    nombre_modelo: str = "desconocido"
    """Sin el proveedor («deepseek-flash»): la clave de su tarifa en el CRM."""


def no_permitido(codigos: list[str], uso: UsoFlyer | None = None) -> CorregirFlyerResult:
    """NO_PERMITIDO con la explicación de cada código, sin depender del modelo."""
    motivos = [_POR_QUE[c] for c in dict.fromkeys(codigos) if c in _POR_QUE]
    return CorregirFlyerResult(disponible=True, tipo=TipoCorreccion.NO_PERMITIDO,
                               respuesta=" ".join([*motivos, _SI_SE_PUEDE]), uso=uso)


def _base(req: CorregirFlyerRequest) -> RedactarFlyerRequest:
    """La petición con la que revisan las barreras de «redactar flyer»."""
    return RedactarFlyerRequest(angulo=req.angulo, evento=req.evento, dias=req.dias, marca=req.marca,
                                ponente=req.ponente, titularMaxPalabras=req.titularMaxPalabras)


def _normalizado(c: ContenidoFlyer) -> dict[str, Any]:
    def norma(v: Any) -> Any:
        if isinstance(v, list):
            return [x for x in (guards.limpio(i) for i in v) if x] or None
        return guards.limpio(v) if isinstance(v, str) else v
    return {k: norma(v) for k, v in c.model_dump().items()}


def build_corregir_flyer_graph(deps: CorregirFlyerDeps) -> CompiledStateGraph:
    req_de = CorregirFlyerRequest.model_validate

    def uso(tokens: Tokens) -> UsoFlyer:
        return UsoFlyer(modelo=deps.nombre_modelo, tokensEntrada=tokens.entrada, tokensEntradaCache=tokens.cache,
                        tokensSalida=tokens.salida)

    def entrada(state: EstadoCorregirFlyer) -> dict:
        req = req_de(state["peticion"])
        if not req.evento.nombre.strip():
            return {"bloqueo": "sin_evento", "resultado": CorregirFlyerResult.no_disponible("sin_evento").model_dump()}
        fallas = guards.contacto_fecha_o_sede(req.instruccion, req.dias)
        if fallas:
            return {"bloqueo": "no_permitido",
                    "resultado": no_permitido([f.codigo for f in fallas]).model_dump()}
        return {"bloqueo": None}

    async def corregir(state: EstadoCorregirFlyer) -> dict:
        req = req_de(state["peticion"])
        base = _base(req)
        actual = _normalizado(req.contenido)
        mensajes: list[BaseMessage] = [SystemMessage(content=SYSTEM), HumanMessage(content=render_peticion(req))]
        gastado = Tokens.cero()
        mejor: tuple[FlyerModelo, str, int] | None = None
        ultimas: list[guards.Falla] = []
        for intento in range(1 + MAX_REINTENTOS):
            try:
                propuesta, tokens = await deps.corrector.corregir(mensajes)
            except SalidaSinEstructura as exc:
                gastado = gastado.mas(exc.tokens)
                log.warning("corregir_flyer: intento %d sin estructura (%s)", intento + 1, exc)
                ultimas = [guards.Falla("sin_estructura", "La respuesta no tenía el formato pedido.")]
                continue
            except RedactorApagado as exc:  # sin clave: no se llamó a nadie
                log.warning("corregir_flyer: %s", exc)
                return {"resultado": CorregirFlyerResult.no_disponible("modelo_apagado").model_dump()}
            except Exception as exc:  # modelo caído o lento: la llamada pudo cobrarse, sin saber cuánto
                log.warning("corregir_flyer: el modelo falló (%s: %s)", type(exc).__name__, exc)
                return {"resultado": CorregirFlyerResult.no_disponible(
                    "modelo_no_disponible", uso(gastado.mas(Tokens.desconocidos()))).model_dump()}
            gastado = gastado.mas(tokens)

            fallas: list[guards.Falla] = []
            respuesta = guards.limpio(propuesta.respuesta)
            if respuesta is None:
                fallas.append(guards.Falla("falta_respuesta", "Falta la respuesta para la persona."))
            elif len(respuesta) > LIMITE_RESPUESTA_CHAT:
                fallas.append(guards.Falla("largo_respuesta",
                                           f"La respuesta admite hasta {LIMITE_RESPUESTA_CHAT} caracteres: acórtala."))
            sobra = 0
            if propuesta.tipo is not TipoCorreccion.CAMBIO:
                if not fallas:
                    return {"resultado": CorregirFlyerResult(disponible=True, tipo=propuesta.tipo, respuesta=respuesta,
                                                             uso=uso(gastado)).model_dump()}
            elif propuesta.flyer is None:
                fallas.append(guards.Falla("falta_flyer", "Con tipo CAMBIO va el flyer completo, con el cambio aplicado."))
            else:
                fallas += guards.revisar(propuesta.flyer, base)
                if not fallas and _normalizado(guards.contenido(propuesta.flyer)) == actual:
                    fallas.append(guards.Falla("sin_cambio", "El flyer quedó igual: aplica lo pedido o, si no se "
                                               "puede, responde con tipo NO_PERMITIDO."))
                sobra = guards.palabras_titular(propuesta.flyer) - req.titularMaxPalabras
                if not fallas and (mejor is None or sobra < mejor[2]):
                    mejor = (propuesta.flyer, respuesta or "", sobra)
                if not fallas and sobra <= 0:
                    break
            ultimas = fallas
            pedidos = [f.mensaje for f in fallas]
            if sobra > 0 and propuesta.flyer is not None:
                pedidos.append(f"El titular entero (titular y titular_acento juntos) tiene "
                               f"{guards.palabras_titular(propuesta.flyer)} palabras y el techo es "
                               f"{req.titularMaxPalabras}: acórtalo sin perder la idea.")
            if any(f.codigo in PROHIBIDAS for f in fallas):
                pedidos.append(_PEDIR_NO_PERMITIDO)
            mensajes = [*mensajes, AIMessage(content=propuesta.model_dump_json()),
                        HumanMessage(content=render_correccion(pedidos))]

        if mejor is not None:
            flyer, respuesta, sobra = mejor
            return {"resultado": CorregirFlyerResult(
                disponible=True,
                tipo=TipoCorreccion.CAMBIO,
                respuesta=respuesta,
                contenido=guards.contenido(flyer),
                fotoIdeal=guards.limpio(flyer.foto_ideal) or guards.limpio(req.fotoIdeal),
                titularSobra=sobra if sobra > 0 else None,
                uso=uso(gastado),
            ).model_dump()}
        codigos = [f.codigo for f in ultimas]
        if codigos and all(c in PROHIBIDAS for c in codigos):
            return {"resultado": no_permitido(codigos, uso(gastado)).model_dump()}
        motivo = ",".join(dict.fromkeys(codigos)) or "sin_propuesta"
        return {"resultado": CorregirFlyerResult.no_disponible(f"barreras:{motivo}", uso(gastado)).model_dump()}

    b = StateGraph(EstadoCorregirFlyer)
    b.add_node("entrada", entrada)
    b.add_node("corregir", corregir)
    b.add_edge(START, "entrada")
    b.add_conditional_edges("entrada", lambda s: END if s.get("bloqueo") else "corregir", ["corregir", END])
    b.add_edge("corregir", END)
    return b.compile(name="corregir_flyer")
