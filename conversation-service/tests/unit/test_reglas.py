from datetime import UTC, datetime, timedelta

from renaser_conversacion.portero.dominio.reglas import Estado, resolver, validar_regla
from renaser_conversacion.portero.dominio.tipos import EventoRegla, Regla

AHORA = datetime(2026, 10, 15, 12, tzinfo=UTC)
DM = {
    "accion": "ENVIAR_DM",
    "texto": "Aquí tienes el catálogo",
    "botones": [{"titulo": "Ver", "payload": "cat"}],
}
PUB = {"accion": "RESPONDER_PUBLICO"}


def comentario(texto="CATÁLOGO", **kw):
    base = {
        "tipo": "COMENTARIO", "cuenta_id": "c1", "red": "instagram", "id_externo": "com-1",
        "persona": "p1", "ocurrio_en": AHORA, "texto": texto, "publicacion": "reel-1",
    }  # fmt: skip
    return EventoRegla(**(base | kw))


def catalogo(id="r1", **kw):
    base = {
        "id": id, "disparador": "PALABRA_EN_COMENTARIO", "parametros": {"palabras": ["catálogo"]},
        "acciones": (PUB, DM), "variaciones": ("Te lo mandamos al privado", "Revisa tu DM"),
        "campana_codigo": "CAT",
    }  # fmt: skip
    return Regla(**(base | kw))


def test_ejemplo_catalogo_publica_y_privada():
    res = resolver(comentario(), [catalogo()])
    g = res.ganadora
    assert (
        g
        and g.resultado == "COINCIDIO"
        and g.pierna_publica == "PENDIENTE"
        and g.pierna_privada == "PENDIENTE"
    )
    assert [e.tipo for e in g.efectos] == ["RESPUESTA_PUBLICA", "MENSAJE_PRIVADO"]


def test_no_coincide_explica_el_porque():
    res = resolver(comentario("hola"), [catalogo()])
    assert res.ganadora is None
    assert "No coincidió" in res.visibles()[0].motivo


def test_es_determinista_y_las_claves_no_cambian_al_reprocesar():
    a = resolver(comentario(), [catalogo()])
    b = resolver(comentario(), [catalogo()])
    assert a == b
    assert len({e.clave for e in a.efectos}) == len(a.efectos)


def test_variacion_depende_del_id_del_comentario_no_del_azar():
    textos = {
        resolver(comentario(id_externo=f"c{i}"), [catalogo()]).efectos[0].datos["texto"] for i in range(40)
    }
    assert textos == {"Te lo mandamos al privado", "Revisa tu DM"}


def test_gana_la_de_mayor_prioridad_y_las_demas_registran_el_motivo():
    a = catalogo("a", prioridad=50)
    b = catalogo("b", prioridad=10)
    res = resolver(comentario(), [a, b])
    assert res.ganadora.regla_id == "b"
    otra = next(d for d in res.decisiones if d.regla_id == "a")
    assert otra.resultado == "IGNORADO" and "ganó otra regla" in otra.motivo
    assert sum(e.tipo == "MENSAJE_PRIVADO" for d in res.decisiones for e in d.efectos) == 1


def test_una_privada_por_comentario_aunque_ya_hubiera_una():
    res = resolver(comentario(), [catalogo()], Estado(privadas=frozenset({"com-1"})))
    g = res.ganadora
    assert g.pierna_privada == "SALTADA" and g.pierna_publica == "PENDIENTE"  # las piernas son independientes
    assert "MENSAJE_PRIVADO" not in [e.tipo for e in g.efectos]


def test_dos_acciones_privadas_en_una_regla_solo_envian_la_primera():
    r = catalogo(acciones=(DM, {**DM, "texto": "Otra vez"}))
    g = resolver(comentario(), [r]).ganadora
    assert [e.tipo for e in g.efectos] == ["MENSAJE_PRIVADO", "IGNORADO"]


def test_una_publica_por_persona_publicacion_y_hora():
    res = resolver(comentario(), [catalogo()], Estado(publicas_hora=frozenset({("p1", "reel-1")})))
    assert res.ganadora.pierna_publica == "SALTADA" and res.ganadora.pierna_privada == "PENDIENTE"
    otra_pub = resolver(comentario(publicacion="reel-2"), [catalogo(alcance="TODAS")],
                        Estado(publicas_hora=frozenset({("p1", "reel-1")})))  # fmt: skip
    assert otra_pub.ganadora.pierna_publica == "PENDIENTE"


def test_alcance_por_publicacion_anuncio_y_proximo():
    por_pub = catalogo(alcance="PUBLICACION", publicacion_externa="reel-1")
    assert resolver(comentario(), [por_pub]).ganadora
    assert not resolver(comentario(publicacion="reel-9"), [por_pub]).ganadora
    anuncio = catalogo(alcance="ANUNCIO", publicacion_externa="media-orig")
    assert resolver(comentario(publicacion="ad-1", publicacion_original="media-orig"), [anuncio]).ganadora
    assert not resolver(comentario(), [anuncio]).ganadora
    pendiente = resolver(comentario(), [catalogo(alcance="PROXIMO")])
    assert not pendiente.ganadora and "próximo reel" in pendiente.visibles()[0].motivo


