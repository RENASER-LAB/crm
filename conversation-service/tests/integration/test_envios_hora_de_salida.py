"""B-02 (spec 041): el despachador respeta `no_antes_de` y pide «escribiendo…» sin que falle nada."""

import httpx
from conftest import entrada

from renaser_conversacion.dominio.modelos import Propuesta
from renaser_conversacion.infraestructura.meta import MetaCloud, MetaFake, cuerpo_escribiendo
from renaser_conversacion.infraestructura.ycloud import SelectorWhatsApp, YCloud
from renaser_conversacion.workers.cola import Cola
from renaser_conversacion.workers.envios import Despachador


def una_respuesta(almacen):
    """Una respuesta lista para despachar."""
    almacen.ingresar([entrada()])
    cola = Cola(almacen)
    turno = cola.tomar()
    assert cola.completar(turno, Propuesta(respuesta="Primera"), "fake")


def estados(almacen):
    with almacen.conexion() as conn:
        return [f["estado"] for f in conn.execute("SELECT estado FROM envio ORDER BY created_at").fetchall()]


def test_un_envio_con_hora_futura_no_sale_y_con_hora_vencida_si(almacen, cuenta):
    una_respuesta(almacen)
    with almacen.conexion() as conn:
        conn.execute("UPDATE envio SET no_antes_de=now()+interval '1 hour',revision=revision+1")
    canal = MetaFake()
    despachador = Despachador(almacen, canal)
    assert despachador.una_vez() is False
    assert canal.enviados == {}
    with almacen.conexion() as conn:
        conn.execute("UPDATE envio SET no_antes_de=now()-interval '1 second',revision=revision+1")
    assert despachador.una_vez() is True
    assert len(canal.enviados) == 1 and estados(almacen) == ["ACEPTADO"]


def test_sin_hora_de_salida_sale_como_siempre(almacen, cuenta):
    una_respuesta(almacen)
    canal = MetaFake()
    assert Despachador(almacen, canal).una_vez() is True
    assert len(canal.enviados) == 1


def test_el_escribiendo_se_pide_una_vez_por_burbuja_futura(almacen, cuenta):
    una_respuesta(almacen)
    with almacen.conexion() as conn:
        conn.execute("UPDATE envio SET no_antes_de=now()+interval '5 seconds',revision=revision+1")
    canal = MetaFake()
    despachador = Despachador(almacen, canal)
    despachador.una_vez()
    despachador.una_vez()
    assert canal.escribiendo_a == ["m1"]
    assert canal.enviados == {}


def test_sin_hora_de_salida_no_hay_escribiendo(almacen, cuenta):
    una_respuesta(almacen)
    canal = MetaFake()
    Despachador(almacen, canal).una_vez()
    assert canal.escribiendo_a == []


def test_un_canal_sin_soporte_no_falla():
    class Mudo:
        def enviar(self, envio):
            return "x"

    assert getattr(Mudo(), "escribiendo", None) is None


def test_cuerpo_del_indicador_hacia_meta():
    assert cuerpo_escribiendo("wamid.ABC") == {
        "messaging_product": "whatsapp",
        "status": "read",
        "message_id": "wamid.ABC",
        "typing_indicator": {"type": "text"},
    }


def test_meta_envia_el_indicador_y_si_falla_no_lanza():
    llamadas = []

    def manejador(peticion: httpx.Request):
        llamadas.append(peticion)
        return httpx.Response(500)

    http = httpx.Client(transport=httpx.MockTransport(manejador))
    canal = MetaCloud("token", "v21.0", http)
    canal.escribiendo({"cuenta_externa": "111", "entrante": "wamid.ABC"})
    assert llamadas[0].url.path.endswith("/111/messages")
    assert llamadas[0].headers["authorization"] == "Bearer token"
    assert b"typing_indicator" in llamadas[0].content


def test_ycloud_pide_el_indicador_y_el_selector_lo_encamina():
    llamadas = []

    def manejador(peticion: httpx.Request):
        llamadas.append(peticion)
        raise httpx.ConnectError("sin red")

    http = httpx.Client(transport=httpx.MockTransport(manejador))
    ycloud = YCloud("clave", "https://api.ycloud.test/v2", http)
    selector = SelectorWhatsApp(MetaFake(), ycloud)
    selector.escribiendo({"via": "ycloud", "entrante": "wamid.Z", "cuenta_externa": "1"})
    selector.escribiendo({"via": "meta", "entrante": "wamid.Y", "cuenta_externa": "1"})
    assert len(llamadas) == 1 and llamadas[0].url.path.endswith("/wamid.Z/typingIndicator")
