"""Coexistencia: el dueño escribe desde su celular y el bot calla en ese chat (spec 025: T009 a T012)."""

import hashlib
import hmac
import json
from datetime import timedelta
from uuid import uuid4

import pytest
from conftest import entrada
from fastapi.testclient import TestClient

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.api.webhook import interpretar_avisos
from renaser_conversacion.dominio.modelos import Eco, ErrorDominio, ahora
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.workers.cola import Cola

CLAVE = "solo-pruebas-12345678"
WABA = "1895731004722615"
PERSONA = "51999999001"


def eco(mid="eco-1", texto="Hola, soy Kelin, te cuento por aquí", cuenta="111", para=PERSONA, hace=0):
    return Eco(
        cuenta_externa=cuenta,
        provider_message_id=mid,
        destinatario=para,
        tipo="text",
        texto=texto,
        timestamp=(ahora() - timedelta(seconds=hace)).replace(microsecond=0),
        contenido={"from": cuenta, "to": para, "id": mid, "type": "text", "text": {"body": texto}},
    )


def aviso_eco(mid="eco-1", cuenta="111", para=PERSONA, texto="Hola desde el celular"):
    return {
        "object": "whatsapp_business_account",
        "entry": [
            {
                "id": WABA,
                "changes": [
                    {
                        "field": "smb_message_echoes",
                        "value": {
                            "messaging_product": "whatsapp",
                            "metadata": {"display_phone_number": "51969485100", "phone_number_id": cuenta},
                            "message_echoes": [
                                {
                                    "from": "51969485100",
                                    "to": para,
                                    "id": mid,
                                    "timestamp": str(int(ahora().timestamp())),
                                    "type": "text",
                                    "text": {"body": texto},
                                }
                            ],
                        },
                    }
                ],
            }
        ],
    }


def aviso_cuenta(evento, waba=WABA, en_waba_info=False):
    value = {"event": evento}
    if en_waba_info:
        value |= {"waba_info": {"waba_id": waba}, "disconnection_info": {"reason": "PRIMARY_INACTIVITY"}}
    return {
        "object": "whatsapp_business_account",
        "entry": [{"id": waba, "changes": [{"field": "account_update", "value": value}]}],
    }


def firmado(almacen, data):
    raw = json.dumps(data).encode()
    secreto = almacen.settings.meta_app_secret.get_secret_value().encode()
    return raw, {"x-hub-signature-256": "sha256=" + hmac.new(secreto, raw, hashlib.sha256).hexdigest()}


@pytest.fixture
def client(almacen, cuenta):
    with TestClient(crear_app(almacen.settings, almacen)) as cliente:
        yield cliente


