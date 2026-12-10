"""Spec 039, R4 (B-05, B-06, B-08): los flujos del recorrido con base real y reloj controlado.

El bot real abre el recorrido con la frase de entrada; el reloj del worker avanza desde ahí.
"""

from concurrent.futures import ThreadPoolExecutor
from uuid import uuid4

import pytest
from conftest import entrada
from flujos_util import (
    GRACIAS,
    MIN,
    PLANTILLA,
    TEXTO,
    H,
    calendario_abierto,
    definicion_gratuita,
    estados,
    filas,
    flujo,
    lima,
    plantillas,
    salidas,
)
from psycopg.errors import UniqueViolation
from recorridos_util import CODIGO_A, Mundo, pagada, sembrar_version

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.dominio.flujos_recorrido import FlujosRecorrido, ancla_de
from renaser_conversacion.dominio.modelos import ahora, nuevo_id
from renaser_conversacion.settings import Settings


@pytest.fixture
def mundo(almacen, cuenta):
    return Mundo(almacen, cuenta, coordinador=Coordinador(Settings(_env_file=None, environment="test")))


@pytest.fixture
def listo(almacen, cuenta):
    plantillas(almacen, cuenta, "recordatorio_evento")
    calendario_abierto(almacen, cuenta)


async def abrir(mundo, definicion, codigo=CODIGO_A):
    """La persona escribe con la frase de entrada (el recorrido se abre y dispara) y el worker queda listo."""
    mundo.campana(codigo=codigo, definicion=definicion)
    await mundo.decir(f"Hola (c:{codigo})")
    return FlujosRecorrido(mundo.almacen, reloj=ahora)


def en(worker, t):
    worker.reloj = lambda: t
    hubo = worker.una_vez()
    while worker.una_vez():  # lo que una condición programa para la misma hora sale en la vuelta siguiente
        pass
    return hubo


