"""T027: calendario de contacto en POST /v1/envios (3 campañas, tope 1/día, transaccional primero, 21:30)."""

from datetime import UTC, datetime, timedelta
from zoneinfo import ZoneInfo

import pytest
from conftest import entrada
from fastapi.testclient import TestClient
from psycopg.types.json import Jsonb
from test_api_envios import TELEFONO, enviar, plantilla, solicitud

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio import envios_crm
from renaser_conversacion.dominio.modelos import ahora, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion

LIMA = ZoneInfo("America/Lima")


@pytest.fixture
def api(almacen, cuenta):
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        yield client


@pytest.fixture
def token(almacen, cuenta):
    return Autenticacion(almacen).alta_servicio(cuenta["ambito"], ["channel:send"], [cuenta["id"]])


def lima_reciente(h, mi=0) -> datetime:
    """Última vez que fueron las h:mi en Lima (pasado, para que la ventana de 24 h siga abierta)."""
    t = datetime.now(LIMA).replace(hour=h, minute=mi, second=0, microsecond=0)
    if t > datetime.now(LIMA):
        t -= timedelta(days=1)
    return t.astimezone(UTC)


def manana_8(t) -> datetime:
    return (t.astimezone(LIMA) + timedelta(days=1)).replace(hour=8, minute=0, second=0, microsecond=0)


@pytest.fixture
def reloj(monkeypatch):
    estado = {"t": lima_reciente(10)}
    monkeypatch.setattr(envios_crm, "ahora", lambda: estado["t"])
    return estado


