"""El testimonio hacia el CRM (spec 044, G7 y G8): resumen, permiso con su evidencia, revocación y el video.

El CRM es el dueño del banco y de su archivo privado. Cada entrega lleva una `Idempotency-Key` estable
(`testimonio:<pedido>:<tipo>`): repetirla es inocuo. El video sube directo, sin copia local en el bot.
"""

from uuid import UUID

from renaser_conversacion.dominio.modelos import ErrorDominio

RUTA = "/testimonios"
RUTA_ARCHIVO = "/testimonios/{id}/archivo"
MIME_VIDEO = ("video/mp4", "video/3gpp")
MAX_VIDEO_BYTES = 16 * 1024 * 1024


class CrmTestimonios:
    def __init__(self, crm):
        self.crm = crm

    async def registrar(self, cuerpo: dict, clave: str) -> str | None:
        """Una entrega (`RESUMEN`, `PERMISO`, `REVOCACION`); devuelve el id del testimonio en el CRM."""
        self.crm.exigir_cuenta(UUID(cuerpo["account_id"]))
        # El contrato no admite claves nulas (`campana_id`, `nombre_publico`): lo que no hay, no se manda.
        sin_nulos = {campo: valor for campo, valor in cuerpo.items() if valor is not None}
        respuesta = await self.crm._request("POST", RUTA, json=sin_nulos, headers={"Idempotency-Key": clave})
        if respuesta.status_code == 404:
            raise ErrorDominio("crm_adaptador_ausente", "Adaptador CRM todavía no disponible", 503, True)
        datos = self.crm._json(respuesta)
        identificador = datos.get("id") if isinstance(datos, dict) else None
        try:
            return str(UUID(str(identificador))) if identificador else None
        except ValueError:
            raise ErrorDominio("crm_protocolo_invalido", "Testimonio fuera de contrato", 502) from None

    async def subir_video(
        self, testimonio_id: str, datos: bytes, mime: str, clave: str, cuenta_id: UUID
    ) -> None:
        """El video (≤ 16 MB, mp4 o 3gpp) al archivo privado del CRM; nada queda en el bot."""
        if mime not in MIME_VIDEO or len(datos) > MAX_VIDEO_BYTES:
            raise ErrorDominio("video_invalido", "Video fuera de los límites", 422)
        self.crm.exigir_cuenta(cuenta_id)
        respuesta = await self.crm._request(
            "PUT",
            RUTA_ARCHIVO.format(id=testimonio_id),
            content=datos,
            headers={"Idempotency-Key": clave, "Content-Type": mime},
            espera_s=30.0,
        )
        if respuesta.status_code == 404:
            raise ErrorDominio("crm_adaptador_ausente", "Adaptador CRM todavía no disponible", 503, True)
