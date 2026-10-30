"""GET /v1/contactos: los números de WhatsApp que le escribieron al bot (spec 024)."""

from datetime import timedelta

import pytest
from fastapi.testclient import TestClient
from redes_util import cabeceras, cuenta_instagram, mensaje, token_servicio

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.modelos import Entrada, ahora, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion

CLAVE = "solo-pruebas-12345678"


def entrante(mid, remitente, nombre_perfil=None, cuenta_externa="111", hace=0):
    return Entrada(
        cuenta_externa=cuenta_externa,
        provider_message_id=mid,
        remitente=remitente,
        tipo="text",
        texto="hola",
        timestamp=(ahora() - timedelta(minutes=hace)).replace(microsecond=0),
        contenido={"text": {"body": "hola"}},
        nombre_perfil=nombre_perfil,
    )


def identidad(almacen, remitente):
    with almacen.conexion() as conn:
        return conn.execute(
            "SELECT evidencia->>'nombre' AS nombre, revision FROM identidad_canal WHERE interlocutor=%s",
            (remitente,),
        ).fetchone()


@pytest.fixture
def ig(almacen):
    return cuenta_instagram(almacen)


@pytest.fixture
def cuenta2(almacen, cuenta):
    return almacen.crear_cuenta(cuenta["ambito"], "222", "NUEVO")


@pytest.fixture
def cliente(almacen, cuenta, cuenta2, ig):
    Autenticacion(almacen).alta_operador(
        cuenta["ambito"], "rosa-contactos", CLAVE, ["chat:read"], [cuenta["id"], cuenta2["id"], ig["id"]]
    )
    Autenticacion(almacen).alta_operador(
        cuenta["ambito"], "sin-lectura", CLAVE, ["chat:send"], [cuenta["id"]]
    )
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        r = client.post("/v1/sesion", json={"login": "rosa-contactos", "password": CLAVE})
        assert r.status_code == 200, r.text
        yield client


def listar(cliente, cuenta, **params):
    r = cliente.get("/v1/contactos", params={"account_id": str(cuenta["id"])} | params)
    assert r.status_code == 200, r.text
    return r.json()


def test_guarda_y_reemplaza_el_nombre_de_perfil_solo_si_cambio(almacen, cuenta):
    almacen.ingresar([entrante("a1", "51987654321", "Rosa Q.")])
    assert identidad(almacen, "51987654321")["nombre"] == "Rosa Q."
    revision = identidad(almacen, "51987654321")["revision"]
    almacen.ingresar([entrante("a2", "51987654321", "Rosa Q.")])
    assert identidad(almacen, "51987654321")["revision"] == revision  # igual: no se toca
    almacen.ingresar([entrante("a3", "51987654321", "Rosa Quispe")])
    assert identidad(almacen, "51987654321")["nombre"] == "Rosa Quispe"
    almacen.ingresar([entrante("a4", "51987654321", None)])  # sin perfil: se conserva
    assert identidad(almacen, "51987654321")["nombre"] == "Rosa Quispe"


def test_el_reintento_con_otro_nombre_de_perfil_es_el_mismo_mensaje(almacen, cuenta):
    almacen.ingresar([entrante("r1", "51987654321", "Rosa")])
    resultado = almacen.ingresar([entrante("r1", "51987654321", "Rosa Quispe")])
    assert resultado["duplicados"] == 1


def test_una_fila_por_numero_aunque_escriba_a_dos_cuentas(almacen, cuenta, cuenta2, cliente):
    almacen.ingresar([entrante("d1", "51987654321", "Rosa Vieja", "111", hace=30)])
    almacen.ingresar([entrante("d2", "51987654321", "Rosa Nueva", "222", hace=5)])
    almacen.ingresar([entrante("d3", "51900000001", None, "111", hace=10)])
    pagina = listar(cliente, cuenta)
    assert [i["telefono"] for i in pagina["items"]] == ["+51987654321", "+51900000001"]
    assert pagina["items"][0]["nombre_perfil"] == "Rosa Nueva"
    assert pagina["items"][1]["nombre_perfil"] is None and pagina["items"][1]["nombre_chat"] is None
    assert pagina["next_cursor"] is None


def test_postulante_instagram_y_sin_entrante_quedan_fuera(almacen, cuenta, ig, cliente):
    almacen.ingresar(
        [entrante("p1", "51911111111"), entrante("p2", "51922222222"), entrante("p3", "51933333333")]
    )
    with almacen.conexion() as conn:
        # Un postulante, incluso esperando a una persona (la Bandeja lo mostraría; el export no).
        conn.execute(
            """UPDATE conversacion SET postulante=true, atencion='PENDIENTE_HUMANO', revision=revision+1
            WHERE identidad_id=(SELECT id FROM identidad_canal WHERE interlocutor='51911111111')"""
        )
        # Solo con mensajes SALIENTES: nadie le escribió al bot.
        conn.execute(
            """UPDATE mensaje SET direccion='SALIENTE', revision=revision+1 WHERE provider_message_id='p3'"""
        )
    e = mensaje("instagram:17841400000001:m1", "hola")
    assert (
        cliente.post(
            "/v1/redes/eventos", json=e, headers=cabeceras(token_servicio(almacen, ig), e["evento_id"])
        ).status_code
        == 200
    )
    assert [i["telefono"] for i in listar(cliente, cuenta)["items"]] == ["+51922222222"]


