"""Catálogo, redirección, bienvenida y propósito por número (spec 025: T013 a T017).

Dos números en el mismo ámbito: Renaser (principal, 111) y Kelin Merma (222)."""

from uuid import uuid4

import pytest
from psycopg.types.json import Jsonb
from redes_util import filas

from renaser_conversacion.agentes.coordinador import Coordinador, MotorFake
from renaser_conversacion.dominio import menu
from renaser_conversacion.dominio.generico import SIN_DATO
from renaser_conversacion.dominio.modelos import Entrada, ahora, nuevo_id
from renaser_conversacion.workers.cola import Cola
from renaser_conversacion.workers.turnos import Turnos

RENASER_WA, KELIN_WA = "51928439930", "51969485100"
EV_RENASER, EV_KELIN, EV_AMBOS = str(uuid4()), str(uuid4()), str(uuid4())
COD_RENASER, COD_KELIN, COD_AMBOS = "rrrrrrr1", "kkkkkkk2", "aaaaaaa3"
GUIA = "Kelin Merma acompaña a quienes quieren ordenar sus finanzas personales con calma."


def actualizar(almacen, cuenta_id, **columnas):
    asignacion = ",".join(f"{c}=%s" for c in columnas)
    with almacen.conexion() as conn:
        return conn.execute(
            f"UPDATE cuenta_canal SET {asignacion},revision=revision+1 WHERE id=%s RETURNING *",
            (*columnas.values(), cuenta_id),
        ).fetchone()


@pytest.fixture
def renaser(almacen, cuenta):
    return actualizar(almacen, cuenta["id"], principal=True, nombre="Renaser", numero_visible=RENASER_WA)


@pytest.fixture
def kelin(almacen, cuenta, renaser):
    otra = almacen.crear_cuenta(cuenta["ambito"], "222", "NUEVO")
    return actualizar(almacen, otra["id"], nombre="Kelin Merma", numero_visible=KELIN_WA)


