"""T015: el motor de recorridos en la cadena de turnos (Q2, Q3 y Q11 del quickstart)."""

import pytest
from conftest import entrada
from recorridos_util import CODIGO_A, Mundo, gratuita

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.dominio import menu
from renaser_conversacion.dominio.modelos import Entrada, Propuesta, ahora
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.envios import Despachador
from renaser_conversacion.workers.turnos import Turnos

GRUPO = "https://chat.whatsapp.com/AbCdEfGhIjKlMnOp"


class HerramientasFalsas:
    """Lo que las herramientas comerciales devolverían para «inscribirme»; el CRM no interviene aquí."""

    def __init__(self):
        self.pedidos = 0

    async def atender_turno(self, turno):
        if turno.get("intencion") == "inscribir":
            self.pedidos += 1
            return Propuesta(respuesta="Para inscribirte, ¿cómo te llamas?", motivo="inscripcion_pide_nombre")
        return None


@pytest.fixture
def banco(almacen, cuenta):
    almacen.settings.grupo_whatsapp_url = GRUPO
    canal = MetaFake()
    herramientas = HerramientasFalsas()
    turnos = Turnos(almacen, Coordinador(almacen.settings), herramientas)
    mundo = Mundo(almacen, cuenta)
    mundo.motor = turnos.recorridos  # lo que el CRM diga de la persona (relacionar) llega al motor real

    class Banco:
        def __init__(self):
            self.n = 0

        async def decir(self, texto="", boton=None, remitente="51999999001"):
            self.n += 1
            contenido = (
                {"interactive": {"type": "button_reply", "button_reply": {"id": boton, "title": "x"}}}
                if boton
                else {"text": {"body": texto}}
            )
            almacen.ingresar(
                [
                    Entrada(
                        cuenta_externa="111",
                        provider_message_id=f"t{self.n}",
                        remitente=remitente,
                        tipo="interactive" if boton else "text",
                        texto="" if boton else texto,
                        timestamp=ahora().replace(microsecond=0),
                        contenido=contenido,
                    )
                ]
            )
            assert await turnos.una_vez()
            assert Despachador(almacen, canal).una_vez()
            return list(canal.enviados.values())[-1]

        def modelos(self):
            with almacen.conexion() as conn:
                return [
                    m["modelo"] for m in conn.execute("SELECT modelo FROM ejecucion_ia ORDER BY created_at")
                ]

    return Banco(), mundo, herramientas


async def test_q2_el_codigo_manda_el_paso_aprobado_con_sus_botones_por_el_canal(banco):
    b, mundo, _ = banco
    campana = mundo.campana(definicion=gratuita())
    enviado = await b.decir(f"Hola (c:{CODIGO_A})")
    assert enviado["type"] == "interactive"
    assert enviado["body"].startswith("¡Hola! Gracias por escribir sobre Taller de liderazgo del ")
    assert [x["id"] for x in enviado["buttons"]] == [f"paso:{campana}:1:bienvenida:o{i}" for i in (1, 2, 3)]
    assert b.modelos() == ["recorridos-v1"]


async def test_q3_la_persona_escribe_quiero_anotarme_y_se_ejecuta_inscribir(banco):
    b, mundo, herramientas = banco
    mundo.campana(definicion=gratuita())
    await b.decir(f"Hola (c:{CODIGO_A})")
    enviado = await b.decir("quiero anotarme")
    assert herramientas.pedidos == 1
    assert enviado["body"] == "Para inscribirte, ¿cómo te llamas?"
    assert b.modelos() == ["recorridos-v1", "recorridos-v1"]  # sin pasar por la IA general
    with mundo.almacen.conexion() as conn:
        estado = conn.execute("SELECT estado_canonico FROM recorrido").fetchone()["estado_canonico"]
    assert estado == "INTERES"  # inscrita solo cuando el CRM lo confirme


async def test_ninguna_opcion_cubre_el_texto_y_responde_la_cadena_de_siempre(banco):
    b, mundo, _ = banco
    mundo.campana(definicion=gratuita())
    await b.decir(f"Hola (c:{CODIGO_A})")
    enviado = await b.decir("¿hay estacionamiento cerca?")
    assert "recorrido" not in str(b.modelos()[-1])
    assert enviado["type"] in ("text", "interactive")
    with mundo.almacen.conexion() as conn:
        paso = conn.execute("SELECT paso FROM recorrido").fetchone()["paso"]
    assert paso == "bienvenida"  # el paso queda igual para retomarlo


async def test_q11_campana_sin_recorrido_el_bot_responde_como_hoy(banco):
    b, mundo, _ = banco
    mundo.campana(definicion=None)
    enviado = await b.decir(f"Hola (c:{CODIGO_A})")
    assert enviado["body"] == menu.BIENVENIDA  # el menú de siempre
    assert b.modelos() == [menu.MODELO]
    assert mundo.recorridos() == []


async def test_el_motor_va_antes_de_la_captacion_de_redes(banco):
    b, mundo, _ = banco
    mundo.campana(definicion=gratuita())
    enviado = await b.decir(f"Hola, vengo de Instagram (c:{CODIGO_A})")
    assert enviado["body"].startswith("¡Hola! Gracias por escribir sobre")
    assert b.modelos() == ["recorridos-v1"]


async def test_sin_codigo_ni_recorrido_la_captacion_de_redes_sigue_igual(banco):
    b, mundo, _ = banco
    mundo.campana(definicion=gratuita())
    enviado = await b.decir("Hola, soy Natalia y vengo de Instagram")
    assert "nombre completo" in enviado["body"]
    assert b.modelos() == ["captacion-redes-v1"]


async def test_sin_codigo_ni_relacion_con_una_campana_sigue_el_menu_de_siempre(banco):
    b, mundo, _ = banco
    mundo.campana(definicion=gratuita())
    enviado = await b.decir("hola")
    assert enviado["body"].startswith("¡Hola! 👋 Soy el asistente de RENASER")
    assert mundo.recorridos() == []


async def test_sin_codigo_con_una_inscripcion_en_el_crm_se_ofrece_no_se_supone(banco):
    b, mundo, _ = banco
    mundo.campana(definicion=gratuita())
    mundo.relacionar(CODIGO_A)
    enviado = await b.decir("hola")
    assert "¿Me escribes por el Taller de liderazgo?" in str(enviado)
    assert mundo.recorridos() == []


async def test_el_texto_que_responde_a_una_pregunta_del_bot_no_abre_un_recorrido(banco):
    b, mundo, _ = banco
    await b.decir("Hola, soy Natalia y vengo de Instagram")  # el bot pide el nombre
    mundo.campana(definicion=gratuita())  # aparece una campaña con recorrido
    enviado = await b.decir("Natalia Pérez")
    assert "ciudad" in enviado["body"]  # sigue la captación
    assert mundo.recorridos() == []


async def test_sin_ninguna_campana_con_recorrido_nada_cambia(almacen, cuenta):
    turnos = Turnos(almacen, Coordinador(almacen.settings))
    canal = MetaFake()
    almacen.ingresar([entrada("m1", "hola")])
    assert await turnos.una_vez()
    assert Despachador(almacen, canal).una_vez()
    assert next(iter(canal.enviados.values()))["body"] == menu.BIENVENIDA
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM recorrido").fetchone()["n"] == 0
