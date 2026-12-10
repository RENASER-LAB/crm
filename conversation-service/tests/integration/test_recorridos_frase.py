"""Spec 037 (R2/R3): la frase de entrada abre el recorrido de la campaña, igual que el código `(c:…)`."""

import pytest
from recorridos_util import CODIGO_A, CODIGO_B, Mundo, gratuita, pagada, publicar

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.settings import Settings

GRATIS, VIP = "Quiero mi entrada gratis", "Quiero la experiencia VIP"


@pytest.fixture
def mundo(almacen, cuenta):
    almacen.settings.grupo_whatsapp_url = "https://chat.whatsapp.com/PruebaLocal1234567890"
    return Mundo(almacen, cuenta, coordinador=Coordinador(Settings(_env_file=None, environment="test")))


def dos_campanas(mundo):
    gratis = mundo.campana(CODIGO_A, gratuita(), saludo_wa=GRATIS)
    vip = mundo.campana(CODIGO_B, pagada(), acceso="PAGO", precio="150.00", saludo_wa=VIP)
    return gratis, vip


def atribuciones(almacen):
    with almacen.conexion() as conn:
        return [
            r["codigo"] for r in conn.execute("SELECT codigo FROM atribucion_campana ORDER BY created_at")
        ]


async def test_la_frase_gratis_entra_a_la_campana_gratuita_y_recibe_su_bienvenida(mundo):
    gratis, _ = dos_campanas(mundo)
    propuesta = await mundo.decir("QUIERO mi entrada gratis, por favor")
    assert propuesta.motivo.startswith(f"recorrido:{gratis}:1:bienvenida")
    assert propuesta.respuesta.startswith("¡Hola! Gracias por escribir sobre Taller de liderazgo")
    assert atribuciones(mundo.almacen) == [CODIGO_A]


async def test_la_frase_vip_entra_a_la_campana_de_pago_y_recibe_su_primer_paso(mundo):
    _, vip = dos_campanas(mundo)
    propuesta = await mundo.decir("Quiero la experiencia vip")
    assert propuesta.motivo.startswith(f"recorrido:{vip}:1:bienvenida")
    assert propuesta.respuesta == "Hola, te cuento de Taller de liderazgo."
    assert atribuciones(mundo.almacen) == [CODIGO_B]


async def test_hola_sigue_sin_contexto(mundo):
    dos_campanas(mundo)
    assert await mundo.decir("hola") is None
    assert mundo.recorridos() == [] and atribuciones(mundo.almacen) == []


async def test_el_codigo_manda_sobre_la_frase(mundo):
    gratis, _ = dos_campanas(mundo)
    propuesta = await mundo.decir(f"{VIP} (c:{CODIGO_A})")
    assert propuesta.motivo.startswith(f"recorrido:{gratis}:1:bienvenida")
    assert atribuciones(mundo.almacen) == [CODIGO_A]


async def test_frases_solapadas_gana_la_mas_larga(mundo):
    mundo.campana(CODIGO_A, gratuita(), saludo_wa="Quiero mi entrada")
    larga = mundo.campana(CODIGO_B, gratuita(), saludo_wa=GRATIS)
    propuesta = await mundo.decir(GRATIS)
    assert propuesta.motivo.startswith(f"recorrido:{larga}:1:bienvenida")


async def test_la_frase_de_otro_ambito_no_aplica(almacen, mundo):
    hechos = {"campana_id": "c1", "evento_id": "e1", "codigo": CODIGO_A, "saludo_wa": GRATIS}
    publicar(almacen, "otra-cuenta", "crm:campana", "campana:c1", "CAMPANA", hechos)
    assert await mundo.decir(GRATIS) is None
    assert atribuciones(almacen) == []


