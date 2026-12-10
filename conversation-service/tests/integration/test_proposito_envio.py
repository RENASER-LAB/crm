"""D-05 (spec 044, B-04): un envío puede decir para qué fue; así el bot sabe a qué responde la persona."""

# ruff: noqa: F811  (las fixtures de otros módulos de prueba se importan y se reciben por nombre)

import pytest
from conftest import entrada
from test_api_envios import api, enviar, envios, solicitud, token  # noqa: F401

from renaser_conversacion.dominio.proposito import PROPOSITOS, pedido_abierto

TELEFONO = "51999999001"


def _conversacion(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT id FROM conversacion").fetchone()["id"]


def test_los_propositos_son_una_lista_cerrada():
    assert PROPOSITOS == ("LECCION", "PEDIDO_RESUMEN", "PEDIDO_PERMISO", "PEDIDO_VIDEO", "PUBLICACION_GRUPO")


def test_un_envio_con_proposito_lo_guarda(almacen, cuenta, api, token):
    almacen.ingresar([entrada("m1")])
    cuerpo = solicitud(cuenta) | {"purpose": "PEDIDO_RESUMEN", "purpose_ref": "evento:2026-11-27"}
    assert enviar(api, token, cuerpo).status_code == 202
    [envio] = envios(almacen)
    assert (envio["proposito"], envio["proposito_ref"]) == ("PEDIDO_RESUMEN", "evento:2026-11-27")


def test_sin_proposito_queda_nulo_y_todo_igual(almacen, cuenta, api, token):
    almacen.ingresar([entrada("m1")])
    assert enviar(api, token, solicitud(cuenta)).status_code == 202
    [envio] = envios(almacen)
    assert envio["proposito"] is None and envio["proposito_ref"] is None


@pytest.mark.parametrize("cambio", [{"purpose": "OTRA_COSA"}, {"purpose_ref": "x" * 65}])
def test_un_proposito_fuera_de_la_lista_o_una_referencia_larga_se_rechaza(
    almacen,
    cuenta,
    api,
    token,
    cambio,
):
    almacen.ingresar([entrada("m1")])
    assert enviar(api, token, solicitud(cuenta) | {"purpose": "LECCION"} | cambio).status_code == 422


def test_pedido_abierto_es_el_ultimo_envio_con_proposito_sin_respuesta_posterior(
    almacen,
    cuenta,
    api,
    token,
):
    almacen.ingresar([entrada("m1")])
    cid = _conversacion(almacen)
    with almacen.conexion() as conn:
        assert pedido_abierto(conn, cid) is None  # nada enviado con propósito
    assert (
        enviar(api, token, solicitud(cuenta) | {"purpose": "LECCION", "purpose_ref": "leccion:1"}).status_code
        == 202
    )
    with almacen.conexion() as conn:
        abierto = pedido_abierto(conn, cid)
    assert (abierto["proposito"], abierto["proposito_ref"]) == ("LECCION", "leccion:1")


def test_si_la_persona_ya_contesto_no_hay_pedido_abierto(almacen, cuenta, api, token):
    almacen.ingresar([entrada("m1")])
    cid = _conversacion(almacen)
    assert enviar(api, token, solicitud(cuenta) | {"purpose": "PEDIDO_RESUMEN"}).status_code == 202
    almacen.ingresar([entrada("m2", texto="me ayudó a ordenar mis ventas")])
    with almacen.conexion() as conn:
        assert pedido_abierto(conn, cid) is None


def test_un_envio_sin_proposito_no_tapa_al_pedido_abierto(almacen, cuenta, api, token):
    almacen.ingresar([entrada("m1")])
    cid = _conversacion(almacen)
    assert enviar(api, token, solicitud(cuenta) | {"purpose": "PEDIDO_RESUMEN"}).status_code == 202
    assert enviar(api, token, solicitud(cuenta)).status_code == 202
    with almacen.conexion() as conn:
        assert pedido_abierto(conn, cid)["proposito"] == "PEDIDO_RESUMEN"


def test_con_antes_de_la_respuesta_del_turno_no_cuenta_como_ya_contestada(almacen, cuenta, api, token):
    almacen.ingresar([entrada("m1")])
    cid = _conversacion(almacen)
    assert enviar(api, token, solicitud(cuenta) | {"purpose": "PEDIDO_RESUMEN"}).status_code == 202
    almacen.ingresar([entrada("m2", texto="me ayudó a ordenar mis ventas")])
    with almacen.conexion() as conn:
        respuesta = conn.execute(
            "SELECT secuencia FROM mensaje WHERE conversacion_id=%s AND direccion='ENTRANTE' "
            "ORDER BY secuencia DESC",
            (cid,),
        ).fetchone()["secuencia"]
        assert pedido_abierto(conn, cid) is None
        assert pedido_abierto(conn, cid, antes_de=respuesta)["proposito"] == "PEDIDO_RESUMEN"


GESTOS = [
    ("reaction", {"reaction": {"message_id": "wamid.x", "emoji": "👍"}}),
    ("sticker", {"sticker": {"id": "medio-1", "mime_type": "image/webp"}}),
]


@pytest.mark.parametrize("tipo,contenido", GESTOS)
def test_una_reaccion_o_un_sticker_no_contestan_el_pedido(almacen, cuenta, api, token, tipo, contenido):
    almacen.ingresar([entrada("m1")])
    cid = _conversacion(almacen)
    assert enviar(api, token, solicitud(cuenta) | {"purpose": "PEDIDO_RESUMEN"}).status_code == 202
    almacen.ingresar([entrada("g1", texto="").model_copy(update={"tipo": tipo, "contenido": contenido})])
    with almacen.conexion() as conn:
        assert pedido_abierto(conn, cid)["proposito"] == "PEDIDO_RESUMEN"
