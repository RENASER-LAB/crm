"""Propósito por cuenta en el portero (spec 016): qué hace con un mensaje directo que ninguna regla
atendió."""

from datetime import UTC, datetime, timedelta
from urllib.parse import parse_qs, unquote, urlparse

import pytest
from portero_util import crear_cuenta, crear_regla, crear_regla_generica
from test_portero_catalogo import CRM, cuenta_json, lector, regla_json

from renaser_conversacion.portero import datos
from renaser_conversacion.portero.ajustes import AjustesPortero
from renaser_conversacion.portero.canales.puerto import EventoEntrante, Persona, TipoEvento, evento_id
from renaser_conversacion.portero.workers.bot import BotFalso
from renaser_conversacion.portero.workers.eventos import Procesador

IG_A, IG_B = "17841400000000001", "17841400000000002"
CAMP_A, CAMP_B = "k3m9x2ab", "p7q2c4dd"


def evento(mid, texto="hola", cuenta=IG_A, persona="9001", tipo=TipoEvento.MENSAJE, **kw):
    return EventoEntrante(
        evento_id=evento_id("instagram", cuenta, mid),
        red="instagram",
        cuenta_externa=cuenta,
        tipo=tipo,
        ocurrio_en=datetime.now(UTC),
        persona=Persona(persona, "rosa_ig"),
        texto=texto,
        mensaje_id=mid,
        **kw,
    )


def comentario(cid, texto="CATÁLOGO", cuenta=IG_A, persona="9001"):
    return EventoEntrante(
        evento_id=evento_id("instagram", cuenta, cid),
        red="instagram",
        cuenta_externa=cuenta,
        tipo=TipoEvento.COMENTARIO,
        ocurrio_en=datetime.now(UTC),
        persona=Persona(persona, "rosa_ig"),
        texto=texto,
        comentario_id=cid,
        publicacion="reel1",
    )


def guardar(almacen, cuenta, *eventos):
    with almacen.conexion() as conn:
        for ev in eventos:
            datos.guardar_evento(conn, cuenta, ev)


def sql(almacen, texto, params=()):
    with almacen.conexion() as conn:
        cur = conn.execute(texto, params)
        return cur.fetchall() if cur.description else []


def procesador(almacen):
    bot = BotFalso()
    return bot, Procesador(almacen, bot, AjustesPortero(), numero_whatsapp="51999000111")


def cuenta(almacen, ig=IG_A, **kw):
    return crear_cuenta(almacen, "instagram", ig, canal=True, **kw)


# ------------------------------------------------------------------ NINGUNO: falla seguro
@pytest.mark.parametrize(
    "kw",
    [
        {},  # una cuenta nueva: NINGUNO por defecto
        {"proposito": "NINGUNO"},
        {"proposito": "RARO", "campana": CAMP_A},  # un tipo que esta versión no conoce
        {"proposito": "EVENTO"},  # EVENTO sin campaña
        {"proposito": "EVENTO", "campana": CAMP_A, "valido": False, "motivo": "La campaña está archivada."},
    ],
    ids=["por-defecto", "ninguno", "tipo-desconocido", "evento-sin-campana", "campana-archivada"],
)
def test_ninguno_nunca_llama_al_bot_y_deja_el_porque_en_el_registro(almacen, kw):
    c = cuenta(almacen, **kw)
    bot, p = procesador(almacen)
    guardar(almacen, c, evento("m1", "hola, ¿qué eventos tienen?"), evento("m2", "¿precio?"))
    assert p.pasar() == 2
    assert bot.eventos == []  # SC-002: cero llamadas al bot
    assert {e["estado"] for e in sql(almacen, "SELECT estado FROM portero_evento")} == {"PROCESADO"}
    filas = sql(almacen, "SELECT * FROM portero_interaccion ORDER BY creado_en")
    assert len(filas) == 2 and all(f["regla_id"] is None and f["resultado"] == "IGNORADO" for f in filas)
    assert all("no se contestó" in f["motivo"].lower() for f in filas)
    assert filas[0]["tipo"] == "MENSAJE" and filas[0]["texto"] == "hola, ¿qué eventos tienen?"
    # El Registro del CRM se entera: queda un sobre con el resumen.
    assert sql(almacen, "SELECT 1 FROM portero_sobre WHERE tipo='interacciones'")


def test_ninguno_no_frena_la_baja_los_botones_ni_las_lecturas(almacen):
    c = cuenta(almacen)
    bot, p = procesador(almacen)
    guardar(
        almacen,
        c,
        evento("m1", "baja"),
        evento("b1", None, tipo=TipoEvento.BOTON, payload="cat:ver"),
        evento("l1", None, tipo=TipoEvento.LEIDO, marca="m1"),
    )
    p.pasar()
    assert sorted(e["tipo"] for e in bot.eventos) == ["BOTON", "LEIDO", "MENSAJE"]
    assert next(e for e in bot.eventos if e["tipo"] == "MENSAJE")["texto"] == "baja"


