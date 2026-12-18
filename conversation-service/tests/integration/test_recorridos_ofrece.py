"""Quien NOMBRA o ELIGE un evento de pago publicado recibe su recorrido (sin código ni relación previa).

Determinista: sin IA, solo con los datos publicados. Los eventos gratuitos, los números por guía, las redes
y los recorridos abiertos siguen como siempre."""

from datetime import timedelta
from uuid import uuid4

import pytest
from recorridos_util import Mundo, campana_ficticia, gratuita, opcion, pagada, paso, publicar, sembrar_version
from test_pago_avisado import Chat

from renaser_conversacion.dominio.modelos import ahora, nuevo_id
from renaser_conversacion.workers.cola import Cola
from renaser_conversacion.workers.envios import Despachador


class Tienda(Chat):
    """El chat completo con eventos publicados: cada uno con sus campañas (nombre, ciudad, precio)."""

    def __init__(self, almacen, cuenta):
        super().__init__(almacen, cuenta)
        self.ambito = cuenta["ambito"]

    def evento(self, nombre, campanas, *, gratuito=False, dias=5, definicion=None):
        evento_id = uuid4()
        fecha = (ahora() + timedelta(days=dias)).date().isoformat()
        dia = {
            "dia_id": str(uuid4()),
            "fecha": fecha,
            "inicio": "19:00:00",
            "fin": "21:00:00",
            "inicio_utc": "2099-01-01T14:00:00Z",
            "lugar": {"sede": "Sede de prueba", "direccion": "Av. Ficticia 1", "maps_url": None},
        }
        slug = nombre.lower().replace(" ", "-")
        publicar(
            self.almacen, self.ambito, "crm:evento", f"evento:{evento_id}", "EVENTO",
            {
                "evento_id": str(evento_id), "slug": slug, "nombre": nombre,
                "inscripcion_whatsapp": gratuito, "cierre_registro_min": 15,
                "consentimiento": {"texto": "Autorizo el uso de mis datos.", "version": "1"},
                "dias": [dia],
            },
            palabras=[nombre.lower(), slug], respuesta=f"{nombre}. Evento de prueba.",
        )  # fmt: skip
        ids = {}
        for campana, ciudad, precio, codigo in campanas:
            campana_id, _, facts = campana_ficticia(
                codigo, nombre=campana, ciudad=ciudad, acceso="GRATIS" if gratuito else "PAGO"
            )
            facts.update(evento_id=str(evento_id), dias=[dia["dia_id"]])
            if precio:
                facts.update(precio=precio, enlace_pago=f"https://pago.invalid/{codigo}")
            publicar(self.almacen, self.ambito, "crm:campana", f"campana:{campana_id}", "CAMPANA", facts)
            sembrar_version(
                self.almacen,
                self.ambito,
                campana_id,
                codigo,
                definicion or (gratuita() if gratuito else pagada()),
            )
            ids[campana] = campana_id
        return ids

    def ultimo(self):
        enviado = list(self.canal.enviados.values())[-1]
        opciones = enviado.get("buttons") or enviado.get("rows") or []
        return enviado["body"], opciones

    def titulos(self):
        return [o["title"] for o in self.ultimo()[1]]


EXPERIENCE = [
    ("Arequipa General", "Arequipa", "315.00", "aqpg2345"),
    ("Arequipa VIP", "Arequipa", "615.00", "aqpv2345"),
    ("Lima General", "Lima", "315.00", "limg2345"),
    ("Lima VIP", "Lima", "615.00", "limv2345"),
]
MASTER = [("Online", "Virtual", "29.00", "mast2345")]


@pytest.fixture
def tienda(almacen, cuenta):
    t = Tienda(almacen, cuenta)
    t.master = t.evento("Masterclass del Alquimista", MASTER)
    t.exp = t.evento("RENASER EXPERIENCE: Riqueza con Propósito", EXPERIENCE, dias=20)
    return t


async def test_hola_proximos_eventos_deja_elegir_y_llega_al_enlace_de_pago(tienda):
    await tienda.decir("Hola")
    await tienda.tocar("menu:eventos")
    cuerpo, filas = tienda.ultimo()
    assert [f["title"] for f in filas] == ["Masterclass del Alquimi…", "RENASER EXPERIENCE: Riq…"]
    assert filas[0]["id"] == f"rec:{tienda.master['Online']}"
    assert "Masterclass del Alquimista" in await tienda.tocar(filas[0]["id"])  # su primer paso
    assert "S/ 29" in await tienda.tocar(f"paso:{tienda.master['Online']}:1:bienvenida:o1")
    assert "https://pago.invalid/mast2345" in await tienda.tocar(
        f"paso:{tienda.master['Online']}:1:condiciones:o1"
    )


