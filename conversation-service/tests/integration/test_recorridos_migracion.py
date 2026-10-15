"""T003: la migración 019 impone las reglas del modelo de recorridos."""

from uuid import uuid4

import psycopg
import pytest
from conftest import entrada
from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.modelos import nuevo_id

DEFINICION = {"tipo": "GRATUITO", "inicio": "a", "pasos": []}


def _version(conn, campana, numero=1, vigente=False):
    conn.execute(
        """INSERT INTO recorrido_version(campana_id,version,ambito,codigo,tipo,huella,definicion,vigente)
        VALUES(%s,%s,'renaser-demo','abcd2345','GRATUITO','h',%s,%s)""",
        (campana, numero, Jsonb(DEFINICION), vigente),
    )


def _recorrido(conn, convo, campana, version=1, abierto=True):
    rid = nuevo_id()
    conn.execute(
        """INSERT INTO recorrido(id,ambito,conversacion_id,campana_id,version,paso,estado_canonico,
        abierto,motivo_cierre) VALUES(%s,'renaser-demo',%s,%s,%s,'a','INTERES',%s,%s)""",
        (rid, convo, campana, version, abierto, None if abierto else "TERMINADO"),
    )
    return rid


@pytest.fixture
def convo(almacen, cuenta):
    almacen.ingresar([entrada("m1", "hola")])
    with almacen.conexion() as conn:
        return conn.execute("SELECT id FROM conversacion").fetchone()["id"]


def test_un_solo_recorrido_abierto_por_conversacion(almacen, convo):
    a, b = uuid4(), uuid4()
    with almacen.conexion() as conn:
        _version(conn, a)
        _version(conn, b)
        _recorrido(conn, convo, a)
    with pytest.raises(psycopg.errors.UniqueViolation), almacen.conexion() as conn:
        _recorrido(conn, convo, b)
    with almacen.conexion() as conn:  # cerrado el primero, el segundo sí entra
        conn.execute(
            "UPDATE recorrido SET abierto=false,motivo_cierre='CAMBIO_DE_CAMPANA',revision=revision+1 "
            "WHERE campana_id=%s",
            (a,),
        )
        _recorrido(conn, convo, b)


def test_unico_por_conversacion_y_campana(almacen, convo):
    a = uuid4()
    with almacen.conexion() as conn:
        _version(conn, a)
        _recorrido(conn, convo, a, abierto=False)
    with pytest.raises(psycopg.errors.UniqueViolation), almacen.conexion() as conn:
        _recorrido(conn, convo, a, abierto=False)


