"""Spec 053: un envío del que no se sabe si salió, y «Seguir sin esperar»."""

from datetime import datetime, timedelta

from conftest import entrada
from fastapi.testclient import TestClient
from test_api_conversaciones import cargar, cliente, operador, tomar  # noqa: F401
from test_archivos_del_chat import contenido, mandar, pedido, preparar
from test_cola_de_archivos import como_quedaron, despachar_todo, encolar, foto, sql, texto

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.modelos import Propuesta, ahora, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.cola import Cola
from renaser_conversacion.workers.envios import Despachador
from renaser_conversacion.workers.retencion import Retencion


class Cortado(MetaFake):
    """La conexión se corta después de pedirlo: no se sabe si salió."""

    pedidos = 0

    def enviar(self, envio):
        self.pedidos += 1
        raise TimeoutError


def mensajes(cliente, c):  # noqa: F811
    return cliente.get(f"/v1/conversaciones/{c['id']}/mensajes").json()["items"]


def dudar(almacen, cliente, telefono="51999999001"):  # noqa: F811
    c, t = preparar(almacen, cliente, telefono)
    archivo = nuevo_id()
    encolar(cliente, c, t, contenido(archivo, caption="foto"))
    canal = Cortado()
    assert Despachador(almacen, canal, archivos=True).una_vez()
    return c, t, mensajes(cliente, c)[-1]["message_id"], archivo, canal


def envejecer(almacen, segundos=121):
    sql(almacen, "UPDATE envio SET lease_until=now()-%s*interval '1 second',revision=revision+1", segundos)


def seguir(quien, c, mensaje_id, **cuerpo):
    return quien.post(f"/v1/conversaciones/{c['id']}/mensajes/{mensaje_id}/seguir", json=cuerpo)


def devolver(almacen, cliente, c):  # noqa: F811
    with almacen.conexion() as conn:
        revision = conn.execute("SELECT revision FROM conversacion WHERE id=%s", (c["id"],)).fetchone()
    return cliente.post(
        f"/v1/conversaciones/{c['id']}/atencion",
        json={"action": "DEVOLVER", "expected_revision": revision["revision"]},
        headers={"Idempotency-Key": str(nuevo_id())},
    )


def auditadas(almacen):
    with almacen.conexion() as conn:
        return conn.execute(
            "SELECT * FROM auditoria WHERE accion='mensaje:seguir_sin_esperar' ORDER BY created_at"
        ).fetchall()


def acuse(almacen, estado="delivered"):
    with almacen.conexion() as conn:
        envio = conn.execute(
            "SELECT id FROM envio WHERE contenido ? 'archivo_id' ORDER BY created_at LIMIT 1"
        ).fetchone()
    almacen.ingresar(
        [],
        [
            {
                "cuenta_externa": "111",
                "provider_id": "wamid.tarde",
                "estado": estado,
                "timestamp": ahora(),
                "payload": {"biz_opaque_callback_data": str(envio["id"])},
            }
        ],
    )


def test_libera_la_cola_sin_repetir_nada_y_el_aviso_tardio_corrige(almacen, cuenta, cliente, operador):  # noqa: F811
    c, t, mensaje_id, archivo, canal = dudar(almacen, cliente)
    encolar(cliente, c, t, texto("uno"), foto("dos"))
    dudoso = mensajes(cliente, c)[1]
    assert dudoso["execution"] == "INCIERTO"
    assert ahora() - datetime.fromisoformat(dudoso["dudoso_desde"]) < timedelta(seconds=30)
    # Mientras tanto nada sale, no se devuelve al bot y todavía es pronto para seguir.
    assert despachar_todo(almacen) == []
    assert devolver(almacen, cliente, c).json()["code"] == "despacho_pendiente"
    pronto = seguir(cliente, c, mensaje_id)
    assert (pronto.status_code, pronto.json()["code"]) == (409, "envio_reciente")
    envejecer(almacen, 110)
    assert seguir(cliente, c, mensaje_id).json()["code"] == "envio_reciente"
    envejecer(almacen)
    r = seguir(cliente, c, mensaje_id)
    assert r.status_code == 200, r.text
    assert (r.json()["execution"], r.json()["reason"]) == ("INCIERTO", "seguir_sin_esperar")
    assert seguir(cliente, c, mensaje_id).json() == r.json()
    una = auditadas(almacen)
    assert len(una) == 1 and una[0]["actor"] == str(operador["id"])
    assert una[0]["datos"]["message_id"] == mensaje_id
    assert una[0]["datos"]["motivo_anterior"] == "resultado_externo_desconocido"
    # Sigue sin saberse si llegó, pero ya no frena; y ese archivo no se puede volver a mandar.
    visto = mensajes(cliente, c)[1]
    assert (visto["execution"], visto["dudoso_desde"]) == ("INCIERTO", None)
    assert (
        mandar(cliente, c, pedido(cliente, c, t, contenido(archivo))).json()["code"] == "archivo_ya_enviado"
    )
    assert despachar_todo(almacen) == ["uno", "dos"]
    assert canal.pedidos == 1 and como_quedaron(almacen)["foto"] == "seguir_sin_esperar"
    assert devolver(almacen, cliente, c).json()["state"] == "AUTOMATICA"
    # Llega el aviso de WhatsApp: el mensaje queda como entregado.
    acuse(almacen)
    visto = mensajes(cliente, c)[1]
    assert (visto["execution"], visto["delivery"]) == ("ACEPTADO", "delivered")
    assert como_quedaron(almacen)["foto"] == "conciliado_por_acuse"


