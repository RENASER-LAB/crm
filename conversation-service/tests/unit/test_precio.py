"""«¿Cuánto cuesta?» (spec 021): el precio publicado o «es gratis», de un evento de pago y de uno gratuito."""

from uuid import uuid4

import pytest

from renaser_conversacion.dominio.oferta_publicada import monto, precio_del_evento
from renaser_conversacion.dominio.precio import Precios


class _Precios(Precios):
    def __init__(self, codigo=None):
        super().__init__(None)
        self.codigo = codigo

    def _codigo_de_su_enlace(self, turno):
        return self.codigo


def evento(nombre, slug):
    evento_id = uuid4()
    publicacion = {
        "id": uuid4(),
        "contenido": {
            "type": "EVENTO",
            "respuesta": nombre,
            "facts": {"evento_id": str(evento_id), "slug": slug, "nombre": nombre},
        },
    }
    return publicacion, evento_id


def campana(evento_id, codigo="c1", **oferta):
    facts = {"campana_id": str(uuid4()), "evento_id": str(evento_id), "codigo": codigo} | oferta
    return {"id": uuid4(), "contenido": {"type": "CAMPANA", "respuesta": "x", "facts": facts}}


def turno(publicaciones, texto):
    entrada = {"id": uuid4(), "tipo": "text", "texto": texto, "contenido": {}}
    return {"id": uuid4(), "entradas": [entrada], "publicaciones": publicaciones, "historial": [entrada]}


PAGO = {"acceso": "PAGO", "precio": "30.00", "moneda": "PEN"}
GRATIS = {"acceso": "GRATIS"}


@pytest.mark.parametrize(
    "texto", ["¿Cuánto cuesta?", "cuanto es", "precio", "¿tiene costo?", "cuánto cobran"]
)
def test_en_un_evento_de_pago_responde_el_precio_publicado(texto):
    pub, evento_id = evento("Encuentro de Finanzas", "finanzas-26")

    p = _Precios().atender(turno([pub, campana(evento_id, **PAGO)], texto))

    assert "S/ 30.00" in p.respuesta and "Encuentro de Finanzas" in p.respuesta
    assert not p.derivar and p.motivo == "precio_publicado"


def test_en_un_evento_gratuito_dice_que_es_gratis():
    pub, evento_id = evento("Taller de ventas", "ventas-26")

    p = _Precios().atender(turno([pub, campana(evento_id, **GRATIS)], "¿cuánto cuesta?"))

    assert "es gratis" in p.respuesta and "S/" not in p.respuesta


def test_el_precio_se_dice_con_dos_decimales_y_la_moneda():
    assert monto({"precio": "150", "moneda": "PEN"}) == "S/ 150.00"
    assert monto({"precio": "49.9", "moneda": "USD"}) == "US$ 49.90"
    assert monto({"precio": "0", "moneda": "PEN"}) is None
    assert monto({"precio": "abc"}) is None


def test_con_varios_eventos_responde_el_que_nombra():
    finanzas, id_finanzas = evento("Encuentro de Finanzas", "finanzas-26")
    retiro, id_retiro = evento("Retiro de silencio", "retiro-26")
    publicaciones = [finanzas, retiro, campana(id_finanzas, "f", **PAGO), campana(id_retiro, "r", **GRATIS)]

    por_finanzas = _Precios().atender(turno(publicaciones, "¿cuánto cuesta el de finanzas?"))
    por_el_retiro = _Precios().atender(turno(publicaciones, "cuanto cuesta el retiro"))

    assert "S/ 30.00" in por_finanzas.respuesta
    assert "es gratis" in por_el_retiro.respuesta


def test_con_varios_eventos_y_ninguno_nombrado_no_adivina():
    uno, id_uno = evento("Encuentro de Finanzas", "finanzas-26")
    otro, id_otro = evento("Retiro de silencio", "retiro-26")
    publicaciones = [uno, otro, campana(id_uno, **PAGO), campana(id_otro, **GRATIS)]

    assert _Precios().atender(turno(publicaciones, "¿cuánto cuesta?")) is None


def test_si_las_campañas_del_evento_se_contradicen_no_adivina():
    pub, evento_id = evento("Encuentro de Finanzas", "finanzas-26")

    mixto = [pub, campana(evento_id, "a", **PAGO), campana(evento_id, "b", **GRATIS)]
    distinto = [pub, campana(evento_id, "a", **PAGO), campana(evento_id, "b", acceso="PAGO", precio="50")]

    assert _Precios().atender(turno(mixto, "¿cuánto cuesta?")) is None
    assert _Precios().atender(turno(distinto, "¿cuánto cuesta?")) is None


def test_quien_llego_por_el_enlace_de_una_campana_recibe_el_precio_de_esa_campana():
    pub, evento_id = evento("Encuentro de Finanzas", "finanzas-26")
    publicaciones = [
        pub,
        campana(evento_id, "a", **PAGO),
        campana(evento_id, "b", acceso="PAGO", precio="50"),
    ]

    p = _Precios(codigo="B").atender(turno(publicaciones, "¿cuánto cuesta?"))

    assert "S/ 50.00" in p.respuesta
    assert precio_del_evento(publicaciones, evento_id, "a") == ("PAGO", "S/ 30.00")


def test_sin_campanas_publicadas_no_inventa_un_precio():
    pub, _ = evento("Encuentro de Finanzas", "finanzas-26")

    assert _Precios().atender(turno([pub], "¿cuánto cuesta?")) is None


@pytest.mark.parametrize("texto", ["¿dónde es?", "quiero inscribirme", "hola", "¿dónde pago?"])
def test_lo_que_no_pregunta_por_el_precio_no_se_toca(texto):
    pub, evento_id = evento("Encuentro de Finanzas", "finanzas-26")

    assert _Precios().atender(turno([pub, campana(evento_id, **PAGO)], texto)) is None


def test_con_varios_eventos_sin_nombrar_ninguno_responde_el_de_su_enlace():
    finanzas, id_finanzas = evento("Encuentro de Finanzas", "finanzas-26")
    retiro, id_retiro = evento("Retiro de silencio", "retiro-26")
    publicaciones = [finanzas, retiro, campana(id_finanzas, "f", **PAGO), campana(id_retiro, "r", **GRATIS)]

    por_finanzas = _Precios(codigo="F").atender(turno(publicaciones, "¿cuánto cuesta?"))
    por_el_retiro = _Precios(codigo="r").atender(turno(publicaciones, "¿cuánto cuesta?"))

    assert "S/ 30.00" in por_finanzas.respuesta and "Encuentro de Finanzas" in por_finanzas.respuesta
    assert "es gratis" in por_el_retiro.respuesta


def test_el_evento_nombrado_manda_sobre_el_de_su_enlace():
    finanzas, id_finanzas = evento("Encuentro de Finanzas", "finanzas-26")
    retiro, id_retiro = evento("Retiro de silencio", "retiro-26")
    publicaciones = [finanzas, retiro, campana(id_finanzas, "f", **PAGO), campana(id_retiro, "r", **GRATIS)]

    p = _Precios(codigo="f").atender(turno(publicaciones, "¿cuánto cuesta el retiro?"))

    assert "es gratis" in p.respuesta
