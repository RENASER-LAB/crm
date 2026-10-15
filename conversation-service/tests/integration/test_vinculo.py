"""Vínculo `(r:…)` (spec 014 FR-026, SC-004): una red se une a un WhatsApp solo con su código."""

import pytest
from conftest import entrada
from fastapi.testclient import TestClient
from redes_util import INTERLOCUTOR, PERSONA, cabeceras, cuenta_instagram, filas, mensaje, token_servicio

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.vinculo_red import emitir_token, suprimida
from renaser_conversacion.portero.dominio import vinculo

TELEFONO = "51999999001"


@pytest.fixture
def ig(almacen):
    return cuenta_instagram(almacen)


@pytest.fixture
def persona_de_red(almacen, ig):
    """La persona ya escribió por Instagram, así que existe su identidad."""
    with TestClient(crear_app(almacen.settings, almacen)) as api:
        e = mensaje("instagram:17841400000001:m1", "hola")
        assert api.post(
            "/v1/redes/eventos", json=e, headers=cabeceras(token_servicio(almacen, ig), e["evento_id"])
        )
    return ig


def emitir(almacen, ig):
    with almacen.conexion() as conn:
        return emitir_token(conn, ig["id"], INTERLOCUTOR)


def identidad_de_red(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM identidad_canal WHERE interlocutor=%s", (INTERLOCUTOR,)).fetchone()


def whatsapp(almacen, texto, mid="w1", telefono=TELEFONO):
    almacen.ingresar([entrada(mid, texto, remitente=telefono)])


def test_el_codigo_une_la_red_con_el_whatsapp_que_lo_escribio(almacen, cuenta, persona_de_red):
    token = emitir(almacen, persona_de_red)
    whatsapp(almacen, f"Hola, quiero inscribirme (r:{token})")
    v = identidad_de_red(almacen)["evidencia"]["vinculo"]
    assert v["telefono"] == TELEFONO and v["metodo"] == "WHATSAPP_TOKEN" and not v["revocado"]
    assert v["token_hash"] == vinculo.hash_token(token) and len(v["evidence_hash"]) == 64
    [sobre] = filas(almacen, "portero_sobre")
    assert sobre["tipo"] == "vinculo" and sobre["cuerpo"]["telefono"] == TELEFONO
    assert sobre["cuerpo"]["id_externo"] == PERSONA and sobre["cuerpo"]["red"] == "instagram"
    [tk] = filas(almacen, "portero_vinculo_token", "expira_en")
    assert tk["usado_en"] is not None


def test_sin_codigo_no_hay_vinculo_aunque_diga_el_mismo_nombre(almacen, cuenta, persona_de_red):
    emitir(almacen, persona_de_red)
    whatsapp(almacen, "Hola, soy rosa_ig de Instagram, mi nombre es Rosa")
    assert not (identidad_de_red(almacen)["evidencia"] or {}).get("vinculo")
    assert filas(almacen, "portero_sobre") == []


def test_codigo_usado_vencido_o_inventado_se_ignora(almacen, cuenta, persona_de_red):
    token = emitir(almacen, persona_de_red)
    whatsapp(almacen, f"(r:{token})", "w1")
    whatsapp(almacen, f"(r:{token})", "w2", telefono="51999999002")  # reuso desde otro teléfono
    assert identidad_de_red(almacen)["evidencia"]["vinculo"]["telefono"] == TELEFONO
    assert len(filas(almacen, "portero_sobre")) == 1
    whatsapp(almacen, "(r:zzzzzzzz)", "w3", telefono="51999999003")
    assert len(filas(almacen, "portero_sobre")) == 1
    vencido = emitir(almacen, persona_de_red)
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE portero_vinculo_token SET expira_en=now()-interval '1 second' WHERE usado_en IS NULL"
        )
    whatsapp(almacen, f"(r:{vencido})", "w4", telefono="51999999004")
    assert identidad_de_red(almacen)["evidencia"]["vinculo"]["telefono"] == TELEFONO


def test_una_persona_de_red_no_cambia_de_telefono_sin_revocar(almacen, cuenta, persona_de_red):
    whatsapp(almacen, f"(r:{emitir(almacen, persona_de_red)})", "w1")
    whatsapp(almacen, f"(r:{emitir(almacen, persona_de_red)})", "w2", telefono="51999999002")
    assert identidad_de_red(almacen)["evidencia"]["vinculo"]["telefono"] == TELEFONO
    assert len(filas(almacen, "portero_sobre")) == 1


def test_un_token_nuevo_reemplaza_al_pendiente(almacen, persona_de_red):
    viejo, nuevo = emitir(almacen, persona_de_red), emitir(almacen, persona_de_red)
    assert viejo != nuevo
    with almacen.conexion() as conn:
        vigentes = conn.execute(
            "SELECT token_hash FROM portero_vinculo_token WHERE usado_en IS NULL AND expira_en>now()"
        ).fetchall()
    assert [v["token_hash"] for v in vigentes] == [vinculo.hash_token(nuevo)]


def test_el_modelo_no_ve_el_codigo_de_vinculo(almacen, cuenta, persona_de_red):
    from renaser_conversacion.dominio.campanas import sin_codigo

    assert sin_codigo("Hola (c:7k2m9qxa) (r:abcd2345)") == "Hola"


def test_la_baja_vale_en_todos_los_canales_de_la_persona(almacen, cuenta, persona_de_red):
    whatsapp(almacen, f"(r:{emitir(almacen, persona_de_red)})", "w1")
    whatsapp(almacen, "baja", "w2")  # BAJA por WhatsApp
    with almacen.conexion() as conn:
        assert suprimida(conn, cuenta["ambito"], TELEFONO)
        assert suprimida(conn, cuenta["ambito"], INTERLOCUTOR)  # y la persona de red vinculada


def test_la_baja_en_la_red_suprime_tambien_el_whatsapp_vinculado(almacen, ig, cuenta):
    with TestClient(crear_app(almacen.settings, almacen)) as api:
        tk = token_servicio(almacen, ig)
        e = mensaje("instagram:17841400000001:m1", "hola")
        api.post("/v1/redes/eventos", json=e, headers=cabeceras(tk, e["evento_id"]))
        whatsapp(almacen, f"(r:{emitir(almacen, ig)})", "w1")
        e = mensaje("instagram:17841400000001:m2", "no me escriban más")
        api.post("/v1/redes/eventos", json=e, headers=cabeceras(tk, e["evento_id"]))
    with almacen.conexion() as conn:
        assert suprimida(conn, cuenta["ambito"], TELEFONO)
        assert suprimida(conn, cuenta["ambito"], INTERLOCUTOR)
