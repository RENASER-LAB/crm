"""Postulantes fuera de la bandeja por defecto y de las métricas (spec 007, AC-23)."""

import pytest
from fastapi.testclient import TestClient
from postulantes_util import EXHttp, anunciar, mensaje, vinculo_ok

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.modelos import Propuesta
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.workers.postulantes import PasoPostulantes
from renaser_conversacion.workers.turnos import Turnos

CLAVE = "solo-pruebas-12345678"
POSTULANTES = ("51987654321", "51987654322")
OTROS = ("51999999101", "51999999102", "51999999103")


class SinIA:
    nombre = "sin-ia"

    async def responder(self, contexto):
        return Propuesta(respuesta="Respuesta de la IA de prueba.")


@pytest.fixture
def cliente(almacen, cuenta):
    Autenticacion(almacen).alta_operador(
        cuenta["ambito"], "rosa-postulantes", CLAVE, ["chat:read", "metrics:read"], [cuenta["id"]]
    )
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        r = client.post("/v1/sesion", json={"login": "rosa-postulantes", "password": CLAVE})
        assert r.status_code == 200, r.text
        yield client


@pytest.fixture
async def conversaciones(almacen, cuenta):
    for n, numero in enumerate(POSTULANTES):
        anunciar(almacen, telefono="+" + numero, ref=f"post-{n}")
        almacen.ingresar([mensaje(f"p{n}", remitente=numero)])
        ex = EXHttp().responder("/vinculos", vinculo_ok(f"post-{n}"))
        assert await Turnos(almacen, SinIA(), None, PasoPostulantes(almacen, ex.cliente())).una_vez()
    for n, numero in enumerate(OTROS):
        almacen.ingresar([mensaje(f"o{n}", "¿Cuál es el horario?", remitente=numero)])
        assert await Turnos(almacen, SinIA()).una_vez()
    with almacen.conexion() as conn:
        marcadas = conn.execute(
            "SELECT i.interlocutor FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id "
            "WHERE c.postulante ORDER BY 1"
        ).fetchall()
    assert [m["interlocutor"] for m in marcadas] == list(POSTULANTES)


def listar(cliente, cuenta, **params):
    r = cliente.get("/v1/conversaciones", params={"account_id": str(cuenta["id"])} | params)
    assert r.status_code == 200, r.text
    return r.json()


def numeros(pagina) -> set[str]:
    return {i["interlocutor"] for i in pagina["items"]}


async def test_bandeja_oculta_postulantes_salvo_con_el_filtro_tambien_al_paginar(
    almacen, cuenta, cliente, conversaciones
):
    assert numeros(listar(cliente, cuenta)) == set(OTROS)
    assert numeros(listar(cliente, cuenta, postulantes="excluir")) == set(OTROS)
    assert numeros(listar(cliente, cuenta, postulantes="solo")) == set(POSTULANTES)
    primera = listar(cliente, cuenta, postulantes="solo", limit=1)
    assert len(primera["items"]) == 1 and primera["next_cursor"]
    segunda = listar(cliente, cuenta, postulantes="solo", limit=1, cursor=primera["next_cursor"])
    assert numeros(primera) | numeros(segunda) == set(POSTULANTES) and segunda["next_cursor"] is None
    # El cursor es de esa consulta: con otro filtro no vale.
    r = cliente.get(
        "/v1/conversaciones",
        params={"account_id": str(cuenta["id"]), "limit": 1, "cursor": primera["next_cursor"]},
    )
    assert r.status_code == 422 and r.json()["code"] == "cursor_invalido"
    pagina = listar(cliente, cuenta, limit=2)
    siguiente = listar(cliente, cuenta, limit=2, cursor=pagina["next_cursor"])
    assert numeros(pagina) | numeros(siguiente) == set(OTROS)
    assert (
        cliente.get(
            "/v1/conversaciones", params={"account_id": str(cuenta["id"]), "postulantes": "todos"}
        ).status_code
        == 422
    )


async def test_postulante_que_espera_a_una_persona_sale_sin_el_filtro(
    almacen, cuenta, cliente, conversaciones
):
    with almacen.conexion() as conn:
        conn.execute(
            """UPDATE conversacion SET atencion='PENDIENTE_HUMANO',revision=revision+1 WHERE identidad_id=
            (SELECT id FROM identidad_canal WHERE interlocutor=%s)""",
            (POSTULANTES[0],),
        )
    assert numeros(listar(cliente, cuenta)) == {*OTROS, POSTULANTES[0]}
    assert numeros(listar(cliente, cuenta, pending=True)) == {POSTULANTES[0]}
    assert numeros(listar(cliente, cuenta, postulantes="solo")) == set(POSTULANTES)


async def test_metricas_no_cuentan_a_los_postulantes(almacen, cuenta, cliente, conversaciones):
    r = cliente.get("/v1/metricas", params={"account_id": str(cuenta["id"])})
    assert r.status_code == 200, r.text
    metricas = r.json()
    assert metricas["conversations"] == len(OTROS)
    assert "postulantes-v1" not in metricas["executions_by_model"]
    assert metricas["executions_by_model"] == {"sin-ia": len(OTROS)}
    assert metricas["latency"]["samples"] == len(OTROS)
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE conversacion SET atencion='PENDIENTE_HUMANO',revision=revision+1 WHERE postulante"
        )
    assert (
        cliente.get("/v1/metricas", params={"account_id": str(cuenta["id"])}).json()["pending_detail"][
            "human"
        ]
        == 0
    )
