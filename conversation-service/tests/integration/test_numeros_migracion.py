"""Migración 028 (spec 025): el relleno del principal corre sobre una base que ya tiene su número atendiendo.

Las pruebas aplican las migraciones sobre una base vacía, así que el UPDATE del relleno no toca ninguna fila;
aquí se vuelve a correr con la cuenta NUEVO de producción ya creada, que es como corre al desplegar."""

import re
from pathlib import Path

MIGRACION = Path(__file__).parents[2] / "migrations" / "028_numeros_whatsapp.sql"


def _relleno() -> str:
    return re.search(r"UPDATE cuenta_canal SET principal.*?;", MIGRACION.read_text(), re.S).group(0)


def test_el_relleno_marca_principal_a_la_cuenta_que_ya_atiende(almacen, cuenta):
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE cuenta_canal SET principal=false, estado='PAUSADO', revision=revision+1 WHERE id=%s",
            (cuenta["id"],),
        )
        antes = conn.execute("SELECT revision FROM cuenta_canal WHERE id=%s", (cuenta["id"],)).fetchone()
        conn.execute(_relleno())
        fila = conn.execute(
            "SELECT principal, estado, revision FROM cuenta_canal WHERE id=%s", (cuenta["id"],)
        ).fetchone()
    assert fila["principal"] and fila["estado"] == "ACTIVO"
    assert fila["revision"] == antes["revision"] + 1


def test_con_dos_cuentas_nuevo_no_elige_principal(almacen, cuenta):
    otra = almacen.crear_cuenta("renaser-demo", "222", "NUEVO")
    with almacen.conexion() as conn:
        conn.execute("UPDATE cuenta_canal SET principal=false, revision=revision+1 WHERE principal")
        conn.execute(_relleno())
        principales = conn.execute("SELECT id FROM cuenta_canal WHERE principal").fetchall()
    assert principales == [] and otra["id"]
