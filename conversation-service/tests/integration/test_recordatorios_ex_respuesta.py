"""Quien contesta al recordatorio de EX (`continuar_postulacion`, V97) pasa a una persona del equipo: el bot
general no le responde con su menú, ese pase no vuelve solo al bot y la BAJA sigue igual. Caso real del
09/12/2026. Números y nombres ficticios."""

import pytest
from postulantes_util import INTERLOCUTOR, anunciar, app_ex, llamar, mensaje, recordatorio
from test_recordatorios_ex import RUTA, despachar, ejecutar, fila, plantilla, todos, uno

from renaser_conversacion.dominio.atencion import Atencion
from renaser_conversacion.dominio.contratos import ComandoAtencion
from renaser_conversacion.dominio.modelos import Propuesta, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.workers.cola import Cola
from renaser_conversacion.workers.turnos import Turnos

IA = "Respuesta de la IA de prueba."


class IAEspia:
    nombre = "ia-espia"

    def __init__(self):
        self.llamadas = 0

    async def responder(self, contexto):
        self.llamadas += 1
        return Propuesta(respuesta=IA, motivo="modelo")


@pytest.fixture
def api(almacen, cuenta):
    plantilla(almacen, cuenta)
    with app_ex(almacen) as client:
        yield client


@pytest.fixture
def operador(almacen, cuenta):
    return Autenticacion(almacen).alta_operador(
        cuenta["ambito"],
        "rosa-operadora",
        "solo-prueba-12345678",
        ["chat:read", "chat:assign", "chat:send"],
        [cuenta["id"]],
    )


def recordar(almacen, api, **cambios) -> dict:
    """El recordatorio encolado y despachado (le llegó a la persona)."""
    cuerpo = recordatorio(**cambios)
    assert llamar(api, RUTA, cuerpo).status_code == 202
    despachar(almacen)
    return fila(almacen, cuerpo["recordatorioId"])


def conversacion(almacen):
    return uno(
        almacen,
        """SELECT c.* FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
        WHERE i.interlocutor=%s""",
        (INTERLOCUTOR,),
    )


def pases(almacen):
    return todos(almacen, "SELECT * FROM pase_humano ORDER BY abierto_en")


def respuestas_del_bot(almacen) -> list[str]:
    return [
        r["texto"]
        for r in todos(
            almacen,
            """SELECT m.texto FROM envio e JOIN mensaje m ON m.id=e.mensaje_id
            WHERE e.origen='RESPUESTA' ORDER BY m.secuencia""",
        )
    ]


async def un_turno(almacen) -> tuple[bool, IAEspia]:
    ia = IAEspia()
    return await Turnos(almacen, ia).una_vez(), ia


def comando(almacen, operador, accion):
    c = conversacion(almacen)
    return Atencion(almacen).comando(
        operador, c["id"], ComandoAtencion(action=accion, expected_revision=c["revision"]), str(nuevo_id())
    )


def envejecer_lo_saliente(almacen, intervalo="2 hours"):
    with almacen.conexion() as conn:
        conn.execute("ALTER TABLE mensaje DISABLE TRIGGER revision_creciente")
        conn.execute(
            "UPDATE mensaje SET created_at=now()-%s::interval WHERE direccion='SALIENTE'", (intervalo,)
        )
        conn.execute("ALTER TABLE mensaje ENABLE TRIGGER revision_creciente")


# ------------------------------------------------------------------ contesta: pasa a una persona


async def test_respuesta_al_recordatorio_pasa_a_una_persona_sin_que_el_bot_diga_nada(almacen, api):
    f = recordar(almacen, api)
    almacen.ingresar([mensaje("r1", "Muchas gracias por el interés")])

    c = conversacion(almacen)
    assert c["id"] == f["conversacion_id"]
    assert (c["atencion"], c["operador_id"]) == ("PENDIENTE_HUMANO", None)
    [pase] = pases(almacen)
    assert (pase["estado"], pase["origen"], pase["motivo"]) == ("ABIERTO", "BOT", "invitacion_ex")
    quien, pidio, por_que = pase["resumen"].split("\n")
    assert quien == "Ana · Asistente contable"
    assert "Muchas gracias por el interés" in pidio
    assert "invitación a postular" in por_que
    auditado = uno(almacen, "SELECT datos FROM auditoria WHERE accion='atencion:derivar'")["datos"]
    assert auditado["origen"] == "respuesta_recordatorio_ex"
    assert auditado["recordatorio_id"] == str(f["recordatorio_id"])

    # El bot no toma el turno ni contesta (ni el menú general ni nada).
    hizo, ia = await un_turno(almacen)
    assert not hizo and ia.llamadas == 0
    assert respuestas_del_bot(almacen) == []
    # Lo siguiente que escriba mientras espera tampoco lo contesta el bot ni abre otro pase.
    almacen.ingresar([mensaje("r2", "Retiro mi candidatura")])
    hizo, _ = await un_turno(almacen)
    assert not hizo and respuestas_del_bot(almacen) == []
    assert len(pases(almacen)) == 1


