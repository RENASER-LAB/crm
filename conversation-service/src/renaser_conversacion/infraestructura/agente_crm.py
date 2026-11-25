"""Lo que el agente lee y escribe en el CRM (spec 041, plan §5.1). Reutiliza el `ClienteCRM` de siempre:
credencial de servicio, tope de cuentas, reintentos y errores. La identidad viaja como en `/operaciones`
(`subject_ref`: el mensaje que la acredita) y las acciones son SIEMPRE sobre la persona del turno (FR-64)."""

from renaser_conversacion.dominio.citas import _sujeto
from renaser_conversacion.dominio.modelos import ErrorDominio


class CrmAgente:
    def __init__(self, crm):
        self.crm = crm

    def _base(self, turno: dict) -> dict:
        self.crm.exigir_cuenta(turno["cuenta_id"])
        marca = turno.get("marca") or {}
        return {
            "subject_ref": _sujeto(turno, turno["entradas"][-1]).model_dump(mode="json"),
            "marca": str(marca.get("marca_id") or marca.get("id") or ""),
        }

    async def _post(self, turno: dict, ruta: str, cuerpo: dict, clave: str | None = None):
        cabeceras = {"Idempotency-Key": clave} if clave else {}
        return await self.crm._request(
            "POST", ruta, json=self._base(turno) | cuerpo, headers=cabeceras, aceptar=(404, 409, 422)
        )

    async def perfil(self, turno: dict) -> dict | None:
        """`{nombre, negocio, temperatura, dolor, notas, asistio, tieneCita, pagoValidado, inscrita?}`; None
        si el CRM no responde: lo que depende del perfil se rechaza (se falla cerrado)."""
        try:
            r = await self._post(turno, "/personas/perfil", {})
            datos = self.crm._json(r) if r.status_code == 200 else None
        except ErrorDominio:
            return None
        return datos if isinstance(datos, dict) else None

    async def entrada(self, turno: dict, evento: str) -> dict | None:
        """`{gratis, monto, cupos, yaOfrecida}` del evento (por su slug)."""
        try:
            r = await self._post(turno, "/personas/entrada", {"evento": evento})
            datos = self.crm._json(r) if r.status_code == 200 else None
        except ErrorDominio:
            return None
        return datos if isinstance(datos, dict) else None

    async def calificar(self, turno: dict, parametros: dict, clave: str) -> bool:
        r = await self._post(turno, "/personas/calificacion", parametros, clave)
        return r.status_code == 200

    async def etapa(self, turno: dict, evento: str, etapa: str, clave: str) -> tuple[bool, str | None]:
        """`(ok, motivo)`: 204/200 es ok; 409 trae el motivo (`sin_cita`, `etapa_no_permitida`)."""
        r = await self._post(turno, "/personas/etapa", {"evento": evento, "etapa": etapa}, clave)
        if r.status_code in (200, 204):
            return True, None
        try:
            return False, str(self.crm._json(r).get("motivo") or "crm_rechazo")
        except ErrorDominio:
            return False, "crm_rechazo"