def test_cuenta_pausada_no_contesta_con_ningun_proposito(almacen):
    c = cuenta(almacen, estado="PAUSADA", proposito="EVENTO", campana=CAMP_A)
    bot, p = procesador(almacen)
    guardar(almacen, c, evento("m1"))
    p.pasar()
    assert bot.eventos == []


# ------------------------------------------------------------------ EVENTO
def test_evento_entrega_el_mensaje_con_la_campana_de_la_cuenta(almacen):
    c = cuenta(almacen, proposito="EVENTO", campana=CAMP_A)
    bot, p = procesador(almacen)
    guardar(almacen, c, evento("m1", "hola"), evento("h1", None, mencion_historia="st1"))
    p.pasar()
    assert [e["campana_codigo"] for e in bot.eventos] == [CAMP_A, CAMP_A]
    assert not sql(
        almacen, "SELECT 1 FROM portero_interaccion"
    )  # lo atiende el bot, no el Registro del portero


def test_los_botones_de_una_cuenta_de_evento_llevan_su_campana(almacen):
    c = cuenta(almacen, proposito="EVENTO", campana=CAMP_A)
    bot, p = procesador(almacen)
    guardar(almacen, c, evento("b1", None, tipo=TipoEvento.BOTON, payload="paso:x"))
    p.pasar()
    assert bot.eventos[0]["tipo"] == "BOTON" and bot.eventos[0]["campana_codigo"] == CAMP_A


def test_aislamiento_entre_dos_cuentas_con_campanas_distintas_y_una_regla_para_todas(almacen):
    """El caso del dueño: una regla TODAS con «la campaña de la cuenta» ofrece en cada una lo suyo."""
    a = cuenta(almacen, IG_A, proposito="EVENTO", campana=CAMP_A)
    b = cuenta(almacen, IG_B, proposito="EVENTO", campana=CAMP_B)
    crear_regla_generica(
        almacen,
        None,  # todas las cuentas
        "CUALQUIER_DM",
        [
            {"tipo": "ENVIAR_DM", "texto": "¡Hola! Te cuento más por WhatsApp."},
            {"tipo": "PASAR_A_WHATSAPP", "texto": "Ir"},
        ],
        campana_modo="CUENTA",
    )
    bot, p = procesador(almacen)
    guardar(almacen, a, evento("m1", "hola", cuenta=IG_A, persona="1"))
    guardar(almacen, b, evento("m2", "hola", cuenta=IG_B, persona="2"))
    assert p.pasar() == 2
    por_cuenta = {d["cuenta_externa"]: d for d in bot.eventos}
    assert por_cuenta[IG_A]["campana_codigo"] == CAMP_A and por_cuenta[IG_B]["campana_codigo"] == CAMP_B
    for ig, camp in ((IG_A, CAMP_A), (IG_B, CAMP_B)):
        url = por_cuenta[ig]["contenido_inicial"]["botones"][0]["url"]
        texto = unquote(parse_qs(urlparse(url).query)["text"][0])
        assert f"(c:{camp})" in texto, texto
        other = CAMP_B if camp == CAMP_A else CAMP_A
        assert f"(c:{other})" not in texto
    # Y lo que se guarda para el CRM (contacto y «ya la recibió») lleva la campaña efectiva, no una de la
    # otra cuenta.
    efectivas = {
        r["cuenta_id"]: r["campana_codigo"] for r in sql(almacen, "SELECT * FROM portero_interaccion")
    }
    assert efectivas == {a: CAMP_A, b: CAMP_B}


def test_una_regla_para_todas_sobre_una_cuenta_sin_campana_actua_sin_ofrecer_ninguna(almacen):
    n = cuenta(almacen)  # NINGUNO
    crear_regla_generica(
        almacen,
        None,
        "CUALQUIER_DM",
        [{"tipo": "ENVIAR_DM", "texto": "Hola"}],
        campana_modo="CUENTA",
    )
    bot, p = procesador(almacen)
    guardar(almacen, n, evento("m1"))
    p.pasar()
    (d,) = bot.eventos
    assert d["tipo"] == "DISPARO" and "campana_codigo" not in d  # la regla manda, pero no inventa una campaña


def test_una_campana_explicita_en_una_regla_para_todas_se_respeta(almacen):
    a = cuenta(almacen, IG_A, proposito="EVENTO", campana=CAMP_A)
    crear_regla_generica(
        almacen, None, "CUALQUIER_DM", [{"tipo": "ENVIAR_DM", "texto": "Hola"}], campana=CAMP_B,
    )  # fmt: skip
    bot, p = procesador(almacen)
    guardar(almacen, a, evento("m1"))
    p.pasar()
    (d,) = bot.eventos
    assert d["campana_codigo"] == CAMP_B


