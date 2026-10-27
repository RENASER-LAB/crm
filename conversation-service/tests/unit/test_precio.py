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


def evento_con_horario(nombre, slug, hora="18:00", lugar=None, acceso=None):
    pub, evento_id = evento(nombre, slug)
    facts = pub["contenido"]["facts"]
    from datetime import timedelta

    from renaser_conversacion.dominio.modelos import ahora

    inicio = ahora() + timedelta(days=5)
    facts["dias"] = [
        {
            "dia_id": str(uuid4()),
            "fecha": inicio.date().isoformat(),
            "inicio": hora,
            "inicio_utc": inicio.isoformat(),
        }
    ]
    if lugar:
        facts["lugar"] = lugar
    if acceso:
        facts["acceso"] = acceso
    return pub, evento_id


def test_un_evento_publicado_como_gratuito_y_sin_campanas_dice_que_es_gratis():
    pub, _ = evento_con_horario("Taller de ventas", "ventas-26", acceso="GRATIS")

    p = _Precios().atender(turno([pub], "¿cuánto cuesta?"))

    assert "es gratis" in p.respuesta and "Taller de ventas" in p.respuesta


def test_sin_campanas_y_sin_que_el_crm_diga_que_es_gratis_no_inventa_un_precio():
    pub, _ = evento_con_horario("Taller de ventas", "ventas-26")

    assert _Precios().atender(turno([pub], "¿cuánto cuesta?")) is None


def test_con_campanas_manda_el_precio_de_ellas_aunque_el_evento_diga_gratis():
    pub, evento_id = evento_con_horario("Taller de ventas", "ventas-26", acceso="GRATIS")

    p = _Precios().atender(turno([pub, campana(evento_id, **PAGO)], "¿cuánto cuesta?"))

    assert "S/ 30.00" in p.respuesta


@pytest.mark.parametrize("oferta", [PAGO, GRATIS], ids=["de pago", "gratuito"])
def test_precio_y_hora_en_el_mismo_mensaje_responde_las_dos_cosas(oferta):
    pub, evento_id = evento_con_horario("Encuentro de Finanzas", "finanzas-26", hora="18:30")

    p = _Precios().atender(turno([pub, campana(evento_id, **oferta)], "¿Cuánto cuesta y a qué hora es?"))

    assert ("S/ 30.00" if oferta is PAGO else "es gratis") in p.respuesta
    assert "6:30 p. m." in p.respuesta and not p.derivar


def test_precio_y_lugar_responde_el_lugar_publicado():
    pub, evento_id = evento_con_horario(
        "Encuentro de Finanzas",
        "finanzas-26",
        lugar={"sede": "Auditorio Umacollo", "direccion": "Av. Belaúnde 117"},
    )

    p = _Precios().atender(turno([pub, campana(evento_id, **PAGO)], "cuanto cuesta y donde es"))

    assert "S/ 30.00" in p.respuesta and "Auditorio Umacollo, Av. Belaúnde 117" in p.respuesta


def test_precio_y_fecha_responde_la_fecha():
    pub, evento_id = evento_con_horario("Encuentro de Finanzas", "finanzas-26")

    p = _Precios().atender(turno([pub, campana(evento_id, **PAGO)], "¿cuánto cuesta y cuándo es?"))

    assert "S/ 30.00" in p.respuesta and "📅 Fecha:" in p.respuesta


def test_si_falta_el_dato_que_ademas_pregunta_no_responde_a_medias():
    pub, evento_id = evento("Encuentro de Finanzas", "finanzas-26")  # sin horario publicado

    assert (
        _Precios().atender(turno([pub, campana(evento_id, **PAGO)], "¿cuánto cuesta y a qué hora es?"))
        is None
    )


def test_donde_pago_no_se_toma_por_el_lugar():
    pub, evento_id = evento_con_horario("Encuentro de Finanzas", "finanzas-26")

    p = _Precios().atender(turno([pub, campana(evento_id, **PAGO)], "¿cuánto cuesta y dónde pago?"))

    assert "S/ 30.00" in p.respuesta and "📍" not in p.respuesta
