"""Inscribirse sin recibir mensajes y ACEPTO (spec 021, D2): textos, contrato y selección. Sin base."""

import asyncio
from types import SimpleNamespace
from uuid import uuid4

import pytest
from test_oferta_de_dias import _CRM, _Almacen, evento, mensaje, turno

from renaser_conversacion.dominio.contratos import Inscribir, RegistroCRM
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, nuevo_id
from renaser_conversacion.dominio.operaciones import (
    ACEPTO,
    MENSAJES_ACEPTADOS,
    NADA_QUE_ACEPTAR,
    PAGO_PENDIENTE,
    SIN_MENSAJES_AVISO,
    HerramientasNegocio,
    entrega_entradas,
)


def _solicitud(tipo, **campos):
    return SimpleNamespace(operation=SimpleNamespace(type=tipo, **campos))


def _aplicada(reason=None, aceptados=None, instruccion=None):
    return SimpleNamespace(
        estado="APLICADA", reason=reason, instruccion_pago=instruccion, mensajes_aceptados=aceptados
    )


@pytest.mark.parametrize("texto", ["ACEPTO", "acepto", "Acepto.", "  ¡Acepto! "])
def test_acepto_escrito_se_reconoce(texto):
    from renaser_conversacion.dominio.dia_nombrado import sin_tildes

    assert ACEPTO.match(sin_tildes(texto))


@pytest.mark.parametrize("texto", ["no acepto", "acepto la oferta", "Acepto: jue 30/10", "aceptar", ""])
def test_otros_textos_no_son_acepto(texto):
    from renaser_conversacion.dominio.dia_nombrado import sin_tildes

    assert not ACEPTO.match(sin_tildes(texto))


def test_el_aviso_de_inscripcion_sin_mensajes_dice_que_no_habra_recordatorios_y_como_sumarse():
    texto = HerramientasNegocio._texto_resultado(_solicitud("INSCRIBIR", sin_mensajes=True), _aplicada())

    assert texto == SIN_MENSAJES_AVISO
    assert "No te enviaremos recordatorios" in texto and "ACEPTO" in texto


def test_una_inscripcion_normal_no_cambia_su_texto():
    texto = HerramientasNegocio._texto_resultado(_solicitud("INSCRIBIR", sin_mensajes=None), _aplicada())

    assert texto != SIN_MENSAJES_AVISO and "víspera" in texto


def test_acepto_aplicado_dice_que_desde_ahora_hay_recordatorios():
    texto = HerramientasNegocio._texto_resultado(_solicitud("ACEPTAR_MENSAJES"), _aplicada())

    assert texto == MENSAJES_ACEPTADOS


def test_la_inscripcion_sin_mensajes_entrega_las_entradas_en_el_momento_salvo_sin_pago():
    sin = _solicitud("INSCRIBIR", sin_mensajes=True)
    con = _solicitud("INSCRIBIR", sin_mensajes=None)

    assert entrega_entradas(sin, _aplicada())
    assert not entrega_entradas(sin, _aplicada(PAGO_PENDIENTE))
    assert not entrega_entradas(con, _aplicada())
    assert entrega_entradas(_solicitud("REENVIAR_QR"), _aplicada())
    assert entrega_entradas(_solicitud("CONFIRMAR_PARTICIPACION"), _aplicada())
    assert not entrega_entradas(_solicitud("ELEGIR_DIAS"), _aplicada())


def test_sin_el_campo_la_inscripcion_serializa_como_siempre():
    base = {
        "type": "INSCRIBIR",
        "nombre": "Ana",
        "evento_id": uuid4(),
        "dias": [uuid4()],
        "consentimiento": {
            "texto": "Autorizo",
            "version": "v1",
            "occurred_at": ahora(),
            "origen": "WHATSAPP",
            "message_id": nuevo_id(),
        },
    }

    assert "sin_mensajes" not in Inscribir.model_validate(base).model_dump(exclude_none=True)
    assert Inscribir.model_validate(base | {"sin_mensajes": True}).model_dump(exclude_none=True)[
        "sin_mensajes"
    ]


def _registro(evento_id, sin_mensajes=None, estado="REGISTRADO"):
    return RegistroCRM(
        registro_id=uuid4(),
        evento_id=evento_id,
        estado=estado,
        dias=[uuid4()],
        business_version=1,
        as_of=ahora(),
        sin_mensajes=sin_mensajes,
    )


def _herramientas(registros):
    h = HerramientasNegocio(_Almacen(), _CRM(registros))
    return h


def _sujeto():
    from renaser_conversacion.dominio.contratos import SujetoCanal

    return SujetoCanal(
        account_id=nuevo_id(),
        conversation_id=nuevo_id(),
        message_id=nuevo_id(),
        interlocutor="51999999999",
        provider_message_id="wamid.x",
        occurred_at=ahora(),
        evidence_hash="a" * 64,
    )


