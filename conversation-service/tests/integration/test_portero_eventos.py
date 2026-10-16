"""Procesador de eventos: del comentario guardado a la respuesta pública, el DISPARO y el contacto al CRM."""

from datetime import UTC, datetime, timedelta

import pytest
from portero_util import CLAVE, crear_cuenta, crear_regla, crear_regla_generica

from renaser_conversacion.dominio.modelos import nuevo_id
from renaser_conversacion.portero import datos
from renaser_conversacion.portero.ajustes import AjustesPortero
from renaser_conversacion.portero.canales.puerto import EventoEntrante, Persona, TipoEvento, evento_id
from renaser_conversacion.portero.workers.bot import BotFalso
from renaser_conversacion.portero.workers.eventos import Procesador, evento_para_bot  # noqa: F401

IG = "17841400000000001"


def comentario(cid="c1", texto="CATÁLOGO!!", persona="9001", hace=timedelta(0), pub="reel1"):
    return EventoEntrante(
        evento_id=evento_id("instagram", IG, cid),
        red="instagram",
        cuenta_externa=IG,
        tipo=TipoEvento.COMENTARIO,
        ocurrio_en=datetime.now(UTC) - hace,
        persona=Persona(persona, "rosa_ig"),
        texto=texto,
        comentario_id=cid,
        publicacion=pub,
    )


def mensaje(mid="m1", texto="hola", tipo=TipoEvento.MENSAJE, **kw):
    return EventoEntrante(
        evento_id=evento_id("instagram", IG, mid),
        red="instagram",
        cuenta_externa=IG,
        tipo=tipo,
        ocurrio_en=datetime.now(UTC),
        persona=Persona("9001", "rosa_ig"),
        texto=texto,
        mensaje_id=mid,
        **kw,
    )


@pytest.fixture
def mundo(almacen):
    # Una cuenta de evento (spec 016): lo que ninguna regla atiende sigue al bot con la campaña de la cuenta.
    cuenta = crear_cuenta(almacen, "instagram", IG, canal=True, proposito="EVENTO", campana="k3m9x2ab")
    bot = BotFalso()
    p = Procesador(almacen, bot, AjustesPortero(), numero_whatsapp="51999000111")
    return almacen, cuenta, bot, p


def guardar(almacen, cuenta, *eventos):
    with almacen.conexion() as conn:
        for ev in eventos:
            datos.guardar_evento(conn, cuenta, ev)


def sql(almacen, texto, params=()):
    with almacen.conexion() as conn:
        cur = conn.execute(texto, params)
        return cur.fetchall() if cur.description else []


def test_comentario_que_coincide_responde_en_publico_dispara_al_bot_y_avisa_al_crm(mundo):
    almacen, cuenta, bot, p = mundo
    regla = crear_regla(almacen, cuenta)
    guardar(almacen, cuenta, comentario())
    assert p.pasar() == 1
    (i,) = sql(almacen, "SELECT * FROM portero_interaccion")
    assert (
        i["resultado"] == "COINCIDIO"
        and i["pierna_publica"] == "PENDIENTE"
        and i["pierna_privada"] == "PENDIENTE"
    )
    assert i["regla_id"] == regla and "catalogo" in i["motivo"].lower() or "Coincidió" in i["motivo"]
    # pública: en la cola del portero, con una variación aprobada
    (e,) = sql(almacen, "SELECT * FROM portero_envio")
    assert e["clase"] == "PUBLICA" and e["cuerpo"]["contenido"]["texto"].startswith("¡Gracias!")
    assert i["envio_publico_id"] == e["id"]
    # privada: DISPARO al bot, con la regla, la campaña y la etiqueta
    (d,) = bot.eventos
    assert (
        d["tipo"] == "DISPARO" and d["evento_id"] == f"instagram:{IG}:c1:disparo" and d["red"] == "INSTAGRAM"
    )
    assert d["comentario_id"] == "c1" and d["campana_codigo"] == "cat-oct" and d["etiqueta"] == "catalogo"
    assert d["contenido_inicial"] == {
        "texto": "Aquí tienes el catálogo",
        "botones": [{"titulo": "Recibir catálogo", "payload": "cat:ver"}],
    }
    assert d["ventana"] == "PRIVADA_7D" and d["regla_id"] == str(regla) and len(d["crudo_hash"]) == 64
    # contacto de red para el CRM, con campaña y etiqueta, y el embudo
    (s,) = sql(almacen, "SELECT * FROM portero_sobre WHERE cuerpo ? 'contactos'")
    c = s["cuerpo"]["contactos"][0]
    assert (c["campana"], c["etiqueta"], c["id_externo"]) == ("cat-oct", "catalogo", "9001")
    assert c["cuenta"] == f"cuenta:instagram:{IG}" and c["regla"] == str(regla)
    # El embudo cuenta personas que de verdad avanzaron: nada salió todavía, solo el comentario coincidió.
    p.agregados_para_el_crm()
    etapas = {r["etapa"]: r["personas"] for r in sql(almacen, "SELECT * FROM portero_embudo_dia")}
    assert etapas == {"COMENTARIO": 1}
    assert sql(almacen, "SELECT estado FROM portero_evento")[0]["estado"] == "PROCESADO"