def arranque(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT min(programado_en) AS t FROM seguimiento_envio").fetchone()["t"]


def responder_despues(almacen):
    """El arranque del flujo se retrasa un minuto: lo que la persona escriba ahora es posterior a él."""
    with almacen.conexion() as conn:
        conn.execute("UPDATE seguimiento_envio SET base_en=base_en - interval '1 minute',revision=revision+1")


# ---- disparo por la frase de entrada ---------------------------------------------------------------------
async def test_la_frase_de_entrada_programa_solo_hasta_la_condicion(mundo, almacen, listo):
    await abrir(mundo, definicion_gratuita(flujo()))
    [condicion] = filas(almacen)
    assert (condicion["flujo"], condicion["paso"], condicion["estado"]) == ("gracias", 0, "PENDIENTE")
    [rec] = mundo.recorridos()
    assert condicion["recorrido_id"] == rec["id"] and condicion["prueba"] is False
    assert (condicion["programado_en"] - condicion["base_en"]).total_seconds() >= 15 * 60


async def test_sin_flujos_o_con_el_flujo_apagado_no_se_programa_nada(mundo, almacen, listo):
    await abrir(mundo, definicion_gratuita())
    assert filas(almacen) == []
    mundo.campana(codigo="bcde3456", definicion=definicion_gratuita(flujo(activo=False)))
    await mundo.decir("Hola (c:bcde3456)", remitente="51999999002")
    assert filas(almacen) == []


async def test_volver_a_entrar_con_la_frase_no_dispara_otra_vez(mundo, almacen, listo):
    await abrir(mundo, definicion_gratuita(flujo()))
    await mundo.decir(f"Hola otra vez (c:{CODIGO_A})")
    assert len(filas(almacen)) == 1


async def test_un_flujo_de_inscripcion_no_se_dispara_con_la_frase(mundo, almacen, listo):
    await abrir(mundo, definicion_gratuita(flujo(disparador="INSCRIPCION_CONFIRMADA")))
    assert filas(almacen) == []


# ---- la condición y sus ramas ---------------------------------------------------------------------------
async def test_si_no_respondio_sale_la_plantilla_y_el_texto_nunca(mundo, almacen, listo):
    w = await abrir(mundo, definicion_gratuita(flujo()))
    t0 = arranque(almacen)
    en(w, t0 - MIN)
    assert estados(almacen) == [(0, "PENDIENTE", None)]  # todavía no toca
    en(w, t0 + MIN)
    assert estados(almacen) == [(0, "EVALUADO", "no"), (2, "ENVIADO", None)]  # la rama «sí» nunca se programa
    [e] = salidas(almacen)
    assert e["contenido"]["type"] == "template" and e["contenido"]["name"] == "recordatorio_evento"


async def test_si_respondio_sale_el_texto_y_la_plantilla_nunca(mundo, almacen, listo):
    w = await abrir(mundo, definicion_gratuita(flujo()))
    responder_despues(almacen)
    await mundo.decir("Sí, gracias")
    en(w, arranque(almacen) + MIN)
    assert estados(almacen) == [(0, "EVALUADO", "si"), (1, "ENVIADO", None)]
    [e] = salidas(almacen)
    assert e["contenido"] == {"type": "text", "body": "¡Gracias por responder!"}


@pytest.mark.parametrize(
    "tipo,contenido",
    [
        ("reaction", {"reaction": {"message_id": "wamid.x", "emoji": "👍"}}),
        ("sticker", {"sticker": {"id": "medio-1", "mime_type": "image/webp"}}),
    ],
)
async def test_una_reaccion_o_un_sticker_no_son_responder(mundo, almacen, listo, tipo, contenido):
    w = await abrir(mundo, definicion_gratuita(flujo()))
    responder_despues(almacen)
    with almacen.conexion() as conn:  # lo de la apertura queda antes del arranque: solo cuenta el gesto
        conn.execute("UPDATE mensaje SET occurred_at=occurred_at - interval '5 minutes',revision=revision+1")
    almacen.ingresar(
        [entrada("g1", "", remitente="51999999001").model_copy(update={"tipo": tipo, "contenido": contenido})]
    )
    en(w, arranque(almacen) + MIN)
    assert estados(almacen) == [(0, "EVALUADO", "no"), (2, "ENVIADO", None)]


async def test_la_respuesta_no_cancela_el_flujo_a_diferencia_del_seguimiento(mundo, almacen, listo):
    pasos = [{"tipo": "ESPERAR", "minutos": 15}, GRACIAS]
    w = await abrir(mundo, definicion_gratuita(flujo(pasos)))
    responder_despues(almacen)
    await mundo.decir("Hola, una pregunta")
    en(w, arranque(almacen) + MIN)
    assert estados(almacen) == [(0, "ENVIADO", None)]


async def test_lo_que_sigue_a_la_condicion_corre_tras_cualquiera_de_las_ramas(mundo, almacen, listo):
    pasos = [
        {"tipo": "CONDICION", "condicion": "RESPONDIO", "si": [GRACIAS], "no": []},
        {"tipo": "ESPERAR", "minutos": 60},
        TEXTO,
    ]
    w = await abrir(mundo, definicion_gratuita(flujo(pasos)))
    t0 = arranque(almacen)
    en(w, t0 + MIN)
    assert estados(almacen)[0] == (0, "EVALUADO", "no")
    assert [f["paso"] for f in filas(almacen)] == [0, 2]  # la rama «no» está vacía: solo lo que sigue
    en(w, t0 + 61 * MIN)
    assert estados(almacen) == [(0, "EVALUADO", "no"), (2, "ENVIADO", None)]
    assert "Gracias por escribirnos" in salidas(almacen)[0]["contenido"]["body"]


# ---- disparo por hechos del CRM -------------------------------------------------------------------------
def registro_de(mundo):
    with mundo.almacen.conexion() as conn:
        return conn.execute(
            "SELECT r.*,v.tipo FROM recorrido r JOIN recorrido_version v ON v.campana_id=r.campana_id "
            "AND v.version=r.version"
        ).fetchone()


async def test_la_inscripcion_confirmada_dispara_una_sola_vez_por_hecho(mundo, almacen, listo):
    definicion = definicion_gratuita(flujo(disparador="INSCRIPCION_CONFIRMADA"))
    mundo.campana(definicion=definicion)
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    assert filas(almacen) == []
    w = FlujosRecorrido(almacen)
    rec = registro_de(mundo)
    with almacen.conexion() as conn:
        assert w.disparar_por_hecho(conn, rec, "INSCRIPCION", "registro:r1", ahora()) == 1
        assert w.disparar_por_hecho(conn, rec, "INSCRIPCION", "registro:r1", ahora()) == 0  # mismo hecho
        assert w.disparar_por_hecho(conn, rec, "CONFIRMACION", "registro:r1", ahora()) == 0  # mismo registro
        assert w.disparar_por_hecho(conn, rec, "INTERES", "registro:r1", ahora()) == 0  # no es un hecho
        assert w.disparar_por_hecho(conn, rec, "INSCRIPCION", "registro:r2", ahora()) == 1  # otro hecho
    assert len(filas(almacen)) == 2


async def test_el_pago_confirmado_dispara_solo_en_un_recorrido_de_pago(mundo, almacen, listo):
    mundo.campana(
        definicion=pagada() | {"flujos": [flujo(disparador="PAGO_CONFIRMADO")]}, acceso="PAGO", precio="50"
    )
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    w = FlujosRecorrido(almacen)
    rec = registro_de(mundo)
    assert rec["tipo"] == "PAGADO"
    with almacen.conexion() as conn:
        assert w.disparar_por_hecho(conn, rec, "INSCRIPCION", "registro:r1", ahora()) == 0
        assert w.disparar_por_hecho(conn, rec, "PAGO_CONFIRMADO", "registro:r1", ahora()) == 1
        assert w.disparar_por_hecho(conn, rec, "PAGO_CONFIRMADO", "registro:r1", ahora()) == 0


async def test_el_worker_de_hechos_dispara_el_flujo_al_confirmar_la_inscripcion(mundo, almacen, listo):
    from test_recorridos_hechos import CRMFalso, hechos, registro, vuelta

    mundo.campana(definicion=definicion_gratuita(flujo(disparador="INSCRIPCION_CONFIRMADA")))
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    crm = CRMFalso()
    worker = hechos(almacen, crm)
    crm.regs = [registro()]
    await vuelta(worker)
    await vuelta(worker)  # un segundo vistazo con el mismo hecho no repite
    assert [(f["flujo"], f["paso"]) for f in filas(almacen)] == [("gracias", 0)]


# ---- reglas por envío (FR-24) ---------------------------------------------------------------------------
async def disparado(mundo, pasos, t, disparador="FRASE_ENTRADA"):
    """Un recorrido abierto con un flujo disparado a la hora `t`, con la persona escribiendo en `t`."""
    mundo.campana(definicion=definicion_gratuita(flujo(pasos, disparador=disparador)))
    return await disparado_en(mundo, t)


async def disparado_en(mundo, t):
    """Lo mismo con la campaña ya publicada."""
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    almacen = mundo.almacen
    with almacen.conexion() as conn:
        conn.execute("DELETE FROM seguimiento_envio")
        conn.execute(
            """UPDATE mensaje SET revision=revision+1,
            occurred_at=CASE direccion WHEN 'ENTRANTE' THEN %s - interval '1 second' ELSE %s END""",
            (t, t),
        )
        conn.execute(
            "UPDATE conversacion SET ultima_entrada=%s - interval '1 second',revision=revision+1", (t,)
        )
        [rec] = conn.execute("SELECT * FROM recorrido").fetchall()
    w = FlujosRecorrido(almacen, reloj=lambda: t)
    with almacen.conexion() as conn:
        w.disparar(conn, rec["id"], rec["ambito"], rec["campana_id"], "FRASE_ENTRADA", nuevo_id(), t)
    return w


async def test_a_las_25_h_un_texto_se_omite_y_la_plantilla_sale(mundo, almacen, listo):
    t0 = lima(h=10)
    pasos = [
        {"tipo": "ESPERAR", "minutos": 1500},
        TEXTO,
        PLANTILLA,
    ]
    w = await disparado(mundo, pasos, t0)
    en(w, t0 + 25 * H + MIN)
    assert estados(almacen) == [(0, "OMITIDO", "ventana_cerrada"), (1, "ENVIADO", None)]
    assert [e["contenido"]["type"] for e in salidas(almacen)] == ["template"]


async def test_fuera_del_horario_el_paso_se_reprograma_al_inicio_del_dia_siguiente(mundo, almacen, cuenta):
    plantillas(almacen, cuenta, "recordatorio_evento")  # sin calendario_abierto: rige el horario por defecto
    t0 = lima(h=22)
    w = await disparado(mundo, [{"tipo": "ESPERAR", "minutos": 15}, TEXTO], t0)
    en(w, t0 + 20 * MIN)
    [f] = filas(almacen)
    assert (f["estado"], f["motivo"]) == ("PENDIENTE", "calendario_fuera_de_horario")
    assert f["programado_en"] == lima(dias=1, h=8)
    assert salidas(almacen) == []


async def test_el_tope_comercial_diario_pasa_el_segundo_envio_al_dia_siguiente(mundo, almacen, cuenta):
    plantillas(almacen, cuenta, "recordatorio_evento")
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO calendario_contacto(cuenta_id,hora_inicio,hora_fin,tope_comercial_dia,
            tope_comercial_semana,tope_transaccional_dia) VALUES(%s,'00:00','23:59',1,50,20)""",
            (cuenta["id"],),
        )
    t0 = lima(h=10)
    w = await disparado(mundo, [{"tipo": "ESPERAR", "minutos": 15}, GRACIAS, TEXTO], t0)
    en(w, t0 + 20 * MIN)
    assert [e["contenido"]["body"] for e in salidas(almacen)] == ["¡Gracias por responder!"]
    segundo = filas(almacen)[1]
    assert (segundo["estado"], segundo["motivo"]) == ("PENDIENTE", "calendario_tope_persona")
    assert segundo["programado_en"] > t0 + H


async def test_con_el_bot_pausado_no_sale_el_flujo(mundo, almacen, listo, cuenta):
    t0 = lima(h=10)
    w = await disparado(mundo, [{"tipo": "ESPERAR", "minutos": 15}, GRACIAS], t0)
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE cuenta_canal SET bot_pausado=true,revision=revision+1 WHERE id=%s", (cuenta["id"],)
        )
    en(w, t0 + 20 * MIN)
    assert estados(almacen) == [(0, "OMITIDO", "cuenta_pausada")]
    assert salidas(almacen) == []


async def test_un_paso_que_se_encendio_tarde_no_sale_atrasado(mundo, almacen, listo):
    t0 = lima(h=10)
    w = await disparado(mundo, [{"tipo": "ESPERAR", "minutos": 15}, GRACIAS], t0)
    en(w, t0 + 4 * H)
    assert estados(almacen) == [(0, "OMITIDO", "atrasado")]


async def test_sin_plantilla_aprobada_se_omite_y_no_sale_texto_libre(mundo, almacen, cuenta):
    calendario_abierto(almacen, cuenta)  # sin plantillas
    t0 = lima(h=10)
    w = await disparado(mundo, [{"tipo": "ESPERAR", "minutos": 15}, PLANTILLA], t0)
    en(w, t0 + 20 * MIN)
    assert estados(almacen) == [(0, "OMITIDO", "plantilla_no_aprobada")]
    assert salidas(almacen) == []


async def test_un_marcador_sin_dato_omite_el_paso_y_nunca_sale_crudo(mundo, almacen, listo):
    t0 = lima(h=10)
    sin_enlace = {"tipo": "ENVIAR_TEXTO", "variantes": ["Entra aquí: {{enlace}}"]}
    w = await disparado(mundo, [{"tipo": "ESPERAR", "minutos": 15}, sin_enlace], t0)
    en(w, t0 + 20 * MIN)
    assert estados(almacen) == [(0, "OMITIDO", "sin_dato")]
    assert salidas(almacen) == []


# ---- cancelar -------------------------------------------------------------------------------------------
@pytest.mark.parametrize("motivo", ["baja", "recorrido_cerrado", "atencion_humana", "apagado"])
async def test_la_baja_el_cierre_el_pase_a_una_persona_y_apagarlo_cancelan(mundo, almacen, listo, motivo):
    t0 = lima(h=10)
    w = await disparado(mundo, [{"tipo": "ESPERAR", "minutos": 15}, GRACIAS], t0)
    with almacen.conexion() as conn:
        if motivo == "baja":
            conn.execute(
                "INSERT INTO supresion(id,ambito,interlocutor,motivo,procedencia) VALUES(%s,%s,%s,'B','t')",
                (nuevo_id(), mundo.cuenta["ambito"], "51999999001"),
            )
        elif motivo == "recorrido_cerrado":
            conn.execute("UPDATE recorrido SET abierto=false,motivo_cierre='TERMINADO',revision=revision+1")
        elif motivo == "atencion_humana":
            conn.execute("UPDATE conversacion SET atencion='TOMADA',revision=revision+1")
        else:
            pass
    if motivo == "apagado":  # una versión nueva y vigente con el flujo apagado
        definicion = definicion_gratuita(flujo([{"tipo": "ESPERAR", "minutos": 15}, GRACIAS], activo=False))
        sembrar_version(
            almacen, mundo.cuenta["ambito"], mundo.campanas[CODIGO_A], CODIGO_A, definicion, version=2
        )
    en(w, t0 + 20 * MIN)
    assert estados(almacen) == [(0, "CANCELADO", motivo)]
    assert salidas(almacen) == []


async def test_la_baja_cancela_aunque_ya_haya_vencido_el_paso(mundo, almacen, listo):
    t0 = lima(h=10)
    w = await disparado(mundo, [{"tipo": "ESPERAR", "minutos": 15}, GRACIAS], t0)
    with almacen.conexion() as conn:
        conn.execute(
            "INSERT INTO supresion(id,ambito,interlocutor,motivo,procedencia) VALUES(%s,%s,%s,'B','t')",
            (nuevo_id(), mundo.cuenta["ambito"], "51999999001"),
        )
    en(w, t0 + 16 * MIN)  # justo cuando vence: la baja gana
    assert salidas(almacen) == [] and estados(almacen) == [(0, "CANCELADO", "baja")]


# ---- una vez por paso -----------------------------------------------------------------------------------
async def test_dos_workers_a_la_vez_y_un_reinicio_no_duplican_ningun_paso(mundo, almacen, listo):
    t0 = lima(h=10)
    pasos = [
        {"tipo": "ESPERAR", "minutos": 15},
        {"tipo": "CONDICION", "condicion": "RESPONDIO", "si": [GRACIAS], "no": [GRACIAS, PLANTILLA]},
    ]
    await disparado(mundo, pasos, t0)
    t = t0 + 20 * MIN

    def vuelta(_):
        w = FlujosRecorrido(almacen, reloj=lambda: t)
        w.una_vez()
        w.una_vez()

    with ThreadPoolExecutor(4) as pool:
        list(pool.map(vuelta, range(4)))
    vuelta(0)  # «reiniciar»: un worker nuevo no repite lo hecho
    assert [e["contenido"]["type"] for e in salidas(almacen)] == ["text", "template"]
    assert [(p, e) for p, e, _ in estados(almacen)] == [(0, "EVALUADO"), (2, "ENVIADO"), (3, "ENVIADO")]
    assert len({e["idempotency_key"] for e in salidas(almacen)}) == 2


async def test_la_base_impide_repetir_un_paso_del_mismo_flujo_y_hecho(mundo, almacen, listo):
    await abrir(mundo, definicion_gratuita(flujo()))
    [f] = filas(almacen)
    with pytest.raises(UniqueViolation), almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO seguimiento_envio(id,ambito,recorrido_id,ancla_mensaje_id,flujo,paso,programado_en)
            VALUES(%s,%s,%s,%s,%s,%s,now())""",
            (nuevo_id(), f["ambito"], f["recorrido_id"], f["ancla_mensaje_id"], f["flujo"], f["paso"]),
        )


