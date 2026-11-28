"""El aviso al CRM de que una persona respondió (spec 044, G5, FR-21).

La lección siguiente sale cuando la persona responde la pregunta de la anterior (A-03); una lección de
audio con la ventana cerrada espera a que la persona escriba. El CRM decide si tiene algo pendiente: `204`
es «nada que entregar». Repetir con la misma clave es inocuo.
"""

from uuid import UUID

from renaser_conversacion.dominio.modelos import ErrorDominio

RUTA = "/lecciones/pendientes/entregar"


class CrmLecciones:
    def __init__(self, crm):
        self.crm = crm

    async def avisar_respuesta(self, cuenta_id: UUID, telefono: str, mensaje_id: str, clave: str) -> None:
        self.crm.exigir_cuenta(cuenta_id)
        respuesta = await self.crm._request(
            "POST",
            RUTA,
            json={"account_id": str(cuenta_id), "telefono": telefono, "mensaje_id": str(mensaje_id)},
            headers={"Idempotency-Key": clave},
            aceptar=(204,),
        )
        if respuesta.status_code == 404:
            raise ErrorDominio("crm_adaptador_ausente", "Adaptador CRM todavía no disponible", 503, True)
