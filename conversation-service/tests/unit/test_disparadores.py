from datetime import UTC, datetime

import pytest

from renaser_conversacion.portero.dominio import acciones, disparadores
from renaser_conversacion.portero.dominio.tipos import ContextoAccion, EventoRegla, Regla

AHORA = datetime(2026, 10, 15, 12, tzinfo=UTC)


def ev(tipo="COMENTARIO", texto="", **kw):
    base = {
        "tipo": tipo,
        "cuenta_id": "c1",
        "red": "instagram",
        "id_externo": "com-1",
        "persona": "p1",
        "ocurrio_en": AHORA,
        "texto": texto,
    }
    return EventoRegla(**(base | kw))


def regla(disparador, parametros=None, **kw):
    return Regla(id="r1", disparador=disparador, parametros=parametros or {}, **kw)


def evalua(nombre, evento, parametros=None):
    return disparadores.obtener(nombre).evalua(evento, regla(nombre, parametros))


def test_registro_trae_todas_las_estrategias_del_fr011():
    assert set(disparadores.nombres()) >= {
        "PALABRA_EN_COMENTARIO", "CUALQUIER_COMENTARIO", "PALABRA_EN_DM", "CUALQUIER_DM",
        "MENCION_EN_HISTORIA",
        "RESPUESTA_A_HISTORIA", "BOTON_PULSADO", "PRIMER_MENSAJE_CON_REFERENCIA", "PALABRA_DE_DERIVACION",
    }  # fmt: skip
    assert all(isinstance(disparadores.obtener(n), disparadores.Disparador) for n in disparadores.nombres())


def test_agregar_una_estrategia_no_toca_nada_mas():
    class Nueva:
        nombre = "PRUEBA_X"
        eventos = frozenset({"COMENTARIO"})

        def valida(self, parametros):
            return []

        def evalua(self, evento, regla):
            from renaser_conversacion.portero.dominio.tipos import Evaluacion

            return Evaluacion(True, "x")

    antes = disparadores.nombres()
    disparadores.registrar(Nueva())
    try:
        assert disparadores.obtener("PRUEBA_X").evalua(ev(), regla("PRUEBA_X")).coincide
        assert set(disparadores.nombres()) - set(antes) == {"PRUEBA_X"}
    finally:
        disparadores._REGISTRO.pop("PRUEBA_X")
    with pytest.raises(KeyError):
        disparadores.obtener("NO_EXISTE")


def test_palabra_en_comentario_tabla_fr013():
    p = {"palabras": ["catálogo"], "excluir": ["no quiero"]}
    casos = {
        "CATÁLOGO": True,
        "catalogo": True,
        "Catálogo 🙏": True,
        "catalogos": False,
        "no quiero catálogo": False,
    }
    for texto, esperado in casos.items():
        assert evalua("PALABRA_EN_COMENTARIO", ev(texto=texto), p).coincide is esperado, texto
    r = evalua("PALABRA_EN_COMENTARIO", ev(texto="no quiero catálogo"), p)
    assert "excluye" in r.motivo


def test_validacion_de_palabras():
    d = disparadores.obtener("PALABRA_EN_COMENTARIO")
    assert d.valida({"palabras": ["catálogo"]}) == []
    assert d.valida({}) and d.valida({"palabras": []}) and d.valida({"palabras": ["🙏"]})
    assert d.valida({"palabras": ["a"], "modo": "REGEX"})
    assert d.valida({"palabras": "catalogo"})


def test_cualquier_comentario_exige_tope():
    d = disparadores.obtener("CUALQUIER_COMENTARIO")
    assert (
        d.valida({})
        and d.valida({"tope_hora": 0})
        and d.valida({"tope_hora": True})
        and d.valida({"tope_hora": 9999})
    )
    assert d.valida({"tope_hora": 30}) == []
    r = evalua("CUALQUIER_COMENTARIO", ev(texto="hola"), {"tope_hora": 30})
    assert r.coincide and r.detalle["tope_hora"] == 30
    assert not evalua("CUALQUIER_COMENTARIO", ev(texto="  "), {"tope_hora": 30}).coincide


def test_dm_solo_mensajes_y_cualquier_dm_solo_el_primero():
    assert evalua("PALABRA_EN_DM", ev("MENSAJE", "Hola, CATALOGO"), {"palabras": ["catalogo"]}).coincide
    assert evalua("CUALQUIER_DM", ev("MENSAJE", "hola", primer_mensaje=True)).coincide
    assert not evalua("CUALQUIER_DM", ev("MENSAJE", "hola")).coincide
    assert disparadores.obtener("PALABRA_EN_DM").eventos == {"MENSAJE"}
    assert disparadores.obtener("PALABRA_EN_COMENTARIO").eventos == {"COMENTARIO"}


def test_historias():
    assert evalua("MENCION_EN_HISTORIA", ev("MENCION_HISTORIA")).coincide
    assert evalua("RESPUESTA_A_HISTORIA", ev("RESPUESTA_HISTORIA", "me encanta")).coincide
    p = {"palabras": ["precio"]}
    assert evalua("RESPUESTA_A_HISTORIA", ev("RESPUESTA_HISTORIA", "¿PRECIO?"), p).coincide
    assert not evalua("RESPUESTA_A_HISTORIA", ev("RESPUESTA_HISTORIA", "jaja"), p).coincide


def test_boton_y_referencia():
    assert evalua("BOTON_PULSADO", ev("BOTON", payload="cat:si"), {"payload": "cat:si"}).coincide
    assert not evalua("BOTON_PULSADO", ev("BOTON", payload="otro"), {"payload": "cat:si"}).coincide
    p = {"ref": "Reel-Oct"}
    assert evalua("PRIMER_MENSAJE_CON_REFERENCIA", ev("MENSAJE", ref="reel-oct"), p).coincide
    assert not evalua("PRIMER_MENSAJE_CON_REFERENCIA", ev("MENSAJE", ref="otra"), p).coincide
    assert not evalua("PRIMER_MENSAJE_CON_REFERENCIA", ev("MENSAJE"), p).coincide