def publicar(almacen, ambito, tipo, entidad, respuesta, **hechos):
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,contenido,published_at,
            approved_by) VALUES(%s,%s,'fixture',%s,1,%s,now()-interval '1 minute','admin-demo')""",
            (
                nuevo_id(),
                ambito,
                entidad,
                Jsonb({"type": tipo, "palabras": [], "respuesta": respuesta, "facts": hechos}),
            ),
        )


def catalogo(almacen, cuenta, kelin):
    ambito = cuenta["ambito"]
    numero_kelin = {"cuenta_id": str(kelin["id"]), "numero": KELIN_WA, "nombre": "Kelin Merma"}
    numero_renaser = {"cuenta_id": str(cuenta["id"]), "numero": RENASER_WA, "nombre": "Renaser"}
    eventos = [
        (EV_RENASER, COD_RENASER, "Taller gratuito de Renaser", None),
        (EV_KELIN, COD_KELIN, "Retiro de finanzas de Kelin", [numero_kelin]),
        (EV_AMBOS, COD_AMBOS, "Encuentro de los dos", [numero_kelin, numero_renaser]),
    ]
    for evento_id, codigo, nombre, numeros in eventos:
        publicar(
            almacen,
            ambito,
            "EVENTO",
            f"evento:{evento_id}",
            nombre,
            evento_id=evento_id,
            nombre=nombre,
            **({"numeros": numeros} if numeros else {}),
        )
        publicar(
            almacen,
            ambito,
            "CAMPANA",
            f"campana:{codigo}",
            nombre,
            evento_id=evento_id,
            campana_id=str(uuid4()),
            codigo=codigo,
        )
    publicar(almacen, ambito, "FAQ", "faq:general", "Atendemos de lunes a viernes.")


def mensaje(almacen, cuenta_externa, texto, remitente="51999999001", mid=None):
    almacen.ingresar(
        [
            Entrada(
                cuenta_externa=cuenta_externa,
                provider_message_id=mid or f"m-{uuid4()}",
                remitente=remitente,
                tipo="text",
                texto=texto,
                timestamp=ahora().replace(microsecond=0),
                contenido={"text": {"body": texto}},
            )
        ]
    )


def boton(almacen, cuenta_externa, boton_id, remitente="51999999001"):
    almacen.ingresar(
        [
            Entrada(
                cuenta_externa=cuenta_externa,
                provider_message_id=f"b-{uuid4()}",
                remitente=remitente,
                tipo="interactive",
                texto="",
                timestamp=ahora().replace(microsecond=0),
                contenido={"interactive": {"button_reply": {"id": boton_id, "title": "x"}}},
            )
        ]
    )


async def contestar(almacen):
    turnos = Turnos(almacen, Coordinador(almacen.settings, MotorFake()))
    assert await turnos.una_vez() is True
    return filas(almacen, "envio")[-1]


def publicaciones_de(almacen, cuenta_externa):
    mensaje(almacen, cuenta_externa, "hola", remitente=f"5198{uuid4().int % 10**7:07d}")
    turno = Cola(almacen).tomar()
    assert turno is not None
    return turno


def entidades(turno):
    return {p["entidad_externa"] for p in turno["publicaciones"]}


def test_cada_numero_ve_solo_sus_eventos_y_la_faq_general_es_del_principal(almacen, cuenta, kelin):
    catalogo(almacen, cuenta, kelin)
    de_renaser = entidades(publicaciones_de(almacen, "111"))
    assert de_renaser == {
        f"evento:{EV_RENASER}",
        f"evento:{EV_AMBOS}",
        f"campana:{COD_RENASER}",
        f"campana:{COD_AMBOS}",
        "faq:general",
    }
    de_kelin = entidades(publicaciones_de(almacen, "222"))
    assert de_kelin == {
        f"evento:{EV_KELIN}",
        f"evento:{EV_AMBOS}",
        f"campana:{COD_KELIN}",
        f"campana:{COD_AMBOS}",
    }


def test_con_un_solo_numero_el_bot_ve_todo_como_antes(almacen, cuenta):
    kelin = {"id": uuid4()}  # un número que aún no existe: el evento lo nombra pero no hay dos números
    catalogo(almacen, cuenta, kelin)
    turno = publicaciones_de(almacen, "111")
    assert len(turno["publicaciones"]) == 7 and "redireccion" not in turno


@pytest.mark.asyncio
async def test_el_menu_de_kelin_no_nombra_el_evento_de_renaser_ni_al_reves(almacen, cuenta, kelin):
    catalogo(almacen, cuenta, kelin)
    boton(almacen, "222", "menu:eventos", "51911111111")
    de_kelin = (await contestar(almacen))["contenido"]["body"]
    assert "Retiro de finanzas de Kelin" in de_kelin and "Encuentro de los dos" in de_kelin
    assert "Taller gratuito de Renaser" not in de_kelin
    boton(almacen, "111", "menu:eventos", "51922222222")
    de_renaser = (await contestar(almacen))["contenido"]["body"]
    assert "Taller gratuito de Renaser" in de_renaser and "Encuentro de los dos" in de_renaser
    assert "Retiro de finanzas de Kelin" not in de_renaser


@pytest.mark.asyncio
async def test_el_codigo_de_una_campana_de_renaser_en_el_numero_de_kelin_redirige_sin_datos(
    almacen, cuenta, kelin
):
    catalogo(almacen, cuenta, kelin)
    mensaje(almacen, "222", f"Hola, quiero ir al taller (c:{COD_RENASER})")
    envio = await contestar(almacen)
    cuerpo = envio["contenido"]["body"]
    assert f"https://wa.me/{RENASER_WA}?text=" in cuerpo and COD_RENASER in cuerpo
    assert "Renaser" in cuerpo
    for dato in ("Taller gratuito", "gratis", "S/", "fecha"):
        assert dato not in cuerpo
    assert envio["origen"] == "RESPUESTA"


@pytest.mark.asyncio
async def test_el_codigo_de_kelin_en_el_numero_de_renaser_redirige_al_numero_de_kelin(almacen, cuenta, kelin):
    catalogo(almacen, cuenta, kelin)
    mensaje(almacen, "111", f"(c:{COD_KELIN})")
    cuerpo = (await contestar(almacen))["contenido"]["body"]
    assert f"https://wa.me/{KELIN_WA}?text=" in cuerpo and "Kelin Merma" in cuerpo
    assert "Retiro" not in cuerpo


@pytest.mark.asyncio
async def test_el_codigo_de_un_evento_que_el_numero_atiende_no_se_redirige(almacen, cuenta, kelin):
    catalogo(almacen, cuenta, kelin)
    for externa, codigo in (("111", COD_AMBOS), ("222", COD_AMBOS), ("222", COD_KELIN)):
        mensaje(almacen, externa, f"hola (c:{codigo})", remitente=f"5197{uuid4().int % 10**7:07d}")
        cuerpo = (await contestar(almacen))["contenido"]["body"]
        assert "wa.me" not in cuerpo


@pytest.mark.asyncio
async def test_sin_numero_visible_del_principal_se_deriva_a_una_persona(almacen, cuenta, kelin):
    catalogo(almacen, cuenta, kelin)
    actualizar(almacen, cuenta["id"], numero_visible=None)
    mensaje(almacen, "222", f"(c:{COD_RENASER})")
    envio = await contestar(almacen)
    assert "wa.me" not in envio["contenido"]["body"]
    with almacen.conexion() as conn:
        assert conn.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "PENDIENTE_HUMANO"


@pytest.mark.asyncio
async def test_cada_numero_saluda_con_su_bienvenida(almacen, cuenta, kelin):
    catalogo(almacen, cuenta, kelin)
    actualizar(almacen, kelin["id"], bienvenida="¡Hola! Soy el asistente de Kelin Merma 💛")
    mensaje(almacen, "222", "hola")
    cuerpo = (await contestar(almacen))["contenido"]["body"]
    assert cuerpo == "¡Hola! Soy el asistente de Kelin Merma 💛\n\n" + menu.MARCA
    mensaje(almacen, "111", "hola", remitente="51922222222")
    assert (await contestar(almacen))["contenido"]["body"] == menu.BIENVENIDA


@pytest.mark.asyncio
async def test_un_numero_de_marca_responde_con_su_guia_y_deriva_lo_que_no_sabe(almacen, cuenta, kelin):
    catalogo(almacen, cuenta, kelin)
    actualizar(almacen, kelin["id"], proposito="VENTAS", guia=GUIA)
    mensaje(almacen, "222", "¿quiénes son? cuéntame quiénes somos")
    envio = await contestar(almacen)
    assert envio["contenido"]["body"] == GUIA
    mensaje(almacen, "222", "¿tienen talleres de oratoria en octubre?")
    envio = await contestar(almacen)
    assert envio["contenido"]["body"] == SIN_DATO
    with almacen.conexion() as conn:
        assert conn.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "PENDIENTE_HUMANO"


@pytest.mark.asyncio
async def test_un_numero_de_marca_con_codigo_de_su_evento_sigue_el_camino_normal(almacen, cuenta, kelin):
    catalogo(almacen, cuenta, kelin)
    actualizar(almacen, kelin["id"], proposito="VENTAS", guia=GUIA)
    mensaje(almacen, "222", f"hola (c:{COD_KELIN})")
    cuerpo = (await contestar(almacen))["contenido"]["body"]
    assert cuerpo != GUIA and "wa.me" not in cuerpo


@pytest.mark.asyncio
async def test_un_numero_pausado_no_redirige_ni_responde(almacen, cuenta, kelin):
    catalogo(almacen, cuenta, kelin)
    actualizar(almacen, kelin["id"], estado="PAUSADO")
    mensaje(almacen, "222", f"(c:{COD_RENASER})")
    assert Cola(almacen).tomar() is None


# --- Cerebro por marca y propósitos por guía (spec 038: C1 y C2) -------------------------


def publicar_marca(almacen, ambito, marca_id, nombre, cuentas, voz="cercano"):
    publicar(
        almacen,
        ambito,
        "MARCA",
        f"marca:{marca_id}",
        nombre,
        marca_id=marca_id,
        nombre=nombre,
        voz=voz,
        cuentas=[str(c) for c in cuentas],
    )


def pregunta_de_marca(almacen, ambito, marca_id, pregunta, respuesta, palabras=()):
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,contenido,published_at,
            approved_by) VALUES(%s,%s,'fixture',%s,1,%s,now()-interval '1 minute','admin-demo')""",
            (
                nuevo_id(),
                ambito,
                f"faq:{uuid4()}",
                Jsonb(
                    {
                        "type": "FAQ",
                        "palabras": list(palabras),
                        "respuesta": respuesta,
                        "facts": {"pregunta": pregunta, "marca_id": marca_id},
                    }
                ),
            ),
        )


