"""969, 23 dic 2026: el bot solo manda información del evento. Un audio, una foto sin texto, un «no lo puedo
resolver» o un pase a una persona los atiende Kelin directamente; el bot no manda nada."""

from datetime import timedelta
from types import SimpleNamespace

from conftest import entrada

from renaser_conversacion.dominio.activacion import activado, es_relleno
from renaser_conversacion.dominio.modelos import Propuesta, ahora
from renaser_conversacion.workers.cola import Cola

EVENTO = {"contenido": {"type": "EVENTO", "facts": {"nombre": "RENASER EXPERIENCE"}}}


def turno(texto="", tipo="audio", bot_hace=timedelta(hours=20)):
    return {
        "cuenta_palabras_activacion": ["vip"],
        "codigos": [],
        "entradas": [{"tipo": tipo, "texto": texto, "occurred_at": ahora()}],
        "historial": [
            {"direccion": "SALIENTE", "contenido": {"type": "text"}, "occurred_at": ahora() - bot_hace}
        ],
        "publicaciones": [EVENTO],
    }


def test_un_audio_o_una_foto_sin_texto_no_activan_al_bot():
    assert not activado(turno(tipo="audio"))
    assert not activado(turno(tipo="image"))
    assert not activado(turno(tipo="sticker"))


def test_un_boton_del_bot_sigue_activando_aunque_no_traiga_texto():
    assert activado(turno(tipo="interactive"))


def test_el_no_lo_se_el_audio_y_el_pase_a_una_persona_son_relleno():
    t = turno("¿y la vip?", "text")
    assert es_relleno(t, Propuesta(respuesta="Te leo 🙏…", motivo="menu_no_lo_se: x"))
    assert es_relleno(t, Propuesta(respuesta="Recibí tu nota…", motivo="menu_medio_audio: x"))
    assert es_relleno(
        t, Propuesta(respuesta="Ya le aviso al equipo", derivar=True, motivo="menu_pide_persona")
    )
    assert not es_relleno(t, Propuesta(respuesta="La VIP cuesta S/ 875", motivo="faq"))


def test_en_un_numero_normal_nada_de_eso_cambia():
    t = turno("hola", "text") | {"cuenta_palabras_activacion": []}
    assert not es_relleno(t, Propuesta(respuesta="Te leo 🙏…", motivo="menu_no_lo_se"))
    assert activado(t | {"entradas": [{"tipo": "audio", "texto": "", "occurred_at": ahora()}]})


def respaldo(almacen, cuenta):
    with almacen.conexion() as conn:
        conn.execute(
            """UPDATE cuenta_canal SET espera_humano_s=3600,espera_seguimiento_s=300,pausa_celular_min=1,
            revision=revision+1 WHERE id=%s""",
            (cuenta["id"],),
        )


def hace(almacen, segundos, solo_pendientes=True):
    with almacen.conexion() as conn:
        conn.execute("ALTER TABLE mensaje DISABLE TRIGGER revision_creciente")
        filtro = "AND m.direccion='ENTRANTE' AND m.secuencia>c.procesada_hasta" if solo_pendientes else ""
        conn.execute(
            f"""UPDATE mensaje m SET created_at=now()-(%s * interval '1 second') FROM conversacion c
            WHERE m.conversacion_id=c.id {filtro}""",
            (segundos,),
        )
        conn.execute("ALTER TABLE mensaje ENABLE TRIGGER revision_creciente")


def test_si_el_bot_hablo_ayer_la_persona_vuelve_a_tener_1_hora_para_kelin(almacen, cuenta):
    """El caso de las 12:48: el bot habló ayer y hoy respondió a los 5 minutos. Debe ser 1 hora."""
    respaldo(almacen, cuenta)
    cola = Cola(almacen)
    almacen.ingresar([entrada("m1", "¿Cuánto cuesta la VIP?")])
    hace(almacen, 61 * 60)
    turno_ = cola.tomar()
    assert cola.completar(turno_, Propuesta(respuesta="La VIP cuesta S/ 875", motivo="faq"), "prueba")
    hace(almacen, 24 * 3600, solo_pendientes=False)  # todo eso fue ayer
    almacen.ingresar([entrada("m2", "¿Y la General?")])
    hace(almacen, 6 * 60)
    assert cola.tomar() is None  # no son 5 minutos: Kelin tiene su hora
    hace(almacen, 61 * 60)
    assert cola.tomar() is not None


def test_si_el_bot_hablo_hace_minutos_la_siguiente_espera_5(almacen, cuenta):
    respaldo(almacen, cuenta)
    cola = Cola(almacen)
    almacen.ingresar([entrada("m1", "¿Cuánto cuesta la VIP?")])
    hace(almacen, 61 * 60)
    turno_ = cola.tomar()
    assert cola.completar(turno_, Propuesta(respuesta="La VIP cuesta S/ 875", motivo="faq"), "prueba")
    almacen.ingresar([entrada("m2", "¿Y la General?")])
    hace(almacen, 6 * 60)
    assert cola.tomar() is not None


def test_el_turno_real_con_relleno_no_manda_nada(almacen, cuenta):
    """Pasa por `Turnos.una_vez`: un «no lo sé» en el 969 se da por atendido sin escribirle a la persona."""
    from recorridos_util import Mundo

    from renaser_conversacion.agentes.coordinador import Coordinador
    from renaser_conversacion.workers.turnos import Turnos

    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE cuenta_canal SET palabras_activacion=%s,revision=revision+1 WHERE id=%s",
            (["evento"], cuenta["id"]),
        )
    Mundo(almacen, cuenta).campana()
    almacen.ingresar(
        [entrada("m1", "Sobre el evento, ¿me puedes hacer un descuento especial por ser mi cumpleaños?")]
    )
    turnos = Turnos(almacen, Coordinador(almacen.settings))
    turnos.coordinador = SimpleNamespace(
        nombre="falso",
        responder=lambda contexto: _no_lo_se(),
    )
    import asyncio

    assert asyncio.run(turnos.una_vez())
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM envio").fetchone()["n"] == 0


async def _no_lo_se():
    return Propuesta(respuesta="x", derivar=True, motivo="sin_dato")
