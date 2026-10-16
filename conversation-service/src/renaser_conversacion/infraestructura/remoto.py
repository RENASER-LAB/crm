"""Canal remoto: el bot delega al portero los envíos de redes sociales (spec 014).

Un solo emisor por conversación: el bot decide (política, ventana, baja, atención) y escribe el
`envio`; el portero solo ejecuta con el cupo de la cuenta. El portero acepta (`202`) y el resultado
vuelve por `POST /v1/acuses`. Mientras no llegue, el envío sigue DESPACHANDO y, si vence el plazo,
pasa a INCIERTO: jamás se reenvía a ciegas.
WhatsApp no pasa por aquí.
"""

import os
from typing import Protocol

import httpx

from renaser_conversacion.infraestructura.meta import RechazoCanal

PLAZO_ACUSE_S = 900
# Un 4xx del portero dice «no lo voy a enviar» (cuenta pausada, cupo definitivo, petición mal formada).
# 408/425/429 son «inténtalo después»: se tratan como resultado incierto, no como rechazo.
REINTENTABLES = {408, 425, 429}


class CanalRemoto(Protocol):
    plazo_acuse_s: int

    def enviar(self, envio: dict) -> None:
        """Encola el envío en el portero. Éxito = el portero lo aceptó (aún no es entrega).

        `RechazoCanal` = el portero lo rechazó de forma definitiva; cualquier otra excepción = incierto.
        """
        ...


def red_de(interlocutor: str) -> tuple[str, str]:
    """`instagram:9001` -> (`instagram`, `9001`). Las personas de red se guardan con su red por delante."""
    red, _, persona = interlocutor.partition(":")
    return red, persona


def cuerpo_envio(envio: dict) -> dict:
    """Lo que el portero necesita; nunca guarda ni recibe nada de la política del bot."""
    red, persona = red_de(envio["interlocutor"])
    contexto = envio.get("contexto") or {}
    cuerpo = {
        "envio_id": str(envio["id"]),
        "red": red,
        "cuenta_externa": envio["cuenta_externa"],
        "persona": persona,
        "contenido": envio["contenido"],
        "prioridad": 100,
    }
    if contexto.get("comentario_id"):
        cuerpo["comentario_id"] = contexto["comentario_id"]
    if contexto.get("ventana"):
        cuerpo["ventana"] = contexto["ventana"]
    return cuerpo


class RemotoHTTP:
    def __init__(self, base_url: str, token: str, timeout_s: float = 5.0, plazo_acuse_s: int = PLAZO_ACUSE_S):
        self.plazo_acuse_s = plazo_acuse_s
        self._http = httpx.Client(
            base_url=base_url.rstrip("/"),
            headers={"Authorization": f"Bearer {token}"},
            timeout=timeout_s,
            follow_redirects=False,
        )

    def enviar(self, envio: dict) -> None:
        r = self._http.post(
            "/interno/v1/envios",
            json=cuerpo_envio(envio),
            headers={"Idempotency-Key": f"envio:{envio['id']}"},
        )
        if r.status_code in (200, 201, 202):
            return None
        if 400 <= r.status_code < 500 and r.status_code not in REINTENTABLES:
            motivo = "portero_rechazo"
            try:
                motivo = str(r.json().get("code") or motivo)[:64]
            except Exception:  # cuerpo que no es JSON: el código HTTP ya dijo lo esencial
                pass
            raise RechazoCanal(motivo)
        raise RuntimeError(f"El portero respondió {r.status_code}")

    def cerrar(self) -> None:
        self._http.close()


class PorteroFalso:
    """Portero de ensayo: guarda lo que recibiría. Nunca abre una conexión."""

    def __init__(self, rechazar: str | None = None, fallar: bool = False, plazo_acuse_s: int = PLAZO_ACUSE_S):
        self.rechazar, self.fallar, self.plazo_acuse_s = rechazar, fallar, plazo_acuse_s
        self.recibidos: list[dict] = []

    def enviar(self, envio: dict) -> None:
        if self.fallar:
            raise TimeoutError("El portero no respondió")
        if self.rechazar:
            raise RechazoCanal(self.rechazar)
        self.recibidos.append(cuerpo_envio(envio))
        return None


def remoto_configurado(env: dict[str, str] | None = None) -> CanalRemoto | None:
    """Sin `PORTERO_URL` no hay redes: el bot sigue siendo solo WhatsApp, como hoy."""
    env = os.environ if env is None else env
    url = env.get("PORTERO_URL", "").strip()
    if not url:
        return None
    token = env.get("PORTERO_SERVICIO_TOKEN", "").strip()
    if not token:
        raise RuntimeError("PORTERO_URL exige PORTERO_SERVICIO_TOKEN")
    if not url.startswith(("http://", "https://")):
        raise RuntimeError("PORTERO_URL debe empezar por http:// o https://")
    plazo = int(env.get("PORTERO_PLAZO_ACUSE_S", PLAZO_ACUSE_S))
    return RemotoHTTP(url, token, plazo_acuse_s=max(60, min(plazo, 86400)))