def test_reprocesar_o_repetir_el_evento_no_duplica_nada(mundo):
    almacen, cuenta, bot, p = mundo
    crear_regla(almacen, cuenta)
    for _ in range(3):
        guardar(almacen, cuenta, comentario())
        p.pasar()
    assert len(bot.eventos) == 1 and len(sql(almacen, "SELECT * FROM portero_envio")) == 1
    assert (
        len(sql(almacen, "SELECT * FROM portero_sobre WHERE cuerpo ? 'contactos'")) == 1
        and len(sql(almacen, "SELECT * FROM portero_interaccion")) == 1
    )
    # aunque el evento se marque pendiente otra vez, la interacción ya existe: nada se repite
    sql(almacen, "UPDATE portero_evento SET estado='PENDIENTE'")
    p.pasar()
    assert len(bot.eventos) == 1 and len(sql(almacen, "SELECT * FROM portero_envio")) == 1


def test_dos_reglas_coinciden_gana_la_de_mayor_prioridad_y_hay_una_sola_privada(mundo):
    almacen, cuenta, bot, p = mundo
    ganadora = crear_regla(almacen, cuenta, prioridad=5, campana="a")
    perdedora = crear_regla(almacen, cuenta, prioridad=50, campana="b")
    guardar(almacen, cuenta, comentario())
    p.pasar()
    assert len(bot.eventos) == 1 and bot.eventos[0]["regla_id"] == str(ganadora)
    por_regla = {str(i["regla_id"]): i for i in sql(almacen, "SELECT * FROM portero_interaccion")}
    assert por_regla[str(ganadora)]["resultado"] == "COINCIDIO"
    assert (
        por_regla[str(perdedora)]["resultado"] == "IGNORADO"
        and "ganó otra regla" in por_regla[str(perdedora)]["motivo"]
    )


def test_no_coincide_deja_el_motivo_y_no_envia_nada(mundo):
    almacen, cuenta, bot, p = mundo
    crear_regla(almacen, cuenta)
    guardar(
        almacen,
        cuenta,
        comentario("c1", "precio"),
        comentario("c2", "no quiero catálogo"),
        comentario("c3", "x", pub="otro"),
    )
    p.pasar()
    motivos = [i["motivo"] for i in sql(almacen, "SELECT * FROM portero_interaccion ORDER BY id_externo")]
    assert "No coincidió" in motivos[0] and "excluye" in motivos[1]
    assert (
        bot.eventos == []
        and sql(almacen, "SELECT * FROM portero_envio") == []
        and sql(almacen, "SELECT * FROM portero_sobre WHERE cuerpo ? 'contactos'") == []
    )


