"""Simulaciones del 969 (22 y 23 dic 2026): cuando Kelin contesta desde su celular, el bot se calla.

Casos reales:
- Jessica (23 dic, 10:02): Kelin contestó a los 5 s con una foto y el bot siguió respondiendo.
- «Ok gracias» (22 dic): el bot lo respondió 12 h después, al vencer la pausa.
- El «✨» automático del celular no es Kelin y no debe callar al bot.
"""

from datetime import timedelta

from conftest import entrada

from renaser_conversacion.dominio.modelos import Eco, Propuesta, ahora
from renaser_conversacion.workers.cola import Cola

SALUDO = "✨ ¿Y si tus mayores adversidades escondieran las claves de tu mayor riqueza?"
PERSONA = "51999999001"


def ajustar(almacen, cuenta, pausa=120):
    with almacen.conexion() as conn:
        conn.execute(
            """UPDATE cuenta_canal SET primera_espera_s=180,pausa_celular_min=%s,
            cierre='Estamos aquí para ayudarte 🤗',revision=revision+1 WHERE id=%s""",
            (pausa, cuenta["id"]),
        )


def eco(texto=SALUDO, para=PERSONA, mid=None, hace=0):
    mid = mid or f"eco-{para}-{abs(hash((texto, hace))) % 10**8}"
    return Eco(
        cuenta_externa="111",
        provider_message_id=mid,
        destinatario=para,
        tipo="text" if texto else "image",
        texto=texto,
        timestamp=(ahora() - timedelta(seconds=hace)).replace(microsecond=0),
        contenido={"from": "111", "to": para, "id": mid, "type": "text", "text": {"body": texto}},
    )


def escribe(almacen, mid, texto, remitente=PERSONA):
    almacen.ingresar([entrada(mid, texto, remitente=remitente)])


def llego_hace(almacen, segundos, remitente=PERSONA):
    with almacen.conexion() as conn:
        conn.execute("ALTER TABLE mensaje DISABLE TRIGGER revision_creciente")
        conn.execute(
            """UPDATE mensaje m SET created_at=now()-(%s * interval '1 second'),
            occurred_at=now()-(%s * interval '1 second') FROM conversacion c JOIN identidad_canal i
            ON i.id=c.identidad_id WHERE m.conversacion_id=c.id AND m.direccion='ENTRANTE'
            AND i.interlocutor=%s""",
            (segundos, segundos, remitente),
        )
        conn.execute("ALTER TABLE mensaje ENABLE TRIGGER revision_creciente")


def conversacion(almacen, remitente=PERSONA):
    with almacen.conexion() as conn:
        return conn.execute(
            """SELECT c.* FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
            WHERE i.interlocutor=%s""",
            (remitente,),
        ).fetchone()


def vence_la_pausa(almacen, remitente=PERSONA):
    c = conversacion(almacen, remitente)
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE conversacion SET celular_hasta=now()-interval '1 second',revision=revision+1 WHERE id=%s",
            (c["id"],),
        )


def bot_contesta(almacen, texto="Cada compra trae 2 entradas (2x1)."):
    cola = Cola(almacen)
    turno = cola.tomar()
    assert turno is not None
    assert cola.completar(turno, Propuesta(respuesta=texto, motivo="prueba"), "prueba")
    return turno


def saludo_ya_usado(almacen):
    """El «✨» ya salió del celular a otras personas, como en producción."""
    for otro in ("51999990001", "51999990002"):
        escribe(almacen, f"m-{otro}", "Hola", remitente=otro)
        almacen.ingresar([], ecos=[eco(para=otro)])


