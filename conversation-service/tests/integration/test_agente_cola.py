"""B-08 (spec 041): espera por número, trabajador propio y respaldo del worker general."""

from concurrent.futures import ThreadPoolExecutor

from conftest import entrada

from renaser_conversacion.workers.cola import Cola


def con_agente(almacen, cuenta, encendido=True, espera=8, modo="falso"):
    almacen.settings = almacen.settings.model_copy(update={"agente_modo": modo, "lease_seconds": 60})
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE cuenta_canal SET agente_ia=%s,agente_espera_s=%s,revision=revision+1 WHERE id=%s",
            (encendido, espera, cuenta["id"]),
        )


def envejecer(almacen, segundos):
    """Hace que los mensajes hayan llegado hace `segundos` (la espera se mide desde el último)."""
    with almacen.conexion() as conn:
        conn.execute("ALTER TABLE mensaje DISABLE TRIGGER revision_creciente")
        conn.execute("UPDATE mensaje SET created_at=now()-(%s * interval '1 second')", (segundos,))
        conn.execute("ALTER TABLE mensaje ENABLE TRIGGER revision_creciente")


def escribir(almacen, n, prefijo="m"):
    for i in range(n):
        almacen.ingresar([entrada(f"{prefijo}{i}", f"mensaje {i}")])


def test_tres_mensajes_en_cinco_segundos_son_un_solo_turno_con_las_tres_entradas(almacen, cuenta):
    con_agente(almacen, cuenta)
    cola = Cola(almacen)
    escribir(almacen, 3)
    assert cola.tomar("agente") is None  # todavía no pasaron los 8 s
    envejecer(almacen, 5)
    assert cola.tomar("agente") is None
    envejecer(almacen, 9)
    turno = cola.tomar("agente")
    assert [e["texto"] for e in turno["entradas"]] == ["mensaje 0", "mensaje 1", "mensaje 2"]
    assert turno["cuenta_agente_ia"] is True and turno["modo_respaldo"] is False
    assert cola.tomar("agente") is None  # nadie más toma la misma conversación (lease)


def test_la_espera_es_la_del_numero(almacen, cuenta):
    con_agente(almacen, cuenta, espera=3)
    escribir(almacen, 1)
    envejecer(almacen, 4)
    assert Cola(almacen).tomar("agente") is not None


def test_el_worker_general_no_toma_los_numeros_del_agente_hasta_espera_mas_40(almacen, cuenta):
    con_agente(almacen, cuenta)
    cola = Cola(almacen)
    escribir(almacen, 1)
    envejecer(almacen, 30)
    assert cola.tomar("general") is None
    envejecer(almacen, 49)
    turno = cola.tomar("general")
    assert turno is not None and turno["modo_respaldo"] is True


def test_un_numero_sin_agente_conserva_la_espera_de_siempre(almacen, cuenta):
    con_agente(almacen, cuenta, encendido=False)
    cola = Cola(almacen)
    escribir(almacen, 1)
    assert cola.tomar("agente") is None
    turno = cola.tomar("general")  # burst_seconds=0 en las pruebas: sin esperar los 8 s
    assert turno is not None and turno["modo_respaldo"] is False


def test_con_el_modo_global_apagado_todo_es_del_worker_general_como_hoy(almacen, cuenta):
    con_agente(almacen, cuenta, encendido=True, modo="apagado")
    cola = Cola(almacen)
    escribir(almacen, 1)
    assert cola.tomar("agente") is None
    turno = cola.tomar("general")
    assert turno is not None and turno["modo_respaldo"] is False


def test_varias_tareas_del_agente_no_toman_la_misma_conversacion(almacen, cuenta):
    con_agente(almacen, cuenta)
    escribir(almacen, 2)
    envejecer(almacen, 20)
    cola = Cola(almacen)
    with ThreadPoolExecutor(max_workers=6) as pool:
        turnos = [t for t in pool.map(lambda _: cola.tomar("agente"), range(12)) if t]
    assert len(turnos) == 1


def test_las_pausas_entre_burbujas_son_las_del_ajuste(almacen, cuenta):
    from types import SimpleNamespace

    con_agente(almacen, cuenta)
    almacen.settings = almacen.settings.model_copy(update={"agente_pausa_min_s": 9, "agente_pausa_max_s": 9})
    propuesta = SimpleNamespace(burbujas=["Hola", "¿Cómo estás?"], contenido_final=None)
    horas = [h for _, h in Cola(almacen)._salidas(propuesta, False)]
    assert (horas[1] - horas[0]).total_seconds() == 9