def test_los_dos_minutos_cuentan_desde_que_no_se_supo_no_desde_que_se_escribio(almacen, cuenta, cliente):  # noqa: F811
    c, t = preparar(almacen, cliente)
    encolar(cliente, c, t, foto("foto"))
    # Esperó 10 minutos en la cola antes de salir.
    sql(almacen, "UPDATE envio SET created_at=now()-interval '10 minutes',revision=revision+1")
    assert Despachador(almacen, Cortado(), archivos=True).una_vez()
    dudoso = mensajes(cliente, c)[-1]
    assert abs(ahora() - datetime.fromisoformat(dudoso["dudoso_desde"])) < timedelta(seconds=30)
    r = seguir(cliente, c, dudoso["message_id"])
    assert (r.status_code, r.json()["code"]) == (409, "envio_reciente")


def test_si_la_persona_escribe_en_la_duda_sale_todo_lo_que_esperaba(almacen, cuenta, cliente):  # noqa: F811
    """También con un texto en duda, y si escribe justo después de pulsar «Seguir sin esperar»."""
    c, t = preparar(almacen, cliente)
    encolar(cliente, c, t, texto("dudoso"), texto("uno"), texto("dos"))
    assert Despachador(almacen, Cortado(), archivos=False).una_vez()
    almacen.ingresar([entrada("e1", "¿hola?")])
    envejecer(almacen)
    assert seguir(cliente, c, mensajes(cliente, c)[1]["message_id"]).status_code == 200
    almacen.ingresar([entrada("e2", "¿sigues?")])
    assert despachar_todo(almacen) == ["uno", "dos"]
    # Lo que se escribe después de soltarlo ya no tiene nada que lo haga esperar: como siempre.
    with almacen.conexion() as conn:
        c = conn.execute("SELECT * FROM conversacion").fetchone()
    encolar(cliente, c, tomar(cliente, c), texto("tres"))
    almacen.ingresar([entrada("e3", "gracias")])
    assert despachar_todo(almacen) == []
    assert como_quedaron(almacen)["tres"] == "revision_obsoleta"


def test_si_el_aviso_llego_antes_no_hay_nada_que_hacer(almacen, cuenta, cliente):  # noqa: F811
    c, _, mensaje_id, _, _ = dudar(almacen, cliente)
    envejecer(almacen)
    acuse(almacen, "sent")
    r = seguir(cliente, c, mensaje_id)
    assert r.status_code == 200 and r.json()["execution"] == "ACEPTADO"
    assert not auditadas(almacen)


def test_una_reserva_vencida_tambien_se_puede_soltar(almacen, cuenta, cliente):  # noqa: F811
    c, t = preparar(almacen, cliente)
    encolar(cliente, c, t, foto("foto"), texto("detrás"))
    mensaje_id = mensajes(cliente, c)[1]["message_id"]
    pendiente = seguir(cliente, c, mensaje_id)
    assert (pendiente.status_code, pendiente.json()["code"]) == (409, "envio_reciente")
    sql(
        almacen,
        """UPDATE envio SET estado='DESPACHANDO',lease_until=now()-interval '3 minutes',revision=2
        WHERE contenido ? 'archivo_id'""",
    )
    assert despachar_todo(almacen) == []  # el barrido lo da por dudoso y frena lo demás
    assert seguir(cliente, c, mensaje_id).status_code == 200
    assert despachar_todo(almacen) == ["detrás"]


