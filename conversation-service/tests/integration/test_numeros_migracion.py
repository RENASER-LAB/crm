"""Migración 028 (spec 025): el relleno del principal corre sobre una base que ya tiene su número atendiendo.

Las pruebas aplican las migraciones sobre una base vacía, así que el UPDATE del relleno no toca ninguna fila;
aquí se vuelve a correr con la cuenta NUEVO de producción ya creada, que es como corre al desplegar."""

import re
from pathlib import Path

import pytest
from psycopg import errors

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


# --- Migración 035 (spec 038): cuatro propósitos y asistente por número -----------------------------------------

M035 = Path(__file__).parents[2] / "migrations" / "035_marcas_numeros_asistente.sql"


def _propositos() -> str:
    """Solo la parte de los propósitos (antes de las columnas nuevas), para correrla sobre un número viejo."""
    return M035.read_text().split("ALTER TABLE cuenta_canal ADD COLUMN")[0]


def _definicion(conn) -> str:
    return conn.execute(
        "SELECT pg_get_constraintdef(oid) AS d FROM pg_constraint "
        "WHERE conrelid='cuenta_canal'::regclass AND conname='cuenta_canal_proposito_check'"
    ).fetchone()["d"]


def test_la_restriccion_de_proposito_tiene_los_cuatro_valores(almacen):
    with almacen.conexion() as conn:
        definicion = _definicion(conn)
    for valor in ("VENTAS", "EVENTOS", "SEGUIMIENTO", "SOPORTE"):
        assert valor in definicion
    assert "MARCA" not in definicion


def test_un_numero_de_marca_previo_queda_en_ventas_con_su_guia(almacen, cuenta):
    otra = almacen.crear_cuenta("renaser-demo", "333", "NUEVO")
    with almacen.conexion() as conn:
        # El estado de antes de aplicar la 035: la restricción vieja y un número MARCA con su guía.
        conn.execute("ALTER TABLE cuenta_canal DROP CONSTRAINT cuenta_canal_proposito_check")
        conn.execute(
            "ALTER TABLE cuenta_canal ADD CONSTRAINT cuenta_canal_proposito_check "
            "CHECK (proposito IN ('EVENTOS','MARCA'))"
        )
        conn.execute(
            "UPDATE cuenta_canal SET proposito='MARCA', guia='Somos Kelin.', revision=revision+1 WHERE id=%s",
            (otra["id"],),
        )
        antes = conn.execute("SELECT revision FROM cuenta_canal WHERE id=%s", (otra["id"],)).fetchone()
        conn.execute(_propositos())
        marca = conn.execute("SELECT * FROM cuenta_canal WHERE id=%s", (otra["id"],)).fetchone()
        evento = conn.execute("SELECT * FROM cuenta_canal WHERE id=%s", (cuenta["id"],)).fetchone()
        definicion = _definicion(conn)
    assert (marca["proposito"], marca["guia"]) == ("VENTAS", "Somos Kelin.")
    assert marca["revision"] == antes["revision"] + 1
    assert evento["proposito"] == "EVENTOS" and evento["revision"] == cuenta["revision"]
    assert "SOPORTE" in definicion


def test_las_columnas_del_asistente_nacen_vacias_y_con_sus_topes(almacen, cuenta):
    with almacen.conexion() as conn:
        fila = conn.execute("SELECT * FROM cuenta_canal WHERE id=%s", (cuenta["id"],)).fetchone()
        assert fila["asistente_nombre"] is None and fila["asistente_tono"] is None
        assert fila["asistente_foto"] is None and fila["asistente_notas_voz"] == []
    for columna, valor in (
        ("asistente_nombre", "x" * 41),
        ("asistente_tono", "x" * 61),
        ("asistente_foto", "[]"),
        ("asistente_notas_voz", "[1,2,3,4,5,6]"),
    ):
        with almacen.conexion() as conn:
            with pytest.raises(errors.CheckViolation):
                conn.execute(
                    f"UPDATE cuenta_canal SET {columna}=%s, revision=revision+1 WHERE id=%s",
                    (valor, cuenta["id"]),
                )
