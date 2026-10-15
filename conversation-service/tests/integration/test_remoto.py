"""El bot delega al portero los envíos de redes (CanalRemoto) y WhatsApp sigue igual."""

from datetime import timedelta

import pytest
from fastapi.testclient import TestClient
from redes_util import (
    INTERLOCUTOR,
    cabeceras,
    cuenta_instagram,
    disparo,
    filas,
    token_servicio,
)

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.modelos import nuevo_id
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.infraestructura.remoto import PorteroFalso, cuerpo_envio, remoto_configurado
from renaser_conversacion.workers.envios import Despachador


@pytest.fixture
def ig(almacen):
    return cuenta_instagram(almacen)


@pytest.fixture
def api(almacen, ig):
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        yield client


@pytest.fixture
def token(almacen, ig):
    return token_servicio(almacen, ig)


def _enviar_disparo(api, token, **kw):
    e = disparo(**kw)
    r = api.post("/v1/redes/eventos", json=e, headers=cabeceras(token, e["evento_id"]))
    assert r.status_code == 200, r.text
    return e, r


def _estado(almacen):
    [envio] = filas(almacen, "envio")
    return envio


def test_disparo_crea_un_envio_remoto_con_ventana_de_siete_dias(almacen, api, token):
    e, r = _enviar_disparo(api, token)
    assert r.json() == {"aceptados": 1, "duplicados": 0}
    envio = _estado(almacen)
    assert envio["destino_remoto"] == "portero" and envio["estado"] == "PENDIENTE"
    assert envio["contexto"]["comentario_id"] == "c1" and envio["contexto"]["ventana"] == "PRIVADA_7D"
    # Un comentario no abre las 24 h: la persona todavía no escribió nada.
    [convo] = filas(almacen, "conversacion")
    assert convo["ultima_entrada"] is None


def test_el_despachador_encola_en_el_portero_y_espera_el_acuse(almacen, api, token):
    _enviar_disparo(api, token)
    portero = PorteroFalso()
    assert Despachador(almacen, MetaFake(), portero).una_vez()
    envio = _estado(almacen)
    assert envio["estado"] == "DESPACHANDO" and envio["lease_until"] is not None
    [recibido] = portero.recibidos
    assert recibido["red"] == "instagram" and recibido["persona"] == "9001"
    assert recibido["comentario_id"] == "c1" and recibido["cuenta_externa"] == "17841400000001"
    assert recibido["envio_id"] == str(envio["id"]) and recibido["contenido"]["type"] == "interactive"
    # Sin acuse no se reenvía: el siguiente barrido no vuelve a llamar al portero.
    assert not Despachador(almacen, MetaFake(), portero).una_vez()
    assert len(portero.recibidos) == 1

    r = api.post(
        "/v1/acuses",
        json={"envio_id": str(envio["id"]), "estado": "ENTREGADO", "id_externo": "ig-msg-1"},
        headers=cabeceras(token),
    )
    assert r.status_code == 200 and r.json()["execution"] == "ACEPTADO"
    envio = _estado(almacen)
    assert envio["estado"] == "ACEPTADO" and envio["provider_id"] == "ig-msg-1"
    # Repetir el acuse no cambia nada.
    revision = envio["revision"]
    api.post(
        "/v1/acuses", json={"envio_id": str(envio["id"]), "estado": "ENTREGADO"}, headers=cabeceras(token)
    )
    assert _estado(almacen)["revision"] == revision


def test_acuse_de_rechazo_deja_el_motivo(almacen, api, token):
    _enviar_disparo(api, token)
    Despachador(almacen, MetaFake(), PorteroFalso()).una_vez()
    envio = _estado(almacen)
    r = api.post(
        "/v1/acuses",
        json={"envio_id": str(envio["id"]), "estado": "RECHAZADO", "motivo": "fuera_de_ventana"},
        headers=cabeceras(token),
    )
    assert r.json()["execution"] == "RECHAZADO"
    assert _estado(almacen)["motivo"] == "fuera_de_ventana"


