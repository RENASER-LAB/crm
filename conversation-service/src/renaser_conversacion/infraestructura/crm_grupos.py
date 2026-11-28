"""Lo vencido del calendario de grupos y su estado, hablando con el CRM (spec 044, G2, FR-12).

El CRM es el dueño del calendario: dice qué publicaciones vencieron (con su administradora, la redacción ya
elegida, el enlace firmado del archivo y los minutos de la marca) y el bot le informa el estado, una sola vez
por `(publicación, estado)`. El teléfono de la administradora viaja solo aquí. Aquí se valida lo que llega;
una publicación mal formada se descarta sola y no frena a las demás.
"""

import logging
import re
from dataclasses import dataclass
from datetime import datetime
from uuid import UUID

from renaser_conversacion.dominio.modelos import ErrorDominio
from renaser_conversacion.dominio.publicador_asistido import ReglaDePublicacion

RUTA_VENCIDAS = "/grupos/publicaciones/vencidas"
RUTA_ESTADO = "/grupos/publicaciones/{id}/estados"
ESTADOS = ("ENTREGADA", "PUBLICADA", "RECORDADA", "AVISADA_JEFE", "FALLIDA")
TIPOS = ("TEXTO", "IMAGEN", "AUDIO")
_TELEFONO = re.compile(r"^\d{8,15}$")
logger = logging.getLogger("renaser.grupos")


@dataclass(frozen=True)
class Persona:
    nombre: str
    telefono: str


@dataclass(frozen=True)
class PublicacionVencida:
    id: str
    grupo: str
    programada_para: datetime
    estado: str  # PROGRAMADA o ENTREGADA
    tipo: str
    texto: str
    enlace_archivo: str | None
    administradora: Persona | None
    segundo_administrador: Persona | None
    minutos_recordatorio: int
    minutos_jefe: int
    cuenta_id: str | None = None  # el número desde el que se escribe; sin él, el principal


def _persona(crudo) -> Persona | None:
    if not isinstance(crudo, dict):
        return None
    telefono = re.sub(r"[\s+().-]", "", str(crudo.get("telefono") or ""))
    nombre = " ".join(str(crudo.get("nombre") or "").split())
    return Persona(nombre, telefono) if nombre and _TELEFONO.match(telefono) else None


def _publicacion(crudo) -> PublicacionVencida:
    minutos = crudo.get("minutos") or {}
    enlace = crudo.get("enlace_archivo")
    cuando = datetime.fromisoformat(str(crudo["programada_para"]).replace("Z", "+00:00"))
    if (
        cuando.tzinfo is None
        or crudo["tipo"] not in TIPOS
        or crudo["estado"] not in ("PROGRAMADA", "ENTREGADA")
    ):
        raise ValueError("publicación fuera de contrato")
    if enlace is not None and not str(enlace).startswith("https://"):
        raise ValueError("el enlace del archivo debe ser https")
    ReglaDePublicacion(
        True, int(minutos.get("recordatorio", 30)), int(minutos.get("jefe", 60))
    )  # valida rango
    return PublicacionVencida(
        id=str(UUID(str(crudo["id"]))),
        grupo=" ".join(str(crudo["grupo"]).split())[:120],
        programada_para=cuando,
        estado=crudo["estado"],
        tipo=crudo["tipo"],
        texto=str(crudo.get("texto") or "")[:1024],
        enlace_archivo=enlace,
        administradora=_persona(crudo.get("administradora")),
        segundo_administrador=_persona(crudo.get("segundo_administrador")),
        minutos_recordatorio=int(minutos.get("recordatorio", 30)),
        minutos_jefe=int(minutos.get("jefe", 60)),
        cuenta_id=str(UUID(str(crudo["cuenta_id"]))) if crudo.get("cuenta_id") else None,
    )


class CrmGrupos:
    def __init__(self, crm):
        self.crm = crm

    async def vencidas(self, hasta: datetime) -> list[PublicacionVencida]:
        respuesta = await self.crm._request("GET", RUTA_VENCIDAS, params={"hasta": hasta.isoformat()})
        if respuesta.status_code == 404:
            raise ErrorDominio("crm_adaptador_ausente", "Adaptador CRM todavía no disponible", 503, True)
        datos = self.crm._json(respuesta)
        if not isinstance(datos, dict) or not isinstance(datos.get("items"), list):
            raise ErrorDominio("crm_protocolo_invalido", "Publicaciones vencidas fuera de contrato", 502)
        validas = []
        for crudo in datos["items"]:
            try:
                validas.append(_publicacion(crudo))
            except (KeyError, TypeError, ValueError):
                logger.warning("publicación vencida fuera de contrato: se descarta")
        return validas

    async def informar_estado(self, publicacion_id, estado: str, ocurrio_en: datetime, clave: str) -> None:
        """Repetir con la misma clave es inocuo; un rechazo definitivo es un `ErrorDominio` sin reintento."""
        respuesta = await self.crm._request(
            "POST",
            RUTA_ESTADO.format(id=publicacion_id),
            json={"estado": estado, "ocurrio_en": ocurrio_en.isoformat()},
            headers={"Idempotency-Key": clave},
        )
        if respuesta.status_code == 404:
            raise ErrorDominio("crm_adaptador_ausente", "Adaptador CRM todavía no disponible", 503, True)
