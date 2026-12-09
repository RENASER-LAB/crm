"""Spec 036, R5–R9: el seguimiento a quien no responde, con base real y reloj controlado.

El ancla se fija a una hora de Lima conocida y el reloj del worker avanza desde ahí; el bot real arma el
recorrido y su primera respuesta (la ancla).
"""

from concurrent.futures import ThreadPoolExecutor
from datetime import UTC, datetime, timedelta
from zoneinfo import ZoneInfo

import pytest
from conftest import entrada
from psycopg.errors import UniqueViolation
from recorridos_util import CODIGO_A, Mundo, gratuita, sembrar_version

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.dominio.modelos import ahora, nuevo_id
from renaser_conversacion.dominio.seguimiento_recorrido import SeguimientoNoResponde
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.settings import Settings
from renaser_conversacion.workers.envios import Despachador

LIMA = ZoneInfo("America/Lima")
MIN, H, DIA = timedelta(minutes=1), timedelta(hours=1), timedelta(days=1)
CINCO = [
    {
        "tras_minutos": 15,
        "tipo": "TEXTO",
        "variantes": ["{nombre}, ¿te llegaron los detalles de {{evento}}?"],
    },
    {
        "tras_minutos": 180,
        "tipo": "TEXTO",
        "variantes": ["Te guardé tu lugar para el {{fecha}}. ¿Te lo confirmo?"],
    },
    {"tras_minutos": 1200, "tipo": "TEXTO", "variantes": ["Aún estás a tiempo de ir a {{evento}}."]},
    {"tras_minutos": 2880, "tipo": "PLANTILLA", "plantilla": "invitacion_evento"},
    {"tras_minutos": 5760, "tipo": "PLANTILLA", "plantilla": "ultimo_aviso_evento"},
]


def lima(dias=0, h=12, mi=0) -> datetime:
    """Hoy más `dias` a la hora h:mi de Lima, en UTC."""
    base = datetime.now(LIMA).replace(hour=h, minute=mi, second=0, microsecond=0) + timedelta(days=dias)
    return base.astimezone(UTC)


@pytest.fixture
def mundo(almacen, cuenta):
    return Mundo(almacen, cuenta, coordinador=Coordinador(Settings(_env_file=None, environment="test")))


def con_seguimiento(pasos=CINCO, activo=True) -> dict:
    return gratuita() | {"seguimiento": {"activo": activo, "pasos": pasos}}


def plantillas(almacen, cuenta, *nombres):
    with almacen.conexion() as conn:
        for nombre in nombres:
            conn.execute(
                """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
                variables,fuente,valid_until) VALUES(%s,%s,%s,%s,'es','APROBADA','CAMPANA',%s,'meta',%s)""",
                (nuevo_id(), cuenta["ambito"], cuenta["id"], nombre, ["1", "2", "3"], ahora() + 400 * DIA),
            )