def test_sin_acuse_a_tiempo_queda_incierto_y_no_se_reenvia(almacen, api, token):
    _enviar_disparo(api, token)
    portero = PorteroFalso()
    Despachador(almacen, MetaFake(), portero).una_vez()
    with almacen.conexion() as conn:
        conn.execute("UPDATE envio SET lease_until=now()-interval '1 second'")
    Despachador(almacen, MetaFake(), portero).una_vez()
    envio = _estado(almacen)
    assert envio["estado"] == "INCIERTO" and envio["motivo"] == "lease_despacho_vencido"
    assert len(portero.recibidos) == 1
    # Un acuse tardío de entrega concilia sin repetir el envío.
    api.post(
        "/v1/acuses",
        json={"envio_id": str(envio["id"]), "estado": "ENTREGADO", "id_externo": "ig-9"},
        headers=cabeceras(token),
    )
    assert _estado(almacen)["estado"] == "ACEPTADO"


def test_portero_caido_o_incierto_no_reintenta_a_ciegas(almacen, api, token):
    _enviar_disparo(api, token)
    portero = PorteroFalso(fallar=True)
    Despachador(almacen, MetaFake(), portero).una_vez()
    assert _estado(almacen)["estado"] == "INCIERTO"
    assert portero.recibidos == []


def test_rechazo_definitivo_del_portero(almacen, api, token):
    _enviar_disparo(api, token)
    Despachador(almacen, MetaFake(), PorteroFalso(rechazar="cuenta_pausada")).una_vez()
    envio = _estado(almacen)
    assert envio["estado"] == "RECHAZADO" and envio["motivo"] == "cuenta_pausada"


def test_sin_portero_configurado_no_se_envia(almacen, api, token):
    _enviar_disparo(api, token)
    assert Despachador(almacen, MetaFake()).una_vez()
    assert _estado(almacen)["motivo"] == "portero_no_configurado"


def test_comentario_de_hace_mas_de_siete_dias_no_sale(almacen, api, token):
    _enviar_disparo(api, token, hace=timedelta(days=8))
    portero = PorteroFalso()
    Despachador(almacen, MetaFake(), portero).una_vez()
    envio = _estado(almacen)
    assert envio["estado"] == "RECHAZADO" and envio["motivo"] in ("ventana_cerrada", "autorizacion_caducada")
    assert portero.recibidos == []


def test_baja_impide_el_envio_pendiente(almacen, api, token, ig):
    _enviar_disparo(api, token)
    with almacen.conexion() as conn:
        conn.execute(
            "INSERT INTO supresion(id,ambito,interlocutor,motivo,procedencia) VALUES(%s,%s,%s,'BAJA','test')",
            (nuevo_id(), ig["ambito"], INTERLOCUTOR),
        )
    portero = PorteroFalso()
    Despachador(almacen, MetaFake(), portero).una_vez()
    assert _estado(almacen)["motivo"] == "baja" and portero.recibidos == []


def test_ingreso_idempotente_y_credencial_acotada(almacen, api, token):
    e, _ = _enviar_disparo(api, token)
    r = api.post("/v1/redes/eventos", json=e, headers=cabeceras(token, e["evento_id"]))
    assert r.json() == {"aceptados": 0, "duplicados": 1}
    assert len(filas(almacen, "envio")) == 1
    cambiado = e | {"comentario_id": "otro"}
    assert (
        api.post("/v1/redes/eventos", json=cambiado, headers=cabeceras(token, e["evento_id"])).status_code
        == 409
    )
    assert api.post("/v1/redes/eventos", json=e, headers=cabeceras(token, "otra-clave")).status_code == 422
    assert api.post("/v1/redes/eventos", json=e).status_code == 401
    ajeno = e | {"evento_id": "instagram:999:x", "cuenta_externa": "999"}
    assert (
        api.post("/v1/redes/eventos", json=ajeno, headers=cabeceras(token, "instagram:999:x")).status_code
        == 403
    )


def test_configuracion_del_canal_remoto():
    assert remoto_configurado({}) is None
    with pytest.raises(RuntimeError):
        remoto_configurado({"PORTERO_URL": "http://portero:8081"})
    with pytest.raises(RuntimeError):
        remoto_configurado({"PORTERO_URL": "portero", "PORTERO_SERVICIO_TOKEN": "x"})
    r = remoto_configurado({"PORTERO_URL": "http://portero:8081", "PORTERO_SERVICIO_TOKEN": "x"})
    assert r.plazo_acuse_s == 900


def test_cuerpo_del_envio_no_lleva_politica_del_bot():
    cuerpo = cuerpo_envio(
        {
            "id": "e1",
            "interlocutor": "instagram:9001",
            "cuenta_externa": "17",
            "contenido": {"type": "text", "body": "x"},
        }
    )
    assert set(cuerpo) == {"envio_id", "red", "cuenta_externa", "persona", "contenido", "prioridad"}
