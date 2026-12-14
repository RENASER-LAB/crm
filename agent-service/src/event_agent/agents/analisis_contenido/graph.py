"""Análisis de contenido: por qué unas publicaciones funcionaron mejor que otras (spec 050).

    START → entrada ─(bloqueo)→ END
                    └→ analista → guardarraíl → END

Solo ve lo que manda el CRM (textos, cifras ya calculadas e imágenes): no consulta nada ni guarda nada. «Piensa» con un
`ProveedorIAConImagenes` que es la suscripción de ChatGPT SOLA (nunca la clave de API) o el falso en pruebas. Cualquier falla
acaba en `disponible=false` con su motivo: nunca una excepción. Los logs no llevan textos, nombres ni cuentas.
"""
from __future__ import annotations

import logging
from dataclasses import dataclass
from typing import Any, TypedDict

from langgraph.graph import END, START, StateGraph
from langgraph.graph.state import CompiledStateGraph

from event_agent.agents.analisis_contenido import guards
from event_agent.agents.analisis_contenido.prompts import SYSTEM, render_peticion
from event_agent.proveedores.base import ErrorIA, ProveedorIAConImagenes, RespuestaIA
from event_agent.proveedores.imagenes import ImagenIA, leer_imagen
from event_agent.schemas import AnalisisContenidoRequest, AnalisisContenidoResult, MotivoAnalisis

log = logging.getLogger(__name__)


class EstadoContenido(TypedDict, total=False):
    peticion: dict[str, Any]
    bloqueo: str | None
    respuesta: RespuestaIA
    imagenes_vistas: int
    resultado: dict[str, Any]


@dataclass(frozen=True)
class AnalisisContenidoDeps:
    proveedor: ProveedorIAConImagenes
    timeout_s: float  # lo que puede tardar el proveedor (la ruta pone además el tope total)


def _motivo(valor: str) -> MotivoAnalisis:
    try:
        return MotivoAnalisis(valor)
    except ValueError:  # un motivo del proveedor que el contrato no conoce
        return MotivoAnalisis.error


def imagenes_de(req: AnalisisContenidoRequest) -> tuple[list[ImagenIA], list[str]]:
    """Las imágenes que valen (una mala se descarta, sin tumbar nada) y las refs a las que pertenecen, en el mismo orden."""
    imagenes: list[ImagenIA] = []
    refs: list[str] = []
    for p in req.publicaciones:
        imagen = leer_imagen(p.imagen.tipo, p.imagen.base64) if p.imagen else None
        if imagen is not None:
            imagenes.append(imagen)
            refs.append(p.ref)
    return imagenes, refs


def build_analisis_contenido_graph(deps: AnalisisContenidoDeps) -> CompiledStateGraph:
    req = AnalisisContenidoRequest.model_validate

    def entrada(state: EstadoContenido) -> dict:
        try:
            req(state["peticion"])
        except ValueError as exc:  # la ruta ya da 422; esto cubre LangGraph Studio y otros llamadores
            log.warning("analisis_contenido: entrada inválida (%s)", type(exc).__name__)
            return {"bloqueo": "entrada_invalida", "resultado": AnalisisContenidoResult.no_disponible(MotivoAnalisis.error).model_dump()}
        return {"bloqueo": None}

    async def analista(state: EstadoContenido) -> dict:
        peticion = req(state["peticion"])
        imagenes, refs = imagenes_de(peticion)
        descartadas = sum(1 for p in peticion.publicaciones if p.imagen) - len(imagenes)
        if descartadas:
            log.info("analisis_contenido: %d imagen(es) descartada(s) por no valer", descartadas)
        try:
            respuesta = await deps.proveedor.generar(SYSTEM, render_peticion(peticion, refs), timeout_s=deps.timeout_s, imagenes=imagenes)
        except ErrorIA as err:
            log.warning("analisis_contenido: sin respuesta (%s)", err.motivo.value)  # sin `detalle`: puede traer texto del pedido
            return {"resultado": AnalisisContenidoResult.no_disponible(_motivo(err.motivo.value)).model_dump()}
        except Exception as exc:  # un proveedor que se porta mal no tumba al CRM
            log.warning("analisis_contenido: el proveedor falló (%s)", type(exc).__name__)
            return {"resultado": AnalisisContenidoResult.no_disponible(MotivoAnalisis.error).model_dump()}
        return {"respuesta": respuesta, "imagenes_vistas": len(imagenes)}

    def guardarrail(state: EstadoContenido) -> dict:
        if "resultado" in state:  # el analista ya dijo que no
            return {}
        return {"resultado": guards.salida(state["respuesta"], req(state["peticion"]), state.get("imagenes_vistas", 0)).model_dump()}

    b = StateGraph(EstadoContenido)
    b.add_node("entrada", entrada)
    b.add_node("analista", analista)
    b.add_node("guardarrail", guardarrail)
    b.add_edge(START, "entrada")
    b.add_conditional_edges("entrada", lambda s: END if s.get("bloqueo") else "analista", ["analista", END])
    b.add_edge("analista", "guardarrail")
    b.add_edge("guardarrail", END)
    return b.compile(name="analisis_contenido")
