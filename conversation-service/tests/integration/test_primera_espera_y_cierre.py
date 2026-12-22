"""Incidente I-008 (22 dic 2026): en el 969 el bot contestaba 1 s después del saludo automático del celular.

Un número puede esperar antes de la primera respuesta de un chat nuevo y cerrar esa primera respuesta con un
mensaje amable. Con los valores por defecto (0 y sin cierre) nada cambia.
"""

from conftest import entrada
from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.modelos import Propuesta, nuevo_id
from renaser_conversacion.workers.cola import Cola

CIERRE = "Estamos aquí para ayudarte 🤗 Cualquier duda, escríbenos por aquí 💛"


def ajustar(almacen, cuenta, espera=180, cierre=CIERRE):
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE cuenta_canal SET primera_espera_s=%s,cierre=%s,revision=revision+1 WHERE id=%s",
            (espera, cierre, cuenta["id"]),
        )


def envejecer(almacen, segundos):
    """Los mensajes de la persona llegaron hace `segundos`."""
    with almacen.conexion() as conn:
        conn.execute("ALTER TABLE mensaje DISABLE TRIGGER revision_creciente")
        conn.execute(
            "UPDATE mensaje SET created_at=now()-(%s * interval '1 second') WHERE direccion='ENTRANTE'",
            (segundos,),
        )
        conn.execute("ALTER TABLE mensaje ENABLE TRIGGER revision_creciente")


def salientes(almacen):
    with almacen.conexion() as conn:
        return conn.execute(
            """SELECT m.texto, e.no_antes_de FROM mensaje m JOIN envio e ON e.mensaje_id=m.id
            WHERE m.direccion='SALIENTE' ORDER BY m.secuencia"""
        ).fetchall()


def contestar(cola, turno, texto="Cada compra trae 2 entradas (2x1).", derivar=False):
    assert cola.completar(turno, Propuesta(respuesta=texto, derivar=derivar, motivo="prueba"), "prueba")


def test_un_chat_nuevo_espera_los_3_minutos_desde_el_primer_mensaje(almacen, cuenta):
    ajustar(almacen, cuenta)
    cola = Cola(almacen)
    almacen.ingresar([entrada("m1", "¡Hola! Completé el formulario")])
    assert cola.tomar() is None
    envejecer(almacen, 170)
    assert cola.tomar() is None
    envejecer(almacen, 181)
    turno = cola.tomar()
    assert turno is not None and turno["primera_respuesta"] is True


def test_lo_que_escribe_mientras_espera_se_contesta_junto(almacen, cuenta):
    ajustar(almacen, cuenta)
    almacen.ingresar([entrada("m1", "Buenos días")])
    almacen.ingresar([entrada("m2", "¡Hola! Completé el formulario")])
    envejecer(almacen, 181)
    turno = Cola(almacen).tomar()
    assert [e["texto"] for e in turno["entradas"]] == ["Buenos días", "¡Hola! Completé el formulario"]


def test_el_saludo_automatico_del_celular_no_cuenta_como_respuesta_del_bot(almacen, cuenta):
    ajustar(almacen, cuenta)
    almacen.ingresar([entrada("m1", "Buenos días")])
    with almacen.conexion() as conn:
        conv = conn.execute("SELECT id,ambito,cuenta_id,secuencia FROM conversacion").fetchone()
        contenido = {"type": "text", "body": "✨ ¿Y si tus mayores adversidades…?", "eco": True}
        conn.execute(
            """INSERT INTO mensaje(id,ambito,cuenta_id,conversacion_id,secuencia,direccion,tipo,texto,
            contenido,payload_hash,occurred_at) VALUES(%s,%s,%s,%s,%s,'SALIENTE','text',%s,%s,'eco',now())""",
            (
                nuevo_id(),
                conv["ambito"],
                conv["cuenta_id"],
                conv["id"],
                conv["secuencia"] + 1,
                contenido["body"],
                Jsonb(contenido),
            ),
        )
        conn.execute("UPDATE conversacion SET secuencia=secuencia+1,revision=revision+1 WHERE id=%s", (conv["id"],))
    assert Cola(almacen).tomar() is None  # sigue esperando: el bot todavía no contestó


def test_la_primera_respuesta_lleva_el_cierre_unos_segundos_despues(almacen, cuenta):
    ajustar(almacen, cuenta)
    cola = Cola(almacen)
    almacen.ingresar([entrada("m1", "¡Hola! Completé el formulario")])
    envejecer(almacen, 181)
    contestar(cola, cola.tomar())
    primera, cierre = salientes(almacen)
    assert primera["texto"] == "Cada compra trae 2 entradas (2x1)." and primera["no_antes_de"] is None
    assert cierre["texto"] == CIERRE and cierre["no_antes_de"] is not None


def test_despues_de_la_primera_respuesta_no_espera_ni_repite_el_cierre(almacen, cuenta):
    ajustar(almacen, cuenta)
    cola = Cola(almacen)
    almacen.ingresar([entrada("m1", "Hola")])
    envejecer(almacen, 181)
    contestar(cola, cola.tomar())
    almacen.ingresar([entrada("m2", "¿Y la VIP?")])
    turno = cola.tomar()  # sin esperar los 3 minutos
    assert turno is not None and turno["primera_respuesta"] is False
    contestar(cola, turno, "La VIP incluye el almuerzo.")
    assert [s["texto"] for s in salientes(almacen)].count(CIERRE) == 1


def test_si_pasa_a_una_persona_no_lleva_cierre(almacen, cuenta):
    ajustar(almacen, cuenta)
    cola = Cola(almacen)
    almacen.ingresar([entrada("m1", "Quiero hablar con alguien")])
    envejecer(almacen, 181)
    contestar(cola, cola.tomar(), "Ya le aviso al equipo.", derivar=True)
    assert [s["texto"] for s in salientes(almacen)] == ["Ya le aviso al equipo."]


def test_sin_ajustes_el_numero_responde_como_siempre(almacen, cuenta):
    cola = Cola(almacen)
    almacen.ingresar([entrada("m1", "Hola")])
    turno = cola.tomar()  # burst_seconds=0 en las pruebas
    assert turno is not None
    contestar(cola, turno)
    assert len(salientes(almacen)) == 1
