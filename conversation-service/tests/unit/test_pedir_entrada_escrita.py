"""«Quiero mi entrada del sábado», escrito (spec 021): ofrece el botón, no entrega nada ni pasa al equipo."""

import asyncio
from types import SimpleNamespace
from uuid import uuid4

import pytest
from test_oferta_de_dias import _CRM, _Almacen, dia_de_semana, evento, turno

from renaser_conversacion.dominio.contratos import SujetoCanal
from renaser_conversacion.dominio.modelos import ahora, nuevo_id
from renaser_conversacion.dominio.operaciones import HerramientasNegocio


def _con_registro(pub, evento_id, dias, estado="REGISTRADO"):
    registro = SimpleNamespace(registro_id=uuid4(), evento_id=evento_id, estado=estado, dias=dias)
    h = HerramientasNegocio(_Almacen(), _CRM([registro]))
    h._sujeto = lambda turno, mensaje: SujetoCanal(
        account_id=nuevo_id(),
        conversation_id=nuevo_id(),
        message_id=nuevo_id(),
        interlocutor="51999999999",
        provider_message_id="wamid.x",
        occurred_at=ahora(),
        evidence_hash="a" * 64,
    )
    return h, registro


def _pide(h, t):
    return asyncio.run(h._ofrecer_entrada(t, t["entradas"][-1]))


def test_con_siete_dias_pedir_la_entrada_de_un_dia_ofrece_el_boton_de_ese_dia():
    pub, evento_id, dias = evento(7)
    h, registro = _con_registro(pub, evento_id, dias)

    p = _pide(h, turno(pub, f"quiero mi entrada del {dia_de_semana(pub, 5)}"))

    assert [b.id for b in p.contenido.buttons] == [f"qr:{registro.registro_id}:{dias[5]}"]
    assert not p.derivar


def test_pedir_la_entrada_sin_decir_el_dia_ofrece_la_lista_de_sus_dias():
    pub, evento_id, dias = evento(7)
    h, registro = _con_registro(pub, evento_id, dias)

    p = _pide(h, turno(pub, "me mandas mi entrada porfa"))

    assert [r.id for r in p.contenido.rows] == [f"qr:{registro.registro_id}:{d}" for d in dias]
    assert not p.derivar


def test_con_un_solo_dia_ofrece_su_boton_sin_preguntar():
    pub, evento_id, dias = evento(1)
    h, registro = _con_registro(pub, evento_id, dias)

    p = _pide(h, turno(pub, "mi qr"))

    assert [b.id for b in p.contenido.buttons] == [f"qr:{registro.registro_id}:{dias[0]}"]


def test_un_texto_que_no_pide_la_entrada_no_ofrece_nada():
    pub, evento_id, dias = evento(7)
    h, _ = _con_registro(pub, evento_id, dias)

    assert _pide(h, turno(pub, "hola, buenas tardes")) is None


def test_quien_cancelo_no_recibe_oferta_de_entrada():
    pub, evento_id, dias = evento(7)
    h, _ = _con_registro(pub, evento_id, dias, estado="CANCELADO")

    assert _pide(h, turno(pub, "mi entrada")) is None


@pytest.mark.parametrize(
    "texto",
    [
        "mi entrada",
        "quiero mi entrada del sábado",
        "mándame la entrada",
        "pásame el QR por favor",
        "me mandas el qr",
        "no me llegó el QR",
        "quiero la entrada del jueves",
        "necesito mi ticket",
    ],
)
def test_pide_la_suya(texto):
    pub, evento_id, dias = evento(7)
    h, registro = _con_registro(pub, evento_id, dias)

    assert _pide(h, turno(pub, texto)) is not None


@pytest.mark.parametrize(
    "texto",
    [
        "¿hay entradas para otro evento?",
        "¿cuánto cuestan las entradas?",
        "quiero entradas para mi hermana",
        "¿venden entradas el día del evento?",
        "el qr es seguro?",
        "me gustó el evento, gracias",
        "¿dónde compro entradas?",
    ],
)
def test_no_se_confunde_con_pedir_la_suya(texto):
    pub, evento_id, dias = evento(7)
    h, registro = _con_registro(pub, evento_id, dias)

    assert _pide(h, turno(pub, texto)) is None


def test_no_ofrece_la_entrada_de_un_dia_que_ya_paso():
    pub, evento_id, dias = evento(4, inicio=-2)  # anteayer, ayer, hoy, mañana
    h, registro = _con_registro(pub, evento_id, dias)

    p = _pide(h, turno(pub, "mi entrada"))

    ofrecidos = [o.id for o in (p.contenido.buttons or p.contenido.rows)]
    assert ofrecidos == [f"qr:{registro.registro_id}:{d}" for d in dias[2:]]


def test_si_todos_sus_dias_ya_pasaron_no_ofrece_nada():
    pub, evento_id, dias = evento(2, inicio=-5)
    h, _ = _con_registro(pub, evento_id, dias)

    assert _pide(h, turno(pub, "mi entrada")) is None
