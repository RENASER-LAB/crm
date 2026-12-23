"""Bot de respaldo del 969 (23 dic 2026): Kelin contesta primero; el bot solo entra si nadie contestó.

- Mensaje del evento → 1 hora para Kelin → si no contestó, responde el bot.
- Kelin escribe (celular o consola) → el chat es suyo; el próximo mensaje de la persona espera 1 hora.
- Si la última salida es del bot (Kelin no entró), las siguientes preguntas esperan 5 minutos.
- El saludo automático del celular no cuenta como que Kelin contestó.
- Un mensaje de hace más de un día no se contesta.
"""

from datetime import timedelta

from conftest import entrada
from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.activacion import activado
from renaser_conversacion.dominio.modelos import Eco, Propuesta, ahora, nuevo_id
from renaser_conversacion.workers.cola import Cola

PERSONA = "51999999001"
SALUDO = "✨ ¿Y si tus mayores adversidades escondieran las claves de tu mayor riqueza?"


def respaldo(almacen, cuenta, humano=3600, seguimiento=300):
    with almacen.conexion() as conn:
        conn.execute(
            """UPDATE cuenta_canal SET espera_humano_s=%s,espera_seguimiento_s=%s,pausa_celular_min=1,
            revision=revision+1 WHERE id=%s""",
            (humano, seguimiento, cuenta["id"]),
        )


def escribe(almacen, mid, texto, remitente=PERSONA):
    almacen.ingresar([entrada(mid, texto, remitente=remitente)])


def eco(texto, mid, para=PERSONA):
    return Eco(
        cuenta_externa="111",
        provider_message_id=mid,
        destinatario=para,
        tipo="text",
        texto=texto,
        timestamp=ahora().replace(microsecond=0),
        contenido={"from": "111", "to": para, "id": mid, "type": "text", "text": {"body": texto}},
    )


def hace(almacen, segundos):
    """Los mensajes pendientes de la persona llegaron hace `segundos` y la pausa del celular ya venció."""
    with almacen.conexion() as conn:
        conn.execute("ALTER TABLE mensaje DISABLE TRIGGER revision_creciente")
        conn.execute(
            """UPDATE mensaje m SET created_at=now()-(%s * interval '1 second'),
            occurred_at=now()-(%s * interval '1 second') FROM conversacion c
            WHERE m.conversacion_id=c.id AND m.direccion='ENTRANTE' AND m.secuencia>c.procesada_hasta""",
            (segundos, segundos),
        )
        conn.execute("ALTER TABLE mensaje ENABLE TRIGGER revision_creciente")
        conn.execute(
            "UPDATE conversacion SET celular_hasta=NULL,revision=revision+1 WHERE celular_hasta IS NOT NULL"
        )


def de(cola, remitente=PERSONA):
    turno = cola.tomar()
    while turno is not None and turno["interlocutor"] != remitente:
        cola.completar(turno, Propuesta(respuesta="otro", motivo="otro"), "prueba")
        turno = cola.tomar()
    return turno


def bot_responde(cola, texto="Precio, qué incluye y link"):
    turno = de(cola)
    assert turno is not None
    assert cola.completar(turno, Propuesta(respuesta=texto, motivo="prueba"), "prueba")


def test_si_kelin_no_contesta_en_1_hora_responde_el_bot(almacen, cuenta):
    respaldo(almacen, cuenta)
    cola = Cola(almacen)
    escribe(almacen, "m1", "¿Cuánto cuesta la VIP?")
    hace(almacen, 59 * 60)
    assert cola.tomar() is None
    hace(almacen, 61 * 60)
    assert de(cola) is not None


def test_si_kelin_contesta_dentro_de_la_hora_el_bot_no_manda_nada(almacen, cuenta):
    respaldo(almacen, cuenta)
    cola = Cola(almacen)
    escribe(almacen, "m1", "¿Cuánto cuesta la VIP?")
    hace(almacen, 20 * 60)
    almacen.ingresar([], ecos=[eco("Hola, te cuento: la VIP cuesta S/ 875", "k1")])
    hace(almacen, 2 * 3600)
    assert cola.tomar() is None  # lo que preguntó ya lo atendió Kelin


def test_despues_de_kelin_el_siguiente_mensaje_vuelve_a_esperar_1_hora(almacen, cuenta):
    respaldo(almacen, cuenta)
    cola = Cola(almacen)
    escribe(almacen, "m1", "Hola")
    almacen.ingresar([], ecos=[eco("Hola, soy Kelin", "k1")])
    escribe(almacen, "m2", "¿Y en Lima cuándo es?")
    hace(almacen, 10 * 60)
    assert cola.tomar() is None
    hace(almacen, 61 * 60)
    assert de(cola) is not None


def test_si_el_bot_ya_conversa_y_kelin_no_entro_la_siguiente_espera_5_minutos(almacen, cuenta):
    respaldo(almacen, cuenta)
    cola = Cola(almacen)
    escribe(almacen, "m1", "¿Cuánto cuesta la VIP?")
    hace(almacen, 61 * 60)
    bot_responde(cola)
    escribe(almacen, "m2", "¿Y qué incluye la General?")
    hace(almacen, 4 * 60)
    assert cola.tomar() is None
    hace(almacen, 5 * 60 + 5)
    assert de(cola) is not None


