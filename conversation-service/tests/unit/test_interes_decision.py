"""Spec 026: la decisión de qué sale y los textos del ofrecimiento. Puro: sin base ni red."""

from datetime import UTC, datetime, timedelta
from uuid import uuid4

from renaser_conversacion.dominio import interes, interes_textos

T = datetime(2026, 11, 3, 15, 0, tzinfo=UTC)


def estado(**cambios):
    base = {
        "suprimida": False,
        "numero_activo": True,
        "ultima_entrada": None,
        "atencion": None,
        "recorrido_abierto": False,
        "celular_hasta": None,
    }
    return interes.Estado(**(base | cambios))


def test_con_baja_no_sale_nada_aunque_haya_ventana():
    d = interes.decidir(estado(suprimida=True, ultima_entrada=T, atencion="AUTOMATICA"), T)
    assert d == interes.Decision(interes.SUPRIMIDO, "baja")


def test_numero_no_activo_se_rechaza():
    assert interes.decidir(estado(numero_activo=False), T) == interes.Decision(
        interes.RECHAZADO, "numero_no_activo"
    )


def test_sin_entrante_en_24h_va_plantilla():
    assert interes.decidir(estado(), T).resultado == interes.PLANTILLA
    viejo = estado(ultima_entrada=T - timedelta(hours=24), atencion="AUTOMATICA")
    assert interes.decidir(viejo, T).resultado == interes.PLANTILLA


def test_con_ventana_y_bot_atendiendo_va_mensaje_normal():
    d = interes.decidir(estado(ultima_entrada=T - timedelta(hours=2), atencion="AUTOMATICA"), T)
    assert d.resultado == interes.MENSAJE


def test_con_ventana_pero_ya_en_contacto_se_omite():
    reciente = {"ultima_entrada": T - timedelta(minutes=5)}
    for ocupada in (
        {"atencion": "TOMADA"},
        {"atencion": "PENDIENTE_HUMANO"},
        {"atencion": "AUTOMATICA", "recorrido_abierto": True},
        {"atencion": "AUTOMATICA", "celular_hasta": T + timedelta(hours=1)},
    ):
        assert interes.decidir(estado(**reciente, **ocupada), T).resultado == interes.OMITIDO
    # Una pausa por celular ya vencida no cuenta.
    vencida = estado(**reciente, atencion="AUTOMATICA", celular_hasta=T - timedelta(minutes=1))
    assert interes.decidir(vencida, T).resultado == interes.MENSAJE


def test_solo_el_rechazo_del_calendario_se_reintenta():
    assert interes.reintentable("RECHAZADO", "calendario_fuera_de_horario")
    assert not interes.reintentable("RECHAZADO", "Falta la plantilla en la cuenta de Kelin Merma")
    assert not interes.reintentable("PLANTILLA", None)


def test_leer_solo_reconoce_los_toques_de_una_oferta():
    oferta = uuid4()
    assert interes.leer(f"INTERES_SI:{oferta}") == ("INTERES_SI", str(oferta), None)
    assert interes.leer(f"INTERES_NO:{oferta}") == ("INTERES_NO", str(oferta), None)
    assert interes.leer(f"INTERES_EV:{oferta}:2") == ("INTERES_EV", str(oferta), 2)
    for ajeno in ("INTERES_SI:no-es-uuid", f"INTERES_EV:{oferta}", f"CONFIRMO_DIA:{oferta}", ""):
        assert interes.leer(ajeno) is None


def test_payload_de_boton_de_plantilla_y_de_interactivo_pero_no_de_texto():
    assert interes.payload_de("button", {"button": {"payload": "INTERES_SI:x"}}) == "INTERES_SI:x"
    lista = {"interactive": {"list_reply": {"id": "INTERES_EV:x:0"}}}
    assert interes.payload_de("interactive", lista) == "INTERES_EV:x:0"
    assert interes.payload_de("text", {"text": {"body": "INTERES_SI:x"}}) == ""


def test_los_botones_llevan_la_oferta_y_caben_en_20_caracteres():
    oferta = uuid4()
    si, no = interes_textos.botones(oferta, unico_dia=False)
    assert (si.id, no.id) == (f"INTERES_SI:{oferta}", f"INTERES_NO:{oferta}")
    assert si.title == "Sí, inscribirme" and no.title == "Ahora no"
    assert interes_textos.botones(oferta, unico_dia=True)[0].title == "Sí, terminar"


def test_la_lista_muestra_dia_y_precio_o_gratis_con_los_limites_de_whatsapp():
    oferta = uuid4()
    eventos = [
        {
            "nombre": "Taller de finanzas personales para emprendedores",
            "dia": "sáb 15/11 18:00",
            "precio": "S/ 30.00",
        },
        {"nombre": "Charla gratuita", "dia": "dom 16/11 10:00", "precio": None},
        {"nombre": "Sin día", "precio": None},
    ]
    contenido = interes_textos.lista(oferta, eventos, "Ana")
    filas = contenido.rows
    assert contenido.body.startswith("¡Genial, Ana! 🎉")
    assert [f.id for f in filas] == [f"INTERES_EV:{oferta}:{n}" for n in range(3)]
    assert all(len(f.title) <= 24 and len(f.description) <= 72 for f in filas)
    assert filas[0].description == "sáb 15/11 18:00 · S/ 30.00"
    assert filas[1].description == "dom 16/11 10:00 · Gratis"
    assert filas[2].description == "Gratis"


def test_la_lista_corta_en_diez_filas():
    eventos = [{"nombre": f"Evento {n}", "dia": "sáb", "precio": None} for n in range(14)]
    assert len(interes_textos.lista(uuid4(), eventos, "Ana").rows) == 10


def test_el_saludo_va_delante_del_cuerpo_si_cabe():
    assert interes_textos.con_saludo("Hola", "Hola", "¡Genial, Ana! 🎉") == (
        "¡Genial, Ana! 🎉 Hola",
        "¡Genial, Ana! 🎉 Hola",
    )
    largo = "x" * 1020
    assert interes_textos.con_saludo("x", largo, "¡Genial, Ana! 🎉")[1] == largo
    assert interes_textos.respuesta_no("Ana") == "¡Entendido, Ana! 🙌 Si cambias de idea, aquí estamos."


def test_los_textos_de_si_y_ahora_no_sin_nombre_no_dejan_huecos():
    assert interes_textos.saludo("Ana") == "¡Genial, Ana! 🎉"
    assert interes_textos.saludo("") == "¡Genial! 🎉"
    assert interes_textos.respuesta_no("") == "¡Entendido! 🙌 Si cambias de idea, aquí estamos."
