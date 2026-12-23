"""Incidente I-008 (22 dic 2026): en el 969 el bot contestaba 1 s después del saludo automático del celular.

Un número puede esperar antes de la primera respuesta de un chat nuevo y cerrar esa primera respuesta con un
mensaje amable. Con los valores por defecto (0 y sin cierre) nada cambia.
"""

from conftest import entrada

from renaser_conversacion.dominio.modelos import Eco, Propuesta, ahora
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


def eco(texto="✨ ¿Y si tus mayores adversidades escondieran las claves de tu mayor riqueza?", mid="eco-1"):
    return Eco(
        cuenta_externa="111",
        provider_message_id=mid,
        destinatario="51999999001",
        tipo="text",
        texto=texto,
        timestamp=ahora().replace(microsecond=0),
        contenido={"from": "111", "to": "51999999001", "id": mid, "type": "text", "text": {"body": texto}},
    )


def llego_hace(almacen, segundos):
    """La persona escribió hace `segundos` (según WhatsApp y según el bot)."""
    with almacen.conexion() as conn:
        conn.execute("ALTER TABLE mensaje DISABLE TRIGGER revision_creciente")
        conn.execute(
            """UPDATE mensaje SET created_at=now()-(%s * interval '1 second'),
            occurred_at=now()-(%s * interval '1 second') WHERE direccion='ENTRANTE'""",
            (segundos, segundos),
        )
        conn.execute("ALTER TABLE mensaje ENABLE TRIGGER revision_creciente")


def celular_hasta(almacen):
    with almacen.conexion() as conn:
        return conn.execute(
            """SELECT c.celular_hasta FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
            WHERE i.interlocutor='51999999001'"""
        ).fetchone()["celular_hasta"]


def test_el_saludo_automatico_del_celular_no_calla_al_bot_ni_cuenta_como_respuesta(almacen, cuenta):
    """Lo que pasó el 22 dic: el «✨» sale al segundo y el bot quedaba callado 12 horas en ese chat.
    Desde el 23 dic se reconoce por su texto: ya salió igual a otras personas."""
    ajustar(almacen, cuenta)
    for otro in ("51999990001", "51999990002"):
        almacen.ingresar([entrada(f"m-{otro}", "Hola", remitente=otro)])
        saludo = eco(mid=f"eco-{otro}")
        almacen.ingresar([], ecos=[saludo.model_copy(update={"destinatario": otro})])
    cola = Cola(almacen)
    almacen.ingresar([entrada("m1", "Buenos días")])
    almacen.ingresar([], ecos=[eco()])
    assert celular_hasta(almacen) is None
    assert cola.tomar() is None  # sigue esperando: el bot todavía no contestó
    envejecer(almacen, 181)
    turno = cola.tomar()
    assert turno is not None and turno["primera_respuesta"] is True
    assert [e["texto"] for e in turno["entradas"]] == ["Buenos días"]


def test_lo_que_el_dueno_escribe_desde_el_celular_sigue_callando_al_bot(almacen, cuenta):
    ajustar(almacen, cuenta)
    almacen.ingresar([entrada("m1", "Buenos días")])
    llego_hace(almacen, 40)
    almacen.ingresar([], ecos=[eco("Hola, soy Kelin, te cuento por aquí")])
    assert celular_hasta(almacen) is not None
    envejecer(almacen, 181)
    assert Cola(almacen).tomar() is None


def test_sin_espera_configurada_todo_eco_es_del_dueno_como_siempre(almacen, cuenta):
    almacen.ingresar([entrada("m1", "Buenos días")])
    almacen.ingresar([], ecos=[eco()])
    assert celular_hasta(almacen) is not None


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


def test_si_la_primera_respuesta_pregunta_algo_no_lleva_cierre(almacen, cuenta):
    """Captación, grupos e inscripción leen la última pregunta del bot: el cierre no puede taparla."""
    ajustar(almacen, cuenta)
    cola = Cola(almacen)
    almacen.ingresar([entrada("m1", "Hola")])
    envejecer(almacen, 181)
    contestar(cola, cola.tomar(), "¡Hola! ¿Cómo te llamas?")
    assert [s["texto"] for s in salientes(almacen)] == ["¡Hola! ¿Cómo te llamas?"]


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


def test_un_numero_solo_de_eventos_no_le_contesta_a_los_clientes_de_su_duena(almacen, cuenta):
    """22 dic: el 969 tiene coexistencia; «Hola Kelin» queda para ella, el formulario lo atiende el bot."""
    from renaser_conversacion.dominio.activacion import activado

    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE cuenta_canal SET palabras_activacion=%s,revision=revision+1 WHERE id=%s",
            (["riqueza con proposito", "formulario"], cuenta["id"]),
        )
    cola = Cola(almacen)
    almacen.ingresar([entrada("m1", "Hola Kelin, se trata de trabajo")])
    primero = cola.tomar()
    assert not activado(primero)
    almacen.ingresar([entrada("m2", "¡Hola! Completé el formulario", remitente="51999999002")])
    otro = cola.tomar()
    assert otro["cuenta_palabras_activacion"] == ["riqueza con proposito", "formulario"]
    evento = {"contenido": {"type": "EVENTO", "facts": {"nombre": "Riqueza con Propósito"}}}
    assert not activado(otro)  # sin evento publicado para el número, ni el formulario lo activa
    assert activado(otro | {"publicaciones": [evento]})


async def test_el_ciclo_real_del_bot_calla_lo_ajeno_y_atiende_el_evento_publicado(almacen, cuenta):
    """Pasa por `Turnos.una_vez`: sin evento en el CRM no actúa; con evento, solo lo que es del evento."""
    from recorridos_util import Mundo

    from renaser_conversacion.agentes.coordinador import Coordinador
    from renaser_conversacion.workers.turnos import Turnos

    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE cuenta_canal SET palabras_activacion=%s,revision=revision+1 WHERE id=%s",
            (["evento"], cuenta["id"]),
        )
    turnos = Turnos(almacen, Coordinador(almacen.settings))
    almacen.ingresar([entrada("m1", "Hola, quiero info del evento")])
    assert await turnos.una_vez()
    assert salientes(almacen) == []  # sin evento publicado no hay nada que vender
    Mundo(almacen, cuenta).campana()  # publica «Taller de liderazgo»
    almacen.ingresar([entrada("m2", "Kelin, te escribo por lo del trabajo")])
    assert await turnos.una_vez()
    assert salientes(almacen) == []
    almacen.ingresar([entrada("m3", "Quiero inscribirme al Taller de liderazgo")])
    assert await turnos.una_vez()
    assert len(salientes(almacen)) >= 1