def test_la_frase_de_un_evento_que_el_numero_no_atiende_no_aplica(almacen, cuenta):
    """Dos números en el mismo ámbito: la frase del evento del otro número no enruta en el principal."""
    from uuid import uuid4

    from renaser_conversacion.dominio.frases import codigo_de_entrada

    ambito = cuenta["ambito"]
    with almacen.conexion() as conn:
        principal = conn.execute(
            "UPDATE cuenta_canal SET principal=true,revision=revision+1 WHERE id=%s RETURNING *",
            (cuenta["id"],),
        ).fetchone()
    otra = almacen.crear_cuenta(ambito, "222", "NUEVO")
    evento, campana = str(uuid4()), str(uuid4())
    numeros = [{"cuenta_id": str(otra["id"]), "numero": "51969485100", "nombre": "Kelin"}]
    publicar(
        almacen, ambito, "crm:evento", f"evento:{evento}", "EVENTO", {"evento_id": evento, "numeros": numeros}
    )
    hechos = {"campana_id": campana, "evento_id": evento, "codigo": CODIGO_A, "saludo_wa": GRATIS}
    publicar(almacen, ambito, "crm:campana", f"campana:{campana}", "CAMPANA", hechos)
    with almacen.conexion() as conn:
        assert codigo_de_entrada(conn, otra, GRATIS) == CODIGO_A
        assert codigo_de_entrada(conn, principal, GRATIS) is None


async def test_cambiar_la_frase_publicada_vale_sin_reiniciar(almacen, mundo):
    gratis, _ = dos_campanas(mundo)
    assert (await mundo.decir("Quiero mi cupo sin costo")) is None
    with almacen.conexion() as conn:
        fila = conn.execute(
            "SELECT * FROM publicacion WHERE entidad_externa=%s ORDER BY revision DESC",
            (f"campana:{gratis}",),
        ).fetchone()
    facts = {**fila["contenido"]["facts"], "saludo_wa": "Quiero mi cupo sin costo"}
    publicar(almacen, fila["ambito"], fila["fuente"], fila["entidad_externa"], "CAMPANA", facts, revision=2)
    propuesta = await mundo.decir("Quiero mi cupo sin costo")
    assert propuesta.motivo.startswith(f"recorrido:{gratis}:1:bienvenida")
    # La frase anterior ya no enruta.
    assert (await mundo.decir(GRATIS, remitente="51999999002")) is None


async def test_con_recorrido_abierto_la_frase_de_otra_campana_no_reatribuye(mundo):
    gratis, vip = dos_campanas(mundo)
    await mundo.decir(GRATIS)
    assert atribuciones(mundo.almacen) == [CODIGO_A]
    await mundo.decir(VIP)
    assert atribuciones(mundo.almacen) == [CODIGO_A]
    abiertos = [r for r in mundo.recorridos() if r["abierto"]]
    assert [str(r["campana_id"]) for r in abiertos] == [str(gratis)]


async def test_tras_cerrar_el_recorrido_la_frase_nueva_si_entra(mundo):
    gratis, vip = dos_campanas(mundo)
    await mundo.decir(GRATIS)
    with mundo.almacen.conexion() as conn:
        conn.execute("UPDATE recorrido SET abierto=false,motivo_cierre='TERMINADO',revision=revision+1")
    propuesta = await mundo.decir(VIP)
    assert propuesta.motivo.startswith(f"recorrido:{vip}:1:bienvenida")
    assert atribuciones(mundo.almacen) == [CODIGO_A, CODIGO_B]


async def test_la_frase_en_medio_del_mensaje_no_atribuye(mundo):
    dos_campanas(mundo)
    assert await mundo.decir(f"Buenas, {GRATIS.lower()}") is None
    assert atribuciones(mundo.almacen) == []


async def test_el_codigo_y_la_frase_de_una_variante_abren_el_recorrido_de_su_campana(almacen, mundo):
    """La variante repite los hechos de su campaña con otro código: su recorrido es el de la campaña madre."""
    from uuid import uuid4

    gratis, _ = dos_campanas(mundo)
    with almacen.conexion() as conn:
        fila = conn.execute(
            "SELECT * FROM publicacion WHERE entidad_externa=%s", (f"campana:{gratis}",)
        ).fetchone()
    hechos = {
        **fila["contenido"]["facts"],
        "variante_id": str(uuid4()),
        "codigo": "cdef4567",
        "saludo_wa": "Vi el anuncio y quiero mi lugar en el taller",
    }
    publicar(almacen, fila["ambito"], fila["fuente"], f"variante:{uuid4()}", "CAMPANA", hechos)
    por_codigo = await mundo.decir("Hola (c:cdef4567)")
    assert por_codigo.motivo.startswith(f"recorrido:{gratis}:1:bienvenida")
    por_frase = await mundo.decir("Vi el anuncio y quiero mi lugar en el taller", remitente="51999999003")
    assert por_frase.motivo.startswith(f"recorrido:{gratis}:1:bienvenida")