async def test_inscribirme_tambien_deja_elegir_y_un_evento_con_varias_campanas_pregunta_cual(tienda):
    await tienda.decir("Hola")
    await tienda.tocar("menu:inscribir")
    filas = tienda.ultimo()[1]
    evento = next(f for f in filas if f["title"].startswith("RENASER EXPERIENCE"))
    assert evento["id"].startswith("evt:")
    await tienda.tocar(evento["id"])
    assert tienda.titulos() == ["Arequipa General", "Arequipa VIP", "Lima General", "Lima VIP"]
    assert "S/ 615" in tienda.ultimo()[1][3]["description"]
    assert "Hola, te cuento de" in await tienda.tocar(f"rec:{tienda.exp['Lima VIP']}")


async def test_el_numero_1_despues_del_menu_tambien_lista_los_eventos(tienda):
    await tienda.decir("Hola")
    await tienda.decir("1")
    assert tienda.titulos() == ["Masterclass del Alquimi…", "RENASER EXPERIENCE: Riq…"]


async def test_nombrar_un_evento_con_una_campana_abre_su_recorrido(tienda):
    cuerpo = await tienda.decir("info de la masterclass del alquimista")
    assert cuerpo == "Hola, te cuento de Masterclass del Alquimista."
    assert tienda.titulos() == ["Ver condiciones"]
    assert "S/ 29" in await tienda.tocar(f"paso:{tienda.master['Online']}:1:bienvenida:o1")


async def test_nombrar_un_evento_con_varias_campanas_pregunta_cual(tienda):
    await tienda.decir("quiero ir a renaser experience")
    assert tienda.titulos() == ["Arequipa General", "Arequipa VIP", "Lima General", "Lima VIP"]
    assert tienda.ultimo()[1][0]["description"].startswith("S/ 315")
    await tienda.tocar(f"rec:{tienda.exp['Arequipa VIP']}")
    assert tienda.ultimo()[0] == "Hola, te cuento de RENASER EXPERIENCE: Riqueza con Propósito."


@pytest.mark.parametrize(
    "texto,esperadas",
    [
        ("experience VIP en Lima", ["Lima VIP"]),
        ("la VIP de Arequipa de renaser experience", ["Arequipa VIP"]),
        ("quiero la entrada general de experience en Lima", ["Lima General"]),
        ("experience en Lima", ["Lima General", "Lima VIP"]),
        ("experience VIP", ["Arequipa VIP", "Lima VIP"]),
        ("experience en Cusco", ["Arequipa General", "Arequipa VIP", "Lima General", "Lima VIP"]),
        # Los botones de la landing publicada (escuelarenaser.com/renaserexperiencia): sin la ciudad.
        (
            "Hola, quiero pagar mi entrada General (2x1) para Riqueza con Propósito.",
            ["Arequipa General", "Lima General"],
        ),
        ("Hola, quiero pagar mi entrada VIP (2x1) para Riqueza con Propósito.", ["Arequipa VIP", "Lima VIP"]),
    ],
)
async def test_la_ciudad_y_el_tipo_del_texto_acotan_las_opciones_sin_suponer(tienda, texto, esperadas):
    await tienda.decir(texto)
    if len(esperadas) == 1:  # una sola coincidencia: abre su recorrido
        assert tienda.ultimo()[0] == "Hola, te cuento de RENASER EXPERIENCE: Riqueza con Propósito."
        assert [r["campana_id"] for r in tienda.mundo.recorridos()] == [tienda.exp[esperadas[0]]]
    else:
        assert tienda.titulos() == esperadas


async def test_quiero_pagar_con_varios_eventos_pregunta_cual_y_con_uno_lo_lleva(tienda, almacen, cuenta):
    await tienda.decir("quiero pagar")
    assert tienda.titulos() == ["Masterclass del Alquimi…", "RENASER EXPERIENCE: Riq…"]
    # Un solo evento de pago vigente: directo a su recorrido.
    with almacen.conexion() as conn:
        conn.execute("DELETE FROM publicacion WHERE contenido->'facts'->>'nombre'='RENASER EXPERIENCE'")
        conn.execute(
            "DELETE FROM publicacion WHERE entidad_externa LIKE 'campana:%' "
            "AND contenido->'facts'->>'ciudad' <> 'Virtual'"
        )
    conn_texto = await tienda.decir("cómo pago")
    assert conn_texto == "Hola, te cuento de Masterclass del Alquimista."


