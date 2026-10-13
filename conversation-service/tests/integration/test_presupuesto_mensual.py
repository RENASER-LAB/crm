from decimal import Decimal

from renaser_conversacion.dominio.modelos import nuevo_id
from renaser_conversacion.dominio.presupuesto import Presupuestos


def test_asegurar_mes_crea_el_presupuesto_una_sola_vez(almacen, cuenta):
    presupuestos = Presupuestos(almacen)
    assert presupuestos.asegurar_mes(Decimal("10")) == 1
    # Repetirlo (cada minuto en el worker) no crea otro ni reinicia el gasto.
    assert presupuestos.asegurar_mes(Decimal("10")) == 0
    with almacen.conexion() as conn:
        fila = conn.execute("SELECT limite_costo, configurado_por FROM presupuesto").fetchone()
    assert fila["limite_costo"] == Decimal("10") and fila["configurado_por"] == "worker:mensual"


def test_pendiente_sin_atender_vuelve_al_bot_cuando_la_persona_vuelve_a_escribir(almacen, cuenta):
    from conftest import entrada

    from renaser_conversacion.workers.cola import Cola

    almacen.ingresar([entrada("d1", "quiero hablar con alguien")])
    with almacen.conexion() as conn:
        c = conn.execute("SELECT id FROM conversacion").fetchone()
        conn.execute(
            """INSERT INTO mensaje(id,ambito,cuenta_id,conversacion_id,secuencia,direccion,tipo,texto,
            contenido,payload_hash,occurred_at,created_at)
            SELECT %s,ambito,cuenta_id,id,secuencia+1,'SALIENTE','text','Ya le aviso al equipo',
            '{"type":"text","body":"x"}','0',now(),now()-interval '20 minutes'
            FROM conversacion WHERE id=%s""",
            (nuevo_id(), c["id"]),
        )
        conn.execute(
            """UPDATE conversacion SET atencion='PENDIENTE_HUMANO', secuencia=secuencia+1,
            revision=revision+1 WHERE id=%s""",
            (c["id"],),
        )
    cola = Cola(almacen)
    # La persona escribió (entrada sin procesar) y pasaron 20 min sin que nadie la tome: vuelve al bot.
    assert cola.devolver_sin_atender(10) == 1
    with almacen.conexion() as conn:
        assert conn.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "AUTOMATICA"
    # Con el plazo aún por cumplirse no se toca.
    assert cola.devolver_sin_atender(60) == 0
