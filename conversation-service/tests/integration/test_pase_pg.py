"""B-01 (spec 042, FR-01, FR-06): el pase a una persona se abre, se atiende y se cierra, una vez."""

import pytest
from conftest import entrada

from renaser_conversacion.dominio.atencion import Atencion
from renaser_conversacion.dominio.contratos import ComandoAtencion
from renaser_conversacion.dominio.modelos import Propuesta, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.pases import pases as pases_pg
from renaser_conversacion.workers.cola import Cola


@pytest.fixture
def operador(almacen, cuenta):
    return Autenticacion(almacen).alta_operador(
        cuenta["ambito"],
        "rosa-operadora",
        "solo-prueba-12345678",
        ["chat:read", "chat:assign", "chat:send"],
        [cuenta["id"]],
    )


def pases(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM pase_humano ORDER BY abierto_en").fetchall()


def conversacion(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM conversacion ORDER BY created_at DESC LIMIT 1").fetchone()


def derivar(almacen, texto="Quiero hablar con alguien", message_id="m1", motivo="menu_pide_persona"):
    almacen.ingresar([entrada(message_id=message_id, texto=texto)])
    cola = Cola(almacen)
    turno = cola.tomar()
    assert cola.completar(
        turno, Propuesta(respuesta="Te paso con alguien.", derivar=True, motivo=motivo), "fake"
    )
    return turno


def comando(almacen, operador, accion):
    c = conversacion(almacen)
    return Atencion(almacen).comando(
        operador, c["id"], ComandoAtencion(action=accion, expected_revision=c["revision"]), str(nuevo_id())
    )


def test_un_derivar_abre_un_pase_con_motivo_y_tres_lineas(almacen, cuenta):
    derivar(almacen)
    [pase] = pases(almacen)
    assert (pase["estado"], pase["origen"], pase["motivo"]) == ("ABIERTO", "BOT", "menu_pide_persona")
    lineas = pase["resumen"].split("\n")
    assert len(lineas) == 3 and "Quiero hablar con alguien" in lineas[1]


def test_un_segundo_derivar_actualiza_el_pase_sin_reiniciar_el_reloj(almacen, cuenta):
    derivar(almacen)
    [antes] = pases(almacen)
    with almacen.conexion() as conn:
        pases_pg().abrir(
            conn, conversacion(almacen), motivo="accion_reclamo", ultimo="Es urgente", marca=None
        )
    [despues] = pases(almacen)
    assert despues["id"] == antes["id"] and despues["abierto_en"] == antes["abierto_en"]
    assert despues["motivo"] == "reclamo" and "Es urgente" in despues["resumen"]


def test_tomar_marca_atendido_y_cerrar_o_devolver_marcan_cerrado(almacen, cuenta, operador):
    derivar(almacen)
    comando(almacen, operador, "TOMAR")
    [pase] = pases(almacen)
    assert pase["estado"] == "ATENDIDO" and pase["resuelto_por"] == str(operador["id"])
    comando(almacen, operador, "DEVOLVER")
    assert [p["estado"] for p in pases(almacen)] == ["CERRADO"]


def test_reabrir_la_conversacion_crea_un_pase_nuevo(almacen, cuenta, operador):
    derivar(almacen)
    comando(almacen, operador, "TOMAR")
    comando(almacen, operador, "DEVOLVER")
    derivar(almacen, message_id="m2")
    assert [p["estado"] for p in pases(almacen)] == ["CERRADO", "ABIERTO"]


def test_devolver_sin_atender_cierra_el_pase(almacen, cuenta):
    derivar(almacen)
    almacen.ingresar([entrada(message_id="m2", texto="¿Hay alguien?")])
    with almacen.conexion() as conn:
        conn.execute("UPDATE envio SET estado='ACEPTADO',revision=revision+1")
        conn.execute("ALTER TABLE mensaje DISABLE TRIGGER revision_creciente")
        conn.execute("UPDATE mensaje SET created_at=now()-interval '2 hours' WHERE direccion='SALIENTE'")
    assert Cola(almacen).devolver_sin_atender(30) == 1
    assert [p["estado"] for p in pases(almacen)] == ["CERRADO"]


def test_eliminar_a_la_persona_borra_su_pase_sus_alertas_y_sus_capturas(almacen, cuenta):
    from renaser_conversacion.workers.retencion import Retencion

    derivar(almacen)
    c = conversacion(almacen)
    with almacen.conexion() as conn:
        [pase] = conn.execute("SELECT id FROM pase_humano").fetchall()
        conn.execute(
            """INSERT INTO alerta_pase(id,pase_id,nivel,responsable_nombre,estado,programada_para)
            VALUES(%s,%s,1,'Ana','PROGRAMADA',now())""",
            (nuevo_id(), pase["id"]),
        )
        mensaje = conn.execute("SELECT id FROM mensaje LIMIT 1").fetchone()
        conn.execute(
            """INSERT INTO pago_captura_revision(id,ambito,cuenta_id,conversacion_id,mensaje_id)
            VALUES(%s,%s,%s,%s,%s)""",
            (nuevo_id(), c["ambito"], c["cuenta_id"], c["id"], mensaje["id"]),
        )
    Retencion(almacen).eliminar_sujeto(cuenta["ambito"], "51999999001", "administrador-prueba")
    with almacen.conexion() as conn:
        for tabla in ("pase_humano", "alerta_pase", "pago_captura_revision", "conversacion"):
            assert conn.execute(f"SELECT count(*) AS n FROM {tabla}").fetchone()["n"] == 0, tabla
