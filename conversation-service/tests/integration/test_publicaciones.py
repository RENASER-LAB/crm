"""T034: publicación de conocimiento aprobado, idempotente y sin regresiones de revisión."""

import asyncio
from concurrent.futures import ThreadPoolExecutor
from datetime import timedelta

import pytest
from conftest import entrada
from fastapi.testclient import TestClient

from renaser_conversacion.agentes.conocimiento import publicaciones
from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.modelos import ahora, digest, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.workers.turnos import Turnos

ENTIDAD = nuevo_id()


def sobre(
    revision=1,
    *,
    retired=False,
    respuesta="El horario ficticio es de 09:00 a 17:00.",
    entidad="faq-horario",
    entity_id=None,
    source="crm-vault",
    approved_by="coordinacion-crm",
    content_type="FAQ",
    valid_until=None,
    **cambios,
):
    payload = {
        "source": source,
        "external_entity": entidad,
        "revision": revision,
        "published_at": (ahora() - timedelta(minutes=1)).isoformat(),
        "retired": retired,
        "content": {"type": content_type, "palabras": ["horario"], "respuesta": respuesta, "facts": {}},
        "approved_by": approved_by,
    }
    if valid_until:
        payload["valid_until"] = valid_until.isoformat()
    datos = {
        "schema_version": 1,
        "event_id": str(nuevo_id()),
        "type": "conocimiento.publicado",
        "origin": source,
        "occurred_at": ahora().isoformat(),
        "ambito": "renaser-demo",
        "entity_type": "publicacion",
        "entity_id": str(entity_id or ENTIDAD),
        "entity_version": revision,
        "correlation_id": str(nuevo_id()),
        "payload": payload,
        "payload_hash": digest(payload),
    }
    return datos | cambios


@pytest.fixture
def api(almacen, cuenta):
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        yield client


@pytest.fixture
def token(almacen, cuenta):
    return Autenticacion(almacen).alta_servicio(cuenta["ambito"], ["knowledge:publish"], [cuenta["id"]])


def publicar(api, token, cuerpo, clave=None):
    return api.post(
        "/v1/publicaciones",
        json=cuerpo,
        headers={"Authorization": "Bearer " + token, "Idempotency-Key": clave or cuerpo["event_id"]},
    )


def vigentes(almacen):
    with almacen.conexion() as conn:
        return publicaciones(conn, "renaser-demo")


def test_publicacion_aprobada_se_usa_en_la_respuesta(almacen, cuenta, api, token):
    r = publicar(api, token, sobre())
    assert r.status_code == 200, r.text
    assert r.json()["estado"] == "APLICADO" and r.json()["revision"] == 1
    [p] = vigentes(almacen)
    assert p["fuente"] == "crm-vault" and p["approved_by"] == "coordinacion-crm"
    almacen.ingresar([entrada("m1", "¿Cuál es el horario?")])
    assert asyncio.run(Turnos(almacen, Coordinador(almacen.settings)).una_vez())
    with almacen.conexion() as conn:
        envio = conn.execute("SELECT contenido FROM envio").fetchone()
        accion = conn.execute("SELECT * FROM auditoria WHERE accion='publicacion:publicar'").fetchone()
    assert envio["contenido"]["body"] == "El horario ficticio es de 09:00 a 17:00."
    assert accion["datos"]["approved_by"] == "coordinacion-crm"


def test_sobre_repetido_devuelve_el_mismo_resultado_y_otro_contenido_es_conflicto(almacen, api, token):
    cuerpo = sobre()
    resultados = {publicar(api, token, cuerpo).text for _ in range(100)}
    assert len(resultados) == 1
    otro = sobre(respuesta="Otro horario") | {"event_id": cuerpo["event_id"]}
    r = publicar(api, token, otro)
    assert r.status_code == 409 and r.json()["code"] == "idempotencia_conflicto"
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM publicacion").fetchone()["n"] == 1
        assert conn.execute("SELECT count(*) AS n FROM evento_recibido").fetchone()["n"] == 1


def test_clave_debe_ser_el_event_id(api, token):
    r = publicar(api, token, sobre(), clave=str(nuevo_id()))
    assert r.status_code == 422 and r.json()["code"] == "clave_invalida"


def test_revision_anterior_se_rechaza_de_forma_durable(almacen, api, token):
    assert publicar(api, token, sobre(3, respuesta="Revisión tres")).json()["estado"] == "APLICADO"
    vieja = sobre(2, respuesta="Revisión dos")
    for _ in range(3):
        r = publicar(api, token, vieja)
        assert r.status_code == 200
        assert r.json()["estado"] == "RECHAZADO" and r.json()["reason"] == "revision_anterior"
    [p] = vigentes(almacen)
    assert p["revision"] == 3 and p["contenido"]["respuesta"] == "Revisión tres"