def test_no_vale_para_lo_del_bot_ni_para_un_mensaje_de_otro_chat(almacen, cuenta, cliente):  # noqa: F811
    c = cargar(almacen)
    turno = Cola(almacen).tomar()
    Cola(almacen).completar(turno, Propuesta(respuesta="Del bot"), "fake")
    sql(almacen, "UPDATE envio SET estado='INCIERTO',lease_until=now()-interval '1 hour',revision=2")
    with almacen.conexion() as conn:
        c = conn.execute("SELECT * FROM conversacion").fetchone()
    r = cliente.post(
        f"/v1/conversaciones/{c['id']}/atencion",
        json={"action": "TOMAR", "expected_revision": c["revision"]},
        headers={"Idempotency-Key": str(nuevo_id())},
    )
    assert r.json()["state"] == "PENDIENTE_HUMANO"
    del_bot = mensajes(cliente, c)[-1]
    assert del_bot["execution"] == "INCIERTO" and del_bot["dudoso_desde"] is None
    r = seguir(cliente, c, del_bot["message_id"])
    assert (r.status_code, r.json()["code"]) == (409, "envio_no_manual")
    otro, _, ajeno, _, _ = dudar(almacen, cliente, "51999999002")
    envejecer(almacen)
    assert seguir(cliente, c, ajeno).status_code == 404
    assert como_quedaron(almacen) == {
        "Del bot": "INCIERTO",
        "foto": "resultado_externo_desconocido",
    }


def test_solo_quien_atiende_el_chat(almacen, cuenta, cliente, operador):  # noqa: F811
    c, _, mensaje_id, _, _ = dudar(almacen, cliente)
    envejecer(almacen)
    aut = Autenticacion(almacen)
    otra = aut.alta_operador(
        cuenta["ambito"], "otra", "solo-pruebas-12345678", ["chat:read", "chat:send"], [cuenta["id"]]
    )
    assert seguir(cliente, c, mensaje_id, operador_id=str(otra["id"])).json()["code"] == "responsable_ajeno"
    app = crear_app(almacen.settings, almacen)
    with TestClient(app) as crm, TestClient(app) as mirona:
        crm.headers["Authorization"] = "Bearer " + aut.alta_servicio(
            cuenta["ambito"], ["chat:read", "chat:send"], [cuenta["id"]]
        )
        mirona.headers["Authorization"] = "Bearer " + aut.alta_servicio(
            cuenta["ambito"], ["chat:read"], [cuenta["id"]]
        )
        assert seguir(crm, c, mensaje_id).json()["code"] == "responsable_requerido"
        r = seguir(crm, c, mensaje_id, operador_id=str(otra["id"]))
        assert (r.status_code, r.json()["code"]) == (403, "responsable_ajeno")
        r = seguir(mirona, c, mensaje_id, operador_id=str(operador["id"]))
        assert (r.status_code, r.json()["code"]) == (403, "fuera_de_ambito")
        sql(almacen, "UPDATE conversacion SET operador_id=NULL,revision=revision")
        r = seguir(crm, c, mensaje_id, operador_id=str(operador["id"]))
        assert r.json()["code"] == "operador_no_responsable"
        assert not auditadas(almacen)
        sql(almacen, "UPDATE conversacion SET operador_id=%s,revision=revision", operador["id"])
        assert seguir(crm, c, mensaje_id, operador_id=str(operador["id"])).status_code == 200
    assert auditadas(almacen)[0]["datos"]["operador_id"] == str(operador["id"])


def test_el_bot_vuelve_a_contestar_y_la_limpieza_no_se_traba(almacen, cuenta, cliente):  # noqa: F811
    c, _, mensaje_id, _, _ = dudar(almacen, cliente)
    envejecer(almacen)
    assert seguir(cliente, c, mensaje_id).status_code == 200
    assert devolver(almacen, cliente, c).status_code == 200
    almacen.ingresar([entrada("m-nuevo", "¿Sigues ahí?")])
    cola = Cola(almacen)
    assert cola.completar(cola.tomar(), Propuesta(respuesta="Aquí estoy"), "fake")
    assert despachar_todo(almacen) == ["Aquí estoy"]
    almacen.settings.retencion_historial_dias = 30
    viejo = ahora() - timedelta(days=60)
    sql(almacen, "UPDATE mensaje SET occurred_at=%s", viejo)
    sql(almacen, "UPDATE conversacion SET created_at=%s,revision=revision+1", viejo)
    assert Retencion(almacen).purgar_retencion() == 1
