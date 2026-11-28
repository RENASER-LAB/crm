"""G6 y G7 (spec 044, D-06): la máquina del testimonio; la IA no decide el permiso."""

import pytest

from renaser_conversacion.dominio import testimonio as t
from renaser_conversacion.dominio.permiso_testimonio import ID_ANONIMO, ID_CON_NOMBRE, ID_SIN_PERMISO
from renaser_conversacion.dominio.variantes import variantes_validas


def paso(estado, entrada, *, pedir=True, tiene_resumen=True):
    return t.siguiente(estado, entrada, pedir=pedir, tiene_resumen=tiene_resumen)


def test_el_resumen_por_texto_o_audio_se_guarda_y_pasa_a_recibido():
    for entrada in (t.Entrada.de_texto("me ayudó a ordenar mis ventas"), t.Entrada.de_audio("me ayudó")):
        orden = paso(t.RESUMEN_PEDIDO, entrada, tiene_resumen=False)
        assert orden.estado == t.RESUMEN_RECIBIDO and t.GUARDAR_RESUMEN in orden.acciones


def test_un_resumen_vacio_no_avanza():
    assert paso(t.RESUMEN_PEDIDO, t.Entrada.de_texto("  "), tiene_resumen=False).estado == t.RESUMEN_PEDIDO


def test_cuando_el_agente_propone_se_pide_el_permiso():
    orden = paso(t.RESUMEN_RECIBIDO, t.Entrada.del_agente())
    assert (orden.estado, orden.acciones) == (t.PERMISO_PEDIDO, (t.PEDIR_PERMISO,))


def test_sin_pedir_de_la_marca_no_se_pide_permiso():
    orden = paso(t.RESUMEN_RECIBIDO, t.Entrada.del_agente(), pedir=False)
    assert orden.estado == t.RESUMEN_RECIBIDO and orden.acciones == ()


def test_sin_resumen_no_se_pide_permiso():
    orden = paso(t.RESUMEN_RECIBIDO, t.Entrada.del_agente(), tiene_resumen=False)
    assert orden.estado == t.RESUMEN_RECIBIDO and orden.acciones == ()


@pytest.mark.parametrize(
    ("entrada", "permiso"),
    [
        (t.Entrada.de_texto("sí, con mi nombre"), "CON_NOMBRE"),
        (t.Entrada.de_boton(ID_CON_NOMBRE), "CON_NOMBRE"),
        (t.Entrada.de_texto("anónimo"), "ANONIMO"),
        (t.Entrada.de_boton(ID_ANONIMO), "ANONIMO"),
    ],
)
def test_con_permiso_se_otorga_y_se_piden_las_tres_preguntas_del_video(entrada, permiso):
    orden = paso(t.PERMISO_PEDIDO, entrada)
    assert orden.estado == t.VIDEO_PEDIDO and orden.permiso == permiso
    assert orden.acciones == (t.OTORGAR_PERMISO, t.PEDIR_VIDEO)
    assert len(t.PREGUNTAS_VIDEO) == 3


@pytest.mark.parametrize("entrada", [t.Entrada.de_texto("no, gracias"), t.Entrada.de_boton(ID_SIN_PERMISO)])
def test_sin_permiso_se_agradece_y_nada_mas(entrada):
    orden = paso(t.PERMISO_PEDIDO, entrada)
    assert orden.estado == t.SIN_PERMISO and orden.permiso == "SIN_PERMISO"
    assert orden.acciones == (t.REGISTRAR_NEGATIVA, t.AGRADECER)


@pytest.mark.parametrize("texto", ["sí", "ok", "no sé, déjame pensarlo"])
def test_un_si_a_secas_repregunta_con_botones_y_no_otorga(texto):
    orden = paso(t.PERMISO_PEDIDO, t.Entrada.de_texto(texto))
    assert orden.estado == t.PERMISO_PEDIDO and orden.acciones == (t.REPREGUNTAR,) and orden.permiso is None


@pytest.mark.parametrize(
    "estado",
    [t.RESUMEN_PEDIDO, t.RESUMEN_RECIBIDO, t.PERMISO_PEDIDO, t.VIDEO_PEDIDO, t.VIDEO_RECIBIDO, t.SIN_PERMISO],
)
def test_revocar_funciona_desde_cualquier_estado(estado):
    for entrada in (t.Entrada.de_texto("quiero que borren mi testimonio"), t.Entrada.de_boton(t.ID_REVOCAR)):
        orden = paso(estado, entrada)
        assert orden.estado == t.REVOCADO and orden.acciones == (t.REVOCAR, t.AGRADECER)


def test_un_testimonio_revocado_no_vuelve_a_ningun_estado():
    for entrada in (
        t.Entrada.de_texto("sí, con mi nombre"),
        t.Entrada.del_agente(),
        t.Entrada.de_video(),
    ):
        assert paso(t.REVOCADO, entrada).estado == t.REVOCADO


def test_el_agente_no_puede_otorgar_el_permiso():
    # Su propuesta solo sirve para pedirlo, y solo desde RESUMEN_RECIBIDO: en otro estado no hace nada.
    for estado in (t.PERMISO_PEDIDO, t.VIDEO_PEDIDO, t.SIN_PERMISO, t.RESUMEN_PEDIDO):
        orden = paso(estado, t.Entrada.del_agente())
        assert orden.estado == estado and orden.permiso is None and t.OTORGAR_PERMISO not in orden.acciones


def test_el_video_con_permiso_se_recibe_y_sin_pedido_de_video_no():
    assert paso(t.VIDEO_PEDIDO, t.Entrada.de_video()).acciones == (t.SUBIR_VIDEO,)
    assert paso(t.VIDEO_PEDIDO, t.Entrada.de_video()).estado == t.VIDEO_RECIBIDO
    assert paso(t.PERMISO_PEDIDO, t.Entrada.de_video()).acciones == ()  # aún sin permiso: el video no se toma


def test_un_mensaje_comun_en_video_pedido_no_cambia_nada():
    orden = paso(t.VIDEO_PEDIDO, t.Entrada.de_texto("ahorita lo grabo"))
    assert orden.estado == t.VIDEO_PEDIDO and orden.acciones == ()


def test_los_textos_tienen_2_a_3_redacciones_con_los_mismos_hechos():
    for textos in t.TEXTOS.values():
        assert 2 <= len(textos) <= 3 and variantes_validas(list(textos))


def test_la_pregunta_de_permiso_son_tres_botones_de_hasta_20_letras():
    contenido = t.contenido_de_permiso("51999999001")
    assert [b.id for b in contenido.buttons] == [ID_CON_NOMBRE, ID_ANONIMO, ID_SIN_PERMISO]
    assert all(len(b.title) <= 20 for b in contenido.buttons)