def test_derivacion_con_palabras_por_defecto_y_propias():
    assert evalua("PALABRA_DE_DERIVACION", ev("MENSAJE", "Quiero hablar con un ASESOR")).coincide
    assert evalua("PALABRA_DE_DERIVACION", ev("MENSAJE", "pásame con un humano")).coincide
    assert not evalua("PALABRA_DE_DERIVACION", ev("MENSAJE", "gracias")).coincide
    assert evalua("PALABRA_DE_DERIVACION", ev("MENSAJE", "ayuda"), {"palabras": ["ayuda"]}).coincide


# ----- acciones -----


def ctx(evento=None, **kw):
    return ContextoAccion(evento or ev(texto="catalogo"), Regla(id="r1", disparador="X", **kw), "ig:com-1", 0)


def test_acciones_registradas():
    assert set(acciones.nombres()) >= {
        "RESPONDER_PUBLICO", "ENVIAR_DM", "PASAR_A_WHATSAPP", "ETIQUETAR", "IGNORAR", "ENVIAR_RECURSO",
        "ABRIR_RECORRIDO", "ENVIAR_GRUPO", "DERIVAR_HUMANO",
    }  # fmt: skip


def test_variacion_reproducible_y_repartida():
    v = ("a", "b", "c")
    assert acciones.elegir_variacion(v, "com-1") == acciones.elegir_variacion(v, "com-1")
    elegidas = {acciones.elegir_variacion(v, f"com-{i}") for i in range(60)}
    assert elegidas == set(v)
    assert acciones.elegir_variacion((), "x") is None


def test_responder_publico_usa_variacion_aprobada():
    a = acciones.obtener("RESPONDER_PUBLICO")
    [e] = a.planifica(ctx(variaciones=("Te escribimos al privado", "Revisa tu DM")), {})
    assert e.tipo == "RESPUESTA_PUBLICA" and e.datos["texto"] in ("Te escribimos al privado", "Revisa tu DM")
    assert e.datos["comentario_id"] == "com-1"
    [sin] = a.planifica(ctx(), {})
    assert sin.tipo == "IGNORADO" and "aprobadas" in sin.datos["motivo"]
    [dm] = a.planifica(ctx(ev("MENSAJE", "hola"), variaciones=("x",)), {})
    assert dm.tipo == "IGNORADO"


def test_enviar_dm_tras_comentario_es_privado_y_tras_mensaje_es_dm():
    a = acciones.obtener("ENVIAR_DM")
    p = {"texto": "Aquí va", "botones": [{"titulo": "Quiero el catálogo ya!", "payload": "cat"}]}
    [e] = a.planifica(ctx(), p)
    assert e.tipo == "MENSAJE_PRIVADO" and e.datos["ventana"] == "PRIVADA_7D"
    assert e.datos["comentario_id"] == "com-1" and len(e.datos["botones"][0]["titulo"]) <= 20
    [m] = a.planifica(ctx(ev("MENSAJE", "hola")), p)
    assert m.tipo == "DM" and m.datos["ventana"] == "24H"


def test_claves_son_idempotentes_y_distintas_por_accion():
    a = acciones.obtener("ENVIAR_DM")
    c0 = ContextoAccion(ev(), Regla(id="r1", disparador="X"), "base", 0)
    c1 = ContextoAccion(ev(), Regla(id="r1", disparador="X"), "base", 1)
    p = {"texto": "hola"}
    assert a.planifica(c0, p)[0].clave == a.planifica(c0, p)[0].clave
    assert a.planifica(c0, p)[0].clave != a.planifica(c1, p)[0].clave


def test_validaciones_de_acciones():
    dm = acciones.obtener("ENVIAR_DM")
    assert dm.valida({"texto": "ok"}) == []
    assert dm.valida({}) and dm.valida({"texto": "x" * 1001})
    assert dm.valida({"texto": "ok", "botones": [{"titulo": "x" * 21}]})
    assert dm.valida({"texto": "ok", "botones": [{"titulo": "a"}] * 4})
    assert (
        acciones.obtener("IGNORAR").valida({})
        and acciones.obtener("IGNORAR").valida({"motivo": "spam"}) == []
    )


def test_pasar_a_whatsapp_pide_vinculo_y_lleva_campana():
    [e] = acciones.obtener("PASAR_A_WHATSAPP").planifica(
        ctx(campana_codigo="ABC12345"), {"texto": "Sigamos por WhatsApp"}
    )
    assert e.datos["vinculo"] is True and e.datos["campana_codigo"] == "ABC12345" and e.datos["boton"]


def test_etiquetar_derivar_recorrido():
    [e] = acciones.obtener("ETIQUETAR").planifica(ctx(etiqueta="catalogo"), {})
    assert e.tipo == "ETIQUETA" and e.datos["etiqueta"] == "catalogo"
    assert acciones.obtener("ETIQUETAR").planifica(ctx(), {})[0].tipo == "IGNORADO"
    assert acciones.obtener("DERIVAR_HUMANO").planifica(ctx(), {})[0].tipo == "DERIVAR_HUMANO"
    assert acciones.obtener("ABRIR_RECORRIDO").planifica(ctx(campana_codigo="C"), {})[0].tipo == "RECORRIDO"
    assert acciones.obtener("ABRIR_RECORRIDO").planifica(ctx(), {})[0].tipo == "IGNORADO"