def test_la_ancla_de_un_hecho_es_estable_y_es_un_uuid_de_version_7():
    a = ancla_de("rec:INSCRIPCION_CONFIRMADA:registro:1")
    assert a == ancla_de("rec:INSCRIPCION_CONFIRMADA:registro:1") and a != ancla_de("otra")
    assert a.version == 7 and a.variant == "specified in RFC 4122"
    assert uuid4() != a


# ---- acciones (B-08) ------------------------------------------------------------------------------------
async def test_enviar_paso_manda_el_mensaje_con_sus_botones_y_mueve_el_recorrido(mundo, almacen, listo):
    t0 = lima(h=10)
    pasos = [{"tipo": "ESPERAR", "minutos": 15}, {"tipo": "ENVIAR_PASO", "paso": "detalles"}]
    w = await disparado(mundo, pasos, t0)
    en(w, t0 + 20 * MIN)
    [e] = salidas(almacen)
    assert e["contenido"]["type"] == "interactive" and "Será" in e["contenido"]["body"]
    assert [b["title"] for b in e["contenido"]["buttons"]] == ["Quiero inscribirme", "Cómo llegar", "Volver"]
    assert estados(almacen) == [(0, "ENVIADO", None)]
    assert mundo.recorridos()[0]["paso"] == "detalles"


