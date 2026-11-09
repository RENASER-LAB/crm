"""Proveedor determinista y sin red, para pruebas y e2e (AGENTES_AUTH=falso).

Escribe un reporte corto que SOLO cita cifras del pedido. Lee las cifras del bloque JSON que arma
`prompts.py` (entre las marcas CIFRAS_JSON); si no hay bloque, devuelve un texto sin números.
"""
from __future__ import annotations

import json
import re

from event_agent.proveedores.base import Proveedor, RespuestaIA

_RE_BLOQUE = re.compile(r"<<CIFRAS_JSON>>\s*(\{.*?\})\s*<<FIN_CIFRAS_JSON>>", re.DOTALL)
_RE_META = re.compile(r"<<META_JSON>>(\{.*?\})<<FIN_META_JSON>>", re.DOTALL)
_DINERO = re.compile(r"ingres|pago|precio|monto|venta|soles|pen", re.IGNORECASE)


def _fmt(v: float) -> str:
    return str(int(v)) if float(v).is_integer() else f"{v:.2f}"


class ProveedorFalso:
    async def generar(self, sistema: str, usuario: str, *, timeout_s: float) -> RespuestaIA:
        m = _RE_BLOQUE.search(usuario)
        cifras: dict[str, float] = json.loads(m.group(1)) if m else {}
        mm = _RE_META.search(usuario)
        meta: dict[str, str] = json.loads(mm.group(1)) if mm else {}
        gratis = meta.get("acceso") == "GRATIS"
        # Imita lo que piden las reglas: nombra el alcance y la semana; en pago habla de ingresos; en gratis, nada de dinero.
        encabezado = (f"Semana del {meta['desde']} al {meta['hasta']} de {meta['nombre']}.\n\n"
                      if {"desde", "hasta", "nombre"} <= meta.keys() else "")
        sin_dinero = {k: v for k, v in cifras.items() if not _DINERO.search(k)}
        base = sin_dinero if (gratis or sin_dinero) else cifras
        if base:
            nombre, valor = next(iter(base.items()))
            pasado = f"**Lo que pasó:** {nombre} fue {_fmt(valor)} en el período."
        else:
            pasado = "**Lo que pasó:** hubo movimiento en el período."
        if not gratis and meta:
            ingresos = next(((k, v) for k, v in cifras.items() if re.search("ingres", k, re.IGNORECASE)), None)
            pasado += (f" Los ingresos ({ingresos[0]}) fueron {_fmt(ingresos[1])}." if ingresos
                       else " No hay cifra de ingresos en el período.")
        texto = (
            f"{encabezado}{pasado}\n\n"
            "**Lo que preocupa:** conviene vigilar que el ritmo no baje.\n\n"
            "**Acción sugerida:** revisar con el equipo qué canal trajo más gente y repetirlo."
        )
        return RespuestaIA(texto=texto, proveedor=Proveedor.FALSO, modelo="falso", costo_usd=0.0)
