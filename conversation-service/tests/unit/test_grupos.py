"""Spec 013: las reglas de elección del grupo, sin base ni red."""

from grupos_util import AQP, CUSCO, FUERA, G_AQP, G_CUSCO, GENERAL, catalogo

from renaser_conversacion.dominio import grupos
from renaser_conversacion.dominio.grupos import (
    SelectorFijo,
    SelectorTurno,
    catalogo_de,
    ciudad_de_mudanza,
    ciudad_de_texto,
    normalizar,
)


def selector(**kw):
    publicaciones = [{"contenido": {"type": "GRUPOS", "facts": catalogo()}}]
    kw.setdefault("general", GENERAL)
    return SelectorTurno(catalogo_de(publicaciones), **kw)


def campana(grupo=None, origen="CAMPANA", ciudad="Arequipa"):
    hechos = {"campana_id": "c1", "codigo": "abcd2345", "ciudad": ciudad}
    if grupo:
        hechos |= {"grupo_whatsapp_id": grupo, "grupo_origen": origen}
    return hechos


def test_normalizar_es_igual_que_en_el_crm():
    # Los mismos casos que `EnlaceYCiudadesTest` de Java.
    assert normalizar("  CUSCO ") == "cusco"
    assert normalizar("Junín") == "junin"
    assert normalizar("San  Martín de Porres") == "san martin de porres"
    assert normalizar("Perú.") == "peru"
    assert normalizar("Nueva-York!") == "nueva york"
    assert normalizar(None) == ""


def test_el_catalogo_solo_toma_enlaces_de_invitacion():
    pubs = [
        {
            "contenido": {
                "type": "GRUPOS",
                "facts": {
                    "grupos": [
                        {"id": "a", "nombre": "A", "enlace": "https://evil.example/x", "ciudades": ["a"]},
                        {
                            "id": "b",
                            "nombre": "B",
                            "enlace": CUSCO,
                            "ciudades": ["Cusco"],
                            "fuera_del_peru": False,
                        },
                    ]
                },
            }
        }
    ]
    assert [g.id for g in catalogo_de(pubs)] == ["b"]
    assert catalogo_de([]) == []
    assert catalogo_de([{"contenido": {"type": "FAQ", "facts": {}}}]) == []


def test_la_ciudad_manda_sobre_todo():
    e = selector().elegir("Cusco")
    assert (e.tipo, e.enlace, e.motivo) == ("ENLACE", CUSCO, "CIUDAD")
    e = selector(hechos_campana=campana(G_AQP), campana_id="c1").elegir("arequipa", sin_conflicto=True)
    assert e.enlace == AQP


def test_pais_distinto_de_peru_da_fuera_del_peru():
    for dicho in ("Chile", "chile", "Estados Unidos", "España", "fuera del Perú", "Otro país"):
        e = selector().elegir(dicho)
        assert (e.enlace, e.motivo) == (FUERA, "FUERA_DEL_PERU"), dicho


def test_ciudad_del_peru_sin_grupo_cae_a_la_campana_y_luego_al_general():
    sin = selector().elegir("Tacna")
    assert (sin.enlace, sin.motivo) == (GENERAL, "GENERAL")
    con = selector(hechos_campana=campana(G_AQP), campana_id="c1").elegir("Tacna")
    assert (con.enlace, con.motivo) == (AQP, "CAMPANA")
    evento = selector(hechos_campana=campana(G_CUSCO, "EVENTO"), campana_id="c1").elegir("Tacna")
    assert (evento.enlace, evento.motivo) == (CUSCO, "EVENTO")


def test_sin_ciudad_se_pregunta_si_hay_grupos_por_zona():
    e = selector().elegir()
    assert e.tipo == "CIUDAD"
    assert [g.nombre for g in e.opciones] == ["Arequipa", "Cusco"]
    assert selector(ciudad_conocida="Arequipa").elegir().enlace == AQP  # la conoce: no pregunta


def test_sin_ciudad_y_sin_grupos_por_zona_no_pregunta():
    s = SelectorTurno([], general=GENERAL)
    assert s.elegir().enlace == GENERAL
    assert SelectorTurno([], general="").elegir().tipo == "NADA"


def test_arequipa_en_campana_de_cusco_pregunta_y_respeta_lo_elegido():
    s = selector(hechos_campana=campana(G_CUSCO, ciudad="Cusco"), campana_id="c1", ciudad_conocida="Arequipa")
    e = s.elegir()
    assert e.tipo == "GRUPO"
    assert [g.nombre for g in e.opciones] == ["Cusco", "Arequipa"]
    elegido = selector(
        hechos_campana=campana(G_CUSCO, ciudad="Cusco"),
        campana_id="c1",
        ciudad_conocida="Arequipa",
        eleccion_campana=G_CUSCO,
    ).elegir()
    assert (elegido.tipo, elegido.enlace) == ("ENLACE", CUSCO)
    # Sin conflicto (acaba de mudarse): su ciudad.
    assert s.elegir("Arequipa", sin_conflicto=True).enlace == AQP


