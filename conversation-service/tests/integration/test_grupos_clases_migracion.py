"""T00 (spec 044): la migración 041 solo agrega; sin filas nuevas el bot se comporta como antes."""

import psycopg
import pytest
from test_cierre_migracion import conversacion

from renaser_conversacion.dominio.modelos import nuevo_id


def test_la_migracion_041_esta_y_sigue_a_la_040(almacen):
    with almacen.conexion() as conn:
        versiones = [
            r["version"] for r in conn.execute("SELECT version FROM schema_migrations ORDER BY version")
        ]
    assert "041_grupos_clases.sql" in versiones
    assert versiones.index("041_grupos_clases.sql") == versiones.index("040_coach.sql") + 1


def test_el_proposito_del_envio_es_opcional_y_de_lista_cerrada(almacen, cuenta):
    with almacen.conexion() as conn:
        columnas = {
            r["column_name"]: r["is_nullable"]
            for r in conn.execute(
                "SELECT column_name, is_nullable FROM information_schema.columns "
                "WHERE table_schema = current_schema() AND table_name = 'envio'"
            )
        }
    assert columnas["proposito"] == "YES" and columnas["proposito_ref"] == "YES"


def test_un_aviso_de_publicacion_por_nivel(almacen):
    sql = """INSERT INTO aviso_publicacion_grupo(id,publicacion_id,nivel,estado,programada_para)
    VALUES(%s,%s,%s,'PROGRAMADA',now())"""
    pub = nuevo_id()
    with almacen.conexion() as conn:
        conn.execute(sql, (nuevo_id(), pub, 1))
        conn.execute(sql, (nuevo_id(), pub, 2))
    with pytest.raises(psycopg.errors.UniqueViolation), almacen.conexion() as conn:
        conn.execute(sql, (nuevo_id(), pub, 1))
    with pytest.raises(psycopg.errors.CheckViolation), almacen.conexion() as conn:
        conn.execute(sql, (nuevo_id(), nuevo_id(), 4))


def test_un_pedido_de_testimonio_por_persona_y_referencia(almacen, cuenta):
    cid = conversacion(almacen, cuenta)
    sql = """INSERT INTO testimonio_pedido(id,ambito,cuenta_id,conversacion_id,referencia)
    VALUES(%s,%s,%s,%s,%s)"""
    with almacen.conexion() as conn:
        conn.execute(sql, (nuevo_id(), cuenta["ambito"], cuenta["id"], cid, "leccion:3"))
    with pytest.raises(psycopg.errors.UniqueViolation), almacen.conexion() as conn:
        conn.execute(sql, (nuevo_id(), cuenta["ambito"], cuenta["id"], cid, "leccion:3"))
    with pytest.raises(psycopg.errors.CheckViolation), almacen.conexion() as conn:
        conn.execute("UPDATE testimonio_pedido SET permiso = 'TAL_VEZ' WHERE conversacion_id = %s", (cid,))


def test_una_entrega_de_testimonio_por_pedido_y_tipo(almacen, cuenta):
    cid = conversacion(almacen, cuenta)
    pedido = nuevo_id()
    with almacen.conexion() as conn:
        conn.execute(
            "INSERT INTO testimonio_pedido(id,ambito,cuenta_id,conversacion_id,referencia) "
            "VALUES(%s,%s,%s,%s,'evento:1')",
            (pedido, cuenta["ambito"], cuenta["id"], cid),
        )
        sql = "INSERT INTO testimonio_entrega(id,pedido_id,tipo,carga) VALUES(%s,%s,%s,'{}'::jsonb)"
        conn.execute(sql, (nuevo_id(), pedido, "RESUMEN"))
    with pytest.raises(psycopg.errors.UniqueViolation), almacen.conexion() as conn:
        conn.execute(sql, (nuevo_id(), pedido, "RESUMEN"))


def test_un_estado_de_publicacion_por_publicacion_y_estado(almacen):
    sql = (
        "INSERT INTO estado_publicacion_envio(id,publicacion_id,estado,ocurrio_en) "
        "VALUES(%s,%s,'ENTREGADA',now())"
    )
    pub = nuevo_id()
    with almacen.conexion() as conn:
        conn.execute(sql, (nuevo_id(), pub))
    with pytest.raises(psycopg.errors.UniqueViolation), almacen.conexion() as conn:
        conn.execute(sql, (nuevo_id(), pub))
