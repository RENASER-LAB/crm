"""Catálogo por número (spec 025, R10): qué ve cada número y a quién se redirige."""

from uuid import uuid4

from renaser_conversacion.dominio.numero_catalogo import (
    mapa_redireccion,
    recortar_a_numero,
    redirigir,
    separar_marca,
)

RENASER, KELIN = str(uuid4()), str(uuid4())
EV_RENASER, EV_KELIN, EV_AMBOS, EV_SIN_LISTA = (str(uuid4()) for _ in range(4))
CAMP = {EV_RENASER: "aaaaaaa1", EV_KELIN: "kkkkkkk2", EV_AMBOS: "bbbbbbb3", EV_SIN_LISTA: "sssssss4"}
NUM_KELIN = {"cuenta_id": KELIN, "numero": "51969485100", "nombre": "Kelin Merma"}
NUM_RENASER = {"cuenta_id": RENASER, "numero": "51928439930", "nombre": "Renaser"}


def pub(tipo, **hechos):
    return {"id": uuid4(), "contenido": {"type": tipo, "respuesta": tipo, "facts": hechos}}


def evento(evento_id, numeros=None):
    return pub("EVENTO", evento_id=evento_id, **({"numeros": numeros} if numeros else {}))


def catalogo():
    return [
        evento(EV_RENASER),
        evento(EV_KELIN, [NUM_KELIN]),
        evento(EV_AMBOS, [NUM_KELIN, NUM_RENASER]),
        evento(EV_SIN_LISTA),
        *(pub("CAMPANA", evento_id=e, campana_id=f"c-{e}", codigo=c) for e, c in CAMP.items()),
        *(pub("RECORRIDO", campana_id=f"c-{e}", codigo=c) for e, c in CAMP.items()),
        pub("FAQ"),
        pub("GRUPOS"),
    ]


def vistos(publicaciones):
    return sorted((p["contenido"]["type"], p["contenido"]["facts"].get("evento_id")) for p in publicaciones)


def eventos_de(publicaciones):
    return {p["contenido"]["facts"]["evento_id"] for p in publicaciones if p["contenido"]["type"] == "EVENTO"}


def test_el_principal_ve_sus_eventos_los_compartidos_y_lo_general():
    ve = recortar_a_numero(catalogo(), {"id": RENASER, "principal": True})
    assert eventos_de(ve) == {EV_RENASER, EV_AMBOS, EV_SIN_LISTA}
    tipos = [p["contenido"]["type"] for p in ve]
    assert "FAQ" in tipos and "GRUPOS" in tipos
    # Las campañas y los recorridos siguen a su evento.
    campanas = {p["contenido"]["facts"]["evento_id"] for p in ve if p["contenido"]["type"] == "CAMPANA"}
    assert campanas == {EV_RENASER, EV_AMBOS, EV_SIN_LISTA}
    assert tipos.count("RECORRIDO") == 3


def test_kelin_solo_ve_los_suyos_y_ninguna_pregunta_general():
    ve = recortar_a_numero(catalogo(), {"id": KELIN, "principal": False})
    assert eventos_de(ve) == {EV_KELIN, EV_AMBOS}
    tipos = [p["contenido"]["type"] for p in ve]
    assert "FAQ" not in tipos and "GRUPOS" not in tipos
    assert tipos.count("CAMPANA") == 2 and tipos.count("RECORRIDO") == 2


def test_un_solo_numero_ve_todo_como_antes():
    todo = catalogo()
    assert recortar_a_numero(todo, {"id": RENASER, "principal": False, "cuentas_whatsapp": 1}) == todo
    assert mapa_redireccion(todo, {"id": RENASER, "cuentas_whatsapp": 1}) == {}


def test_un_evento_sin_id_es_del_principal():
    suelto = {"id": uuid4(), "contenido": {"type": "EVENTO", "respuesta": "x", "facts": {}}}
    assert recortar_a_numero([suelto], {"id": RENASER, "principal": True}) == [suelto]
    assert recortar_a_numero([suelto], {"id": KELIN, "principal": False}) == []


def test_mapa_de_redireccion_al_primer_numero_del_evento_o_al_principal():
    principal = {"numero": "51928439930", "nombre": "Renaser"}
    de_kelin = mapa_redireccion(catalogo(), {"id": KELIN, "principal": False}, principal)
    assert de_kelin == {CAMP[EV_RENASER]: principal, CAMP[EV_SIN_LISTA]: principal}
    de_renaser = mapa_redireccion(catalogo(), {"id": RENASER, "principal": True}, principal)
    assert de_renaser == {CAMP[EV_KELIN]: {"numero": "51969485100", "nombre": "Kelin Merma"}}


