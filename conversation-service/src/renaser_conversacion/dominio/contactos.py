"""Personas que le escribieron al bot por WhatsApp, una fila por número (spec 024). Solo lectura."""

from datetime import datetime

from renaser_conversacion.dominio.bandeja import Bandeja
from renaser_conversacion.dominio.modelos import ErrorDominio, digest
from renaser_conversacion.infraestructura import contactos as repo

MAX_PAGINA = 1000


def _item(fila: dict) -> dict:
    """El renglón de la lista: teléfono en E.164 y el nombre del chat acotado a 120 caracteres."""
    return {
        "telefono": "+" + fila["interlocutor"],
        "nombre_perfil": fila["nombre_perfil"],
        "nombre_chat": (fila["nombre_chat"] or None) and fila["nombre_chat"][:120],
        "ultima_vez": fila["ultima_vez"],
    }


class Contactos:
    def __init__(self, almacen):
        self.almacen = almacen
        self._bandeja = Bandeja(almacen)  # reutiliza el cursor firmado y la validación de cuenta

    def listar(self, actor, account_id, limit=MAX_PAGINA, cursor=None, solo_cuenta=False):
        """Los números de WhatsApp de las cuentas del operador en el ámbito de `account_id`. Con `solo_cuenta`
        (spec 025), solo los que le escribieron a ese número, sin juntar las demás cuentas del ámbito.

        Nunca incluye postulantes de EX (sin la excepción de la Bandeja) y exige al menos un mensaje
        ENTRANTE, vivo o importado. Orden: `ultima_vez` descendente y, ante empate, el teléfono."""
        contexto = digest(
            {
                "actor": str(actor["id"]),
                "account": str(account_id),
                "type": "contactos",
                **({"solo_cuenta": True} if solo_cuenta else {}),
            }
        )
        posicion = self._bandeja._posicion(cursor, contexto)
        try:
            desde = datetime.fromisoformat(posicion[0]) if posicion is not None else None
            telefono = str(posicion[1]) if posicion is not None else None
        except (ValueError, TypeError, IndexError, KeyError):
            raise ErrorDominio("cursor_invalido", "Cursor inválido", 422) from None
        with self.almacen.conexion() as conn:
            cuenta = self._bandeja._cuenta(conn, actor, account_id)
            cuentas = {account_id}
            for otra in [] if solo_cuenta else actor["cuentas"]:
                c = self._bandeja._cuenta(conn, actor, otra)
                if c["ambito"] == cuenta["ambito"] and c["proveedor"] == "whatsapp":
                    cuentas.add(c["id"])
            filas = repo.numeros_con_mensajes(conn, list(cuentas), desde, telefono, limit + 1)
        pagina = filas[:limit]
        siguiente = None
        if len(filas) > limit:
            ultimo = pagina[-1]
            siguiente = self._bandeja._cursor(
                contexto, [ultimo["ultima_vez"].isoformat(), ultimo["interlocutor"]]
            )
        return {
            "items": [_item(f) for f in pagina],
            "next_cursor": siguiente,
        }