def test_varios_mensajes_seguidos_abren_un_solo_pase(almacen, api):
    recordar(almacen, api)
    almacen.ingresar([mensaje("r1", "Hola"), mensaje("r2", "Ya no me interesa, gracias")])
    assert conversacion(almacen)["atencion"] == "PENDIENTE_HUMANO"
    [pase] = pases(almacen)
    assert "Hola" in pase["resumen"]


# ------------------------------------------------------------------ no vuelve solo al bot


async def test_no_vuelve_al_bot_por_tiempo_y_un_pase_normal_si(almacen, api, cuenta):
    recordar(almacen, api)
    almacen.ingresar([mensaje("r1", "Gracias por el interés")])
    almacen.ingresar([mensaje("r2", "¿Hay alguien?")])
    envejecer_lo_saliente(almacen)
    assert Cola(almacen).devolver_sin_atender(30) == 0
    assert conversacion(almacen)["atencion"] == "PENDIENTE_HUMANO"
    assert [p["estado"] for p in pases(almacen)] == ["ABIERTO"]
    hizo, _ = await un_turno(almacen)
    assert not hizo and respuestas_del_bot(almacen) == []

    # En cambio, el pase de siempre de otra conversación sí vuelve (la regla de devolver no cambió).
    otro = "51911111111"
    almacen.ingresar([mensaje("o1", "Quiero hablar con alguien", remitente=otro)])
    cola = Cola(almacen)
    turno = cola.tomar()
    assert turno["interlocutor"] == otro
    assert cola.completar(
        turno, Propuesta(respuesta="Te paso con alguien.", derivar=True, motivo="menu_pide_persona"), "fake"
    )
    almacen.ingresar([mensaje("o2", "¿Hay alguien?", remitente=otro)])
    ejecutar(almacen, "UPDATE envio SET estado='ACEPTADO',revision=revision+1 WHERE estado='PENDIENTE'")
    envejecer_lo_saliente(almacen)
    assert Cola(almacen).devolver_sin_atender(30) == 1
    assert conversacion(almacen)["atencion"] == "PENDIENTE_HUMANO"


async def test_solo_vuelve_si_alguien_del_equipo_la_devuelve_y_entonces_contesta_el_bot(
    almacen, api, operador
):
    recordar(almacen, api)
    almacen.ingresar([mensaje("r1", "Gracias por el interés")])
    comando(almacen, operador, "TOMAR")
    assert conversacion(almacen)["atencion"] == "TOMADA"
    comando(almacen, operador, "DEVOLVER")
    assert conversacion(almacen)["atencion"] == "AUTOMATICA"
    assert [p["estado"] for p in pases(almacen)] == ["CERRADO"]
    # Lo que escribió antes de que la devolvieran no se contesta; lo siguiente ya es del bot, sin otro pase.
    hizo, _ = await un_turno(almacen)
    assert not hizo
    almacen.ingresar([mensaje("r2", "Una consulta más")])
    hizo, ia = await un_turno(almacen)
    assert hizo and ia.llamadas == 1
    assert respuestas_del_bot(almacen) == [IA]
    assert conversacion(almacen)["atencion"] == "AUTOMATICA"
    assert len(pases(almacen)) == 1