def test_cuenta_pausada_no_contesta_y_lo_dice(mundo):
    almacen, cuenta, bot, p = mundo
    crear_regla(almacen, cuenta)
    sql(almacen, "UPDATE portero_cuenta SET estado='PAUSADA'")
    guardar(almacen, cuenta, comentario(), mensaje())
    p.pasar()
    (i,) = sql(almacen, "SELECT * FROM portero_interaccion")
    assert i["resultado"] == "IGNORADO" and "pausada" in i["motivo"]
    assert bot.eventos == [] and sql(almacen, "SELECT * FROM portero_envio") == []
    assert {e["estado"] for e in sql(almacen, "SELECT estado FROM portero_evento")} == {"PROCESADO"}
    sql(almacen, "UPDATE portero_cuenta SET estado='REQUIERE_RECONEXION'")
    guardar(almacen, cuenta, comentario("c2"))
    p.pasar()
    assert any("reconectar" in i["motivo"] for i in sql(almacen, "SELECT * FROM portero_interaccion"))


def test_si_el_bot_no_responde_se_deshace_todo_y_se_reintenta(mundo):
    almacen, cuenta, bot, p = mundo
    crear_regla(almacen, cuenta)
    guardar(almacen, cuenta, comentario())
    bot.disponible = False
    assert p.pasar() == 0
    assert sql(almacen, "SELECT estado FROM portero_evento")[0]["estado"] == "PENDIENTE"
    for tabla in ("portero_interaccion", "portero_envio"):
        assert sql(almacen, f"SELECT * FROM {tabla}") == [], tabla  # noqa: S608
    bot.disponible = True
    assert p.pasar() == 1
    assert len(bot.eventos) == 1 and len(sql(almacen, "SELECT * FROM portero_envio")) == 1


def test_mensajes_botones_y_lecturas_van_al_bot_con_su_forma(mundo):
    almacen, cuenta, bot, p = mundo
    guardar(
        almacen,
        cuenta,
        mensaje("m1", "hola", mencion_historia="h1", ref="catalogo"),
        mensaje("b1", "Ver", tipo=TipoEvento.BOTON, payload="cat:ver"),
        mensaje("l1", None, tipo=TipoEvento.LEIDO, marca="m1"),
    )
    p.pasar()
    por_tipo = {e["tipo"]: e for e in bot.eventos}
    m = por_tipo["MENSAJE"]
    assert (
        m["mensaje_id"] == "m1"
        and m["texto"] == "hola"
        and m["mencion_historia"] == "h1"
        and m["ref"] == "catalogo"
    )
    assert m["persona"] == {"id_externo": "9001", "usuario": "rosa_ig"} and m["red"] == "INSTAGRAM"
    assert por_tipo["BOTON"]["payload"] == "cat:ver" and por_tipo["LEIDO"]["marca"] == "m1"
    assert "nombre" not in m["persona"]


def test_orden_por_persona_si_falla_uno_no_se_adelanta_el_siguiente(mundo):
    almacen, cuenta, bot, p = mundo
    guardar(almacen, cuenta, mensaje("m1", "uno"), mensaje("m2", "dos"))
    bot.respuestas = [503]
    p.pasar()
    assert bot.eventos == [] and {e["estado"] for e in sql(almacen, "SELECT estado FROM portero_evento")} == {
        "PENDIENTE"
    }
    p.pasar()
    assert [e["texto"] for e in bot.eventos] == ["uno", "dos"]


def test_rechazo_definitivo_del_bot_deja_el_evento_fallido(mundo):
    almacen, cuenta, bot, p = mundo
    guardar(almacen, cuenta, mensaje("m1"))
    bot.respuestas = [422]
    p.pasar()
    e = sql(almacen, "SELECT * FROM portero_evento")[0]
    assert e["estado"] == "FALLIDO" and "422" in e["error"]


def test_comentario_de_hace_8_dias_la_privada_vence_y_no_sale_nada(mundo):
    almacen, cuenta, bot, p = mundo
    crear_regla(almacen, cuenta)
    guardar(almacen, cuenta, comentario(hace=timedelta(days=8)))
    p.pasar()
    (i,) = sql(almacen, "SELECT * FROM portero_interaccion")
    assert i["pierna_privada"] == "VENCIDA" and "7 días" in i["motivo"]
    assert (
        bot.eventos == []
        and sql(almacen, "SELECT * FROM portero_envio") == []
        and sql(almacen, "SELECT * FROM portero_sobre WHERE cuerpo ? 'contactos'") == []
    )


