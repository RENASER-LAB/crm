"""Cupo por cuenta y por hora, reservado de forma atómica en Postgres (research R8).

Por defecto cada clase arranca al 80 % del techo documentado por Meta (privada 600 de 750). El tope de una
cuenta puede bajarse desde el catálogo (`limites`), nunca superar el techo de Meta.
"""

from __future__ import annotations

from datetime import datetime
from uuid import UUID

from renaser_conversacion.portero.ajustes import ARRANQUE_PCT, TECHO_META_H

CLASES = ("PRIVADA", "DM", "PUBLICA")
CLAVE_LIMITE = {"PRIVADA": "privada_h", "DM": "dm_h", "PUBLICA": "publica_h"}


def tope_de(clase: str, limites: dict | None, pct: int = ARRANQUE_PCT) -> int:
    techo = TECHO_META_H[clase]
    pedido = (limites or {}).get(CLAVE_LIMITE[clase])
    if isinstance(pedido, int | float) and not isinstance(pedido, bool) and pedido >= 0:
        return min(int(pedido), techo)
    return techo * pct // 100


def reservar(
    conn, cuenta_id: UUID | str, clase: str, limites: dict | None, pct: int = ARRANQUE_PCT
) -> datetime | None:
    """Reserva un cupo de la hora actual. Devuelve la ventana reservada, o None si no queda cupo."""
    tope = tope_de(clase, limites, pct)
    conn.execute(
        """INSERT INTO portero_cupo(cuenta_id, clase, ventana, usados, tope)
        VALUES (%s, %s, date_trunc('hour', now()), 0, %s)
        ON CONFLICT (cuenta_id, clase, ventana) DO UPDATE SET tope = EXCLUDED.tope""",
        (cuenta_id, clase, tope),
    )
    fila = conn.execute(
        """UPDATE portero_cupo SET usados = usados + 1
        WHERE cuenta_id=%s AND clase=%s AND ventana = date_trunc('hour', now()) AND usados < tope
        RETURNING ventana""",
        (cuenta_id, clase),
    ).fetchone()
    return fila["ventana"] if fila else None


def devolver(conn, cuenta_id: UUID | str, clase: str, ventana: datetime) -> None:
    """Devuelve el cupo cuando el rechazo prueba que no se envió nada."""
    conn.execute(
        """UPDATE portero_cupo SET usados = greatest(usados - 1, 0)
        WHERE cuenta_id=%s AND clase=%s AND ventana=%s""",
        (cuenta_id, clase, ventana),
    )


def uso_actual(conn, cuenta_id: UUID | str) -> dict[str, dict[str, int]]:
    filas = conn.execute(
        """SELECT clase, usados, tope FROM portero_cupo
        WHERE cuenta_id=%s AND ventana = date_trunc('hour', now())""",
        (cuenta_id,),
    ).fetchall()
    return {f["clase"]: {"usados": f["usados"], "tope": f["tope"]} for f in filas}


def purgar(conn, dias: int = 7) -> int:
    return conn.execute(
        "DELETE FROM portero_cupo WHERE ventana < now() - make_interval(days => %s)", (dias,)
    ).rowcount