class _CRMConIdentidad(_CRM):
    async def resolver_identidad(self, peticion):
        return SimpleNamespace(estado="VINCULADA", vinculo_id=nuevo_id())


def test_acepto_se_aplica_al_registro_inscrito_sin_mensajes():
    pub, evento_id, _ = evento(3)
    con, sin = _registro(evento_id), _registro(evento_id, sin_mensajes=True)
    h = HerramientasNegocio(_Almacen(), _CRMConIdentidad([con, sin]))

    _, encontrado = asyncio.run(h._registro_sin_mensajes(_sujeto()))

    assert encontrado.registro_id == sin.registro_id


def test_acepto_de_quien_no_se_inscribio_sin_mensajes_no_hace_nada():
    pub, evento_id, _ = evento(3)
    h = HerramientasNegocio(_Almacen(), _CRMConIdentidad([_registro(evento_id)]))

    with pytest.raises(ErrorDominio) as error:
        asyncio.run(h._registro_sin_mensajes(_sujeto()))

    assert error.value.code == NADA_QUE_ACEPTAR


def test_quien_cancelo_ya_no_tiene_nada_que_aceptar():
    pub, evento_id, _ = evento(3)
    h = HerramientasNegocio(_Almacen(), _CRMConIdentidad([_registro(evento_id, True, "CANCELADO")]))

    with pytest.raises(ErrorDominio):
        asyncio.run(h._registro_sin_mensajes(_sujeto()))


def test_el_consentimiento_de_acepto_es_el_texto_que_se_le_mostro_del_evento():
    pub, evento_id, _ = evento(3)
    registro = _registro(evento_id, True)
    entrada = mensaje("ACEPTO")

    consentimiento = HerramientasNegocio._consentimiento_del_evento(turno(pub, "ACEPTO"), entrada, registro)

    assert consentimiento["texto"] == pub["contenido"]["facts"]["consentimiento"]["texto"]
    assert consentimiento["message_id"] == entrada["id"] and consentimiento["origen"] == "WHATSAPP"


def test_sin_el_evento_publicado_acepto_no_se_inventa_un_texto():
    pub, _, _ = evento(3)

    with pytest.raises(ErrorDominio) as error:
        HerramientasNegocio._consentimiento_del_evento(
            turno(pub), mensaje("ACEPTO"), _registro(uuid4(), True)
        )

    assert error.value.code == NADA_QUE_ACEPTAR


def test_quien_ya_habia_aceptado_conserva_sus_mensajes_aunque_elija_sin_mensajes():
    sin = _solicitud("INSCRIBIR", sin_mensajes=True)
    texto = HerramientasNegocio._texto_resultado(sin, _aplicada(aceptados=True))

    assert "No te enviaremos" not in texto and "víspera" in texto
    # Y por eso el CRM le programa su agenda: el bot no le manda las entradas de golpe.
    assert not entrega_entradas(sin, _aplicada(aceptados=True))
    assert entrega_entradas(sin, _aplicada(aceptados=False))
    assert entrega_entradas(sin, _aplicada(aceptados=None))


def test_sin_mensajes_y_pago_pendiente_dice_la_verdad_de_cuando_llega_la_entrada():
    sin = _solicitud("INSCRIBIR", sin_mensajes=True)
    instruccion = SimpleNamespace(texto="Para pagar S/ 30.00 usa el código RN-7K4Q2M.")

    sin_codigo = HerramientasNegocio._texto_resultado(sin, _aplicada(PAGO_PENDIENTE))
    con_codigo = HerramientasNegocio._texto_resultado(sin, _aplicada(PAGO_PENDIENTE, instruccion=instruccion))

    assert "escríbenos y te mandamos tu entrada" in sin_codigo
    assert "RN-7K4Q2M" in con_codigo and "escríbenos y te mandamos tu entrada" in con_codigo
    assert "te llega tu entrada por aquí" not in con_codigo


def test_con_mensajes_y_pago_pendiente_el_texto_no_cambia():
    con = _solicitud("INSCRIBIR", sin_mensajes=None)
    instruccion = SimpleNamespace(texto="Para pagar S/ 30.00 usa el código RN-7K4Q2M.")

    texto = HerramientasNegocio._texto_resultado(con, _aplicada(PAGO_PENDIENTE, instruccion=instruccion))

    assert "Apenas se confirme tu pago te llega tu entrada por aquí" in texto


def test_el_texto_de_pago_pendiente_se_arma_aunque_no_haya_solicitud():
    texto = HerramientasNegocio._texto_resultado(None, _aplicada(PAGO_PENDIENTE))

    assert "te mandamos tu entrada" not in texto and "Tu inscripción quedó registrada" in texto
