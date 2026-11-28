"""T013: las piezas puras del motor de recorridos (marcadores, datos publicados, botones)."""

from datetime import date
from uuid import uuid4

import pytest

from renaser_conversacion.dominio import recorridos as r


def publicaciones(campana, evento, ciudad="Arequipa"):
    facts_campana = {"campana_id": "c1", "evento_id": "e1", "ciudad": ciudad, **campana}
    facts_evento = {"evento_id": "e1", "nombre": "Taller", **evento}
    return [
        {"contenido": {"type": "CAMPANA", "facts": facts_campana}},
        {"contenido": {"type": "EVENTO", "facts": facts_evento}},
    ]


DIA = {"dia_id": "d1", "fecha": "2026-10-18", "inicio": "09:00:00", "fin": "13:00:00",
       "lugar": {"sede": "Hotel Ficticio", "direccion": "Av. Ejército 101"}}  # fmt: skip


def test_los_marcadores_se_llenan_con_los_datos_publicados():
    datos = {"evento": "Taller", "fecha": "sábado 18 de octubre"}
    assert r.llenar("{{evento}} el {{ fecha }}", datos) == "Taller el sábado 18 de octubre"


@pytest.mark.parametrize("texto", ["Cuesta {{precio}}", "Hola {{nombre}}", "{{evento}} {{otro_dato}}"])
def test_un_marcador_sin_dato_o_fuera_de_la_lista_impide_enviar(texto):
    assert r.llenar(texto, {"evento": "Taller"}) is None


def test_los_datos_salen_solo_de_lo_publicado():
    pubs = publicaciones(
        {"dias": ["d1"], "como_llegar": "Segundo piso", "quien_dirige": "Ana"}, {"dias": [DIA]}
    )
    datos = r.datos_de_campana(pubs, "c1", "https://chat.whatsapp.com/X")
    assert datos == {
        "evento": "Taller",
        "como_llegar": "Segundo piso",
        "quien_dirige": "Ana",
        "grupo": "https://chat.whatsapp.com/X",
        "fecha": "domingo 18 de octubre",
        "hora": "09:00",
        "lugar": "Hotel Ficticio, Av. Ejército 101",
    }
    assert "precio" not in datos and "enlace_pago" not in datos  # gratuita: nada de cobro


def test_el_precio_y_el_enlace_solo_existen_en_una_campana_de_pago():
    pubs = publicaciones(
        {"acceso": "PAGO", "precio": "150.00", "moneda": "PEN", "enlace_pago": "https://p"}, {}
    )
    datos = r.datos_de_campana(pubs, "c1")
    assert (datos["precio"], datos["enlace_pago"]) == ("S/ 150", "https://p")
    pubs = publicaciones({"acceso": "PAGO", "precio": "49.90", "moneda": "USD"}, {})
    assert r.datos_de_campana(pubs, "c1")["precio"] == "US$ 49.90"
    pubs = publicaciones({"acceso": "GRATIS", "precio": "10"}, {})
    assert "precio" not in r.datos_de_campana(pubs, "c1")


def test_una_campana_que_ya_no_esta_publicada_no_tiene_datos():
    assert r.datos_de_campana(publicaciones({}, {}), "otra") is None


def test_la_campana_solo_usa_sus_dias():
    otro = {**DIA, "dia_id": "d2", "fecha": "2026-10-25"}
    pubs = publicaciones({"dias": ["d2"]}, {"dias": [DIA, otro]})
    assert r.datos_de_campana(pubs, "c1")["fecha"] == "domingo 25 de octubre"
    pubs = publicaciones({}, {"dias": [DIA, otro]})
    assert r.datos_de_campana(pubs, "c1")["fecha"] == "18 y 25 de octubre"


def test_fechas_de_varios_meses():
    assert r._fechas_texto([date(2026, 10, 30), date(2026, 11, 2)]) == "30 de octubre y 2 de noviembre"


def test_los_botones_se_leen_y_los_ajenos_no():
    campana = uuid4()
    assert r.leer_boton(r.id_opcion(campana, 3, "paso_1", "o2")) == ("paso", campana, 3, "paso_1", "o2")
    assert r.leer_boton(r.id_campana(campana)) == ("rec", campana)
    for ajeno in (
        "menu:eventos",
        "inscribir:abc",
        "paso:no-es-uuid:1:a:b",
        f"paso:{campana}:x:a:b",
        "rec:1",
        "",
    ):
        assert r.leer_boton(ajeno) is None


