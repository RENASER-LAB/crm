"""Spec 053: un archivo del chat sale una sola vez, a su chat, y no frena a nadie."""

import asyncio
import threading
from datetime import timedelta

import pytest
from fastapi.testclient import TestClient
from test_api_conversaciones import cargar, cliente, operador, solicitud, tomar  # noqa: F401

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.modelos import nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.meta import MetaFake, RechazoCanal
from renaser_conversacion.workers.envios import Despachador
from renaser_conversacion.workers.main import despachar_archivos
from renaser_conversacion.workers.retencion import Retencion


def contenido(archivo_id, **extra):
    return {
        "type": "media",
        "kind": "image",
        "link": f"https://crm.example.pe/archivos/chat/{archivo_id}?exp=1&firma=ab",
        "archivo_id": str(archivo_id),
    } | extra


def preparar(almacen, cliente, telefono="51999999001"):  # noqa: F811
    c = cargar(almacen, "m-" + telefono, telefono)
    return c, tomar(cliente, c)


def mandar(cliente, c, cuerpo, clave=None):  # noqa: F811
    return cliente.post(
        f"/v1/conversaciones/{c['id']}/mensajes",
        json=cuerpo,
        headers={"Idempotency-Key": clave or str(nuevo_id())},
    )


def pedido(cliente, c, t, cont):  # noqa: F811
    actual = cliente.get("/v1/conversaciones", params={"account_id": str(c["cuenta_id"])}).json()["items"]
    revision = next(x["revision"] for x in actual if x["conversation_id"] == str(c["id"]))
    return solicitud(c, t) | {"content": cont, "expected_revision": revision}


