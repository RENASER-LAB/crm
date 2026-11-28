"""B-03 (spec 042, FR-05): el humano ve el pase sin leer toda la conversación."""

import pytest
from conftest import entrada
from fastapi.testclient import TestClient

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.modelos import Propuesta, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.workers.cola import Cola


def operador_con(almacen, cuenta, login, scopes):
    Autenticacion(almacen).alta_operador(
        cuenta["ambito"], login, "solo-pruebas-12345678", scopes, [cuenta["id"]]
    )
    cliente = TestClient(crear_app(almacen.settings, almacen))
    cliente.__enter__()
    r = cliente.post("/v1/sesion", json={"login": login, "password": "solo-pruebas-12345678"})
    assert r.status_code == 200
    cliente.headers["X-CSRF-Token"] = r.json()["csrf_token"]
    return cliente


@pytest.fixture
def cliente(almacen, cuenta):
    c = operador_con(almacen, cuenta, "rosa-pase", ["chat:read", "chat:assign", "chat:send"])
    yield c
    c.__exit__(None, None, None)


def conversacion(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM conversacion ORDER BY created_at DESC LIMIT 1").fetchone()


def derivar(almacen, texto="Quiero hablar con alguien"):
    almacen.ingresar([entrada(texto=texto)])
    cola = Cola(almacen)
    turno = cola.tomar()
    cola.completar(
        turno, Propuesta(respuesta="Te paso con alguien.", derivar=True, motivo="menu_pide_persona"), "fake"
    )
    return conversacion(almacen)


def test_el_pase_trae_motivo_en_español_tres_lineas_y_alertas(almacen, cuenta, cliente):
    c = derivar(almacen)
    with almacen.conexion() as conn:
        pase = conn.execute("SELECT id FROM pase_humano").fetchone()
        conn.execute(
            """INSERT INTO alerta_pase(id,pase_id,nivel,responsable_nombre,destino,estado,programada_para)
            VALUES(%s,%s,1,'Ana','51999999111','PROGRAMADA',now())""",
            (nuevo_id(), pase["id"]),
        )
    r = cliente.get(f"/v1/conversaciones/{c['id']}/pase")
    assert r.status_code == 200, r.text
    cuerpo = r.json()
    assert cuerpo["estado"] == "ABIERTO" and cuerpo["motivo"] == "menu_pide_persona"
    assert cuerpo["motivo_texto"] == "pedir hablar con una persona"
    assert len(cuerpo["resumen"]) == 3 and "Quiero hablar con alguien" in cuerpo["resumen"][1]
    assert cuerpo["alertas"] == [
        {"nivel": 1, "responsable": "Ana", "estado": "PROGRAMADA", "motivo": None, "enviada_en": None}
    ]
    assert "51999999111" not in r.text


def test_sin_pase_es_404_y_un_pase_cerrado_ya_no_se_muestra(almacen, cuenta, cliente):
    c = derivar(almacen)
    assert cliente.get(f"/v1/conversaciones/{c['id']}/pase").status_code == 200
    with almacen.conexion() as conn:
        conn.execute("UPDATE pase_humano SET estado='CERRADO'")
    assert cliente.get(f"/v1/conversaciones/{c['id']}/pase").status_code == 404


def test_la_lista_trae_el_pase_de_cada_conversacion(almacen, cuenta, cliente):
    c = derivar(almacen)
    items = cliente.get("/v1/conversaciones", params={"account_id": str(cuenta["id"])}).json()["items"]
    [item] = [i for i in items if i["conversation_id"] == str(c["id"])]
    assert item["pase"]["motivo"] == "menu_pide_persona" and len(item["pase"]["resumen"]) == 3


def test_sin_permiso_de_lectura_no_ve_el_pase(almacen, cuenta):
    c = derivar(almacen)
    sin_lectura = operador_con(almacen, cuenta, "sin-lectura", ["chat:assign"])
    assert sin_lectura.get(f"/v1/conversaciones/{c['id']}/pase").status_code in (401, 403)
