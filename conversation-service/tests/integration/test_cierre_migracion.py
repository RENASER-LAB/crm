"""T00 (spec 042): la migración 039 agrega pase, alertas y capturas sin tocar lo que ya había."""

import psycopg
import pytest

from renaser_conversacion.dominio.modelos import nuevo_id


def conversacion(almacen, cuenta):
    with almacen.conexion() as conn:
        identidad = nuevo_id()
        conn.execute(
            "INSERT INTO identidad_canal(id,ambito,cuenta_id,interlocutor) VALUES(%s,%s,%s,'51999999001')",
            (identidad, cuenta["ambito"], cuenta["id"]),
        )
        cid = nuevo_id()
        conn.execute(
            "INSERT INTO conversacion(id,ambito,cuenta_id,identidad_id) VALUES(%s,%s,%s,%s)",
            (cid, cuenta["ambito"], cuenta["id"], identidad),
        )
    return cid


def pase(conn, cuenta, cid, estado="ABIERTO", origen="BOT"):
    pid = nuevo_id()
    conn.execute(
        """INSERT INTO pase_humano(id,ambito,cuenta_id,conversacion_id,origen,motivo,resumen,estado)
        VALUES(%s,%s,%s,%s,%s,'menu_pide_persona','Línea 1\nLínea 2\nLínea 3',%s)""",
        (pid, cuenta["ambito"], cuenta["id"], cid, origen, estado),
    )
    return pid


def test_las_conversaciones_existentes_no_son_del_equipo(almacen, cuenta):
    cid = conversacion(almacen, cuenta)
    with almacen.conexion() as conn:
        assert (
            conn.execute("SELECT equipo FROM conversacion WHERE id=%s", (cid,)).fetchone()["equipo"] is False
        )


def test_una_conversacion_tiene_a_lo_mas_un_pase_abierto(almacen, cuenta):
    cid = conversacion(almacen, cuenta)
    with almacen.conexion() as conn:
        pase(conn, cuenta, cid)
        pase(conn, cuenta, cid, estado="CERRADO")
        pase(conn, cuenta, cid, estado="ATENDIDO")
    with pytest.raises(psycopg.errors.UniqueViolation), almacen.conexion() as conn:
        pase(conn, cuenta, cid)
        pase(conn, cuenta, cid)


def test_el_origen_y_el_estado_son_de_lista_cerrada(almacen, cuenta):
    cid = conversacion(almacen, cuenta)
    with pytest.raises(psycopg.errors.CheckViolation), almacen.conexion() as conn:
        pase(conn, cuenta, cid, origen="OTRO")
    with pytest.raises(psycopg.errors.CheckViolation), almacen.conexion() as conn:
        pase(conn, cuenta, cid, estado="PERDIDO")


def test_una_alerta_por_nivel_y_pase(almacen, cuenta):
    cid = conversacion(almacen, cuenta)
    with almacen.conexion() as conn:
        pid = pase(conn, cuenta, cid)
        sql = """INSERT INTO alerta_pase(id,pase_id,nivel,responsable_nombre,estado,programada_para)
        VALUES(%s,%s,%s,'Ana','PROGRAMADA',now())"""
        conn.execute(sql, (nuevo_id(), pid, 1))
        conn.execute(sql, (nuevo_id(), pid, 2))
    with pytest.raises(psycopg.errors.UniqueViolation), almacen.conexion() as conn:
        conn.execute(sql, (nuevo_id(), pid, 1))
    with pytest.raises(psycopg.errors.CheckViolation), almacen.conexion() as conn:
        conn.execute(sql, (nuevo_id(), pid, 4))


def test_una_revision_por_mensaje_de_captura(almacen, cuenta):
    cid = conversacion(almacen, cuenta)
    mensaje = nuevo_id()
    sql = """INSERT INTO pago_captura_revision(id,ambito,cuenta_id,conversacion_id,mensaje_id)
    VALUES(%s,%s,%s,%s,%s)"""
    with almacen.conexion() as conn:
        conn.execute(sql, (nuevo_id(), cuenta["ambito"], cuenta["id"], cid, mensaje))
        fila = conn.execute("SELECT estado FROM pago_captura_revision").fetchone()
    assert fila["estado"] == "PENDIENTE"
    with pytest.raises(psycopg.errors.UniqueViolation), almacen.conexion() as conn:
        conn.execute(sql, (nuevo_id(), cuenta["ambito"], cuenta["id"], cid, mensaje))