def test_retirada_deja_de_responder_y_no_revive_con_revision_vieja(almacen, api, token):
    assert publicar(api, token, sobre(1)).json()["estado"] == "APLICADO"
    assert publicar(api, token, sobre(2, retired=True)).json()["estado"] == "APLICADO"
    assert vigentes(almacen) == []
    r = publicar(api, token, sobre(1, respuesta="Reenvío tardío"))
    assert r.json()["estado"] == "RECHAZADO" and r.json()["reason"] == "publicacion_retirada"
    assert vigentes(almacen) == []
    assert publicar(api, token, sobre(3, respuesta="Nuevo horario")).json()["estado"] == "APLICADO"
    [p] = vigentes(almacen)
    assert p["revision"] == 3 and p["contenido"]["respuesta"] == "Nuevo horario"


def test_misma_revision_distinta_es_conflicto_e_identica_es_duplicado(almacen, api, token):
    original = sobre(1)
    assert publicar(api, token, original).json()["estado"] == "APLICADO"
    r = publicar(api, token, sobre(1, respuesta="Cambio sin nueva revisión"))
    assert r.json()["estado"] == "CONFLICTO" and r.json()["reason"] == "revision_distinta"
    copia = original | {"event_id": str(nuevo_id()), "correlation_id": str(nuevo_id())}
    r = publicar(api, token, copia)
    assert r.json()["estado"] == "APLICADO" and r.json()["reason"] == "duplicado"
    r = publicar(api, token, sobre(2, entity_id=nuevo_id()))
    assert r.json()["estado"] == "CONFLICTO" and r.json()["reason"] == "entidad_distinta"
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM publicacion").fetchone()["n"] == 1


@pytest.mark.parametrize(
    ("cambios", "codigo"),
    [
        ({"origin": "otra-fuente"}, "publicacion_invalida"),
        ({"entity_version": 2}, "publicacion_invalida"),
        ({"type": "observacion.captada"}, "publicacion_invalida"),
        ({"payload_hash": "0" * 64}, "peticion_invalida"),
    ],
)
def test_sobre_incoherente_se_rechaza(almacen, api, token, cambios, codigo):
    r = publicar(api, token, sobre() | cambios)
    assert r.status_code == 422 and r.json()["code"] == codigo
    assert vigentes(almacen) == []


def test_conocimiento_dinamico_exige_caducidad_y_vencido_no_se_usa(almacen, api, token):
    r = publicar(api, token, sobre(content_type="EVENTO"))
    assert r.status_code == 422 and r.json()["code"] == "publicacion_invalida"
    cuerpo = sobre(content_type="EVENTO", valid_until=ahora() + timedelta(seconds=1))
    cuerpo["payload"]["published_at"] = (ahora() - timedelta(days=2)).isoformat()
    cuerpo["payload_hash"] = digest(cuerpo["payload"])
    assert publicar(api, token, cuerpo).json()["estado"] == "APLICADO"
    with almacen.conexion() as conn:
        conn.execute("SELECT pg_sleep(1.1)")
    assert vigentes(almacen) == []


def test_aprobacion_requiere_permiso_vigente_y_ambito(almacen, cuenta, api, token):
    sin_permiso = Autenticacion(almacen).alta_servicio(cuenta["ambito"], ["chat:read"], [cuenta["id"]])
    assert publicar(api, sin_permiso, sobre()).status_code == 403
    assert publicar(api, token, sobre(ambito="otro-ambito")).status_code == 403
    r = api.post("/v1/publicaciones", json=sobre(), headers={"Idempotency-Key": "x"})
    assert r.status_code == 401
    Autenticacion(almacen).revocar_servicio(token)
    assert publicar(api, token, sobre()).status_code == 401
    assert vigentes(almacen) == []


def test_operador_aprueba_solo_en_nombre_propio_y_con_csrf(almacen, cuenta, api):
    Autenticacion(almacen).alta_operador(
        cuenta["ambito"], "editora", "solo-pruebas-12345678", ["knowledge:publish"], [cuenta["id"]]
    )
    sesion = api.post("/v1/sesion", json={"login": "editora", "password": "solo-pruebas-12345678"})
    csrf = sesion.json()["csrf_token"]
    ajeno = sobre(source="consola", approved_by="otra-persona")
    r = api.post(
        "/v1/publicaciones", json=ajeno, headers={"Idempotency-Key": ajeno["event_id"], "X-CSRF-Token": csrf}
    )
    assert r.status_code == 403 and r.json()["code"] == "aprobacion_ajena"
    propio = sobre(source="consola", approved_by="editora")
    r = api.post("/v1/publicaciones", json=propio, headers={"Idempotency-Key": propio["event_id"]})
    assert r.status_code == 403 and r.json()["code"] == "csrf_invalido"
    r = api.post(
        "/v1/publicaciones",
        json=propio,
        headers={"Idempotency-Key": propio["event_id"], "X-CSRF-Token": csrf},
    )
    assert r.status_code == 200 and r.json()["estado"] == "APLICADO"


def test_revisiones_concurrentes_conservan_la_mayor(almacen, api, token):
    cuerpos = [sobre(n, respuesta=f"Revisión {n}") for n in range(1, 21)]
    with ThreadPoolExecutor(max_workers=8) as executor:
        respuestas = list(executor.map(lambda c: publicar(api, token, c), reversed(cuerpos)))
    assert all(r.status_code == 200 for r in respuestas)
    assert {r.json()["estado"] for r in respuestas} <= {"APLICADO", "RECHAZADO"}
    [p] = vigentes(almacen)
    assert p["revision"] == 20
