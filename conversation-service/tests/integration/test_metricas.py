"""T042: métricas autorizadas; conversión solo con resultado CRM y costo desconocido no es cero."""

from datetime import timedelta
from decimal import Decimal

import pytest
from conftest import entrada
from fastapi.testclient import TestClient
from psycopg.types.json import Jsonb

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.modelos import ahora, digest, nuevo_id
from renaser_conversacion.dominio.presupuesto import Presupuestos
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.workers.turnos import Turnos

CLAVE = "solo-pruebas-12345678"


def sesion(almacen, login):
    client = TestClient(crear_app(almacen.settings, almacen))
    client.__enter__()
    r = client.post("/v1/sesion", json={"login": login, "password": CLAVE})
    assert r.status_code == 200, r.text
    return client


@pytest.fixture
def operadores(almacen, cuenta):
    auth = Autenticacion(almacen)
    otra = almacen.crear_cuenta(cuenta["ambito"], "222", "NUEVO")
    auth.alta_operador(cuenta["ambito"], "lectora-metricas", CLAVE, ["metrics:read"], [cuenta["id"]])
    auth.alta_operador(cuenta["ambito"], "sin-metricas", CLAVE, ["chat:read"], [cuenta["id"]])
    auth.alta_operador(cuenta["ambito"], "otra-cuenta", CLAVE, ["metrics:read"], [otra["id"]])
    return otra


def solicitud(almacen, conversacion_id, ambito, estado, registro=True, tipo="INSCRIBIR"):
    resultado = {"estado": estado, "crm_ids": {"registro_id": str(nuevo_id())} if registro else {}}
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO solicitud_negocio(id,ambito,operation_id,conversacion_id,tipo,datos,
            autorizacion,estado,expires_at,payload_hash,resultado)
            VALUES(%s,%s,%s,%s,%s,'{}','{}',%s,%s,%s,%s)""",
            (
                nuevo_id(),
                ambito,
                nuevo_id(),
                conversacion_id,
                tipo,
                estado,
                ahora() + timedelta(minutes=5),
                digest(str(nuevo_id())),
                Jsonb(resultado),
            ),
        )


@pytest.mark.asyncio
async def test_metricas_distinguen_captura_conversion_pendiente_y_costo(almacen, cuenta, faq, operadores):
    almacen.ingresar([entrada("m1", "¿Cuál es el horario?")])
    assert await Turnos(almacen, Coordinador(almacen.settings)).una_vez()
    almacen.ingresar([entrada("m2", "Me llamo Rosa Quispe")])
    assert await Turnos(almacen, Coordinador(almacen.settings)).una_vez()
    with almacen.conexion() as conn:
        c = conn.execute("SELECT * FROM conversacion").fetchone()
        # Ejecución de un proveedor sin uso informado: costo desconocido.
        conn.execute(
            """INSERT INTO ejecucion_ia(id,ambito,conversacion_id,turno,modelo,config_version,fuentes,
            tokens,costo) VALUES(%s,%s,%s,99,'proveedor-ficticio','v1','[]',NULL,NULL),
            (%s,%s,%s,100,'proveedor-ficticio','v1','[]',50,0.25)""",
            (nuevo_id(), c["ambito"], c["id"], nuevo_id(), c["ambito"], c["id"]),
        )
    solicitud(almacen, c["id"], c["ambito"], "APLICADA")
    solicitud(almacen, c["id"], c["ambito"], "PENDIENTE", registro=False)
    solicitud(almacen, c["id"], c["ambito"], "APLICADA", registro=False)  # sin ID CRM: no cuenta
    solicitud(almacen, c["id"], c["ambito"], "APLICADA", tipo="REENVIAR_QR")
    Presupuestos(almacen).configurar(
        c["ambito"],
        "modelo",
        ahora() - timedelta(days=1),
        ahora() + timedelta(days=1),
        Decimal("1"),
        "administrador-demo",
    )
    client = sesion(almacen, "lectora-metricas")
    r = client.get("/v1/metricas", params={"account_id": str(cuenta["id"])})
    assert r.status_code == 200, r.text
    m = r.json()
    assert m["captured"] == 1 and m["conversations"] == 1
    assert m["confirmed_conversions"] == 1
    assert m["confirmed_operations"] == {"INSCRIBIR": 1, "REENVIAR_QR": 1}
    assert m["pending_detail"] == {"human": 0, "business_operations": 1, "capture_sync": 1, "media": 0}
    assert m["pending"] == 2
    assert m["known_cost"] == 0.25 and m["unknown_cost_executions"] == 1 and m["total_cost"] is None
    assert m["executions_by_model"]["fake-determinista-v1"] == 2
    assert m["latency"]["samples"] == 2 and m["latency"]["p95_ms"] is not None
    assert m["latency"]["scope"] == "entrada_a_respuesta_preparada"
    assert m["budgets"][0]["resource"] == "modelo" and m["budgets"][0]["percent"] == 0
    client.__exit__(None, None, None)


def test_metricas_exigen_scope_y_cuenta_autorizada(almacen, cuenta, operadores):
    anonimo = TestClient(crear_app(almacen.settings, almacen))
    with anonimo:
        assert anonimo.get("/v1/metricas", params={"account_id": str(cuenta["id"])}).status_code == 401
    for login in ("sin-metricas", "otra-cuenta"):
        client = sesion(almacen, login)
        r = client.get("/v1/metricas", params={"account_id": str(cuenta["id"])})
        assert r.status_code == 403, login
        client.__exit__(None, None, None)
    client = sesion(almacen, "lectora-metricas")
    r = client.get(
        "/v1/metricas",
        params={
            "account_id": str(cuenta["id"]),
            "desde": "2026-01-01T00:00:00Z",
            "hasta": "2025-01-01T00:00:00Z",
        },
    )
    assert r.status_code == 422
    vacio = client.get("/v1/metricas", params={"account_id": str(cuenta["id"])}).json()
    # Sin ejecuciones el costo total conocido es cero porque no hubo consumo, no por desconocimiento.
    assert vacio["total_cost"] == 0 and vacio["unknown_cost_executions"] == 0
    assert vacio["latency"]["p50_ms"] is None
    client.__exit__(None, None, None)
