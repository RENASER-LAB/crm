import pytest

from renaser_conversacion.portero.canales.errores import (
    MOTIVO_TOPE,
    TABLA_ERRORES,
    clasificar,
    clasificar_respuesta,
)
from renaser_conversacion.portero.canales.puerto import EfectoCuenta, EstadoResultado


@pytest.mark.parametrize("regla", TABLA_ERRORES, ids=lambda r: f"{r.codigo}/{r.subcodigo}")
def test_un_caso_por_cada_fila_de_la_tabla(regla):
    r = clasificar(regla.codigo, regla.subcodigo)
    assert r.estado == regla.estado
    assert r.efecto == regla.efecto
    assert r.motivo


@pytest.mark.parametrize("codigo", [190, 102])
def test_token_pide_reconexion(codigo):
    r = clasificar(codigo)
    assert r.estado == EstadoResultado.RECHAZADO_DEFINITIVO
    assert r.efecto == EfectoCuenta.REQUIERE_RECONEXION


@pytest.mark.parametrize("codigo", [10, 200, 100, 551])
def test_permisos_y_destinatario_son_definitivos_sin_efecto_en_cuenta(codigo):
    r = clasificar(codigo)
    assert r.estado == EstadoResultado.RECHAZADO_DEFINITIVO
    assert r.efecto == EfectoCuenta.NINGUNO


def test_subcodigos_de_ventana_y_comentario_inexistente():
    assert "ventana" in clasificar(100, 2534014).motivo
    assert "comentario" in clasificar(100, 33).motivo


@pytest.mark.parametrize("codigo", [4, 17, 32, 613, 368])
def test_limites_son_reintentables_con_espera_creciente_y_freno(codigo):
    esperas = [clasificar(codigo, intento=i) for i in (1, 2, 3)]
    assert all(r.estado == EstadoResultado.REINTENTABLE for r in esperas)
    assert all(r.efecto == EfectoCuenta.FRENO for r in esperas)
    assert [r.despues.total_seconds() / 60 for r in esperas] == [30, 60, 120]


def test_al_cuarto_intento_se_salta_por_cupo():
    r = clasificar(4, intento=4)
    assert r.estado == EstadoResultado.RECHAZADO_DEFINITIVO
    assert r.motivo == MOTIVO_TOPE


@pytest.mark.parametrize("codigo", [1, 2, 500, 503, None, 99999])
def test_lo_dudoso_es_incierto_y_no_se_reintenta(codigo):
    r = clasificar(codigo)
    assert r.estado == EstadoResultado.INCIERTO
    assert r.despues is None


def test_boton_rechazado_pide_reintento_como_texto_solo_con_boton():
    assert clasificar(100, con_boton=True).como_texto is True
    assert clasificar(100, con_boton=False).como_texto is False
    assert clasificar(100, 33, con_boton=True).como_texto is False


def test_respuesta_exitosa_y_rara():
    assert clasificar_respuesta(200, {"message_id": "m1", "recipient_id": "9"}).id_externo == "m1"
    assert clasificar_respuesta(200, {"id": "c1"}).estado == EstadoResultado.ENTREGADO
    assert clasificar_respuesta(200, {}).estado == EstadoResultado.INCIERTO
    assert clasificar_respuesta(502, None).estado == EstadoResultado.INCIERTO
    assert clasificar_respuesta(None, None).estado == EstadoResultado.INCIERTO


def test_respuesta_con_error_de_meta():
    r = clasificar_respuesta(400, {"error": {"code": 190, "message": "x", "type": "OAuthException"}})
    assert r.efecto == EfectoCuenta.REQUIERE_RECONEXION
    r = clasificar_respuesta(400, {"error": {"code": 100, "error_subcode": 33}})
    assert "comentario" in r.motivo
    assert clasificar_respuesta(500, {"error": {"message": "sin codigo"}}).estado == EstadoResultado.INCIERTO
