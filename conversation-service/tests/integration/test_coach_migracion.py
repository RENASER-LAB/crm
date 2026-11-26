"""T00 (spec 043): la migración 040 agrega scorecard y experimento_envio sin tocar lo que ya había."""

import psycopg
import pytest
from test_cierre_migracion import conversacion

from renaser_conversacion.dominio.modelos import nuevo_id


def test_la_migracion_040_esta_y_sigue_a_la_039(almacen):
    with almacen.conexion() as conn:
        versiones = [
            r["version"] for r in conn.execute("SELECT version FROM schema_migrations ORDER BY version")
        ]
    assert "040_coach.sql" in versiones
    assert versiones.index("040_coach.sql") == versiones.index("039_cierre.sql") + 1


def test_una_calificacion_por_ciclo_de_conversacion(almacen, cuenta):
    cid = conversacion(almacen, cuenta)
    sql = """INSERT INTO scorecard(id,ambito,cuenta_id,conversacion_id,hasta_secuencia,estado,version_rubrica)
    VALUES(%s,%s,%s,%s,%s,'RECLAMADA','v1')"""
    with almacen.conexion() as conn:
        conn.execute(sql, (nuevo_id(), cuenta["ambito"], cuenta["id"], cid, 6))
        conn.execute(sql, (nuevo_id(), cuenta["ambito"], cuenta["id"], cid, 9))
    with pytest.raises(psycopg.errors.UniqueViolation), almacen.conexion() as conn:
        conn.execute(sql, (nuevo_id(), cuenta["ambito"], cuenta["id"], cid, 6))


def test_el_puntaje_y_el_estado_son_de_rango_cerrado(almacen, cuenta):
    cid = conversacion(almacen, cuenta)
    sql = """INSERT INTO scorecard(id,ambito,cuenta_id,conversacion_id,hasta_secuencia,estado,puntaje_total,
    version_rubrica) VALUES(%s,%s,%s,%s,%s,%s,%s,'v1')"""
    with pytest.raises(psycopg.errors.CheckViolation), almacen.conexion() as conn:
        conn.execute(sql, (nuevo_id(), cuenta["ambito"], cuenta["id"], cid, 1, "CALIFICADA", 101))
    with pytest.raises(psycopg.errors.CheckViolation), almacen.conexion() as conn:
        conn.execute(sql, (nuevo_id(), cuenta["ambito"], cuenta["id"], cid, 2, "PERDIDA", 50))


def test_una_variante_por_persona_y_experimento(almacen, cuenta):
    cid = conversacion(almacen, cuenta)
    sql = """INSERT INTO experimento_envio(id,ambito,cuenta_id,conversacion_id,experimento,variante,
    interlocutor,enviado_en) VALUES(%s,%s,%s,%s,'exp1',%s,'51999999001',now())"""
    with almacen.conexion() as conn:
        conn.execute(sql, (nuevo_id(), cuenta["ambito"], cuenta["id"], cid, 0))
    with pytest.raises(psycopg.errors.UniqueViolation), almacen.conexion() as conn:
        conn.execute(sql, (nuevo_id(), cuenta["ambito"], cuenta["id"], cid, 1))
    with pytest.raises(psycopg.errors.CheckViolation), almacen.conexion() as conn:
        conn.execute(sql.replace("'exp1'", "'exp2'"), (nuevo_id(), cuenta["ambito"], cuenta["id"], cid, 2))
