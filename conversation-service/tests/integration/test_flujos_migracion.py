"""B-01 (spec 039): la migración 036 amplía `seguimiento_envio` para los flujos sin tocar lo que ya había."""

from uuid import uuid4

import psycopg
import pytest
from conftest import entrada
from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.modelos import nuevo_id

DEFINICION = {"tipo": "GRATUITO", "inicio": "a", "pasos": []}


@pytest.fixture
def recorrido(almacen, cuenta):
    almacen.ingresar([entrada("m1", "hola")])
    campana = uuid4()
    with almacen.conexion() as conn:
        convo = conn.execute("SELECT id FROM conversacion").fetchone()["id"]
        conn.execute(
            """INSERT INTO recorrido_version(campana_id,version,ambito,codigo,tipo,huella,definicion,vigente)
            VALUES(%s,1,'renaser-demo','abcd2345','GRATUITO','h',%s,true)""",
            (campana, Jsonb(DEFINICION)),
        )
        rid = nuevo_id()
        conn.execute(
            """INSERT INTO recorrido(id,ambito,conversacion_id,campana_id,version,paso,estado_canonico)
            VALUES(%s,'renaser-demo',%s,%s,1,'a','INTERES')""",
            (rid, convo, campana),
        )
    return rid


def fila(conn, recorrido, ancla, paso, flujo=None, estado="PENDIENTE", envio=None):
    columnas = "id,ambito,recorrido_id,ancla_mensaje_id,paso,programado_en,estado,envio_id"
    valores = [nuevo_id(), "renaser-demo", recorrido, ancla, paso, "2030-01-01T10:00:00Z", estado, envio]
    if flujo:
        columnas += ",flujo"
        valores.append(flujo)
    conn.execute(
        f"INSERT INTO seguimiento_envio({columnas}) VALUES({','.join(['%s'] * len(valores))})", valores
    )


def test_una_fila_del_seguimiento_de_siempre_queda_con_flujo_seguimiento(almacen, recorrido):
    with almacen.conexion() as conn:
        fila(conn, recorrido, nuevo_id(), 0)
        f = conn.execute("SELECT * FROM seguimiento_envio").fetchone()
    assert f["flujo"] == "seguimiento" and f["base_en"] is None and f["prueba"] is False


def test_la_clave_unica_incluye_el_flujo(almacen, recorrido):
    ancla = nuevo_id()
    with almacen.conexion() as conn:
        fila(conn, recorrido, ancla, 0)
        fila(conn, recorrido, ancla, 0, flujo="gracias")  # otro flujo, mismo paso y ancla: cabe
    with pytest.raises(psycopg.errors.UniqueViolation), almacen.conexion() as conn:
        fila(conn, recorrido, ancla, 0)
    with pytest.raises(psycopg.errors.UniqueViolation), almacen.conexion() as conn:
        fila(conn, recorrido, ancla, 0, flujo="gracias")


def test_un_flujo_admite_hasta_el_paso_nueve_y_el_estado_evaluado(almacen, recorrido):
    with almacen.conexion() as conn:
        fila(conn, recorrido, nuevo_id(), 9, flujo="gracias", estado="EVALUADO")
    with pytest.raises(psycopg.errors.CheckViolation), almacen.conexion() as conn:
        fila(conn, recorrido, nuevo_id(), 10, flujo="gracias")
    with pytest.raises(psycopg.errors.CheckViolation), almacen.conexion() as conn:
        fila(conn, recorrido, nuevo_id(), 0, estado="INVENTADO")


def test_enviado_sin_envio_sigue_rechazado(almacen, recorrido):
    with pytest.raises(psycopg.errors.CheckViolation), almacen.conexion() as conn:
        fila(conn, recorrido, nuevo_id(), 0, flujo="gracias", estado="ENVIADO")
