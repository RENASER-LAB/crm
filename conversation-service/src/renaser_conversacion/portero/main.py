"""Entrypoint del portero: `python -m renaser_conversacion.portero` (misma imagen que el bot, otro CMD)."""

from __future__ import annotations

import logging

import uvicorn

from renaser_conversacion.portero.ajustes import AjustesPortero
from renaser_conversacion.portero.app import crear_app_portero
from renaser_conversacion.settings import Settings


def ejecutar() -> None:
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s %(message)s")
    settings, ajustes = Settings(), AjustesPortero()
    if not settings.database_url.get_secret_value():
        raise RuntimeError("Configure CONVERSATION_DATABASE_URL; el portero no guarda nada en RAM")
    if not ajustes.servicio_token.get_secret_value():
        logging.getLogger("renaser.portero").warning(
            "PORTERO_SERVICIO_TOKEN vacío: la API interna rechazará todo (falla cerrado)"
        )
    app = crear_app_portero(settings, ajustes)
    uvicorn.run(app, host="0.0.0.0", port=ajustes.puerto, log_level="info")  # noqa: S104 (red de Docker)


if __name__ == "__main__":
    ejecutar()
