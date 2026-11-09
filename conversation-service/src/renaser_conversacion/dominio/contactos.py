"""Personas que le escribieron al bot por WhatsApp, una fila por número (spec 024). Solo lectura."""

from datetime import datetime

from renaser_conversacion.dominio.bandeja import Bandeja
from renaser_conversacion.dominio.modelos import ErrorDominio, digest

MAX_PAGINA = 1000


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
            filas = conn.execute(
                """WITH base AS (
                    SELECT i.interlocutor, i.evidencia->>'nombre' AS nombre_perfil, c.id AS conversacion_id,
                    (SELECT max(m.occurred_at) FROM mensaje m
                     WHERE m.conversacion_id=c.id AND m.direccion='ENTRANTE') AS ultima
                    FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
                    JOIN cuenta_canal a ON a.id=c.cuenta_id
                    WHERE c.cuenta_id=ANY(%s::uuid[]) AND a.proveedor='whatsapp' AND NOT c.postulante
                ), por_numero AS (
                    SELECT interlocutor, max(ultima) AS ultima_vez,
                    (array_agg(nombre_perfil ORDER BY ultima DESC)
                        FILTER (WHERE nombre_perfil IS NOT NULL))[1] AS nombre_perfil,
                    array_agg(conversacion_id) AS conversaciones
                    FROM base WHERE ultima IS NOT NULL GROUP BY interlocutor
                )
                SELECT p.interlocutor, p.ultima_vez, p.nombre_perfil,
                (SELECT o.valor FROM observacion o WHERE o.conversacion_id=ANY(p.conversaciones)
                 AND o.campo='nombre' ORDER BY o.created_at DESC, o.id DESC LIMIT 1) AS nombre_chat
                FROM por_numero p
                WHERE (%s::timestamptz IS NULL OR p.ultima_vez<%s OR (p.ultima_vez=%s AND p.interlocutor>%s))
                ORDER BY p.ultima_vez DESC, p.interlocutor LIMIT %s""",
                (list(cuentas), desde, desde, desde, telefono, limit + 1),
            ).fetchall()
        pagina = filas[:limit]
        siguiente = None
        if len(filas) > limit:
            ultimo = pagina[-1]
            siguiente = self._bandeja._cursor(
                contexto, [ultimo["ultima_vez"].isoformat(), ultimo["interlocutor"]]
            )
        return {
            "items": [
                {
                    "telefono": "+" + f["interlocutor"],
                    "nombre_perfil": f["nombre_perfil"],
                    "nombre_chat": (f["nombre_chat"] or None) and f["nombre_chat"][:120],
                    "ultima_vez": f["ultima_vez"],
                }
                for f in pagina
            ],
            "next_cursor": siguiente,
        }