def test_estado_y_motivo_se_validan(almacen, convo):
    a = uuid4()
    with almacen.conexion() as conn:
        _version(conn, a)
    with pytest.raises(psycopg.errors.CheckViolation), almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO recorrido(id,ambito,conversacion_id,campana_id,version,paso,estado_canonico)
            VALUES(%s,'renaser-demo',%s,%s,1,'a','INVENTADO')""",
            (nuevo_id(), convo, a),
        )
    with pytest.raises(psycopg.errors.CheckViolation), almacen.conexion() as conn:  # cerrado sin motivo
        conn.execute(
            """INSERT INTO recorrido(id,ambito,conversacion_id,campana_id,version,paso,estado_canonico,
            abierto) VALUES(%s,'renaser-demo',%s,%s,1,'a','INTERES',false)""",
            (nuevo_id(), convo, a),
        )


def test_la_definicion_de_una_version_no_cambia_pero_la_vigencia_si(almacen):
    a = uuid4()
    with almacen.conexion() as conn:
        _version(conn, a)
    with pytest.raises(psycopg.errors.RaiseException), almacen.conexion() as conn:
        conn.execute(
            "UPDATE recorrido_version SET definicion=%s WHERE campana_id=%s",
            (Jsonb({"tipo": "PAGADO", "inicio": "x", "pasos": []}), a),
        )
    with almacen.conexion() as conn:
        conn.execute("UPDATE recorrido_version SET vigente=true WHERE campana_id=%s", (a,))
    with pytest.raises(psycopg.errors.RaiseException), almacen.conexion() as conn:
        conn.execute("DELETE FROM recorrido_version WHERE campana_id=%s", (a,))  # vigente: no se borra
    with almacen.conexion() as conn:
        conn.execute("UPDATE recorrido_version SET vigente=false WHERE campana_id=%s", (a,))
        conn.execute("DELETE FROM recorrido_version WHERE campana_id=%s", (a,))


def test_una_sola_version_vigente_por_campana(almacen):
    a = uuid4()
    with almacen.conexion() as conn:
        _version(conn, a, 1, vigente=True)
    with pytest.raises(psycopg.errors.UniqueViolation), almacen.conexion() as conn:
        _version(conn, a, 2, vigente=True)


def test_eventos_de_solo_insercion_y_se_van_con_la_conversacion(almacen, convo):
    a = uuid4()
    with almacen.conexion() as conn:
        _version(conn, a)
        rid = _recorrido(conn, convo, a)
        conn.execute(
            "INSERT INTO recorrido_evento(id,ambito,recorrido_id,secuencia,tipo,a) "
            "VALUES(%s,'renaser-demo',%s,1,'ABIERTO','a')",
            (nuevo_id(), rid),
        )
    with pytest.raises(psycopg.errors.RaiseException), almacen.conexion() as conn:
        conn.execute("UPDATE recorrido_evento SET a='b'")
    with pytest.raises(psycopg.errors.UniqueViolation), almacen.conexion() as conn:
        conn.execute(
            "INSERT INTO recorrido_evento(id,ambito,recorrido_id,secuencia,tipo) "
            "VALUES(%s,'renaser-demo',%s,1,'PASO')",
            (nuevo_id(), rid),
        )
    # La retención borra la conversación: el recorrido y sus eventos se van con ella.
    with almacen.conexion() as conn:
        conn.execute("DELETE FROM inbox")
        conn.execute("DELETE FROM mensaje")
        conn.execute("DELETE FROM conversacion WHERE id=%s", (convo,))
        assert conn.execute("SELECT count(*) AS n FROM recorrido_evento").fetchone()["n"] == 0


def test_calendario_trae_los_valores_por_defecto_y_los_checks(almacen, cuenta):
    with almacen.conexion() as conn:
        conn.execute("INSERT INTO calendario_contacto(cuenta_id) VALUES(%s)", (cuenta["id"],))
        fila = conn.execute("SELECT * FROM calendario_contacto").fetchone()
    assert (fila["zona"], str(fila["hora_inicio"]), str(fila["hora_fin"])) == (
        "America/Lima",
        "08:00:00",
        "20:00:00",
    )
    assert (fila["tope_comercial_dia"], fila["tope_comercial_semana"], fila["tope_transaccional_dia"]) == (
        1,
        3,
        3,
    )
    with pytest.raises(psycopg.errors.CheckViolation), almacen.conexion() as conn:
        conn.execute("UPDATE calendario_contacto SET hora_inicio='21:00',revision=revision+1")
    with pytest.raises(psycopg.errors.CheckViolation), almacen.conexion() as conn:
        conn.execute("UPDATE calendario_contacto SET tope_comercial_dia=-1,revision=revision+1")


def test_decisiones_del_calendario_son_de_solo_insercion(almacen, cuenta):
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO calendario_decision(id,cuenta_id,interlocutor,clase,decision,motivo)
            VALUES(%s,%s,'51999999001','COMERCIAL','SUPRIMIDO','calendario_tope_persona')""",
            (nuevo_id(), cuenta["id"]),
        )
    with pytest.raises(psycopg.errors.RaiseException), almacen.conexion() as conn:
        conn.execute("UPDATE calendario_decision SET motivo='otro'")
    with pytest.raises(psycopg.errors.CheckViolation), almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO calendario_decision(id,cuenta_id,interlocutor,clase,decision)
            VALUES(%s,%s,'51999999001','OTRA','PERMITIDO')""",
            (nuevo_id(), cuenta["id"]),
        )
