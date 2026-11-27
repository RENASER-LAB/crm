"""Spec 013: el grupo de WhatsApp que el bot le da a cada persona, por la cadena de turnos real y el
canal falso.

La IA no interviene: ningún turno de estas pruebas pasa por el modelo, y el enlace sale siempre del
catálogo publicado
por el CRM (o del general configurado).
"""

import pytest
from grupos_util import (
    AQP,
    CUSCO,
    FUERA,
    G_AQP,
    G_CUSCO,
    GENERAL,
    Charla,
    catalogo,
    enlaces_en,
    opciones_de,
    texto_de,
)
from recorridos_util import CODIGO_A, CODIGO_B

from renaser_conversacion.dominio import grupos

pytestmark = pytest.mark.asyncio


@pytest.fixture
def charla(almacen, cuenta):
    c = Charla(almacen, cuenta)
    c.publicar_catalogo()
    return c


# ---- captación desde redes ---------------------------------------------------------------------------------
async def test_instagram_y_cusco_dan_el_grupo_de_cusco(charla):
    await charla.decir("Hola, soy Natalia y vengo de Instagram")
    await charla.decir("Natalia Pérez")
    enviado = await charla.decir("Soy de Cusco")
    assert enlaces_en(enviado) == [CUSCO]
    assert charla.ciudades() == ["Cusco"]
    assert charla.envios() == [(CUSCO, "CIUDAD")]


async def test_ciudad_sin_grupo_como_tacna_da_el_general(charla):
    await charla.decir("Hola, soy Luis y vengo de TikTok")
    await charla.decir("Luis Rojas")
    enviado = await charla.decir("Tacna")
    assert enlaces_en(enviado) == [GENERAL]
    assert charla.ciudades() == ["Tacna"]
    assert charla.envios() == [(GENERAL, "GENERAL")]


async def test_soy_de_chile_da_el_grupo_fuera_del_peru(charla):
    await charla.decir("Hola, vengo de Facebook")
    await charla.decir("Carla Soto")
    enviado = await charla.decir("soy de Chile")
    assert enlaces_en(enviado) == [FUERA]
    assert charla.envios() == [(FUERA, "FUERA_DEL_PERU")]


async def test_si_ya_se_su_ciudad_en_la_captacion_no_vuelve_a_preguntarla(charla):
    await charla.decir("Hola, soy Ana y vengo de Instagram")
    await charla.decir("Ana Ruiz")
    await charla.decir("Arequipa")
    # Otra conversación del mismo número: la ciudad ya se conoce.
    enviado = await charla.decir("Hola, vengo de Instagram otra vez")
    assert "Ya te pasé el enlace del grupo de Arequipa" in texto_de(enviado)
    assert enlaces_en(enviado) == []


async def test_sin_catalogo_se_usa_el_unico_enlace_general(almacen, cuenta):
    c = Charla(almacen, cuenta)  # el CRM aún no publica grupos
    await c.decir("Hola, soy Rosa y vengo de Instagram")
    await c.decir("Rosa Díaz")
    enviado = await c.decir("Lima")
    assert enlaces_en(enviado) == [GENERAL]


# ---- campaña con grupo ---------------------------------------------------------------------------
async def test_campana_con_grupo_arequipa_pregunta_la_ciudad_y_manda_arequipa(charla):
    charla.campana(CODIGO_A, "Arequipa", G_AQP)
    pregunta = await charla.decir(f"Hola, quiero información (c:{CODIGO_A})")
    assert texto_de(pregunta).endswith(grupos.PIDE_CIUDAD_VARIANTES)
    ids = [t for _, t in opciones_de(pregunta)]
    assert ids == ["Arequipa", "Cusco", "Otra ciudad", "Fuera del Perú"]
    assert enlaces_en(pregunta) == []
    enviado = await charla.decir(boton=f"grupo:ciudad:{G_AQP}", titulo="Arequipa")
    assert enlaces_en(enviado) == [AQP]
    assert charla.ciudades() == ["Arequipa"]
    assert charla.modelos()[-1] == grupos.MODELO


async def test_ciudad_conocida_no_pregunta_y_manda_directo(charla):
    charla.campana(CODIGO_A, "Arequipa", G_AQP)
    await charla.decir(f"Hola, quiero información (c:{CODIGO_A})")
    await charla.decir(boton=f"grupo:ciudad:{G_AQP}", titulo="Arequipa")
    # Después la persona lo pide de nuevo con otras palabras: no se le vuelve a preguntar la ciudad.
    enviado = await charla.decir("quiero unirme al grupo")
    assert not texto_de(enviado).endswith(grupos.PREGUNTAS)
    assert "Ya te pasé el enlace del grupo de Arequipa" in texto_de(enviado)


