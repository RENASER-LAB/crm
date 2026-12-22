"""Plantillas con las que una persona del equipo puede responder fuera de la ventana de 24 h (spec 011, R3).

Solo las de servicio: aprobadas, vigentes y de finalidad SERVICIO, que son las únicas que la política deja
pasar con la autorización que nace de la petición de la persona (`atencion_humana_solicitada`).
"""

from uuid import UUID

from renaser_conversacion.dominio.contratos import PlantillaDisponible
from renaser_conversacion.dominio.modelos import ErrorDominio
from renaser_conversacion.infraestructura.autenticacion import Autenticacion


class Plantillas:
    def __init__(self, almacen):
        self.almacen = almacen

    def disponibles(self, principal: dict, account_id: UUID) -> dict:
        with self.almacen.conexion() as conn:
            cuenta = conn.execute("SELECT * FROM cuenta_canal WHERE id=%s", (account_id,)).fetchone()
            if not cuenta:
                raise ErrorDominio("cuenta_no_disponible", "Cuenta no disponible", 404)
            Autenticacion.vigente(conn, principal, "chat:read", account_id, cuenta["ambito"])
            rows = conn.execute(
                """SELECT nombre,idioma,variables FROM plantilla_autorizada
                WHERE ambito=%s AND cuenta_id=%s AND estado='APROBADA' AND finalidad IN ('SERVICIO','TRAMITE')
                AND valid_until>now() ORDER BY nombre,idioma""",
                (cuenta["ambito"], account_id),
            ).fetchall()
        return {
            "items": [
                PlantillaDisponible(name=r["nombre"], language=r["idioma"], variables=list(r["variables"]))
                for r in rows
            ]
        }
