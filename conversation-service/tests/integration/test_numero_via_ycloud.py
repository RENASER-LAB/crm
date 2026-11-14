"""Cada número sale por su intermediario: el despachador pasa la `via` de la cuenta al canal."""

from conftest import entrada

from renaser_conversacion.dominio.modelos import Propuesta, nuevo_id
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.infraestructura.ycloud import SelectorWhatsApp
from renaser_conversacion.workers.cola import Cola
from renaser_conversacion.workers.envios import Despachador


class Anota(MetaFake):
    def __init__(self, nombre, vias):
        super().__init__()
        self.nombre, self.vias = nombre, vias

    def enviar(self, envio: dict) -> str:
        self.vias.append((self.nombre, envio["cuenta_externa"], envio["via"]))
        return super().enviar(envio)


def contestar(almacen, cuenta_externa):
    almacen.ingresar([entrada(f"m-{cuenta_externa}-{nuevo_id()}", "hola", cuenta_externa=cuenta_externa)])
    cola = Cola(almacen)
    turno = cola.tomar()
    assert turno is not None
    assert cola.completar(turno, Propuesta(respuesta="demo"), "fake")


def poner_via(almacen, cuenta, via):
    with almacen.conexion() as conn:
        conn.execute("UPDATE cuenta_canal SET via=%s,revision=revision+1 WHERE id=%s", (via, cuenta["id"]))


def test_el_despachador_envia_por_la_via_de_cada_cuenta(almacen, cuenta):
    ycloud = almacen.crear_cuenta(cuenta["ambito"], "51969485100", "NUEVO")
    poner_via(almacen, ycloud, "ycloud")
    contestar(almacen, "111")
    contestar(almacen, "51969485100")
    vias = []
    selector = SelectorWhatsApp(Anota("meta", vias), Anota("ycloud", vias))
    despachador = Despachador(almacen, selector)
    assert despachador.una_vez() and despachador.una_vez()
    assert sorted(vias) == [("meta", "111", "meta"), ("ycloud", "51969485100", "ycloud")]
    with almacen.conexion() as conn:
        assert [f["estado"] for f in conn.execute("SELECT estado FROM envio").fetchall()] == ["ACEPTADO"] * 2


def test_cuenta_ycloud_sin_canal_ycloud_queda_rechazada_y_no_sale_por_meta(almacen, cuenta):
    ycloud = almacen.crear_cuenta(cuenta["ambito"], "51969485100", "NUEVO")
    poner_via(almacen, ycloud, "ycloud")
    contestar(almacen, "51969485100")
    vias = []
    despachador = Despachador(almacen, SelectorWhatsApp(Anota("meta", vias), None))
    assert despachador.una_vez()
    assert vias == []
    with almacen.conexion() as conn:
        envio = conn.execute("SELECT estado,motivo FROM envio").fetchone()
    assert (envio["estado"], envio["motivo"]) == ("RECHAZADO", "ycloud_no_configurado")
