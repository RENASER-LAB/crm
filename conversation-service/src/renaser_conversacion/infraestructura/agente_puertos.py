"""Los puertos reales de las herramientas del agente (spec 041): todo delega en módulos que ya existen.

No hay un segundo pipeline de envío ni de cobro: la inscripción con consentimiento es la de
`HerramientasNegocio` (el «Sí» lo atiende el turno siguiente, como hoy), el cobro y su recordatorio son
`MetodosDePago`, el enlace del grupo lo elige `Grupos`, la cita es `Citas` (040) y el CRM se habla con el
`ClienteCRM` de siempre.
"""

import asyncio

from renaser_conversacion.dominio.agente_contexto import agendas_con_ref
from renaser_conversacion.dominio.agente_herramientas import Hechos
from renaser_conversacion.dominio.citas import ELEGIR
from renaser_conversacion.dominio.grupos import propuesta_de
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora
from renaser_conversacion.dominio.operaciones import _dias_abiertos, _inscribible


def eventos_del_turno(turno: dict) -> list[dict]:
    """Los eventos que este número puede inscribir hoy: `{slug, nombre, id, inscribible}`."""
    momento, salida = ahora(), []
    for p in turno.get("publicaciones") or ():
        datos = _inscribible(p.get("contenido") or {})
        if not datos or not _dias_abiertos(datos["facts"], momento):
            continue
        salida.append(
            {
                "slug": str(datos["facts"].get("slug") or datos["evento_id"]),
                "nombre": datos["nombre"],
                "id": str(p["id"]),
                "inscribible": True,
            }
        )
    return salida


def hechos_del_turno(turno: dict, perfil: dict | None, entrada: dict | None) -> Hechos:
    marca = turno.get("marca") or {}
    return Hechos(
        eventos=eventos_del_turno(turno),
        entrada=entrada,
        perfil=perfil,
        agendas=agendas_con_ref(turno),
        tiene_grupo=bool(turno.get("tiene_grupo") or marca.get("grupo")),
    )


class PuertosReales:
    def __init__(self, negocio, pagos, grupos, citas, crm_agente, registro):
        self.negocio, self.pagos, self.grupos = negocio, pagos, grupos
        self.citas, self.crm, self.registro = citas, crm_agente, registro

    async def oferta_de_entrada(self, turno: dict, evento: dict):
        if self.negocio is None:
            return None
        # Quien ya se inscribió y debe su pago recibe cómo pagar; quien no, la pregunta con botones.
        pendiente = await self.pagos.ya_inscrita_con_pago_pendiente(turno) if self.pagos else None
        if pendiente is not None:
            return pendiente
        try:
            return await asyncio.to_thread(self.negocio._ofrecer_inscripcion, turno, ["evento", evento["id"]])
        except ValueError:
            return None

    async def grupo(self, turno: dict):
        eleccion = await asyncio.to_thread(lambda: self.grupos.selector(turno).elegir())
        return propuesta_de(eleccion)

    async def cita(self, turno: dict, agenda_id: str):
        if self.citas is None:
            return None
        return await self.citas._mostrar(turno, "cita", agenda_id, None, ELEGIR, pedida=True)

    async def calificar(self, turno: dict, parametros: dict, clave: str) -> bool:
        try:
            return await self.crm.calificar(turno, parametros, clave)
        except ErrorDominio:
            return False

    async def etapa(self, turno: dict, evento: str, etapa: str, clave: str):
        return await self.crm.etapa(turno, evento, etapa, clave)

    def vip_ofrecido(self, turno: dict, evento_ref: str) -> bool:
        return self.registro.vip_ofrecido(turno, evento_ref)