def test_la_misma_campana_no_se_repite_a_la_misma_persona(mundo):
    almacen, cuenta, bot, p = mundo
    crear_regla(almacen, cuenta)
    guardar(almacen, cuenta, comentario("c1"))
    p.pasar()
    guardar(almacen, cuenta, comentario("c2"))
    p.pasar()
    assert len(bot.eventos) == 1
    segunda = sql(almacen, "SELECT * FROM portero_interaccion WHERE id_externo='c2'")[0]
    assert segunda["resultado"] == "IGNORADO" and "ya recibió" in segunda["motivo"]


def test_una_publica_por_persona_y_publicacion_por_hora(mundo):
    almacen, cuenta, bot, p = mundo
    crear_regla(almacen, cuenta, campana=None)
    guardar(almacen, cuenta, comentario("c1"), comentario("c2"), comentario("c3"))
    p.pasar()
    publicas = sql(almacen, "SELECT * FROM portero_envio WHERE clase='PUBLICA'")
    assert len(publicas) == 1  # las otras dos quedan sin pública
    privadas = [e for e in bot.eventos if e["tipo"] == "DISPARO"]
    assert len(privadas) == 3  # una privada por comentario


def test_pasar_a_whatsapp_lleva_el_codigo_de_un_solo_uso(mundo):
    almacen, cuenta, bot, p = mundo
    crear_regla(
        almacen,
        cuenta,
        acciones=[
            {"accion": "PASAR_A_WHATSAPP", "texto": "Sigamos por WhatsApp", "boton": "Seguir por WhatsApp"}
        ],
    )
    guardar(almacen, cuenta, comentario())
    p.pasar()
    (d,) = bot.eventos
    (b,) = d["contenido_inicial"]["botones"]
    assert b["titulo"] == "Seguir por WhatsApp" and b["url"].startswith("https://wa.me/51999000111?text=")
    assert "%28r%3A" in b["url"] and "%28c%3Acat-oct%29" in b["url"]
    (t,) = sql(almacen, "SELECT * FROM portero_vinculo_token")
    assert t["persona_externa"] == "9001" and t["usado_en"] is None and len(t["token_hash"]) == 64


def test_pasar_a_whatsapp_sin_numero_sale_sin_boton_de_vinculo(almacen):
    cuenta = crear_cuenta(almacen, "instagram", IG, canal=True)
    bot = BotFalso()
    crear_regla(almacen, cuenta, acciones=[{"accion": "PASAR_A_WHATSAPP", "texto": "Sigamos"}])
    guardar(almacen, cuenta, comentario())
    Procesador(almacen, bot, AjustesPortero()).pasar()
    assert bot.eventos[0]["contenido_inicial"]["botones"] == []
    assert sql(almacen, "SELECT * FROM portero_vinculo_token") == []


def test_el_envio_del_bot_se_une_a_su_interaccion(mundo):
    from uuid import uuid4

    from renaser_conversacion.portero.workers import envios

    almacen, cuenta, bot, p = mundo
    crear_regla(almacen, cuenta)
    guardar(almacen, cuenta, comentario())
    p.pasar()
    envio_bot = uuid4()
    with almacen.conexion() as conn:
        envios.encolar(
            conn,
            envio_id=envio_bot,
            red="instagram",
            cuenta_externa=IG,
            comentario_id="c1",
            contenido={
                "type": "interactive",
                "body": "Aquí tienes",
                "buttons": [{"id": "cat:ver", "title": "Recibir catálogo"}],
            },
        )
    assert sql(almacen, "SELECT envio_bot_id FROM portero_interaccion")[0]["envio_bot_id"] == envio_bot
    cuerpo = sql(almacen, "SELECT cuerpo FROM portero_envio WHERE id=%s", (envio_bot,))[0]["cuerpo"]
    assert cuerpo["contenido"] == {
        "texto": "Aquí tienes",
        "botones": [{"titulo": "Recibir catálogo", "payload": "cat:ver"}],
    }


