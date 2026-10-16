"""Acceso a las tablas `portero_*` (migración 021). Funciones sobre una conexión `dict_row` ya en transacción.

Aquí no hay red ni reglas: solo guardar y leer. Las credenciales se descifran en memoria al armar `CuentaRed`
y no se escriben en eventos, interacciones ni registros.
"""

from __future__ import annotations

from typing import Any
from uuid import UUID

from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.modelos import nuevo_id
from renaser_conversacion.portero import cifrado
from renaser_conversacion.portero.canales.puerto import CuentaRed, EventoEntrante
from renaser_conversacion.portero.canales.serial import evento_a_dict

ESTADOS_CUENTA = ("ACTIVA", "PAUSADA", "LIMITADA", "REQUIERE_RECONEXION")


def cuenta_por_externa(conn, red: str, id_externo: str) -> dict | None:
    return conn.execute(
        "SELECT * FROM portero_cuenta WHERE red=%s AND id_externo=%s", (red, id_externo)
    ).fetchone()


def cuenta_por_id(conn, cuenta_id: UUID | str) -> dict | None:
    return conn.execute("SELECT * FROM portero_cuenta WHERE id=%s", (cuenta_id,)).fetchone()


def cuentas_externas(conn, id_externo: str, red: str | None = None) -> list[dict]:
    if red:
        c = cuenta_por_externa(conn, red, id_externo)
        return [c] if c else []
    return conn.execute("SELECT * FROM portero_cuenta WHERE id_externo=%s", (id_externo,)).fetchall()


def listar_cuentas(conn, red: str | None = None, estado: str | None = None) -> list[dict]:
    return conn.execute(
        "SELECT * FROM portero_cuenta WHERE (%s::text IS NULL OR red=%s) AND (%s::text IS NULL OR estado=%s) "
        "ORDER BY red, id_externo",
        (red, red, estado, estado),
    ).fetchall()


def a_cuenta_red(fila: dict, clave_transito: str = "") -> CuentaRed:
    """Arma la cuenta para un adaptador. La credencial se descifra aquí, en memoria; sin clave queda vacía."""
    credencial = ""
    if fila.get("credencial_cifrada") and clave_transito:
        try:
            credencial = cifrado.descifrar(clave_transito, bytes(fila["credencial_cifrada"]))
        except cifrado.ErrorCifrado:
            credencial = ""
    limites = {k: int(v) for k, v in (fila.get("limites") or {}).items() if isinstance(v, int | float)}
    return CuentaRed(
        id=str(fila["id"]),
        red=fila["red"],
        id_externo=fila["id_externo"],
        usuario=fila.get("usuario"),
        credencial=credencial,
        id_pagina=fila.get("id_pagina") or "",
        activa=fila["estado"] == "ACTIVA",
        limites=limites,
    )


def guardar_evento(conn, cuenta_id: UUID | str, ev: EventoEntrante, *, del_webhook: bool = True) -> bool:
    """Guarda el evento normalizado antes de procesarlo. True si es nuevo; un repetido no hace nada."""
    fila = conn.execute(
        """INSERT INTO portero_evento(id, cuenta_id, id_externo, tipo, payload)
        VALUES (%s, %s, %s, %s, %s)
        ON CONFLICT (cuenta_id, id_externo, tipo) DO NOTHING RETURNING id""",
        (nuevo_id(), cuenta_id, ev.evento_id, ev.tipo.value, Jsonb(evento_a_dict(ev))),
    ).fetchone()
    if del_webhook:  # el sondeo no cuenta como señal de que el webhook funciona
        conn.execute("UPDATE portero_cuenta SET ultimo_evento_en=now() WHERE id=%s", (cuenta_id,))
    return fila is not None


def contar_pendientes(conn) -> dict[str, int]:
    filas = conn.execute("SELECT estado, count(*) AS n FROM portero_evento GROUP BY estado").fetchall()
    return {f["estado"]: f["n"] for f in filas}


def registrar_error_cuenta(conn, cuenta_id: UUID | str, motivo: str, estado: str | None = None) -> None:
    conn.execute(
        """UPDATE portero_cuenta SET ultimo_error=%s, ultimo_error_en=now(),
        estado=COALESCE(%s, estado) WHERE id=%s""",
        (motivo[:300], estado, cuenta_id),
    )


def jsonb(valor: Any) -> Jsonb:
    return Jsonb(valor)
