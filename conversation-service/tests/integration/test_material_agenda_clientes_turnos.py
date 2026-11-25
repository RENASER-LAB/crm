"""B-09 (spec 040): material, cita y cliente dentro de la cadena real de turnos, con el canal falso.

Orden: campaña, pago y recorrido abierto > material y cita > captación, menú e IA; el cliente solo
reemplaza lo de «lead nuevo». Un número sin biblioteca, agenda ni clientes responde igual que antes.
"""

from datetime import UTC, datetime, timedelta
from uuid import uuid4

import pytest
from grupos_util import Charla, opciones_de, texto_de
from psycopg.types.json import Jsonb
from recorridos_util import CODIGO_A

from renaser_conversacion.dominio import menu
from renaser_conversacion.dominio.citas import Citas
from renaser_conversacion.dominio.clientes import NEUTRO
from renaser_conversacion.dominio.material import Material
from renaser_conversacion.dominio.modelos import nuevo_id
from renaser_conversacion.infraestructura.crm_agenda import Horario, Horarios
from renaser_conversacion.infraestructura.crm_material import EnlaceDeMaterial
from renaser_conversacion.workers.cola import Cola
from renaser_conversacion.workers.turnos import Turnos

pytestmark = pytest.mark.asyncio
PDF = "https://crm.example.pe/archivos/bienvenida?clave=k&mime=application%2Fpdf&exp=1&firma=ab"
AGENDA = str(uuid4())
CLIENTE = "51999999009"


class MaterialFalso:
    def __init__(self):
        self.pedidos = []

    async def enlace(self, cuenta_id, material_id):
        self.pedidos.append(material_id)
        return EnlaceDeMaterial(enlace=PDF)


class AgendaFalsa:
    async def horarios(self, cuenta_id, agenda_id, limite, despues):
        inicio = datetime(2030, 3, 6, 20, 0, tzinfo=UTC)
        return Horarios(
            [Horario(inicio + timedelta(hours=n), inicio + timedelta(hours=n - 5)) for n in range(3)]
        )


def pieza(nombre="Ficha del lote", palabras=("ficha",), tipo="PDF"):
    return {"id": str(uuid4()), "tipo": tipo, "nombre": nombre, "palabras": list(palabras)}


def marca(almacen, cuenta, **facts):
    contenido = {
        "type": "MARCA",
        "palabras": [],
        "respuesta": "Marca",
        "facts": {"marca_id": str(uuid4()), "nombre": "Marca de prueba", "cuentas": [str(cuenta["id"])]}
        | facts,
    }
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,contenido,
            published_at,approved_by)
            VALUES(%s,%s,'fixture',%s,1,%s,now()-interval '1 minute','admin-demo')""",
            (nuevo_id(), cuenta["ambito"], f"marca:{uuid4()}", Jsonb(contenido)),
        )


def charla(almacen, cuenta, remitente="51999999001"):
    c = Charla(almacen, cuenta, remitente)
    c.material = MaterialFalso()
    c.turnos = Turnos(
        almacen, c.turnos.coordinador, material=Material(c.material), citas=Citas(AgendaFalsa())
    )
    return c


def clientes(almacen, cuenta, telefono=CLIENTE):
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO cliente_cuenta(ambito,cuenta_id,interlocutor,programa)
            VALUES(%s,%s,%s,'Programa A')""",
            (cuenta["ambito"], cuenta["id"], telefono),
        )


# ---- C6 ---------------------------------------------------------------------------------------------------
async def test_la_palabra_clave_envia_el_pdf_de_la_marca_como_respuesta(almacen, cuenta):
    p = pieza()
    marca(almacen, cuenta, material=[p])
    c = charla(almacen, cuenta)
    enviado = await c.decir("me pasas la ficha del lote")
    assert enviado["type"] == "media" and enviado["kind"] == "document" and enviado["link"] == PDF
    assert enviado["filename"] == "Ficha del lote.pdf" and c.material.pedidos == [p["id"]]
    with almacen.conexion() as conn:
        envio = conn.execute("SELECT origen,estado FROM envio ORDER BY created_at DESC LIMIT 1").fetchone()
    assert envio["origen"] == "RESPUESTA" and envio["estado"] in ("ACEPTADO", "PENDIENTE")
    assert c.modelos()[-1] == Material.MODELO


