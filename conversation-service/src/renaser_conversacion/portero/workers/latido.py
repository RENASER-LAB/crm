"""Latido de los trabajadores del portero, visible en el panel de salud (nunca silencioso)."""

from __future__ import annotations

from collections.abc import Callable
from datetime import UTC, datetime


class Latidos:
    def __init__(self, reloj: Callable[[], datetime] | None = None) -> None:
        self._reloj = reloj or (lambda: datetime.now(UTC))
        self._ultimo: dict[str, datetime] = {}
        self._error: dict[str, str] = {}

    def late(self, nombre: str) -> None:
        self._ultimo[nombre] = self._reloj()
        self._error.pop(nombre, None)

    def fallo(self, nombre: str, motivo: str) -> None:
        self._error[nombre] = motivo[:200]

    def instantanea(self, vencido_s: int = 120) -> dict[str, dict]:
        ahora = self._reloj()
        salida = {}
        for nombre, cuando in self._ultimo.items():
            edad = (ahora - cuando).total_seconds()
            salida[nombre] = {
                "ultimo": cuando.isoformat(),
                "edad_s": round(edad),
                "ok": edad <= vencido_s and nombre not in self._error,
                "error": self._error.get(nombre),
            }
        for nombre, motivo in self._error.items():
            salida.setdefault(nombre, {"ultimo": None, "edad_s": None, "ok": False, "error": motivo})
        return salida
