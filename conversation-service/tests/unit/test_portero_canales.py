import json

import pytest

from renaser_conversacion.portero.canales.falsos import (
    FALSOS,
    InstagramFalso,
    MessengerFalso,
    TikTokFalso,
)
from renaser_conversacion.portero.canales.puerto import (
    Boton,
    Canal,
    Contenido,
    ContextoEnvio,
    CuentaRed,
    Destino,
    EfectoCuenta,
    EstadoResultado,
    Resultado,
    TipoEvento,
)

CUENTA = CuentaRed(id="c1", red="instagram", id_externo="17841", usuario="renaser", credencial="secreta")


@pytest.mark.parametrize("red", FALSOS)
def test_cada_falso_cumple_el_puerto(red):
    assert isinstance(FALSOS[red](), Canal)


def test_credencial_no_aparece_en_repr():
    assert "secreta" not in repr(CUENTA)


def test_firma_valida_invalida_y_segundo_secreto():
    f = InstagramFalso(secretos=("a", "b"))
    cuerpo = b'{"x":1}'
    assert f.verificar(f.firmar(cuerpo), cuerpo)
    assert f.verificar(f.firmar(cuerpo, "b"), cuerpo)  # ambos secretos valen
    assert not f.verificar(f.firma_invalida(cuerpo), cuerpo)
    assert not f.verificar({}, cuerpo)
    assert not f.verificar(f.firmar(cuerpo), cuerpo + b" ")


def test_rafaga_ida_y_vuelta_por_carga_firmada():
    f = InstagramFalso()
    eventos = f.rafaga("17841", 50)
    assert len({e.evento_id for e in eventos}) == 50
    cuerpo = f.cuerpo(f.carga(eventos))
    assert f.verificar(f.firmar(cuerpo), cuerpo)
    assert f.normalizar(json.loads(cuerpo)) == eventos


def test_eco_se_descarta_al_normalizar():
    f = InstagramFalso()
    propio, ajeno = (
        f.evento("17841", TipoEvento.MENSAJE, id_proveedor="m1"),
        f.evento("17841", TipoEvento.MENSAJE, id_proveedor="m2"),
    )
    salida = f.normalizar(f.carga([propio, ajeno], eco=["m1"]))
    assert [e.id_proveedor for e in salida] == ["m2"]


def test_carga_de_otra_red_no_se_normaliza():
    assert MessengerFalso().normalizar(InstagramFalso().carga(InstagramFalso().rafaga("1", 2))) == []


def test_envio_exitoso_y_registro():
    f = InstagramFalso()
    contenido = Contenido("Hola", (Boton("Ver", url="https://wa.me/1"),))
    r = f.enviar(CUENTA, Destino(comentario_id="c9"), contenido, ContextoEnvio("e1", "PRIVADA_7D"))
    assert r.estado == EstadoResultado.ENTREGADO and r.id_externo
    assert f.enviados[0].destino.comentario_id == "c9"


@pytest.mark.parametrize(
    ("codigo", "estado", "efecto"),
    [
        (190, EstadoResultado.RECHAZADO_DEFINITIVO, EfectoCuenta.REQUIERE_RECONEXION),
        (4, EstadoResultado.REINTENTABLE, EfectoCuenta.FRENO),
        (1, EstadoResultado.INCIERTO, EfectoCuenta.NINGUNO),
        (None, EstadoResultado.INCIERTO, EfectoCuenta.NINGUNO),
    ],
)
def test_fallos_programados_por_codigo(codigo, estado, efecto):
    f = MessengerFalso()
    f.programar_fallo(codigo)
    r = f.enviar(CUENTA, Destino(persona_id="u1"), Contenido("x"), ContextoEnvio("e"))
    assert (r.estado, r.efecto) == (estado, efecto)
    # el fallo se consume: el siguiente envío sale bien
    assert f.responder_comentario(CUENTA, "c", "hola").estado == EstadoResultado.ENTREGADO


def test_fallo_por_veces_y_resultado_directo():
    f = InstagramFalso()
    f.programar_fallo(368, veces=2)
    f.programar_resultado(Resultado.incierto("x"))
    estados = [f.enviar(CUENTA, Destino(), Contenido("x"), ContextoEnvio("e")).estado for _ in range(4)]
    assert estados == [
        EstadoResultado.REINTENTABLE,
        EstadoResultado.REINTENTABLE,
        EstadoResultado.INCIERTO,
        EstadoResultado.ENTREGADO,
    ]


def test_capacidades_por_red():
    assert InstagramFalso().capacidades(CUENTA).respuesta_privada
    assert InstagramFalso().capacidades(CUENTA).titulo_boton_max == 20
    t = TikTokFalso().capacidades(CUENTA)
    assert not any([t.comentarios_webhook, t.respuesta_publica, t.respuesta_privada, t.dm_entrante])


def test_renovar_solo_instagram_y_salud():
    ig = InstagramFalso()
    cred = ig.renovar(CUENTA)
    assert cred and cred.vence_en and "token-renovado" not in repr(cred)
    assert ig.salud(CUENTA).token_vence_en == cred.vence_en
    assert MessengerFalso().renovar(CUENTA) is None


def test_tiktok_negocio_esqueleto_no_hace_nada():
    from renaser_conversacion.portero.canales.tiktok import TiktokNegocio

    t = TiktokNegocio()
    assert isinstance(t, Canal)
    assert not t.verificar({}, b"") and t.normalizar({"object": "tiktok"}) == []
    r = t.enviar(CUENTA, Destino(persona_id="1"), Contenido("x"), ContextoEnvio("e"))
    assert r.estado == EstadoResultado.RECHAZADO_DEFINITIVO
    assert t.responder_comentario(CUENTA, "c", "x").estado == EstadoResultado.RECHAZADO_DEFINITIVO
    assert t.capacidades(CUENTA) == TikTokFalso().capacidades(CUENTA) and not t.salud(CUENTA).ok