def test_agregados_para_el_crm_son_valores_absolutos(mundo):
    almacen, cuenta, bot, p = mundo
    crear_regla(almacen, cuenta, campana=None)
    guardar(almacen, cuenta, comentario("c1", persona="p1"), comentario("c2", persona="p2"))
    p.pasar()
    n = p.agregados_para_el_crm()
    assert n == 1
    ag = sql(almacen, "SELECT cuerpo FROM portero_sobre WHERE cuerpo ? 'agregados'")[0]["cuerpo"]["agregados"]
    por_etapa = {a["etapa"]: a["personas"] for a in ag}
    assert por_etapa["COMENTARIO"] == 2 and ag[0]["cuenta"] == f"cuenta:instagram:{IG}"
    _ = CLAVE


def test_el_embudo_cuenta_personas_unicas_no_comentarios(mundo):
    almacen, cuenta, bot, p = mundo
    crear_regla(almacen, cuenta, campana=None)
    # Una persona comenta tres veces y otra una: son 2 personas, no 4 comentarios.
    guardar(
        almacen,
        cuenta,
        comentario("c1", persona="p1"),
        comentario("c2", persona="p1"),
        comentario("c3", persona="p1"),
        comentario("c4", persona="p2"),
    )
    p.pasar()
    sql(almacen, "UPDATE portero_interaccion SET pierna_privada='ENVIADA' WHERE pierna_privada='PENDIENTE'")
    p.agregados_para_el_crm()
    p.agregados_para_el_crm()  # repetir no suma
    etapas = {r["etapa"]: r["personas"] for r in sql(almacen, "SELECT * FROM portero_embudo_dia")}
    assert etapas["COMENTARIO"] == 2 and etapas["DM"] == 2


