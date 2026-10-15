"""`TiktokNegocio`: esqueleto con todas las capacidades en `false` (research R9).

La API pública de TikTok no permite automatizar comentarios ni mensajes. Con acceso aprobado a la Business
Messaging API, una cuenta podrá declarar solo `dm_entrante` (respuesta dentro de 48 h); activar una capacidad
es cambiar una bandera de la cuenta, no código del motor. Nada de scraping ni de automatizar la app. Hasta
entonces TikTok = puente por enlace/QR hacia WhatsApp.
"""

from __future__ import annotations

from collections.abc import Mapping
from typing import Any

from renaser_conversacion.portero.canales.puerto import (
    Capacidades,
    Contenido,
    ContextoEnvio,
    Credencial,
    CuentaRed,
    Destino,
    EventoEntrante,
    Resultado,
    Salud,
)

MOTIVO = "TikTok no tiene automatización habilitada: usa el enlace o QR hacia WhatsApp"


class TiktokNegocio:
    red = "tiktok"

    def verificar(self, cabeceras: Mapping[str, str], cuerpo: bytes) -> bool:
        return False  # falla cerrado: la verificación se define con el acceso aprobado

    def normalizar(self, carga: Mapping[str, Any]) -> list[EventoEntrante]:
        return []

    def enviar(
        self, cuenta: CuentaRed, destino: Destino, contenido: Contenido, contexto: ContextoEnvio
    ) -> Resultado:
        return Resultado.rechazado(MOTIVO)

    def responder_comentario(self, cuenta: CuentaRed, comentario_id: str, texto: str) -> Resultado:
        return Resultado.rechazado(MOTIVO)

    def capacidades(self, cuenta: CuentaRed) -> Capacidades:
        return Capacidades()

    def salud(self, cuenta: CuentaRed) -> Salud:
        return Salud(ok=False, detalle=MOTIVO)

    def renovar(self, cuenta: CuentaRed) -> Credencial | None:
        return None