def consentimiento(almacen, cuenta):
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO autorizacion_envio(id,ambito,cuenta_id,interlocutor,finalidad,evidencia,
            valid_until)
            VALUES(%s,%s,%s,%s,'CAMPANA',%s,%s)""",
            (
                nuevo_id(),
                cuenta["ambito"],
                cuenta["id"],
                TELEFONO,
                Jsonb({"texto": "Acepto novedades", "version": "v1", "origen": "WHATSAPP"}),
                ahora() + timedelta(days=30),
            ),
        )


def pedido(cuenta, reloj, origen, contenido=None, campana=None):
    cuerpo = solicitud(cuenta, origen, contenido)
    cuerpo["valid_until"] = (reloj["t"] + timedelta(minutes=10)).isoformat()
    cuerpo["campaign_id"] = str(campana or nuevo_id())
    return cuerpo


def decisiones(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM calendario_decision ORDER BY en, id").fetchall()


def preparar(almacen, cuenta):
    almacen.ingresar([entrada("m1")])
    consentimiento(almacen, cuenta)
    return plantilla(almacen, cuenta, "CAMPANA", "campana_ficticia")


def test_tres_campanas_el_mismo_dia_solo_sale_una(almacen, cuenta, api, token, reloj):
    contenido = preparar(almacen, cuenta)
    r = [enviar(api, token, pedido(cuenta, reloj, "CAMPANA", contenido)) for _ in range(3)]
    assert [x.json()["execution"] for x in r] == ["PENDIENTE", "RECHAZADO", "RECHAZADO"]
    for x in r[1:]:
        assert x.json()["reason"] == "calendario_tope_persona"
        assert datetime.fromisoformat(x.json()["retry_after"]) == manana_8(reloj["t"])
    assert r[0].json()["retry_after"] is None
    assert [d["decision"] for d in decisiones(almacen)] == ["PERMITIDO", "REPROGRAMADO", "REPROGRAMADO"]
    assert all(d["campana_id"] and d["clase"] == "COMERCIAL" for d in decisiones(almacen))


def test_el_reintento_devuelve_el_mismo_retry_after(almacen, cuenta, api, token, reloj):
    contenido = preparar(almacen, cuenta)
    enviar(api, token, pedido(cuenta, reloj, "CAMPANA", contenido))
    cuerpo = pedido(cuenta, reloj, "CAMPANA", contenido)
    primero = enviar(api, token, cuerpo)
    otra = enviar(api, token, cuerpo)
    assert otra.status_code == 200 and otra.json() == primero.json()
    assert primero.json()["retry_after"] is not None
    assert len(decisiones(almacen)) == 2


def test_transaccional_pasa_aunque_el_tope_comercial_este_lleno(almacen, cuenta, api, token, reloj):
    contenido = preparar(almacen, cuenta)
    enviar(api, token, pedido(cuenta, reloj, "CAMPANA", contenido))
    r = enviar(api, token, pedido(cuenta, reloj, "AGENDA"))
    assert r.json()["execution"] == "PENDIENTE"


def test_transaccional_pendiente_reserva_el_cupo_comercial(almacen, cuenta, api, token, reloj):
    contenido = preparar(almacen, cuenta)
    t = enviar(api, token, pedido(cuenta, reloj, "INSCRIPCION"))
    assert t.json()["execution"] == "PENDIENTE"
    c = enviar(api, token, pedido(cuenta, reloj, "CAMPANA", contenido))
    assert c.json()["reason"] == "calendario_tope_persona"


def test_21_30_se_reprograma_a_las_8(almacen, cuenta, api, token, reloj):
    preparar(almacen, cuenta)
    reloj["t"] = lima_reciente(21, 30)
    r = enviar(api, token, pedido(cuenta, reloj, "AGENDA"))
    assert r.json()["reason"] == "calendario_fuera_de_horario"
    assert datetime.fromisoformat(r.json()["retry_after"]) == manana_8(reloj["t"])


def test_tope_transaccional_del_dia(almacen, cuenta, api, token, reloj):
    preparar(almacen, cuenta)
    r = [enviar(api, token, pedido(cuenta, reloj, "AGENDA")) for _ in range(4)]
    assert [x.json()["execution"] for x in r] == ["PENDIENTE"] * 3 + ["RECHAZADO"]
    assert r[3].json()["reason"] == "calendario_tope_transaccional"


def test_respuesta_y_baja_no_son_calendario(almacen, cuenta, api, token, reloj):
    preparar(almacen, cuenta)
    reloj["t"] = lima_reciente(23)
    r = enviar(api, token, pedido(cuenta, reloj, "RESPUESTA"))
    assert r.json()["reason"] != "calendario_fuera_de_horario"
    with almacen.conexion() as conn:
        conn.execute(
            "INSERT INTO supresion(id,ambito,interlocutor,motivo,procedencia)"
            " VALUES(%s,%s,%s,'BAJA','prueba')",
            (nuevo_id(), cuenta["ambito"], TELEFONO),
        )
    assert enviar(api, token, pedido(cuenta, reloj, "AGENDA")).json()["reason"] == "baja"


def test_una_regla_posterior_no_gasta_el_cupo(almacen, cuenta, api, token, reloj):
    contenido = preparar(almacen, cuenta)
    sin_plantilla = {"type": "template", "name": "no_existe", "language": "es", "variables": {}}
    r = enviar(api, token, pedido(cuenta, reloj, "CAMPANA", sin_plantilla))
    assert r.json()["reason"] == "plantilla_no_aprobada"
    assert decisiones(almacen) == []
    assert enviar(api, token, pedido(cuenta, reloj, "CAMPANA", contenido)).json()["execution"] == "PENDIENTE"


def test_la_configuracion_de_la_cuenta_manda(almacen, cuenta, api, token, reloj):
    contenido = preparar(almacen, cuenta)
    with almacen.conexion() as conn:
        conn.execute(
            "INSERT INTO calendario_contacto(cuenta_id,tope_comercial_dia,tope_comercial_semana)"
            " VALUES(%s,2,5)",
            (cuenta["id"],),
        )
    r = [enviar(api, token, pedido(cuenta, reloj, "CAMPANA", contenido)) for _ in range(3)]
    assert [x.json()["execution"] for x in r] == ["PENDIENTE", "PENDIENTE", "RECHAZADO"]
