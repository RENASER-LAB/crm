"""La regla tal como la escribe el CRM (acciones con `tipo`) se entiende en el portero (cierre de 014)."""

from datetime import UTC, datetime

from renaser_conversacion.portero import flujo
from renaser_conversacion.portero.dominio.tipos import EventoRegla

AHORA = datetime(2026, 10, 15, 12, 0, tzinfo=UTC)


def fila(disparador, acciones, parametros=None, **extra):
    return {
        "id": "00000000-0000-7000-8000-000000000001",
        "disparador": disparador,
        "alcance": "TODAS",
        "parametros": parametros or {"palabras": ["catalogo"], "modo": "PALABRA_EXACTA", "excluir": []},
        "acciones": acciones,
        "campana_codigo": "cat-oct",
        "variaciones": ["¡Gracias!"],
        **extra,
    }


def evento(tipo, texto="", **kw):
    return EventoRegla(
        tipo=tipo,
        cuenta_id="c",
        red="instagram",
        id_externo="e1",
        persona="p1",
        ocurrio_en=AHORA,
        texto=texto,
        **kw,
    )


def test_acciones_con_tipo_del_crm_son_acciones_del_motor():
    r = flujo.regla_de_fila(
        fila(
            "PALABRA_EN_COMENTARIO",
            [
                {"tipo": "RESPONDER_PUBLICO"},
                {"tipo": "ENVIAR_DM", "texto": "Aquí va"},
                {"tipo": "ETIQUETAR", "etiqueta": "x"},
            ],
        )
    )
    plan = flujo.planificar(evento("COMENTARIO", "Catálogo!!", publicacion="p"), [r], None, AHORA)
    assert plan.publica and plan.privada and plan.etiquetas
    assert plan.privada.datos["texto"] == "Aquí va"


def test_regla_de_dm_del_crm_manda_un_dm_sin_comentario():
    r = flujo.regla_de_fila(fila("PALABRA_EN_DM", [{"tipo": "ENVIAR_DM", "texto": "Hola"}]))
    plan = flujo.planificar(evento("MENSAJE", "catalogo", primer_mensaje=True), [r], None, AHORA)
    assert plan.dm and plan.dm.datos["ventana"] == "24H" and plan.privada is None


def test_derivar_humano_y_las_historias_vienen_del_crm():
    derivar = flujo.regla_de_fila(
        fila(
            "PALABRA_DE_DERIVACION",
            [{"tipo": "DERIVAR_HUMANO"}],
            {"palabras": [], "modo": "FRASE", "excluir": []},
        )
    )
    plan = flujo.planificar(evento("MENSAJE", "quiero un asesor"), [derivar], None, AHORA)
    assert plan.derivar is True
    mencion = flujo.regla_de_fila(
        fila("MENCION_EN_HISTORIA", [{"tipo": "ENVIAR_DM", "texto": "Gracias"}], {"excluir": []})
    )
    assert flujo.planificar(evento("MENCION_HISTORIA"), [mencion], None, AHORA).dm
    respuesta = flujo.regla_de_fila(
        fila("RESPUESTA_A_HISTORIA", [{"tipo": "ENVIAR_DM", "texto": "Gracias"}], {"excluir": []})
    )
    assert flujo.planificar(evento("RESPUESTA_HISTORIA", "me encanta"), [respuesta], None, AHORA).dm


def test_el_boton_de_whatsapp_de_la_consola_se_une_al_mensaje_en_una_sola_privada():
    """En la consola el botón «Ir a WhatsApp» es PASAR_A_WHATSAPP; con el DM salen como UN mensaje."""
    r = flujo.regla_de_fila(
        fila(
            "PALABRA_EN_COMENTARIO",
            [
                {"tipo": "RESPONDER_PUBLICO"},
                {"tipo": "ENVIAR_DM", "texto": "Aquí tienes el catálogo"},
                {"tipo": "PASAR_A_WHATSAPP", "texto": "Ir a WhatsApp"},
            ],
        )
    )
    assert [a["accion"] for a in r.acciones] == ["RESPONDER_PUBLICO", "PASAR_A_WHATSAPP"]
    plan = flujo.planificar(evento("COMENTARIO", "catálogo", publicacion="p"), [r], None, AHORA)
    assert plan.privada.datos["texto"] == "Aquí tienes el catálogo"
    assert plan.privada.datos["boton"] == "Ir a WhatsApp" and plan.privada.datos["vinculo"] is True
    assert plan.ganadora.pierna_privada == "PENDIENTE"  # una sola, no dos que se estorban