def test_jessica_kelin_contesta_a_los_5_segundos_con_una_foto_y_el_bot_se_calla(almacen, cuenta):
    ajustar(almacen, cuenta)
    saludo_ya_usado(almacen)
    escribe(almacen, "m1", "Cuál es la diferencia entre vip y general")
    llego_hace(almacen, 200)
    bot_contesta(almacen)
    escribe(almacen, "m2", "473.50")
    almacen.ingresar([], ecos=[eco(texto="", mid="foto-kelin")])  # Kelin manda una foto al segundo
    assert conversacion(almacen)["celular_hasta"] > ahora() + timedelta(minutes=119)
    assert Cola(almacen).tomar() is None
    escribe(almacen, "m3", "Listo, ya pagué")  # mientras Kelin atiende
    assert Cola(almacen).tomar() is None


def test_ok_gracias_no_se_responde_cuando_vence_la_pausa(almacen, cuenta):
    ajustar(almacen, cuenta)
    escribe(almacen, "m1", "Hola, info de Riqueza con Propósito")
    llego_hace(almacen, 200)
    bot_contesta(almacen)
    almacen.ingresar([], ecos=[eco("Te comparto información en breve", mid="k1")])
    escribe(almacen, "m2", "Ok gracias")
    vence_la_pausa(almacen)
    assert Cola(almacen).tomar() is None  # lo que llegó mientras Kelin atendía es de ella


def test_pasadas_las_2_horas_una_pregunta_nueva_si_la_atiende_el_bot(almacen, cuenta):
    ajustar(almacen, cuenta)
    escribe(almacen, "m1", "Hola, info de Riqueza con Propósito")
    llego_hace(almacen, 200)
    bot_contesta(almacen)
    almacen.ingresar([], ecos=[eco("Hola, soy Kelin", mid="k1")])
    escribe(almacen, "m2", "Gracias Kelin")
    vence_la_pausa(almacen)
    escribe(almacen, "m3", "¿Cuánto cuesta la VIP?")
    turno = Cola(almacen).tomar()
    assert [e["texto"] for e in turno["entradas"]] == ["¿Cuánto cuesta la VIP?"]


def test_cada_mensaje_de_kelin_reinicia_las_2_horas(almacen, cuenta):
    ajustar(almacen, cuenta)
    escribe(almacen, "m1", "Hola")
    almacen.ingresar([], ecos=[eco("Hola, soy Kelin", mid="k1")])
    with almacen.conexion() as conn:
        conn.execute("UPDATE conversacion SET celular_hasta=now()+interval '5 minutes',revision=revision+1")
    almacen.ingresar([], ecos=[eco("¿En qué te ayudo?", mid="k2")])
    assert conversacion(almacen)["celular_hasta"] > ahora() + timedelta(minutes=119)


def test_el_saludo_automatico_no_calla_al_bot_y_el_formulario_se_atiende(almacen, cuenta):
    ajustar(almacen, cuenta)
    saludo_ya_usado(almacen)
    escribe(almacen, "m1", "¡Hola! Completé el formulario")
    almacen.ingresar([], ecos=[eco(mid="s1")])
    assert conversacion(almacen)["celular_hasta"] is None
    llego_hace(almacen, 181)
    assert Cola(almacen).tomar() is not None


def test_una_respuesta_rapida_de_kelin_con_su_texto_de_siempre_igual_calla_al_bot(almacen, cuenta):
    """Si Kelin usa una respuesta guardada, pasa más de 10 s: es ella, no el saludo automático."""
    ajustar(almacen, cuenta)
    for otro in ("51999990001", "51999990002"):
        escribe(almacen, f"m-{otro}", "Hola", remitente=otro)
        almacen.ingresar([], ecos=[eco("Te comparto información en breve", para=otro)])
    escribe(almacen, "m1", "Hola")
    llego_hace(almacen, 40)
    almacen.ingresar([], ecos=[eco("Te comparto información en breve", mid="k1")])
    assert conversacion(almacen)["celular_hasta"] is not None


def test_sin_pausa_propia_el_numero_usa_las_12_horas_de_siempre(almacen, cuenta):
    escribe(almacen, "m1", "Hola")
    almacen.ingresar([], ecos=[eco("Hola, soy Kelin", mid="k1")])
    assert conversacion(almacen)["celular_hasta"] > ahora() + timedelta(hours=11)
