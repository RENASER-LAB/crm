"""Spec 046: quien escribe BAJA recibe UN solo mensaje («Listo ✅ No te volveremos a escribir.») y después
nada más, nunca. Va como respuesta dentro de la ventana de 24 h y es idempotente."""

from datetime import timedelta

from conftest import entrada

from renaser_conversacion.dominio.modelos import Entrada, ahora, nuevo_id
from renaser_conversacion.dominio.politica import CONFIRMACION_BAJA
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.envios import Despachador

TELEFONO = "51999999001"


def despachar(almacen):
    canal = MetaFake()
    while Despachador(almacen, canal).una_vez():
        pass
    return canal


def envios(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM envio ORDER BY created_at").fetchall()


def textos_enviados(canal):
    return [e["body"] for e in canal.enviados.values()]


def test_la_baja_recibe_una_sola_confirmacion_dentro_de_la_ventana(almacen, cuenta):
    almacen.ingresar([entrada("m1", "BAJA")])
    [envio] = envios(almacen)
    assert (envio["origen"], envio["contenido"]) == ("BAJA", {"type": "text", "body": CONFIRMACION_BAJA})
    canal = despachar(almacen)
    assert textos_enviados(canal) == [CONFIRMACION_BAJA]
    assert {e["estado"] for e in envios(almacen)} == {"ACEPTADO"}


def test_escribir_baja_otra_vez_o_repetir_el_webhook_no_manda_otra(almacen, cuenta):
    baja = entrada("m1", "BAJA")
    almacen.ingresar([baja])
    # El mismo webhook, repetido: el mismo objeto. Armarlo otra vez toma la hora de ese momento y, si cambia
    # el segundo, ya no es el mismo mensaje (falló así en el despliegue del 16/12).
    almacen.ingresar([baja])
    almacen.ingresar([entrada("m2", "baja por favor")])
    almacen.ingresar([entrada("m3", "stop")])
    assert len(envios(almacen)) == 1
    assert textos_enviados(despachar(almacen)) == [CONFIRMACION_BAJA]


def test_fuera_de_la_ventana_no_sale_nada(almacen, cuenta):
    vieja = entrada("m1", "BAJA").model_copy(update={"timestamp": ahora() - timedelta(hours=30)})
    almacen.ingresar([vieja])
    assert envios(almacen) == []
    with almacen.conexion() as conn:
        assert conn.execute("SELECT 1 FROM supresion").fetchone()  # la baja sí se registra


def test_despues_de_la_confirmacion_ningun_mensaje_nuevo_sale(almacen, cuenta):
    almacen.ingresar([entrada("m1", "BAJA")])
    despachar(almacen)
    almacen.ingresar([entrada("m2", "hola, ¿qué eventos hay?")])
    assert len(envios(almacen)) == 1
    assert textos_enviados(despachar(almacen)) == []


def test_dejar_de_recibir_de_la_lista_de_postulantes_tambien_se_confirma_una_vez(almacen, cuenta):
    toque = Entrada(
        cuenta_externa="111",
        provider_message_id="lista1",
        remitente=TELEFONO,
        tipo="interactive",
        texto="🔕 Dejar de recibir",
        timestamp=ahora().replace(microsecond=0),
        contenido={
            "interactive": {
                "type": "list_reply",
                "list_reply": {"id": "postulante:baja", "title": "🔕 Dejar de recibir"},
            }
        },
    )
    almacen.ingresar([toque])
    almacen.ingresar([entrada("m2", "BAJA")])
    assert textos_enviados(despachar(almacen)) == [CONFIRMACION_BAJA]


def test_un_numero_que_no_es_del_bot_no_confirma(almacen):
    almacen.crear_cuenta("renaser-demo", "111", "SOMBRA")
    almacen.ingresar([entrada("m1", "BAJA")])
    assert envios(almacen) == []


def test_darse_de_alta_de_nuevo_y_volver_a_pedir_la_baja_confirma_otra_vez(almacen, cuenta):
    almacen.ingresar([entrada("m1", "BAJA")])
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO supresion_alta(id,ambito,interlocutor,motivo_baja,procedencia_baja,baja_at,
            motivo_alta) SELECT %s,ambito,interlocutor,motivo,procedencia,created_at,
            'ESCRIBIO_DE_NUEVO' FROM supresion""",
            (nuevo_id(),),
        )
        conn.execute("DELETE FROM supresion")
    almacen.ingresar([entrada("m2", "hola")])
    almacen.ingresar([entrada("m3", "BAJA")])
    assert len([e for e in envios(almacen) if e["origen"] == "BAJA"]) == 2
