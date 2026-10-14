"""T035: seguimiento con responsable, vencimiento y estado; un reintento no duplica la tarea."""

from concurrent.futures import ThreadPoolExecutor
from datetime import timedelta

import pytest
from conftest import entrada
from fastapi.testclient import TestClient

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.contratos import SeguimientoNuevo
from renaser_conversacion.dominio.modelos import ahora, nuevo_id
from renaser_conversacion.dominio.seguimiento import Seguimientos
from renaser_conversacion.infraestructura.autenticacion import Autenticacion

CLAVE = "solo-pruebas-12345678"
SCOPES = ["chat:read", "followup:read", "followup:write"]


def alta(almacen, cuenta, login, scopes=None):
    return Autenticacion(almacen).alta_operador(
        cuenta["ambito"], login, CLAVE, scopes or SCOPES, [cuenta["id"]]
    )


def sesion(almacen, login):
    client = TestClient(crear_app(almacen.settings, almacen))
    client.__enter__()
    r = client.post("/v1/sesion", json={"login": login, "password": CLAVE})
    assert r.status_code == 200, r.text
    client.headers["X-CSRF-Token"] = r.json()["csrf_token"]
    return client


@pytest.fixture
def ana(almacen, cuenta):
    return alta(almacen, cuenta, "ana-seguimiento")


@pytest.fixture
def luis(almacen, cuenta):
    return alta(almacen, cuenta, "luis-seguimiento")


@pytest.fixture
def cliente(almacen, ana):
    client = sesion(almacen, "ana-seguimiento")
    yield client
    client.__exit__(None, None, None)


def conversacion(almacen, telefono="51999999001", provider="m1"):
    almacen.ingresar([entrada(provider, remitente=telefono)])
    with almacen.conexion() as conn:
        return conn.execute(
            """SELECT c.* FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
            WHERE i.interlocutor=%s""",
            (telefono,),
        ).fetchone()


def nuevo(c, responsable=None, horas=24, operacion=None, evidencia="Pidió que la llamen el lunes"):
    cuerpo = {
        "source_operation_id": str(operacion or nuevo_id()),
        "conversation_id": str(c["id"]),
        "vencimiento": (ahora() + timedelta(hours=horas)).isoformat(),
        "evidencia": evidencia,
    }
    if responsable:
        cuerpo["responsable"] = str(responsable)
    return cuerpo


def crear(cliente, cuerpo, clave=None):
    return cliente.post(
        "/v1/seguimientos", json=cuerpo, headers={"Idempotency-Key": clave or str(nuevo_id())}
    )


def cambiar(cliente, tarea, estado, responsable=None, vencimiento=None, revision=None, clave=None):
    cuerpo = {
        "expected_revision": revision or tarea["revision"],
        "estado": estado,
        "vencimiento": vencimiento or tarea["vencimiento"],
    }
    if responsable:
        cuerpo["responsable"] = str(responsable)
    return cliente.patch(
        f"/v1/seguimientos/{tarea['id']}", json=cuerpo, headers={"Idempotency-Key": clave or str(nuevo_id())}
    )


def test_crear_reintentar_y_no_duplicar(almacen, cuenta, cliente):
    c = conversacion(almacen)
    cuerpo = nuevo(c)
    r = crear(cliente, cuerpo, "clave-1")
    assert r.status_code == 202, r.text
    tarea = r.json()
    assert tarea["estado"] == "PENDIENTE" and tarea["responsable"] is None and tarea["revision"] == 1
    assert crear(cliente, cuerpo, "clave-1").json() == tarea
    # Mismo origen con otras claves (respuesta perdida): misma tarea.
    assert {crear(cliente, cuerpo).json()["id"] for _ in range(100)} == {tarea["id"]}
    otro = crear(cliente, cuerpo | {"evidencia": "Otra evidencia"})
    assert otro.status_code == 409 and otro.json()["code"] == "idempotencia_conflicto"
    r = crear(cliente, nuevo(c), "clave-1")
    assert r.status_code == 409 and r.json()["code"] == "idempotencia_conflicto"
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM tarea_seguimiento").fetchone()["n"] == 1
        assert (
            conn.execute("SELECT count(*) AS n FROM auditoria WHERE accion='seguimiento:crear'").fetchone()[
                "n"
            ]
            == 101
        )