def mensajes(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM mensaje ORDER BY secuencia").fetchall()


def conversacion(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM conversacion").fetchone()


def test_interpreta_el_eco_y_los_tres_avisos_de_cuenta():
    [uno], ciclos = interpretar_avisos(aviso_eco())
    assert (uno.cuenta_externa, uno.destinatario, uno.texto, uno.provider_message_id) == (
        "111",
        PERSONA,
        "Hola desde el celular",
        "eco-1",
    )
    assert ciclos == []
    _, [off] = interpretar_avisos(aviso_cuenta("ACCOUNT_OFFBOARDED"))
    _, [vuelve] = interpretar_avisos(aviso_cuenta("ACCOUNT_RECONNECTED"))
    _, [quitado] = interpretar_avisos(aviso_cuenta("PARTNER_REMOVED", "777777", en_waba_info=True))
    assert [(c.evento, c.waba_id) for c in (off, vuelve, quitado)] == [
        ("OFFBOARDED", WABA),
        ("RECONNECTED", WABA),
        ("PARTNER_REMOVED", "777777"),
    ]
    assert quitado.motivo == "PRIMARY_INACTIVITY"
    assert interpretar_avisos(aviso_cuenta("ACCOUNT_REVIEW_UPDATE")) == ([], [])


def test_un_eco_se_guarda_como_saliente_vivo_y_pausa_al_bot(almacen, cuenta):
    almacen.ingresar([entrada("m1", "Hola, ¿cuánto cuesta?")])
    assert almacen.ingresar([], ecos=[eco()]) == {"aceptados": 1, "duplicados": 0}
    saliente = mensajes(almacen)[-1]
    assert (saliente["direccion"], saliente["procedencia"], saliente["provider_message_id"]) == (
        "SALIENTE",
        "VIVO",
        "eco-1",
    )
    assert saliente["texto"] == "Hola, soy Kelin, te cuento por aquí"
    assert saliente["contenido"]["eco"] is True and saliente["contenido"]["to"] == PERSONA
    convo = conversacion(almacen)
    assert convo["celular_hasta"] - ahora() > timedelta(minutes=700)
    assert convo["procesada_hasta"] == convo["ultima_entrada_secuencia"]
    # La pregunta ya la atendió el dueño y los mensajes nuevos tampoco abren turno mientras dure la pausa.
    almacen.ingresar([entrada("m2", "gracias")])
    assert Cola(almacen).tomar() is None


def test_vencida_la_pausa_el_bot_vuelve_a_contestar(almacen, cuenta):
    almacen.ingresar([entrada("m1", "hola")])
    almacen.ingresar([], ecos=[eco()])
    with almacen.conexion() as conn:
        conn.execute("UPDATE conversacion SET celular_hasta=now()-interval '1 minute',revision=revision+1")
    almacen.ingresar([entrada("m2", "¿me ayudas?")])
    assert Cola(almacen).tomar() is not None


def test_un_eco_repetido_se_descarta(almacen, cuenta):
    almacen.ingresar([], ecos=[eco()])
    assert almacen.ingresar([], ecos=[eco()]) == {"aceptados": 0, "duplicados": 1}
    assert len(mensajes(almacen)) == 1


def test_un_eco_sin_conversacion_previa_la_crea_con_la_persona_del_eco(almacen, cuenta):
    almacen.ingresar([], ecos=[eco(para="51988887777")])
    with almacen.conexion() as conn:
        fila = conn.execute(
            """SELECT i.interlocutor,c.cuenta_id,c.ultima_entrada_secuencia,c.celular_hasta
            FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id"""
        ).fetchone()
    assert (fila["interlocutor"], fila["cuenta_id"], fila["ultima_entrada_secuencia"]) == (
        "51988887777",
        cuenta["id"],
        0,
    )
    assert fila["celular_hasta"] is not None
    assert Cola(almacen).tomar() is None


def test_el_eco_de_un_numero_sin_alta_se_rechaza(almacen, cuenta):
    with pytest.raises(ErrorDominio) as exc:
        almacen.ingresar([], ecos=[eco(cuenta="999")])
    assert exc.value.status == 403
    assert mensajes(almacen) == []


def test_el_eco_llega_por_el_webhook_firmado_y_la_firma_se_exige(almacen, cuenta, client):
    assert client.post("/webhooks/whatsapp", json=aviso_eco()).status_code == 401
    raw, cab = firmado(almacen, aviso_eco())
    r = client.post("/webhooks/whatsapp", content=raw, headers=cab)
    assert r.status_code == 200, r.text
    assert r.json() == {"aceptados": 1, "duplicados": 0}
    desconocido, cab = firmado(almacen, aviso_eco(cuenta="999"))
    assert client.post("/webhooks/whatsapp", content=desconocido, headers=cab).status_code == 403


def test_cualquier_aviso_valido_anota_el_ultimo_aviso(almacen, cuenta):
    antes = almacen.ingresar([entrada("m1", "hola")])
    assert antes["aceptados"] == 1
    with almacen.conexion() as conn:
        aviso = conn.execute("SELECT ultimo_aviso FROM cuenta_canal WHERE id=%s", (cuenta["id"],)).fetchone()
    assert aviso["ultimo_aviso"] is not None


@pytest.fixture
def kelin(almacen, cuenta):
    otra = almacen.crear_cuenta(cuenta["ambito"], "222", "NUEVO")
    with almacen.conexion() as conn:
        return conn.execute(
            "UPDATE cuenta_canal SET waba_id=%s,nombre='Kelin Merma',revision=revision+1 "
            "WHERE id=%s RETURNING *",
            (WABA, otra["id"]),
        ).fetchone()


def estado(almacen, cuenta_id):
    with almacen.conexion() as conn:
        return conn.execute("SELECT estado FROM cuenta_canal WHERE id=%s", (cuenta_id,)).fetchone()["estado"]


def test_offboarded_y_reconnected_cambian_el_estado_de_la_waba(almacen, cuenta, kelin, client):
    def enviar(data):
        raw, cab = firmado(almacen, data)
        assert client.post("/webhooks/whatsapp", content=raw, headers=cab).status_code == 200

    enviar(aviso_cuenta("ACCOUNT_OFFBOARDED"))
    assert estado(almacen, kelin["id"]) == "DESCONECTADO"
    assert estado(almacen, cuenta["id"]) == "ACTIVO"  # otra WABA: no se toca
    # Desconectado no contesta, pero guarda lo que llegue.
    almacen.ingresar([entrada("m1", "hola", cuenta_externa="222")])
    assert Cola(almacen).tomar() is None
    enviar(aviso_cuenta("ACCOUNT_RECONNECTED"))
    assert estado(almacen, kelin["id"]) == "ACTIVO"
    assert Cola(almacen).tomar() is not None
    with almacen.conexion() as conn:
        acciones = conn.execute(
            "SELECT accion FROM auditoria WHERE accion LIKE 'numero:%' ORDER BY created_at"
        ).fetchall()
    assert [a["accion"] for a in acciones] == ["numero:desconectado", "numero:reconectado"]


def test_partner_removed_busca_la_waba_en_waba_info_y_una_waba_ajena_se_ignora(
    almacen, cuenta, kelin, client
):
    raw, cab = firmado(almacen, aviso_cuenta("PARTNER_REMOVED", "55555555", en_waba_info=True))
    assert client.post("/webhooks/whatsapp", content=raw, headers=cab).status_code == 200
    assert estado(almacen, kelin["id"]) == "ACTIVO"
    raw, cab = firmado(almacen, aviso_cuenta("PARTNER_REMOVED", WABA, en_waba_info=True))
    assert client.post("/webhooks/whatsapp", content=raw, headers=cab).status_code == 200
    assert estado(almacen, kelin["id"]) == "DESCONECTADO"


def test_la_bandeja_muestra_el_eco_y_devolver_al_bot_limpia_la_pausa(almacen, cuenta):
    almacen.ingresar([entrada("m1", "hola")])
    almacen.ingresar([], ecos=[eco()])
    Autenticacion(almacen).alta_operador(
        cuenta["ambito"], "rosa", CLAVE, ["chat:read", "chat:assign"], [cuenta["id"]]
    )
    with TestClient(crear_app(almacen.settings, almacen)) as c:
        sesion = c.post("/v1/sesion", json={"login": "rosa", "password": CLAVE})
        assert sesion.status_code == 200
        cab = {"X-CSRF-Token": sesion.json()["csrf_token"]}
        lista = c.get("/v1/conversaciones", params={"account_id": str(cuenta["id"])}).json()["items"]
        [chat] = lista
        assert chat["celular_hasta"] is not None
        items = c.get(f"/v1/conversaciones/{chat['conversation_id']}/mensajes").json()["items"]
        assert [m["eco"] for m in items] == [False, True]
        r = c.post(
            f"/v1/conversaciones/{chat['conversation_id']}/atencion",
            json={"action": "DEVOLVER", "expected_revision": chat["revision"]},
            headers=cab | {"Idempotency-Key": str(uuid4())},
        )
        assert r.status_code == 200, r.text
        assert r.json()["state"] == "AUTOMATICA"
        otra = c.get("/v1/conversaciones", params={"account_id": str(cuenta["id"])}).json()["items"][0]
        assert otra["celular_hasta"] is None
    assert conversacion(almacen)["celular_hasta"] is None
    almacen.ingresar([entrada("m2", "¿sigues ahí?")])
    assert Cola(almacen).tomar() is not None
