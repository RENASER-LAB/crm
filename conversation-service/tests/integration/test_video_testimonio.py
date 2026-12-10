"""G8 (spec 044, B-13, A-04): el video se recibe por `media_id`, se sube al CRM y no queda copia local."""

# ruff: noqa: F811  (las fixtures de otros módulos de prueba se importan y se reciben por nombre)

from test_api_envios import api, token  # noqa: F401
from test_audio import nota, privado  # noqa: F401
from test_testimonio_turnos import (
    con_pedido_de_resumen,
    enviados,
    pedido,
    preparar,
    responder,
    turno,
)

from renaser_conversacion.dominio import testimonio as t
from renaser_conversacion.infraestructura.medios import ADJUNTO_DERIVADO, MedioDescargado

CRM_ID = "0192f000-0000-7000-8000-000000000001"
MAXIMO = 16 * 1024 * 1024


async def con_video_pedido(almacen, cuenta, turnos, api, token):
    """La persona contó su resumen y dio el permiso: el bot le pidió el video."""
    await con_pedido_de_resumen(almacen, cuenta, turnos, api, token)
    responder(almacen, "La clase me ayudó a ordenar mis ventas y por primera vez entiendo cuánto gano.")
    await turno(turnos)
    responder(almacen, "sí, con mi nombre", "m2")
    await turno(turnos)
    with almacen.conexion() as conn:
        conn.execute("UPDATE testimonio_pedido SET crm_id=%s", (CRM_ID,))
    assert pedido(almacen)["estado"] == t.VIDEO_PEDIDO


def enviar_video(almacen, canal, datos, mime="video/mp4", id_="v1", media="2001"):
    canal.medios[media] = MedioDescargado(datos, mime)
    almacen.ingresar([nota(id_, media, mime, tipo="video")])


async def test_con_pedido_de_video_se_sube_al_crm_y_no_queda_copia_local(
    almacen, cuenta, api, token, privado, tmp_path
):
    turnos, _, crm, canal = preparar(almacen, cuenta)
    await con_video_pedido(almacen, cuenta, turnos, api, token)
    enviar_video(almacen, canal, b"\x00" * MAXIMO)  # justo 16 MB
    await turno(turnos)
    assert [(v[0], v[1], v[2]) for v in crm.videos] == [(CRM_ID, MAXIMO, "video/mp4")]
    assert pedido(almacen)["estado"] == t.VIDEO_RECIBIDO
    assert enviados(almacen)[-1]["body"] in set(t.TEXTOS["VIDEO_RECIBIDO"])
    assert canal.llamadas[-1][1] == "2001"  # se descargó por media_id, nunca por una URL
    assert [p for p in tmp_path.rglob("*") if p.is_file()] == []  # nada en el disco del bot


async def test_un_video_de_16_mb_mas_1_se_rechaza_con_un_mensaje_claro(almacen, cuenta, api, token):
    turnos, _, crm, canal = preparar(almacen, cuenta)
    await con_video_pedido(almacen, cuenta, turnos, api, token)
    enviar_video(almacen, canal, b"\x00" * (MAXIMO + 1))
    await turno(turnos)
    assert crm.videos == [] and pedido(almacen)["estado"] == t.VIDEO_PEDIDO
    assert enviados(almacen)[-1]["body"] in set(t.TEXTOS["VIDEO_GRANDE"])
    assert "16 MB" in enviados(almacen)[-1]["body"]


async def test_un_formato_que_no_es_mp4_ni_3gpp_se_pide_en_mp4(almacen, cuenta, api, token):
    turnos, _, crm, canal = preparar(almacen, cuenta)
    await con_video_pedido(almacen, cuenta, turnos, api, token)
    enviar_video(almacen, canal, b"\x00" * 100, mime="video/webm")
    await turno(turnos)
    assert crm.videos == [] and enviados(almacen)[-1]["body"] in set(t.TEXTOS["VIDEO_FORMATO"])


async def test_el_video_3gpp_tambien_se_acepta(almacen, cuenta, api, token):
    turnos, _, crm, canal = preparar(almacen, cuenta)
    await con_video_pedido(almacen, cuenta, turnos, api, token)
    enviar_video(almacen, canal, b"\x00" * 1000, mime="video/3gpp")
    await turno(turnos)
    assert [v[2] for v in crm.videos] == ["video/3gpp"]


async def test_si_el_crm_no_recibe_el_video_se_pide_de_nuevo_y_el_pedido_sigue_abierto(
    almacen, cuenta, api, token
):
    turnos, _, crm, canal = preparar(almacen, cuenta)
    await con_video_pedido(almacen, cuenta, turnos, api, token)

    async def cae(*_a, **_k):
        from renaser_conversacion.dominio.modelos import ErrorDominio

        raise ErrorDominio("crm_temporal", "caído", 503, True)

    crm.subir_video = cae
    enviar_video(almacen, canal, b"\x00" * 1000)
    await turno(turnos)
    assert pedido(almacen)["estado"] == t.VIDEO_PEDIDO
    assert enviados(almacen)[-1]["body"] in set(t.TEXTOS["VIDEO_NO_SALIO"])


async def test_sin_pedido_de_video_el_video_se_reconoce_y_se_deriva_como_hoy(almacen, cuenta):
    turnos, _, crm, canal = preparar(almacen, cuenta)
    enviar_video(almacen, canal, b"\x00" * 1000)
    await turno(turnos)
    assert crm.videos == [] and pedido(almacen) is None
    assert enviados(almacen)[-1]["body"] == ADJUNTO_DERIVADO
