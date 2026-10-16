"""Cliente del portero hacia el bot: el acuse de cada envío (contracts/canales.md, «Salida»).

`POST {bot}/v1/acuses {envio_id, estado, id_externo?, motivo?}` con estado ENTREGADO, RECHAZADO o INCIERTO,
con credencial de servicio. Es idempotente por `envio_id`; si falla, el portero lo reintenta.
"""

from __future__ import annotations

import logging
from typing import Protocol

import httpx

log = logging.getLogger(__name__)


class ClienteBot(Protocol):
    def acusar(self, envio_id: str, estado: str, id_externo: str | None, motivo: str | None) -> bool: ...

    def entregar(self, evento: dict, clave: str) -> int | None:
        """`POST /v1/redes/eventos`, idempotente por `evento_id`. Código HTTP, o None si no respondió."""
        ...

    def historial(self, cuerpo: dict) -> tuple[int | None, dict | None]:
        """`POST /v1/redes/historial`: historia importada (solo para verla). Idempotente por id de mensaje."""
        ...


class ClienteBotHttp:
    def __init__(self, url: str, token: str, cliente: httpx.Client | None = None, timeout_s: float = 5.0):
        self.url = url.rstrip("/")
        self.token = token
        self._cliente = cliente or httpx.Client(timeout=timeout_s)

    def acusar(self, envio_id: str, estado: str, id_externo: str | None, motivo: str | None) -> bool:
        if not self.url or not self.token:
            return False
        cuerpo = {"envio_id": envio_id, "estado": estado, "id_externo": id_externo, "motivo": motivo}
        try:
            r = self._cliente.post(
                f"{self.url}/v1/acuses",
                json={k: v for k, v in cuerpo.items() if v is not None},
                headers={"Authorization": f"Bearer {self.token}", "Idempotency-Key": f"acuse-{envio_id}"},
            )
        except httpx.HTTPError as exc:
            log.warning("acuse sin respuesta: %s", type(exc).__name__)
            return False
        return 200 <= r.status_code < 300

    def entregar(self, evento: dict, clave: str) -> int | None:
        if not self.url or not self.token:
            return None
        try:
            r = self._cliente.post(
                f"{self.url}/v1/redes/eventos",
                json=evento,
                headers={"Authorization": f"Bearer {self.token}", "Idempotency-Key": clave},
            )
        except httpx.HTTPError as exc:
            log.warning("evento sin respuesta del bot: %s", type(exc).__name__)
            return None
        return r.status_code

    def historial(self, cuerpo: dict) -> tuple[int | None, dict | None]:
        if not self.url or not self.token:
            return None, None
        try:
            r = self._cliente.post(
                f"{self.url}/v1/redes/historial",
                json=cuerpo,
                headers={"Authorization": f"Bearer {self.token}"},
            )
        except httpx.HTTPError as exc:
            log.warning("historial sin respuesta del bot: %s", type(exc).__name__)
            return None, None
        try:
            datos = r.json()
        except ValueError:
            datos = None
        return r.status_code, datos if isinstance(datos, dict) else None


class BotFalso:
    """Registra los acuses; `disponible=False` simula al bot caído."""

    def __init__(self, disponible: bool = True) -> None:
        self.disponible = disponible
        self.acuses: list[tuple[str, str, str | None, str | None]] = []
        self.eventos: list[dict] = []
        self.respuestas: list[int | None] = []  # códigos programados para `entregar` (por defecto 200)
        self.historiales: list[dict] = []  # lo que el importador entregó como historia

    def acusar(self, envio_id: str, estado: str, id_externo: str | None, motivo: str | None) -> bool:
        if not self.disponible:
            return False
        self.acuses.append((envio_id, estado, id_externo, motivo))
        return True

    def entregar(self, evento: dict, clave: str) -> int | None:
        if not self.disponible:
            return None
        codigo = self.respuestas.pop(0) if self.respuestas else 200
        if codigo is not None and 200 <= codigo < 300:
            if any(e["evento_id"] == evento["evento_id"] for e in self.eventos):
                return codigo  # idempotente por evento_id
            self.eventos.append(evento)
        return codigo

    def historial(self, cuerpo: dict) -> tuple[int | None, dict | None]:
        if not self.disponible:
            return None, None
        self.historiales.append(cuerpo)
        n = sum(len(c["mensajes"]) for c in cuerpo["conversaciones"])
        return 200, {
            "conversaciones": len(cuerpo["conversaciones"]),
            "mensajes_nuevos": n,
            "mensajes_repetidos": 0,
            "omitidas_con_trafico": 0,
            "descartados": 0,
        }
