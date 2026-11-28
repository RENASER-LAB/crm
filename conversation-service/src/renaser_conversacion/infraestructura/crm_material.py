"""Enlace firmado de una pieza de la biblioteca de la marca (spec 040, C6, FR-08).

El bot no guarda archivos: el CRM firma un enlace que vence a los 15 minutos y el bot lo pide justo antes de
enviar. `404` es «esa pieza ya no se puede enviar» (inactiva, de otra marca o inexistente); un fallo temporal
del CRM se deja pasar como `ErrorDominio` reintentable.
"""

from dataclasses import dataclass
from uuid import UUID

from renaser_conversacion.dominio.modelos import ErrorDominio

RUTA = "/material/{id}/enlace"


@dataclass(frozen=True)
class EnlaceDeMaterial:
    enlace: str
    nombre: str | None = None
    mime: str | None = None


class CrmMaterial:
    def __init__(self, crm):
        self.crm = crm

    async def enlace(self, cuenta_id: UUID, material_id: str) -> EnlaceDeMaterial | None:
        """El enlace de la pieza para ese número, o None si el CRM no la entrega (404)."""
        self.crm.exigir_cuenta(cuenta_id)
        respuesta = await self.crm._request(
            "GET", RUTA.format(id=material_id), params={"account_id": str(cuenta_id)}
        )
        if respuesta.status_code == 404:
            return None
        datos = self.crm._json(respuesta)
        enlace = datos.get("enlace") if isinstance(datos, dict) else None
        if not isinstance(enlace, str) or not enlace.startswith("https://") or len(enlace) > 2048:
            raise ErrorDominio("crm_protocolo_invalido", "Enlace de material fuera de contrato", 502)
        return EnlaceDeMaterial(enlace=enlace, nombre=datos.get("nombre"), mime=datos.get("mime"))
