"""Lo que el agente lee y escribe en el CRM (spec 041).

Rutas `/personas/{perfil,calificacion,etapa,entrada}` con el scope `crm:agente:write` de la credencial de
servicio; calificación y etapa llevan `Idempotency-Key`. Reutiliza el `ClienteCRM` de siempre (credencial,
tope de cuentas, reintentos y errores). La identidad viaja como en `/operaciones` (`subject_ref`: el mensaje
que la acredita) y las acciones son SIEMPRE sobre la persona del turno (FR-64)."""

from renaser_conversacion.dominio.citas import _sujeto
from renaser_conversacion.dominio.modelos import ErrorDominio
from renaser_conversacion.dominio.oferta_publicada import monto


class CrmAgente:
    def __init__(self, crm):
        self.crm = crm

    def _base(self, turno: dict) -> dict:
        self.crm.exigir_cuenta(turno["cuenta_id"])
        marca = turno.get("marca") or {}
        base = {
            "account_id": str(turno["cuenta_id"]),
            "subject_ref": _sujeto(turno, turno["entradas"][-1]).model_dump(mode="json"),
        }
        if marca.get("marca_id"):
            base["marca"] = str(marca["marca_id"])
        return base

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

    async def entrada(self, turno: dict, evento_id: str) -> dict | None:
        """`{gratis, monto, cupos, yaOfrecida}` del evento (su id del CRM); el monto llega en soles y aquí
        se dice como el bot lo dice siempre («S/ 30.00»)."""
        try:
            r = await self._post(turno, "/personas/entrada", {"evento": evento_id})
            datos = self.crm._json(r) if r.status_code == 200 else None
        except ErrorDominio:
            return None
        if not isinstance(datos, dict):
            return None
        if datos.get("monto") is not None:
            datos = {**datos, "monto": monto({"precio": datos["monto"], "moneda": "PEN"})}
        return datos

    async def calificar(self, turno: dict, parametros: dict, clave: str) -> bool:
        r = await self._post(turno, "/personas/calificacion", parametros, clave)
        return r.status_code == 200

    async def etapa(self, turno: dict, evento_id: str, etapa: str, clave: str) -> tuple[bool, str | None]:
        """`(ok, motivo)`: 204/200 es ok; 409 trae el motivo (`sin_cita`, `etapa_no_permitida`)."""
        r = await self._post(turno, "/personas/etapa", {"evento": evento_id, "etapa": etapa}, clave)
        if r.status_code in (200, 204):
            return True, None
        try:
            return False, str(self.crm._json(r).get("motivo") or "crm_rechazo")
        except ErrorDominio:
            return False, "crm_rechazo"
