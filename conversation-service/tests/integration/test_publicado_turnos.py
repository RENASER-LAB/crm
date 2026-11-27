"""G2 (spec 044, B-07): «Publicado» y «Ver mensaje» llegan por el cuarto del equipo, sin abrir pases."""

# ruff: noqa: F811  (las fixtures de otros módulos de prueba se importan y se reciben por nombre)

from conftest import entrada
from test_alertas import ANA
from test_publicador import (  # noqa: F401
    ROSA,
    CrmGruposFalso,
    abrir_ventana,
    avisos,
    correr,
    mundo,
    publicacion,
    salidas,
)

from renaser_conversacion.dominio.boton_publicado import agradecimiento
from renaser_conversacion.workers.cola import Cola


def tocar(almacen, telefono, boton, titulo, n=[0]):  # noqa: B006
    """La persona toca un botón: llega como mensaje interactivo."""
    n[0] += 1
    contenido = {"interactive": {"button_reply": {"id": boton, "title": titulo}}, "type": "interactive"}
    almacen.ingresar(
        [
            entrada(f"t{n[0]}", titulo, remitente=telefono).model_copy(
                update={"tipo": "interactive", "contenido": contenido}
            )
        ]
    )


def escribir(almacen, telefono, texto, n=[0]):  # noqa: B006
    n[0] += 1
    almacen.ingresar([entrada(f"e{n[0]}", texto, remitente=telefono)])


def estados(almacen):
    with almacen.conexion() as conn:
        return [
            r["estado"]
            for r in conn.execute("SELECT estado FROM estado_publicacion_envio ORDER BY ocurrio_en, estado")
        ]


def textos(almacen):
    return [s["contenido"].get("body") for s in salidas(almacen) if s["contenido"]["type"] == "text"]


def con_aviso_entregado(almacen, mundo):
    abrir_ventana(almacen, ROSA)
    pub = publicacion(mundo)
    crm = CrmGruposFalso([pub])
    correr(almacen, crm, mundo, 0)
    return pub, crm


def test_el_boton_publicado_marca_una_vez_y_corta_los_avisos(almacen, cuenta, mundo):
    pub, crm = con_aviso_entregado(almacen, mundo)
    tocar(almacen, ROSA, f"gpub:ok:{pub.id}", "Publicado")
    correr(almacen, crm, mundo, 1)
    antes = len(salidas(almacen))
    assert estados(almacen).count("PUBLICADA") == 1
    assert textos(almacen)[1:] == [agradecimiento("Rosa", ROSA)]  # un solo «gracias»
    correr(almacen, crm, mundo, 1)  # otra vuelta: ni un segundo «gracias» ni un segundo estado
    tocar(almacen, ROSA, f"gpub:ok:{pub.id}", "Publicado")  # y tocarlo dos veces tampoco duplica
    correr(almacen, crm, mundo, 2)
    assert estados(almacen).count("PUBLICADA") == 1
    assert len(salidas(almacen)) == antes
    # el CRM todavía la lista como entregada: no llegan ni el recordatorio ni el aviso al jefe
    correr(almacen, crm, mundo, 31)
    correr(almacen, crm, mundo, 61)
    assert len(salidas(almacen)) == antes
    assert {a[1] for a in avisos(almacen) if a[0] in (2, 3)} == {"OMITIDA"}
    assert "PUBLICADA" in [e[1] for e in crm.estados]


def test_publicado_y_listo_como_respuesta_al_aviso_marcan_igual(almacen, cuenta, mundo):
    pub, crm = con_aviso_entregado(almacen, mundo)
    escribir(almacen, ROSA, "Listo")
    correr(almacen, crm, mundo, 1)
    assert estados(almacen).count("PUBLICADA") == 1


def test_un_mensaje_comun_del_equipo_no_abre_pase_ni_lo_toma_el_bot(almacen, cuenta, mundo):
    pub, crm = con_aviso_entregado(almacen, mundo)
    escribir(almacen, ROSA, "hola, ¿a qué hora es la clase de hoy?")
    escribir(almacen, ROSA, "listo")  # ya no contesta al aviso: entre los dos habló de otra cosa
    correr(almacen, crm, mundo, 1)
    assert "PUBLICADA" not in estados(almacen)
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM pase_humano").fetchone()["n"] == 0
    assert Cola(almacen).tomar() is None


def test_un_boton_de_otra_persona_no_marca(almacen, cuenta, mundo):
    pub, crm = con_aviso_entregado(almacen, mundo)
    abrir_ventana(almacen, ANA)
    tocar(almacen, ANA, f"gpub:ok:{pub.id}", "Publicado")
    correr(almacen, crm, mundo, 1)
    assert "PUBLICADA" not in estados(almacen)


def test_ver_mensaje_entrega_el_mensaje_listo_una_sola_vez(almacen, cuenta, mundo):
    pub = publicacion(mundo)
    crm = CrmGruposFalso([pub])
    correr(almacen, crm, mundo, 0)  # ventana cerrada: solo la plantilla
    assert [s["contenido"]["type"] for s in salidas(almacen)] == ["template"]
    tocar(almacen, ROSA, f"gpub:ver:{pub.id}", "Ver mensaje")
    correr(almacen, crm, mundo, 1)
    correr(almacen, crm, mundo, 1)
    nuevos = salidas(almacen)[1:]
    assert [s["contenido"]["type"] for s in nuevos] == ["text", "interactive"]
    assert nuevos[0]["contenido"]["body"] == pub.texto
    assert nuevos[1]["contenido"]["buttons"][0]["id"] == f"gpub:ok:{pub.id}"
