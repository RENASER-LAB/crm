"""Adaptador de Meta (Graph API) compartido por Instagram y Messenger.

Un solo cliente `httpx` inyectable (en pruebas, `httpx.MockTransport`; nunca Meta real). La clave va siempre
en la cabecera `Authorization: Bearer`, nunca en la URL ni en logs. Los resultados siguen la tabla de errores
de `errores.py`: solo un rechazo explícito prueba que no se entregó; el resto es `INCIERTO` y no se reintenta.
"""

from __future__ import annotations

import logging
import os
from collections.abc import Callable, Iterable, Mapping
from datetime import UTC, datetime
from typing import Any

import httpx

from renaser_conversacion.portero.canales.errores import clasificar_respuesta
from renaser_conversacion.portero.canales.firma import firma_valida
from renaser_conversacion.portero.canales.puerto import (
    Boton,
    Capacidades,
    Contenido,
    ContextoEnvio,
    CuentaRed,
    Destino,
    EfectoCuenta,
    EstadoResultado,
    EventoEntrante,
    Resultado,
    Salud,
)

log = logging.getLogger(__name__)

VERSION_API_DEFECTO = "v21.0"
MAX_BOTONES = 3
MAX_TITULO_BOTON = 20
MAX_TEXTO_CON_BOTONES = 640
MAX_TEXTO_DM = 1000
DETALLE_RECONEXION = "REQUIERE_RECONEXION"


def _fecha(valor: Any) -> datetime | None:
    """Fecha ISO de Graph (`2026-10-15T10:00:00+0000`) como UTC; None si no se entiende."""
    if not isinstance(valor, str):
        return None
    try:
        f = datetime.fromisoformat(valor.replace("+0000", "+00:00").replace("Z", "+00:00"))
    except ValueError:
        return None
    return f if f.tzinfo else f.replace(tzinfo=UTC)


def secretos_de_entorno(*nombres: str, entorno: Mapping[str, str] | None = None) -> tuple[str, ...]:
    entorno = os.environ if entorno is None else entorno
    return tuple(v for n in nombres if (v := entorno.get(n, "")))


