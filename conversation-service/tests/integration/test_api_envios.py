"""T047 (autorización de envíos): POST /v1/envios que llama el CRM Java en fases SOMBRA/NUEVO."""

import base64
import hashlib
from datetime import timedelta

import pytest
from conftest import entrada
from fastapi.testclient import TestClient
from psycopg.types.json import Jsonb

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.modelos import ahora, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.envios import Despachador

TELEFONO = "51999999001"


@pytest.fixture
def api(almacen, cuenta):
    # Estas pruebas no son del horario de contacto (eso es test_envios_calendario): un horario de todo el día
    # evita que fallen por la hora en que se corren.
    with almacen.conexion() as conn:
        conn.execute(
            "INSERT INTO calendario_contacto(cuenta_id,hora_inicio,hora_fin) VALUES(%s,'00:00','23:59:59')",
            (cuenta["id"],),
        )
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        yield client


@pytest.fixture
def token(almacen, cuenta):
    return Autenticacion(almacen).alta_servicio(cuenta["ambito"], ["channel:send"], [cuenta["id"]])


def solicitud(cuenta, origin="AGENDA", content=None, telefono=TELEFONO, minutos=10):
    """Referencias estables derivadas por Java: no son evidencia del canal."""
    clave = str(nuevo_id())
    sujeto = {
        "account_id": str(cuenta["id"]),
        "interlocutor": telefono,
        "conversation_id": str(nuevo_id()),
        "message_id": str(nuevo_id()),
        "provider_message_id": "crm:" + clave,
        "occurred_at": ahora().isoformat(),
        "evidence_hash": hashlib.sha256(clave.encode()).hexdigest(),
    }
    return {
        "request_id": clave,
        "account_id": str(cuenta["id"]),
        "origin": origin,
        "subject_ref": sujeto,
        "content": content or {"type": "text", "body": "Recordatorio ficticio: mañana 09:00."},
        "authorization_ref": {"id": str(nuevo_id()), "revision": 1},
        "valid_until": (ahora() + timedelta(minutes=minutos)).isoformat(),
        "correlation_id": str(nuevo_id()),
        "conversation_id": sujeto["conversation_id"],
        "expected_revision": 0,
    }


def enviar(api, token, cuerpo, modo=None, clave=None):
    headers = {"Authorization": "Bearer " + token, "Idempotency-Key": clave or cuerpo["request_id"]}
    if modo:
        headers["X-Modo-Envio"] = modo
    return api.post("/v1/envios", json=cuerpo, headers=headers)