def test_no_se_repite_el_enlace_ya_mandado():
    s = selector(ciudad_conocida="Cusco", enviados=frozenset({CUSCO}))
    assert s.ya_enviado(s.elegir())
    assert not s.ya_enviado(s.elegir("Arequipa"))
    assert not SelectorFijo(GENERAL).ya_enviado(SelectorFijo(GENERAL).elegir())


def test_marcador_del_texto_nunca_pregunta():
    assert selector(ciudad_conocida="Cusco").enlace_para_marcador() == CUSCO
    assert selector().enlace_para_marcador() == GENERAL
    assert SelectorFijo("").enlace_para_marcador() == ""


def test_el_efecto_anota_el_envio_y_la_eleccion_solo_si_la_hay():
    e = selector(hechos_campana=campana(G_AQP), campana_id="c1").elegir("Tacna")
    assert e.efecto() == {
        "envio": {"grupo_ref": G_AQP, "enlace": AQP, "motivo": "CAMPANA", "campana_id": "c1"}
    }
    assert "eleccion" in e.efecto(eleccion_campana=True)
    assert selector().elegir().efecto() is None  # una pregunta no anota nada


def test_lectura_de_ciudades_y_mudanzas():
    assert ciudad_de_texto("soy de Cusco") == "Cusco"
    assert ciudad_de_texto("Vivo en Lima.") == "Lima"
    assert ciudad_de_texto("hola") is None
    assert ciudad_de_texto("¿cuánto cuesta?") is None
    assert ciudad_de_mudanza("Me mudé a Cusco") == "Cusco"
    assert ciudad_de_mudanza("ahora vivo en Lima") == "Lima"
    assert ciudad_de_mudanza("me fui a vivir a Tacna!") == "Tacna"
    assert ciudad_de_mudanza("soy de Lima") is None  # decir de dónde es no es mudarse
    assert ciudad_de_mudanza("quiero el grupo") is None


def test_las_preguntas_caben_en_whatsapp():
    # Hasta 3 botones de 20 letras; si no, lista de hasta 10 filas con título de 24.
    pregunta = grupos.pregunta_ciudad(selector().elegir())
    assert pregunta.contenido.rows and len(pregunta.contenido.rows) == 4
    assert pregunta.respuesta.endswith(grupos.PIDE_CIUDAD)
    zonas = [grupos.Grupo(f"z{i}", f"Zona {i}", AQP, frozenset({f"z{i}"})) for i in range(12)]
    grande = grupos.pregunta_ciudad(grupos.Eleccion("CIUDAD", opciones=zonas))
    assert len(grande.contenido.rows) == 10  # 8 zonas + «Otra ciudad» + «Fuera del Perú»
    assert grande.contenido.rows[-1].title == "Fuera del Perú"


def test_el_catalogo_de_grupos_que_publica_el_crm_es_una_publicacion_valida_sin_caducidad():
    """Lo encontró la prueba e2e: el catálogo no caduca solo, como las preguntas frecuentes."""
    from renaser_conversacion.dominio.contratos import Publicacion

    publicacion = Publicacion.model_validate(
        {
            "source": "crm",
            "external_entity": "grupos:catalogo",
            "revision": 1,
            "published_at": "2026-10-15T12:00:00Z",
            "valid_until": None,
            "retired": False,
            "content": {
                "type": "GRUPOS",
                "palabras": [],
                "respuesta": "Grupos de WhatsApp (3).",
                "facts": catalogo(),
            },
            "approved_by": "crm:grupos",
        }
    )
    assert publicacion.valid_until is None
    # Una campaña sí sigue exigiendo caducidad.
    import pytest

    with pytest.raises(ValueError):
        Publicacion.model_validate(
            {
                **publicacion.model_dump(mode="json"),
                "content": {"type": "CAMPANA", "palabras": [], "respuesta": "x"},
            }
        )


def test_campana_sin_grupo_no_da_ninguno_ni_el_de_su_ciudad_ni_el_general():
    # 23 nov 2026: si el equipo no le puso grupo a la campaña, el bot no entrega nada.
    s = selector(hechos_campana=campana(), campana_id="c1")
    assert s.elegir().tipo == "NADA"
    assert s.elegir("Arequipa").tipo == "NADA"
    assert s.elegir("Tacna").tipo == "NADA"
    assert (
        selector(hechos_campana=campana(), campana_id="c1", ciudad_conocida="Arequipa").elegir().tipo
        == "NADA"
    )
    assert s.enlace_para_marcador() == ""


def test_sin_campana_sigue_el_orden_de_siempre():
    assert selector().elegir("Tacna").enlace == GENERAL
    assert selector(ciudad_conocida="Arequipa").elegir().enlace == AQP