@pytest.mark.parametrize("texto", ["quiero pagar", "cómo pago?", "me pasas el link de pago", "dónde pago"])
async def test_frases_de_pago_sin_recorrido_abierto(almacen, cuenta, texto):
    t = Tienda(almacen, cuenta)
    t.evento("Masterclass del Alquimista", MASTER)
    assert await t.decir(texto) == "Hola, te cuento de Masterclass del Alquimista."


async def test_una_campana_ya_pasada_no_se_ofrece(almacen, cuenta):
    t = Tienda(almacen, cuenta)
    t.evento("Masterclass del Alquimista", MASTER, dias=-3)
    assert "Hola, te cuento" not in await t.decir("info de la masterclass del alquimista")
    assert "Hola, te cuento" not in await t.decir("quiero pagar")


async def test_los_eventos_gratuitos_siguen_como_hoy(almacen, cuenta):
    t = Tienda(almacen, cuenta)
    t.evento("Taller gratuito de Liderazgo", [("Online", "Virtual", None, "grat2345")], gratuito=True)
    await t.decir("Hola")
    await t.tocar("menu:eventos")
    cuerpo, opciones = t.ultimo()
    assert "Taller gratuito de Liderazgo" in cuerpo
    assert [o["title"] for o in opciones] == ["📅 Próximos eventos", "📝 Inscribirme", "🙋 Una persona"]
    assert "Hola, te cuento" not in await t.decir("quiero pagar")


async def test_con_eventos_gratuitos_y_de_pago_la_lista_ofrece_ver_los_otros(almacen, cuenta):
    t = Tienda(almacen, cuenta)
    t.evento("Masterclass del Alquimista", MASTER)
    t.evento("Taller gratuito de Liderazgo", [("Online", "Virtual", None, "grat2345")], gratuito=True)
    await t.decir("Hola")
    await t.tocar("menu:eventos")
    assert t.titulos() == ["Masterclass del Alquimi…", "Ver otros eventos"]
    await t.tocar("menu:otros_eventos")
    assert "Taller gratuito de Liderazgo" in t.ultimo()[0]
    assert len(t.ultimo()[1]) == 3  # el menú de siempre


async def test_un_numero_por_guia_no_ofrece_eventos(almacen, cuenta):
    t = Tienda(almacen, cuenta)
    t.evento("Masterclass del Alquimista", MASTER)
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE cuenta_canal SET proposito='VENTAS', guia='Guía de ventas de prueba.', "
            "revision=revision+1"
        )
    assert "Hola, te cuento" not in await t.decir("info de la masterclass del alquimista")


async def test_ya_pague_se_atiende_antes_de_ofrecer(almacen, cuenta):
    from renaser_conversacion.dominio.pago_avisado import CONFIRMANDO_SIN_CAPTURA

    t = Tienda(almacen, cuenta)
    t.evento("Masterclass del Alquimista", MASTER)
    assert await t.decir("Hola, ya pagué la masterclass del alquimista") == CONFIRMANDO_SIN_CAPTURA


async def test_con_un_recorrido_abierto_el_texto_lo_sigue_atendiendo_ese_recorrido(tienda):
    await tienda.decir(f"Hola (c:{MASTER[0][3]})")
    antes = len(tienda.mundo.recorridos())
    await tienda.decir("quiero pagar")
    assert len(tienda.mundo.recorridos()) == antes == 1


async def test_el_mundo_original_sigue_igual_sin_relacion(almacen, cuenta):
    """Sin eventos de pago nombrados ni «pagar», la persona sin relación recibe el menú de siempre."""
    mundo = Mundo(almacen, cuenta)
    mundo.campana(definicion=gratuita())
    propuesta = await mundo.decir("buenas tardes, ¿qué tal?")
    assert propuesta is None


# ---- coherencia: quien ya dio su nombre, «quiero inscribirme» y mensajes seguidos ----


async def test_quien_ya_dio_su_nombre_es_saludado_por_su_nombre_y_no_se_le_piden_datos(tienda):
    await tienda.decir("Hola")
    with tienda.almacen.conexion() as conn:
        m = conn.execute(
            "SELECT id, conversacion_id, ambito FROM mensaje ORDER BY created_at LIMIT 1"
        ).fetchone()
        conn.execute(
            """INSERT INTO observacion(id,ambito,conversacion_id,mensaje_id,sujeto,campo,valor,evidencia,
            confianza) VALUES(%s,%s,%s,%s,'interlocutor','nombre','Kelin Merma','soy Kelin Merma',1)""",
            (nuevo_id(), m["ambito"], m["conversacion_id"], m["id"]),
        )
    assert (await tienda.decir("buenas")).startswith("¡Hola, Kelin! 👋")
    await tienda.tocar("menu:inscribir")
    cuerpo, filas = tienda.ultimo()
    assert cuerpo.startswith("Kelin, ya tenemos tus datos 🙌")
    assert "nombre" not in cuerpo.lower()
    assert len(filas) == 2


