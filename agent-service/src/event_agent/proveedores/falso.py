"""Proveedor determinista y sin red, para pruebas y e2e (AGENTES_AUTH=falso).

Escribe un reporte corto que SOLO cita cifras del pedido. Lee las cifras del bloque JSON que arma
`prompts.py` (entre las marcas CIFRAS_JSON); si no hay bloque, devuelve un texto sin números.
"""
from __future__ import annotations

import json
import re

from event_agent.proveedores.base import Proveedor, RespuestaIA

_RE_BLOQUE = re.compile(r"<<CIFRAS_JSON>>\s*(\{.*?\})\s*<<FIN_CIFRAS_JSON>>", re.DOTALL)


def _fmt(v: float) -> str:
    return str(int(v)) if float(v).is_integer() else f"{v:.2f}"


class ProveedorFalso:
    async def generar(self, sistema: str, usuario: str, *, timeout_s: float) -> RespuestaIA:
        m = _RE_BLOQUE.search(usuario)
        cifras: dict[str, float] = json.loads(m.group(1)) if m else {}
        if cifras:
            nombre, valor = next(iter(cifras.items()))
            pasado = f"**Lo que pasó:** {nombre} fue {_fmt(valor)} en el período."
        else:
            pasado = "**Lo que pasó:** hubo movimiento en el período."
        texto = (
            f"{pasado}\n\n"
            "**Lo que preocupa:** conviene vigilar que el ritmo no baje.\n\n"
            "**Acción sugerida:** revisar con el equipo qué canal trajo más gente y repetirlo."
        )
        return RespuestaIA(texto=texto, proveedor=Proveedor.CLAVE_API, modelo="falso", costo_usd=0.0)
