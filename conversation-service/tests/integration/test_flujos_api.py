"""Spec 039, R4 (B-07): simular, ejecutar con una persona y ver las ejecuciones de un flujo desde el panel."""

import pytest
from fastapi.testclient import TestClient
from flujos_util import (
    GRACIAS,
    MIN,
    PLANTILLA,
    TEXTO,
    calendario_abierto,
    definicion_gratuita,
    estados,
    filas,
    flujo,
    plantillas,
    salidas,
)
from recorridos_util import CODIGO_A, Mundo, sembrar_version

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.flujos_recorrido import FlujosRecorrido
from renaser_conversacion.dominio.modelos import ahora
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.settings import Settings

PASOS = [
    {"tipo": "ESPERAR", "minutos": 15},
    {"tipo": "CONDICION", "condicion": "RESPONDIO", "si": [GRACIAS], "no": [PLANTILLA]},
    {"tipo": "ESPERAR", "minutos": 1500},
    TEXTO,
]


@pytest.fixture
def mundo(almacen, cuenta):
    return Mundo(almacen, cuenta, coordinador=Coordinador(Settings(_env_file=None, environment="test")))


@pytest.fixture
def api(almacen):
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        yield client


@pytest.fixture
def token(almacen, cuenta):
    return Autenticacion(almacen).alta_servicio(
        cuenta["ambito"], ["followup:read", "followup:write"], [cuenta["id"]]
    )


def ruta(mundo, accion, flujo_id="gracias"):
    return f"/v1/recorridos/{mundo.campanas[CODIGO_A]}/flujos/{flujo_id}/{accion}"


def cabeza(token, **extra):
    return {"Authorization": "Bearer " + token} | extra


async def con_persona(mundo, almacen, cuenta, activo=True, pasos=PASOS):
    plantillas(almacen, cuenta, "recordatorio_evento")
    calendario_abierto(almacen, cuenta)
    mundo.campana(
        definicion=definicion_gratuita(flujo(pasos, disparador="INSCRIPCION_CONFIRMADA", activo=activo))
    )
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    return mundo.recorridos()[0]


# ---- simular --------------------------------------------------------------------------------------------
async def test_simular_muestra_las_dos_ramas_y_los_motivos_sin_escribir_ni_enviar(
    mundo, almacen, cuenta, api, token
):
    await con_persona(mundo, almacen, cuenta)
    r = api.post(ruta(mundo, "simular"), headers=cabeza(token))
    assert r.status_code == 200, r.text
    cuerpo = r.json()
    assert (cuerpo["flujo"], cuerpo["activo"]) == ("gracias", True)
    por = {(p["paso"], p["rama"]): p for p in cuerpo["pasos"]}
    assert por[(0, None)]["tipo"] == "CONDICION" and por[(0, None)]["en_minutos"] == 15
    assert por[(1, "si")]["estado"] == "SALDRIA" and por[(1, "si")]["resumen"] == "¡Gracias por responder!"
    assert por[(2, "no")]["tipo"] == "ENVIAR_PLANTILLA" and por[(2, "no")]["estado"] == "SALDRIA"
    # tras la condición viene una espera de 25 h y un texto: por la rama «no» la ventana ya se cerró
    assert por[(3, "no")]["estado"] == "OMITIDO" and por[(3, "no")]["motivo"] == "ventana_cerrada"
    assert por[(3, "si")]["estado"] == "SALDRIA"
    assert "Ana" in por[(3, "si")]["resumen"]  # la persona imaginaria
    # nada se escribió ni se envió
    assert filas(almacen) == [] and salidas(almacen) == []


async def test_simular_dice_por_que_se_omitiria_un_paso(mundo, almacen, cuenta, api, token):
    pasos = [
        {"tipo": "ESPERAR", "minutos": 15},
        {"tipo": "ENVIAR_PLANTILLA", "plantilla": "no_aprobada"},
        {"tipo": "ENVIAR_TEXTO", "variantes": ["Entra: {{enlace}}"]},
        {"tipo": "ENVIAR_BIENVENIDA"},
    ]
    await con_persona(mundo, almacen, cuenta, pasos=pasos)
    pasos = api.post(ruta(mundo, "simular"), headers=cabeza(token)).json()["pasos"]
    assert [(p["tipo"], p["motivo"]) for p in pasos] == [
        ("ENVIAR_PLANTILLA", "plantilla_no_aprobada"),
        ("ENVIAR_TEXTO", "sin_dato"),
        ("ENVIAR_BIENVENIDA", "bienvenida_no_disponible"),
    ]


async def test_un_flujo_que_no_existe_es_404_y_sin_permiso_es_403(mundo, almacen, cuenta, api, token):
    await con_persona(mundo, almacen, cuenta)
    assert api.post(ruta(mundo, "simular", "otro"), headers=cabeza(token)).status_code == 404
    sin_permiso = Autenticacion(almacen).alta_servicio(cuenta["ambito"], ["chat:read"], [cuenta["id"]])
    assert api.post(ruta(mundo, "simular"), headers=cabeza(sin_permiso)).status_code == 403
    assert api.post(ruta(mundo, "simular")).status_code == 401