def test_la_redireccion_manda_el_enlace_con_el_codigo_y_ningun_dato_del_evento():
    turno = {
        "redireccion": {"aaaaaaa1": {"numero": "+51 928 439 930", "nombre": "Renaser"}},
        "codigos": ["aaaaaaa1"],
    }
    propuesta = redirigir(turno)
    assert propuesta.motivo == "redireccion_numero" and not propuesta.derivar
    assert "https://wa.me/51928439930?text=" in propuesta.respuesta
    assert "%28c%3Aaaaaaaa1%29" in propuesta.respuesta
    assert "Renaser" in propuesta.respuesta
    assert redirigir({"redireccion": turno["redireccion"], "codigos": ["otro0000"]}) is None
    assert redirigir({"redireccion": turno["redireccion"], "codigos": []}) is None


def test_sin_numero_de_destino_se_deriva_a_una_persona():
    propuesta = redirigir(
        {"redireccion": {"aaaaaaa1": {"numero": None, "nombre": None}}, "codigos": ["aaaaaaa1"]}
    )
    assert propuesta.derivar and "wa.me" not in propuesta.respuesta


# --- Marcas y cerebro por número (spec 038, FR-05 y FR-06) -----------------------------------------------------

SIN_MARCA = str(uuid4())
MARCA_A, MARCA_B = str(uuid4()), str(uuid4())
A1, A2, B1 = str(uuid4()), str(uuid4()), str(uuid4())


def marca(marca_id, cuentas, nombre, voz="habla cercano"):
    return pub("MARCA", marca_id=marca_id, nombre=nombre, voz=voz, cuentas=cuentas)


def faq(texto, marca_id=None):
    p = pub("FAQ", pregunta=texto, **({"marca_id": marca_id} if marca_id else {}))
    p["contenido"]["respuesta"] = f"respuesta de {texto}"
    p["contenido"]["palabras"] = [texto]
    return p


def con_marcas():
    return [
        marca(MARCA_A, [A1, A2], "Marca A"),
        marca(MARCA_B, [B1], "Marca B"),
        faq("general"),
        faq("de A", MARCA_A),
        faq("de B", MARCA_B),
    ]


def preguntas(publicaciones):
    return sorted(
        p["contenido"]["facts"]["pregunta"] for p in publicaciones if p["contenido"]["type"] == "FAQ"
    )


def test_la_pregunta_de_una_marca_no_llega_a_otra_marca_ni_a_un_numero_sin_marca_con_varios_numeros():
    for numero, esperadas in ((A1, ["de A"]), (B1, ["de B"]), (SIN_MARCA, [])):
        ve = recortar_a_numero(con_marcas(), {"id": numero, "principal": False, "cuentas_whatsapp": 4})
        assert preguntas(ve) == sorted(esperadas), numero
    principal = recortar_a_numero(con_marcas(), {"id": SIN_MARCA, "principal": True, "cuentas_whatsapp": 4})
    assert preguntas(principal) == ["general"]


def test_el_aislamiento_corre_tambien_con_un_solo_numero():
    for numero, esperadas in ((A1, ["de A", "general"]), (B1, ["de B", "general"]), (SIN_MARCA, ["general"])):
        ve = recortar_a_numero(con_marcas(), {"id": numero, "principal": True, "cuentas_whatsapp": 1})
        assert preguntas(ve) == sorted(esperadas), numero


def test_una_marca_retirada_no_deja_pasar_sus_preguntas():
    sin_la_marca = [p for p in con_marcas() if p["contenido"]["type"] != "MARCA"]
    ve = recortar_a_numero(sin_la_marca, {"id": A1, "principal": True, "cuentas_whatsapp": 1})
    assert preguntas(ve) == ["general"]


def test_se_separa_la_marca_del_numero_y_su_cerebro():
    ve = recortar_a_numero(con_marcas(), {"id": A2, "principal": False, "cuentas_whatsapp": 3})
    resto, la_marca, cerebro = separar_marca(ve)
    assert la_marca["nombre"] == "Marca A" and la_marca["voz"] == "habla cercano"
    assert [p["contenido"]["type"] for p in resto] == ["FAQ"] and preguntas(resto) == ["de A"]
    assert cerebro == [{"pregunta": "de A", "respuesta": "respuesta de de A", "palabras": ["de A"]}]


def test_un_numero_sin_marca_no_tiene_marca_ni_cerebro():
    ve = recortar_a_numero(con_marcas(), {"id": SIN_MARCA, "principal": True, "cuentas_whatsapp": 2})
    resto, la_marca, cerebro = separar_marca(ve)
    assert la_marca is None and cerebro == [] and preguntas(resto) == ["general"]


def test_sin_marcas_el_resultado_es_el_de_siempre():
    todo = catalogo()
    assert recortar_a_numero(todo, {"id": KELIN, "principal": False, "cuentas_whatsapp": 1}) is todo
    resto, la_marca, cerebro = separar_marca(todo)
    assert resto == todo and la_marca is None and cerebro == []