@pytest.fixture
def dos_marcas(almacen, cuenta, kelin):
    """Kelin = marca K con su cerebro; Renaser (principal) = marca R con otro cerebro."""
    ambito = cuenta["ambito"]
    k, r = str(uuid4()), str(uuid4())
    publicar_marca(almacen, ambito, k, "Kelin", [kelin["id"]])
    publicar_marca(almacen, ambito, r, "Renaser", [cuenta["id"]])
    pregunta_de_marca(almacen, ambito, k, "¿Tiene costo la asesoría?", "La asesoría de Kelin es gratuita.")
    pregunta_de_marca(almacen, ambito, r, "¿Tiene costo la asesoría?", "La de Renaser cuesta S/ 30.00.")
    pregunta_de_marca(almacen, ambito, r, "¿Dónde pago la mensualidad?", "Pagas en la caja de Renaser.")
    return k, r


@pytest.mark.parametrize("proposito", ["VENTAS", "SEGUIMIENTO", "SOPORTE"])
@pytest.mark.asyncio
async def test_un_numero_por_guia_responde_con_el_cerebro_de_su_marca(
    almacen, cuenta, kelin, dos_marcas, proposito
):
    actualizar(almacen, kelin["id"], proposito=proposito, guia=GUIA)
    mensaje(almacen, "222", "¿tiene costo la asesoría?")
    envio = await contestar(almacen)
    assert envio["contenido"]["body"] == "La asesoría de Kelin es gratuita."
    # La respuesta es la de su marca, nunca la del otro número.
    assert "S/ 30.00" not in envio["contenido"]["body"]