async def test_quiero_inscribirme_sin_decir_a_que_lista_los_eventos_de_pago(tienda):
    cuerpo = await tienda.decir("quiero inscribirme")
    assert cuerpo == "¿A cuál evento quieres inscribirte? 😊 Elige uno."
    assert "no tenemos inscripción abierta" not in cuerpo.lower()


async def test_dos_hola_casi_juntos_reciben_una_sola_respuesta(tienda):
    """El segundo «Hola» entra mientras el bot contesta el primero: la cola los junta en un solo turno."""

    tomar = tienda.turnos.cola.tomar

    def tomar_y_llega_otro(*a, **k):
        turno = tomar(*a, **k)
        tienda.turnos.cola.tomar = tomar
        tienda.almacen.ingresar([tienda.entrada("text", {"text": {"body": "Hola"}}, "Hola")])
        return turno

    tienda.almacen.ingresar([tienda.entrada("text", {"text": {"body": "Hola"}}, "Hola")])
    tienda.turnos.cola.tomar = tomar_y_llega_otro
    while await tienda.turnos.una_vez():
        pass
    despacho = Despachador(tienda.almacen, tienda.canal)
    while despacho.una_vez():
        pass
    assert len(tienda.canal.enviados) == 1


async def test_un_mensaje_vacio_justo_despues_no_repite_el_saludo(tienda):
    await tienda.decir("Hola bro")
    antes = len(tienda.canal.enviados)
    with pytest.raises(AssertionError):  # el turno se atiende en silencio: no sale nada
        await tienda.mandar("unsupported", {})
    assert len(tienda.canal.enviados) == antes


async def test_una_foto_justo_despues_si_se_atiende(tienda):
    await tienda.decir("Hola")
    assert await tienda.mandar("image", {"image": {"id": "m1", "mime_type": "image/jpeg"}})


async def test_tocar_reenviar_el_enlace_si_lo_vuelve_a_mandar(tienda):
    online = tienda.master["Online"]
    await tienda.tocar(f"rec:{online}")
    await tienda.tocar(f"paso:{online}:1:bienvenida:o1")
    primero = await tienda.tocar(f"paso:{online}:1:condiciones:o1")
    antes = len(tienda.canal.enviados)
    assert await tienda.tocar(f"paso:{online}:1:checkout:o1") is not None
    assert len(tienda.canal.enviados) == antes + 1 and "pago.invalid" in primero


AYUDA = "Hola, necesito ayuda con el pago de la masterclass del Alquimista del 19 y 20 de diciembre (S/ 29)."


@pytest.fixture
def con_metodos(almacen, cuenta):
    """Las opciones aprobadas del recorrido externo. Solo la campaña de la masterclass ofrece Yape."""
    t = Tienda(almacen, cuenta)
    definicion = seleccion_de_pago()
    t.master = t.evento("Masterclass del Alquimista", MASTER, definicion=definicion)
    t.exp = t.evento("Riqueza con Propósito", EXPERIENCE)
    return t


def seleccion_de_pago():
    definicion = pagada()
    definicion["pasos"][0]["opciones"] = [opcion("o1", "Quiero pagar", "IR_A_PASO", paso="formas")]
    definicion["pasos"].append(
        paso(
            "formas",
            "CONDICIONES",
            "¿Cómo prefieres pagar los {{precio}}?",
            [
                opcion("o1", "💳 Tarjeta", "ENLACE_PAGO"),
                opcion("o2", "📱 Yape", "IR_A_PASO", paso="instrucciones"),
                opcion("o3", "Tengo una duda", "DERIVAR"),
            ],
        )
    )
    definicion["pasos"].append(
        paso(
            "instrucciones",
            "CHECKOUT",
            "Instrucciones aprobadas para Yape.",
            [opcion("ok", "Ya pagué", "DERIVAR")],
        )
    )
    return definicion


async def test_metodos_de_la_landing_y_seguimiento(con_metodos):
    t = con_metodos
    cuerpo = await t.decir(AYUDA)
    assert "29" in cuerpo and t.titulos() == ["💳 Tarjeta", "📱 Yape", "Tengo una duda"]
    assert t.atencion() == "AUTOMATICA"
    detalle = await t.decir("Hola más información por favor")
    assert "Masterclass del Alquimista" in detalle and "19:00" in detalle and cuerpo in detalle
    assert t.titulos()[:2] == ["💳 Tarjeta", "📱 Yape"]
    assert "Instrucciones aprobadas para Yape" in await t.tocar(t.ultimo()[1][1]["id"])