def test_apagada_otra_cuenta_y_vigencia():
    assert not resolver(comentario(), [catalogo(activa=False)]).ganadora
    assert not resolver(comentario(), [catalogo(cuenta_id="otra")]).ganadora
    assert resolver(comentario(), [catalogo(cuenta_id="c1")]).ganadora
    futura = catalogo(vigente_desde=AHORA + timedelta(days=1))
    vencida = catalogo(vigente_hasta=AHORA - timedelta(seconds=1))
    assert not resolver(comentario(), [futura]).ganadora and not resolver(comentario(), [vencida]).ganadora
    assert resolver(
        comentario(), [catalogo(vigente_desde=AHORA, vigente_hasta=AHORA + timedelta(hours=1))]
    ).ganadora


def test_decisiones_descartadas_en_silencio_no_son_visibles():
    res = resolver(comentario(), [catalogo(cuenta_id="otra"), catalogo("r2", activa=False)])
    assert res.visibles() == ()


def test_no_repite_lo_que_la_persona_ya_recibio():
    res = resolver(comentario(ya_recibio=frozenset({"CAT"})), [catalogo()])
    assert not res.ganadora and "ya recibió" in res.visibles()[0].motivo
    sin_guarda = catalogo(parametros={"palabras": ["catálogo"], "no_repetir": False})
    assert resolver(comentario(ya_recibio=frozenset({"CAT"})), [sin_guarda]).ganadora


def test_cualquier_comentario_respeta_el_tope_por_hora():
    r = Regla(id="t", disparador="CUALQUIER_COMENTARIO", parametros={"tope_hora": 2}, acciones=(DM,))
    assert resolver(comentario("hola"), [r], Estado(conteo_hora={"t": 1})).ganadora
    res = resolver(comentario("hola"), [r], Estado(conteo_hora={"t": 2}))
    assert not res.ganadora and "Tope de 2" in res.visibles()[0].motivo


def test_si_la_ganadora_esta_frenada_gana_la_siguiente():
    tope = Regla(
        id="t", prioridad=1, disparador="CUALQUIER_COMENTARIO", parametros={"tope_hora": 1}, acciones=(DM,)
    )
    res = resolver(comentario("hola catálogo"), [tope, catalogo()], Estado(conteo_hora={"t": 1}))
    assert res.ganadora.regla_id == "r1"


def test_derivacion_en_dm():
    r = Regla(
        id="d", prioridad=1, disparador="PALABRA_DE_DERIVACION", acciones=({"accion": "DERIVAR_HUMANO"},)
    )
    m = EventoRegla("MENSAJE", "c1", "instagram", "m1", "p1", AHORA, "quiero un asesor")
    res = resolver(m, [r, Regla(id="x", disparador="CUALQUIER_DM", acciones=(DM,))])
    assert res.ganadora.resultado == "DERIVADO"


def test_dm_con_dm_normal_y_evento_de_otro_tipo_no_se_mezcla():
    r = Regla(id="p", disparador="PALABRA_EN_DM", parametros={"palabras": ["catalogo"]}, acciones=(DM,))
    m = EventoRegla("MENSAJE", "c1", "instagram", "m1", "p1", AHORA, "catalogo")
    assert [e.tipo for e in resolver(m, [r]).efectos] == ["DM"]
    assert not resolver(comentario("catalogo"), [r]).ganadora  # una regla de DM no atiende comentarios


def test_solo_ignorar_deja_resultado_ignorado_con_motivo():
    r = catalogo(acciones=({"accion": "IGNORAR", "motivo": "Es spam conocido"},))
    g = resolver(comentario(), [r]).ganadora
    assert g.resultado == "IGNORADO" and g.efectos[0].datos["motivo"] == "Es spam conocido"


def test_validar_regla():
    assert validar_regla(catalogo()) == []
    assert validar_regla(catalogo(disparador="NADA"))
    assert validar_regla(catalogo(acciones=()))
    assert validar_regla(catalogo(acciones=({"accion": "VOLAR"},)))
    assert validar_regla(catalogo(variaciones=()))  # responder en público exige variaciones
    assert validar_regla(catalogo(variaciones=tuple("v" * 11)))
    assert validar_regla(catalogo(alcance="PUBLICACION"))
    assert validar_regla(catalogo(parametros={"palabras": []}))
    assert validar_regla(catalogo(vigente_desde=AHORA, vigente_hasta=AHORA))
    assert validar_regla(catalogo(acciones=({"accion": "ENVIAR_DM"},)))
