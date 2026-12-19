"""Quien paga por un enlace de afuera y manda su captura: «estamos confirmando tu pago» y a una persona."""

import pytest
from recorridos_util import CODIGO_A, Mundo, gratuita, pagada

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.dominio.menu import PERSONA
from renaser_conversacion.dominio.modelos import Entrada, ahora
from renaser_conversacion.dominio.pago_avisado import CONFIRMANDO, CONFIRMANDO_SIN_CAPTURA
from renaser_conversacion.dominio.pase_motivos import clasificar
from renaser_conversacion.infraestructura.medios import ADJUNTO_DERIVADO
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.envios import Despachador
from renaser_conversacion.workers.turnos import Turnos

ENLACE = "https://pagolink.niubiz.com.pe/pagoseguro/FICTICIO/1"


class Chat:
    def __init__(self, almacen, cuenta):
        self.almacen, self.canal, self.n = almacen, MetaFake(), 0
        self.turnos = Turnos(almacen, Coordinador(almacen.settings))
        self.mundo = Mundo(almacen, cuenta)

    def entrada(self, tipo, contenido, texto=""):
        self.n += 1
        return Entrada(
            cuenta_externa="111",
            provider_message_id=f"p{self.n}",
            remitente="51999999001",
            tipo=tipo,
            texto=texto,
            timestamp=ahora().replace(microsecond=0),
            contenido=contenido,
        )

    async def mandar(self, tipo, contenido, texto=""):
        self.almacen.ingresar([self.entrada(tipo, contenido, texto)])
        assert await self.turnos.una_vez()
        assert Despachador(self.almacen, self.canal).una_vez()
        return list(self.canal.enviados.values())[-1]["body"]

    async def decir(self, texto):
        return await self.mandar("text", {"text": {"body": texto}}, texto)

    async def tocar(self, boton):
        return await self.mandar(
            "interactive",
            {"interactive": {"type": "button_reply", "button_reply": {"id": boton, "title": "x"}}},
        )

    async def adjuntar(self, tipo="image", mime="image/jpeg"):
        return await self.mandar(tipo, {tipo: {"id": f"m{self.n}", "mime_type": mime}})

    def atencion(self):
        with self.almacen.conexion() as conn:
            return conn.execute("SELECT atencion FROM conversacion").fetchone()["atencion"]

    async def recibir_enlace(self):
        campana = self.mundo.campana(definicion=pagada(), acceso="PAGO", precio="29.00", enlace_pago=ENLACE)
        await self.decir(f"Hola (c:{CODIGO_A})")
        await self.tocar(f"paso:{campana}:1:bienvenida:o1")
        assert ENLACE in await self.tocar(f"paso:{campana}:1:condiciones:o1")


@pytest.fixture
def chat(almacen, cuenta):
    return Chat(almacen, cuenta)


@pytest.mark.parametrize("tipo,mime", [("image", "image/jpeg"), ("document", "application/pdf")])
async def test_la_captura_despues_del_enlace_dice_que_se_esta_confirmando(chat, tipo, mime):
    await chat.recibir_enlace()
    assert await chat.adjuntar(tipo, mime) == CONFIRMANDO
    assert chat.atencion() == "PENDIENTE_HUMANO"


async def test_ya_pague_por_escrito_tambien_y_pasa_a_una_persona(chat):
    await chat.recibir_enlace()
    assert await chat.decir("Ya pagué") == CONFIRMANDO_SIN_CAPTURA
    assert chat.atencion() == "PENDIENTE_HUMANO"


async def test_quien_paga_en_la_landing_y_escribe_directo_tambien(chat):
    chat.mundo.campana(definicion=pagada(), acceso="PAGO", precio="29.00", enlace_pago=ENLACE)
    assert await chat.decir("Hola, ya yapeé los S/ 29. Aquí va mi captura.") == CONFIRMANDO_SIN_CAPTURA


async def test_sin_metodos_publicados_la_ayuda_con_el_pago_pasa_a_una_persona(chat):
    chat.mundo.campana(definicion=pagada(), acceso="PAGO", precio="29.00", enlace_pago=ENLACE)
    texto = (
        "Hola, necesito ayuda con el pago de la masterclass del Alquimista del 19 y 20 de diciembre (S/ 29)."
    )
    assert await chat.decir(texto) == PERSONA
    assert chat.atencion() == "PENDIENTE_HUMANO"


async def test_una_imagen_sin_relacion_con_un_pago_sigue_como_siempre(chat):
    chat.mundo.campana(definicion=pagada(), acceso="PAGO", precio="29.00", enlace_pago=ENLACE)
    assert await chat.adjuntar() == ADJUNTO_DERIVADO


async def test_un_evento_gratuito_no_cambia(chat):
    chat.mundo.campana(definicion=gratuita())
    await chat.decir(f"Hola (c:{CODIGO_A})")
    assert await chat.adjuntar() == ADJUNTO_DERIVADO


async def test_ya_pague_sin_nada_de_pago_publicado_sigue_como_siempre(chat):
    chat.mundo.campana(definicion=gratuita())
    assert await chat.decir("Ya pagué") not in (CONFIRMANDO, CONFIRMANDO_SIN_CAPTURA)


async def test_un_video_no_es_una_captura(chat):
    await chat.recibir_enlace()
    assert await chat.adjuntar("video", "video/mp4") == ADJUNTO_DERIVADO


@pytest.mark.parametrize("motivo", ["pago_captura_externa", "pago_avisado", "pago_ayuda"])
def test_el_equipo_ve_que_es_un_pago(motivo):
    assert clasificar(motivo) == "pago"