async def test_marcar_etapa_mueve_el_estado_solo_hacia_adelante_y_no_envia(mundo, almacen, listo):
    t0 = lima(h=10)
    pasos = [{"tipo": "ESPERAR", "minutos": 15}, {"tipo": "MARCAR_ETAPA", "etapa": "CONDICIONES"}]
    mundo.campana(definicion=pagada() | {"flujos": [flujo(pasos)]}, acceso="PAGO", precio="50")
    w = await disparado_en(mundo, t0)
    en(w, t0 + 20 * MIN)
    assert salidas(almacen) == []
    assert estados(almacen) == [(0, "EVALUADO", "etapa:CONDICIONES")]
    assert mundo.recorridos()[0]["estado_canonico"] == "CONDICIONES"


@pytest.mark.parametrize("etapa", ["INSCRIPCION", "INTERES"])
async def test_marcar_una_etapa_dura_o_atrasada_no_cambia_nada(mundo, almacen, listo, etapa):
    t0 = lima(h=10)
    pasos = [{"tipo": "ESPERAR", "minutos": 15}, {"tipo": "MARCAR_ETAPA", "etapa": etapa}]
    w = await disparado(mundo, pasos, t0)
    en(w, t0 + 20 * MIN)
    assert mundo.recorridos()[0]["estado_canonico"] == "INTERES"  # lo duro lo fija el CRM
    assert estados(almacen) == [(0, "EVALUADO", "etapa_sin_cambio:INTERES")]


