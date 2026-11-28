"""Un solo historial por persona y marca (spec 040, C8, FR-45 y FR-46).

Las conversaciones del bot siguen una por número; aquí se MUESTRAN juntas: los mensajes de la persona en
todas las cuentas pedidas (las de la marca, las arma el CRM), ordenados por hora, luego cuenta y secuencia,
y rotulados con su cuenta. No se fusiona nada ni se devuelven medios: solo texto, tipo y nombre de plantilla.
"""

from uuid import UUID

from renaser_conversacion.dominio.bandeja import Bandeja
from renaser_conversacion.dominio.modelos import ErrorDominio, digest
from renaser_conversacion.infraestructura.autenticacion import Autenticacion

SCOPE = "chat:read"
MAX_CUENTAS = 20


def ordenar(mensajes: list[dict]) -> list[dict]:
    """Del más viejo al más nuevo; el empate se desempata por cuenta y secuencia para que sea estable."""
    return sorted(mensajes, key=lambda m: (m["occurred_at"], str(m["cuenta_id"]), m["secuencia"]))


class Historial:
    def __init__(self, almacen):
        self.almacen = almacen
        self._bandeja = Bandeja(almacen)  # su cursor firmado

    def de_persona(
        self, actor: dict, ambito: str, interlocutor: str, cuentas: list[UUID], limite: int = 50, cursor=None
    ) -> dict:
        """Los últimos `limite` mensajes de la persona en esas cuentas (más viejos con `next_cursor`)."""
        cuentas = list(dict.fromkeys(cuentas))
        if not 1 <= len(cuentas) <= MAX_CUENTAS:
            raise ErrorDominio("cuentas_invalidas", f"Indique de 1 a {MAX_CUENTAS} cuentas", 422)
        contexto = digest(
            {
                "actor": str(actor["id"]),
                "tipo": "historial",
                "persona": interlocutor,
                "cuentas": sorted(str(c) for c in cuentas),
            }
        )
        posicion = self._bandeja._posicion(cursor, contexto)
        if posicion is not None and not (isinstance(posicion, list) and len(posicion) == 3):
            raise ErrorDominio("cursor_invalido", "Cursor inválido", 422)
        with self.almacen.conexion() as conn:
            for cuenta_id in cuentas:
                cuenta = conn.execute(
                    "SELECT id,ambito FROM cuenta_canal WHERE id=%s", (cuenta_id,)
                ).fetchone()
                if not cuenta or cuenta["ambito"] != ambito:
                    raise ErrorDominio("cuenta_no_disponible", "Cuenta no disponible", 404)
                Autenticacion.vigente(conn, actor, SCOPE, cuenta["id"], cuenta["ambito"])
            filas = conn.execute(
                """SELECT m.id,m.cuenta_id,m.conversacion_id,m.secuencia,m.direccion,m.tipo,m.texto,
                m.occurred_at,m.contenido->>'name' AS plantilla
                FROM mensaje m JOIN conversacion c ON c.id=m.conversacion_id
                JOIN identidad_canal i ON i.id=c.identidad_id
                WHERE m.ambito=%s AND m.cuenta_id=ANY(%s) AND i.interlocutor=%s
                AND (%s::timestamptz IS NULL OR (m.occurred_at,m.cuenta_id::text,m.secuencia)
                     < (%s::timestamptz,%s::text,%s::bigint))
                ORDER BY m.occurred_at DESC,m.cuenta_id::text DESC,m.secuencia DESC LIMIT %s""",
                (
                    ambito,
                    cuentas,
                    interlocutor,
                    *([posicion[0], posicion[0], posicion[1], posicion[2]] if posicion else [None] * 4),
                    limite + 1,
                ),
            ).fetchall()
        pagina = filas[:limite]
        siguiente = None
        if len(filas) > limite:
            u = pagina[-1]
            siguiente = self._bandeja._cursor(
                contexto, [u["occurred_at"].isoformat(), str(u["cuenta_id"]), u["secuencia"]]
            )
        return {
            "items": [
                {
                    "message_id": m["id"],
                    "account_id": m["cuenta_id"],
                    "conversation_id": m["conversacion_id"],
                    "direction": m["direccion"],
                    "type": m["tipo"],
                    "text": m["texto"] or "",
                    "template": m["plantilla"] if m["tipo"] == "template" else None,
                    "occurred_at": m["occurred_at"],
                }
                for m in ordenar(pagina)
            ],
            "next_cursor": siguiente,
        }
