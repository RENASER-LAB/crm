"""Catálogo por número (spec 025, R10): qué ve cada número y a quién se redirige."""

from uuid import uuid4

from renaser_conversacion.dominio.numero_catalogo import mapa_redireccion, recortar_a_numero, redirigir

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
