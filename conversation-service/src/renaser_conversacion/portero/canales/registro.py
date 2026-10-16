"""Registro de canales por red: el motor busca aquí el adaptador de cada cuenta."""

from __future__ import annotations

from collections.abc import Callable, Mapping

import httpx

from renaser_conversacion.portero.ajustes import AjustesPortero
from renaser_conversacion.portero.canales.falsos import FALSOS
from renaser_conversacion.portero.canales.instagram import MetaInstagram
from renaser_conversacion.portero.canales.messenger import MetaMessenger
from renaser_conversacion.portero.canales.puerto import Canal
from renaser_conversacion.portero.canales.tiktok import TiktokNegocio


class RegistroCanales:
    def __init__(self, canales: Mapping[str, Canal]) -> None:
        self._canales = dict(canales)

    def de(self, red: str) -> Canal | None:
        return self._canales.get(red)

    def redes(self) -> list[str]:
        return sorted(self._canales)

    @classmethod
    def reales(cls, aj: AjustesPortero, cliente: httpx.Client | None = None) -> RegistroCanales:
        comunes = {"cliente": cliente, "version": aj.version_api, "timeout_s": aj.timeout_s}
        return cls(
            {
                "instagram": MetaInstagram(secretos=aj.secretos_instagram(), **comunes),
                "messenger": MetaMessenger(secretos=aj.secretos_facebook(), **comunes),
                "tiktok": TiktokNegocio(),
            }
        )

    @classmethod
    def falsos(cls, secretos: tuple[str, ...] = ("secreto-falso",), reloj: Callable | None = None):
        return cls({red: clase(secretos=secretos, reloj=reloj) for red, clase in FALSOS.items()})
