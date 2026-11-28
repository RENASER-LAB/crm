"""B-06 (spec 040, C8, FR-39): el CRM empuja quién es cliente de cada número; el bot solo guarda la copia."""

import time

import pytest
from fastapi.testclient import TestClient

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.modelos import ahora, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion

ANA, LUIS = "51999999001", "51999999002"


@pytest.fixture
def api(almacen, cuenta):
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        yield client


def token_de(almacen, cuenta, scopes=("numeros:admin",)):
    return Autenticacion(almacen).alta_servicio(cuenta["ambito"], list(scopes), [cuenta["id"]])


@pytest.fixture
def token(almacen, cuenta):
    return token_de(almacen, cuenta)


def cabeceras(token):
    return {"Authorization": "Bearer " + token}


def aplicar(api, token, cuenta, *cambios):
    cuerpo = {"account_id": str(cuenta["id"]), "cambios": list(cambios)}
    return api.post("/v1/clientes/aplicar", json=cuerpo, headers=cabeceras(token))


def reconciliar(api, token, cuenta, *clientes):
    cuerpo = {"account_id": str(cuenta["id"]), "clientes": list(clientes)}
    return api.post("/v1/clientes/reconciliar", json=cuerpo, headers=cabeceras(token))


def alta(tel=ANA, programa="Programa A", fecha=None):
    return {"interlocutor": tel, "programa": programa, "accion": "ALTA"} | (
        {"comprado_en": fecha} if fecha else {}
    )


def baja(tel=ANA, programa="Programa A"):
    return {"interlocutor": tel, "programa": programa, "accion": "BAJA"}


def cliente(tel=ANA, programa="Programa A", fecha=None):
    return {"interlocutor": tel, "programa": programa} | ({"comprado_en": fecha} if fecha else {})


def filas(almacen):
    with almacen.conexion() as conn:
        return conn.execute(
            "SELECT interlocutor,programa,comprado_en,saludado_en FROM cliente_cuenta ORDER BY 1,2"
        ).fetchall()


def test_aplicar_da_de_alta_y_repetir_no_cambia_nada(almacen, cuenta, api, token):
    r = aplicar(api, token, cuenta, alta(fecha="2030-01-15"), alta(LUIS, "Programa B"))
    assert r.status_code == 200 and r.json() == {"altas": 2, "actualizadas": 0, "bajas": 0, "sin_efecto": 0}
    for _ in range(3):
        again = aplicar(api, token, cuenta, alta(fecha="2030-01-15"), alta(LUIS, "Programa B"))
        assert again.json() == {"altas": 0, "actualizadas": 0, "bajas": 0, "sin_efecto": 2}
    assert [(f["interlocutor"], f["programa"]) for f in filas(almacen)] == [
        (ANA, "Programa A"),
        (LUIS, "Programa B"),
    ]
    assert str(filas(almacen)[0]["comprado_en"]) == "2030-01-15"


def test_cambiar_la_fecha_actualiza_y_conserva_cuando_se_le_saludo(almacen, cuenta, api, token):
    aplicar(api, token, cuenta, alta())
    with almacen.conexion() as conn:
        conn.execute("UPDATE cliente_cuenta SET saludado_en=%s", (ahora(),))
    r = aplicar(api, token, cuenta, alta(fecha="2030-02-01"))
    assert r.json()["actualizadas"] == 1
    [f] = filas(almacen)
    assert str(f["comprado_en"]) == "2030-02-01" and f["saludado_en"] is not None


def test_la_baja_quita_solo_ese_programa_y_repetirla_no_falla(almacen, cuenta, api, token):
    aplicar(api, token, cuenta, alta(programa="A"), alta(programa="B"))
    assert aplicar(api, token, cuenta, baja(programa="A")).json()["bajas"] == 1
    assert aplicar(api, token, cuenta, baja(programa="A")).json() == {
        "altas": 0,
        "actualizadas": 0,
        "bajas": 0,
        "sin_efecto": 1,
    }
    assert [f["programa"] for f in filas(almacen)] == ["B"]