def test_concurrencia_misma_operacion_origen_una_tarea(almacen, cuenta, ana):
    c = conversacion(almacen)
    body = SeguimientoNuevo.model_validate(nuevo(c))
    servicio = Seguimientos(almacen)
    with ThreadPoolExecutor(max_workers=8) as executor:
        ids = list(
            executor.map(lambda i: servicio.crear(ana | {"_sesion_hash": None}, body, f"k{i}").id, range(40))
        )
    assert len(set(ids)) == 1


def test_asignar_resolver_y_cerrado_es_terminal(almacen, cuenta, cliente, ana, luis):
    c = conversacion(almacen)
    tarea = crear(cliente, nuevo(c)).json()
    r = cambiar(cliente, tarea, "ASIGNADA", responsable=luis["id"])
    assert r.status_code == 200, r.text
    asignada = r.json()
    assert asignada["estado"] == "ASIGNADA" and asignada["revision"] == 2
    assert asignada["responsable"] == str(luis["id"])
    viejo = cambiar(cliente, tarea, "CANCELADA")
    assert viejo.status_code == 409 and viejo.json()["code"] == "revision_obsoleta"
    # Ana no es la responsable: no puede resolver por Luis.
    r = cambiar(cliente, asignada, "RESUELTA", responsable=luis["id"])
    assert r.status_code == 403 and r.json()["code"] == "responsable_ajeno"
    with sesion(almacen, "luis-seguimiento") as de_luis:
        r = cambiar(de_luis, asignada, "RESUELTA", responsable=luis["id"], clave="resolver-1")
        assert r.status_code == 200 and r.json()["estado"] == "RESUELTA"
        resuelta = r.json()
        repetida = cambiar(de_luis, asignada, "RESUELTA", responsable=luis["id"], clave="resolver-1")
        assert repetida.json() == resuelta
    r = cambiar(cliente, resuelta, "ASIGNADA", responsable=ana["id"])
    assert r.status_code == 409 and r.json()["code"] == "seguimiento_cerrado"
    with almacen.conexion() as conn:
        acciones = [
            a["accion"]
            for a in conn.execute(
                "SELECT accion FROM auditoria WHERE accion LIKE 'seguimiento:%' ORDER BY id"
            )
        ]
    assert acciones == ["seguimiento:crear", "seguimiento:asignada", "seguimiento:resuelta"]


@pytest.mark.parametrize(
    ("estado", "con_responsable", "codigo", "status"),
    [
        ("RESUELTA", False, "transicion_invalida", 422),
        ("ASIGNADA", False, "responsable_requerido", 422),
        ("PENDIENTE", True, "responsable_invalido", 422),
    ],
)
def test_transiciones_invalidas(almacen, cuenta, cliente, ana, estado, con_responsable, codigo, status):
    c = conversacion(almacen)
    tarea = crear(cliente, nuevo(c)).json()
    r = cambiar(cliente, tarea, estado, responsable=ana["id"] if con_responsable else None)
    assert r.status_code == status and r.json()["code"] == codigo


def test_cancelar_y_cambiar_vencimiento(almacen, cuenta, cliente, ana):
    c = conversacion(almacen)
    tarea = crear(cliente, nuevo(c, responsable=ana["id"])).json()
    assert tarea["estado"] == "ASIGNADA"
    pasado = (ahora() - timedelta(hours=1)).isoformat()
    r = cambiar(cliente, tarea, "ASIGNADA", responsable=ana["id"], vencimiento=pasado)
    assert r.status_code == 422 and r.json()["code"] == "vencimiento_invalido"
    futuro = (ahora() + timedelta(days=3)).isoformat()
    r = cambiar(cliente, tarea, "ASIGNADA", responsable=ana["id"], vencimiento=futuro)
    assert r.status_code == 200 and r.json()["revision"] == 2
    r = cambiar(cliente, r.json(), "CANCELADA", responsable=ana["id"], vencimiento=futuro)
    assert r.status_code == 200 and r.json()["estado"] == "CANCELADA"