async def test_ciudad_desconocida_pregunta_y_despues_manda(charla):
    enviado = await charla.decir("quiero unirme al grupo")
    assert texto_de(enviado).endswith(grupos.PIDE_CIUDAD_VARIANTES)
    enviado = await charla.decir("Cusco")
    assert enlaces_en(enviado) == [CUSCO]
    assert charla.ciudades() == ["Cusco"]


async def test_otra_ciudad_pide_el_nombre_y_lo_guarda(charla):
    await charla.decir("quiero unirme al grupo")
    escribe = await charla.decir(boton="grupo:ciudad:otra", titulo="Otra ciudad")
    assert texto_de(escribe) == grupos.PIDE_CIUDAD_ESCRIBE
    enviado = await charla.decir("Tacna")
    assert enlaces_en(enviado) == [GENERAL]
    assert charla.ciudades() == ["Tacna"]


async def test_fuera_del_peru_por_boton(charla):
    await charla.decir("quiero unirme al grupo")
    enviado = await charla.decir(boton="grupo:ciudad:fuera", titulo="Fuera del Perú")
    assert enlaces_en(enviado) == [FUERA]
    assert charla.ciudades() == ["Fuera del Perú"]


async def test_tacna_con_campana_de_arequipa_recibe_el_grupo_de_la_campana(charla):
    charla.campana(CODIGO_A, "Arequipa", G_AQP)
    await charla.decir(f"Hola, quiero información (c:{CODIGO_A})")
    enviado = await charla.decir("soy de Tacna")
    assert enlaces_en(enviado) == [AQP]  # su ciudad no tiene grupo: el de la campaña, no el general
    assert charla.envios() == [(AQP, "CAMPANA")]


async def test_grupo_del_evento_es_el_respaldo_de_la_campana(charla):
    charla.campana(CODIGO_A, "Cusco", G_CUSCO, origen="EVENTO")
    await charla.decir(f"Hola, info (c:{CODIGO_A})")
    enviado = await charla.decir("Piura")
    assert enlaces_en(enviado) == [CUSCO]
    assert charla.envios() == [(CUSCO, "EVENTO")]


# ---- se muda o asiste en otra ciudad -------------------------------------------------------------
async def test_persona_de_cusco_que_entra_por_campana_de_arequipa_elige_cuando_el_bot_pregunta(charla):
    charla.campana(CODIGO_A, "Arequipa", G_AQP)
    await charla.decir(f"Hola, quiero información (c:{CODIGO_A})")
    pregunta = await charla.decir("Cusco")
    assert texto_de(pregunta).endswith(grupos.MARCA_PIDE_GRUPO)
    assert [t for _, t in opciones_de(pregunta)] == ["Arequipa (el evento)", "Cusco (tu ciudad)"]
    assert enlaces_en(pregunta) == []
    campana = charla.mundo.campanas[CODIGO_A]
    enviado = await charla.decir(boton=f"grupo:elegir:{campana}:{G_CUSCO}", titulo="Cusco (tu ciudad)")
    assert enlaces_en(enviado) == [CUSCO]


async def test_arequipa_en_campana_de_cusco_ve_los_dos_botones_y_se_respeta_la_eleccion_por_campana(charla):
    cusco = charla.campana(CODIGO_A, "Cusco", G_CUSCO)
    arequipa = charla.campana(CODIGO_B, "Arequipa", G_AQP)
    # Su ciudad queda en Arequipa (ficha).
    await charla.decir("quiero unirme al grupo")
    await charla.decir(boton=f"grupo:ciudad:{G_AQP}", titulo="Arequipa")
    # Entra por la campaña de Cusco: no supone, pregunta.
    pregunta = await charla.decir(f"Hola, quiero información (c:{CODIGO_A})")
    assert texto_de(pregunta).endswith(grupos.MARCA_PIDE_GRUPO)
    assert [t for _, t in opciones_de(pregunta)] == ["Cusco (el evento)", "Arequipa (tu ciudad)"]
    # Elige Cusco para esa campaña.
    enviado = await charla.decir(boton=f"grupo:elegir:{cusco}:{G_CUSCO}", titulo="Cusco (el evento)")
    assert enlaces_en(enviado) == [CUSCO]
    # Su ciudad guardada sigue siendo Arequipa.
    assert charla.ciudades() == ["Arequipa"]
    # En otra campaña, la de Arequipa, recibe el de Arequipa sin que se le pregunte (ya lo tenía: se lo dice).
    enviado = await charla.decir(f"Hola, quiero información (c:{CODIGO_B})")
    assert grupos.MARCA_PIDE_GRUPO not in texto_de(enviado)
    assert enlaces_en(enviado) == []
    # Y si vuelve a pedir el de la campaña de Cusco, se respeta lo que eligió (sin preguntar de nuevo).
    enviado = await charla.decir(f"Hola, quiero unirme al grupo (c:{CODIGO_A})")
    assert grupos.MARCA_PIDE_GRUPO not in texto_de(enviado)
    assert arequipa and cusco