def test_un_mensaje_importado_cuenta(almacen, cuenta, cliente):
    almacen.ingresar([entrante("i1", "51944444444")])
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE mensaje SET procedencia='IMPORTADO', revision=revision+1 WHERE provider_message_id='i1'"
        )
    assert [i["telefono"] for i in listar(cliente, cuenta)["items"]] == ["+51944444444"]


def test_el_nombre_del_chat_es_la_observacion_mas_reciente(almacen, cuenta, cuenta2, cliente):
    almacen.ingresar([entrante("n1", "51955555555", "Perfil", "111", hace=20)])
    almacen.ingresar([entrante("n2", "51955555555", None, "222", hace=10)])
    with almacen.conexion() as conn:
        filas = conn.execute(
            "SELECT m.id,m.ambito,m.conversacion_id FROM mensaje m "
            "WHERE m.provider_message_id IN ('n1','n2') "
            "ORDER BY m.provider_message_id"
        ).fetchall()
        for fila, valor, cuando in ((filas[0], "Rosa Antigua", 20), (filas[1], "Rosa Quispe", 5)):
            conn.execute(
                """INSERT INTO observacion(id,ambito,conversacion_id,mensaje_id,sujeto,campo,valor,evidencia,
                confianza,created_at) VALUES(%s,%s,%s,%s,'interlocutor','nombre',%s,'me llamo',0.9,%s)""",
                (
                    nuevo_id(),
                    fila["ambito"],
                    fila["conversacion_id"],
                    fila["id"],
                    valor,
                    ahora() - timedelta(minutes=cuando),
                ),
            )
    [contacto] = listar(cliente, cuenta)["items"]
    assert contacto["nombre_chat"] == "Rosa Quispe" and contacto["nombre_perfil"] == "Perfil"
    assert contacto["ultima_vez"]


def test_paginacion_con_limit_2_sin_perdidas_ni_repetidos(almacen, cuenta, cliente):
    numeros = [f"519000000{n:02d}" for n in range(5)]
    # Dos con la misma hora para probar el desempate por teléfono.
    almacen.ingresar([entrante(f"g{n}", num, hace=0 if n < 2 else n) for n, num in enumerate(numeros)])
    vistos, cursor = [], None
    for _ in range(5):
        pagina = listar(cliente, cuenta, limit=2, **({"cursor": cursor} if cursor else {}))
        vistos += [i["telefono"] for i in pagina["items"]]
        cursor = pagina["next_cursor"]
        if cursor is None:
            break
    assert cursor is None
    assert vistos == ["+" + n for n in numeros]
    assert len(set(vistos)) == 5


def test_sin_scope_403_y_cursor_invalido_422(cuenta, cliente):
    r = cliente.get("/v1/contactos", params={"account_id": str(cuenta["id"]), "cursor": "no-vale"})
    assert r.status_code == 422 and r.json()["code"] == "cursor_invalido"
    assert (
        cliente.get("/v1/contactos", params={"account_id": str(cuenta["id"]), "limit": 1001}).status_code
        == 422
    )
    with TestClient(cliente.app) as otro:
        assert otro.post("/v1/sesion", json={"login": "sin-lectura", "password": CLAVE}).status_code == 200
        assert otro.get("/v1/contactos", params={"account_id": str(cuenta["id"])}).status_code == 403


def test_solo_cuenta_no_junta_las_demas_cuentas_del_ambito(almacen, cuenta, cuenta2, cliente):
    """Spec 025: con `solo_cuenta=true` salen solo quienes le escribieron a ese número."""
    almacen.ingresar([entrante("s1", "51987654321", None, "111", hace=30)])
    almacen.ingresar([entrante("s2", "51900000002", None, "222", hace=5)])
    almacen.ingresar([entrante("s3", "51987654321", None, "222", hace=1)])
    todos = listar(cliente, cuenta)
    assert [i["telefono"] for i in todos["items"]] == ["+51987654321", "+51900000002"]
    solo_111 = listar(cliente, cuenta, solo_cuenta="true")
    assert [i["telefono"] for i in solo_111["items"]] == ["+51987654321"]
    solo_222 = listar(cliente, cuenta2, solo_cuenta="true")
    assert [i["telefono"] for i in solo_222["items"]] == ["+51987654321", "+51900000002"]
    # El cursor de una consulta no sirve en la otra.
    pagina = listar(cliente, cuenta2, solo_cuenta="true", limit=1)
    assert pagina["next_cursor"]
    r = cliente.get(
        "/v1/contactos",
        params={"account_id": str(cuenta2["id"]), "limit": 1, "cursor": pagina["next_cursor"]},
    )
    assert r.status_code == 422