def test_el_saludo_automatico_no_cuenta_como_que_kelin_contesto(almacen, cuenta):
    respaldo(almacen, cuenta)
    cola = Cola(almacen)
    for otro in ("51999990001", "51999990002"):  # el «✨» ya salió así a otras personas
        escribe(almacen, f"m-{otro}", "Hola", remitente=otro)
        almacen.ingresar([], ecos=[eco(SALUDO, f"s-{otro}", para=otro)])
    escribe(almacen, "m1", "¡Hola! Completé el formulario")
    almacen.ingresar([], ecos=[eco(SALUDO, "s1")])
    hace(almacen, 61 * 60)
    assert de(cola) is not None  # nadie contestó de verdad: entra el bot


def test_lo_que_kelin_manda_desde_la_consola_tambien_es_suyo(almacen, cuenta):
    respaldo(almacen, cuenta)
    cola = Cola(almacen)
    escribe(almacen, "m1", "Hola, quiero información")
    with almacen.conexion() as conn:
        c = conn.execute("SELECT * FROM conversacion").fetchone()
        mid = nuevo_id()
        conn.execute(
            """INSERT INTO mensaje(id,ambito,cuenta_id,conversacion_id,secuencia,direccion,tipo,texto,
            contenido,payload_hash,occurred_at)
            VALUES(%s,%s,%s,%s,%s,'SALIENTE','text','Hola, soy Kelin',%s,'x',now())""",
            (mid, c["ambito"], c["cuenta_id"], c["id"], c["secuencia"] + 1, Jsonb({"type": "text"})),
        )
        conn.execute(
            """UPDATE conversacion SET secuencia=secuencia+1,procesada_hasta=ultima_entrada_secuencia,
            revision=revision+1 WHERE id=%s""",
            (c["id"],),
        )
    escribe(almacen, "m2", "¿Y el precio?")
    hace(almacen, 10 * 60)
    assert cola.tomar() is None  # no es del bot: vuelve a esperar 1 hora


def test_un_mensaje_de_hace_mas_de_un_dia_no_se_contesta():
    turno = {
        "cuenta_palabras_activacion": ["vip"],
        "codigos": [],
        "entradas": [{"tipo": "text", "texto": "¿y la vip?", "occurred_at": ahora() - timedelta(hours=30)}],
        "historial": [],
        "publicaciones": [{"contenido": {"type": "EVENTO", "facts": {"nombre": "Experience"}}}],
    }
    assert not activado(turno)


def test_sin_respaldo_el_numero_responde_como_siempre(almacen, cuenta):
    escribe(almacen, "m1", "Hola")
    assert Cola(almacen).tomar() is not None


def test_un_hola_corto_de_kelin_no_se_confunde_con_el_saludo_automatico(almacen, cuenta):
    """Aunque Kelin ya lo haya mandado igual a otros chats y conteste al segundo, un «Hola» corto es ella."""
    respaldo(almacen, cuenta)
    cola = Cola(almacen)
    for otro in ("51999990001", "51999990002"):
        escribe(almacen, f"m-{otro}", "Hola", remitente=otro)
        almacen.ingresar([], ecos=[eco("Hola 😊", f"h-{otro}", para=otro)])
    escribe(almacen, "m1", "¿Cuánto cuesta la VIP?")
    almacen.ingresar([], ecos=[eco("Hola 😊", "h1")])
    hace(almacen, 2 * 3600)
    assert cola.tomar() is None  # Kelin ya atendió ese mensaje


def test_un_aviso_del_bot_no_acorta_la_espera_si_kelin_escribio_en_la_hora(almacen, cuenta):
    respaldo(almacen, cuenta)
    cola = Cola(almacen)
    escribe(almacen, "m1", "Hola")
    almacen.ingresar([], ecos=[eco("Hola, soy Kelin, ¿en qué te ayudo?", "k1")])
    escribe(almacen, "m2", "Te mando mi captura")
    hace(almacen, 61 * 60)
    bot_responde(cola, "Estamos confirmando tu pago")  # un aviso del bot después de Kelin
    escribe(almacen, "m3", "¿A qué hora empieza?")
    hace(almacen, 6 * 60)
    with almacen.conexion() as conn:  # Kelin escribió hace menos de 1 hora
        conn.execute("ALTER TABLE mensaje DISABLE TRIGGER revision_creciente")
        conn.execute(
            "UPDATE mensaje SET created_at=now()-interval '30 minutes' WHERE contenido->>'eco'='true'"
        )
        conn.execute("ALTER TABLE mensaje ENABLE TRIGGER revision_creciente")
    assert cola.tomar() is None  # no son 5 minutos: Kelin está en el chat


def test_despues_de_kelin_un_ok_gracias_no_reabre_la_conversacion_con_el_bot():
    ahora_ = ahora()
    turno = {
        "cuenta_palabras_activacion": ["vip"],
        "codigos": [],
        "entradas": [{"tipo": "text", "texto": "Ok gracias", "occurred_at": ahora_}],
        "historial": [
            {
                "direccion": "SALIENTE",
                "contenido": {"type": "text"},
                "occurred_at": ahora_ - timedelta(minutes=20),
            },
            {
                "direccion": "SALIENTE",
                "contenido": {"eco": True},
                "occurred_at": ahora_ - timedelta(minutes=5),
            },
        ],
        "publicaciones": [{"contenido": {"type": "EVENTO", "facts": {"nombre": "Experience"}}}],
    }
    assert not activado(turno)
    turno["historial"].pop()  # sin Kelin, la conversación con el bot sigue abierta
    assert activado(turno)