def envios(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM envio ORDER BY created_at").fetchall()


def test_el_mismo_archivo_no_sale_dos_veces_ni_con_otra_clave(almacen, cuenta, cliente):  # noqa: F811
    c, t = preparar(almacen, cliente)
    archivo = nuevo_id()
    cuerpo, clave = pedido(cliente, c, t, contenido(archivo)), str(nuevo_id())
    primero = mandar(cliente, c, cuerpo, clave)
    assert primero.status_code == 202, primero.text
    assert mandar(cliente, c, cuerpo, clave).json() == primero.json()
    otra = mandar(cliente, c, pedido(cliente, c, t, contenido(archivo)))
    assert otra.status_code == 409 and otra.json()["code"] == "archivo_ya_enviado"
    canal = MetaFake()
    assert Despachador(almacen, canal, archivos=True).una_vez()
    assert len(canal.enviados) == 1 and len(envios(almacen)) == 1
    # Ya aceptado por WhatsApp, tampoco.
    assert mandar(cliente, c, pedido(cliente, c, t, contenido(archivo))).status_code == 409


def test_un_sticker_sale_una_vez_por_la_fila_de_archivos_y_en_orden(almacen, cuenta, cliente):  # noqa: F811
    """Un sticker es un archivo más: misma fila, mismo orden y las mismas garantías."""
    c, t = preparar(almacen, cliente)
    sticker = contenido(nuevo_id(), kind="sticker")
    cuerpo, clave = pedido(cliente, c, t, sticker), str(nuevo_id())
    assert mandar(cliente, c, cuerpo, clave).status_code == 202
    assert mandar(cliente, c, cuerpo, clave).status_code == 202
    assert mandar(cliente, c, pedido(cliente, c, t, sticker)).json()["code"] == "archivo_ya_enviado"
    assert mandar(cliente, c, pedido(cliente, c, t, {"type": "text", "body": "después"})).status_code == 202
    canal = MetaFake()
    normal, archivos = (Despachador(almacen, canal, archivos=cual) for cual in (False, True))
    assert not normal.una_vez()
    assert archivos.una_vez() and normal.una_vez()
    assert not archivos.una_vez()
    assert [x.get("kind", x["type"]) for x in canal.enviados.values()] == ["sticker", "text"]


@pytest.mark.parametrize("cambio", [{"archivo_id": None}, {"caption": "hola"}, {"filename": "s.webp"}])
def test_un_sticker_mal_armado_no_entra_en_la_cola(almacen, cuenta, cliente, cambio):  # noqa: F811
    c, t = preparar(almacen, cliente)
    r = mandar(cliente, c, pedido(cliente, c, t, contenido(nuevo_id(), kind="sticker") | cambio))
    assert r.status_code == 422 and r.json()["code"] == "peticion_invalida"
    assert not envios(almacen)


def test_incierto_no_se_repite_y_rechazado_o_no_entregado_si(almacen, cuenta, cliente):  # noqa: F811
    c, t = preparar(almacen, cliente)
    archivo = nuevo_id()
    assert mandar(cliente, c, pedido(cliente, c, t, contenido(archivo))).status_code == 202

    def poner(estado, delivery=None):
        with almacen.conexion() as conn:
            conn.execute("UPDATE envio SET estado=%s,delivery=%s,revision=revision+1", (estado, delivery))

    poner("INCIERTO")
    assert mandar(cliente, c, pedido(cliente, c, t, contenido(archivo))).status_code == 409
    poner("RECHAZADO")
    assert mandar(cliente, c, pedido(cliente, c, t, contenido(archivo))).status_code == 202
    poner("ACEPTADO", "failed")
    assert mandar(cliente, c, pedido(cliente, c, t, contenido(archivo))).status_code == 202


def test_permiso_segun_ventana_baja_y_red(almacen, cuenta, cliente, operador):  # noqa: F811
    c, _ = preparar(almacen, cliente)
    url = f"/v1/conversaciones/{c['id']}/archivos"
    r = cliente.get(url).json()
    assert r["permitido"] is True and r["motivo"] is None and r["window_until"]
    # Así sabe el CRM que este bot ya manda stickers: el anterior no trae la lista.
    assert "sticker" in r["clases"]
    with almacen.conexion() as conn:
        conn.execute("UPDATE conversacion SET ultima_entrada=now()-interval '25 hours',revision=revision+1")
    assert cliente.get(url).json()["motivo"] == "ventana_cerrada"
    with almacen.conexion() as conn:
        conn.execute("UPDATE conversacion SET ultima_entrada=now(),revision=revision+1")
        conn.execute(
            "INSERT INTO supresion(id,ambito,interlocutor,motivo,procedencia) VALUES(%s,%s,%s,'BAJA','chat')",
            (nuevo_id(), cuenta["ambito"], "51999999001"),
        )
    assert cliente.get(url).json()["motivo"] == "baja_vigente"
    with almacen.conexion() as conn:
        conn.execute("UPDATE cuenta_canal SET proveedor='instagram',revision=revision+1")
    r = cliente.get(url).json()
    assert (r["permitido"], r["motivo"]) == (False, "solo_whatsapp")
    assert cliente.get(f"/v1/conversaciones/{nuevo_id()}/archivos").status_code == 404


def test_un_canal_lento_no_queda_fallido_ni_frena_al_resto(almacen, cuenta, cliente):  # noqa: F811
    lento, t = preparar(almacen, cliente)
    otro, u = preparar(almacen, cliente, "51999999002")
    assert mandar(cliente, lento, pedido(cliente, lento, t, contenido(nuevo_id()))).status_code == 202
    assert mandar(cliente, otro, solicitud(otro, u, "Hola")).status_code == 202
    dentro, sigue = threading.Event(), threading.Event()

    class Lento(MetaFake):
        def enviar(self, envio):
            dentro.set()
            assert sigue.wait(20)
            return super().enviar(envio)

    canal, normal = Lento(), MetaFake()
    fila = threading.Thread(target=Despachador(almacen, canal, archivos=True).una_vez)
    fila.start()
    try:
        assert dentro.wait(20)
        # Mientras Meta baja el archivo, el otro chat recibe su mensaje.
        assert Despachador(almacen, normal, archivos=False).una_vez()
        assert [x["type"] for x in normal.enviados.values()] == ["text"]
        with almacen.conexion() as conn:
            fila_db = conn.execute(
                """SELECT estado,lease_until-now() AS queda FROM envio WHERE conversacion_id=%s""",
                (lento["id"],),
            ).fetchone()
        # La reserva cubre la espera entera: el barrido no lo da por perdido.
        assert fila_db["estado"] == "DESPACHANDO" and fila_db["queda"] > timedelta(seconds=75)
        # Y nadie más lo toma mientras tanto.
        assert not Despachador(almacen, normal, archivos=True).una_vez()
    finally:
        sigue.set()
        fila.join()
    assert {e["estado"] for e in envios(almacen)} == {"ACEPTADO"}
    assert len(canal.enviados) == 1


def test_en_un_chat_lo_que_se_mando_antes_sale_antes(almacen, cuenta, cliente):  # noqa: F811
    c, t = preparar(almacen, cliente)
    foto = contenido(nuevo_id())
    for cont in (
        {"type": "text", "body": "uno"},
        foto,
        {"type": "text", "body": "dos"},
    ):
        assert mandar(cliente, c, pedido(cliente, c, t, cont)).status_code == 202
    salieron = []

    class Canal(MetaFake):
        def enviar(self, envio):
            salieron.append(envio["contenido"].get("body", "foto"))
            return super().enviar(envio)

    archivos = Despachador(almacen, Canal(), archivos=True)
    resto = Despachador(almacen, Canal(), archivos=False)
    assert not archivos.una_vez()  # el texto va primero
    assert resto.una_vez()
    assert not resto.una_vez()  # el segundo texto espera a la foto
    assert archivos.una_vez()
    assert resto.una_vez()
    assert salieron == ["uno", "foto", "dos"]
    assert not archivos.una_vez() and not resto.una_vez()


def test_si_el_canal_rechaza_el_archivo_no_salio(almacen, cuenta, cliente):  # noqa: F811
    c, t = preparar(almacen, cliente)
    mandar(cliente, c, pedido(cliente, c, t, contenido(nuevo_id())))

    class Rechaza(MetaFake):
        def enviar(self, envio):
            raise RechazoCanal("tipo_no_soportado")

    Despachador(almacen, Rechaza(), archivos=True).una_vez()
    assert (envios(almacen)[0]["estado"], envios(almacen)[0]["motivo"]) == ("RECHAZADO", "tipo_no_soportado")


def test_la_fila_de_archivos_del_worker_despacha_y_sobrevive_a_un_fallo(almacen, cuenta, cliente):  # noqa: F811
    c, t = preparar(almacen, cliente)
    mandar(cliente, c, pedido(cliente, c, t, contenido(nuevo_id())))
    canal = MetaFake()
    despachador = Despachador(almacen, canal, archivos=True)
    bueno, fallos = despachador.una_vez, []

    def con_un_fallo():
        if not fallos:
            fallos.append(1)
            raise RuntimeError("base caída un momento")
        return bueno()

    despachador.una_vez = con_un_fallo

    async def correr():
        tarea = asyncio.create_task(despachar_archivos(almacen, despachador))
        for _ in range(100):
            await asyncio.sleep(0.05)
            if canal.enviados:
                break
        tarea.cancel()

    asyncio.run(correr())
    assert fallos and len(canal.enviados) == 1


def test_vigentes_deja_fuera_solo_lo_borrado(almacen, cuenta):
    c = cargar(almacen, "v1", "51999999001")
    d = cargar(almacen, "v2", "51999999002")
    # Aunque la credencial no vea esa cuenta: no verla no es que se haya borrado.
    otra = almacen.crear_cuenta(cuenta["ambito"], "222", "NUEVO")
    sin_cuentas = Autenticacion(almacen).alta_servicio(cuenta["ambito"], ["chat:read"], [otra["id"]])
    sin_permiso = Autenticacion(almacen).alta_servicio(cuenta["ambito"], ["channel:send"], [cuenta["id"]])
    cuerpo = {"ids": [str(c["id"]), str(d["id"]), str(nuevo_id())]}
    with TestClient(crear_app(almacen.settings, almacen)) as api:

        def preguntar(token):
            cabecera = {"Authorization": "Bearer " + token}
            return api.post("/v1/conversaciones/vigentes", json=cuerpo, headers=cabecera)

        assert set(preguntar(sin_cuentas).json()["vigentes"]) == {str(c["id"]), str(d["id"])}
        assert preguntar(sin_permiso).status_code == 403
        assert api.post("/v1/conversaciones/vigentes", json=cuerpo).status_code == 401
        Retencion(almacen).eliminar_sujeto(cuenta["ambito"], "51999999001", "administradora")
        assert preguntar(sin_cuentas).json()["vigentes"] == [str(d["id"])]