class MetaGraph:
    """Lógica común. Las subclases fijan red, URL base, rutas y capacidades."""

    red = ""
    url_base = ""
    capacidades_defecto = Capacidades()

    def __init__(
        self,
        *,
        secretos: Iterable[str] = (),
        cliente: httpx.Client | None = None,
        version: str | None = None,
        timeout_s: float = 10.0,
        reloj: Callable[[], datetime] | None = None,
    ) -> None:
        self.secretos = tuple(secretos)
        self.version = version or os.environ.get("META_API_VERSION", VERSION_API_DEFECTO)
        self._cliente = cliente or httpx.Client(timeout=timeout_s)
        self._reloj = reloj or (lambda: datetime.now(UTC))

    # --- firma y entrada ---
    def verificar(self, cabeceras: Mapping[str, str], cuerpo: bytes) -> bool:
        return firma_valida(cabeceras, cuerpo, self.secretos)

    # --- HTTP ---
    def _url(self, ruta: str) -> str:
        return f"{self.url_base}/{self.version}/{ruta.lstrip('/')}"

    def _llamar(
        self,
        metodo: str,
        cuenta: CuentaRed,
        ruta: str,
        *,
        json: Mapping[str, Any] | None = None,
        params: Mapping[str, str] | None = None,
    ) -> tuple[int | None, Mapping[str, Any] | None]:
        """Devuelve (http, cuerpo). `(None, None)` ante red, tiempo o cuerpo ilegible."""
        try:
            r = self._cliente.request(
                metodo,
                self._url(ruta),
                json=json,
                params=params,
                headers={"Authorization": f"Bearer {cuenta.credencial}"},
            )
        except httpx.HTTPError as exc:
            # solo el tipo: el mensaje puede traer la URL
            log.warning("meta %s sin respuesta: %s", self.red, type(exc).__name__)
            return None, None
        try:
            cuerpo = r.json()
        except ValueError:
            return r.status_code, None
        return r.status_code, cuerpo if isinstance(cuerpo, Mapping) else None

    # --- envío ---
    def _cuerpo_mensaje(
        self, destino: Destino, contenido: Contenido, texto_con_enlaces: bool
    ) -> dict[str, Any]:
        raise NotImplementedError

    def _ruta_mensajes(self, cuenta: CuentaRed) -> str:
        return f"{cuenta.id_externo}/messages"

    def _ruta_respuesta_publica(self, comentario_id: str) -> str:
        raise NotImplementedError

    def enviar(
        self, cuenta: CuentaRed, destino: Destino, contenido: Contenido, contexto: ContextoEnvio
    ) -> Resultado:
        if not destino.persona_id and not destino.comentario_id:
            return Resultado.rechazado("Envío sin destinatario")
        if destino.comentario_id and destino.persona_id:
            destino = Destino(
                comentario_id=destino.comentario_id
            )  # una respuesta privada se dirige al comentario
        con_botones = bool(contenido.botones)
        r = self._enviar_una_vez(cuenta, destino, contenido, texto_con_enlaces=False)
        if r.estado == EstadoResultado.RECHAZADO_DEFINITIVO and r.como_texto and con_botones:
            # botón rechazado: una sola vez, como texto con enlace; si falla, conserva su propio resultado
            r = self._enviar_una_vez(cuenta, destino, contenido, texto_con_enlaces=True)
        return r

    def _enviar_una_vez(
        self, cuenta: CuentaRed, destino: Destino, contenido: Contenido, *, texto_con_enlaces: bool
    ) -> Resultado:
        cuerpo = self._cuerpo_mensaje(destino, contenido, texto_con_enlaces)
        http, datos = self._llamar("POST", cuenta, self._ruta_mensajes(cuenta), json=cuerpo)
        con_boton = bool(contenido.botones) and not texto_con_enlaces
        return clasificar_respuesta(http, datos, con_boton=con_boton)

    def responder_comentario(self, cuenta: CuentaRed, comentario_id: str, texto: str) -> Resultado:
        if not texto.strip():
            return Resultado.rechazado("Respuesta pública vacía")
        http, datos = self._llamar(
            "POST", cuenta, self._ruta_respuesta_publica(comentario_id), json={"message": texto}
        )
        return clasificar_respuesta(http, datos)

    # --- capacidades, salud, renovación ---
    def capacidades(self, cuenta: CuentaRed) -> Capacidades:
        return self.capacidades_defecto

    def _sonda(self, cuenta: CuentaRed) -> tuple[str, Mapping[str, str]]:
        raise NotImplementedError

    def salud(self, cuenta: CuentaRed) -> Salud:
        ruta, params = self._sonda(cuenta)
        http, datos = self._llamar("GET", cuenta, ruta, params=params)
        r = clasificar_respuesta(http, datos)
        if http is not None and 200 <= http < 300 and datos and "error" not in datos:
            return Salud(ok=True, webhook_suscrito=self._webhook_suscrito(cuenta))
        if r.efecto == EfectoCuenta.REQUIERE_RECONEXION:
            return Salud(
                ok=False,
                ultimo_error="Token vencido o revocado: reconectar la cuenta",
                detalle=DETALLE_RECONEXION,
            )
        return Salud(ok=False, ultimo_error=r.motivo)

    def _webhook_suscrito(self, cuenta: CuentaRed) -> bool | None:
        http, datos = self._llamar("GET", cuenta, f"{cuenta.id_externo}/subscribed_apps")
        if http is None or not datos or "error" in datos:
            return None  # no se pudo saber
        return bool(datos.get("data"))

    def renovar(self, cuenta: CuentaRed):
        return None

    # --- sondeo de reserva (webhooks perdidos) ---
    def publicaciones_recientes(self, cuenta: CuentaRed, n: int = 5) -> list[str]:
        raise NotImplementedError

    def sondear_comentarios(
        self, cuenta: CuentaRed, publicaciones: list[str], desde: datetime, tope: int = 30
    ) -> list[EventoEntrante]:
        """Comentarios nuevos de esas publicaciones desde `desde`, como eventos normalizados (máx. `tope`)."""
        eventos: list[EventoEntrante] = []
        for pub in publicaciones:
            if len(eventos) >= tope:
                break
            ruta, params = self._ruta_comentarios(pub)
            http, datos = self._llamar("GET", cuenta, ruta, params=params)
            if http is None or not datos or "error" in datos:
                continue
            for crudo in datos.get("data") or ():
                ev = self._comentario_de_sondeo(cuenta, pub, crudo, desde)
                if ev:
                    eventos.append(ev)
                    if len(eventos) >= tope:
                        break
        return eventos

    def _ruta_comentarios(self, publicacion: str):
        raise NotImplementedError

    def _comentario_de_sondeo(self, cuenta, publicacion, crudo, desde) -> EventoEntrante | None:
        raise NotImplementedError


def _botones_web(botones: Iterable[Boton], titulo_max: int = MAX_TITULO_BOTON) -> list[dict[str, str]]:
    salida: list[dict[str, str]] = []
    for b in list(botones)[:MAX_BOTONES]:
        titulo = b.titulo[:titulo_max]
        if b.url:
            salida.append({"type": "web_url", "url": b.url, "title": titulo})
        elif b.payload:
            salida.append({"type": "postback", "title": titulo, "payload": b.payload})
    return salida


def texto_con_enlaces(contenido: Contenido) -> str:
    """El mensaje de respaldo cuando Meta rechaza los botones: el texto y cada enlace en su línea."""
    lineas = [contenido.texto]
    lineas += [f"{b.titulo}: {b.url}" for b in contenido.botones if b.url]
    return "\n".join(lineas)[:MAX_TEXTO_DM]