def test_una_regla_que_solo_etiqueta_sigue_por_el_proposito_de_la_cuenta(almacen):
    a = cuenta(almacen, proposito="EVENTO", campana=CAMP_A)
    n = cuenta(almacen, IG_B)
    crear_regla_generica(
        almacen, None, "CUALQUIER_DM", [{"accion": "ETIQUETAR", "etiqueta": "interes"}], campana_modo="CUENTA"
    )
    bot, p = procesador(almacen)
    guardar(almacen, a, evento("m1", cuenta=IG_A, persona="1"))
    guardar(almacen, n, evento("m2", cuenta=IG_B, persona="2"))
    p.pasar()
    assert [(e["cuenta_externa"], e["campana_codigo"]) for e in bot.eventos] == [
        (IG_A, CAMP_A)
    ]  # la otra: NINGUNO


# ------------------------------------------------------------------ HUMANO y SOLO_ENLACE
def test_humano_pasa_la_conversacion_a_una_persona(almacen):
    c = cuenta(almacen, proposito="HUMANO")
    bot, p = procesador(almacen)
    guardar(almacen, c, evento("m1", "necesito hablar con alguien"))
    p.pasar()
    (e,) = bot.eventos
    assert e["tipo"] == "MENSAJE" and e["derivar_humano"] is True
    (i,) = sql(almacen, "SELECT * FROM portero_interaccion")
    assert i["resultado"] == "DERIVADO"


def test_solo_enlace_manda_un_texto_fijo_con_el_boton_a_whatsapp_una_vez_cada_24_horas(almacen):
    c = cuenta(
        almacen,
        proposito="SOLO_ENLACE",
        campana=CAMP_A,
        texto="Escríbenos por WhatsApp",
        boton="Ir a WhatsApp",
    )
    bot, p = procesador(almacen)
    guardar(almacen, c, evento("m1", "hola"), evento("m2", "¿hay alguien?"))
    p.pasar()
    (d,) = bot.eventos  # el segundo mensaje no repite el enlace
    assert d["tipo"] == "DISPARO" and d["contenido_inicial"]["texto"] == "Escríbenos por WhatsApp"
    boton = d["contenido_inicial"]["botones"][0]
    assert boton["titulo"] == "Ir a WhatsApp"
    texto = unquote(parse_qs(urlparse(boton["url"]).query)["text"][0])
    assert f"(c:{CAMP_A})" in texto and "(r:" in texto and urlparse(boton["url"]).path == "/51999000111"
    assert d["campana_codigo"] == CAMP_A and d["ventana"] == "MENSAJERIA_24H" and d["texto_origen"] == "hola"
    motivos = [i["motivo"] for i in sql(almacen, "SELECT * FROM portero_interaccion ORDER BY creado_en")]
    assert "no se repite" in motivos[1]
    # Pasadas las 24 horas se vuelve a mandar.
    p.reloj = lambda: datetime.now(UTC) + timedelta(hours=25)
    guardar(almacen, c, evento("m3", "hola otra vez"))
    p.pasar()
    assert len(bot.eventos) == 2


def test_solo_enlace_sin_numero_de_whatsapp_no_inventa_un_enlace(almacen):
    c = cuenta(almacen, proposito="SOLO_ENLACE")
    bot = BotFalso()
    p = Procesador(almacen, bot, AjustesPortero(), numero_whatsapp="")
    guardar(almacen, c, evento("m1"))
    p.pasar()
    assert bot.eventos == []
    (i,) = sql(almacen, "SELECT * FROM portero_interaccion")
    assert "enlace" in i["motivo"]


# ------------------------------------------------------------------ continuar lo que una regla abrió
def test_quien_contesta_a_un_mensaje_de_una_regla_con_campana_sigue_con_el_bot_aunque_la_cuenta_sea_ninguno(
    almacen,
):
    c = cuenta(almacen)  # NINGUNO
    crear_regla(almacen, c)  # comentario «catalogo» -> DM con la campaña cat-oct
    bot, p = procesador(almacen)
    guardar(almacen, c, comentario("c1"))
    p.pasar()
    assert bot.eventos[0]["tipo"] == "DISPARO"
    guardar(almacen, c, evento("m1", "gracias, ¿cuándo es?"))
    p.pasar()
    assert bot.eventos[1]["tipo"] == "MENSAJE" and bot.eventos[1]["campana_codigo"] == "cat-oct"
    # Pasadas 24 horas es un mensaje directo como cualquiera: manda el propósito (NINGUNO).
    p.reloj = lambda: datetime.now(UTC) + timedelta(hours=25)
    guardar(almacen, c, evento("m2", "otra duda"))
    p.pasar()
    assert len(bot.eventos) == 2


