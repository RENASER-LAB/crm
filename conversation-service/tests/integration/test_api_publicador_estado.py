"""G2 (spec 044): `GET /v1/publicador/estado` cuenta lo del publicador sin teléfonos."""

import pytest
from fastapi.testclient import TestClient

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.modelos import nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion


@pytest.fixture
def api(almacen):
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        yield client


def _pedir(api, almacen, cuenta, scopes=("chat:read",)):
    token = Autenticacion(almacen).alta_servicio(cuenta["ambito"], list(scopes), [cuenta["id"]])
    return api.get(
        "/v1/publicador/estado",
        params={"account_id": str(cuenta["id"])},
        headers={"Authorization": "Bearer " + token},
    )


def test_sin_nada_todo_es_cero_y_dice_el_modo(almacen, cuenta, api):
    r = _pedir(api, almacen, cuenta)
    assert r.status_code == 200, r.text
    assert r.json() == {"modo": "apagado", "entregadas": 0, "sin_marcar": 0, "marcadas": 0, "fallidas": 0}


def test_cuenta_las_publicaciones_por_su_estado_sin_telefonos(almacen, cuenta, api):
    con_estado = [("ENTREGADA",), ("ENTREGADA", "PUBLICADA"), ("FALLIDA",)]
    with almacen.conexion() as conn:
        for estados in con_estado:
            pub = nuevo_id()
            for estado in estados:
                conn.execute(
                    "INSERT INTO estado_publicacion_envio(id,publicacion_id,estado,ocurrio_en) "
                    "VALUES(%s,%s,%s,now())",
                    (nuevo_id(), pub, estado),
                )
    r = _pedir(api, almacen, cuenta)
    assert r.json() == {"modo": "apagado", "entregadas": 2, "sin_marcar": 1, "marcadas": 1, "fallidas": 1}
    assert "519" not in r.text


def test_sin_el_alcance_de_lectura_se_rechaza(almacen, cuenta, api):
    assert _pedir(api, almacen, cuenta, ("channel:send",)).status_code in (401, 403)


def test_sin_credencial_se_rechaza(api, cuenta):
    assert api.get("/v1/publicador/estado", params={"account_id": str(cuenta["id"])}).status_code == 401
