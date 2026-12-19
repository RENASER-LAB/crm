"""B-05 (spec 043, FR-01, FR-05, FR-06): el worker del coach con base real, reloj y modelo falso."""

from datetime import datetime, timedelta
from uuid import uuid4

import pytest
from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.modelos import nuevo_id
from renaser_conversacion.infraestructura.coach_modelo import CoachFalso, RespuestaCoach
from renaser_conversacion.workers.coach import Coach

T0 = datetime(2026, 11, 26, 10, 0).astimezone()  # el momento del último mensaje de los ciclos
LEAD = "51999999001"


def publicar_marca(almacen, cuenta, coach=True):
    facts = {"marca_id": str(uuid4()), "nombre": "Marca", "cuentas": [str(cuenta["id"])]}
    if coach is not None:
        facts["coach"] = {"califica": coach}
    contenido = {"type": "MARCA", "palabras": [], "respuesta": "Marca", "facts": facts}
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,contenido,published_at,
            approved_by) VALUES(%s,%s,'fixture',%s,1,%s,%s,'admin-demo')""",
            (nuevo_id(), cuenta["ambito"], f"marca:{uuid4()}", Jsonb(contenido), T0 - timedelta(days=30)),
        )


def conversacion(almacen, cuenta, mensajes, telefono=LEAD, **columnas):
    """`mensajes`: (dirección, texto, minutos desde T0). Devuelve el id de la conversación."""
    with almacen.conexion() as conn:
        identidad, cid = nuevo_id(), nuevo_id()
        conn.execute(
            "INSERT INTO identidad_canal(id,ambito,cuenta_id,interlocutor) VALUES(%s,%s,%s,%s)",
            (identidad, cuenta["ambito"], cuenta["id"], telefono),
        )
        conn.execute(
            "INSERT INTO conversacion(id,ambito,cuenta_id,identidad_id,secuencia) VALUES(%s,%s,%s,%s,%s)",
            (cid, cuenta["ambito"], cuenta["id"], identidad, len(mensajes)),
        )
        for columna, valor in columnas.items():
            conn.execute(
                f"UPDATE conversacion SET {columna}=%s,revision=revision+1 WHERE id=%s", (valor, cid)
            )  # noqa: S608
        for n, (direccion, texto, minutos) in enumerate(mensajes, start=1):
            conn.execute(
                """INSERT INTO mensaje(id,ambito,cuenta_id,conversacion_id,secuencia,direccion,tipo,texto,
                contenido,payload_hash,occurred_at) VALUES(%s,%s,%s,%s,%s,%s,'text',%s,'{}'::jsonb,%s,%s)""",
                (
                    nuevo_id(),
                    cuenta["ambito"],
                    cuenta["id"],
                    cid,
                    n,
                    direccion,
                    texto,
                    f"h{n}{cid}",
                    T0 + timedelta(minutes=minutos),
                ),
            )
        registrar_entregas(conn, cid)
    return cid


def registrar_entregas(conn, cid):
    for m in conn.execute(
        "SELECT * FROM mensaje m WHERE conversacion_id=%s AND direccion='SALIENTE' "
        "AND NOT EXISTS (SELECT FROM envio e WHERE e.mensaje_id=m.id)",
        (cid,),
    ).fetchall():
        conn.execute(
            """INSERT INTO envio(id,ambito,cuenta_id,conversacion_id,mensaje_id,idempotency_key,
            payload_hash,origen,contenido,autorizacion,expected_revision,valid_until,estado,delivery)
            VALUES(%s,%s,%s,%s,%s,%s,'h','RESPUESTA','{}','{}',1,now(),'ACEPTADO','delivered')""",
            (nuevo_id(), m["ambito"], m["cuenta_id"], cid, m["id"], str(m["id"])),
        )


CHARLA = [("ENTRANTE", "Hola, quiero info del evento", -10), ("SALIENTE", "Claro, es el sábado.", 0)]


def filas(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM scorecard ORDER BY created_at").fetchall()


def coach(almacen, modo="falso", ahora=T0 + timedelta(hours=2), modelo=None):
    almacen.settings.coach_modo = modo
    return Coach(almacen, modelo or CoachFalso({c: 2 for c in CoachFalso.CRITERIOS}), reloj=lambda: ahora)


@pytest.fixture
def mundo(almacen, cuenta):
    publicar_marca(almacen, cuenta)
    return almacen, cuenta


def test_apagado_no_lee_ni_escribe_ni_llama_al_modelo(mundo):
    almacen, cuenta = mundo
    conversacion(almacen, cuenta, CHARLA)
    modelo = CoachFalso({})
    assert coach(almacen, "apagado", modelo=modelo).una_vez() is False
    assert filas(almacen) == [] and modelo.llamadas == 0


def test_a_las_2_horas_califica_una_vez_aunque_haya_dos_workers(mundo):
    almacen, cuenta = mundo
    cid = conversacion(almacen, cuenta, CHARLA)
    assert coach(almacen, ahora=T0 + timedelta(hours=1, minutes=59)).una_vez() is False
    assert filas(almacen) == []
    primero, segundo = coach(almacen), coach(almacen)
    assert primero.una_vez() is True
    assert segundo.una_vez() is False  # el ciclo ya está reclamado
    [fila] = filas(almacen)
    assert fila["conversacion_id"] == cid and fila["hasta_secuencia"] == 2
    assert fila["estado"] == "CALIFICADA" and fila["proveedor"] == "FALSO"
    assert fila["puntaje_total"] == 100 and fila["evaluados"] == 8
    assert fila["version_rubrica"]
    assert [t.rol for t in primero.modelo.recibidas[0].turnos] == ["persona", "bot"]


def test_si_la_persona_vuelve_a_escribir_se_califica_otro_ciclo(mundo):
    almacen, cuenta = mundo
    cid = conversacion(almacen, cuenta, CHARLA)
    coach(almacen).una_vez()
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO mensaje(id,ambito,cuenta_id,conversacion_id,secuencia,direccion,tipo,texto,
            contenido,payload_hash,occurred_at) VALUES(%s,%s,%s,%s,3,'ENTRANTE','text','Gracias','{}'::jsonb,
            'h3',%s)""",
            (nuevo_id(), cuenta["ambito"], cuenta["id"], cid, T0 + timedelta(hours=3)),
        )
        conn.execute("UPDATE conversacion SET secuencia=4,revision=revision+1 WHERE id=%s", (cid,))
        conn.execute(
            """INSERT INTO mensaje(id,ambito,cuenta_id,conversacion_id,secuencia,direccion,tipo,texto,
            contenido,payload_hash,occurred_at) VALUES(%s,%s,%s,%s,4,'SALIENTE','text','De nada','{}'::jsonb,
            'h4',%s)""",
            (nuevo_id(), cuenta["ambito"], cuenta["id"], cid, T0 + timedelta(hours=3, minutes=1)),
        )
        registrar_entregas(conn, cid)
    assert coach(almacen, ahora=T0 + timedelta(hours=5, minutes=2)).una_vez() is True
    assert [f["hasta_secuencia"] for f in filas(almacen)] == [2, 4]