async def test_mudanza_de_arequipa_a_cusco_actualiza_la_ciudad_y_manda_solo_el_de_cusco(charla):
    await charla.decir("quiero unirme al grupo")
    enviado = await charla.decir(boton=f"grupo:ciudad:{G_AQP}", titulo="Arequipa")
    assert enlaces_en(enviado) == [AQP]
    enviado = await charla.decir("Me mudé a Cusco")
    assert enlaces_en(enviado) == [CUSCO]  # uno solo, el de la nueva ciudad
    assert AQP not in texto_de(enviado)
    assert "Actualicé tu ciudad a Cusco" in texto_de(enviado)
    # La anterior queda en el historial, con su fecha.
    assert charla.ciudades() == ["Arequipa", "Cusco"]
    with charla.almacen.conexion() as conn:
        fechas = conn.execute(
            "SELECT created_at FROM observacion WHERE campo='ciudad' ORDER BY created_at"
        ).fetchall()
    assert len(fechas) == 2
    # Desde ahí, pedir el grupo es el de Cusco.
    enviado = await charla.decir("quiero unirme al grupo")
    assert "grupo de Cusco" in texto_de(enviado)


async def test_misma_ciudad_con_otra_tilde_no_es_mudanza(charla):
    await charla.decir("quiero unirme al grupo")
    await charla.decir("Arequipa")
    enviado = await charla.decir("Ahora vivo en AREQUIPA")
    assert charla.ciudades() == ["Arequipa"]
    assert "Actualicé" not in texto_de(enviado)


async def test_el_mismo_enlace_no_se_reenvia_sin_que_lo_pida(charla):
    await charla.decir("quiero unirme al grupo")
    primero = await charla.decir("Cusco")
    assert enlaces_en(primero) == [CUSCO]
    segundo = await charla.decir("quiero unirme al grupo")
    assert enlaces_en(segundo) == []
    assert "reenvíame el enlace" in texto_de(segundo)
    tercero = await charla.decir("reenvíame el enlace")
    assert enlaces_en(tercero) == [CUSCO]
    cuarto = await charla.decir("no me llegó el link del grupo, mándalo de nuevo")
    assert enlaces_en(cuarto) == [CUSCO]


async def test_reenviame_el_enlace_sin_haber_recibido_ninguno_no_es_de_los_grupos(charla):
    enviado = await charla.decir("envíame el link de pago")
    assert enlaces_en(enviado) == []
    assert not texto_de(enviado).endswith(grupos.PREGUNTAS)


async def test_ningun_enlace_fuera_del_catalogo_y_el_general(charla):
    charla.campana(CODIGO_A, "Arequipa", G_AQP)
    permitidos = {AQP, CUSCO, FUERA, GENERAL}
    for texto in (
        f"Hola (c:{CODIGO_A})",
        "Tacna",
        "quiero unirme al grupo",
        "me mudé a Cusco",
        "soy de Chile",
    ):
        enviado = await charla.decir(texto)
        assert set(enlaces_en(enviado)) <= permitidos


async def test_sin_ningun_enlace_el_equipo_lo_comparte(almacen, cuenta):
    c = Charla(almacen, cuenta)
    almacen.settings.grupo_whatsapp_url = ""
    enviado = await c.decir("quiero unirme al grupo")
    assert enlaces_en(enviado) == []
    assert grupos.SIN_GRUPO in texto_de(enviado)


async def test_grupo_apagado_en_el_catalogo_ya_no_se_usa(almacen, cuenta):
    c = Charla(almacen, cuenta)
    c.publicar_catalogo(catalogo(cusco=False))  # el CRM lo apagó: ya no viaja
    await c.decir("quiero unirme al grupo")
    enviado = await c.decir("Cusco")
    assert enlaces_en(enviado) == [GENERAL]
