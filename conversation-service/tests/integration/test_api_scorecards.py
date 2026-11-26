"""B-06 (spec 043, FR-08, FR-18): la API de calificaciones del coach, con permisos y sin datos personales."""

import json
from datetime import datetime, timedelta
from uuid import uuid4

import pytest
from fastapi.testclient import TestClient
from psycopg.types.json import Jsonb
from test_api_capturas import servicio
from test_coach_pg import CHARLA, LEAD, T0, conversacion, publicar_marca

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.modelos import nuevo_id

SEMANA = datetime(2026, 11, 23).date()  # lunes de la semana de T0
CRITERIOS = {"intencion": 2, "voz": 1, "veracidad": None}


@pytest.fixture
def cliente(almacen):
    with TestClient(crear_app(almacen.settings, almacen)) as c:
        yield c


def calificar(
    almacen, cuenta, cid, total, *, secuencia=2, vetos=(), ganadora=False, estado="CALIFICADA", dias=0
):
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO scorecard(id,ambito,cuenta_id,conversacion_id,hasta_secuencia,estado,puntaje_total,
            puntaje_por_criterio,evaluados,vetos,momento_clave,mejoras,version_rubrica,proveedor,ganadora,
            calificada_en) VALUES(%s,%s,%s,%s,%s,%s,%s,%s,2,%s,'Cuando ofreció el taller',%s,'v1',
            'FALSO',%s,%s)""",
            (
                nuevo_id(),
                cuenta["ambito"],
                cuenta["id"],
                cid,
                secuencia,
                estado,
                total,
                Jsonb(CRITERIOS),
                Jsonb(list(vetos)),
                Jsonb(["Ofrece un botón"]),
                ganadora,
                T0 + timedelta(days=dias),
            ),
        )


@pytest.fixture
def mundo(almacen, cuenta):
    c1 = conversacion(almacen, cuenta, CHARLA)
    c2 = conversacion(almacen, cuenta, CHARLA, telefono="51999999002")
    calificar(almacen, cuenta, c1, 80)
    calificar(almacen, cuenta, c2, 60, vetos=["precio_cupo_inventado"])
    return c1, c2


def get(cliente, ruta, cabeza, **params):
    return cliente.get(ruta, headers=cabeza, params=params)


def test_lista_con_promedios_y_filtros(almacen, cuenta, cliente, mundo):
    cabeza = servicio(almacen, cuenta, ["metrics:read"])
    r = get(cliente, "/v1/scorecards", cabeza, account_id=str(cuenta["id"]))
    assert r.status_code == 200
    cuerpo = r.json()
    assert len(cuerpo["items"]) == 2 and cuerpo["promedios"]["total"] == 70.0
    assert cuerpo["promedios"]["calificadas"] == 2
    assert cuerpo["por_numero"][0]["account_id"] == str(cuenta["id"])
    assert cuerpo["por_semana"][0]["semana"] == str(SEMANA)
    assert get(cliente, "/v1/scorecards", cabeza, semana="2026-11-30").json()["items"] == []
    assert len(get(cliente, "/v1/scorecards", cabeza, semana=str(SEMANA)).json()["items"]) == 2
    assert get(cliente, "/v1/scorecards", cabeza, account_id=str(nuevo_id())).status_code == 403


def test_filtra_por_marca_con_los_numeros_que_publica(almacen, cuenta, cliente, mundo):
    publicar_marca(almacen, cuenta)
    with almacen.conexion() as conn:
        marca = conn.execute(
            "SELECT contenido->'facts'->>'marca_id' AS id FROM publicacion WHERE fuente='fixture'"
        ).fetchone()["id"]
    cabeza = servicio(almacen, cuenta, ["metrics:read"])
    assert len(get(cliente, "/v1/scorecards", cabeza, marca_id=marca).json()["items"]) == 2
    assert get(cliente, "/v1/scorecards", cabeza, marca_id=str(uuid4())).json()["items"] == []


def test_sin_el_permiso_de_metricas_es_403(almacen, cuenta, cliente, mundo):
    cabeza = servicio(almacen, cuenta, ["chat:read"])
    assert get(cliente, "/v1/scorecards", cabeza).status_code == 403


def test_calificacion_de_una_conversacion_y_404_si_no_hay(almacen, cuenta, cliente, mundo):
    c1, _ = mundo
    sin_calificar = conversacion(almacen, cuenta, CHARLA, telefono="51999999003")
    cabeza = servicio(almacen, cuenta, ["chat:read"])
    r = get(cliente, f"/v1/conversaciones/{c1}/scorecard", cabeza)
    assert r.status_code == 200 and r.json()["total"] == 80
    assert r.json()["criterios"] == CRITERIOS and r.json()["momento_clave"] == "Cuando ofreció el taller"
    assert get(cliente, f"/v1/conversaciones/{sin_calificar}/scorecard", cabeza).status_code == 404


def test_una_fila_omitida_cuenta_como_sin_calificar(almacen, cuenta, cliente):
    cid = conversacion(almacen, cuenta, CHARLA)
    calificar(almacen, cuenta, cid, None, estado="OMITIDA")
    cabeza = servicio(almacen, cuenta, ["chat:read"])
    assert get(cliente, f"/v1/conversaciones/{cid}/scorecard", cabeza).status_code == 404


def test_resumen_de_la_semana_sin_telefonos_ni_texto_de_mensajes(almacen, cuenta, cliente, mundo):
    cabeza = servicio(almacen, cuenta, ["crm:coach"])
    r = get(cliente, "/v1/coach/resumen-semana", cabeza, desde="2026-11-23", hasta="2026-11-29")
    assert r.status_code == 200
    cuerpo = r.json()
    assert cuerpo["calificadas"] == 2 and cuerpo["promedio_total"] == 70.0 and cuerpo["con_veto"] == 1
    assert cuerpo["vetos"] == {"precio_cupo_inventado": 1}
    assert cuerpo["por_criterio"]["voz"] == 1.0 and cuerpo["por_criterio"]["veracidad"] is None
    assert cuerpo["mejoras_frecuentes"][0] == {"texto": "Ofrece un botón", "veces": 2}
    assert cuerpo["ganadoras"] == []
    plano = json.dumps(cuerpo, ensure_ascii=False)
    for prohibido in (LEAD, "51999999002", "quiero info", "es el sábado", "Cuando ofreció"):
        assert prohibido not in plano


def test_el_resumen_pide_crm_coach(almacen, cuenta, cliente, mundo):
    for scopes in (["metrics:read"], ["chat:read", "crm:capturas"]):
        cabeza = servicio(almacen, cuenta, scopes)
        assert get(cliente, "/v1/coach/resumen-semana", cabeza).status_code == 403


def test_las_ganadoras_salen_como_borrador_solo_si_se_piden(almacen, cuenta, cliente):
    cid = conversacion(
        almacen,
        cuenta,
        [("ENTRANTE", "Hola, mi celular es 987654321", -10), ("SALIENTE", "Hola, ¿te ayudo?", 0)],
    )
    calificar(almacen, cuenta, cid, 95, ganadora=True)
    cabeza = servicio(almacen, cuenta, ["crm:coach"])
    sin = get(cliente, "/v1/coach/resumen-semana", cabeza, desde="2026-11-23", hasta="2026-11-29").json()
    assert sin["ganadoras"] == []
    con = get(
        cliente,
        "/v1/coach/resumen-semana",
        cabeza,
        desde="2026-11-23",
        hasta="2026-11-29",
        incluir_ganadoras=True,
    ).json()
    [ganadora] = con["ganadoras"]
    assert ganadora["total"] == 95 and "987654321" not in json.dumps(ganadora)
    assert [t["rol"] for t in ganadora["borrador"]] == ["persona", "bot"]
