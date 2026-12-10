"""B-01 (spec 041): la migración 038 agrega el agente con IA sin tocar lo que ya había."""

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


def accion(conn, cuenta, cid, herramienta="calificar", clave="c:1:1", orden=1):
    conn.execute(
        """INSERT INTO agente_accion(id,ambito,cuenta_id,conversacion_id,turno,orden,herramienta,estado,
        idempotency_key) VALUES(%s,%s,%s,%s,1,%s,%s,'EJECUTADA',%s)""",
        (nuevo_id(), cuenta["ambito"], cuenta["id"], cid, orden, herramienta, clave),
    )


def test_los_numeros_existentes_quedan_con_el_agente_apagado(almacen, cuenta):
    with almacen.conexion() as conn:
        fila = conn.execute(
            """SELECT agente_ia,agente_espera_s,agente_tope_dia,agente_instrucciones
            FROM cuenta_canal WHERE id=%s""",
            (cuenta["id"],),
        ).fetchone()
    assert fila == {
        "agente_ia": False,
        "agente_espera_s": 8,
        "agente_tope_dia": 20,
        "agente_instrucciones": None,
    }


def test_los_rangos_de_espera_tope_e_instrucciones(almacen, cuenta):
    for columna, valor in (
        ("agente_espera_s", 2),
        ("agente_espera_s", 16),
        ("agente_tope_dia", 0),
        ("agente_tope_dia", 101),
        ("agente_instrucciones", "x" * 3001),
    ):
        with pytest.raises(psycopg.errors.CheckViolation), almacen.conexion() as conn:
            conn.execute(
                f"UPDATE cuenta_canal SET {columna}=%s,revision=revision+1 WHERE id=%s", (valor, cuenta["id"])
            )


def test_el_envio_existente_no_tiene_hora_de_salida(almacen, cuenta):
    with almacen.conexion() as conn:
        columna = conn.execute(
            """SELECT is_nullable,column_default FROM information_schema.columns
            WHERE table_schema=current_schema() AND table_name='envio' AND column_name='no_antes_de'"""
        ).fetchone()
    assert columna == {"is_nullable": "YES", "column_default": None}


def test_la_misma_accion_no_se_repite(almacen, cuenta):
    cid = conversacion(almacen, cuenta)
    with almacen.conexion() as conn:
        accion(conn, cuenta, cid)
    with pytest.raises(psycopg.errors.UniqueViolation), almacen.conexion() as conn:
        accion(conn, cuenta, cid)


def test_una_herramienta_undecima_se_rechaza(almacen, cuenta):
    cid = conversacion(almacen, cuenta)
    with pytest.raises(psycopg.errors.CheckViolation), almacen.conexion() as conn:
        accion(conn, cuenta, cid, herramienta="borrar_todo", clave="c:2:1")


def test_las_diez_herramientas_y_la_desconocida_se_registran(almacen, cuenta):
    cid = conversacion(almacen, cuenta)
    nombres = (
        "inscribir ofrecer_vip enviar_datos_pago registrar_captura enviar_grupo calificar cambiar_etapa "
        "pasar_a_humano agendar_cita detener_mensajes desconocida"
    ).split()
    with almacen.conexion() as conn:
        for i, nombre in enumerate(nombres, 1):
            accion(conn, cuenta, cid, nombre, f"c:3:{i}", min(i, 10))


def test_la_oferta_de_vip_es_una_por_persona_y_evento(almacen, cuenta):
    insertar = (
        "INSERT INTO agente_vip_ofrecido(ambito,interlocutor,evento_ref) VALUES(%s,'51999999001','evento-1')"
    )
    with almacen.conexion() as conn:
        conn.execute(insertar, (cuenta["ambito"],))
    with pytest.raises(psycopg.errors.UniqueViolation), almacen.conexion() as conn:
        conn.execute(insertar, (cuenta["ambito"],))
    with almacen.conexion() as conn:  # otro evento sí
        conn.execute(
            """INSERT INTO agente_vip_ofrecido(ambito,interlocutor,evento_ref)
            VALUES(%s,'51999999001','evento-2')""",
            (cuenta["ambito"],),
        )


def test_la_medicion_acepta_solo_resultados_conocidos(almacen, cuenta):
    cid = conversacion(almacen, cuenta)
    insertar = """INSERT INTO agente_medicion(id,ambito,cuenta_id,conversacion_id,turno,resultado)
        VALUES(%s,%s,%s,%s,1,%s)"""
    with almacen.conexion() as conn:
        for resultado in ("MODELO", "RESPALDO", "DESCARTADO"):
            conn.execute(insertar, (nuevo_id(), cuenta["ambito"], cuenta["id"], cid, resultado))
    with pytest.raises(psycopg.errors.CheckViolation), almacen.conexion() as conn:
        conn.execute(insertar, (nuevo_id(), cuenta["ambito"], cuenta["id"], cid, "OTRO"))
