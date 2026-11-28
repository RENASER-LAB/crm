"""Copia de lectura de quién es cliente de cada número (spec 040, C8, FR-39).

El CRM es el dueño de la marca «Cliente» y la empuja aquí: `aplicar` recibe altas y bajas sueltas
(idempotentes por `(número, persona, programa)`) y `reconciliar` reemplaza todo lo de un número (al
asignarle o quitarle la marca y al arrancar el CRM). El bot nunca decide quién es cliente. Ambos
conservan `saludado_en`, la última vez que se le mandó el texto de cliente, para no repetirlo.
"""

from datetime import date
from uuid import UUID

from renaser_conversacion.dominio.modelos import ErrorDominio, ahora
from renaser_conversacion.infraestructura.autenticacion import Autenticacion

SCOPE = "numeros:admin"


def _cuenta(conn, cuenta_id: UUID, actor: dict) -> dict:
    """El número, bloqueado, con el permiso del actor revalidado bajo lock."""
    cuenta = conn.execute(
        "SELECT * FROM cuenta_canal WHERE id=%s AND proveedor='whatsapp' FOR UPDATE", (cuenta_id,)
    ).fetchone()
    if not cuenta:
        raise ErrorDominio("numero_no_disponible", "Número no disponible", 404)
    Autenticacion.vigente(conn, actor, SCOPE, cuenta["id"], cuenta["ambito"])
    return cuenta


def _alta(conn, cuenta: dict, interlocutor: str, programa: str, comprado_en: date | None) -> bool:
    """True si la fila es nueva. Repetirla solo actualiza la fecha: `saludado_en` no se toca."""
    fila = conn.execute(
        """INSERT INTO cliente_cuenta(ambito,cuenta_id,interlocutor,programa,comprado_en)
        VALUES(%s,%s,%s,%s,%s)
        ON CONFLICT(cuenta_id,interlocutor,programa) DO UPDATE
        SET comprado_en=EXCLUDED.comprado_en,actualizado_en=%s
        WHERE cliente_cuenta.comprado_en IS DISTINCT FROM EXCLUDED.comprado_en
        RETURNING (xmax=0) AS nueva""",
        (cuenta["ambito"], cuenta["id"], interlocutor, programa, comprado_en, ahora()),
    ).fetchone()
    return bool(fila and fila["nueva"])


def aplicar(almacen, actor: dict, cuenta_id: UUID, cambios: list[dict]) -> dict:
    """Altas y bajas de clientes de un número. Un mismo cambio repetido deja todo igual."""
    altas = actualizadas = bajas = sin_efecto = 0
    with almacen.conexion() as conn:
        cuenta = _cuenta(conn, cuenta_id, actor)
        for c in cambios:
            if c["accion"] == "BAJA":
                borradas = conn.execute(
                    "DELETE FROM cliente_cuenta WHERE cuenta_id=%s AND interlocutor=%s AND programa=%s",
                    (cuenta["id"], c["interlocutor"], c["programa"]),
                ).rowcount
                bajas, sin_efecto = bajas + borradas, sin_efecto + (1 - borradas)
                continue
            existia = conn.execute(
                """SELECT comprado_en FROM cliente_cuenta
                WHERE cuenta_id=%s AND interlocutor=%s AND programa=%s""",
                (cuenta["id"], c["interlocutor"], c["programa"]),
            ).fetchone()
            nueva = _alta(conn, cuenta, c["interlocutor"], c["programa"], c.get("comprado_en"))
            if nueva:
                altas += 1
            elif existia and existia["comprado_en"] != c.get("comprado_en"):
                actualizadas += 1
            else:
                sin_efecto += 1
    return {"altas": altas, "actualizadas": actualizadas, "bajas": bajas, "sin_efecto": sin_efecto}


def reconciliar(almacen, actor: dict, cuenta_id: UUID, clientes: list[dict]) -> dict:
    """Deja en el número exactamente la lista dada: agrega lo que falta, actualiza fechas y quita lo demás.

    Es el único camino que borra de golpe, y solo toca ESTE número. Conserva `saludado_en` de lo que sigue."""
    deseados = {(c["interlocutor"], c["programa"]): c.get("comprado_en") for c in clientes}
    altas = bajas = 0
    with almacen.conexion() as conn:
        cuenta = _cuenta(conn, cuenta_id, actor)
        actuales = {
            (f["interlocutor"], f["programa"])
            for f in conn.execute(
                "SELECT interlocutor,programa FROM cliente_cuenta WHERE cuenta_id=%s", (cuenta["id"],)
            ).fetchall()
        }
        for interlocutor, programa in actuales - deseados.keys():
            conn.execute(
                "DELETE FROM cliente_cuenta WHERE cuenta_id=%s AND interlocutor=%s AND programa=%s",
                (cuenta["id"], interlocutor, programa),
            )
            bajas += 1
        for (interlocutor, programa), comprado_en in deseados.items():
            altas += _alta(conn, cuenta, interlocutor, programa, comprado_en)
    return {"total": len(deseados), "altas": altas, "bajas": bajas}
