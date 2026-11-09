"""Proveedor con clave de API: la fábrica de siempre (`llm.py`, hoy DeepSeek)."""
from __future__ import annotations

import asyncio

from langchain_core.messages import HumanMessage, SystemMessage

from event_agent.llm import crear_modelo, problema_con_la_clave
from event_agent.proveedores.base import ErrorIA, Motivo, Proveedor, RespuestaIA
from event_agent.settings import Settings


class ProveedorClaveApi:
    def __init__(self, settings: Settings) -> None:
        self._s = settings

    @property
    def hay_clave(self) -> bool:
        return problema_con_la_clave(self._s) is None

    async def generar(self, sistema: str, usuario: str, *, timeout_s: float) -> RespuestaIA:
        problema = problema_con_la_clave(self._s)
        if problema:
            raise ErrorIA(Motivo.SIN_CLAVE, problema)
        modelo = crear_modelo(self._s, timeout_s=timeout_s, temperature=0.3)
        try:
            salida = await asyncio.wait_for(
                modelo.ainvoke([SystemMessage(content=sistema), HumanMessage(content=usuario)]), timeout=timeout_s)
        except TimeoutError as exc:
            raise ErrorIA(Motivo.TIMEOUT, "la clave de API no respondió a tiempo") from exc
        except Exception as exc:
            raise ErrorIA(Motivo.ERROR, f"{type(exc).__name__}: {str(exc)[:200]}") from exc
        texto = salida.content if isinstance(salida.content, str) else "".join(
            p.get("text", "") if isinstance(p, dict) else str(p) for p in salida.content)
        uso = getattr(salida, "usage_metadata", None) or {}
        t_in, t_out = uso.get("input_tokens"), uso.get("output_tokens")
        return RespuestaIA(
            texto=texto.strip(), proveedor=Proveedor.CLAVE_API,
            modelo=self._s.agent_llm_model.split(":", 1)[-1],
            tokens_entrada=t_in, tokens_salida=t_out, costo_usd=self._costo(t_in, t_out))

    def _costo(self, t_in: int | None, t_out: int | None) -> float | None:
        p_in, p_out = self._s.agentes_precio_entrada_usd_mtok, self._s.agentes_precio_salida_usd_mtok
        if p_in is None or p_out is None or t_in is None or t_out is None:
            return None
        return round((t_in * p_in + t_out * p_out) / 1_000_000, 6)