# ---- ejecutar con una persona -----------------------------------------------------------------------------
async def test_ejecutar_exige_el_flujo_activo_en_la_version_vigente(mundo, almacen, cuenta, api, token):
    rec = await con_persona(mundo, almacen, cuenta, activo=False)
    r = api.post(
        ruta(mundo, "ejecutar"),
        json={"recorrido_id": str(rec["id"])},
        headers=cabeza(token, **{"Idempotency-Key": "k1"}),
    )
    assert r.status_code == 409 and r.json()["code"] == "flujo_apagado"
    assert filas(almacen) == []
    # lo enciende una versión nueva y vigente
    sembrar_version(
        almacen,
        cuenta["ambito"],
        mundo.campanas[CODIGO_A],
        CODIGO_A,
        definicion_gratuita(flujo(PASOS, disparador="INSCRIPCION_CONFIRMADA")),
        version=2,
    )
    r = api.post(
        ruta(mundo, "ejecutar"),
        json={"recorrido_id": str(rec["id"])},
        headers=cabeza(token, **{"Idempotency-Key": "k1"}),
    )
    assert r.status_code == 202 and r.json() == {"filas": 1}


async def test_ejecutar_deja_el_mismo_registro_y_una_clave_repetida_no_duplica(
    mundo, almacen, cuenta, api, token
):
    rec = await con_persona(mundo, almacen, cuenta)
    cuerpo = {"recorrido_id": str(rec["id"])}
    r1 = api.post(ruta(mundo, "ejecutar"), json=cuerpo, headers=cabeza(token, **{"Idempotency-Key": "k1"}))
    r2 = api.post(ruta(mundo, "ejecutar"), json=cuerpo, headers=cabeza(token, **{"Idempotency-Key": "k1"}))
    assert (r1.json(), r2.json()) == ({"filas": 1}, {"filas": 0})
    assert [f["prueba"] for f in filas(almacen)] == [True]
    # el worker lo ejecuta con las reglas de siempre y queda en el registro
    w = FlujosRecorrido(almacen, reloj=lambda: ahora() + 20 * MIN)
    while w.una_vez():
        pass
    assert [e for _, e, _ in estados(almacen)][0] == "EVALUADO"
    assert len(salidas(almacen)) == 1 and salidas(almacen)[0]["contenido"]["type"] == "template"
    lista = api.get(ruta(mundo, "ejecuciones"), headers=cabeza(token))
    assert lista.status_code == 200
    items = lista.json()["items"]
    assert [(i["paso"], i["estado"]) for i in items][-2:] == [(0, "EVALUADO"), (2, "ENVIADO")] or {
        (i["paso"], i["estado"]) for i in items
    } >= {(0, "EVALUADO"), (2, "ENVIADO")}
    assert all(i["prueba"] for i in items)


async def test_ejecutar_con_un_recorrido_ajeno_o_cerrado_se_rechaza(mundo, almacen, cuenta, api, token):
    rec = await con_persona(mundo, almacen, cuenta)
    cabeza_ok = cabeza(token, **{"Idempotency-Key": "k"})
    assert (
        api.post(
            ruta(mundo, "ejecutar"), json={"recorrido_id": str(ahora().timestamp())}, headers=cabeza_ok
        ).status_code
        == 422
    )
    from uuid import uuid4

    assert (
        api.post(ruta(mundo, "ejecutar"), json={"recorrido_id": str(uuid4())}, headers=cabeza_ok).status_code
        == 404
    )
    with almacen.conexion() as conn:
        conn.execute("UPDATE recorrido SET abierto=false,motivo_cierre='TERMINADO',revision=revision+1")
    r = api.post(ruta(mundo, "ejecutar"), json={"recorrido_id": str(rec["id"])}, headers=cabeza_ok)
    assert r.status_code == 409 and r.json()["code"] == "recorrido_cerrado"


# ---- ejecuciones ------------------------------------------------------------------------------------------
async def test_las_ejecuciones_se_paginan_y_el_telefono_va_enmascarado(mundo, almacen, cuenta, api, token):
    rec = await con_persona(mundo, almacen, cuenta)
    w = FlujosRecorrido(almacen)
    with almacen.conexion() as conn:
        w.disparar_por_hecho(conn, {**rec, "tipo": "GRATUITO"}, "INSCRIPCION", "registro:r1", ahora())
    r = api.get(ruta(mundo, "ejecuciones"), headers=cabeza(token))
    cuerpo = r.json()
    assert r.status_code == 200 and cuerpo["siguiente"] is None
    [item] = cuerpo["items"]
    assert item["persona"] == "51*******01" and "999999001" not in r.text
    assert (item["descripcion"], item["estado"], item["prueba"]) == ("¿Respondió?", "PENDIENTE", False)
    assert api.get(ruta(mundo, "ejecuciones") + "?pagina=0", headers=cabeza(token)).status_code == 422
    assert api.get(ruta(mundo, "ejecuciones") + "?pagina=2", headers=cabeza(token)).json()["items"] == []


async def test_las_personas_del_recorrido_salen_enmascaradas_y_con_el_mismo_permiso(
    mundo, almacen, cuenta, api, token
):
    rec = await con_persona(mundo, almacen, cuenta)
    r = api.get(f"/v1/recorridos/{mundo.campanas[CODIGO_A]}/personas", headers=cabeza(token))
    assert r.status_code == 200 and "999999001" not in r.text
    [p] = r.json()["items"]
    assert p["recorrido_id"] == str(rec["id"]) and p["telefono_enmascarado"] == "51*******01"
    sin_permiso = Autenticacion(almacen).alta_servicio(cuenta["ambito"], ["chat:read"], [cuenta["id"]])
    assert (
        api.get(
            f"/v1/recorridos/{mundo.campanas[CODIGO_A]}/personas", headers=cabeza(sin_permiso)
        ).status_code
        == 403
    )
    with almacen.conexion() as conn:  # un recorrido cerrado ya no se ofrece
        conn.execute("UPDATE recorrido SET abierto=false,motivo_cierre='TERMINADO',revision=revision+1")
    assert (
        api.get(f"/v1/recorridos/{mundo.campanas[CODIGO_A]}/personas", headers=cabeza(token)).json()["items"]
        == []
    )