def test_hasta_tres_botones_y_si_no_caben_una_lista():
    tres = [(f"id{i}", t) for i, t in enumerate(["Uno", "Dos", "Tres"])]
    assert r.con_botones("Cuerpo", tres, False, "m").contenido.buttons
    largo = [("a", "Un texto de veinticuatro!!"[:24]), ("b", "Dos")]
    contenido = r.con_botones("Cuerpo", largo, False, "m").contenido
    assert contenido.rows and contenido.button_text  # un título de más de 20 no cabe en un botón
    cuatro = [(f"id{i}", f"Op {i}") for i in range(4)]
    assert r.con_botones("Cuerpo", cuatro, False, "m").contenido.rows
    forzada = r.con_botones("Cuerpo", tres, True, "m").contenido
    assert forzada.rows and not forzada.buttons
    assert r.con_botones("Solo texto", [], False, "m").respuesta == "Solo texto"


def test_el_evento_de_la_campana_solo_deja_sus_dias_para_inscribir():
    otro = {**DIA, "dia_id": "d2", "fecha": "2026-10-25"}
    pubs = publicaciones({"dias": ["d2"]}, {"dias": [DIA, otro]})
    campana = r.campana_publicada(pubs, "c1")
    [evento] = r.Recorridos._del_evento(pubs, campana)
    assert [d["dia_id"] for d in evento["contenido"]["facts"]["dias"]] == ["d2"]
    assert [d["dia_id"] for d in pubs[1]["contenido"]["facts"]["dias"]] == [
        "d1",
        "d2",
    ]  # el original no cambia


def test_eventos_nombrados_por_su_nombre_completo_sin_tildes_ni_mayusculas():
    def pub(tipo, evento_id, nombre):
        return {"contenido": {"type": tipo, "facts": {"evento_id": evento_id, "nombre": nombre}}}

    pubs = [
        pub("EVENTO", "e1", "Arquitectura de la libertad"),
        pub("EVENTO", "e2", "Mujeres que Crean Imperios"),
        pub("EVENTO", "e3", "Yoga"),
        pub("CAMPANA", "e4", "Arequipa · octubre"),
    ]
    assert r.eventos_nombrados(pubs, "Quiero ir a  mujeres que crean imperios el 23") == {"e2"}
    assert r.eventos_nombrados(pubs, "Mujeres que Crean Imperios. Lugar: Centro…") == {"e2"}
    assert r.eventos_nombrados(pubs, "¿Cuándo es la arquitectura de la libertád?") == {"e1"}
    assert r.eventos_nombrados(pubs, "al evento de mujeres") == {"e2"}
    assert r.eventos_nombrados(pubs, "el de la LIBERTAD") == {"e1"}
    assert r.eventos_nombrados(pubs, "hago yoga, me interesa Arequipa · octubre") == set()
    assert r.eventos_nombrados(pubs, "Quiero ir a un evento") == set()


def test_una_palabra_comun_a_dos_eventos_no_nombra_a_ninguno():
    pubs = [
        {"contenido": {"type": "EVENTO", "facts": {"evento_id": "a", "nombre": "Liderazgo · Lima"}}},
        {"contenido": {"type": "EVENTO", "facts": {"evento_id": "b", "nombre": "Liderazgo · Cusco"}}},
    ]
    assert r.eventos_nombrados(pubs, "quiero ir al de liderazgo") == set()
    assert r.eventos_nombrados(pubs, "quiero ir al de liderazgo en cusco") == {"b"}
    assert r.eventos_nombrados(pubs, "quiero ir a un taller") == set()


# ---- Spec 039 (C5): el marcador {{enlace}} -------------------------------------------------------------
def test_el_enlace_de_la_sesion_llena_el_marcador_y_sale_del_primer_dia():
    otro = {
        **DIA,
        "dia_id": "d2",
        "fecha": "2026-10-25",
        "lugar": {"enlace_virtual": "https://zoom.example/2"},
    }
    primero = {**DIA, "lugar": {"sede": "Sala", "enlace_virtual": "https://zoom.example/1"}}
    datos = r.datos_de_campana(publicaciones({}, {"dias": [otro, primero]}), "c1")
    assert datos["enlace"] == "https://zoom.example/1"
    assert r.llenar("Entra aquí: {{enlace}}", datos) == "Entra aquí: https://zoom.example/1"


def test_sin_enlace_el_paso_no_se_envia_y_no_se_confunde_con_el_enlace_de_pago():
    datos = r.datos_de_campana(
        publicaciones({"acceso": "PAGO", "precio": "10", "enlace_pago": "https://p"}, {"dias": [DIA]}), "c1"
    )
    assert "enlace" not in datos and datos["enlace_pago"] == "https://p"
    assert r.llenar("Entra aquí: {{enlace}}", datos) is None  # nunca sale un marcador vacío
    assert r.llenar("Paga aquí: {{enlace_pago}}", datos) == "Paga aquí: https://p"
    # el paso con {{enlace}} no se arma: el motor lo pasa a una persona
    paso = r.PasoRecorrido(
        id="a", titulo="A", estado="INTERES", mensaje={"texto": "Entra: {{enlace}}"}, opciones=[]
    )
    assert r.mensaje_de_paso(paso, "c1", 1, datos) is None
