"""La migración 044 indexa auditoria por (ambito, entidad, created_at DESC) para «el último evento de la
conversación» (recordatorios_ex._estado_del_pase y la ventana de atención)."""


def test_la_migracion_044_esta_y_sigue_a_la_043(almacen):
    with almacen.conexion() as conn:
        versiones = [
            r["version"] for r in conn.execute("SELECT version FROM schema_migrations ORDER BY version")
        ]
    assert "044_indice_auditoria_entidad.sql" in versiones
    assert versiones.index("044_indice_auditoria_entidad.sql") == (
        versiones.index("043_conversacion_iniciada_por.sql") + 1
    )


def test_auditoria_tiene_el_indice_por_entidad(almacen):
    with almacen.conexion() as conn:
        fila = conn.execute(
            """SELECT pg_get_indexdef(i.indexrelid) AS definicion, i.indisvalid AS valido
            FROM pg_index i JOIN pg_class c ON c.oid=i.indexrelid
            WHERE c.relname='auditoria_entidad_idx' AND c.relnamespace=current_schema()::regnamespace"""
        ).fetchone()
    assert fila and fila["valido"]
    assert "(ambito, entidad, created_at DESC)" in fila["definicion"]


def test_el_ultimo_evento_de_una_conversacion_usa_el_indice(almacen):
    with almacen.conexion() as conn:
        # Con la tabla casi vacía el planificador prefiere el seq scan: se quita para ver que el índice sirve.
        conn.execute("SET LOCAL enable_seqscan = off")
        plan = "\n".join(
            r["QUERY PLAN"]
            for r in conn.execute(
                """EXPLAIN SELECT accion,created_at FROM auditoria WHERE ambito=%s AND entidad=%s
                AND accion IN ('atencion:tomar','atencion:devolver','atencion:cerrar')
                ORDER BY created_at DESC LIMIT 1""",
                ("renaser-demo", "x"),
            )
        )
    assert "auditoria_entidad_idx" in plan
    assert "Sort" not in plan