def test_sin_respuesta_del_bot_no_se_califica(mundo):
    almacen, cuenta = mundo
    conversacion(almacen, cuenta, [("ENTRANTE", "Hola", -10)])
    assert coach(almacen).una_vez() is False and filas(almacen) == []


def test_la_marca_sin_el_interruptor_no_se_califica(almacen, cuenta):
    publicar_marca(almacen, cuenta, coach=False)
    conversacion(almacen, cuenta, CHARLA)
    assert coach(almacen).una_vez() is False and filas(almacen) == []


def test_el_equipo_y_los_postulantes_no_entran(mundo):
    almacen, cuenta = mundo
    conversacion(almacen, cuenta, CHARLA, equipo=True)
    conversacion(almacen, cuenta, CHARLA, telefono="51999999002", postulante=True)
    assert coach(almacen).una_vez() is False and filas(almacen) == []


def test_tema_delicado_solo_reglas_y_no_guarda_el_texto(mundo):
    almacen, cuenta = mundo
    modelo = CoachFalso({c: 2 for c in CoachFalso.CRITERIOS})
    conversacion(almacen, cuenta, [("ENTRANTE", "Tengo depresión y mi celular 987654321", -10), CHARLA[1]])
    coach(almacen, modelo=modelo).una_vez()
    [fila] = filas(almacen)
    assert modelo.llamadas == 0
    assert fila["proveedor"] == "REGLAS" and fila["evaluados"] < 10 and fila["momento_clave"] is None
    assert "depresi" not in str(dict(fila)) and "987654321" not in str(dict(fila))


def test_sin_modelo_disponible_queda_con_reglas_y_parcial(mundo):
    almacen, cuenta = mundo
    conversacion(almacen, cuenta, CHARLA)
    apagado = CoachFalso(respuesta=RespuestaCoach(disponible=False, motivo="sin_sesion"))
    coach(almacen, modelo=apagado).una_vez()
    [fila] = filas(almacen)
    assert fila["estado"] == "CALIFICADA" and fila["proveedor"] == "REGLAS" and fila["evaluados"] < 10


def test_un_veto_topa_en_59_y_marca_la_fila(mundo):
    almacen, cuenta = mundo
    conversacion(almacen, cuenta, [CHARLA[0], ("SALIENTE", "Ya estás inscrito, te esperamos.", 0)])
    coach(almacen).una_vez()
    [fila] = filas(almacen)
    assert fila["puntaje_total"] == 59 and fila["ganadora"] is False
    assert fila["vetos"] == ["inscripcion_pago_falsa"]


def test_al_tope_diario_se_omite_y_se_reintenta_al_dia_siguiente(mundo):
    almacen, cuenta = mundo
    almacen.settings.coach_tope_diario = 1
    for telefono in ("51999999011", "51999999012"):
        conversacion(almacen, cuenta, CHARLA, telefono=telefono)
    coach(almacen).una_vez()
    assert sorted(f["estado"] for f in filas(almacen)) == ["CALIFICADA", "OMITIDA"]
    omitida = next(f for f in filas(almacen) if f["estado"] == "OMITIDA")
    assert omitida["motivo"] == "tope_diario"
    coach(almacen, ahora=T0 + timedelta(days=1, hours=3)).una_vez()
    assert [f["estado"] for f in filas(almacen)].count("CALIFICADA") == 2
