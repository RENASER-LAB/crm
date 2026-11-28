"""B-01 (spec 040): la migración 037 agrega `cliente_cuenta` sin tocar lo que ya había."""

import psycopg
import pytest


def alta(conn, cuenta, programa="Programa A", interlocutor="51999999001"):
    conn.execute(
        "INSERT INTO cliente_cuenta(ambito,cuenta_id,interlocutor,programa) VALUES(%s,%s,%s,%s)",
        (cuenta["ambito"], cuenta["id"], interlocutor, programa),
    )


def test_una_persona_admite_varios_programas_en_el_mismo_numero(almacen, cuenta):
    with almacen.conexion() as conn:
        alta(conn, cuenta, "Programa A")
        alta(conn, cuenta, "Programa B")
        filas = conn.execute("SELECT programa,saludado_en FROM cliente_cuenta ORDER BY programa").fetchall()
    assert [f["programa"] for f in filas] == ["Programa A", "Programa B"]
    assert all(f["saludado_en"] is None for f in filas)


def test_el_mismo_programa_de_la_misma_persona_no_se_repite(almacen, cuenta):
    with almacen.conexion() as conn:
        alta(conn, cuenta)
    with pytest.raises(psycopg.errors.UniqueViolation), almacen.conexion() as conn:
        alta(conn, cuenta)


def test_la_cuenta_debe_existir_y_ser_del_mismo_ambito(almacen, cuenta):
    otra = {"ambito": "otro-ambito", "id": cuenta["id"]}
    with pytest.raises(psycopg.errors.ForeignKeyViolation), almacen.conexion() as conn:
        alta(conn, otra)


def test_el_programa_va_de_1_a_120_caracteres(almacen, cuenta):
    for programa in ("", "x" * 121):
        with pytest.raises(psycopg.errors.CheckViolation), almacen.conexion() as conn:
            alta(conn, cuenta, programa)


def test_el_indice_por_persona_existe(almacen):
    with almacen.conexion() as conn:
        n = conn.execute("SELECT count(*) AS n FROM pg_indexes WHERE indexname='cliente_cuenta_persona_idx'")
        assert n.fetchone()["n"] == 1