def test_otra_persona_no_hereda_la_conversacion_de_otra(almacen):
    c = cuenta(almacen)
    crear_regla(almacen, c)
    bot, p = procesador(almacen)
    guardar(almacen, c, comentario("c1", persona="9001"))
    p.pasar()
    guardar(almacen, c, evento("m1", "hola", persona="9002"))
    p.pasar()
    assert [e["tipo"] for e in bot.eventos] == ["DISPARO"]


# ---------------------------------------------------- el catálogo y la carrera con los mensajes en vuelo
def aplicar(almacen, **cuenta_kw):
    crm = CRM()
    crm.catalogo |= {"cuentas": [cuenta_json(**cuenta_kw)], "reglas": []}
    return lector(almacen, crm).sincronizar()


def proposito_json(tipo="EVENTO", campana=CAMP_A, valido=True, motivo=None, **kw):
    return {
        "tipo": tipo,
        "valido": valido,
        "motivo": motivo,
        "campana": {"codigo": campana} if campana else None,
        **kw,
    }


def test_el_catalogo_trae_el_proposito_y_un_cambio_con_la_misma_revision_tambien_se_aplica(almacen):
    aplicar(almacen, revision=5, proposito=proposito_json())
    (f,) = sql(almacen, "SELECT * FROM portero_cuenta")
    assert (f["proposito"], f["proposito_campana_codigo"], f["proposito_valido"]) == ("EVENTO", CAMP_A, True)
    # Se archivó la campaña: el CRM no sube la revisión de la cuenta, pero la publica como no válida.
    aplicar(
        almacen, revision=5, proposito=proposito_json(campana=None, valido=False, motivo="Está archivada.")
    )
    (f,) = sql(almacen, "SELECT * FROM portero_cuenta")
    assert (
        f["revision"] == 5 and f["proposito_valido"] is False and f["proposito_motivo"] == "Está archivada."
    )
    assert f["proposito_campana_codigo"] is None


def test_un_crm_sin_proposito_deja_la_cuenta_en_ninguno(almacen):
    aplicar(almacen, revision=1)
    (f,) = sql(almacen, "SELECT proposito, proposito_valido FROM portero_cuenta")
    assert (f["proposito"], f["proposito_valido"]) == ("NINGUNO", True)


def test_un_cambio_del_catalogo_aplica_al_mensaje_siguiente_y_nunca_queda_a_medias(almacen):
    aplicar(almacen, revision=1, proposito=proposito_json())
    c = sql(almacen, "SELECT id FROM portero_cuenta")[0]["id"]
    bot, p = procesador(almacen)
    guardar(almacen, c, evento("m1"))
    p.pasar()
    assert [e["campana_codigo"] for e in bot.eventos] == [CAMP_A]
    # Llega el cambio (otra campaña) y después un mensaje: usa SOLO la nueva, nunca una mezcla.
    aplicar(almacen, revision=2, proposito=proposito_json(campana=CAMP_B))
    guardar(almacen, c, evento("m2"))
    p.pasar()
    assert [e["campana_codigo"] for e in bot.eventos] == [CAMP_A, CAMP_B]
    # Y si el CRM dice que la cuenta ya no tiene propósito válido, el mensaje siguiente no llega al bot.
    aplicar(almacen, revision=3, proposito=proposito_json(campana=None, valido=False, motivo="Se archivó."))
    guardar(almacen, c, evento("m3"))
    p.pasar()
    assert len(bot.eventos) == 2


def test_una_regla_del_catalogo_con_campana_de_la_cuenta_y_otra_archivada(almacen):
    crm = CRM()
    crm.catalogo |= {
        "cuentas": [cuenta_json(proposito=proposito_json())],
        "reglas": [
            regla_json("regla:1", campana=None, campana_modo="CUENTA"),
            regla_json(
                "regla:2",
                campana={"id": "00000000-0000-7000-8000-000000000001", "codigo": CAMP_B},
                campana_modo="EXPLICITA",
            ),
        ],
    }
    cat = lector(almacen, crm)
    cat.sincronizar()
    filas = {f["campana_modo"]: f["campana_codigo"] for f in sql(almacen, "SELECT * FROM portero_regla")}
    assert filas == {"CUENTA": None, "EXPLICITA": CAMP_B}
    # Archivan la campaña explícita: el CRM la manda como «ninguna» con la misma versión de la regla.
    crm.catalogo["reglas"][1] = regla_json("regla:2", campana=None, campana_modo="EXPLICITA")
    cat.etag, cat.revision = None, 0
    cat.sincronizar()
    filas = {f["campana_modo"]: f["campana_codigo"] for f in sql(almacen, "SELECT * FROM portero_regla")}
    assert filas == {"CUENTA": None, "EXPLICITA": None}