def test_el_embudo_emite_whatsapp_al_confirmar_el_vinculo_y_lo_baja_al_revocar(mundo):
    almacen, cuenta, bot, p = mundo
    crear_regla(almacen, cuenta, campana=None)
    guardar(almacen, cuenta, comentario("c1", persona="p1"))
    p.pasar()
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO portero_vinculo_token
            (id, persona_externa, cuenta_id, token_hash, expira_en, usado_en)
            SELECT %s, 'p1', id, 'h1', now() + interval '1 day', now() FROM portero_cuenta""",
            (nuevo_id(),),
        )
    p.agregados_para_el_crm()
    etapas = {r["etapa"]: r["personas"] for r in sql(almacen, "SELECT * FROM portero_embudo_dia")}
    assert etapas["WHATSAPP"] == 1
    sql(almacen, "UPDATE portero_vinculo_token SET revocado_en=now()")
    p.agregados_para_el_crm()
    ultimo = sql(almacen, "SELECT cuerpo FROM portero_sobre WHERE cuerpo ? 'agregados' ORDER BY id DESC")[0]
    assert [a["personas"] for a in ultimo["cuerpo"]["agregados"] if a["etapa"] == "WHATSAPP"] == [0]


# --- reglas de DM, menciones y respuestas a historias en el procesador REAL ---
def test_palabra_en_dm_abre_la_conversacion_con_un_disparo_sin_comentario(mundo):
    almacen, cuenta, bot, p = mundo
    regla = crear_regla_generica(
        almacen,
        cuenta,
        "PALABRA_EN_DM",
        [
            {"accion": "ENVIAR_DM", "texto": "Aquí tienes el catálogo", "botones": []},
            {"accion": "ETIQUETAR"},
        ],
        parametros={"palabras": ["catalogo"], "modo": "PALABRA_EXACTA", "excluir": []},
        campana="cat-oct",
        etiqueta="catalogo",
    )
    guardar(almacen, cuenta, mensaje("m1", "CATÁLOGO!!"))
    p.pasar()
    (d,) = bot.eventos
    assert d["tipo"] == "DISPARO" and "comentario_id" not in d and d["ventana"] == "MENSAJERIA_24H"
    assert d["regla_id"] == str(regla) and d["texto_origen"] == "CATÁLOGO!!"
    assert d["contenido_inicial"]["texto"] == "Aquí tienes el catálogo" and d["campana_codigo"] == "cat-oct"
    (i,) = sql(almacen, "SELECT * FROM portero_interaccion")
    assert i["tipo"] == "MENSAJE" and i["resultado"] == "COINCIDIO" and i["pierna_privada"] == "PENDIENTE"
    (s,) = sql(almacen, "SELECT * FROM portero_sobre WHERE cuerpo ? 'contactos'")
    assert s["cuerpo"]["contactos"][0]["campana"] == "cat-oct"


def test_un_dm_que_ninguna_regla_atiende_sigue_al_bot_con_la_campana_de_la_cuenta(mundo):
    almacen, cuenta, bot, p = mundo
    crear_regla_generica(
        almacen,
        cuenta,
        "PALABRA_EN_DM",
        [{"accion": "ENVIAR_DM", "texto": "x"}],
        parametros={"palabras": ["catalogo"], "modo": "PALABRA_EXACTA", "excluir": []},
    )
    guardar(almacen, cuenta, mensaje("m1", "hola, ¿horarios?"))
    p.pasar()
    (e,) = bot.eventos
    assert e["tipo"] == "MENSAJE" and e["texto"] == "hola, ¿horarios?"
    assert e["campana_codigo"] == "k3m9x2ab"


def test_baja_por_dm_nunca_la_decide_una_regla(mundo):
    almacen, cuenta, bot, p = mundo
    crear_regla_generica(
        almacen,
        cuenta,
        "CUALQUIER_DM",
        [{"accion": "ENVIAR_DM", "texto": "Hola"}],
    )
    guardar(almacen, cuenta, mensaje("m1", "baja"))
    p.pasar()
    (e,) = bot.eventos
    assert e["tipo"] == "MENSAJE" and e["texto"] == "baja"


def test_mencion_en_historia_dispara_el_dm(mundo):
    almacen, cuenta, bot, p = mundo
    crear_regla_generica(
        almacen,
        cuenta,
        "MENCION_EN_HISTORIA",
        [{"accion": "ENVIAR_DM", "texto": "¡Gracias por mencionarnos!"}],
    )
    guardar(almacen, cuenta, mensaje("h1", None, mencion_historia="st1"))
    p.pasar()
    (d,) = bot.eventos
    assert d["tipo"] == "DISPARO" and d["contenido_inicial"]["texto"] == "¡Gracias por mencionarnos!"
    assert "texto_origen" not in d
    (i,) = sql(almacen, "SELECT * FROM portero_interaccion")
    assert i["tipo"] == "MENCION_HISTORIA"


def test_respuesta_a_historia_con_palabra_dispara_y_sin_ella_sigue_al_bot(mundo):
    almacen, cuenta, bot, p = mundo
    crear_regla_generica(
        almacen,
        cuenta,
        "RESPUESTA_A_HISTORIA",
        [{"accion": "ENVIAR_DM", "texto": "Te cuento más por aquí"}],
        parametros={"palabras": ["info"], "modo": "PALABRA_EXACTA", "excluir": []},
    )
    guardar(
        almacen,
        cuenta,
        mensaje("r1", "info por favor", respuesta_a_historia="st1"),
        mensaje("r2", "qué bonito", respuesta_a_historia="st1"),
    )
    p.pasar()
    por_tipo = {e["tipo"]: e for e in bot.eventos}
    assert (
        por_tipo["DISPARO"]["texto_origen"] == "info por favor"
        and por_tipo["MENSAJE"]["texto"] == "qué bonito"
    )


def test_derivar_humano_por_dm_pasa_la_conversacion_a_una_persona(mundo):
    almacen, cuenta, bot, p = mundo
    crear_regla_generica(
        almacen,
        cuenta,
        "PALABRA_DE_DERIVACION",
        [{"accion": "DERIVAR_HUMANO"}],
        prioridad=1,
    )
    guardar(almacen, cuenta, mensaje("m1", "quiero hablar con un asesor"))
    p.pasar()
    (e,) = bot.eventos
    assert e["tipo"] == "MENSAJE" and e["derivar_humano"] is True
    (i,) = sql(almacen, "SELECT * FROM portero_interaccion")
    assert i["resultado"] == "DERIVADO"


def test_menor_numero_gana_en_dm_y_la_perdedora_deja_el_motivo(mundo):
    almacen, cuenta, bot, p = mundo
    gana = crear_regla_generica(
        almacen, cuenta, "CUALQUIER_DM", [{"accion": "ENVIAR_DM", "texto": "A"}], prioridad=1
    )
    pierde = crear_regla_generica(
        almacen, cuenta, "CUALQUIER_DM", [{"accion": "ENVIAR_DM", "texto": "B"}], prioridad=50
    )
    guardar(almacen, cuenta, mensaje("m1", "hola"))
    p.pasar()
    assert bot.eventos[0]["regla_id"] == str(gana)
    por = {str(i["regla_id"]): i for i in sql(almacen, "SELECT * FROM portero_interaccion")}
    assert por[str(pierde)]["resultado"] == "IGNORADO" and "ganó otra regla" in por[str(pierde)]["motivo"]


def test_reprocesar_un_dm_con_regla_no_duplica_el_disparo(mundo):
    almacen, cuenta, bot, p = mundo
    crear_regla_generica(almacen, cuenta, "CUALQUIER_DM", [{"accion": "ENVIAR_DM", "texto": "A"}])
    guardar(almacen, cuenta, mensaje("m1", "hola"))
    p.pasar()
    sql(almacen, "UPDATE portero_evento SET estado='PENDIENTE'")
    p.pasar()
    assert len(bot.eventos) == 1 and len(sql(almacen, "SELECT * FROM portero_interaccion")) == 1


def test_el_registro_del_crm_recibe_usuario_texto_y_estado_de_cada_pierna(mundo):
    almacen, cuenta, bot, p = mundo
    crear_regla(almacen, cuenta)
    guardar(almacen, cuenta, comentario("c1", "CATÁLOGO!!"))
    p.pasar()
    [s] = sql(almacen, "SELECT cuerpo FROM portero_sobre WHERE cuerpo ? 'resumenes'")
    [r] = s["cuerpo"]["resumenes"]
    assert r["usuario"] == "rosa_ig" and r["texto"] == "CATÁLOGO!!" and r["publicacion"] == "reel1"
    assert (r["pierna_publica"], r["pierna_privada"]) == ("PENDIENTE", "PENDIENTE")
    # Cuando la pierna privada termina, el mismo registro se reenvía con su estado nuevo (mismo id).
    from renaser_conversacion.portero.workers.envios import Despachador

    with almacen.conexion() as conn:
        conn.execute("UPDATE portero_interaccion SET envio_bot_id=%s", (nuevo_id(),))
        fila = conn.execute("SELECT envio_bot_id AS id FROM portero_interaccion").fetchone()
        Despachador(almacen, None, bot)._anotar_pierna(conn, {"id": fila["id"], "cuerpo": {}}, "ENTREGADO")
    segundos = sql(
        almacen, "SELECT cuerpo FROM portero_sobre WHERE cuerpo ? 'resumenes' ORDER BY created_at, id"
    )
    assert len(segundos) == 2
    nuevo = segundos[1]["cuerpo"]["resumenes"][0]
    assert nuevo["id"] == r["id"] and nuevo["pierna_privada"] == "ENVIADA"


def test_el_error_guardado_no_arrastra_datos_de_la_excepcion():
    from renaser_conversacion.portero.workers.eventos import BotNoResponde, _error_corto

    assert _error_corto(BotNoResponde("El bot respondió 503")) == "BotNoResponde: El bot respondió 503"
    # Una excepción de la base o de la red puede traer valores de la consulta: solo queda su tipo.
    assert _error_corto(RuntimeError("DETAIL: Key (persona)=(rosa_ig) ya existe")) == "RuntimeError"