async def test_si_la_cierra_rige_la_regla_de_las_cerradas_y_no_contesta_el_bot(almacen, api, operador):
    recordar(almacen, api)
    almacen.ingresar([mensaje("r1", "Gracias por el interés")])
    comando(almacen, operador, "TOMAR")
    comando(almacen, operador, "CERRAR")
    assert conversacion(almacen)["atencion"] == "CERRADA"
    assert [p["estado"] for p in pases(almacen)] == ["CERRADO"]
    # Cerrada, otro recordatorio de EX es reintentable (como con cualquier conversación cerrada).
    r = llamar(api, RUTA, recordatorio(vacante="Otra vacante", vacante_id=31))
    assert (r.status_code, r.json()["code"]) == (503, "atencion_humana")
    # Si vuelve a escribir, reabre esperando a quien la cerró; el bot no contesta.
    almacen.ingresar([mensaje("r2", "Hola de nuevo")])
    c = conversacion(almacen)
    assert c["atencion"] == "PENDIENTE_HUMANO" and c["operador_id"] is not None
    hizo, ia = await un_turno(almacen)
    assert not hizo and ia.llamadas == 0


@pytest.mark.parametrize(
    "tipo,contenido",
    [
        ("image", {"image": {"id": "medio-1", "mime_type": "image/jpeg"}}),
        ("reaction", {"reaction": {"message_id": "wamid.x", "emoji": "👍"}}),
    ],
)
async def test_lo_que_no_es_texto_tambien_pasa_a_una_persona(almacen, api, tipo, contenido):
    recordar(almacen, api)
    almacen.ingresar([mensaje("x1", "", tipo=tipo, contenido=contenido)])
    assert conversacion(almacen)["atencion"] == "PENDIENTE_HUMANO"
    assert [p["motivo"] for p in pases(almacen)] == ["invitacion_ex"]
    hizo, ia = await un_turno(almacen)
    assert not hizo and ia.llamadas == 0


# ------------------------------------------------------------------ la BAJA, igual que siempre


@pytest.mark.parametrize("texto", ["BAJA", "baja"])
async def test_baja_tras_el_recordatorio_se_procesa_igual_y_no_pasa_a_nadie(almacen, api, texto):
    f = recordar(almacen, api)
    almacen.ingresar([mensaje("b1", texto)])
    assert todos(almacen, "SELECT 1 FROM supresion WHERE interlocutor=%s", (INTERLOCUTOR,))
    aut = uno(almacen, "SELECT estado FROM autorizacion_envio WHERE id=%s", (f["autorizacion_id"],))
    assert aut["estado"] == "REVOCADA"
    assert conversacion(almacen)["atencion"] == "AUTOMATICA"
    assert pases(almacen) == []
    hizo, ia = await un_turno(almacen)
    assert not hizo and ia.llamadas == 0


# ------------------------------------------------------------------ sin recordatorio, todo como antes


async def test_sin_recordatorio_el_bot_contesta_como_siempre(almacen, cuenta):
    almacen.ingresar([mensaje("m1", "Muchas gracias por el interés")])
    hizo, ia = await un_turno(almacen)
    assert hizo and ia.llamadas == 1
    assert respuestas_del_bot(almacen) == [IA]
    assert conversacion(almacen)["atencion"] == "AUTOMATICA"
    assert pases(almacen) == []


async def test_recordatorio_que_aun_no_salio_no_cuenta(almacen, api):
    cuerpo = recordatorio()
    assert llamar(api, RUTA, cuerpo).status_code == 202  # encolado, sin despachar
    almacen.ingresar([mensaje("m1", "Hola, quería información de los eventos")])
    assert conversacion(almacen)["atencion"] == "AUTOMATICA"
    assert pases(almacen) == []


async def test_con_una_espera_de_ex_sigue_su_flujo_de_postulante(almacen, api):
    recordar(almacen, api)
    anunciar(almacen)  # el portal anunció que va a escribir para vincular sus avisos
    almacen.ingresar([mensaje("m1", "Hola, vengo del portal")])
    assert conversacion(almacen)["atencion"] == "AUTOMATICA"
    assert pases(almacen) == []


async def test_un_recordatorio_de_hace_mas_de_30_dias_ya_no_cuenta(almacen, api):
    recordar(almacen, api)
    envejecer_lo_saliente(almacen, "31 days")
    almacen.ingresar([mensaje("m1", "Hola")])
    assert conversacion(almacen)["atencion"] == "AUTOMATICA"
    assert pases(almacen) == []
