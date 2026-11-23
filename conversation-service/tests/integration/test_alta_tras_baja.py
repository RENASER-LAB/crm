"""Alta tras una baja (migración 032): quien vuelve a escribir con un enlace de campaña, o 24 h después, se
reactiva; un «gracias» justo después de la baja no. La baja queda en `supresion_alta`."""

import psycopg
import pytest
from conftest import entrada


def suprimida(almacen, remitente="51999999001") -> bool:
    with almacen.conexion() as con:
        return bool(con.execute("SELECT 1 FROM supresion WHERE interlocutor=%s", (remitente,)).fetchone())


def altas(almacen):
    with almacen.conexion() as con:
        return con.execute("SELECT motivo_baja,procedencia_baja,motivo_alta FROM supresion_alta").fetchall()


def test_gracias_justo_despues_de_la_baja_no_reactiva(almacen, cuenta):
    almacen.ingresar([entrada("b1", "Baja")])
    assert suprimida(almacen)
    almacen.ingresar([entrada("b2", "ok gracias")])
    assert suprimida(almacen)
    assert altas(almacen) == []


def test_volver_con_enlace_de_campana_reactiva_y_guarda_la_baja(almacen, cuenta):
    # Caso real (23 nov): escribió BAJA el 20 oct y hoy se registró en la landing y pidió su entrada.
    almacen.ingresar([entrada("c1", "Baja")])
    almacen.ingresar([entrada("c2", "Hola, ya me registré, quiero mi entrada (c:bq37k6rn)")])
    assert not suprimida(almacen)
    assert [(a["motivo_baja"], a["procedencia_baja"], a["motivo_alta"]) for a in altas(almacen)] == [
        ("BAJA", "canal", "ENLACE_CAMPANA")
    ]
    with almacen.conexion() as con:
        assert con.execute("SELECT 1 FROM auditoria WHERE accion='supresion:alta'").fetchone()


def test_escribir_24_horas_despues_reactiva(almacen, cuenta):
    almacen.ingresar([entrada("d1", "Baja")])
    with almacen.conexion() as con:
        con.execute("ALTER TABLE supresion DISABLE TRIGGER supresion_irreversible")
        con.execute("ALTER TABLE supresion DISABLE TRIGGER revision_creciente")
        con.execute("UPDATE supresion SET created_at=now()-interval '25 hours'")
        con.execute("ALTER TABLE supresion ENABLE TRIGGER revision_creciente")
        con.execute("ALTER TABLE supresion ENABLE TRIGGER supresion_irreversible")
    almacen.ingresar([entrada("d2", "Hola, quiero mi entrada")])
    assert not suprimida(almacen)
    assert [a["motivo_alta"] for a in altas(almacen)] == ["ESCRIBIO_DE_NUEVO"]


def test_volver_a_escribir_baja_la_vuelve_a_suprimir(almacen, cuenta):
    almacen.ingresar([entrada("e1", "Baja")])
    almacen.ingresar([entrada("e2", "Quiero mi entrada (c:bq37k6rn)")])
    almacen.ingresar([entrada("e3", "Baja")])
    assert suprimida(almacen)


def test_una_baja_no_se_borra_sin_su_alta(almacen, cuenta):
    almacen.ingresar([entrada("f1", "Baja")])
    with pytest.raises(psycopg.errors.RaiseException):
        with almacen.conexion() as con:
            con.execute("DELETE FROM supresion")
    with pytest.raises(psycopg.errors.RaiseException):
        with almacen.conexion() as con:
            con.execute("UPDATE supresion SET motivo='otro',revision=revision+1")
    assert suprimida(almacen)