def plantilla(almacen, cuenta, finalidad="TRAMITE", nombre="recordatorio_evento"):
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
            variables,fuente,valid_until) VALUES(%s,%s,%s,%s,'es','APROBADA',%s,%s,'fixture',%s)""",
            (
                nuevo_id(),
                cuenta["ambito"],
                cuenta["id"],
                nombre,
                finalidad,
                ["1"],
                ahora() + timedelta(days=30),
            ),
        )
    return {"type": "template", "name": nombre, "language": "es", "variables": {"1": "Rosa"}}


def despachar(almacen):
    canal = MetaFake()
    while Despachador(almacen, canal).una_vez():
        pass
    return canal


def envios(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM envio ORDER BY created_at").fetchall()


def test_reintento_x100_un_envio_y_se_despacha(almacen, cuenta, api, token):
    almacen.ingresar([entrada("m1")])  # Ventana de 24 h abierta por el interlocutor.
    cuerpo = solicitud(cuenta)
    primero = enviar(api, token, cuerpo)
    assert primero.status_code == 202, primero.text
    assert primero.json()["execution"] == "PENDIENTE"
    for _ in range(100):
        r = enviar(api, token, cuerpo)
        assert r.status_code == 200 and r.json() == primero.json()
    [e] = envios(almacen)
    with almacen.conexion() as conn:
        propia = conn.execute(
            """SELECT c.id FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
            WHERE i.interlocutor=%s""",
            (TELEFONO,),
        ).fetchone()
    # La conversación es la propia del interlocutor, no el ID derivado por el CRM.
    assert e["conversacion_id"] == propia["id"] != cuerpo["conversation_id"]
    assert e["origen"] == "AGENDA" and e["idempotency_key"] == "crm:" + cuerpo["request_id"]
    canal = despachar(almacen)
    assert list(canal.enviados.values()) == [cuerpo["content"]]
    assert envios(almacen)[0]["estado"] == "ACEPTADO"
    assert enviar(api, token, cuerpo).json()["execution"] == "ACEPTADO"


def test_misma_clave_otro_cuerpo_es_conflicto(almacen, cuenta, api, token):
    almacen.ingresar([entrada("m1")])
    cuerpo = solicitud(cuenta)
    assert enviar(api, token, cuerpo).status_code == 202
    otro = cuerpo | {"content": {"type": "text", "body": "Otro texto"}}
    r = enviar(api, token, otro)
    assert r.status_code == 409 and r.json()["code"] == "idempotencia_conflicto"
    r = enviar(api, token, cuerpo, modo="SOMBRA")
    assert r.status_code == 409
    otro_telefono = solicitud(cuenta, telefono="51999999002") | {"request_id": cuerpo["request_id"]}
    assert enviar(api, token, otro_telefono).status_code == 409
    assert len(envios(almacen)) == 1


def test_clave_y_modo_invalidos(cuenta, api, token):
    cuerpo = solicitud(cuenta)
    r = enviar(api, token, cuerpo, clave=str(nuevo_id()))
    assert r.status_code == 422 and r.json()["code"] == "clave_invalida"
    r = enviar(api, token, cuerpo, modo="NUEVO")
    assert r.status_code == 422 and r.json()["code"] == "peticion_invalida"


def test_scope_cuenta_y_tipo_de_credencial(almacen, cuenta, api, token):
    cuerpo = solicitud(cuenta)
    sin_scope = Autenticacion(almacen).alta_servicio(cuenta["ambito"], ["channel:read"], [cuenta["id"]])
    assert enviar(api, sin_scope, cuerpo).status_code == 403
    otra = almacen.crear_cuenta(cuenta["ambito"], "222", "NUEVO")
    otra_credencial = Autenticacion(almacen).alta_servicio(cuenta["ambito"], ["channel:send"], [otra["id"]])
    assert enviar(api, otra_credencial, cuerpo).status_code == 403
    assert (
        api.post("/v1/envios", json=cuerpo, headers={"Idempotency-Key": cuerpo["request_id"]}).status_code
        == 401
    )
    Autenticacion(almacen).alta_operador(
        cuenta["ambito"], "operadora", "solo-pruebas-12345678", ["channel:send"], [cuenta["id"]]
    )
    csrf = api.post("/v1/sesion", json={"login": "operadora", "password": "solo-pruebas-12345678"}).json()
    r = api.post(
        "/v1/envios",
        json=cuerpo,
        headers={"Idempotency-Key": cuerpo["request_id"], "X-CSRF-Token": csrf["csrf_token"]},
    )
    assert r.status_code == 403 and r.json()["code"] == "credencial_servicio_requerida"
    Autenticacion(almacen).revocar_servicio(token)
    assert enviar(api, token, cuerpo).status_code == 401
    assert envios(almacen) == []


def test_baja_rechaza_en_la_admision(almacen, cuenta, api, token):
    almacen.ingresar([entrada("m1"), entrada("m2", "BAJA")])
    r = enviar(api, token, solicitud(cuenta, content=plantilla(almacen, cuenta)))
    assert r.status_code == 202 and r.json()["execution"] == "RECHAZADO" and r.json()["reason"] == "baja"
    # Spec 046: lo único que sale tras la baja es su confirmación; el envío pedido se rechazó.
    assert [e["body"] for e in despachar(almacen).enviados.values()] == [
        "Listo ✅ No te volveremos a escribir."
    ]


def test_ventana_cerrada_rechaza_texto_y_admite_plantilla_aprobada(almacen, cuenta, api, token):
    texto = enviar(api, token, solicitud(cuenta))  # Sin entrada: interlocutor nuevo, ventana cerrada.
    assert texto.json()["execution"] == "RECHAZADO" and texto.json()["reason"] == "ventana_cerrada"
    no_aprobada = enviar(
        api,
        token,
        solicitud(
            cuenta, content={"type": "template", "name": "inexistente", "language": "es", "variables": {}}
        ),
    )
    assert no_aprobada.json()["reason"] == "plantilla_no_aprobada"
    contenido = plantilla(almacen, cuenta)
    r = enviar(api, token, solicitud(cuenta, content=contenido))
    assert r.json()["execution"] == "PENDIENTE"
    canal = despachar(almacen)
    assert list(canal.enviados.values()) == [contenido]


def test_sombra_persiste_compara_y_nunca_despacha(almacen, cuenta, api, token):
    almacen.ingresar([entrada("m1")])
    cuerpo = solicitud(cuenta)
    r = enviar(api, token, cuerpo, modo="SOMBRA")
    assert r.status_code == 202
    assert r.json()["execution"] == "RECHAZADO" and r.json()["reason"] == "modo_sombra"
    assert enviar(api, token, cuerpo, modo="SOMBRA").json() == r.json()
    cerrada = enviar(api, token, solicitud(cuenta, telefono="51999999002"), modo="SOMBRA")
    assert cerrada.json()["reason"] == "modo_sombra"
    assert despachar(almacen).enviados == {}
    with almacen.conexion() as conn:
        decisiones = [
            a["datos"]["decision_politica"]
            for a in conn.execute("SELECT datos FROM auditoria WHERE accion='envio:crm:sombra' ORDER BY id")
        ]
    assert sorted(decisiones) == ["despacharia", "ventana_cerrada"]


def test_sombra_con_cuenta_en_sombra_compara_como_nuevo(almacen, cuenta, api, token):
    """En el corte real la cuenta está en SOMBRA: la decisión se evalúa como si fuera NUEVO."""
    almacen.ingresar([entrada("m1")])
    with almacen.conexion() as conn:
        conn.execute("UPDATE cuenta_canal SET fase='SOMBRA',revision=revision+1 WHERE id=%s", (cuenta["id"],))
    r = enviar(api, token, solicitud(cuenta), modo="SOMBRA")
    assert r.json()["execution"] == "RECHAZADO" and r.json()["reason"] == "modo_sombra"
    assert despachar(almacen).enviados == {}
    with almacen.conexion() as conn:
        [a] = conn.execute("SELECT datos FROM auditoria WHERE accion='envio:crm:sombra'").fetchall()
    assert a["datos"]["decision_politica"] == "despacharia"
    # Sin la cabecera de sombra, la misma cuenta en SOMBRA nunca acepta un envío real.
    assert enviar(api, token, solicitud(cuenta)).json()["reason"] == "otro_dueno"


def test_fase_no_nueva_no_despacha(almacen, cuenta, api, token):
    almacen.ingresar([entrada("m1")])
    pendiente = enviar(api, token, solicitud(cuenta))
    assert pendiente.json()["execution"] == "PENDIENTE"
    with almacen.conexion() as conn:
        conn.execute("UPDATE cuenta_canal SET fase='SOMBRA',revision=revision+1 WHERE id=%s", (cuenta["id"],))
    # El despachador revalida la fase: el pendiente admitido antes del cambio tampoco sale.
    assert despachar(almacen).enviados == {}
    assert envios(almacen)[0]["motivo"] == "otro_dueno"
    r = enviar(api, token, solicitud(cuenta))
    assert r.json()["execution"] == "RECHAZADO" and r.json()["reason"] == "otro_dueno"


def test_validez_vencida_se_rechaza(almacen, cuenta, api, token):
    almacen.ingresar([entrada("m1")])
    r = enviar(api, token, solicitud(cuenta, minutos=-1))
    assert r.json()["execution"] == "RECHAZADO" and r.json()["reason"] == "solicitud_caducada"
    corta = enviar(api, token, solicitud(cuenta, minutos=0.02))
    assert corta.json()["execution"] == "PENDIENTE"
    with almacen.conexion() as conn:
        conn.execute("SELECT pg_sleep(1.3)")
    assert despachar(almacen).enviados == {}
    assert envios(almacen)[1]["motivo"] in ("solicitud_caducada", "autorizacion_caducada")


def test_campana_exige_consentimiento_local(almacen, cuenta, api, token):
    almacen.ingresar([entrada("m1")])
    contenido = plantilla(almacen, cuenta, "CAMPANA", "campana_ficticia")
    r = enviar(api, token, solicitud(cuenta, "CAMPANA", contenido))
    assert r.json()["execution"] == "RECHAZADO" and r.json()["reason"] == "sin_consentimiento_campana"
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
    texto = enviar(api, token, solicitud(cuenta, "CAMPANA"))
    assert texto.json()["reason"] == "campana_requiere_plantilla"
    r = enviar(api, token, solicitud(cuenta, "CAMPANA", contenido))
    assert r.json()["execution"] == "PENDIENTE"
    assert list(despachar(almacen).enviados.values()) == [contenido]


def test_manual_del_crm_no_suplanta_al_operador(almacen, cuenta, api, token):
    almacen.ingresar([entrada("m1")])
    r = enviar(api, token, solicitud(cuenta, "MANUAL"))
    assert r.json()["execution"] == "RECHAZADO" and r.json()["reason"] == "operador_no_responsable"


def png(semilla=b"qr"):
    datos = b"\x89PNG\r\n\x1a\n" + semilla * 20
    return datos, {
        "mime": "image/png",
        "data_base64": base64.b64encode(datos).decode(),
        "sha256": hashlib.sha256(datos).hexdigest(),
    }


def test_plantilla_con_cabecera_de_imagen_guarda_el_qr_privado_y_lo_despacha(almacen, cuenta, api, token):
    """PAR-03/PAR-07: la entrada de la agenda (entrada_evento con QR) sale por el servicio, sin URL."""
    contenido = plantilla(almacen, cuenta, nombre="entrada_evento")
    datos, cabecera = png()
    cuerpo = solicitud(cuenta, content=contenido | {"header_image": cabecera})
    r = enviar(api, token, cuerpo)
    assert r.status_code == 202 and r.json()["execution"] == "PENDIENTE", r.text
    [e] = envios(almacen)
    # Lo persistido referencia el medio; los bytes no quedan en el JSON del envío.
    assert "data_base64" not in str(e["contenido"])
    medio_id = e["contenido"]["header_image"]["private_media_id"]
    # El CRM vuelve a dibujar el QR al reintentar: misma entrada, mismo resultado, sin conflicto.
    _, redibujado = png(b"otra")
    reintento = enviar(api, token, cuerpo | {"content": contenido | {"header_image": redibujado}})
    assert reintento.status_code == 200 and reintento.json() == r.json()
    canal = despachar(almacen)
    [(provider_id, enviado)] = canal.enviados.items()
    assert enviado["header_image"]["private_media_id"] == medio_id
    assert canal.imagenes[provider_id]["contenido"] == datos
    assert envios(almacen)[0]["estado"] == "ACEPTADO"


def test_cabecera_alterada_o_en_sombra_no_deja_imagen(almacen, cuenta, api, token):
    contenido = plantilla(almacen, cuenta, nombre="entrada_evento")
    _, cabecera = png()
    alterada = cabecera | {"sha256": "0" * 64}
    assert (
        enviar(api, token, solicitud(cuenta, content=contenido | {"header_image": alterada})).status_code
        == 422
    )
    sombra = enviar(
        api, token, solicitud(cuenta, content=contenido | {"header_image": cabecera}), modo="SOMBRA"
    )
    assert sombra.json()["reason"] == "modo_sombra"
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM medio_saliente").fetchone()["n"] == 0


def test_medio_caducado_rechaza_sin_llamar_al_canal(almacen, cuenta, api, token):
    contenido = plantilla(almacen, cuenta, nombre="entrada_evento")
    _, cabecera = png()
    assert (
        enviar(api, token, solicitud(cuenta, content=contenido | {"header_image": cabecera})).status_code
        == 202
    )
    with almacen.conexion() as conn:
        conn.execute("UPDATE medio_saliente SET contenido=NULL,eliminado_at=now(),revision=revision+1")
    canal = despachar(almacen)
    assert canal.enviados == {}
    assert envios(almacen)[0]["motivo"] == "medio_no_disponible"


def test_lista_interactiva_del_crm_se_despacha_tal_cual(almacen, cuenta, api, token):
    """PAR-05: el menú de lista del CRM ya no falla como no traducible."""
    almacen.ingresar([entrada("m1")])
    lista = {
        "type": "interactive",
        "body": "¿Qué necesitas saber?",
        "button_text": "Ver opciones",
        "rows": [
            {"id": "menu:horario", "title": "Horario"},
            {"id": "menu:ubicacion", "title": "Ubicación", "description": "Cómo llegar a la sede"},
        ],
    }
    assert enviar(api, token, solicitud(cuenta, origin="RESPUESTA", content=lista)).status_code == 202
    canal = despachar(almacen)
    assert list(canal.enviados.values()) == [lista]
    mal = lista | {"buttons": [{"id": "x", "title": "X"}]}
    assert enviar(api, token, solicitud(cuenta, origin="RESPUESTA", content=mal)).status_code == 422
    sin_boton = {k: v for k, v in lista.items() if k != "button_text"}
    assert enviar(api, token, solicitud(cuenta, origin="RESPUESTA", content=sin_boton)).status_code == 422


def test_el_crm_no_puede_referenciar_un_medio_privado(almacen, cuenta, api, token):
    contenido = plantilla(almacen, cuenta, nombre="entrada_evento")
    ajeno = {"private_media_id": str(nuevo_id()), "sha256": "0" * 64}
    r = enviar(api, token, solicitud(cuenta, content=contenido | {"header_image": ajeno}))
    assert r.status_code == 422 and r.json()["code"] == "cabecera_invalida"


def test_rafaga_de_agenda_no_se_invalida_entre_si(almacen, cuenta, api, token):
    """PAR-07: entrada con QR, recordatorio y encuesta encolados seguidos salen los tres."""
    contenido = plantilla(almacen, cuenta)
    entrada_qr = plantilla(almacen, cuenta, nombre="entrada_evento")
    _, cabecera = png()
    cuerpos = [
        solicitud(cuenta, content=contenido),
        solicitud(cuenta, content=entrada_qr | {"header_image": cabecera}),
        solicitud(cuenta, content=plantilla(almacen, cuenta, nombre="encuesta_post_evento")),
    ]
    for cuerpo in cuerpos:
        assert enviar(api, token, cuerpo).status_code == 202
    canal = despachar(almacen)
    assert len(canal.enviados) == 3 and len(canal.imagenes) == 1
    assert [e["estado"] for e in envios(almacen)] == ["ACEPTADO"] * 3


def test_entrada_nueva_de_la_persona_sigue_invalidando_lo_encolado(almacen, cuenta, api, token):
    almacen.ingresar([entrada("m1")])
    assert enviar(api, token, solicitud(cuenta, origin="RESPUESTA")).status_code == 202
    almacen.ingresar([entrada("m2")])  # La persona escribió otra cosa antes del despacho.
    despachar(almacen)
    assert envios(almacen)[0]["motivo"] == "revision_obsoleta"