def test_responsable_debe_estar_habilitado(almacen, cuenta, cliente):
    c = conversacion(almacen)
    lector = alta(almacen, cuenta, "solo-lectura", ["chat:read", "followup:read"])
    revocado = alta(almacen, cuenta, "revocado")
    Autenticacion(almacen).revocar_operador(revocado["id"])
    otra = almacen.crear_cuenta("otro-ambito", "222")
    ajeno = Autenticacion(almacen).alta_operador("otro-ambito", "ajeno", CLAVE, SCOPES, [otra["id"]])
    for responsable in (lector["id"], revocado["id"], ajeno["id"], nuevo_id()):
        r = crear(cliente, nuevo(c, responsable=responsable))
        assert r.status_code == 422 and r.json()["code"] == "responsable_no_habilitado"
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM tarea_seguimiento").fetchone()["n"] == 0


def test_vencimiento_pasado_y_permisos(almacen, cuenta, cliente):
    c = conversacion(almacen)
    r = crear(cliente, nuevo(c, horas=-1))
    assert r.status_code == 422 and r.json()["code"] == "vencimiento_invalido"
    alta(almacen, cuenta, "solo-chat", ["chat:read"])
    with sesion(almacen, "solo-chat") as solo_chat:
        assert crear(solo_chat, nuevo(c)).status_code == 403
        assert solo_chat.get("/v1/seguimientos", params={"account_id": str(cuenta["id"])}).status_code == 403
    sin_csrf = cliente.post(
        "/v1/seguimientos",
        json=nuevo(c),
        headers={"Idempotency-Key": "k", "X-CSRF-Token": "invalido"},
    )
    assert sin_csrf.status_code == 403
    r = cliente.post("/v1/seguimientos", json=nuevo(c))
    assert r.status_code == 422 and r.json()["code"] == "clave_invalida"
    r = cliente.patch(
        f"/v1/seguimientos/{nuevo_id()}",
        json={"expected_revision": 1, "estado": "CANCELADA", "vencimiento": ahora().isoformat()},
        headers={"Idempotency-Key": "k2"},
    )
    assert r.status_code == 404


def test_baja_impide_crear_y_cancela_abiertos(almacen, cuenta, cliente, ana):
    c = conversacion(almacen)
    tarea = crear(cliente, nuevo(c, responsable=ana["id"])).json()
    almacen.ingresar([entrada("m-baja", "BAJA")])
    r = crear(cliente, nuevo(c))
    assert r.status_code == 409 and r.json()["code"] == "sujeto_suprimido"
    [listada] = cliente.get("/v1/seguimientos", params={"account_id": str(cuenta["id"])}).json()["items"]
    assert listada["id"] == tarea["id"] and listada["estado"] == "CANCELADA"


def test_servicio_crea_con_responsable(almacen, cuenta, ana):
    c = conversacion(almacen)
    token = Autenticacion(almacen).alta_servicio(cuenta["ambito"], ["followup:write"], [cuenta["id"]])
    with TestClient(crear_app(almacen.settings, almacen)) as api:
        r = api.post(
            "/v1/seguimientos",
            json=nuevo(c, responsable=ana["id"]),
            headers={"Authorization": "Bearer " + token, "Idempotency-Key": "svc-1"},
        )
    assert r.status_code == 202 and r.json()["estado"] == "ASIGNADA"


def test_listado_paginado_por_vencimiento_y_cursor_ligado(almacen, cuenta, cliente, luis):
    c1 = conversacion(almacen, "51999999001", "m1")
    c2 = conversacion(almacen, "51999999002", "m2")
    for horas in (50, 10, 30, 20, 40):
        assert crear(cliente, nuevo(c1 if horas % 20 else c2, horas=horas)).status_code == 202
    vistos, cursor = [], None
    while True:
        params = {"account_id": str(cuenta["id"]), "limit": 2} | ({"cursor": cursor} if cursor else {})
        pagina = cliente.get("/v1/seguimientos", params=params)
        assert pagina.status_code == 200, pagina.text
        vistos += pagina.json()["items"]
        cursor = pagina.json()["next_cursor"]
        if not cursor:
            break
    assert len(vistos) == 5
    assert [v["vencimiento"] for v in vistos] == sorted(v["vencimiento"] for v in vistos)
    primera = cliente.get("/v1/seguimientos", params={"account_id": str(cuenta["id"]), "limit": 1}).json()
    with sesion(almacen, "luis-seguimiento") as de_luis:
        r = de_luis.get(
            "/v1/seguimientos",
            params={"account_id": str(cuenta["id"]), "cursor": primera["next_cursor"]},
        )
        assert r.status_code == 422 and r.json()["code"] == "cursor_invalido"
    otra = almacen.crear_cuenta(cuenta["ambito"], "333")
    assert cliente.get("/v1/seguimientos", params={"account_id": str(otra["id"])}).status_code == 403


