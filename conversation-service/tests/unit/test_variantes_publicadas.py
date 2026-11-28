"""Spec 037: el CRM publica cada variante activa como otra publicación CAMPANA (`facts.variante_id`,
`external_entity="variante:<id>"`) con los hechos de su campaña y su propio `codigo` y `saludo_wa`.

Lo que busca por campaña o por evento debe usar la publicación madre; lo que busca por código (atribución,
frases de entrada, redirección de número) debe seguir encontrando a la variante."""

from datetime import UTC, datetime
from uuid import uuid4

from renaser_conversacion.dominio import grupos, menu, numero_catalogo, oferta_publicada, recorridos
from renaser_conversacion.dominio.frases import codigo_por_frase

EVENTO_ID, CAMPANA_ID, VARIANTE_ID = str(uuid4()), str(uuid4()), str(uuid4())
CODIGO_CAMPANA, CODIGO_VARIANTE = "abcd2345", "bcde3456"


def _publicacion(tipo, **hechos):
    return {
        "id": uuid4(),
        "contenido": {"type": tipo, "respuesta": "Taller ficticio.", "facts": hechos},
        "published_at": datetime(2026, 11, 1, tzinfo=UTC),
        "revision": 1,
    }


def _evento():
    return _publicacion("EVENTO", evento_id=EVENTO_ID, nombre="Taller ficticio")


def _campana():
    return _publicacion(
        "CAMPANA",
        campana_id=CAMPANA_ID,
        evento_id=EVENTO_ID,
        codigo=CODIGO_CAMPANA,
        saludo_wa="Quiero la entrada general",
        acceso="PAGO",
        precio="30.00",
        moneda="PEN",
    )


def _variante():
    p = _campana()
    p["contenido"]["facts"] |= {
        "variante_id": VARIANTE_ID,
        "codigo": CODIGO_VARIANTE,
        "saludo_wa": "Quiero la experiencia VIP",
    }
    return p


def test_el_menu_de_eventos_no_repite_el_evento_por_cada_variante():
    turno = {"publicaciones": [_evento(), _campana(), _variante(), _variante()]}
    propuesta = menu._eventos_o_captacion(turno, "menu_eventos")
    assert propuesta.respuesta.count("Taller ficticio.") == 1
    assert len(propuesta.fuentes) == 1


def test_buscar_por_campana_id_devuelve_la_campana_y_no_la_variante():
    # La variante va PRIMERO: si la búsqueda se quedara con la primera CAMPANA, devolvería la variante.
    pubs = [_variante(), _campana()]
    for buscar in (grupos.campana_por_id, recorridos.campana_publicada):
        hechos = buscar(pubs, CAMPANA_ID)
        assert hechos is not None and hechos["codigo"] == CODIGO_CAMPANA
        assert "variante_id" not in hechos
    assert grupos.campana_por_id([_variante()], CAMPANA_ID) is None
    assert recorridos.campana_publicada([_variante()], CAMPANA_ID) is None


def test_el_codigo_de_la_variante_sigue_atribuyendo():
    pubs = [_evento(), _campana(), _variante()]
    assert grupos.campana_de_codigo(pubs, CODIGO_VARIANTE)["variante_id"] == VARIANTE_ID
    assert grupos.campana_de_codigo(pubs, CODIGO_CAMPANA).get("variante_id") is None
    assert oferta_publicada.evento_de_la_campana(pubs, CODIGO_VARIANTE) == EVENTO_ID
    assert codigo_por_frase("quiero la experiencia vip, hola", pubs) == CODIGO_VARIANTE
    assert codigo_por_frase("quiero la entrada general, hola", pubs) == CODIGO_CAMPANA


def test_la_oferta_del_evento_la_da_la_campana_y_la_variante_solo_por_su_codigo():
    variante = _variante()
    # Una variante con otro precio no vuelve ambigua a la campaña.
    variante["contenido"]["facts"]["precio"] = "50.00"
    pubs = [_evento(), _campana(), variante]
    assert oferta_publicada.precio_del_evento(pubs, EVENTO_ID) == ("PAGO", "S/ 30.00")
    assert oferta_publicada.precio_del_evento(pubs, EVENTO_ID, CODIGO_VARIANTE) == ("PAGO", "S/ 50.00")
    assert oferta_publicada.precio_del_evento(pubs, EVENTO_ID, CODIGO_CAMPANA) == ("PAGO", "S/ 30.00")


def test_la_redireccion_de_numero_incluye_el_codigo_de_la_variante():
    otro = {"numero": "51900000001", "nombre": "Otro"}
    evento = _evento()
    evento["contenido"]["facts"]["numeros"] = [otro]
    cuenta = {"id": uuid4(), "principal": False, "cuentas_whatsapp": 2}
    mapa = numero_catalogo.mapa_redireccion([evento, _campana(), _variante()], cuenta)
    assert set(mapa) == {CODIGO_CAMPANA, CODIGO_VARIANTE}