async def test_metodos_tras_mencionar_el_evento(con_metodos):
    t = con_metodos
    await t.decir("Me interesa la masterclass del Alquimista")
    await t.decir("¿Qué tipos de pago tienen?")
    assert t.titulos()[:2] == ["💳 Tarjeta", "📱 Yape"]
    assert "pago.invalid/mast2345" in await t.tocar(t.ultimo()[1][0]["id"])


async def test_metodos_en_un_mismo_turno(con_metodos):
    t = con_metodos
    t.almacen.ingresar([t.entrada("text", {"text": {"body": AYUDA}}, AYUDA)])
    await t.decir("Hola más información por favor")
    assert t.titulos()[:2] == ["💳 Tarjeta", "📱 Yape"]


@pytest.mark.parametrize(
    "texto",
    ["No puedo pagar con tarjeta", "Me sale un error al pagar", "Ayuda con el pago, quiero un asesor"],
)
async def test_fallo_real_conserva_el_pase_humano(con_metodos, texto):
    await con_metodos.decir(texto + " de la Masterclass del Alquimista")
    assert con_metodos.atencion() == "PENDIENTE_HUMANO"


async def test_metodos_al_volver_del_pase_antiguo(con_metodos, monkeypatch):

    t = con_metodos
    # El primer mensaje lo atendió la versión anterior del worker, sin selector directo.
    with monkeypatch.context() as m:
        m.setattr("renaser_conversacion.dominio.recorridos.consulta_de_metodos", lambda _: None)
        await t.decir(AYUDA)
    assert t.atencion() == "PENDIENTE_HUMANO"
    texto = "Hola más información por favor"
    t.almacen.ingresar([t.entrada("text", {"text": {"body": texto}}, texto)])
    assert Cola(t.almacen).devolver_sin_atender(0) == 1
    assert await t.turnos.una_vez()
    assert Despachador(t.almacen, t.canal).una_vez()
    assert t.titulos()[:2] == ["💳 Tarjeta", "📱 Yape"]


async def test_metodos_usan_el_evento_del_mismo_turno(con_metodos):
    t = con_metodos
    texto = "Me interesa la Masterclass del Alquimista"
    t.almacen.ingresar([t.entrada("text", {"text": {"body": texto}}, texto)])
    await t.decir("¿Cuáles son los métodos de pago?")
    assert t.titulos()[:2] == ["💳 Tarjeta", "📱 Yape"]


async def test_metodos_no_sustituyen_el_aviso_de_pago(con_metodos):
    t = con_metodos
    await t.decir(AYUDA)
    await t.decir("Ya pagué")
    assert t.atencion() == "PENDIENTE_HUMANO"
    assert "confirmando" in t.ultimo()[0]


async def test_metodos_no_adivinan_el_evento(con_metodos):
    t = con_metodos
    await t.decir("¿Aceptan otros métodos de pago?")
    assert "💳 Tarjeta" not in t.titulos()
    assert len(t.titulos()) == 2


@pytest.mark.parametrize("primero", ["Ya pagué", "No me deja pagar con tarjeta"])
async def test_metodos_no_ocultan_un_problema_del_mismo_turno(con_metodos, primero):
    t = con_metodos
    t.almacen.ingresar([t.entrada("text", {"text": {"body": primero}}, primero)])
    await t.decir("¿Qué formas de pago hay para la Masterclass del Alquimista?")
    assert t.atencion() == "PENDIENTE_HUMANO"
    assert "💳 Tarjeta" not in t.titulos()


async def test_sin_metodos_publicados_en_ninguna_campana_la_ayuda_pasa_al_equipo(tienda):
    await tienda.decir("Necesito ayuda con el pago")
    assert tienda.atencion() == "PENDIENTE_HUMANO"


async def test_metodos_y_detalles_en_un_turno_con_bienvenida_abierta(con_metodos):
    t = con_metodos
    await t.decir("Me interesa la Masterclass del Alquimista")
    t.almacen.ingresar([t.entrada("text", {"text": {"body": AYUDA}}, AYUDA)])
    detalle = await t.decir("Hola más información por favor")
    assert "Masterclass del Alquimista" in detalle and "19:00" in detalle
    assert t.titulos()[:2] == ["💳 Tarjeta", "📱 Yape"]
