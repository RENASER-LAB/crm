"""Lo que los dos grafos del coach necesitan: con qué piensan y cuánto esperan."""
from __future__ import annotations

from dataclasses import dataclass

from event_agent.proveedores.base import ProveedorIA


@dataclass(frozen=True)
class CoachDeps:
    proveedor: ProveedorIA
    timeout_s: float