def listar(cliente, cuenta, **filtros):
    r = cliente.get("/v1/seguimientos", params={"account_id": str(cuenta["id"])} | filtros)
    assert r.status_code == 200, r.text
    return r.json()


def test_filtro_por_conversacion_y_solo_abiertos(almacen, cuenta, cliente, ana):
    """Spec 011 (R4): la ficha de la persona pide los de su conversación; Inicio, los abiertos del equipo."""
    c1 = conversacion(almacen, "51999999001", "m1")
    c2 = conversacion(almacen, "51999999002", "m2")
    abierto = crear(cliente, nuevo(c1, horas=10)).json()
    cancelado = crear(cliente, nuevo(c1, horas=20)).json()
    assert cambiar(cliente, cancelado, "CANCELADA").status_code == 200
    resuelto = crear(cliente, nuevo(c1, responsable=ana["id"], horas=30)).json()
    assert cambiar(cliente, resuelto, "RESUELTA", responsable=ana["id"]).status_code == 200
    ajeno = crear(cliente, nuevo(c2, horas=5)).json()

    def ids(pagina):
        return [t["id"] for t in pagina["items"]]

    assert ids(listar(cliente, cuenta, conversation_id=str(c1["id"]))) == [
        abierto["id"],
        cancelado["id"],
        resuelto["id"],
    ]
    assert ids(listar(cliente, cuenta, conversation_id=str(c1["id"]), abiertos="true")) == [abierto["id"]]
    assert ids(listar(cliente, cuenta, abiertos="true")) == [ajeno["id"], abierto["id"]]
    assert ids(listar(cliente, cuenta, abiertos="false")) == [
        ajeno["id"],
        abierto["id"],
        cancelado["id"],
        resuelto["id"],
    ]
    # Una conversación de nadie (u otra cuenta) no es un error: no tiene seguimientos.
    assert listar(cliente, cuenta, conversation_id=str(nuevo_id())) == {"items": [], "next_cursor": None}
    r = cliente.get(
        "/v1/seguimientos", params={"account_id": str(cuenta["id"]), "conversation_id": "no-uuid"}
    )
    assert r.status_code == 422


def test_cursor_ligado_a_los_filtros(almacen, cuenta, cliente):
    c1 = conversacion(almacen, "51999999001", "m1")
    c2 = conversacion(almacen, "51999999002", "m2")
    for horas in (10, 20, 30):
        crear(cliente, nuevo(c1, horas=horas))
    crear(cliente, nuevo(c2, horas=15))
    filtro = {"conversation_id": str(c1["id"])}
    primera = listar(cliente, cuenta, limit=2, **filtro)
    assert len(primera["items"]) == 2 and primera["next_cursor"]
    segunda = listar(cliente, cuenta, limit=2, cursor=primera["next_cursor"], **filtro)
    assert len(segunda["items"]) == 1 and segunda["next_cursor"] is None
    assert {t["conversation_id"] for t in primera["items"] + segunda["items"]} == {str(c1["id"])}
    for otros in ({}, {"conversation_id": str(c2["id"])}, filtro | {"abiertos": "true"}):
        r = cliente.get(
            "/v1/seguimientos",
            params={"account_id": str(cuenta["id"]), "limit": 2, "cursor": primera["next_cursor"]} | otros,
        )
        assert r.status_code == 422 and r.json()["code"] == "cursor_invalido"
