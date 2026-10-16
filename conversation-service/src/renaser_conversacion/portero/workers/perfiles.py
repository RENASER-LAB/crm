"""El nombre visible de quien escribe por Messenger o Instagram, para que la Bandeja no diga «Persona de…».

El webhook no trae el nombre. Al llegar un mensaje en vivo se le pide a Meta el perfil de esa persona con el
token de la Página (User Profile API: `GET /{PSID}?fields=first_name,last_name` en Messenger;
`GET /{IGSID}?fields=username,name` en Instagram). Documentación (verificada el 16/10/2026):
- https://developers.facebook.com/docs/messenger-platform/identity/user-profile/
- https://developers.facebook.com/docs/instagram-platform/instagram-api-with-instagram-login/messaging-api/user-profile

Reglas de privacidad:
- Solo se piden campos de nombre. Nunca correo, foto ni otro dato; todo lo que parezca un correo se descarta.
- El nombre NO se guarda aquí: se entrega al bot, que lo guarda en la identidad de la persona (y se borra con
  ella). Aquí solo queda CUÁNDO se preguntó (`portero_perfil`), para no preguntar en cada mensaje.
- Nada de la persona va a los logs (ni nombre ni id).
- Si Meta no lo da (sin permiso, perfil vacío, error), no pasa nada: la consola usa el nombre genérico y se
  vuelve a intentar pasado un día.
"""

from __future__ import annotations

import logging
from datetime import UTC, datetime, timedelta

from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.portero import datos
from renaser_conversacion.portero.ajustes import AjustesPortero
from renaser_conversacion.portero.canales.registro import RegistroCanales

log = logging.getLogger(__name__)

REFRESCO = timedelta(days=30)  # un nombre que se obtuvo no se vuelve a pedir en un mes
REINTENTO = timedelta(days=1)  # si Meta no lo dio, se vuelve a intentar al día siguiente


class Perfiles:
    def __init__(
        self, almacen: Almacen, canales: RegistroCanales, ajustes: AjustesPortero, reloj=None
    ) -> None:
        self.almacen, self.canales, self.aj = almacen, canales, ajustes
        self.reloj = reloj or (lambda: datetime.now(UTC))

    def nombre(self, cuenta_fila: dict, persona_id: str) -> str | None:
        """El nombre público si hay que (re)preguntarlo y Meta lo da; None en cualquier otro caso.
        Nunca lanza: un fallo aquí no puede frenar el evento."""
        try:
            return self._nombre(cuenta_fila, persona_id)
        except Exception as exc:  # solo el tipo: el mensaje podría traer datos de la persona
            log.warning("perfil de %s falló: %s", cuenta_fila.get("red"), type(exc).__name__)
            return None

    def _nombre(self, fila: dict, persona_id: str) -> str | None:
        canal = self.canales.de(fila["red"])
        if canal is None or not hasattr(canal, "perfil_persona") or not fila.get("credencial_cifrada"):
            return None
        ahora = self.reloj()
        with self.almacen.conexion() as conn:
            previo = conn.execute(
                "SELECT estado,consultado_en FROM portero_perfil WHERE cuenta_id=%s AND persona_id=%s",
                (fila["id"], persona_id),
            ).fetchone()
        if previo:
            espera = REFRESCO if previo["estado"] == "OK" else REINTENTO
            if previo["consultado_en"] + espera > ahora:
                return None
        cuenta = datos.a_cuenta_red(fila, self.aj.clave_transito.get_secret_value())
        if not cuenta.credencial:
            return None
        nombre = canal.perfil_persona(cuenta, persona_id)
        with self.almacen.conexion() as conn:
            conn.execute(
                """INSERT INTO portero_perfil(cuenta_id,persona_id,estado,consultado_en)
                VALUES(%s,%s,%s,%s)
                ON CONFLICT(cuenta_id,persona_id) DO UPDATE SET estado=EXCLUDED.estado,
                consultado_en=EXCLUDED.consultado_en""",
                (fila["id"], persona_id, "OK" if nombre else "FALLO", ahora),
            )
        return nombre