def test_reconciliar_reemplaza_lo_del_numero_y_conserva_saludado_en(almacen, cuenta, api, token):
    aplicar(api, token, cuenta, alta(programa="A"), alta(LUIS, "B"), alta("51999999003", "C"))
    marca = ahora()
    with almacen.conexion() as conn:
        conn.execute("UPDATE cliente_cuenta SET saludado_en=%s WHERE interlocutor=%s", (marca, ANA))
    r = reconciliar(api, token, cuenta, cliente(programa="A"), cliente("51999999004", "D"))
    assert r.json() == {"total": 2, "altas": 1, "bajas": 2}
    assert [(f["interlocutor"], f["programa"]) for f in filas(almacen)] == [(ANA, "A"), ("51999999004", "D")]
    assert filas(almacen)[0]["saludado_en"] == marca
    assert reconciliar(api, token, cuenta, cliente(programa="A"), cliente("51999999004", "D")).json() == {
        "total": 2,
        "altas": 0,
        "bajas": 0,
    }


def test_reconciliar_con_lista_vacia_deja_el_numero_sin_clientes(almacen, cuenta, api, token):
    aplicar(api, token, cuenta, alta())
    assert reconciliar(api, token, cuenta).json() == {"total": 0, "altas": 0, "bajas": 1}
    assert filas(almacen) == []


def test_reconciliar_un_numero_no_toca_los_clientes_de_otro(almacen, cuenta, api, token):
    otra = almacen.crear_cuenta(cuenta["ambito"], "222", "NUEVO")
    ambos = Autenticacion(almacen).alta_servicio(
        cuenta["ambito"], ["numeros:admin"], [cuenta["id"], otra["id"]]
    )
    aplicar(api, ambos, cuenta, alta())
    aplicar(api, ambos, otra, alta())
    reconciliar(api, ambos, cuenta)
    with almacen.conexion() as conn:
        restantes = conn.execute("SELECT cuenta_id FROM cliente_cuenta").fetchall()
    assert [f["cuenta_id"] for f in restantes] == [otra["id"]]


def test_una_cuenta_que_no_es_del_actor_o_no_existe_se_niega(almacen, cuenta, api, token):
    otra = almacen.crear_cuenta(cuenta["ambito"], "222", "NUEVO")
    assert aplicar(api, token, otra, alta()).status_code == 403
    assert reconciliar(api, token, {"id": nuevo_id()}).status_code == 404
    assert filas(almacen) == []


def test_sin_credencial_o_sin_el_scope_no_entra(almacen, cuenta, api):
    sin_token = {"account_id": str(cuenta["id"]), "cambios": [alta()]}
    assert api.post("/v1/clientes/aplicar", json=sin_token).status_code == 401
    sin_scope = token_de(almacen, cuenta, ("chat:read",))
    assert aplicar(api, sin_scope, cuenta, alta()).status_code == 403
    assert filas(almacen) == []


@pytest.mark.parametrize(
    "mala",
    [
        alta(tel="no-es-un-numero"),
        alta(programa="   "),
        alta(programa="x" * 121),
        alta(fecha="31/01/2030"),
        {"interlocutor": ANA, "programa": "A", "accion": "OTRA"},
    ],
)
def test_un_cambio_mal_formado_se_rechaza_y_no_aplica_nada(almacen, cuenta, api, token, mala):
    r = aplicar(api, token, cuenta, alta(LUIS, "Buena"), mala)
    assert r.status_code == 422 and filas(almacen) == []


def test_un_lote_de_cinco_mil_entra_de_una_vez_y_seis_mil_no(almacen, cuenta, api, token):
    lote = [alta(f"5198{n:07d}", "Programa") for n in range(5000)]
    inicio = time.monotonic()
    r = aplicar(api, token, cuenta, *lote)
    assert r.status_code == 200 and r.json()["altas"] == 5000 and time.monotonic() - inicio < 60
    assert aplicar(api, token, cuenta, *[alta(f"5197{n:07d}") for n in range(5001)]).status_code == 422
    assert reconciliar(
        api, token, cuenta, *[cliente(f"5198{n:07d}", "Programa") for n in range(5000)]
    ).json() == {
        "total": 5000,
        "altas": 0,
        "bajas": 0,
    }