async def test_el_audio_sale_sin_pie_ni_nombre_y_la_lista_se_elige(almacen, cuenta):
    audio, otra, otra2 = pieza("Audio", ("audio",), "AUDIO"), pieza("A", ("guia",)), pieza("B", ("guia",))
    marca(almacen, cuenta, material=[audio, otra, otra2])
    c = charla(almacen, cuenta)
    enviado = await c.decir("manda el audio")
    assert enviado == {"type": "media", "kind": "audio", "link": PDF}
    lista = await c.decir("la guia")
    assert [t for _, t in opciones_de(lista)] == ["A", "B"]
    enviado = await c.decir(boton=opciones_de(lista)[1][0], titulo="B")
    assert enviado["kind"] == "document" and c.material.pedidos[-1] == otra2["id"]


async def test_sin_biblioteca_o_sin_coincidencia_responde_igual_que_antes(almacen, cuenta):
    sin_marca = charla(almacen, cuenta, "51999999011")
    base = await sin_marca.decir("hola")
    marca(almacen, cuenta, material=[pieza()])
    con_marca = charla(almacen, cuenta, "51999999012")
    assert await con_marca.decir("hola") == base  # la biblioteca no cambia el saludo
    assert con_marca.material.pedidos == []


async def test_la_frase_de_una_campana_gana_sobre_el_material(almacen, cuenta):
    marca(almacen, cuenta, material=[pieza(palabras=("información",))])
    c = charla(almacen, cuenta)
    c.campana(CODIGO_A, "Arequipa")
    await c.decir(f"Hola, quiero información (c:{CODIGO_A})")
    assert c.material.pedidos == [] and c.modelos()[-1] != Material.MODELO


async def test_una_persona_dada_de_baja_no_recibe_material(almacen, cuenta):
    marca(almacen, cuenta, material=[pieza()])
    c = charla(almacen, cuenta)
    with almacen.conexion() as conn:
        conn.execute(
            "INSERT INTO supresion(id,ambito,interlocutor,motivo,procedencia) VALUES(%s,%s,%s,'baja','t')",
            (nuevo_id(), cuenta["ambito"], "51999999001"),
        )
    from conftest import entrada

    almacen.ingresar([entrada("b1", "la ficha")])
    assert Cola(almacen).tomar() is None and c.material.pedidos == []


# ---- C7 ---------------------------------------------------------------------------------------------------
async def test_la_frase_de_la_agenda_muestra_horarios_y_sin_agenda_no_cambia_nada(almacen, cuenta):
    marca(
        almacen,
        cuenta,
        agendas=[{"id": AGENDA, "nombre": "Asesoría", "frases": ["agendar cita"], "activa": True}],
    )
    c = charla(almacen, cuenta)
    lista = await c.decir("quiero agendar cita")
    assert [t for _, t in opciones_de(lista)] == ["mié 06/03 15:00", "mié 06/03 16:00", "mié 06/03 17:00"]
    ajeno = charla(almacen, cuenta, "51999999015")
    ajeno.turnos.citas = Citas(None)
    assert texto_de(await ajeno.decir("quiero agendar cita")) != texto_de(lista)


# ---- C8 ---------------------------------------------------------------------------------------------------
async def test_el_cliente_no_recibe_menu_y_su_saludo_sale_una_vez(almacen, cuenta):
    marca(almacen, cuenta)
    clientes(almacen, cuenta)
    c = charla(almacen, cuenta, CLIENTE)
    primero = await c.decir("hola")
    assert texto_de(primero) == NEUTRO.format(nombre="") and "buttons" not in primero
    assert menu.MARCA not in texto_de(primero)
    segundo = await c.decir("hola")
    assert texto_de(segundo) != NEUTRO.format(nombre="") and "buttons" not in segundo
    with almacen.conexion() as conn:
        assert (
            conn.execute("SELECT count(*) AS n FROM cliente_cuenta WHERE saludado_en IS NOT NULL").fetchone()[
                "n"
            ]
            == 1
        )


async def test_el_lead_de_la_misma_marca_recibe_lo_de_siempre_y_el_cliente_pide_material(almacen, cuenta):
    p = pieza()
    marca(almacen, cuenta, material=[p])
    clientes(almacen, cuenta)
    lead = charla(almacen, cuenta, "51999999020")
    assert "buttons" in await lead.decir("hola")  # menú de bienvenida
    cliente = charla(almacen, cuenta, CLIENTE)
    enviado = await cliente.decir("la ficha por favor")  # el material funciona igual para un cliente
    assert enviado["kind"] == "document"


async def test_el_cliente_de_un_numero_no_lo_es_de_otro(almacen, cuenta):
    otra = almacen.crear_cuenta(cuenta["ambito"], "222", "NUEVO")
    clientes(almacen, otra)
    c = charla(almacen, cuenta, CLIENTE)
    assert "buttons" in await c.decir("hola")
