"""B-07 (spec 040, C8, FR-40 a FR-44): el cliente se trata como cliente, una vez por ventana de 24 h."""

from datetime import timedelta

import pytest
from conftest import entrada

from renaser_conversacion.dominio import clientes as dominio
from renaser_conversacion.dominio.clientes import NEUTRO, Clientes, PropuestaCliente, texto_de_cliente
from renaser_conversacion.dominio.modelos import Propuesta, ahora
from renaser_conversacion.workers.cola import Cola

ANA = "51999999001"


class GuiaFalsa:
    def __init__(self, respuesta="Respuesta de la guía.", derivar=False):
        self.respuesta, self.derivar, self.datos = respuesta, derivar, None

    async def atender(self, turno, datos=None):
        self.datos = datos
        return Propuesta(respuesta=self.respuesta, derivar=self.derivar, motivo="red_generico:p0")


def cliente(almacen, cuenta, programa="Programa A", interlocutor=ANA, saludado_en=None):
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO cliente_cuenta(ambito,cuenta_id,interlocutor,programa,saludado_en)
            VALUES(%s,%s,%s,%s,%s)""",
            (cuenta["ambito"], cuenta["id"], interlocutor, programa, saludado_en),
        )


def turno_de(almacen, texto="hola"):
    almacen.ingresar([entrada("m1", texto, remitente=ANA)])
    t = Cola(almacen).tomar()
    t["marca"], t["cerebro"] = {}, []
    return t


# ---- el texto -------------------------------------------------------------------------------------------
def test_el_texto_neutro_no_nombra_ninguna_marca_ni_oferta():
    texto = texto_de_cliente(None, "", [], "")
    assert texto == NEUTRO.format(nombre="") and "Hola!" in texto.replace("¡", "")
    assert "evento" not in texto.lower() and "inscri" not in texto.lower()
    assert texto_de_cliente("  ", "Ana", [], "").startswith("¡Hola Ana!")


def test_el_texto_de_la_marca_llena_nombre_programa_y_asistente():
    plantilla = "¡Hola {nombre}! Gracias por seguir en {programa}. Te escribe {asistente}."
    assert (
        texto_de_cliente(plantilla, "Ana", ["Beta", "Alfa"], "Luz")
        == "¡Hola Ana! Gracias por seguir en Beta, Alfa. Te escribe Luz."
    )
    assert texto_de_cliente(plantilla, "", ["A"], "Luz") == "¡Hola! Gracias por seguir en A. Te escribe Luz."


# ---- quién es cliente -----------------------------------------------------------------------------------
def test_de_devuelve_los_programas_solo_de_este_numero_y_esta_persona(almacen, cuenta):
    otra = almacen.crear_cuenta(cuenta["ambito"], "222", "NUEVO")
    cliente(almacen, cuenta, "B")
    cliente(almacen, cuenta, "A")
    cliente(almacen, otra, "Otro número")
    cliente(almacen, cuenta, "Otra persona", interlocutor="51999999002")
    t = {"cuenta_id": cuenta["id"], "interlocutor": ANA}
    assert [c["programa"] for c in Clientes(almacen).de(t)] == ["A", "B"]
    assert Clientes(almacen).de({"cuenta_id": otra["id"], "interlocutor": "51999999003"}) == []
    assert Clientes(almacen).de(t | {"proveedor": "instagram"}) == []


def test_el_saludo_toca_una_vez_por_ventana_de_24_horas(almacen, cuenta):
    ahora_ = ahora()
    sin = [{"saludado_en": None}]
    assert Clientes.saludo_pendiente(sin, ahora_)
    assert not Clientes.saludo_pendiente([{"saludado_en": ahora_ - timedelta(hours=23, minutes=59)}], ahora_)
    assert Clientes.saludo_pendiente([{"saludado_en": ahora_ - timedelta(hours=24, seconds=1)}], ahora_)
    # Con varios programas, basta que a uno se le haya saludado hace poco.
    mezcla = [{"saludado_en": None}, {"saludado_en": ahora_ - timedelta(hours=1)}]
    assert not Clientes.saludo_pendiente(mezcla, ahora_)


# ---- la respuesta ---------------------------------------------------------------------------------------
@pytest.mark.asyncio
async def test_un_hola_se_responde_solo_con_el_saludo_de_cliente(almacen, cuenta):
    cliente(almacen, cuenta)
    t = turno_de(almacen, "hola")
    guia = GuiaFalsa()
    p = await Clientes(almacen).atender(t, Clientes(almacen).de(t), guia)
    assert isinstance(p, PropuestaCliente) and p.respuesta == NEUTRO.format(nombre="") and guia.datos is None
    assert not p.derivar and getattr(p, "contenido", None) is None  # sin botones del menú


@pytest.mark.asyncio
async def test_el_saludo_usa_el_texto_de_la_marca_y_el_nombre_del_asistente(almacen, cuenta):
    cliente(almacen, cuenta, "Programa VIP")
    t = turno_de(almacen, "hola")
    t["marca"] = {"mensaje_cliente": "Hola {nombre}, gracias por estar en {programa}. Soy {asistente}."}
    t["cuenta_asistente_nombre"] = "Luz"
    p = await Clientes(almacen).atender(t, Clientes(almacen).de(t), GuiaFalsa())
    assert p.respuesta == "Hola, gracias por estar en Programa VIP. Soy Luz."


@pytest.mark.asyncio
async def test_con_una_consulta_el_saludo_va_antes_de_la_respuesta_de_la_guia(almacen, cuenta):
    cliente(almacen, cuenta)
    t = turno_de(almacen, "¿cuál es el horario de atención?")
    t["cuenta_guia"], t["cerebro"] = "Guía de la cuenta", [{"pregunta": "Horario", "respuesta": "9 a 5"}]
    guia = GuiaFalsa("Atendemos de 9 a 5.")
    p = await Clientes(almacen).atender(t, Clientes(almacen).de(t), guia)
    assert p.respuesta == f"{NEUTRO.format(nombre='')}\n\nAtendemos de 9 a 5." and p.saludo_cliente
    assert guia.datos["guia"] == "Guía de la cuenta" and guia.datos["preguntas"][0]["pregunta"] == "Horario"


@pytest.mark.asyncio
async def test_lo_que_la_guia_no_sabe_pasa_a_una_persona(almacen, cuenta):
    cliente(almacen, cuenta)
    t = turno_de(almacen, "quiero cambiar mi plan")
    p = await Clientes(almacen).atender(
        t, Clientes(almacen).de(t), GuiaFalsa("No tengo ese dato.", derivar=True)
    )
    assert p.derivar and p.respuesta.endswith("No tengo ese dato.")


@pytest.mark.asyncio
async def test_ya_saludado_en_esta_ventana_solo_responde_la_guia(almacen, cuenta):
    cliente(almacen, cuenta, saludado_en=ahora() - timedelta(hours=2))
    t = turno_de(almacen, "hola")
    p = await Clientes(almacen).atender(t, Clientes(almacen).de(t), GuiaFalsa("Respuesta de la guía."))
    assert not isinstance(p, PropuestaCliente) and p.respuesta == "Respuesta de la guía."


# ---- el saludo se anota con la respuesta ------------------------------------------------------------------
def test_completar_anota_saludado_en_y_un_turno_descartado_no_lo_gasta(almacen, cuenta):
    cliente(almacen, cuenta, "A")
    cliente(almacen, cuenta, "B")
    cola = Cola(almacen)
    t = turno_de(almacen)
    # Entra otro mensaje antes de contestar: el turno se descarta y no se anota nada.
    almacen.ingresar([entrada("m2", "¿sigues ahí?", remitente=ANA)])
    assert (
        cola.completar(t, PropuestaCliente(respuesta="Hola", motivo="cliente_saludo"), dominio.MODELO)
        is False
    )
    with almacen.conexion() as conn:
        assert (
            conn.execute("SELECT count(*) AS n FROM cliente_cuenta WHERE saludado_en IS NOT NULL").fetchone()[
                "n"
            ]
            == 0
        )
    t = cola.tomar()
    assert (
        cola.completar(t, PropuestaCliente(respuesta="Hola", motivo="cliente_saludo"), dominio.MODELO) is True
    )
    with almacen.conexion() as conn:
        assert (
            conn.execute("SELECT count(*) AS n FROM cliente_cuenta WHERE saludado_en IS NOT NULL").fetchone()[
                "n"
            ]
            == 2
        )
