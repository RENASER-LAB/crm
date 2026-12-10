"""Horarios, citas y reagendado de una agenda del CRM (spec 040, C7, FR-17, FR-18, FR-25).

El CRM es el dueño de la agenda y del horario libre; el bot solo muestra lo que el CRM dice y pide agendar
o reagendar con una `Idempotency-Key` estable (`cita:<id del mensaje>`): reintentar el mismo mensaje
devuelve la misma cita. La identidad viaja como en `/operaciones` (`subject_ref`: el mensaje que la acredita).

Un rechazo de negocio (`409 horario_ocupado`, `409 ya_tiene_cita`, `422 horario_invalido`) no es un error:
es un `Resultado` con su `motivo`, para que el bot muestre la lista actualizada. Un fallo temporal sí es
`ErrorDominio`.
"""

from dataclasses import dataclass, field
from datetime import datetime
from uuid import UUID

from renaser_conversacion.dominio.contratos import SujetoCanal
from renaser_conversacion.dominio.modelos import ErrorDominio

MOTIVOS = ("horario_ocupado", "ya_tiene_cita", "horario_invalido", "agenda_inactiva")


@dataclass(frozen=True)
class Horario:
    inicio_utc: datetime
    inicio_local: datetime


@dataclass(frozen=True)
class Horarios:
    items: list[Horario]
    siguiente: datetime | None = None


@dataclass(frozen=True)
class Cita:
    id: str
    inicio_utc: datetime
    inicio_local: datetime


@dataclass(frozen=True)
class Resultado:
    """`cita` si quedó agendada; si no, el `motivo` y, en `ya_tiene_cita`, la cita que ya tenía."""

    cita: Cita | None = None
    motivo: str | None = None
    existente: Cita | None = field(default=None)


def _fecha(valor) -> datetime:
    try:
        momento = datetime.fromisoformat(str(valor).replace("Z", "+00:00"))
    except ValueError:
        raise ErrorDominio("crm_protocolo_invalido", "Fecha de cita fuera de contrato", 502) from None
    if momento.tzinfo is None:
        raise ErrorDominio("crm_protocolo_invalido", "Fecha de cita sin zona horaria", 502)
    return momento


def _cita(datos) -> Cita:
    if not isinstance(datos, dict) or not datos.get("id"):
        raise ErrorDominio("crm_protocolo_invalido", "Cita fuera de contrato", 502)
    return Cita(str(datos["id"]), _fecha(datos.get("inicio_utc")), _fecha(datos.get("inicio_local")))


class CrmAgenda:
    def __init__(self, crm):
        self.crm = crm

    async def _horarios(self, ruta: str, cuenta_id: UUID, limite: int, despues: datetime | None):
        self.crm.exigir_cuenta(cuenta_id)
        params = {"account_id": str(cuenta_id), "limite": limite}
        if despues is not None:
            params["despues"] = despues.isoformat()
        respuesta = await self.crm._request("GET", ruta, params=params)
        if respuesta.status_code == 404:
            return None
        datos = self.crm._json(respuesta)
        if not isinstance(datos, dict) or not isinstance(datos.get("items"), list):
            raise ErrorDominio("crm_protocolo_invalido", "Horarios fuera de contrato", 502)
        items = [Horario(_fecha(i.get("inicio_utc")), _fecha(i.get("inicio_local"))) for i in datos["items"]]
        siguiente = datos.get("next_cursor")
        return Horarios(items[:limite], _fecha(siguiente) if siguiente else None)

    async def horarios(
        self, cuenta_id: UUID, agenda_id: str, limite: int = 9, despues: datetime | None = None
    ):
        """Los próximos horarios libres de la agenda, o None si el CRM no la ofrece a este número (404)."""
        return await self._horarios(f"/agendas/{agenda_id}/horarios", cuenta_id, limite, despues)

    async def horarios_de_cita(
        self, cuenta_id: UUID, cita_id: str, limite: int = 9, despues: datetime | None = None
    ):
        """Los horarios libres de la agenda de una cita que la persona quiere cambiar (404 si no es suya)."""
        return await self._horarios(f"/citas/{cita_id}/horarios", cuenta_id, limite, despues)

    async def _escribir(self, ruta: str, sujeto: SujetoCanal, inicio_utc: datetime, clave: str) -> Resultado:
        self.crm.exigir_sujeto(sujeto)
        cuerpo = {
            "account_id": str(sujeto.account_id),
            "subject_ref": sujeto.model_dump(mode="json"),
            "inicio_utc": inicio_utc.isoformat(),
        }
        respuesta = await self.crm._request(
            "POST", ruta, json=cuerpo, headers={"Idempotency-Key": clave}, aceptar=(409, 422)
        )
        if respuesta.status_code == 404:
            return Resultado(motivo="agenda_inactiva")
        datos = self.crm._json(respuesta)
        if respuesta.status_code in (409, 422):
            motivo = datos.get("codigo") if isinstance(datos, dict) else None
            if motivo not in MOTIVOS:
                raise ErrorDominio("crm_rechazo", "CRM rechazó la cita", respuesta.status_code)
            existente = _cita(datos["cita"]) if isinstance(datos.get("cita"), dict) else None
            return Resultado(motivo=motivo, existente=existente)
        return Resultado(cita=_cita(datos))

    async def agendar(
        self, sujeto: SujetoCanal, agenda_id: str, inicio_utc: datetime, clave: str
    ) -> Resultado:
        return await self._escribir(f"/agendas/{agenda_id}/citas", sujeto, inicio_utc, clave)

    async def reagendar(
        self, sujeto: SujetoCanal, cita_id: str, inicio_utc: datetime, clave: str
    ) -> Resultado:
        return await self._escribir(f"/citas/{cita_id}/reagendar", sujeto, inicio_utc, clave)
