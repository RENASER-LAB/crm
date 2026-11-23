"""Plantillas autorizadas al día con Meta (incidente del 23 nov 2026).

El despachador solo envía una plantilla que está en `plantilla_autorizada`, APROBADA y vigente. En
producción nadie llenaba esa tabla: desde el 20 oct todos los recordatorios del CRM (confirmación,
entrada, ubicación…) salían RECHAZADOS con `plantilla_no_aprobada`, aunque en Meta estaban aprobadas.

Cada `INTERVALO_S` se leen las plantillas de la WABA de cada número de Meta y se copian:
- el estado de Meta se traduce al nuestro (APPROVED → APROBADA, PENDING → EN_REVISION, …);
- las variables son las `{{n}}` del cuerpo;
- la vigencia se renueva por `VIGENCIA` en cada lectura: si Meta deja de responder, la plantilla
  caduca sola en vez de quedar aprobada para siempre;
- una plantilla nueva entra con finalidad TRAMITE (la de los recordatorios del CRM, origen AGENDA);
  a una que ya existe no se le cambia la finalidad que tenga.
Los números por YCloud no pasan por aquí.
"""

import logging
import re
import time
from datetime import timedelta

from renaser_conversacion.dominio.modelos import nuevo_id
from renaser_conversacion.infraestructura.cifrado import ErrorCifrado, token_de_cuenta
from renaser_conversacion.infraestructura.meta_registro import ErrorMeta

logger = logging.getLogger("renaser.worker.plantillas")

INTERVALO_S = 6 * 3600
VIGENCIA = timedelta(days=3)
FINALIDAD_NUEVA = "TRAMITE"
ESTADOS = {
    "APPROVED": "APROBADA",
    "PENDING": "EN_REVISION",
    "IN_APPEAL": "EN_REVISION",
    "REJECTED": "RECHAZADA",
    "PAUSED": "PAUSADA",
    "DISABLED": "RETIRADA",
    "LIMIT_EXCEEDED": "PAUSADA",
}
VARIABLE = re.compile(r"\{\{\s*(\d+)\s*\}\}")


def fila_de_meta(plantilla: dict) -> tuple[str, str, str, list[str], str] | None:
    """(nombre, idioma, estado, variables, finalidad) de una plantilla de Graph; None si no se puede usar."""
    nombre, idioma = plantilla.get("name"), plantilla.get("language")
    estado = ESTADOS.get(str(plantilla.get("status") or "").upper())
    if not nombre or not idioma or not estado:
        return None
    cuerpo = next(
        (
            c.get("text") or ""
            for c in plantilla.get("components") or []
            if isinstance(c, dict) and str(c.get("type") or "").upper() == "BODY"
        ),
        "",
    )
    variables = sorted({m for m in VARIABLE.findall(cuerpo)}, key=int)
    # Una plantilla MARKETING de Meta es de campaña (spec 034); toda otra categoría entra como trámite.
    marketing = str(plantilla.get("category") or "").upper() == "MARKETING"
    return str(nombre), str(idioma), estado, variables, "CAMPANA" if marketing else FINALIDAD_NUEVA


class PlantillasMeta:
    def __init__(self, almacen, settings, registro, reloj=time.monotonic):
        self.almacen, self.settings, self.registro, self.reloj = almacen, settings, registro, reloj
        self._ultima: float | None = None

    def una_vez(self) -> bool:
        """Sincroniza si toca (al arrancar y luego cada INTERVALO_S). Nunca lanza."""
        ahora = self.reloj()
        if self._ultima is not None and ahora - self._ultima < INTERVALO_S:
            return False
        self._ultima = ahora
        try:
            resumen = self.sincronizar()
        except Exception:
            logger.warning("plantillas.sincronizacion_fallida", exc_info=True)
            return False
        logger.info("plantillas.sincronizadas %s", resumen)
        return False

    def _cuentas(self) -> list[dict]:
        with self.almacen.conexion() as conn:
            return conn.execute(
                """SELECT * FROM cuenta_canal WHERE proveedor='whatsapp' AND via='meta'
                AND estado IN ('ACTIVO','PAUSADO') ORDER BY id"""
            ).fetchall()

    def sincronizar(self) -> dict:
        resumen = {}
        for cuenta in self._cuentas():
            waba = cuenta["waba_id"] or (self.settings.meta_waba_id if cuenta["principal"] else "")
            try:
                token = token_de_cuenta(cuenta, self.settings)
            except ErrorCifrado:
                token = None
            if not waba or not token:
                resumen[str(cuenta["id"])] = "sin_waba_o_token"
                continue
            try:
                plantillas = self.registro.plantillas_de_la_waba(waba, token)
            except ErrorMeta as exc:
                resumen[str(cuenta["id"])] = f"meta:{getattr(exc, 'codigo', 'error')}"
                continue
            filas = [f for f in (fila_de_meta(p) for p in plantillas) if f]
            self.guardar(cuenta, filas)
            resumen[str(cuenta["id"])] = len(filas)
        return resumen

    def guardar(self, cuenta: dict, filas: list[tuple[str, str, str, list[str], str]]) -> None:
        with self.almacen.conexion() as conn:
            for nombre, idioma, estado, variables, finalidad in filas:
                conn.execute(
                    """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
                    variables,fuente,valid_until)
                    VALUES(%s,%s,%s,%s,%s,%s,%s,%s,'meta',now()+%s)
                    ON CONFLICT (ambito,cuenta_id,nombre,idioma) DO UPDATE SET
                      estado=EXCLUDED.estado, variables=EXCLUDED.variables, fuente='meta',
                      valid_until=EXCLUDED.valid_until, revision=plantilla_autorizada.revision+1""",
                    (
                        nuevo_id(),
                        cuenta["ambito"],
                        cuenta["id"],
                        nombre,
                        idioma,
                        estado,
                        finalidad,
                        variables,
                        VIGENCIA,
                    ),
                )