def calendario_abierto(almacen, cuenta):
    """Sin horario ni topes que estorben: la prueba mide el seguimiento, no el calendario."""
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO calendario_contacto(cuenta_id,hora_inicio,hora_fin,tope_comercial_dia,
            tope_comercial_semana,tope_transaccional_dia) VALUES(%s,'00:00','23:59',20,50,20)""",
            (cuenta["id"],),
        )


def fijar_ancla(almacen, t):
    """La persona escribió un segundo antes de que el bot le contestara a la hora t."""
    with almacen.conexion() as conn:
        conn.execute(
            """UPDATE mensaje SET revision=revision+1,
            occurred_at=CASE direccion WHEN 'ENTRANTE' THEN %s - interval '1 second' ELSE %s END""",
            (t, t),
        )
        conn.execute(
            "UPDATE conversacion SET ultima_entrada=%s - interval '1 second',revision=revision+1", (t,)
        )


def reanclar(almacen, t):
    """Fija la hora de la última respuesta de la persona y del bot (la ancla nueva)."""
    with almacen.conexion() as conn:
        for direccion, hora in (("ENTRANTE", t - 1 * MIN), ("SALIENTE", t)):
            conn.execute(
                """UPDATE mensaje SET occurred_at=%s,revision=revision+1 WHERE id=(SELECT id FROM mensaje
                WHERE direccion=%s ORDER BY secuencia DESC LIMIT 1)""",
                (hora, direccion),
            )
        conn.execute("UPDATE conversacion SET ultima_entrada=%s,revision=revision+1", (t - 1 * MIN,))


async def arrancar(mundo, definicion, t, codigo=CODIGO_A):
    """La persona escribe, el bot contesta (ancla) a la hora t y el worker queda listo."""
    mundo.campana(codigo=codigo, definicion=definicion)
    await mundo.decir(f"Hola (c:{codigo})")
    fijar_ancla(mundo.almacen, t)
    return SeguimientoNoResponde(mundo.almacen, reloj=lambda: t)


def en(worker, t) -> bool:
    worker.reloj = lambda: t
    return worker.una_vez()


def pasos(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM seguimiento_envio ORDER BY paso, created_at").fetchall()


def salidas(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM envio WHERE origen='SEGUIMIENTO' ORDER BY created_at").fetchall()


def estados(almacen):
    return [(p["paso"], p["estado"], p["motivo"]) for p in pasos(almacen)]


@pytest.fixture
def listo(almacen, cuenta):
    plantillas(almacen, cuenta, "invitacion_evento", "ultimo_aviso_evento")
    calendario_abierto(almacen, cuenta)


# ---- R5 ------------------------------------------------------------------------------------------------
async def test_r5_sin_respuesta_salen_exactamente_cinco_en_esos_tiempos_y_ninguno_mas(mundo, almacen, listo):
    t0 = lima()
    w = await arrancar(mundo, con_seguimiento(), t0)
    assert en(w, t0 + MIN)  # programa los cinco
    assert [p["programado_en"] for p in pasos(almacen)] == [
        t0 + 15 * MIN,
        t0 + 3 * H,
        t0 + 20 * H,
        t0 + 2 * DIA,
        t0 + 4 * DIA,
    ]
    assert salidas(almacen) == []
    cuando = [
        t0 + 14 * MIN,
        t0 + 16 * MIN,
        t0 + 2 * H,
        t0 + 3 * H + MIN,
        t0 + 19 * H,
        t0 + 20 * H + MIN,
        t0 + 1 * DIA,
        t0 + 2 * DIA + MIN,
        t0 + 3 * DIA,
        t0 + 4 * DIA + MIN,
        t0 + 5 * DIA,
        t0 + 30 * DIA,
    ]
    acumulado = []
    for t in cuando:
        en(w, t)
        acumulado.append(len(salidas(almacen)))
    assert acumulado == [0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 5]
    envios = salidas(almacen)
    assert [e["contenido"]["type"] for e in envios] == ["text", "text", "text", "template", "template"]
    assert [e["contenido"].get("name") for e in envios[3:]] == ["invitacion_evento", "ultimo_aviso_evento"]
    assert all(p["estado"] == "ENVIADO" and p["envio_id"] for p in pasos(almacen))
    assert len({p["ancla_mensaje_id"] for p in pasos(almacen)}) == 1  # el seguimiento no se ancla a sí mismo


async def test_r5_el_texto_lleva_nombre_y_datos_del_evento_y_la_plantilla_sus_variables(
    mundo, almacen, listo
):
    t0 = lima()
    w = await arrancar(mundo, con_seguimiento(), t0)
    with almacen.conexion() as conn:
        conn.execute("UPDATE recorrido SET datos=%s,revision=revision+1", ('{"nombre":"Rosa María"}',))
    en(w, t0 + MIN)
    en(w, t0 + 16 * MIN)
    en(w, t0 + 3 * H + MIN)
    en(w, t0 + 2 * DIA + MIN)
    textos = [e["contenido"] for e in salidas(almacen)]
    assert textos[0]["body"] == "Rosa, ¿te llegaron los detalles de Taller de liderazgo?"
    assert textos[1]["body"].startswith("Te guardé tu lugar para el ") and "{{" not in textos[1]["body"]
    assert textos[2] == {
        "type": "template",
        "name": "invitacion_evento",
        "language": "es",
        "variables": {"1": "Rosa", "2": "Taller de liderazgo", "3": textos[2]["variables"]["3"]},
    }
    assert textos[2]["variables"]["3"]


async def test_r5_la_plantilla_lleva_el_permiso_de_campana_que_crea_el_bot(mundo, almacen, listo):
    t0 = lima()
    w = await arrancar(mundo, con_seguimiento(), t0)
    en(w, t0 + MIN)
    en(w, t0 + 2 * DIA + MIN)
    [plantilla] = [e for e in salidas(almacen) if e["contenido"]["type"] == "template"]
    with almacen.conexion() as conn:
        aut = conn.execute(
            "SELECT * FROM autorizacion_envio WHERE id=%s", (plantilla["autorizacion"]["id"],)
        ).fetchone()
        entrante = conn.execute("SELECT id,occurred_at FROM mensaje WHERE direccion='ENTRANTE'").fetchone()
    assert aut["finalidad"] == "CAMPANA" and aut["estado"] == "VIGENTE"
    assert aut["evidencia"]["origen"] == "ESCRIBIO_AL_NUMERO"
    assert aut["evidencia"]["mensaje_id"] == str(entrante["id"])
    assert aut["evidencia"]["ultima_entrada"] == entrante["occurred_at"].isoformat()
    assert aut["evidencia"]["texto"] and aut["evidencia"]["version"]


async def test_apagado_o_sin_seguimiento_no_hay_nada(mundo, almacen, listo):
    t0 = lima()
    w = await arrancar(mundo, con_seguimiento(activo=False), t0)
    for t in (t0 + MIN, t0 + 1 * H, t0 + 3 * DIA):
        assert en(w, t) is False
    assert pasos(almacen) == [] and salidas(almacen) == []


async def test_apagarlo_cancela_lo_pendiente_en_el_siguiente_envio(mundo, almacen, listo):
    t0 = lima()
    w = await arrancar(mundo, con_seguimiento(), t0)
    en(w, t0 + MIN)
    sembrar_version(
        almacen,
        mundo.cuenta["ambito"],
        mundo.campanas[CODIGO_A],
        CODIGO_A,
        con_seguimiento(activo=False),
        version=2,
    )
    en(w, t0 + 16 * MIN)
    assert salidas(almacen) == []
    assert {e for _, e, _ in estados(almacen)} == {"CANCELADO"}


async def test_ac08_el_texto_que_se_cambia_en_el_panel_es_el_que_sale(mundo, almacen, listo):
    t0 = lima()
    w = await arrancar(mundo, con_seguimiento(), t0)
    en(w, t0 + MIN)
    nuevo = [{**CINCO[0], "variantes": ["Hola de nuevo, ¿pudiste ver la info de {{evento}}?"]}, *CINCO[1:]]
    sembrar_version(
        almacen, mundo.cuenta["ambito"], mundo.campanas[CODIGO_A], CODIGO_A, con_seguimiento(nuevo), version=2
    )
    en(w, t0 + 16 * MIN)
    [e] = salidas(almacen)
    assert e["contenido"]["body"] == "Hola de nuevo, ¿pudiste ver la info de Taller de liderazgo?"


# ---- R6 ------------------------------------------------------------------------------------------------
async def test_r6_si_responde_despues_del_primero_no_sale_el_de_las_3_h(mundo, almacen, listo):
    t0 = lima()
    w = await arrancar(mundo, con_seguimiento(), t0)
    en(w, t0 + MIN)
    en(w, t0 + 16 * MIN)
    assert len(salidas(almacen)) == 1
    await mundo.decir("Sí, ya lo vi, gracias", completar=False)  # responde (cualquier mensaje)
    en(w, t0 + 3 * H + MIN)
    assert len(salidas(almacen)) == 1
    assert estados(almacen) == [
        (0, "ENVIADO", None),
        (1, "CANCELADO", "respondio"),
        (2, "CANCELADO", "respondio"),
        (3, "CANCELADO", "respondio"),
        (4, "CANCELADO", "respondio"),
    ]


@pytest.mark.parametrize(
    "tipo,contenido",
    [
        ("reaction", {"reaction": {"message_id": "wamid.x", "emoji": "👍"}}),
        ("sticker", {"sticker": {"id": "medio-1", "mime_type": "image/webp"}}),
    ],
)
async def test_r6_una_reaccion_o_un_sticker_no_son_responder_y_la_serie_sigue(
    mundo, almacen, listo, tipo, contenido
):
    t0 = lima()
    w = await arrancar(mundo, con_seguimiento(), t0)
    en(w, t0 + MIN)
    en(w, t0 + 16 * MIN)
    assert len(salidas(almacen)) == 1
    gesto = entrada("g1", "", remitente="51999999001").model_copy(
        update={"tipo": tipo, "contenido": contenido}
    )
    almacen.ingresar([gesto])
    en(w, t0 + 3 * H + MIN)
    assert len(salidas(almacen)) == 2
    assert "respondio" not in {p["motivo"] for p in pasos(almacen)}
    assert len({p["ancla_mensaje_id"] for p in pasos(almacen)}) == 1  # tampoco reinicia la serie


async def test_r6_si_responde_y_el_bot_contesta_empieza_de_nuevo_desde_esa_respuesta(mundo, almacen, listo):
    t0 = lima()
    w = await arrancar(mundo, con_seguimiento(), t0)
    en(w, t0 + MIN)
    await mundo.decir("Quiero más información")  # el bot contesta: nueva ancla
    reanclar(almacen, t0 + 10 * MIN)
    en(w, t0 + 16 * MIN)
    viejas = [p for p in pasos(almacen) if p["created_at"] == pasos(almacen)[0]["created_at"]]
    assert {p["motivo"] for p in viejas} == {"respondio"}
    assert salidas(almacen) == []  # lo del primer ancla no sale, y lo nuevo cuenta desde la respuesta
    anclas = {p["ancla_mensaje_id"] for p in pasos(almacen)}
    assert len(anclas) == 2
    nuevos = [p for p in pasos(almacen) if p["estado"] == "PENDIENTE"]
    assert len(nuevos) == 5


@pytest.mark.parametrize("motivo", ["baja", "pago", "inscrito"])
async def test_r6_la_baja_el_pago_y_la_inscripcion_detienen_el_seguimiento(mundo, almacen, listo, motivo):
    t0 = lima()
    w = await arrancar(mundo, con_seguimiento(), t0)
    en(w, t0 + MIN)
    en(w, t0 + 16 * MIN)
    with almacen.conexion() as conn:
        if motivo == "baja":
            conn.execute(
                "INSERT INTO supresion(id,ambito,interlocutor,motivo,procedencia) VALUES(%s,%s,%s,'B','t')",
                (nuevo_id(), mundo.cuenta["ambito"], "51999999001"),
            )
        else:
            estado = "PAGO_CONFIRMADO" if motivo == "pago" else "CONFIRMACION"
            conn.execute("UPDATE recorrido SET estado_canonico=%s,revision=revision+1", (estado,))
    en(w, t0 + 3 * H + MIN)
    assert len(salidas(almacen)) == 1
    assert [(e, m) for _, e, m in estados(almacen)][1:] == [("CANCELADO", motivo)] * 4


# ---- R7 ------------------------------------------------------------------------------------------------
async def test_r7_a_las_25_h_un_texto_no_sale_y_la_plantilla_si(mundo, almacen, listo):
    t0 = lima(h=10)
    seguimiento = [
        {"tras_minutos": 15, "tipo": "TEXTO", "variantes": ["Hola, ¿viste la info?"]},
        {"tras_minutos": 1500, "tipo": "TEXTO", "variantes": ["Sigues aquí, ¿verdad?"]},
        {"tras_minutos": 1560, "tipo": "PLANTILLA", "plantilla": "invitacion_evento"},
    ]
    w = await arrancar(mundo, con_seguimiento(seguimiento), t0)
    en(w, t0 + MIN)
    en(w, t0 + 16 * MIN)
    en(w, t0 + 25 * H + MIN)
    en(w, t0 + 26 * H + MIN)
    assert estados(almacen) == [(0, "ENVIADO", None), (1, "OMITIDO", "ventana_cerrada"), (2, "ENVIADO", None)]
    assert [e["contenido"]["type"] for e in salidas(almacen)] == ["text", "template"]


async def test_r7_sin_plantilla_aprobada_se_omite_y_nunca_sale_texto_libre(mundo, almacen, cuenta):
    calendario_abierto(almacen, cuenta)  # sin plantillas
    t0 = lima(h=10)
    w = await arrancar(mundo, con_seguimiento([CINCO[0], CINCO[3]]), t0)
    en(w, t0 + MIN)
    en(w, t0 + 16 * MIN)
    en(w, t0 + 2 * DIA + MIN)
    assert estados(almacen) == [(0, "ENVIADO", None), (1, "OMITIDO", "plantilla_no_aprobada")]
    assert [e["contenido"]["type"] for e in salidas(almacen)] == ["text"]


async def test_r7_sin_un_mensaje_de_la_persona_en_la_cuenta_no_hay_permiso_ni_plantilla(
    mundo, almacen, listo
):
    t0 = lima(h=10)
    w = await arrancar(mundo, con_seguimiento([CINCO[3]]), t0)
    en(w, t0 + MIN)
    with almacen.conexion() as conn:  # sin entrante registrado (p. ej. la retención lo borró)
        conn.execute("DELETE FROM observacion")
        conn.execute("DELETE FROM inbox")
        conn.execute("DELETE FROM atribucion_campana")
        conn.execute("DELETE FROM mensaje WHERE direccion='ENTRANTE'")
    en(w, t0 + 2 * DIA + MIN)
    assert estados(almacen) == [(0, "OMITIDO", "nunca_escribio")]
    assert salidas(almacen) == []


# ---- R8 ------------------------------------------------------------------------------------------------
async def test_r8_lo_que_vence_a_las_11_pm_sale_al_inicio_del_horario_del_dia_siguiente(
    mundo, almacen, cuenta
):
    t0 = lima(h=22, mi=45)
    w = await arrancar(mundo, con_seguimiento([CINCO[0]]), t0)
    en(w, t0 + MIN)
    en(w, t0 + 15 * MIN)  # 23:00
    assert salidas(almacen) == []
    [p] = pasos(almacen)
    ocho = lima(dias=1, h=8)
    assert (p["estado"], p["motivo"], p["programado_en"]) == (
        "PENDIENTE",
        "calendario_fuera_de_horario",
        ocho,
    )
    en(w, ocho - MIN)
    assert salidas(almacen) == []
    en(w, ocho)
    assert len(salidas(almacen)) == 1 and pasos(almacen)[0]["estado"] == "ENVIADO"
    with almacen.conexion() as conn:
        decisiones = [d["decision"] for d in conn.execute("SELECT * FROM calendario_decision ORDER BY en")]
    assert decisiones == ["REPROGRAMADO", "PERMITIDO"]


async def test_r8_el_tope_diario_de_ajustes_pasa_el_segundo_envio_al_dia_siguiente(mundo, almacen, cuenta):
    """El seguimiento cuenta como invitación (tope comercial). Con los topes por defecto (1 al día) el segundo
    texto pasa a la mañana siguiente: para R5 al pie de la letra se sube ese tope en Ajustes (R8)."""
    t0 = lima(h=9)
    w = await arrancar(mundo, con_seguimiento([CINCO[0], CINCO[1]]), t0)
    en(w, t0 + 16 * MIN)
    en(w, t0 + 3 * H + MIN)
    assert len(salidas(almacen)) == 1
    assert pasos(almacen)[1]["motivo"] == "calendario_tope_persona"
    assert pasos(almacen)[1]["programado_en"] == lima(dias=1, h=8)


async def test_al_encender_tarde_no_salen_juntos_los_pasos_atrasados(mundo, almacen, listo):
    t0 = lima(dias=-3)
    w = await arrancar(mundo, con_seguimiento(), t0)
    en(w, lima())  # se enciende tres días después de la ancla
    assert salidas(almacen) == []
    assert [e[1:] for e in estados(almacen)[:4]] == [("OMITIDO", "atrasado")] * 4
    assert estados(almacen)[4][1] == "PENDIENTE"  # el del día 4 todavía no toca


async def test_otro_mensaje_nuestro_no_reinicia_la_serie(mundo, almacen, listo):
    t0 = lima(h=9)
    w = await arrancar(mundo, con_seguimiento(), t0)
    en(w, t0 + 16 * MIN)
    with almacen.conexion() as conn:  # p. ej. un recordatorio o un mensaje manual del equipo
        m = conn.execute(
            "SELECT * FROM mensaje WHERE direccion='SALIENTE' ORDER BY secuencia LIMIT 1"
        ).fetchone()
        conn.execute(
            """INSERT INTO mensaje SELECT (jsonb_populate_record(NULL::mensaje, to_jsonb(x)
              || jsonb_build_object('id', %s::text, 'secuencia', x.secuencia + 1000,
                 'occurred_at', %s::text, 'provider_message_id', %s::text))).*
            FROM mensaje x WHERE x.id=%s""",
            (str(nuevo_id()), (t0 + 30 * MIN).isoformat(), "otro-" + str(nuevo_id()), m["id"]),
        )
    en(w, t0 + 3 * H + MIN)
    assert len(salidas(almacen)) == 2
    assert {p["ancla_mensaje_id"] for p in pasos(almacen)} == {m["id"]}


async def test_con_el_bot_pausado_no_sale_el_seguimiento(mundo, almacen, listo, cuenta):
    t0 = lima(h=9)
    w = await arrancar(mundo, con_seguimiento(), t0)
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE cuenta_canal SET bot_pausado=true,revision=revision+1 WHERE id=%s", (cuenta["id"],)
        )
    en(w, t0 + 16 * MIN)
    assert salidas(almacen) == []


# ---- R9 ------------------------------------------------------------------------------------------------
async def test_r9_dos_workers_a_la_vez_y_un_reinicio_no_duplican_ningun_paso(mundo, almacen, listo):
    t0 = lima()
    await arrancar(mundo, con_seguimiento(), t0)
    t = t0 + 16 * MIN

    def vuelta(_):
        return SeguimientoNoResponde(almacen, reloj=lambda: t).una_vez()

    with ThreadPoolExecutor(4) as pool:
        list(pool.map(vuelta, range(4)))
    t = t0 + 3 * H + MIN  # vence el de 3 h
    with ThreadPoolExecutor(4) as pool:
        list(pool.map(vuelta, range(4)))
    assert len(salidas(almacen)) == 2
    # «Reiniciar el servidor» a mitad del flujo: otro worker nuevo no repite lo hecho.
    vuelta(0)
    vuelta(0)
    assert len(salidas(almacen)) == 2
    t = t0 + 21 * H
    vuelta(0)
    assert len(salidas(almacen)) == 3
    t = t0 + 2 * DIA + MIN
    vuelta(0)
    t = t0 + 4 * DIA + MIN
    vuelta(0)
    t = t0 + 30 * DIA
    vuelta(0)
    assert len(salidas(almacen)) == 5
    assert len(pasos(almacen)) == 5
    claves = {e["idempotency_key"] for e in salidas(almacen)}
    assert len(claves) == 5


async def test_r9_programar_dos_veces_la_misma_ancla_no_duplica_pasos(mundo, almacen, listo):
    t0 = lima()
    w = await arrancar(mundo, con_seguimiento(), t0)
    en(w, t0 + MIN)
    en(w, t0 + 2 * MIN)
    en(w, t0 + 3 * MIN)
    assert [p["paso"] for p in pasos(almacen)] == [0, 1, 2, 3, 4]
    fila = pasos(almacen)[0]
    with pytest.raises(UniqueViolation), almacen.conexion() as conn:  # la base misma lo impide
        conn.execute(
            """INSERT INTO seguimiento_envio(id,ambito,recorrido_id,ancla_mensaje_id,paso,programado_en)
            VALUES(%s,%s,%s,%s,%s,now())""",
            (nuevo_id(), fila["ambito"], fila["recorrido_id"], fila["ancla_mensaje_id"], fila["paso"]),
        )


async def test_el_envio_encolado_sale_por_el_despachador_comun(mundo, almacen, cuenta, listo):
    """Con el reloj real: lo que el seguimiento encola lo despacha el canal por la política común."""
    mundo.campana(definicion=con_seguimiento([{**CINCO[0], "tras_minutos": 15}]))
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    with almacen.conexion() as conn:  # el ancla y la entrada llegaron hace 16 min, dentro de la ventana
        conn.execute("UPDATE mensaje SET occurred_at=occurred_at - interval '16 minutes',revision=revision+1")
        conn.execute(
            "UPDATE conversacion SET ultima_entrada=ultima_entrada - interval '16 min',revision=revision+1"
        )
    SeguimientoNoResponde(almacen).una_vez()  # reloj real: programa y, como ya venció, lo encola
    canal = MetaFake()
    while Despachador(almacen, canal).una_vez():
        pass
    [e] = salidas(almacen)
    with almacen.conexion() as conn:
        e = conn.execute("SELECT * FROM envio WHERE id=%s", (e["id"],)).fetchone()
    assert e["estado"] == "ACEPTADO", e["motivo"]


async def test_r8_dos_pasos_reprogramados_a_la_misma_hora_salen_los_dos_sin_revision_obsoleta(
    mundo, almacen, listo
):
    """Hallado en el E2E: al encolar el segundo paso la revisión de la conversación subía y el despachador
    rechazaba el primero (`revision_obsoleta`), con lo que se perdía un mensaje de los cinco."""
    t0 = lima(h=22, mi=45)
    w = await arrancar(mundo, con_seguimiento([CINCO[0], CINCO[1]]), t0)
    en(w, t0 + MIN)
    en(w, t0 + 16 * MIN)  # 23:01: el primero pasa a las 08:00
    en(w, lima(dias=1, h=2))  # el de 3 h (01:45) también
    en(w, lima(dias=1, h=8))
    envios = salidas(almacen)
    assert len(envios) == 2
    with almacen.conexion() as conn:
        revision = conn.execute("SELECT revision FROM conversacion").fetchone()["revision"]
    assert {e["expected_revision"] for e in envios} == {revision}