async def test_enviar_bienvenida_queda_omitida_con_su_motivo(mundo, almacen, listo):
    t0 = lima(h=10)
    w = await disparado(mundo, [{"tipo": "ESPERAR", "minutos": 15}, {"tipo": "ENVIAR_BIENVENIDA"}], t0)
    en(w, t0 + 20 * MIN)
    assert estados(almacen) == [(0, "OMITIDO", "bienvenida_no_disponible")]


async def test_el_texto_que_se_cambia_en_el_panel_es_el_que_sale(mundo, almacen, listo):
    t0 = lima(h=10)
    w = await disparado(mundo, [{"tipo": "ESPERAR", "minutos": 15}, GRACIAS], t0)
    nuevo = definicion_gratuita(
        flujo([{"tipo": "ESPERAR", "minutos": 15}, {"tipo": "ENVIAR_TEXTO", "variantes": ["Texto nuevo"]}])
    )
    sembrar_version(almacen, mundo.cuenta["ambito"], mundo.campanas[CODIGO_A], CODIGO_A, nuevo, version=2)
    en(w, t0 + 20 * MIN)
    assert salidas(almacen)[0]["contenido"]["body"] == "Texto nuevo"


async def test_el_envio_encolado_sale_por_el_despachador_comun(mundo, almacen, cuenta, listo):
    from renaser_conversacion.infraestructura.meta import MetaFake
    from renaser_conversacion.workers.envios import Despachador

    mundo.campana(definicion=definicion_gratuita(flujo([{"tipo": "ESPERAR", "minutos": 15}, GRACIAS])))
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    with almacen.conexion() as conn:  # todo ocurrió hace 16 min, dentro de la ventana
        conn.execute("UPDATE mensaje SET occurred_at=occurred_at - interval '16 minutes',revision=revision+1")
        conn.execute(
            "UPDATE conversacion SET ultima_entrada=ultima_entrada - interval '16 min',revision=revision+1"
        )
        conn.execute(
            "UPDATE seguimiento_envio SET programado_en=programado_en - interval '16 min',revision=revision+1"
        )
    FlujosRecorrido(almacen).una_vez()
    canal = MetaFake()
    while Despachador(almacen, canal).una_vez():
        pass
    [e] = salidas(almacen)
    with almacen.conexion() as conn:
        e = conn.execute("SELECT * FROM envio WHERE id=%s", (e["id"],)).fetchone()
    assert e["estado"] == "ACEPTADO", e["motivo"]