@pytest.mark.asyncio
async def test_lo_que_solo_sabe_otra_marca_se_deriva_a_una_persona(almacen, cuenta, kelin, dos_marcas):
    actualizar(almacen, kelin["id"], proposito="SOPORTE", guia=GUIA)
    mensaje(almacen, "222", "¿tienen talleres de oratoria en octubre?")
    envio = await contestar(almacen)
    assert envio["contenido"]["body"] == SIN_DATO and "Renaser" not in envio["contenido"]["body"]
    with almacen.conexion() as conn:
        assert conn.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "PENDIENTE_HUMANO"


@pytest.mark.asyncio
async def test_sin_cerebro_el_numero_responde_solo_con_su_guia(almacen, cuenta, kelin):
    actualizar(almacen, kelin["id"], proposito="VENTAS", guia=GUIA)
    mensaje(almacen, "222", "¿quiénes son? cuéntame quiénes somos")
    assert (await contestar(almacen))["contenido"]["body"] == GUIA


def test_el_turno_trae_la_marca_y_el_cerebro_de_su_numero_y_nada_mas(almacen, cuenta, kelin, dos_marcas):
    turno = publicaciones_de(almacen, "222")
    assert turno["marca"]["nombre"] == "Kelin" and turno["marca"]["voz"] == "cercano"
    assert [q["respuesta"] for q in turno["cerebro"]] == ["La asesoría de Kelin es gratuita."]
    assert not any(p["contenido"]["type"] == "MARCA" for p in turno["publicaciones"])
    principal = publicaciones_de(almacen, "111")
    assert principal["marca"]["nombre"] == "Renaser" and len(principal["cerebro"]) == 2


def test_un_numero_sin_marca_no_ve_ninguna_pregunta_de_marca(almacen, cuenta, kelin, dos_marcas):
    with almacen.conexion() as conn:
        conn.execute("DELETE FROM publicacion WHERE contenido->>'type'='MARCA'")
    for numero in ("222", "111"):
        turno = publicaciones_de(almacen, numero)
        assert turno["marca"] is None and turno["cerebro"] == []


@pytest.mark.asyncio
async def test_la_bienvenida_de_un_numero_con_asistente_lleva_la_variable_hasta_el_despacho(
    almacen, cuenta, kelin
):
    actualizar(almacen, kelin["id"], asistente_nombre="Mía")
    mensaje(almacen, "222", "hola")
    cuerpo = (await contestar(almacen))["contenido"]["body"]
    assert cuerpo == "¡Hola! 👋 Soy {asistente}. ¿En qué te ayudo?\n\n" + menu.MARCA
    # El principal, sin nombre de asistente, sigue con la bienvenida de siempre.
    mensaje(almacen, "111", "hola", remitente="51922222222")
    assert (await contestar(almacen))["contenido"]["body"] == menu.BIENVENIDA
