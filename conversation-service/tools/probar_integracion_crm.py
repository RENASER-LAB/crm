# ruff: noqa: E501, B023
"""Contrato Python -> HTTP Java -> PostgreSQL ficticio del puerto 15435."""

import asyncio
import base64
import hashlib
import hmac
import io
import json
import os
import secrets
import socket
import subprocess
import sys
import threading
import time
import zipfile
from datetime import UTC, datetime, timedelta
from pathlib import Path
from uuid import UUID
from xml.etree import ElementTree
from zoneinfo import ZoneInfo

import httpx
import psycopg
import uvicorn
from fastapi.testclient import TestClient
from niubiz_falso import CLAVE as NIUBIZ_CLAVE
from niubiz_falso import MERCHANT as NIUBIZ_MERCHANT
from niubiz_falso import OTP_BUENO, OTP_MALO, TRANSACCION, NiubizFalso
from niubiz_falso import USUARIO as NIUBIZ_USUARIO
from psycopg import sql
from psycopg.types.json import Jsonb
from pydantic import SecretStr

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio import pagos_metodos
from renaser_conversacion.dominio.contratos import ResolverIdentidad, SolicitudOperacion, SujetoCanal
from renaser_conversacion.dominio.dia_nombrado import SEMANA, fecha_en_lima
from renaser_conversacion.dominio.modelos import Entrada, ErrorDominio, ahora, digest, nuevo_id
from renaser_conversacion.dominio.operaciones import (
    PEDIR_NOMBRE,
    HerramientasNegocio,
    texto_sin_aforo_de,
)
from renaser_conversacion.infraestructura.agente_modelo import modelo_configurado
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.consola import aprovisionar
from renaser_conversacion.infraestructura.crm import ClienteCRM
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.infraestructura.migraciones import aplicar
from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.settings import Settings
from renaser_conversacion.workers.atribuciones import Atribuciones, Flujos, InteresRespuestas
from renaser_conversacion.workers.conocimiento import ConocimientoCRM
from renaser_conversacion.workers.envios import Despachador
from renaser_conversacion.workers.pagos import Pagos
from renaser_conversacion.workers.turnos import Turnos

ROOT = Path(__file__).resolve().parents[2]
JAR = ROOT / "target/renaser-crm-0.0.1-SNAPSHOT.jar"
# Cada valor se puede cambiar con su variable de entorno (para correr en una base propia sin tocar la de otra
# corrida); sin ellas valen los de siempre: PostgreSQL de ensayo 15435 y 15434.
PG_CRM = os.environ.get("E2E_CRM_PUERTO_PG", "15435")
NOMBRE_CRM_DB = os.environ.get("E2E_CRM_DB", "renaser_conversation_crm")
DB = f"postgresql://conversation_crm:solo-desarrollo@127.0.0.1:{PG_CRM}/{NOMBRE_CRM_DB}"
TOKEN = "credencial-ficticia-integracion-http"
HOTTOK = "hottok-ficticio-integracion-http"
SECRETO_SIMULADOR = "renaser.pagos.secreto-simulador-ensayo"
BOT_DB = "postgresql://conversation:solo-desarrollo@127.0.0.1:{}/{}".format(
    os.environ.get("E2E_BOT_PUERTO_PG", "15434"), os.environ.get("E2E_BOT_DB", "renaser_conversation")
)


async def probar_recorrido(base, cuenta, evento, dias):
    """Webhook HMAC, consentimiento ofrecido por operador y cinco acciones con CRM HTTP real.

    El catálogo aprobado es fixture local. El canal y el modelo son falsos; no acredita entrega
    de imagen QR, publicación de catálogo desde el CRM ni el menú heredado.
    """
    settings = Settings(
        _env_file=None,
        environment="test",
        database_url=SecretStr(BOT_DB),
        database_schema="http_" + nuevo_id().hex,
        burst_seconds=0,
        crm_base_url=base,
        crm_token=SecretStr(TOKEN),
        crm_cuentas=frozenset({cuenta}),
        crm_permitir_http_local=True,
    )
    aplicar(settings)
    store = Almacen(settings)
    store.abrir()
    try:
        with store.conexion() as con:
            con.execute(
                "INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase) VALUES(%s,%s,'7711','NUEVO')",
                (cuenta, "renaser-http-ficticio"),
            )
            # La prueba no es del horario de contacto: todo el día, para que corra a cualquier hora.
            con.execute(
                "INSERT INTO calendario_contacto(cuenta_id,hora_inicio,hora_fin) VALUES(%s,'00:00','23:59')",
                (cuenta,),
            )
        Autenticacion(store).alta_operador(
            "renaser-http-ficticio",
            "operador-http",
            "solo-prueba-12345678",
            ["chat:read", "chat:assign", "chat:send"],
            [cuenta],
        )
        async with ClienteCRM.configurado(settings) as crm:
            herramientas = HerramientasNegocio(store, crm)
            turnos = Turnos(store, Coordinador(settings), herramientas)
            canal = MetaFake()
            envios = Despachador(store, canal)
            with TestClient(crear_app(settings, store)) as api:
                login = api.post(
                    "/v1/sesion",
                    json={
                        "login": "operador-http",
                        "password": "solo-prueba-12345678",
                    },
                )
                assert login.status_code == 200
                csrf = login.json()["csrf_token"]

                def ingresar(texto, boton=None):
                    mensaje = {
                        "id": "wamid.recorrido-ficticio." + str(nuevo_id()),
                        "from": "51999999041",
                        "timestamp": str(int(ahora().timestamp())),
                        "type": "interactive" if boton else "text",
                    }
                    if boton:
                        mensaje["interactive"] = {
                            "type": "button_reply",
                            "button_reply": {
                                "id": boton,
                                "title": texto,
                            },
                        }
                    else:
                        mensaje["text"] = {"body": texto}
                    raw = json.dumps(
                        {
                            "object": "whatsapp_business_account",
                            "entry": [
                                {
                                    "changes": [
                                        {
                                            "field": "messages",
                                            "value": {
                                                "metadata": {"phone_number_id": "7711"},
                                                "messages": [mensaje],
                                            },
                                        }
                                    ],
                                }
                            ],
                        }
                    ).encode()
                    firma = (
                        "sha256="
                        + hmac.new(
                            settings.meta_app_secret.get_secret_value().encode(),
                            raw,
                            hashlib.sha256,
                        ).hexdigest()
                    )
                    result = api.post(
                        "/webhooks/whatsapp", content=raw, headers={"X-Hub-Signature-256": firma}
                    )
                    assert result.status_code == 200 and result.json()["aceptados"] == 1

                def conversacion():
                    with store.conexion() as con:
                        return con.execute("SELECT * FROM conversacion").fetchone()

                def comandar(action):
                    c = conversacion()
                    response = api.post(
                        f"/v1/conversaciones/{c['id']}/atencion",
                        json={"action": action, "expected_revision": c["revision"]},
                        headers={"X-CSRF-Token": csrf, "Idempotency-Key": str(nuevo_id())},
                    )
                    assert response.status_code == 200, response.text
                    return response.json()

                ingresar("Me llamo Luis de ensayo")
                assert await turnos.una_vez() and envios.una_vez()
                pub = nuevo_id()
                texto_consentimiento = "Autorizo mi inscripción ficticia y recordatorios de esta sesión."
                with store.conexion() as con:
                    contenido = {
                        "type": "EVENTO",
                        "palabras": ["evento"],
                        "respuesta": "Encuentro ficticio",
                        "facts": {
                            "evento_id": str(evento),
                            "dias": [str(dias[0])],
                            "consentimiento": {"texto": texto_consentimiento, "version": "ensayo-v1"},
                        },
                    }
                    con.execute(
                        """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,contenido,
                        published_at,valid_until,approved_by)
                        VALUES(%s,%s,'fixture',%s,1,%s,%s,%s,'operador-http')""",
                        (
                            pub,
                            "renaser-http-ficticio",
                            str(evento),
                            Jsonb(contenido),
                            ahora(),
                            ahora() + timedelta(hours=1),
                        ),
                    )
                tomada = comandar("TOMAR")
                cid = conversacion()["id"]
                oferta = api.post(
                    f"/v1/conversaciones/{cid}/mensajes",
                    headers={"X-CSRF-Token": csrf, "Idempotency-Key": str(nuevo_id())},
                    json={
                        "request_id": str(nuevo_id()),
                        "account_id": str(cuenta),
                        "origin": "MANUAL",
                        "subject_ref": tomada["subject_ref"],
                        "authorization_ref": tomada["authorization_ref"],
                        "valid_until": (ahora() + timedelta(minutes=5)).isoformat(),
                        "correlation_id": str(nuevo_id()),
                        "conversation_id": str(cid),
                        "expected_revision": tomada["revision"],
                        "content": {
                            "type": "interactive",
                            "body": texto_consentimiento,
                            "buttons": [
                                {
                                    "id": f"inscribir:{pub}",
                                    "title": "Acepto y me inscribo",
                                }
                            ],
                        },
                    },
                )
                assert oferta.status_code == 202, oferta.text
                assert envios.una_vez()
                assert comandar("DEVOLVER")["state"] == "AUTOMATICA"

                async def operar(titulo, boton):
                    ingresar(titulo, boton)
                    assert await turnos.una_vez()
                    with store.conexion() as con:
                        solicitud = con.execute(
                            "SELECT * FROM solicitud_negocio ORDER BY created_at DESC LIMIT 1"
                        ).fetchone()
                        assert solicitud["estado"] == "PENDIENTE"
                        antes = con.execute(
                            "SELECT texto FROM mensaje ORDER BY secuencia DESC LIMIT 1"
                        ).fetchone()["texto"]
                        assert "pendiente" in antes and "quedó" not in antes
                    assert await herramientas.una_vez()
                    with store.conexion() as con:
                        resultado = con.execute(
                            "SELECT resultado FROM solicitud_negocio WHERE id=%s",
                            (solicitud["id"],),
                        ).fetchone()["resultado"]
                        assert resultado["estado"] == "APLICADA" and resultado["business_version"] >= 1
                    # Como el worker: negocio, QR privado (T022: /operaciones/{id}/entradas), acuses y
                    # envíos hasta quedar sin trabajo. El acuse solo sale con el QR ya resuelto.
                    for _ in range(20):
                        ocupado = await herramientas.una_vez()
                        while envios.una_vez():
                            ocupado = True
                        ocupado = herramientas.notificar_una_vez() or ocupado
                        while envios.una_vez():
                            ocupado = True
                        if not ocupado:
                            break
                    assert not herramientas.notificar_una_vez()
                    return resultado

                resultados = []
                r = await operar("Acepto y me inscribo", f"inscribir:{pub}")
                registro = r["crm_ids"]["registro_id"]
                resultados.append(
                    {
                        "caso": "webhook, consentimiento presentado, inscripción HTTP y acuse",
                        "estado": "APROBADO",
                    }
                )
                # Desde T022 la inscripción ofrece botones para pedir la entrada (QR por
                # /operaciones/{id}/entradas): ya no deriva a atención humana.
                assert conversacion()["atencion"] == "AUTOMATICA"
                with psycopg.connect(DB) as con:
                    assert (
                        con.execute("SELECT estado FROM crm.asistente WHERE id=%s", (registro,)).fetchone()[0]
                        == "REGISTRADO"
                    )
                comandar("TOMAR")
                comandar("DEVOLVER")
                for titulo, boton, tipo in [
                    (
                        "Reenviar QR",
                        f"qr:{registro}:{dias[0]}",
                        "QR confirma REGISTRADO e invalida token anterior",
                    ),
                    ("Confirmo", f"confirmar:{registro}", "confirmación"),
                    (
                        "Elijo ambos días",
                        f"dias:{registro}:" + ",".join(str(d) for d in dias),
                        "selección de días",
                    ),
                    ("Cancelo", f"cancelar:{registro}", "cancelación"),
                ]:
                    previo = r["business_version"]
                    r = await operar(titulo, boton)
                    assert r["business_version"] > previo
                    if boton.startswith("qr:"):
                        # La imagen privada llegó al canal de ensayo como bytes PNG, nunca como URL.
                        imagenes = [m.get("contenido") or b"" for m in canal.imagenes.values()]
                        assert imagenes and all(bytes(i).startswith(b"\x89PNG\r\n\x1a\n") for i in imagenes)
                        resultados.append(
                            {"caso": "imagen QR privada entregada al canal fake", "estado": "APROBADO"}
                        )
                        with psycopg.connect(DB) as con:
                            assert (
                                con.execute(
                                    "SELECT estado FROM crm.asistente WHERE id=%s",
                                    (registro,),
                                ).fetchone()[0]
                                == "CONFIRMADO"
                            )
                            activos, invalidados = con.execute(
                                """SELECT count(*) FILTER(WHERE invalidado_en IS NULL),
                                count(*) FILTER(WHERE invalidado_en IS NOT NULL)
                                FROM crm.ticket_checkin WHERE asistente_id=%s AND dia_evento_id=%s""",
                                (registro, dias[0]),
                            ).fetchone()
                            assert activos == 1 and invalidados == 1
                            assert (
                                con.execute(
                                    "SELECT invalidado_en FROM crm.ticket_checkin WHERE id=%s",
                                    (r["crm_ids"]["ticket_id"],),
                                ).fetchone()[0]
                                is None
                            )
                    resultados.append(
                        {"caso": "botón real, " + tipo + ", versión y acuse", "estado": "APROBADO"}
                    )
                    if conversacion()["atencion"] == "PENDIENTE_HUMANO":
                        comandar("TOMAR")
                        comandar("DEVOLVER")
                with psycopg.connect(DB) as con:
                    assert (
                        con.execute(
                            "SELECT count(*) FROM crm.ticket_checkin "
                            "WHERE asistente_id=%s AND invalidado_en IS NULL",
                            (registro,),
                        ).fetchone()[0]
                        == 0
                    )
                with store.conexion() as con:
                    assert con.execute("SELECT count(*) n FROM solicitud_negocio").fetchone()["n"] == 5
                    assert (
                        con.execute("SELECT count(*) n FROM envio WHERE estado<>'ACEPTADO'").fetchone()["n"]
                        == 0
                    )
                    assert (
                        con.execute(
                            "SELECT count(*) n FROM auditoria WHERE accion='operacion:acuse'"
                        ).fetchone()["n"]
                        == 5
                    )
                return resultados
    finally:
        store.cerrar()
        with psycopg.connect(BOT_DB) as con:
            con.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(settings.database_schema)))


async def probar(base, cuenta, evento, dias):
    sujeto = SujetoCanal(
        account_id=cuenta,
        conversation_id=nuevo_id(),
        message_id=nuevo_id(),
        provider_message_id="wamid.ficticio." + str(nuevo_id()),
        interlocutor="51999999040",
        occurred_at=ahora(),
        evidence_hash=digest("Sí, acepto inscribirme"),
    )
    resultados = []
    async with ClienteCRM(base, SecretStr(TOKEN), frozenset({cuenta}), permitir_http_local=True) as crm:
        inicial = SolicitudOperacion.model_validate(
            {
                "operation_id": nuevo_id(),
                "subject_ref": sujeto,
                "request_evidence": "Sí, acepto inscribirme",
                "expires_at": ahora() + timedelta(minutes=5),
                "correlation_id": nuevo_id(),
                "operation": {
                    "type": "INSCRIBIR",
                    "nombre": "Rosa Ñañez de prueba",
                    "evento_id": evento,
                    "dias": [dias[0]],
                    "consentimiento": {
                        "texto": "Autorizo mi entrada y los recordatorios de esta sesión.",
                        "version": "ensayo-http-v1",
                        "occurred_at": sujeto.occurred_at,
                        "origen": "WHATSAPP",
                        "message_id": sujeto.message_id,
                    },
                },
            }
        )
        actual = await crm.aplicar(inicial)
        assert actual.estado == "APLICADA"
        for _ in range(100):
            assert await crm.aplicar(inicial) == actual
        resultados.append({"caso": "inscripción y 100 recuperaciones", "estado": actual.estado})
        identidad = await crm.resolver_identidad(ResolverIdentidad(subject_ref=sujeto, proposito="OPERACION"))
        assert identidad.estado == "VINCULADA"
        registro = actual.crm_ids["registro_id"]
        operaciones = [
            {"type": "CONFIRMAR_PARTICIPACION", "registro_id": registro},
            {"type": "ELEGIR_DIAS", "registro_id": registro, "dias": dias},
            {"type": "REENVIAR_QR", "registro_id": registro, "dia_id": dias[0]},
            {"type": "CANCELAR_PARTICIPACION", "registro_id": registro},
        ]
        solicitudes = []
        for op in operaciones:
            solicitud = SolicitudOperacion.model_validate(
                {
                    "operation_id": nuevo_id(),
                    "subject_ref": sujeto,
                    "vinculo_id": identidad.vinculo_id,
                    "expected_version": actual.business_version,
                    "request_evidence": "Solicito " + op["type"],
                    "expires_at": ahora() + timedelta(minutes=5),
                    "correlation_id": nuevo_id(),
                    "operation": op,
                }
            )
            anterior = actual
            actual = await crm.aplicar(solicitud)
            assert actual.estado == "APLICADA" and actual.business_version > anterior.business_version
            assert await crm.aplicar(solicitud) == actual
            solicitudes.append(solicitud)
            resultados.append({"caso": op["type"], "estado": actual.estado})
        consulta = await crm.resolver_identidad(
            ResolverIdentidad(subject_ref=sujeto, proposito="CONSULTAR_REGISTRO")
        )
        registros = await crm.registros(consulta, evento_id=evento, limit=1)
        assert registros["items"][0].estado == "CANCELADO"
        consulta_asistencia = await crm.resolver_identidad(
            ResolverIdentidad(subject_ref=sujeto, proposito="CONSULTAR_ASISTENCIA")
        )
        primera = await crm.asistencias(consulta_asistencia, evento_id=evento, limit=1)
        assert not primera["items"][0].presente and primera["next_cursor"]
        segunda = await crm.asistencias(
            consulta_asistencia, evento_id=evento, limit=1, cursor=primera["next_cursor"]
        )
        assert not segunda["items"][0].presente and segunda["next_cursor"] is None
        assert primera["items"][0].dia_id != segunda["items"][0].dia_id
        resultados.append(
            {"caso": "lecturas autorizadas y paginación, sin marcar presencia", "estado": "APROBADO"}
        )
        alterada = inicial.model_copy(update={"request_evidence": "Contenido alterado"})
        try:
            await crm.aplicar(alterada)
        except ErrorDominio as e:
            assert e.status == 409
        else:
            raise AssertionError("No se rechazó el hash cambiado")
        vieja = solicitudes[0].model_copy(update={"operation_id": nuevo_id()})
        assert (await crm.aplicar(vieja)).estado == "CONFLICTO"
        resultados.append({"caso": "hash alterado y versión desactualizada", "estado": "APROBADO"})
    return resultados


async def probar_campana(base, cuenta, evento, dias, codigo):
    """PAR-06: webhook firmado con el enlace (c:…), atribución HTTP al CRM e inscripción atribuida.

    Mismo efecto que EntradaPorCampana del bot heredado (interesado tibio con campaña, paso
    CAMPANA_ENTRADA) y la inscripción posterior queda en crm.campana_atribucion con canal WhatsApp.
    """
    settings = Settings(
        _env_file=None,
        environment="test",
        database_url=SecretStr(BOT_DB),
        database_schema="http_campana_" + nuevo_id().hex,
        burst_seconds=0,
        crm_base_url=base,
        crm_token=SecretStr(TOKEN),
        crm_cuentas=frozenset({cuenta}),
        crm_permitir_http_local=True,
    )
    aplicar(settings)
    store = Almacen(settings)
    store.abrir()
    telefono = "51999999042"
    try:
        with store.conexion() as con:
            con.execute(
                "INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase) VALUES(%s,%s,'7712','NUEVO')",
                (cuenta, "renaser-http-ficticio"),
            )
            # La prueba no es del horario de contacto: todo el día, para que corra a cualquier hora.
            con.execute(
                "INSERT INTO calendario_contacto(cuenta_id,hora_inicio,hora_fin) VALUES(%s,'00:00','23:59')",
                (cuenta,),
            )
        async with ClienteCRM.configurado(settings) as crm:
            with TestClient(crear_app(settings, store)) as api:

                def ingresar(texto):
                    mensaje = {
                        "id": "wamid.campana-ficticia." + str(nuevo_id()),
                        "from": telefono,
                        "timestamp": str(int(ahora().timestamp())),
                        "type": "text",
                        "text": {"body": texto},
                    }
                    raw = json.dumps(
                        {
                            "object": "whatsapp_business_account",
                            "entry": [
                                {
                                    "changes": [
                                        {
                                            "field": "messages",
                                            "value": {
                                                "metadata": {"phone_number_id": "7712"},
                                                "messages": [mensaje],
                                            },
                                        }
                                    ]
                                }
                            ],
                        }
                    ).encode()
                    firma = (
                        "sha256="
                        + hmac.new(
                            settings.meta_app_secret.get_secret_value().encode(), raw, hashlib.sha256
                        ).hexdigest()
                    )
                    result = api.post(
                        "/webhooks/whatsapp", content=raw, headers={"X-Hub-Signature-256": firma}
                    )
                    assert result.status_code == 200 and result.json()["aceptados"] == 1

                ingresar(f"Hola, quiero info del encuentro (c:{codigo})")
                ingresar("Hola (c:zzzzzzzz)")
            atribuciones = Atribuciones(store, crm)
            assert await atribuciones.una_vez() and await atribuciones.una_vez()
            assert not await atribuciones.una_vez()
            with store.conexion() as con:
                estados = [
                    (t["payload"]["codigo"], t["estado"], (t["resultado"] or {}).get("reason"))
                    for t in con.execute(
                        "SELECT * FROM trabajo_integracion WHERE tipo='atribucion.campana' "
                        "ORDER BY created_at"
                    ).fetchall()
                ]
            assert estados == [(codigo, "APLICADO", None), ("zzzzzzzz", "RECHAZADO", "codigo_desconocido")]
            with psycopg.connect(DB) as con:
                temperatura, campana = con.execute(
                    """SELECT i.temperatura, i.campana_id FROM crm.interesado i
                    WHERE i.telefono_normalizado=%s AND i.evento_id=%s""",
                    ("+" + telefono, evento),
                ).fetchone()
                assert temperatura == "TIBIO" and campana is not None
                assert (
                    con.execute(
                        """SELECT count(*) FROM crm.bot_recorrido WHERE telefono_normalizado=%s
                        AND paso='CAMPANA_ENTRADA' AND campana_id=%s""",
                        ("+" + telefono, campana),
                    ).fetchone()[0]
                    == 1
                )
            resultados = [
                {
                    "caso": "enlace (c:…) por webhook firmado, atribución HTTP e interesado",
                    "estado": "APROBADO",
                },
                {"caso": "código desconocido sin efecto ni reintento", "estado": "APROBADO"},
            ]
            sujeto = SujetoCanal(
                account_id=cuenta,
                conversation_id=nuevo_id(),
                message_id=nuevo_id(),
                provider_message_id="wamid.ficticio." + str(nuevo_id()),
                interlocutor=telefono,
                occurred_at=ahora(),
                evidence_hash=digest("Sí, acepto inscribirme"),
            )
            inscrita = await crm.aplicar(
                SolicitudOperacion.model_validate(
                    {
                        "operation_id": nuevo_id(),
                        "subject_ref": sujeto,
                        "request_evidence": "Sí, acepto inscribirme",
                        "expires_at": ahora() + timedelta(minutes=5),
                        "correlation_id": nuevo_id(),
                        "operation": {
                            "type": "INSCRIBIR",
                            "nombre": "Ana de campaña ficticia",
                            "evento_id": evento,
                            "dias": [dias[0]],
                            "consentimiento": {
                                "texto": "Autorizo mi entrada y los recordatorios de esta sesión.",
                                "version": "ensayo-http-v1",
                                "occurred_at": sujeto.occurred_at,
                                "origen": "WHATSAPP",
                                "message_id": sujeto.message_id,
                            },
                        },
                    }
                )
            )
            assert inscrita.estado == "APLICADA"
            with psycopg.connect(DB) as con:
                atribuida = con.execute(
                    "SELECT campana_id, canal FROM crm.campana_atribucion WHERE asistente_id=%s",
                    (inscrita.crm_ids["registro_id"],),
                ).fetchall()
            assert atribuida == [(campana, "WHATSAPP")]
            resultados.append({"caso": "inscripción posterior atribuida a la campaña", "estado": "APROBADO"})
            return resultados
    finally:
        store.cerrar()
        with psycopg.connect(BOT_DB) as con:
            con.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(settings.database_schema)))


def firmar_y_enviar(api, settings, cuenta_externa, mensaje, perfil=None):
    """Webhook de Meta firmado con el secreto de ensayo, con un mensaje y, si se pide, el nombre de perfil."""
    valor = {"metadata": {"phone_number_id": cuenta_externa}, "messages": [mensaje]}
    if perfil is not None:
        valor["contacts"] = [{"profile": {"name": perfil}, "wa_id": mensaje["from"]}]
    raw = json.dumps(
        {
            "object": "whatsapp_business_account",
            "entry": [{"changes": [{"field": "messages", "value": valor}]}],
        }
    ).encode()
    firma = (
        "sha256="
        + hmac.new(settings.meta_app_secret.get_secret_value().encode(), raw, hashlib.sha256).hexdigest()
    )
    result = api.post("/webhooks/whatsapp", content=raw, headers={"X-Hub-Signature-256": firma})
    assert result.status_code == 200 and result.json()["aceptados"] == 1


async def inscribir(crm, cuenta, evento, dia, telefono, nombre):
    sujeto = SujetoCanal(
        account_id=cuenta,
        conversation_id=nuevo_id(),
        message_id=nuevo_id(),
        provider_message_id="wamid.ficticio." + str(nuevo_id()),
        interlocutor=telefono,
        occurred_at=ahora(),
        evidence_hash=digest("Sí, acepto inscribirme"),
    )
    resultado = await crm.aplicar(
        SolicitudOperacion.model_validate(
            {
                "operation_id": nuevo_id(),
                "subject_ref": sujeto,
                "request_evidence": "Sí, acepto inscribirme",
                "expires_at": ahora() + timedelta(minutes=5),
                "correlation_id": nuevo_id(),
                "operation": {
                    "type": "INSCRIBIR",
                    "nombre": nombre,
                    "evento_id": evento,
                    "dias": [dia],
                    "consentimiento": {
                        "texto": "Autorizo mi entrada y los recordatorios de esta sesión.",
                        "version": "ensayo-http-v1",
                        "occurred_at": sujeto.occurred_at,
                        "origen": "WHATSAPP",
                        "message_id": sujeto.message_id,
                    },
                },
            }
        )
    )
    assert resultado.estado == "APLICADA"
    return resultado.crm_ids["registro_id"]


async def probar_flujos(base, cuenta, evento, dias):
    """PAR-04: encuesta de un WhatsApp Flow por webhook firmado hasta crm.feedback.

    El flow_token con el asistente de otra persona no tiene efecto (RECHAZADO, sin feedback).
    """
    settings = Settings(
        _env_file=None,
        environment="test",
        database_url=SecretStr(BOT_DB),
        database_schema="http_flujos_" + nuevo_id().hex,
        burst_seconds=0,
        crm_base_url=base,
        crm_token=SecretStr(TOKEN),
        crm_cuentas=frozenset({cuenta}),
        crm_permitir_http_local=True,
    )
    aplicar(settings)
    store = Almacen(settings)
    store.abrir()
    propio, ajeno = "51999999044", "51999999045"
    try:
        with store.conexion() as con:
            con.execute(
                "INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase) VALUES(%s,%s,'7713','NUEVO')",
                (cuenta, "renaser-http-ficticio"),
            )
            # La prueba no es del horario de contacto: todo el día, para que corra a cualquier hora.
            con.execute(
                "INSERT INTO calendario_contacto(cuenta_id,hora_inicio,hora_fin) VALUES(%s,'00:00','23:59')",
                (cuenta,),
            )
        async with ClienteCRM.configurado(settings) as crm:
            mio = await inscribir(crm, cuenta, evento, dias[0], propio, "Eva de encuesta ficticia")
            otro = await inscribir(crm, cuenta, evento, dias[0], ajeno, "Otra persona ficticia")

            def encuesta(asistente, calificacion):
                return {
                    "id": "wamid.flujo-ficticio." + str(nuevo_id()),
                    "from": propio,
                    "timestamp": str(int(ahora().timestamp())),
                    "type": "interactive",
                    "interactive": {
                        "type": "nfm_reply",
                        "nfm_reply": {
                            "name": "flow",
                            "body": "Sent",
                            "response_json": json.dumps(
                                {
                                    "flow_token": f"feedback_evento:{asistente}",
                                    "calificacion": calificacion,
                                    "bien": "La charla de ensayo",
                                    "mejorar": "El sonido",
                                }
                            ),
                        },
                    },
                }

            with TestClient(crear_app(settings, store)) as api:
                firmar_y_enviar(api, settings, "7713", encuesta(mio, 5))
                firmar_y_enviar(api, settings, "7713", encuesta(otro, 1))
            flujos = Flujos(store, crm)
            assert await flujos.una_vez() and await flujos.una_vez()
            assert not await flujos.una_vez()
            with store.conexion() as con:
                estados = [
                    (t["estado"], (t["resultado"] or {}).get("reason"))
                    for t in con.execute(
                        "SELECT * FROM trabajo_integracion WHERE tipo='flujo.respondido' ORDER BY created_at"
                    ).fetchall()
                ]
                # Un formulario respondido no abre turno del bot.
                pendientes = con.execute(
                    "SELECT count(*) n FROM conversacion WHERE ultima_entrada_secuencia>procesada_hasta"
                ).fetchone()["n"]
            assert estados == [("APLICADO", None), ("RECHAZADO", "asistente_ajeno")]
            assert pendientes == 0
            with psycopg.connect(DB) as con:
                assert con.execute(
                    "SELECT calificacion, bien, mejorar FROM crm.feedback WHERE asistente_id=%s", (mio,)
                ).fetchall() == [(5, "La charla de ensayo", "El sonido")]
                assert (
                    con.execute(
                        "SELECT count(*) FROM crm.feedback WHERE asistente_id=%s", (otro,)
                    ).fetchone()[0]
                    == 0
                )
            return [
                {
                    "caso": "encuesta de Flow por webhook firmado guardada en crm.feedback",
                    "estado": "APROBADO",
                },
                {"caso": "flow_token de otra persona sin efecto", "estado": "APROBADO"},
            ]
    finally:
        store.cerrar()
        with psycopg.connect(BOT_DB) as con:
            con.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(settings.database_schema)))


def agenda_de(registro):
    """«plantilla:offset» de lo que el CRM programó para esa persona (sin lo cancelado)."""
    with psycopg.connect(DB) as con:
        filas = con.execute(
            """SELECT plantilla || ':' || offset_min FROM crm.envio_programado
               WHERE asistente_id=%s AND estado<>'CANCELADO' ORDER BY 1""",
            (registro,),
        ).fetchall()
    return [f[0] for f in filas]


async def probar_recordatorios(base, cuenta, evento, dias):
    """Evento gratuito con «recordar sin confirmar»: inscribirse por el bot, sin tocar «Confirmo», ya deja
    programados la entrada, los dos recordatorios, la ubicación y la encuesta."""
    async with ClienteCRM(base, SecretStr(TOKEN), frozenset({cuenta}), permitir_http_local=True) as crm:
        registro = await inscribir(crm, cuenta, evento, dias[0], "51999999080", "Reme Recordada")
    esperado = [
        "encuesta_post_evento:120",
        "entrada_evento:-1440",
        "recordatorio_evento:-120",
        "recordatorio_evento:-1440",
        "ubicacion_evento:-120",
    ]
    assert agenda_de(registro) == esperado, agenda_de(registro)
    return [{"caso": "recordatorios: sin confirmar, todo programado", "agenda": esperado}]


async def probar_cobro_crm(base, cuenta, evento, dias):
    """Evento cuya única campaña cobra con el CRM (spec 018).

    Inscribirse por el bot ya trae el código de pago; el botón de pago da el mismo; pagar con el simulador
    entrega la entrada, confirma y programa recordatorios.
    """
    resultados = []
    activar = httpx.post(
        base + "/api/admin/cobros/cuentas",
        json={
            "proveedor": "SIMULADOR",
            "alias": "Cuenta de ensayo",
            "referenciaCredenciales": SECRETO_SIMULADOR,
        },
    )
    assert activar.status_code == 201, activar.text
    async with ClienteCRM(base, SecretStr(TOKEN), frozenset({cuenta}), permitir_http_local=True) as crm:
        sujeto = SujetoCanal(
            account_id=cuenta,
            conversation_id=nuevo_id(),
            message_id=nuevo_id(),
            provider_message_id="wamid.ficticio." + str(nuevo_id()),
            interlocutor="51999999090",
            occurred_at=ahora(),
            evidence_hash=digest("Sí, acepto inscribirme"),
        )
        inscripcion = await crm.aplicar(
            SolicitudOperacion.model_validate(
                {
                    "operation_id": nuevo_id(),
                    "subject_ref": sujeto,
                    "request_evidence": "Sí, acepto inscribirme",
                    "expires_at": ahora() + timedelta(minutes=5),
                    "correlation_id": nuevo_id(),
                    "operation": {
                        "type": "INSCRIBIR",
                        "nombre": "Carla Cobro de prueba",
                        "evento_id": evento,
                        "dias": [dias[0]],
                        "consentimiento": {
                            "texto": "Autorizo mi entrada y los recordatorios de esta sesión.",
                            "version": "ensayo-http-v1",
                            "occurred_at": sujeto.occurred_at,
                            "origen": "WHATSAPP",
                            "message_id": sujeto.message_id,
                        },
                    },
                }
            )
        )
        assert inscripcion.reason == "pago_pendiente", inscripcion
        assert inscripcion.instruccion_pago is not None, inscripcion
        codigo = inscripcion.instruccion_pago.codigo
        texto = HerramientasNegocio._texto_resultado(None, inscripcion)
        assert codigo in texto and "S/ 30.00" in texto and "alguien del equipo" not in texto, texto
        resultados.append({"caso": "cobro CRM: inscribirse ya trae el código", "bot": texto})

        registro = inscripcion.crm_ids["registro_id"]
        operacion = await crm.resolver_identidad(ResolverIdentidad(subject_ref=sujeto, proposito="OPERACION"))
        cobro = await crm.cobro(operacion, registro)
        assert cobro.estado == "LISTA" and cobro.codigo == codigo, cobro
        resultados.append({"caso": "cobro CRM: el botón de pago da el mismo código", "codigo": codigo})

        pago = httpx.post(base + f"/api/admin/simulador-pagos/{codigo}/pagar", json={"medio": "YAPE"})
        assert pago.status_code == 200 and pago.text == "PROCESADO", pago.text
        repetido = httpx.post(base + f"/api/admin/simulador-pagos/{codigo}/reembolsar")
        assert repetido.status_code == 200, repetido.text
        with psycopg.connect(DB) as con:
            orden = con.execute("SELECT estado FROM crm.orden_pago WHERE codigo=%s", (codigo,)).fetchone()[0]
        assert orden == "REEMBOLSADA", orden
        resultados.append({"caso": "cobro CRM: pago y reembolso por el simulador", "orden": orden})

    # Otra persona: paga y se queda pagada (entrada, confirmación y recordatorios).
    async with ClienteCRM(base, SecretStr(TOKEN), frozenset({cuenta}), permitir_http_local=True) as crm:
        registro = await inscribir(crm, cuenta, evento, dias[0], "51999999091", "Dani Pagado")
        with psycopg.connect(DB) as con:
            codigo = con.execute(
                "SELECT codigo FROM crm.orden_pago WHERE asistente_id=%s AND estado='PENDIENTE'", (registro,)
            ).fetchone()[0]
        pago = httpx.post(base + f"/api/admin/simulador-pagos/{codigo}/pagar")
        assert pago.text == "PROCESADO", pago.text
        with psycopg.connect(DB) as con:
            estado = con.execute("SELECT estado FROM crm.asistente WHERE id=%s", (registro,)).fetchone()[0]
            entradas = con.execute(
                "SELECT count(*) FROM crm.ticket_checkin WHERE asistente_id=%s AND invalidado_en IS NULL",
                (registro,),
            ).fetchone()[0]
        agenda = agenda_de(registro)
        assert estado == "CONFIRMADO" and entradas == 1, (estado, entradas)
        assert {"entrada_evento:-1440", "recordatorio_evento:-120", "encuesta_post_evento:120"} <= set(
            agenda
        ), agenda
        resultados.append({"caso": "cobro CRM: pagado, con entrada y recordatorios", "agenda": agenda})
    return resultados


TOKEN_AVISO_CIP = "token-e2e-del-aviso-cip-" + secrets.token_hex(8)
CELULAR_YAPE = "912345678"


async def inscribir_completo(crm, cuenta, evento, dia, telefono, nombre):
    """Como `inscribir`, pero devuelve también la persona acreditada y el resultado (con la instrucción)."""
    sujeto = SujetoCanal(
        account_id=cuenta,
        conversation_id=nuevo_id(),
        message_id=nuevo_id(),
        provider_message_id="wamid.ficticio." + str(nuevo_id()),
        interlocutor=telefono,
        occurred_at=ahora(),
        evidence_hash=digest("Sí, acepto inscribirme"),
    )
    resultado = await crm.aplicar(
        SolicitudOperacion.model_validate(
            {
                "operation_id": nuevo_id(),
                "subject_ref": sujeto,
                "request_evidence": "Sí, acepto inscribirme",
                "expires_at": ahora() + timedelta(minutes=5),
                "correlation_id": nuevo_id(),
                "operation": {
                    "type": "INSCRIBIR",
                    "nombre": nombre,
                    "evento_id": evento,
                    "dias": [dia],
                    "consentimiento": {
                        "texto": "Autorizo mi entrada y los recordatorios de esta sesión.",
                        "version": "ensayo-http-v1",
                        "occurred_at": sujeto.occurred_at,
                        "origen": "WHATSAPP",
                        "message_id": sujeto.message_id,
                    },
                },
            }
        )
    )
    assert resultado.estado == "APLICADA", resultado
    identidad = await crm.resolver_identidad(ResolverIdentidad(subject_ref=sujeto, proposito="OPERACION"))
    return identidad, resultado.crm_ids["registro_id"], resultado


def columnas_crm_con(valor):
    """Las columnas de texto del esquema crm que contienen ese valor (un secreto no debe estar en ninguna)."""
    halladas = []
    with psycopg.connect(DB) as con:
        columnas = con.execute(
            """SELECT table_name, column_name FROM information_schema.columns WHERE table_schema='crm'
               AND data_type IN ('text','character varying','character','json','jsonb')"""
        ).fetchall()
        for tabla, columna in columnas:
            n = con.execute(
                f'SELECT count(*) FROM crm."{tabla}" WHERE "{columna}"::text LIKE %s', (f"%{valor}%",)
            ).fetchone()[0]
            if n:
                halladas.append(f"{tabla}.{columna}")
    return halladas


def orden_de(registro):
    with psycopg.connect(DB) as con:
        return con.execute(
            "SELECT codigo, estado, medio, intentos_yape FROM crm.orden_pago WHERE asistente_id=%s",
            (registro,),
        ).fetchone()


def entradas_de(registro):
    with psycopg.connect(DB) as con:
        return con.execute(
            "SELECT count(*) FROM crm.ticket_checkin WHERE asistente_id=%s AND invalidado_en IS NULL",
            (registro,),
        ).fetchone()[0]


async def probar_metodos_de_pago(
    base, cuenta, evento_pago, dias_pago, evento_libre, dias_libre, niubiz, cruce
):
    """Pagar por Yape, por CIP y por tarjeta (spec 022) con Niubiz falso, y un evento gratuito que no lo toca.

    El bot elige el método con botones; aquí se prueba el contrato bot -> CRM real por HTTP: la instrucción
    de la inscripción trae los métodos, cada uno paga por el mismo camino del núcleo, y el código de Yape no
    queda en ninguna tabla del CRM."""
    resultados = []
    activar = httpx.post(
        base + "/api/admin/cobros/cuentas",
        json={
            "proveedor": "NIUBIZ",
            "alias": "Niubiz de ensayo",
            "referenciaCredenciales": "NIUBIZ_E2E_CLAVE",
            "metodos": ["TARJETA", "YAPE", "CIP"],
        },
    )
    assert activar.status_code == 201, activar.text
    cuenta_cobro = activar.json()["id"]
    try:
        async with ClienteCRM(base, SecretStr(TOKEN), frozenset({cuenta}), permitir_http_local=True) as crm:
            # ---- Yape: un código incorrecto y luego el correcto.
            identidad, registro, inscripcion = await inscribir_completo(
                crm, cuenta, evento_pago, dias_pago[0], "51999999101", "Yara Yape"
            )
            assert inscripcion.reason == "pago_pendiente", inscripcion
            instruccion = inscripcion.instruccion_pago
            assert instruccion is not None and instruccion.metodos == ["TARJETA", "YAPE", "CIP"], inscripcion
            assert instruccion.monto == "30.00" and instruccion.moneda == "PEN", instruccion
            malo = await crm.cobro_metodo(identidad, registro, "YAPE", yape=(CELULAR_YAPE, OTP_MALO))
            assert malo.estado == "RECHAZADO" and malo.puede_reintentar, malo
            assert entradas_de(registro) == 0
            bueno = await crm.cobro_metodo(identidad, registro, "YAPE", yape=(CELULAR_YAPE, OTP_BUENO))
            assert bueno.estado == "PAGADO", bueno
            codigo, estado, medio, intentos = orden_de(registro)
            assert (estado, medio, intentos) == ("PAGADA", "YAPE", 2), (estado, medio, intentos)
            assert entradas_de(registro) == 1
            otra_vez = await crm.cobro_metodo(identidad, registro, "YAPE", yape=(CELULAR_YAPE, OTP_BUENO))
            assert otra_vez.estado == "PAGADO" and niubiz.llamadas["autorizacion"] == 1, niubiz.llamadas
            for secreto in (OTP_BUENO, CELULAR_YAPE):
                assert columnas_crm_con(secreto) == [], (secreto, columnas_crm_con(secreto))
            resultados.append({"caso": "métodos: paga con Yape (código malo y luego bueno)", "orden": estado})

            # ---- CIP: el CRM da el número; el aviso con el token de la ruta paga la orden.
            identidad, registro, _ = await inscribir_completo(
                crm, cuenta, evento_pago, dias_pago[0], "51999999102", "Cipriana Banco"
            )
            cip = await crm.cobro_metodo(identidad, registro, "CIP")
            codigo, estado, _, _ = orden_de(registro)
            numero = str(niubiz.cips[codigo])
            assert cip.estado == "LISTA" and numero in cip.texto and "PagoEfectivo" in cip.texto, cip
            url = f"{base}/webhooks/pagos/niubiz/{cuenta_cobro}"
            aviso = {"operationNumber": codigo, "cip": int(numero), "status": "Paid", "amount": 30.0}
            assert httpx.post(url + "/token-falso", json=aviso).status_code == 401
            assert httpx.post(url + "/" + TOKEN_AVISO_CIP, json=aviso | {"cip": 1}).text == "SIN_ORDEN"
            assert orden_de(registro)[1] == "PENDIENTE" and entradas_de(registro) == 0
            pago = httpx.post(url + "/" + TOKEN_AVISO_CIP, json=aviso)
            assert pago.status_code == 200 and pago.text == "PROCESADO", pago.text
            assert httpx.post(url + "/" + TOKEN_AVISO_CIP, json=aviso).text == "REPETIDO"
            assert orden_de(registro)[1:3] == ("PAGADA", "PAGOEFECTIVO") and entradas_de(registro) == 1
            resultados.append({"caso": "métodos: paga con CIP (aviso con token de ruta)", "cip": numero})

            # ---- Tarjeta (enlace de Pago Link): el callback firmado confirma contra la consulta a Niubiz.
            identidad, registro, _ = await inscribir_completo(
                crm, cuenta, evento_pago, dias_pago[0], "51999999103", "Tarcila Tarjeta"
            )
            link = await crm.cobro_metodo(identidad, registro, "TARJETA")
            codigo = orden_de(registro)[0]
            assert link.estado == "LISTA" and "https://pagos.niubiz.prueba/l/" in link.texto, link
            cuerpo = json.dumps(
                {
                    "externalId": codigo,
                    "orderId": niubiz.ordenes[codigo]["orderId"],
                    "statusOrder": "COMPLETED",
                    "amount": 30.0,
                    "currency": "PEN",
                    "transactionId": TRANSACCION,
                }
            ).encode()
            firma = hmac.new(NIUBIZ_CLAVE.encode(), cuerpo, hashlib.sha256).hexdigest()
            sin_pago = httpx.post(
                url, content=cuerpo, headers={"NBZ-Signature": firma, "Content-Type": "application/json"}
            )
            assert sin_pago.status_code == 401, (
                sin_pago.text
            )  # Niubiz todavía no cobró: el callback solo no basta
            niubiz.pagar_link(codigo)
            pago = httpx.post(
                url, content=cuerpo, headers={"NBZ-Signature": firma, "Content-Type": "application/json"}
            )
            assert pago.text == "PROCESADO", pago.text
            assert orden_de(registro)[1] == "PAGADA" and entradas_de(registro) == 1
            resultados.append(
                {"caso": "métodos: paga con tarjeta (enlace y callback firmado)", "orden": "PAGADA"}
            )

            # ---- Evento gratuito: no hay cobro ni método, y Niubiz no se entera.
            antes = dict(niubiz.llamadas)
            identidad, registro, libre = await inscribir_completo(
                crm, cuenta, evento_libre, dias_libre[0], "51999999104", "Gael Gratis"
            )
            assert libre.reason is None and libre.instruccion_pago is None, libre
            for metodo, yape in (("YAPE", (CELULAR_YAPE, OTP_BUENO)), ("CIP", None), ("TARJETA", None)):
                r = await crm.cobro_metodo(identidad, registro, metodo, yape=yape)
                assert r.estado == "NO_COBRA_EL_CRM", r
            assert niubiz.llamadas == antes, (antes, niubiz.llamadas)
            resultados.append({"caso": "métodos: evento gratuito, sin pasarela", "llamadas": niubiz.llamadas})
            resultados.extend(
                await probar_capturas_de_pago(
                    base, cuenta, evento_pago, dias_pago, niubiz, cuenta_cobro, cruce["x_captura"]
                )
            )
            resultados.extend(await probar_cupos_y_metodos(base, cuenta, cruce, niubiz, cuenta_cobro, crm))
    finally:
        # Las demás pruebas cobran con el simulador: se vuelve a dejar activa su cuenta.
        httpx.post(
            base + "/api/admin/cobros/cuentas",
            json={
                "proveedor": "SIMULADOR",
                "alias": "Simulador de ensayo",
                "referenciaCredenciales": SECRETO_SIMULADOR,
            },
        )
    return resultados


async def probar_cupos_y_metodos(base, cuenta, cruce, niubiz, cuenta_cobro, crm):
    """Cruces de la 022 (Yape, CIP, tarjeta) con la 023 (cupos): quién se queda con el último cupo y qué pasa
    con un pago que llega sin cupo."""
    from types import SimpleNamespace

    resultados = []
    url = f"{base}/webhooks/pagos/niubiz/{cuenta_cobro}/{TOKEN_AVISO_CIP}"

    # ---- Yape con 1 cupo y 2 personas que lo intentan: una paga, a la otra no se le cobra.
    evento, campana, dia = cruce["x_yape"]
    i1, r1, ins1 = await inscribir_completo(crm, cuenta, evento, dia, "51999999121", "Yola Yape")
    i2, r2, ins2 = await inscribir_completo(crm, cuenta, evento, dia, "51999999122", "Yuri Yape")
    assert ins1.instruccion_pago is not None and ins2.reason == "sin_aforo", (ins1, ins2)
    autorizaciones = niubiz.llamadas["autorizacion"]
    p1, p2 = await asyncio.gather(
        crm.cobro_metodo(i1, r1, "YAPE", yape=(CELULAR_YAPE, OTP_BUENO)),
        crm.cobro_metodo(i2, r2, "YAPE", yape=(CELULAR_YAPE, OTP_BUENO)),
    )
    assert p1.estado == "PAGADO", p1
    assert p2.estado == "SIN_CUPO" and p2.campana, p2
    assert niubiz.llamadas["autorizacion"] == autorizaciones + 1, (
        niubiz.llamadas
    )  # a la segunda no se le cobró
    assert escalar("SELECT estado FROM crm.cupo WHERE asistente_id=%s", r1) == "OCUPADO"
    assert entradas_de(r1) == 1 and entradas_de(r2) == 0
    texto = texto_sin_aforo_de(p2)
    assert texto.startswith("Lo sentimos mucho, Yuri") and "lista de espera" in texto, texto
    resultados.append(
        {"caso": "cruce: Yape con 1 cupo y 2 personas, una paga y la otra no se cobra", "bot": texto}
    )

    # ---- Cambiar de método (tarjeta -> CIP) sin perder el cupo: la reserva y la orden se amplían.
    evento, campana, dia = cruce["x_cambio"]
    i3, r3, _ = await inscribir_completo(crm, cuenta, evento, dia, "51999999123", "Cambio Metodo")
    vence_link = escalar("SELECT vence_en FROM crm.cupo WHERE asistente_id=%s", r3)
    assert (await crm.cobro_metodo(i3, r3, "TARJETA")).estado == "LISTA"
    cip = await crm.cobro_metodo(i3, r3, "CIP")
    assert cip.estado == "LISTA" and "PagoEfectivo" in cip.texto, cip
    vence_cip = escalar("SELECT vence_en FROM crm.cupo WHERE asistente_id=%s", r3)
    vence_orden = escalar("SELECT vence_en FROM crm.orden_pago WHERE asistente_id=%s", r3)
    assert (vence_cip - vence_link).total_seconds() >= 8, (
        vence_link,
        vence_cip,
    )  # 25 s de CIP contra 12 s de link
    assert abs((vence_orden - vence_cip).total_seconds()) < 0.01, (vence_orden, vence_cip)
    time.sleep(14)  # ya pasó la reserva original del link: con el CIP el cupo sigue siendo suyo
    assert escalar("SELECT estado FROM crm.cupo WHERE asistente_id=%s", r3) == "RESERVADO"
    assert orden_de(r3)[1] == "PENDIENTE"
    _, _, otra = await inscribir_completo(crm, cuenta, evento, dia, "51999999124", "Otro Interesado")
    assert otra.reason == "sin_aforo", otra
    codigo = orden_de(r3)[0]
    aviso = {"operationNumber": codigo, "cip": niubiz.cips[codigo], "status": "Paid", "amount": 30.0}
    assert httpx.post(url, json=aviso).text == "PROCESADO"
    assert orden_de(r3)[1] == "PAGADA" and entradas_de(r3) == 1
    assert escalar("SELECT estado FROM crm.cupo WHERE asistente_id=%s", r3) == "OCUPADO"
    resultados.append(
        {
            "caso": "cruce: cambia de tarjeta a CIP sin perder el cupo",
            "amplia_s": (vence_cip - vence_link).total_seconds(),
        }
    )

    # ---- Un CIP que vence y se paga tarde con el cupo tomado: devolución para el equipo y aviso honesto.
    evento, campana, dia = cruce["x_cip_tarde"]
    i4, r4, _ = await inscribir_completo(crm, cuenta, evento, dia, "51999999125", "Cipriano Tarde")
    assert (await crm.cobro_metodo(i4, r4, "CIP")).estado == "LISTA"
    codigo4 = orden_de(r4)[0]
    assert esperar(lambda: orden_de(r4)[1] == "VENCIDA", 60), orden_de(r4)
    _, r5, ins5 = await inscribir_completo(crm, cuenta, evento, dia, "51999999126", "Quien Si Alcanzo")
    assert ins5.instruccion_pago is not None, ins5  # tomó el cupo que soltó el CIP vencido
    aviso4 = {"operationNumber": codigo4, "cip": niubiz.cips[codigo4], "status": "Paid", "amount": 30.0}
    assert httpx.post(url, json=aviso4).text == "PROCESADO"
    assert orden_de(r4)[1] == "REEMBOLSADA" and entradas_de(r4) == 0
    assert (
        escalar(
            "SELECT d.estado FROM crm.devolucion d JOIN crm.orden_pago o ON o.id=d.orden_id"
            " WHERE o.codigo=%s",
            codigo4,
        )
        == "EQUIPO"
    )
    assert (
        escalar(
            "SELECT count(*) FROM crm.auditoria WHERE accion='DEVOLUCION_PARA_EL_EQUIPO' AND entidad_id="
            "(SELECT id FROM crm.orden_pago WHERE codigo=%s)",
            codigo4,
        )
        == 1
    )
    assert escalar("SELECT prioridad FROM crm.lista_espera WHERE asistente_id=%s", r4) == 1
    assert mensajes_a(SimpleNamespace(telefono="51999999125"), "TEXTO"), "falta el mensaje honesto al cliente"
    assert escalar("SELECT estado FROM crm.cupo WHERE asistente_id=%s", r5) in ("RESERVADO", "LIBERADO")
    resultados.append(
        {
            "caso": "cruce: CIP tarde sin cupo, devolución para el equipo y aviso honesto",
            "orden": "REEMBOLSADA",
        }
    )
    return resultados


async def probar_capturas_de_pago(base, cuenta, evento, dias, niubiz, cuenta_cobro, cruce_captura):
    """Antifraude (spec 022): el bot real, con el CRM real por HTTP, ante capturas de pantalla.

    Una captura con un pago pendiente recibe «estamos verificando» (sin IA, una vez cada pocos minutos) y
    NUNCA confirma nada: la entrada sale cuando llega el aviso de verdad, y entonces el bot avisa «llegó con
    éxito» una sola vez. Quien manda una captura y no paga no recibe confirmación y su reserva vence igual."""
    resultados = []
    settings = Settings(
        _env_file=None,
        environment="test",
        database_url=SecretStr(BOT_DB),
        database_schema="http_" + nuevo_id().hex,
        burst_seconds=0,
        crm_base_url=base,
        crm_token=SecretStr(TOKEN),
        crm_cuentas=frozenset({cuenta}),
        crm_permitir_http_local=True,
    )
    aplicar(settings)
    store = Almacen(settings)
    store.abrir()
    try:
        with store.conexion() as con:
            con.execute(
                "INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase) VALUES(%s,%s,'7711','NUEVO')",
                (cuenta, "renaser-http-ficticio"),
            )
            con.execute(
                "INSERT INTO calendario_contacto(cuenta_id,hora_inicio,hora_fin) VALUES(%s,'00:00','23:59')",
                (cuenta,),
            )
        canal = MetaFake()

        def despachar():
            while Despachador(store, canal).una_vez():
                pass

        def salientes():
            with store.conexion() as con:
                return [
                    f["texto"]
                    for f in con.execute(
                        "SELECT texto FROM mensaje WHERE direccion='SALIENTE' ORDER BY secuencia"
                    )
                ]

        def imagen(telefono, numero):
            return Entrada(
                cuenta_externa="7711",
                provider_message_id=f"wamid.captura.{telefono}.{numero}",
                remitente=telefono,
                tipo="image",
                texto="",
                timestamp=ahora().replace(microsecond=0),
                contenido={"type": "image", "image": {"id": "1001", "mime_type": "image/jpeg"}},
            )

        async with ClienteCRM.configurado(settings) as crm:
            turnos = Turnos(store, Coordinador(settings), HerramientasNegocio(store, crm))
            avisos = Pagos(store, crm)

            async def captura(telefono, numero):
                store.ingresar([imagen(telefono, numero)])
                await turnos.una_vez()
                despachar()

            def menu_mostrado(telefono, registro):
                """Lo que anota el bot al enseñar los botones de pago (la misma función del turno)."""
                with store.conexion() as con:
                    conversacion = con.execute(
                        "SELECT c.id FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id "
                        "WHERE i.interlocutor=%s",
                        (telefono,),
                    ).fetchone()["id"]
                    menu = pagos_metodos.menu(registro, None, ["YAPE", "CIP", "TARJETA"], "", "30.00", "PEN")
                    pagos_metodos.anotar_menu(con, conversacion, registro, None, menu)

            # ---- Quien paga: captura -> «verificando» -> llega el aviso -> «llegó con éxito» y la entrada.
            tel = "51999999111"
            identidad, registro, _ = await inscribir_completo(
                crm, cuenta, evento, dias[0], tel, "Cata Captura"
            )
            cip = await crm.cobro_metodo(identidad, registro, "CIP")
            assert cip.estado == "LISTA", cip
            await captura(tel, 1)
            assert salientes() == [pagos_metodos.CAPTURA], salientes()
            await captura(tel, 2)  # repetida: ningún mensaje más
            assert salientes() == [pagos_metodos.CAPTURA], salientes()
            codigo = orden_de(registro)[0]
            assert (
                orden_de(registro)[1] == "PENDIENTE" and entradas_de(registro) == 0
            )  # la captura no confirma
            menu_mostrado(tel, registro)
            assert await avisos.avisar_pagados() == 0
            aviso = {"operationNumber": codigo, "cip": niubiz.cips[codigo], "status": "Paid", "amount": 30.0}
            url = f"{base}/webhooks/pagos/niubiz/{cuenta_cobro}/{TOKEN_AVISO_CIP}"
            assert httpx.post(url, json=aviso).text == "PROCESADO"
            assert orden_de(registro)[1] == "PAGADA" and entradas_de(registro) == 1
            avisos.vistos.clear()
            assert await avisos.avisar_pagados() == 1
            despachar()
            assert salientes()[-1] == "¡Tu pago de S/ 30.00 llegó con éxito! ✅", salientes()
            avisos.vistos.clear()
            assert await avisos.avisar_pagados() == 0  # ni la conciliación ni otra vuelta lo repiten
            assert salientes().count("¡Tu pago de S/ 30.00 llegó con éxito! ✅") == 1
            resultados.append(
                {"caso": "capturas: verificando, luego el aviso de verdad y la entrada", "bot": salientes()}
            )

            # ---- Quien manda una captura y nunca paga: nada se confirma y la reserva vence igual.
            tel2 = "51999999112"
            identidad2, registro2, _ = await inscribir_completo(
                crm, cuenta, evento, dias[0], tel2, "Nora Nunca"
            )
            await captura(tel2, 1)
            menu_mostrado(tel2, registro2)
            avisos.vistos.clear()
            assert await avisos.avisar_pagados() == 0
            assert orden_de(registro2)[1] == "PENDIENTE" and entradas_de(registro2) == 0
            with psycopg.connect(DB) as con:  # pasa el plazo de la reserva sin pagar
                con.execute(
                    "UPDATE crm.orden_pago SET creada_en=now()-interval '25 hours', "
                    "vence_en=now()-interval '1 minute' WHERE asistente_id=%s",
                    (registro2,),
                )
            vigentes = (
                await crm.registros(
                    await crm.resolver_identidad(
                        ResolverIdentidad(subject_ref=identidad2.subject_ref, proposito="CONSULTAR_REGISTRO")
                    )
                )
            )["items"]
            assert not any(v.pago_pendiente for v in vigentes if v.registro_id == registro2), vigentes
            avisos.vistos.clear()
            assert await avisos.avisar_pagados() == 0
            assert orden_de(registro2)[1] != "PAGADA" and entradas_de(registro2) == 0
            textos = salientes()
            assert not any("llegó con éxito" in t and "Nora" in t for t in textos)
            assert textos.count("¡Tu pago de S/ 30.00 llegó con éxito! ✅") == 1  # solo el de quien sí pagó
            resultados.append(
                {
                    "caso": "capturas: sin pago no hay confirmación y la reserva vence",
                    "orden": orden_de(registro2)[1],
                }
            )

            # ---- Spec 023: una captura con la reserva por vencer no la extiende; vence a su hora.
            evento_c, campana_c, dia_c = cruce_captura
            tel3 = "51999999131"
            _, registro3, _ = await inscribir_completo(crm, cuenta, evento_c, dia_c, tel3, "Cleo Captura")
            vence_cupo0 = escalar("SELECT vence_en FROM crm.cupo WHERE asistente_id=%s", registro3)
            vence_orden0 = escalar("SELECT vence_en FROM crm.orden_pago WHERE asistente_id=%s", registro3)
            time.sleep(5)
            antes = salientes().count(pagos_metodos.CAPTURA)
            await captura(tel3, 1)
            assert salientes().count(pagos_metodos.CAPTURA) == antes + 1, salientes()
            assert escalar("SELECT vence_en FROM crm.cupo WHERE asistente_id=%s", registro3) == vence_cupo0
            assert (
                escalar("SELECT vence_en FROM crm.orden_pago WHERE asistente_id=%s", registro3)
                == vence_orden0
            )
            assert esperar(lambda: orden_de(registro3)[1] == "VENCIDA", 30)
            assert escalar("SELECT estado FROM crm.cupo WHERE asistente_id=%s", registro3) == "LIBERADO"
            assert entradas_de(registro3) == 0
            assert salientes().count("¡Tu pago de S/ 30.00 llegó con éxito! ✅") == 1
            resultados.append(
                {
                    "caso": "cupos+capturas: la captura no extiende la reserva, que vence a su hora",
                    "orden": "VENCIDA",
                }
            )
    finally:
        store.cerrar()
    return resultados


async def probar_pago(base, cuenta, evento, dias, slug):
    """Sin pago no hay entrada (specs/018, R0), por HTTP real contra el CRM y su PostgreSQL de ensayo.

    Evento cuyas campañas son todas de pago, inscripción por el bot sin código: queda registrado como
    interesado y sin entrada; pedirla no da error sino «pago pendiente»; el pago de Hotmart la libera.
    """
    telefono = "51999999070"
    resultados = []

    def entradas(registro):
        with psycopg.connect(DB) as con:
            return con.execute(
                "SELECT count(*) FROM crm.ticket_checkin WHERE asistente_id=%s AND invalidado_en IS NULL",
                (registro,),
            ).fetchone()[0]

    async with ClienteCRM(base, SecretStr(TOKEN), frozenset({cuenta}), permitir_http_local=True) as crm:
        sujeto = SujetoCanal(
            account_id=cuenta,
            conversation_id=nuevo_id(),
            message_id=nuevo_id(),
            provider_message_id="wamid.ficticio." + str(nuevo_id()),
            interlocutor=telefono,
            occurred_at=ahora(),
            evidence_hash=digest("Sí, acepto inscribirme"),
        )
        inscripcion = await crm.aplicar(
            SolicitudOperacion.model_validate(
                {
                    "operation_id": nuevo_id(),
                    "subject_ref": sujeto,
                    "request_evidence": "Sí, acepto inscribirme",
                    "expires_at": ahora() + timedelta(minutes=5),
                    "correlation_id": nuevo_id(),
                    "operation": {
                        "type": "INSCRIBIR",
                        "nombre": "Pía Pago de prueba",
                        "evento_id": evento,
                        "dias": [dias[0]],
                        "consentimiento": {
                            "texto": "Autorizo mi entrada y los recordatorios de esta sesión.",
                            "version": "ensayo-http-v1",
                            "occurred_at": sujeto.occurred_at,
                            "origen": "WHATSAPP",
                            "message_id": sujeto.message_id,
                        },
                    },
                }
            )
        )
        registro = inscripcion.crm_ids["registro_id"]
        assert inscripcion.estado == "APLICADA" and inscripcion.reason == "pago_pendiente", inscripcion
        assert entradas(registro) == 0
        assert not any(p.startswith(("recordatorio_evento", "entrada_evento")) for p in agenda_de(registro))
        with psycopg.connect(DB) as con:
            fila = con.execute(
                "SELECT estado, requiere_pago FROM crm.asistente WHERE id=%s", (registro,)
            ).fetchone()
        assert fila == ("REGISTRADO", True), fila
        texto = HerramientasNegocio._texto_resultado(None, inscripcion)
        assert "se activa cuando se confirme tu pago" in texto and "botón" not in texto
        resultados.append({"caso": "pago: inscrito como interesado, sin entrada", "bot": texto})

        identidad = await crm.resolver_identidad(ResolverIdentidad(subject_ref=sujeto, proposito="OPERACION"))
        version = inscripcion.business_version

        async def pedir(op):
            return await crm.aplicar(
                SolicitudOperacion.model_validate(
                    {
                        "operation_id": nuevo_id(),
                        "subject_ref": sujeto,
                        "vinculo_id": identidad.vinculo_id,
                        "expected_version": version,
                        "request_evidence": "Solicito " + op["type"],
                        "expires_at": ahora() + timedelta(minutes=5),
                        "correlation_id": nuevo_id(),
                        "operation": op,
                    }
                )
            )

        for op in (
            {"type": "CONFIRMAR_PARTICIPACION", "registro_id": registro},
            {"type": "REENVIAR_QR", "registro_id": registro, "dia_id": dias[0]},
        ):
            r = await pedir(op)
            assert r.estado == "RECHAZADA" and r.reason == "pago_pendiente", r
            texto = HerramientasNegocio._texto_resultado(None, r)
            assert texto.startswith("Tu entrada se activa cuando se confirme tu pago")
            resultados.append({"caso": f"pago: {op['type']} sin pagar", "bot": texto})
        r = await pedir({"type": "ELEGIR_DIAS", "registro_id": registro, "dias": dias})
        assert r.estado == "APLICADA" and entradas(registro) == 0, r
        version = r.business_version
        resultados.append({"caso": "pago: elegir días sin pagar no da entrada", "estado": r.estado})

        aviso = {
            "id": "aviso-" + str(nuevo_id()),
            "creation_date": int(time.time() * 1000),
            "event": "PURCHASE_APPROVED",
            "version": "2.0.0",
            "data": {
                "product": {"id": 4512345, "name": "Evento de pago ficticio"},
                "buyer": {
                    "email": None,
                    "name": "Pía Pago de prueba",
                    "checkout_phone": "999999070",
                    "checkout_phone_code": "51",
                },
                "purchase": {
                    "transaction": "HP-" + str(nuevo_id()),
                    "status": "APPROVED",
                    "price": {"value": 30.0, "currency_value": "PEN"},
                    "origin": {"src": slug},
                },
            },
        }
        respuesta = httpx.post(base + "/webhooks/hotmart", json=aviso, headers={"X-HOTMART-HOTTOK": HOTTOK})
        assert respuesta.status_code == 200 and respuesta.text == "PROCESADO", respuesta.text
        assert entradas(registro) == 2, entradas(registro)
        with psycopg.connect(DB) as con:
            estado = con.execute("SELECT estado FROM crm.asistente WHERE id=%s", (registro,)).fetchone()[0]
        assert estado == "CONFIRMADO", estado
        agenda = agenda_de(registro)
        assert {
            "entrada_evento:-1440",
            "recordatorio_evento:-120",
            "ubicacion_evento:-120",
            "encuesta_post_evento:120",
        } <= set(agenda), agenda
        resultados.append({"caso": "pago: Hotmart libera la entrada, confirma y programa", "agenda": agenda})
    return resultados


# Cupos con reserva temporal y lista de espera (spec 023). El CRM corre con reserva de 12 s
# (--renaser.cupos.reserva-link) y su tarea de reservas cada 1 s, así el vencimiento se ve en segundos.
# Los mensajes del CRM a la persona quedan en crm.whatsapp_outbox (canal fake, ventana de 24 h abierta).


def crear_evento_con_cupos(con, evento, nombre, campanas):
    """Evento con un día. `campanas`: [(id, nombre, cupos, precio)]; precio None = gratuita."""
    dia = nuevo_id()
    con.execute(
        """INSERT INTO crm.evento (id, slug, nombre, sede, cierre_registro_min, tope_mensajes_dia,
                zona_horaria, creado_en, inscripcion_whatsapp, config_en_crm)
                VALUES (%s,%s,%s,'Local de ensayo',15,10,'America/Lima',now(),true,true)""",
        (evento, "cupos-" + str(evento), nombre),
    )
    con.execute(
        "INSERT INTO crm.dia_evento(id,evento_id,fecha,inicio,fin) VALUES(%s,%s,%s,'09:00','18:00')",
        (dia, evento, (datetime.now() + timedelta(days=3)).date()),
    )
    for i, (campana, titulo, cupos, precio) in enumerate(campanas):
        codigo = "".join(secrets.choice("23456789abcdefghjkmnpqrstvwxyz") for _ in range(8))
        con.execute(
            """INSERT INTO crm.campana (id, evento_id, dia_evento_id, nombre, codigo, estado, ruta_activa,
            creado_por, creado_en, actualizado_en, cupos, acceso, precio, moneda, modo_cobro)
            VALUES (%s,%s,%s,%s,%s,'ACTIVA',false,'ensayo',now() + make_interval(secs => %s),now(),%s,
                    %s,%s,%s,%s)""",
            (
                campana,
                evento,
                dia,
                titulo,
                codigo,
                i,
                cupos,
                "PAGO" if precio else "GRATIS",
                precio,
                "PEN" if precio else None,
                "CRM" if precio else "ENLACE_EXTERNO",
            ),
        )
    return dia


class Persona:
    """Una persona que escribe por WhatsApp: su sujeto de canal y lo que el CRM le contestó al inscribirse."""

    def __init__(self, cuenta, telefono):
        self.telefono = telefono
        self.sujeto = SujetoCanal(
            account_id=cuenta,
            conversation_id=nuevo_id(),
            message_id=nuevo_id(),
            provider_message_id="wamid.ficticio." + str(nuevo_id()),
            interlocutor=telefono,
            occurred_at=ahora(),
            evidence_hash=digest("Sí, acepto inscribirme"),
        )
        self.resultado = None

    @property
    def registro(self):
        return self.resultado.crm_ids["registro_id"]

    @property
    def codigo(self):
        i = self.resultado.instruccion_pago
        return None if i is None else i.codigo

    @property
    def texto(self):
        return HerramientasNegocio._texto_resultado(None, self.resultado)

    async def inscribir(self, crm, evento, dia, nombre):
        self.resultado = await crm.aplicar(
            SolicitudOperacion.model_validate(
                {
                    "operation_id": nuevo_id(),
                    "subject_ref": self.sujeto,
                    "request_evidence": "Sí, acepto inscribirme",
                    "expires_at": ahora() + timedelta(minutes=5),
                    "correlation_id": nuevo_id(),
                    "operation": {
                        "type": "INSCRIBIR",
                        "nombre": nombre,
                        "evento_id": evento,
                        "dias": [dia],
                        "consentimiento": {
                            "texto": "Autorizo mi entrada y los recordatorios de esta sesión.",
                            "version": "ensayo-http-v1",
                            "occurred_at": self.sujeto.occurred_at,
                            "origen": "WHATSAPP",
                            "message_id": self.sujeto.message_id,
                        },
                    },
                }
            )
        )
        assert self.resultado.estado == "APLICADA", self.resultado
        return self

    async def cobro(self, crm, campana=None):
        operacion = await crm.resolver_identidad(
            ResolverIdentidad(subject_ref=self.sujeto, proposito="OPERACION")
        )
        return await crm.cobro(operacion, self.registro, campana)

    async def cancelar(self, crm):
        identidad = await crm.resolver_identidad(
            ResolverIdentidad(subject_ref=self.sujeto, proposito="OPERACION")
        )
        r = await crm.aplicar(
            SolicitudOperacion.model_validate(
                {
                    "operation_id": nuevo_id(),
                    "subject_ref": self.sujeto,
                    "vinculo_id": identidad.vinculo_id,
                    "expected_version": self.resultado.business_version,
                    "request_evidence": "No podré ir",
                    "expires_at": ahora() + timedelta(minutes=5),
                    "correlation_id": nuevo_id(),
                    "operation": {"type": "CANCELAR_PARTICIPACION", "registro_id": self.registro},
                }
            )
        )
        assert r.estado == "APLICADA", r
        return r


def consulta(sql_texto, *params):
    with psycopg.connect(DB) as con:
        return con.execute(sql_texto, params).fetchall()


def escalar(sql_texto, *params):
    return consulta(sql_texto, *params)[0][0]


def mensajes_a(persona, tipo):
    """Lo que el CRM le mandó a esa persona (outbox): `INTERACTIVO` (botones) o `TEXTO`.

    El texto viaja al bot (el CRM no lo guarda en el outbox); su contenido exacto lo prueban los IT del CRM.
    """
    return consulta(
        "SELECT tipo FROM crm.whatsapp_outbox WHERE telefono_normalizado=%s AND tipo=%s",
        "+" + persona.telefono,
        tipo,
    )


def estado_orden(codigo):
    return escalar("SELECT estado FROM crm.orden_pago WHERE codigo=%s", codigo)


def cupos_de(campana, estado):
    return escalar("SELECT count(*) FROM crm.cupo WHERE campana_id=%s AND estado=%s", campana, estado)


def pagar(base, codigo, cuerpo=None):
    return httpx.post(base + f"/api/admin/simulador-pagos/{codigo}/pagar", json=cuerpo or {})


async def probar_cupos(base, cuenta, escenarios):
    """Casos 1 a 8 de la spec 023 por HTTP real: bot (contratos y textos) ↔ CRM ↔ PostgreSQL."""
    resultados = []
    activar = httpx.post(
        base + "/api/admin/cobros/cuentas",
        json={
            "proveedor": "SIMULADOR",
            "alias": "Cuenta de cupos",
            "referenciaCredenciales": SECRETO_SIMULADOR,
        },
    )
    assert activar.status_code == 201, activar.text
    contador = iter(range(10, 900))

    def telefono():
        return "5199" + f"{next(contador):07d}"

    async with ClienteCRM(base, SecretStr(TOKEN), frozenset({cuenta}), permitir_http_local=True) as crm:
        # ---- Caso 1: 20 personas piden pagar a la vez una campaña de 18 cupos.
        evento, campana, dia = escenarios["concurrente"]
        personas = [Persona(cuenta, telefono()) for _ in range(20)]
        await asyncio.gather(*(p.inscribir(crm, evento, dia, f"Persona {i}") for i, p in enumerate(personas)))
        con_cupo = [p for p in personas if p.resultado.instruccion_pago is not None]
        sin_cupo = [p for p in personas if p.resultado.reason == "sin_aforo"]
        assert len(con_cupo) == 18 and len(sin_cupo) == 2, (len(con_cupo), len(sin_cupo))
        assert cupos_de(campana, "RESERVADO") == 18
        assert (
            escalar("SELECT count(*) FROM crm.orden_pago WHERE campana_id=%s AND estado='PENDIENTE'", campana)
            == 18
        )
        assert (
            escalar(
                "SELECT count(*) FROM crm.lista_espera WHERE campana_id=%s AND estado='ESPERANDO'", campana
            )
            == 2
        )
        for p in sin_cupo:
            assert p.texto.startswith("Lo sentimos mucho, Persona") and "lista de espera" in p.texto, p.texto
            assert "otra persona" not in p.texto
        resultados.append(
            {
                "caso": "1: 20 piden pagar a la vez 18 cupos",
                "reservas": 18,
                "en_espera": 2,
                "bot": sin_cupo[0].texto,
            }
        )

        # ---- Caso 5: pago dentro del tiempo: PAGADA, entrada y el cupo pasa de reservado a ocupado.
        evento, campana, dia = escenarios["a_tiempo"]
        ana = await Persona(cuenta, telefono()).inscribir(crm, evento, dia, "Ana a Tiempo")
        assert ana.codigo, ana.resultado
        assert cupos_de(campana, "RESERVADO") == 1
        assert pagar(base, ana.codigo).text == "PROCESADO"
        assert estado_orden(ana.codigo) == "PAGADA"
        assert (
            escalar(
                "SELECT count(*) FROM crm.ticket_checkin WHERE asistente_id=%s AND invalidado_en IS NULL",
                ana.registro,
            )
            == 1
        )
        assert cupos_de(campana, "OCUPADO") == 1 and cupos_de(campana, "RESERVADO") == 0
        resultados.append({"caso": "5: pago a tiempo, entrada y cupo ocupado", "orden": "PAGADA"})

        # ---- Caso 6: evento gratuito con 2 cupos: el tercero espera; al cancelar el primero, recibe el cupo.
        evento, campana, dia = escenarios["gratuito"]
        g1 = await Persona(cuenta, telefono()).inscribir(crm, evento, dia, "Gabi Gratis")
        g2 = await Persona(cuenta, telefono()).inscribir(crm, evento, dia, "Gino Gratis")
        g3 = await Persona(cuenta, telefono()).inscribir(crm, evento, dia, "Gema Gratis")
        assert g1.resultado.reason != "sin_aforo" and g2.resultado.reason != "sin_aforo"
        assert g3.resultado.reason == "sin_aforo" and "Lo sentimos mucho, Gema" in g3.texto, g3.resultado
        assert cupos_de(campana, "OCUPADO") == 2
        assert escalar("SELECT count(*) FROM crm.ticket_checkin WHERE asistente_id=%s", g3.registro) == 0
        await g1.cancelar(crm)
        estado_g3 = escalar(
            "SELECT estado FROM crm.cupo WHERE campana_id=%s AND asistente_id=%s", campana, g3.registro
        )
        assert estado_g3 == "OCUPADO", estado_g3
        oferta_g3 = mensajes_a(g3, "TEXTO")
        assert oferta_g3, "la oferta no salió"
        assert (
            escalar(
                "SELECT count(*) FROM crm.ticket_checkin WHERE asistente_id=%s AND invalidado_en IS NULL",
                g3.registro,
            )
            == 1
        )
        resultados.append(
            {
                "caso": "6: gratuito lleno, espera y oferta al cancelar",
                "bot": g3.texto,
                "oferta": "mensaje de texto del CRM al primero de la lista",
            }
        )

        # ---- Caso 8: dos campañas del mismo evento cuentan por separado (A: 2 cupos, B: 3).
        evento, (camp_a, camp_b), dia = escenarios["dos_campanas"]
        p1 = await Persona(cuenta, telefono()).inscribir(crm, evento, dia, "Uno")
        p2 = await Persona(cuenta, telefono()).inscribir(crm, evento, dia, "Dos")
        p3 = await Persona(cuenta, telefono()).inscribir(crm, evento, dia, "Tres")
        assert p1.codigo and p2.codigo and p3.resultado.reason == "sin_aforo"
        assert "Cupos B" in p3.texto, p3.texto  # ofrece la otra campaña, que sí tiene lugar
        b3 = await p3.cobro(crm, camp_b)
        b4 = await (await Persona(cuenta, telefono()).inscribir(crm, evento, dia, "Cuatro")).cobro(
            crm, camp_b
        )
        p5 = await Persona(cuenta, telefono()).inscribir(crm, evento, dia, "Cinco")
        b5 = await p5.cobro(crm, camp_b)
        p6 = await Persona(cuenta, telefono()).inscribir(crm, evento, dia, "Seis")
        b6 = await p6.cobro(crm, camp_b)
        assert b3.estado == b4.estado == b5.estado == "LISTA", (b3, b4, b5)
        assert b6.estado == "SIN_CUPO", b6
        assert cupos_de(camp_a, "RESERVADO") == 2 and cupos_de(camp_b, "RESERVADO") == 3
        resultados.append(
            {"caso": "8: dos campañas, cada una cuenta los suyos", "A": "2/2", "B": "3/3", "bot": p3.texto}
        )

        # ---- Caso 7: una campaña sin cupos no cambia: sin fila de cupo y con la orden de 24 h.
        evento, campana, dia = escenarios["sin_cupos"]
        s1 = await Persona(cuenta, telefono()).inscribir(crm, evento, dia, "Sin Limite")
        assert s1.codigo
        assert escalar("SELECT count(*) FROM crm.cupo WHERE campana_id=%s", campana) == 0
        horas = escalar(
            "SELECT extract(epoch FROM (vence_en - creada_en))/3600 FROM crm.orden_pago WHERE codigo=%s",
            s1.codigo,
        )
        assert round(float(horas)) == 24, horas
        resultados.append({"caso": "7: campaña sin cupos, igual que antes", "vigencia_horas": float(horas)})

        # ---- Caso 2: una reserva vence sin pago: cupo suelto, orden VENCIDA y oferta al siguiente.
        evento, campana, dia = escenarios["vencimiento"]
        r1 = await Persona(cuenta, telefono()).inscribir(crm, evento, dia, "Rita Reserva")
        r2 = await Persona(cuenta, telefono()).inscribir(crm, evento, dia, "Rosa Reserva")
        r3 = await Persona(cuenta, telefono()).inscribir(crm, evento, dia, "Rocio Espera")
        assert r1.codigo and r2.codigo and r3.resultado.reason == "sin_aforo"
        assert esperar(
            lambda: estado_orden(r1.codigo) == "VENCIDA" and estado_orden(r2.codigo) == "VENCIDA", 30
        )
        aviso_r1 = esperar(lambda: mensajes_a(r1, "INTERACTIVO"), 30)
        assert aviso_r1, "falta el aviso de reserva vencida"
        oferta = esperar(lambda: mensajes_a(r3, "TEXTO"), 30)
        assert oferta, "la oferta a la lista de espera no salió"
        assert cupos_de(campana, "LIBERADO") >= 1
        resultados.append(
            {
                "caso": "2: reserva vencida, orden VENCIDA y oferta al siguiente",
                "oferta": "texto con la instrucción de pago al primero de la lista",
                "aviso": "botón Generar otro a quien se le venció",
            }
        )

        # ---- Casos 3 y 4 con una campaña de 1 cupo.
        evento, campana, dia = escenarios["ultimo_segundo"]
        q1 = await Persona(cuenta, telefono()).inscribir(crm, evento, dia, "Quela Tarde")
        assert q1.codigo
        assert esperar(lambda: estado_orden(q1.codigo) == "VENCIDA", 30)
        q2 = await Persona(cuenta, telefono()).inscribir(crm, evento, dia, "Quique Rapido")
        assert q2.codigo, q2.resultado  # tomó el cupo que soltó Quela
        # Caso 3: Quela paga después de vencer: la pasarela rechaza el link y no se acepta nada.
        tarde = pagar(base, q1.codigo)
        assert tarde.status_code == 409 and tarde.text == "RECHAZADO_VENCIDO", (tarde.status_code, tarde.text)
        assert estado_orden(q1.codigo) == "VENCIDA"
        assert escalar("SELECT count(*) FROM crm.ticket_checkin WHERE asistente_id=%s", q1.registro) == 0
        otra = await q1.cobro(crm)
        assert otra.estado == "SIN_CUPO" and otra.primera, otra
        texto = texto_sin_aforo_de(otra)
        assert texto.startswith("Lo sentimos mucho, Quela") and "primero en la lista de espera" in texto, (
            texto
        )
        resultados.append({"caso": "3: pago tarde rechazado y explicación de aforo", "bot": texto})
        # Caso 4: llega un PAGO CONFIRMADO sin cupo (reloj de la pasarela atrasado): se devuelve y se avisa.
        confirmado = pagar(base, q1.codigo, {"desfaseReloj": 3600})
        assert confirmado.text == "PROCESADO", confirmado.text
        assert estado_orden(q1.codigo) == "REEMBOLSADA"
        devolucion = consulta(
            "SELECT d.estado, d.avisada FROM crm.devolucion d JOIN crm.orden_pago o ON o.id=d.orden_id "
            "WHERE o.codigo=%s",
            q1.codigo,
        )
        assert devolucion == [("HECHA", True)], devolucion
        assert escalar("SELECT count(*) FROM crm.ticket_checkin WHERE asistente_id=%s", q1.registro) == 0
        prioridad = escalar(
            "SELECT prioridad FROM crm.lista_espera WHERE campana_id=%s AND asistente_id=%s",
            campana,
            q1.registro,
        )
        assert prioridad == 1, prioridad
        aviso = mensajes_a(q1, "TEXTO")
        assert aviso, "falta el mensaje de devolución"
        resultados.append(
            {
                "caso": "4: pago sin cupo devuelto, con aviso y primera en espera",
                "aviso": "mensaje de disculpas con la devolución",
            }
        )
    return resultados


DIAS_DIARIO = 7
AMBITO_DIARIO = "renaser-diario-ficticio"


def crear_evento_diario(con, evento, slug, nombre, pago=False, recordar=False, solo_un_dia=None):
    """Evento diario de 7 días (desde dentro de 3 días) y, si es de pago, su campaña que cobra el CRM."""
    con.execute(
        """INSERT INTO crm.evento (id, slug, nombre, sede, cierre_registro_min, tope_mensajes_dia,
                zona_horaria, creado_en, inscripcion_whatsapp, config_en_crm, recordar_sin_confirmar)
                VALUES (%s,%s,%s,'Local de ensayo',15,10,'America/Lima',now(),true,true,%s)""",
        (evento, slug, nombre, recordar),
    )
    hoy = fecha_en_lima(ahora())
    dias = [nuevo_id() for _ in range(DIAS_DIARIO)]
    for i, dia in enumerate(dias):
        con.execute(
            "INSERT INTO crm.dia_evento(id,evento_id,fecha,inicio,fin) VALUES(%s,%s,%s,'09:00','18:00')",
            (dia, evento, hoy + timedelta(days=3 + i)),
        )
    if pago:
        # Dos campañas que cobran lo mismo con el CRM (p. ej. la de Instagram y la de Facebook): sin enlace de
        # campaña da igual cuál, se cobra S/ 30.00 (spec 021).
        for nombre in ("Campaña diaria cobrada por el CRM", "Campaña diaria hermana"):
            campana = nuevo_id()
            con.execute(
                """INSERT INTO crm.campana (id, evento_id, dia_evento_id, nombre, codigo, estado,
                ruta_activa, creado_por, creado_en, actualizado_en, acceso, precio, moneda, modo_cobro)
                VALUES (%s,%s,%s,%s,%s,'ACTIVA',false,'ensayo',now(),now(),
                        'PAGO',30.00,'PEN','CRM')""",
                (
                    campana,
                    evento,
                    dias[0],
                    nombre,
                    "".join(secrets.choice("23456789abcdefghjkmnpqrstvwxyz") for _ in range(8)),
                ),
            )
            for dia in dias:
                con.execute(
                    "INSERT INTO crm.campana_dia (campana_id, dia_evento_id) VALUES (%s,%s)",
                    (campana, dia),
                )
    if solo_un_dia:
        campana, codigo, indice = solo_un_dia
        con.execute(
            """INSERT INTO crm.campana (id, evento_id, dia_evento_id, nombre, codigo, estado,
            ruta_activa, creado_por, creado_en, actualizado_en)
            VALUES (%s,%s,%s,'Campaña de un solo día',%s,'ACTIVA',false,'ensayo',now(),now())""",
            (campana, evento, dias[indice], codigo),
        )
        con.execute(
            "INSERT INTO crm.campana_dia (campana_id, dia_evento_id) VALUES (%s,%s)", (campana, dias[indice])
        )
    return dias


def publicar_diario(store, evento, slug, nombre, dias):
    """Catálogo aprobado como el que publica el CRM: días con fecha y hora de inicio, y el consentimiento."""
    hoy = fecha_en_lima(ahora())
    pub = nuevo_id()
    contenido = {
        "type": "EVENTO",
        "palabras": [slug],
        "respuesta": nombre,
        "facts": {
            "evento_id": str(evento),
            "slug": slug,
            "nombre": nombre,
            "inscripcion_whatsapp": True,
            "cierre_registro_min": 15,
            "consentimiento": {
                "texto": "Autorizo mi entrada y los recordatorios de mis días.",
                "version": "v1",
            },
            "dias": [
                {
                    "dia_id": str(dia),
                    "fecha": (hoy + timedelta(days=3 + i)).isoformat(),
                    "inicio_utc": datetime.combine(hoy + timedelta(days=3 + i), datetime.min.time(), UTC)
                    .replace(hour=14)
                    .isoformat(),
                }
                for i, dia in enumerate(dias)
            ],
        },
    }
    with store.conexion() as con:
        con.execute(
            """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,contenido,published_at,
            valid_until,approved_by) VALUES(%s,%s,'fixture',%s,1,%s,%s,%s,'ensayo')""",
            (pub, AMBITO_DIARIO, str(evento), Jsonb(contenido), ahora(), ahora() + timedelta(hours=2)),
        )
    return pub


async def probar_evento_diario(base, cuenta, libre, pago, solo_un_dia):
    """Spec 020, por HTTP real bot↔CRM: en un evento diario de 7 días cada sesión es una inscripción.

    `libre` y `pago` son (evento, slug, días); `solo_un_dia`, (campaña, código, índice del día) de `libre`.
    Quien nombra un día queda solo en ese día; sin día nombrado elige en una lista (un día o «Todos los
    días»); después puede sumar o cambiar de día; se paga una vez."""
    resultados = []
    settings = Settings(
        _env_file=None,
        environment="test",
        database_url=SecretStr(BOT_DB),
        database_schema="http_" + nuevo_id().hex,
        burst_seconds=0,
        crm_base_url=base,
        crm_token=SecretStr(TOKEN),
        crm_cuentas=frozenset({cuenta}),
        crm_permitir_http_local=True,
    )
    aplicar(settings)
    store = Almacen(settings)
    store.abrir()
    try:
        with store.conexion() as con:
            con.execute(
                "INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase) VALUES(%s,%s,'7712','NUEVO')",
                (cuenta, AMBITO_DIARIO),
            )
            # La prueba no es del horario de contacto: todo el día, para que corra a cualquier hora.
            con.execute(
                "INSERT INTO calendario_contacto(cuenta_id,hora_inicio,hora_fin) VALUES(%s,'00:00','23:59')",
                (cuenta,),
            )
        nombres = {libre[1]: "Encuentro diario gratuito", pago[1]: "Encuentro diario premium"}
        pubs = {
            slug: publicar_diario(store, evento, slug, nombres[slug], dias)
            for evento, slug, dias in (libre, pago)
        }
        # Lo que el CRM publica de cada oferta (acceso, precio): de ahí sale «¿cuánto cuesta?».
        for evento, slug, _ in (libre, pago):
            oferta = (
                {"acceso": "GRATIS"}
                if evento == libre[0]
                else {"acceso": "PAGO", "precio": "30.00", "moneda": "PEN", "cobra_el_crm": True}
            )
            with store.conexion() as con:
                con.execute(
                    """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,contenido,
                    published_at,valid_until,approved_by) VALUES(%s,%s,'fixture',%s,1,%s,%s,%s,'ensayo')""",
                    (
                        nuevo_id(),
                        AMBITO_DIARIO,
                        "oferta-" + slug,
                        Jsonb(
                            {
                                "type": "CAMPANA",
                                "respuesta": "Oferta",
                                "facts": {
                                    "campana_id": str(nuevo_id()),
                                    "evento_id": str(evento),
                                    "codigo": "oferta" + slug[-4:],
                                    "nombre": "Oferta " + nombres[slug],
                                }
                                | oferta,
                            }
                        ),
                        ahora(),
                        ahora() + timedelta(hours=2),
                    ),
                )
        campana_id, codigo_campana, dia_campana = solo_un_dia
        with store.conexion() as con:
            con.execute(
                """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,contenido,published_at,
                valid_until,approved_by) VALUES(%s,%s,'fixture',%s,1,%s,%s,%s,'ensayo')""",
                (
                    nuevo_id(),
                    AMBITO_DIARIO,
                    str(campana_id),
                    Jsonb(
                        {
                            "type": "CAMPANA",
                            "respuesta": "Campaña de un solo día",
                            "facts": {
                                "campana_id": str(campana_id),
                                "evento_id": str(libre[0]),
                                "codigo": codigo_campana,
                                "nombre": "Campaña de un solo día",
                                "acceso": "GRATIS",
                                "dias": [str(libre[2][dia_campana])],
                            },
                        }
                    ),
                    ahora(),
                    ahora() + timedelta(hours=2),
                ),
            )
        async with ClienteCRM.configurado(settings) as crm:
            herramientas = HerramientasNegocio(store, crm)
            turnos = Turnos(store, Coordinador(settings), herramientas)
            meta = MetaFake()
            envios = Despachador(store, meta)
            atribuciones = Atribuciones(store, crm)
            with TestClient(crear_app(settings, store)) as api:

                def enviar(telefono, mensaje):
                    mensaje |= {
                        "id": "wamid.diario-ficticio." + str(nuevo_id()),
                        "from": telefono,
                        "timestamp": str(int(ahora().timestamp())),
                    }
                    firmar_y_enviar(api, settings, "7712", mensaje)

                def decir(telefono, texto):
                    enviar(telefono, {"type": "text", "text": {"body": texto}})

                def pulsar(telefono, opcion, lista=False):
                    clase = "list_reply" if lista else "button_reply"
                    enviar(
                        telefono,
                        {
                            "type": "interactive",
                            "interactive": {"type": clase, clase: {"id": opcion, "title": "x"}},
                        },
                    )

                async def correr():
                    for _ in range(30):
                        ocupado = await turnos.una_vez()
                        ocupado = await atribuciones.una_vez() or ocupado
                        ocupado = await herramientas.una_vez() or ocupado
                        while envios.una_vez():
                            ocupado = True
                        ocupado = herramientas.notificar_una_vez() or ocupado
                        while envios.una_vez():
                            ocupado = True
                        if not ocupado:
                            break

                async def escribir(telefono, texto):
                    decir(telefono, texto)
                    await correr()

                def ultima_solicitud(telefono):
                    with store.conexion() as con:
                        f = con.execute(
                            """SELECT n.tipo, n.resultado->>'estado' e, n.resultado->>'reason' r
                            FROM solicitud_negocio n JOIN conversacion c ON c.id=n.conversacion_id
                            JOIN identidad_canal i ON i.id=c.identidad_id
                            WHERE i.interlocutor=%s ORDER BY n.created_at DESC LIMIT 1""",
                            (telefono,),
                        ).fetchone()
                    return f["tipo"], f["e"], f["r"]

                async def elegir(telefono, opcion, lista=False):
                    pulsar(telefono, opcion, lista)
                    await correr()
                    with store.conexion() as con:
                        estado = con.execute(
                            """SELECT n.resultado->>'estado' e FROM solicitud_negocio n
                            JOIN conversacion c ON c.id=n.conversacion_id
                            JOIN identidad_canal i ON i.id=c.identidad_id
                            WHERE i.interlocutor=%s ORDER BY n.created_at DESC LIMIT 1""",
                            (telefono,),
                        ).fetchone()["e"]
                    assert estado == "APLICADA", (
                        opcion,
                        estado,
                        ultima_solicitud(telefono),
                        ultimo(telefono),
                    )

                def ultimo(telefono):
                    with store.conexion() as con:
                        return con.execute(
                            """SELECT m.contenido FROM mensaje m JOIN conversacion c ON c.id=m.conversacion_id
                            JOIN identidad_canal i ON i.id=c.identidad_id
                            WHERE i.interlocutor=%s AND m.direccion='SALIENTE'
                            ORDER BY m.secuencia DESC LIMIT 1""",
                            (telefono,),
                        ).fetchone()["contenido"]

                def todas_las_opciones(contenido):
                    assert contenido["type"] == "interactive", contenido
                    return [o["id"] for o in (contenido.get("buttons") or contenido.get("rows"))]

                def opciones(contenido):
                    """Las opciones de aceptar; «Sin recibir mensajes» se mira aparte (spec 021)."""
                    return [o for o in todas_las_opciones(contenido) if not o.startswith("inscribir-sin:")]

                def consulta(sentencia, *args):
                    with psycopg.connect(DB) as con:
                        return con.execute(sentencia, args).fetchall()

                def registro_de(telefono, evento):
                    return consulta(
                        "SELECT id FROM crm.asistente WHERE telefono_normalizado LIKE %s AND evento_id=%s",
                        "%" + telefono[-9:],
                        evento,
                    )[0][0]

                def dias_de(tabla, registro):
                    extra = " AND invalidado_en IS NULL" if tabla == "ticket_checkin" else ""
                    return {
                        str(f[0])
                        for f in consulta(
                            f"SELECT dia_evento_id FROM crm.{tabla} WHERE asistente_id=%s{extra}", registro
                        )
                    }

                def recordados(registro):
                    return {
                        str(f[0])
                        for f in consulta(
                            """SELECT dia_evento_id FROM crm.envio_programado WHERE asistente_id=%s
                            AND plantilla='recordatorio_evento' AND estado<>'CANCELADO'""",
                            registro,
                        )
                    }

                def nombre_del_dia(dias, i):
                    return SEMANA[(fecha_en_lima(ahora()) + timedelta(days=3 + i)).weekday()]

                async def quiere(telefono, slug, texto_dia=""):
                    await escribir(telefono, "Me llamo Ana Prueba")
                    await escribir(telefono, f"Quiero inscribirme en {slug} {texto_dia}".strip())

                ev_l, slug_l, dias_l = libre
                ev_p, slug_p, dias_p = pago
                dl = [str(d) for d in dias_l]
                dp = [str(d) for d in dias_p]
                pub_l, pub_p = pubs[slug_l], pubs[slug_p]

                # Gratuito, día nombrado: «Acepto: <día>» + «Otro día»; queda solo en ese día.
                t1 = "51999999201"
                await quiere(t1, slug_l, f"el {nombre_del_dia(dl, 2)}")
                assert opciones(ultimo(t1)) == [f"inscribir:{pub_l}:{dl[2]}", f"evento:{pub_l}:lista"]
                await elegir(t1, f"inscribir:{pub_l}:{dl[2]}")
                reg1 = registro_de(t1, ev_l)
                assert dias_de("inscripcion_dia", reg1) == {dl[2]}
                assert dias_de("ticket_checkin", reg1) == {dl[2]} and recordados(reg1) == {dl[2]}
                resultados.append({"caso": "diario gratuito: «el <día>» inscribe solo ese día", "dia": dl[2]})

                # Sumar otro día sin perder el primero; recordatorios y entrada de los dos, no de los demás.
                await escribir(t1, f"también el {nombre_del_dia(dl, 3)}")
                assert opciones(ultimo(t1)) == [f"sumar:{reg1}:{dl[3]}"]
                await elegir(t1, f"sumar:{reg1}:{dl[3]}")
                assert dias_de("inscripcion_dia", reg1) == {dl[2], dl[3]}
                assert dias_de("ticket_checkin", reg1) == {dl[2], dl[3]}
                assert recordados(reg1) == {dl[2], dl[3]}, recordados(reg1)
                resultados.append({"caso": "diario gratuito: sumar un día conserva el anterior", "dias": 2})

                # Sin día nombrado: lista de 7 días + «Todos los días»; una fila inscribe solo ese día.
                t2 = "51999999202"
                await quiere(t2, slug_l)
                assert opciones(ultimo(t2)) == [*(f"inscribir:{pub_l}:{d}" for d in dl), f"inscribir:{pub_l}"]
                await elegir(t2, f"inscribir:{pub_l}:{dl[5]}", lista=True)
                reg2 = registro_de(t2, ev_l)
                assert dias_de("inscripcion_dia", reg2) == {dl[5]} and dias_de("ticket_checkin", reg2) == {
                    dl[5]
                }
                resultados.append({"caso": "diario gratuito: lista, elegir un día", "dia": dl[5]})

                # «Todos los días» es una opción explícita.
                t3 = "51999999203"
                await quiere(t3, slug_l)
                await elegir(t3, f"inscribir:{pub_l}", lista=True)
                assert dias_de("inscripcion_dia", registro_de(t3, ev_l)) == set(dl)
                resultados.append({"caso": "diario gratuito: «Todos los días» inscribe los 7", "dias": 7})

                # «Otro día» muestra la lista aunque se haya nombrado uno.
                t4 = "51999999204"
                await quiere(t4, slug_l, f"el {nombre_del_dia(dl, 1)}")
                pulsar(t4, f"evento:{pub_l}:lista")
                await correr()
                assert len(opciones(ultimo(t4))) == DIAS_DIARIO + 1
                resultados.append(
                    {"caso": "diario gratuito: «Otro día» muestra la lista", "filas": DIAS_DIARIO + 1}
                )

                # Cambiar de día: «solo el <día>» deja únicamente ese, sin QR ni recordatorios de los demás.
                await escribir(t1, f"mejor solo el {nombre_del_dia(dl, 3)}")
                assert opciones(ultimo(t1)) == [f"cambiar:{reg1}:{dl[3]}"]
                await elegir(t1, f"cambiar:{reg1}:{dl[3]}")
                assert dias_de("inscripcion_dia", reg1) == {dl[3]}
                assert dias_de("ticket_checkin", reg1) == {dl[3]} and recordados(reg1) == {dl[3]}
                resultados.append(
                    {"caso": "diario gratuito: cambiar de día deja solo el nuevo", "dia": dl[3]}
                )

                # Enlace (c:código) de una campaña limitada a un día: se inscribe solo en ese día.
                t7 = "51999999207"
                await escribir(t7, f"Hola (c:{codigo_campana})")
                await quiere(t7, slug_l)
                assert opciones(ultimo(t7)) == [f"inscribir:{pub_l}"]
                await elegir(t7, f"inscribir:{pub_l}")
                reg7 = registro_de(t7, ev_l)
                assert dias_de("inscripcion_dia", reg7) == {dl[dia_campana]}
                assert dias_de("ticket_checkin", reg7) == {dl[dia_campana]}
                resultados.append(
                    {"caso": "diario gratuito: campaña de un día, solo ese día", "dia": dl[dia_campana]}
                )

                # El día se dice primero y el nombre después: la oferta propone ese día.
                t8 = "51999999208"
                await escribir(t8, f"Quiero inscribirme en {slug_l}, voy el {nombre_del_dia(dl, 5)}")
                assert ultimo(t8)["body"] == PEDIR_NOMBRE, ultimo(t8)
                await escribir(t8, "Me llamo Ana Torres")
                assert opciones(ultimo(t8)) == [f"inscribir:{pub_l}:{dl[5]}", f"evento:{pub_l}:lista"], (
                    ultimo(t8)
                )
                await elegir(t8, f"inscribir:{pub_l}:{dl[5]}")
                assert dias_de("inscripcion_dia", registro_de(t8, ev_l)) == {dl[5]}
                resultados.append({"caso": "diario gratuito: el día dicho antes del nombre", "dia": dl[5]})

                # De pago: un día, se paga una vez; sumar después de pagar no cobra otra vez.
                t5 = "51999999205"
                await quiere(t5, slug_p, f"el {nombre_del_dia(dp, 2)}")
                await elegir(t5, f"inscribir:{pub_p}:{dp[2]}")
                reg5 = registro_de(t5, ev_p)
                assert dias_de("inscripcion_dia", reg5) == {dp[2]} and not dias_de("ticket_checkin", reg5)
                ordenes = consulta("SELECT codigo, estado FROM crm.orden_pago WHERE asistente_id=%s", reg5)
                assert len(ordenes) == 1 and ordenes[0][1] == "PENDIENTE", ordenes
                pago_ok = httpx.post(base + f"/api/admin/simulador-pagos/{ordenes[0][0]}/pagar")
                assert pago_ok.text == "PROCESADO", pago_ok.text
                assert dias_de("ticket_checkin", reg5) == {dp[2]} and recordados(reg5) == {dp[2]}
                await escribir(t5, f"también el {nombre_del_dia(dp, 3)}")
                await elegir(t5, f"sumar:{reg5}:{dp[3]}")
                assert dias_de("inscripcion_dia", reg5) == {dp[2], dp[3]}
                assert dias_de("ticket_checkin", reg5) == {dp[2], dp[3]}
                assert recordados(reg5) == {dp[2], dp[3]}, recordados(reg5)
                ordenes = consulta("SELECT estado FROM crm.orden_pago WHERE asistente_id=%s", reg5)
                assert ordenes == [("PAGADA",)], ordenes
                resultados.append(
                    {"caso": "diario de pago: pagar y sumar un día, un solo cobro", "ordenes": 1}
                )

                # De pago: el día dicho antes del nombre también se respeta.
                t9 = "51999999209"
                await escribir(t9, f"Quiero inscribirme en {slug_p}, voy el {nombre_del_dia(dp, 6)}")
                assert ultimo(t9)["body"] == PEDIR_NOMBRE, ultimo(t9)
                await escribir(t9, "Me llamo Ana Torres")
                assert opciones(ultimo(t9)) == [f"inscribir:{pub_p}:{dp[6]}", f"evento:{pub_p}:lista"]
                await elegir(t9, f"inscribir:{pub_p}:{dp[6]}")
                assert dias_de("inscripcion_dia", registro_de(t9, ev_p)) == {dp[6]}
                resultados.append({"caso": "diario de pago: el día dicho antes del nombre", "dia": dp[6]})

                # De pago: sumar antes de pagar; al pagar quedan las entradas de los dos días.
                t6 = "51999999206"
                await quiere(t6, slug_p, f"el {nombre_del_dia(dp, 1)}")
                await elegir(t6, f"inscribir:{pub_p}:{dp[1]}")
                reg6 = registro_de(t6, ev_p)
                await escribir(t6, f"además el {nombre_del_dia(dp, 4)}")
                await elegir(t6, f"sumar:{reg6}:{dp[4]}")
                ordenes = consulta("SELECT codigo, estado FROM crm.orden_pago WHERE asistente_id=%s", reg6)
                assert len(ordenes) == 1 and ordenes[0][1] == "PENDIENTE", ordenes
                assert not dias_de("ticket_checkin", reg6)
                assert (
                    httpx.post(base + f"/api/admin/simulador-pagos/{ordenes[0][0]}/pagar").text == "PROCESADO"
                )
                assert dias_de("ticket_checkin", reg6) == {dp[1], dp[4]}
                assert recordados(reg6) == {dp[1], dp[4]}, recordados(reg6)
                resultados.append(
                    {"caso": "diario de pago: sumar antes de pagar, un solo cobro", "ordenes": 1}
                )

                # ---------------------------------------------------------------- Spec 021
                def plantilla(telefono, payload, titulo):
                    """Lo que llega al tocar un botón de la entrada de un día: una respuesta a plantilla."""
                    enviar(telefono, {"type": "button", "button": {"payload": payload, "text": titulo}})

                async def responder(telefono, payload, titulo):
                    plantilla(telefono, payload, titulo)
                    await correr()
                    return ultima_solicitud(telefono)

                def atencion(telefono):
                    with store.conexion() as con:
                        return con.execute(
                            """SELECT c.atencion FROM conversacion c
                            JOIN identidad_canal i ON i.id=c.identidad_id WHERE i.interlocutor=%s""",
                            (telefono,),
                        ).fetchone()["atencion"]

                def confirmados(registro):
                    return {
                        str(f[0])
                        for f in consulta(
                            "SELECT dia_evento_id FROM crm.inscripcion_dia WHERE asistente_id=%s"
                            " AND confirmado_en IS NOT NULL",
                            registro,
                        )
                    }

                def pendientes_de_dia(registro, dia):
                    return consulta(
                        "SELECT count(*) FROM crm.envio_programado WHERE asistente_id=%s AND dia_evento_id=%s"
                        " AND estado IN ('PENDIENTE','DIFERIDO')",
                        registro,
                        dia,
                    )[0][0]

                def entradas_programadas(registro):
                    return {
                        str(f[0])
                        for f in consulta(
                            "SELECT dia_evento_id FROM crm.envio_programado WHERE asistente_id=%s"
                            " AND plantilla='entrada_evento' AND estado='PENDIENTE'",
                            registro,
                        )
                    }

                def pagar(registro):
                    codigo = consulta("SELECT codigo FROM crm.orden_pago WHERE asistente_id=%s", registro)[0][
                        0
                    ]
                    assert httpx.post(base + f"/api/admin/simulador-pagos/{codigo}/pagar").text == "PROCESADO"

                # AC-01 y AC-04, gratuito: la entrada de cada día tiene su propia víspera; se puede pedir
                # cualquiera con una lista y escribiéndolo, sin pasar al equipo.
                t10 = "51999999210"
                await quiere(t10, slug_l)
                await elegir(t10, f"inscribir:{pub_l}", lista=True)
                reg10 = registro_de(t10, ev_l)
                assert dias_de("inscripcion_dia", reg10) == set(dl)
                visperas = consulta(
                    "SELECT dia_evento_id, send_at FROM crm.envio_programado WHERE asistente_id=%s"
                    " AND plantilla='entrada_evento' AND estado='PENDIENTE'",
                    reg10,
                )
                assert {str(f[0]) for f in visperas} == set(dl) and len(
                    {f[1] for f in visperas}
                ) == DIAS_DIARIO
                acuse = ultimo(t10)
                assert "la víspera" in acuse["body"] and "equipo" not in acuse["body"], acuse
                assert [o["id"] for o in acuse["rows"]] == [f"qr:{reg10}:{d}" for d in dl], acuse
                await escribir(t10, f"quiero mi entrada del {nombre_del_dia(dl, 5)}")
                assert opciones(ultimo(t10)) == [f"qr:{reg10}:{dl[5]}"], ultimo(t10)
                imagenes = len(meta.imagenes)
                await elegir(t10, f"qr:{reg10}:{dl[5]}")
                assert len(meta.imagenes) == imagenes + 1 and atencion(t10) == "AUTOMATICA"
                resultados.append(
                    {"caso": "diario gratuito: 7 entradas, cada una su víspera; pedir una sin el equipo"}
                )

                # AC-02 y AC-03, gratuito: «Confirmo» marca solo ese día; «No podré» lo suelta.
                estado10 = consulta("SELECT estado FROM crm.asistente WHERE id=%s", reg10)
                assert await responder(t10, f"CONFIRMO_DIA:{dl[2]}", "Confirmo") == (
                    "CONFIRMAR_DIA",
                    "APLICADA",
                    None,
                )
                assert confirmados(reg10) == {dl[2]}
                assert consulta("SELECT estado FROM crm.asistente WHERE id=%s", reg10) == estado10
                assert await responder(t10, f"NO_PODRE_DIA:{dl[3]}", "No podré") == (
                    "ELEGIR_DIAS",
                    "APLICADA",
                    None,
                )
                assert dias_de("inscripcion_dia", reg10) == set(dl) - {dl[3]}
                assert dl[3] not in dias_de("ticket_checkin", reg10) and pendientes_de_dia(reg10, dl[3]) == 0
                assert pendientes_de_dia(reg10, dl[2]) > 0 and pendientes_de_dia(reg10, dl[4]) > 0
                assert atencion(t10) == "AUTOMATICA"
                resultados.append(
                    {"caso": "diario gratuito: «Confirmo» y «No podré» por día", "libera": dl[3]}
                )

                # AC-02 y AC-03, de pago: antes de pagar «Confirmo» se rechaza con su razón; pagado, confirma;
                # «No podré» deja el otro día con su entrada.
                t17 = "51999999217"
                await quiere(t17, slug_p, f"el {nombre_del_dia(dp, 2)}")
                await elegir(t17, f"inscribir:{pub_p}:{dp[2]}")
                reg17 = registro_de(t17, ev_p)
                assert await responder(t17, f"CONFIRMO_DIA:{dp[2]}", "Confirmo") == (
                    "CONFIRMAR_DIA",
                    "RECHAZADA",
                    "pago_pendiente",
                )
                assert confirmados(reg17) == set()
                t16 = "51999999216"
                await quiere(t16, slug_p, f"el {nombre_del_dia(dp, 1)}")
                await elegir(t16, f"inscribir:{pub_p}:{dp[1]}")
                reg16 = registro_de(t16, ev_p)
                pagar(reg16)
                await escribir(t16, f"además el {nombre_del_dia(dp, 3)}")
                await elegir(t16, f"sumar:{reg16}:{dp[3]}")
                assert await responder(t16, f"CONFIRMO_DIA:{dp[3]}", "Confirmo") == (
                    "CONFIRMAR_DIA",
                    "APLICADA",
                    None,
                )
                assert confirmados(reg16) == {dp[3]}
                assert await responder(t16, f"NO_PODRE_DIA:{dp[1]}", "No podré") == (
                    "ELEGIR_DIAS",
                    "APLICADA",
                    None,
                )
                assert dias_de("inscripcion_dia", reg16) == {dp[3]} and dias_de("ticket_checkin", reg16) == {
                    dp[3]
                }
                assert pendientes_de_dia(reg16, dp[1]) == 0 and pendientes_de_dia(reg16, dp[3]) > 0
                resultados.append({"caso": "diario de pago: «Confirmo» y «No podré» por día, tras pagar"})

                # AC-05, gratuito: sin mensajes se inscribe, recibe sus 7 entradas al instante, no se le
                # programa nada y ACEPTO programa lo pendiente.
                t11 = "51999999211"
                await quiere(t11, slug_l)
                assert f"inscribir-sin:{pub_l}" in todas_las_opciones(ultimo(t11))
                imagenes = len(meta.imagenes)
                await elegir(t11, f"inscribir-sin:{pub_l}", lista=True)
                reg11 = registro_de(t11, ev_l)
                assert dias_de("inscripcion_dia", reg11) == set(dl)
                assert consulta("SELECT aceptado FROM crm.consentimiento WHERE asistente_id=%s", reg11) == [
                    (False,)
                ]
                assert (
                    consulta("SELECT count(*) FROM crm.envio_programado WHERE asistente_id=%s", reg11)[0][0]
                    == 0
                )
                assert len(meta.imagenes) == imagenes + DIAS_DIARIO
                with store.conexion() as con:
                    avisos = [
                        m["texto"]
                        for m in con.execute(
                            """SELECT m.texto FROM mensaje m JOIN conversacion c ON c.id=m.conversacion_id
                            JOIN identidad_canal i ON i.id=c.identidad_id
                            WHERE i.interlocutor=%s AND m.direccion='SALIENTE'""",
                            (t11,),
                        )
                    ]
                assert any("No te enviaremos recordatorios" in (a or "") and "ACEPTO" in a for a in avisos), (
                    avisos
                )
                await escribir(t11, "ACEPTO")
                assert ultima_solicitud(t11)[:2] == ("ACEPTAR_MENSAJES", "APLICADA")
                assert consulta(
                    "SELECT aceptado FROM crm.consentimiento WHERE asistente_id=%s ORDER BY otorgado_en",
                    reg11,
                ) == [(False,), (True,)]
                assert entradas_programadas(reg11) == set(dl)
                resultados.append(
                    {"caso": "diario gratuito: sin mensajes, 7 entradas al instante y ACEPTO", "dias": 7}
                )

                # AC-05 y AC-08, de pago: el CRM resuelve la oferta (dos campañas, mismo precio); sin mensajes
                # entradas hasta pagar y, pagado, tampoco programación hasta ACEPTO.
                t12 = "51999999212"
                await quiere(t12, slug_p)
                imagenes = len(meta.imagenes)
                await elegir(t12, f"inscribir-sin:{pub_p}", lista=True)
                reg12 = registro_de(t12, ev_p)
                assert not dias_de("ticket_checkin", reg12) and len(meta.imagenes) == imagenes
                assert len(consulta("SELECT codigo FROM crm.orden_pago WHERE asistente_id=%s", reg12)) == 1
                assert "S/ 30.00" in ultimo(t12)["body"], ultimo(t12)
                # Spec 021, D4: la entrada llega al confirmarse el pago, sin tener que escribir.
                assert "Apenas se confirme tu pago te llega tu entrada" in ultimo(t12)["body"], ultimo(t12)
                assert "escríbenos" not in ultimo(t12)["body"], ultimo(t12)
                pagar(reg12)
                assert dias_de("ticket_checkin", reg12) == set(dp)
                # Pagó «sin mensajes»: se le programa solo la entrada de cada día (origen ENTREGA_PAGADA),
                # ni recordatorios, ni ubicación, ni encuesta, ni bienvenida.
                assert consulta(
                    "SELECT plantilla, count(*) FROM crm.envio_programado WHERE asistente_id=%s GROUP BY 1",
                    reg12,
                ) == [("entrada_evento", len(dp))]
                assert entradas_programadas(reg12) == set(dp)
                # El pago repetido no duplica la entrada.
                codigo12 = consulta("SELECT codigo FROM crm.orden_pago WHERE asistente_id=%s", reg12)[0][0]
                httpx.post(base + f"/api/admin/simulador-pagos/{codigo12}/pagar")
                assert consulta("SELECT count(*) FROM crm.envio_programado WHERE asistente_id=%s", reg12)[0][
                    0
                ] == len(dp)
                await escribir(t12, "ACEPTO")
                assert ultima_solicitud(t12)[:2] == ("ACEPTAR_MENSAJES", "APLICADA")
                assert entradas_programadas(reg12) == set(dp)
                resultados.append(
                    {
                        "caso": "diario de pago: sin mensajes, pago programa solo la entrada y ACEPTO",
                        "ordenes": 1,
                    }
                )

                # AC-06: «¿cuánto cuesta?» responde el dato publicado, de pago o gratuito.
                t13 = "51999999213"
                await escribir(t13, "¿Cuánto cuesta el evento gratuito?")
                assert "es gratis" in ultimo(t13)["body"], ultimo(t13)
                await escribir(t13, "¿Cuánto cuesta el evento premium?")
                assert "S/ 30.00" in ultimo(t13)["body"], ultimo(t13)
                resultados.append({"caso": "precio: gratuito dice «es gratis» y de pago dice S/ 30.00"})

                # AC-07: con varios eventos, «al evento premium» va directo a ese evento.
                t14 = "51999999214"
                await escribir(t14, "Me llamo Ana Prueba")
                await escribir(t14, "Quiero inscribirme al evento premium")
                pulsar(t14, "menu:inscribir")
                await correr()
                assert all(str(pub_p) in i for i in todas_las_opciones(ultimo(t14))), ultimo(t14)
                assert "premium" in ultimo(t14)["body"]
                resultados.append({"caso": "varios eventos: «al evento premium» va a ese evento"})

                # D5: inscrita por la campaña de un día, pide el sábado: «Cambiar a…», sin derivar.
                await escribir(t7, f"mejor solo el {nombre_del_dia(dl, 5)}")
                assert opciones(ultimo(t7)) == [f"cambiar:{reg7}:{dl[5]}"], ultimo(t7)
                await elegir(t7, f"cambiar:{reg7}:{dl[5]}")
                assert dias_de("inscripcion_dia", reg7) == {dl[5]} and atencion(t7) == "AUTOMATICA"
                # D2: enlace de la campaña del día 5 y pide otro día: gana la persona; sigue atribuida.
                t15 = "51999999215"
                await escribir(t15, f"Hola (c:{codigo_campana})")
                await quiere(t15, slug_l, f"el {nombre_del_dia(dl, 6)}")
                assert opciones(ultimo(t15)) == [f"inscribir:{pub_l}:{dl[6]}", f"evento:{pub_l}:lista"], (
                    ultimo(t15)
                )
                await elegir(t15, f"inscribir:{pub_l}:{dl[6]}")
                reg15 = registro_de(t15, ev_l)
                assert dias_de("inscripcion_dia", reg15) == {dl[6]}
                # La atribución no depende del día: es la de quien se inscribió en el día de la campaña.
                atribucion = (
                    "SELECT count(*) FROM crm.campana_atribucion WHERE asistente_id=%s AND campana_id=%s"
                )
                assert consulta(atribucion, reg15, campana_id) == consulta(atribucion, reg7, campana_id)
                resultados.append(
                    {"caso": "campaña de un día: gana la persona al nombrar otro día", "dia": dl[6]}
                )
        return resultados
    finally:
        store.cerrar()
        with psycopg.connect(BOT_DB) as con:
            con.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(settings.database_schema)))


PNID_BIENVENIDA = "7719" + str(int(time.time()))[-6:]
AMBITO_BIENVENIDA = "renaser-bienvenida-ficticio"
TOKEN_BIENVENIDA = "credencial-ficticia-bienvenida-http"
VIDEO = bytes([0, 0, 0, 24]) + b"ftypmp42" + bytes(range(64))
PNG = b"\x89PNG\r\n\x1a\n" + bytes(range(64))


def esperar(condicion, limite=40, paso=0.4):
    fin = time.monotonic() + limite
    while time.monotonic() < fin:
        valor = condicion()
        if valor:
            return valor
        time.sleep(paso)
    return condicion()


def responde(url):
    try:
        return httpx.get(url, timeout=1).status_code == 200
    except httpx.TransportError:
        return False


def puerto_libre(variable=None):
    """Un puerto libre; con `variable` (p. ej. E2E_PUERTO_CRM) definida, ese puerto."""
    if variable and os.environ.get(variable):
        return int(os.environ[variable])
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        return sock.getsockname()[1]


def bienvenida_agenda(registro):
    """«plantilla=estado» de los pasos de la bienvenida de esa persona, en orden."""
    with psycopg.connect(DB) as con:
        filas = con.execute(
            """SELECT plantilla || '=' || estado FROM crm.envio_programado
               WHERE asistente_id=%s AND plantilla LIKE 'bienvenida:%%' ORDER BY plantilla""",
            (registro,),
        ).fetchall()
    return [f[0] for f in filas]


def drenar(store, canal, registro, esperados):
    """Hace de worker del bot y de reloj de la agenda hasta que los pasos esperados salen.

    El CRM entrega al bot por HTTP (`POST /v1/envios`); el bot lo acepta y MetaFake lo «envía» cuando corre el
    despachador. Un paso que el CRM dejó diferido como `delegado_*` se adelanta para que reintente ya.
    """

    def listo():
        while Despachador(store, canal).una_vez():
            pass
        with psycopg.connect(DB) as con:
            con.execute(
                """UPDATE crm.envio_programado SET send_at=now() WHERE asistente_id=%s
                   AND estado='PENDIENTE' AND motivo LIKE 'delegado_%%'""",
                (registro,),
            )
        return bienvenida_agenda(registro) == esperados

    ok = esperar(listo, 60)
    # Un margen para que cualquier repetición indebida alcance a salir antes de contar.
    time.sleep(2)
    listo()
    return ok


def abrir_ventana(api, settings, telefono):
    """La persona escribe: abre la ventana de 24 h del bot, la única que deja mandar archivos libres."""
    firmar_y_enviar(
        api,
        settings,
        PNID_BIENVENIDA,
        {
            "id": "wamid.bienvenida-ficticia." + str(nuevo_id()),
            "from": telefono,
            "timestamp": str(int(ahora().timestamp())),
            "type": "text",
            "text": {"body": "Hola, quiero mi lugar"},
        },
    )


def entrega_por_enlace(link, bytes_esperados, mime):
    """El enlace firmado que recibió el canal descarga el archivo; alterado, el CRM responde 404.

    El enlace sale con https (el contrato lo exige) pero el CRM de ensayo solo habla http en loopback: se pide
    el mismo camino y consulta por http. Es lo único que se cambia.
    """
    local = link.replace("https://", "http://", 1)
    bueno = httpx.get(local)
    assert bueno.status_code == 200 and bueno.content == bytes_esperados, bueno.status_code
    assert bueno.headers["content-type"].startswith(mime), bueno.headers["content-type"]
    cambiada = local[:-1] + ("0" if local[-1] != "0" else "1")
    assert httpx.get(cambiada).status_code == 404
    assert httpx.get(local.replace("&exp=", "&exp=9")).status_code == 404
    assert httpx.get(local.replace("mime=" + mime.replace("/", "%2F"), "mime=text%2Fhtml")).status_code == 404


def guardar_bienvenida(base, dueno, dueno_id, pasos):
    cuerpo = {"orden": "ANTES_DE_LA_ENTRADA", "pasos": pasos}
    r = httpx.put(base + f"/api/admin/bienvenidas/{dueno}/{dueno_id}", json=cuerpo)
    assert r.status_code == 200, r.text
    return r.json()


def subir_archivo(base, tipo, nombre, mime, contenido):
    r = httpx.post(
        base + "/api/admin/bienvenidas/archivos",
        data={"tipo": tipo},
        files={"archivo": (nombre, contenido, mime)},
    )
    assert r.status_code == 201, r.text
    return r.json()


def paso_bienvenida(posicion, tipo, texto, archivo=None):
    return {"posicion": posicion, "tipo": tipo, "texto": texto, "archivo": archivo, "plantillaRespaldo": None}


def crear_evento(con, evento, dia, nombre, campana=None):
    """Evento con un día en tres días; con `campana` (id, codigo) agrega su campaña de pago por el CRM."""
    con.execute(
        """INSERT INTO crm.evento (id, slug, nombre, sede, cierre_registro_min, tope_mensajes_dia,
                zona_horaria, creado_en, inscripcion_whatsapp, config_en_crm)
                VALUES (%s,%s,%s,'Local de ensayo',15,10,'America/Lima',now(),true,true)""",
        (evento, "bienvenida-" + str(evento), nombre),
    )
    con.execute(
        "INSERT INTO crm.dia_evento(id,evento_id,fecha,inicio,fin) VALUES(%s,%s,%s,'09:00','18:00')",
        (dia, evento, (datetime.now() + timedelta(days=3)).date()),
    )
    if campana:
        con.execute(
            """INSERT INTO crm.campana (id, evento_id, dia_evento_id, nombre, codigo, estado,
            ruta_activa, creado_por, creado_en, actualizado_en, acceso, precio, moneda, modo_cobro)
            VALUES (%s,%s,%s,'Campaña con bienvenida',%s,'ACTIVA',false,'ensayo',now(),now(),
                    'PAGO',30.00,'PEN','CRM')""",
            (campana[0], evento, dia, campana[1]),
        )
        con.execute(
            "INSERT INTO crm.campana_dia (campana_id, dia_evento_id) VALUES (%s,%s)", (campana[0], dia)
        )


async def inscribir_y_confirmar(crm, cuenta, evento, dia, telefono, nombre, confirmar):
    """Inscribe por la API de operaciones y, si se pide, confirma (gratuito). Devuelve el registro."""
    sujeto = SujetoCanal(
        account_id=cuenta,
        conversation_id=nuevo_id(),
        message_id=nuevo_id(),
        provider_message_id="wamid.ficticio." + str(nuevo_id()),
        interlocutor=telefono,
        occurred_at=ahora(),
        evidence_hash=digest("Sí, acepto inscribirme"),
    )
    inscripcion = await crm.aplicar(
        SolicitudOperacion.model_validate(
            {
                "operation_id": nuevo_id(),
                "subject_ref": sujeto,
                "request_evidence": "Sí, acepto inscribirme",
                "expires_at": ahora() + timedelta(minutes=5),
                "correlation_id": nuevo_id(),
                "operation": {
                    "type": "INSCRIBIR",
                    "nombre": nombre,
                    "evento_id": evento,
                    "dias": [dia],
                    "consentimiento": {
                        "texto": "Autorizo mi entrada y los recordatorios de esta sesión.",
                        "version": "ensayo-http-v1",
                        "occurred_at": sujeto.occurred_at,
                        "origen": "WHATSAPP",
                        "message_id": sujeto.message_id,
                    },
                },
            }
        )
    )
    assert inscripcion.estado == "APLICADA", inscripcion
    registro = inscripcion.crm_ids["registro_id"]
    if confirmar:
        identidad = await crm.resolver_identidad(ResolverIdentidad(subject_ref=sujeto, proposito="OPERACION"))
        confirmada = await crm.aplicar(
            SolicitudOperacion.model_validate(
                {
                    "operation_id": nuevo_id(),
                    "subject_ref": sujeto,
                    "vinculo_id": identidad.vinculo_id,
                    "expected_version": inscripcion.business_version,
                    "request_evidence": "Confirmo",
                    "expires_at": ahora() + timedelta(minutes=5),
                    "correlation_id": nuevo_id(),
                    "operation": {"type": "CONFIRMAR_PARTICIPACION", "registro_id": registro},
                }
            )
        )
        assert confirmada.estado == "APLICADA", confirmada
    return registro


def argumentos_crm(puerto, salida, permisos, envio_ms=3600000, inbox_ms=3600000, extra=()):
    """Línea de comando del JAR local sobre el PostgreSQL de ensayo; `extra` agrega propiedades nuevas."""
    return [
        "java",
        "-jar",
        str(JAR),
        "--spring.profiles.active=dev",
        "--server.address=127.0.0.1",
        f"--server.port={puerto}",
        f"--spring.datasource.url=jdbc:postgresql://127.0.0.1:{PG_CRM}/{NOMBRE_CRM_DB}?currentSchema=crm",
        "--spring.datasource.username=conversation_crm",
        "--spring.datasource.password=solo-desarrollo",
        "--renaser.seed.enabled=false",
        "--renaser.canal.proveedor=fake",
        "--renaser.agente.modo=fake",
        "--renaser.correo.habilitado=false",
        "--spring.mail.host=127.0.0.1",
        "--management.health.mail.enabled=false",
        "--renaser.campanas.almacen=disco",
        f"--renaser.campanas.disco-dir={salida / 'campanas'}",
        "--renaser.ticket.dev-key-file=target/test-keys/ed25519.json",
        "--renaser.noshow.cron=-",
        "--renaser.plantillas.seguimiento-cron=-",
        "--renaser.inscripcion-chat.recordatorio-cron=-",
        f"--renaser.agenda.envio-intervalo-ms={envio_ms}",
        f"--renaser.agenda.inbox-intervalo-ms={inbox_ms}",
        "--renaser.agenda.reaper-intervalo-ms=3600000",
        "--renaser.conversacion.integracion.habilitada=true",
        # PAR-06: el enlace (c:…) se resuelve con OrigenDelContacto, que respeta este interruptor.
        "--renaser.campanas.bot=true",
        "--renaser.conversacion.integracion.credenciales=" + json.dumps(permisos),
        "--logging.level.com.renaser.crm=INFO",
        "--renaser.hotmart.hottok=" + HOTTOK,
        # La agenda lee a la persona del dominio, como en producción: el registro en memoria de devsupport no
        # conoce a quien entra por el bot y no programaría ningún recordatorio.
        "--renaser.devsupport.contexto-del-dominio=true",
        # Núcleo de pagos (spec 018) con el simulador y su secreto de ensayo.
        "--renaser.pagos.simulador.habilitado=true",
        f"--{SECRETO_SIMULADOR}=secreto-de-ensayo-del-simulador",
        *extra,
    ]


async def probar_bienvenida(salida):
    """Bienvenida por evento al confirmarse (spec 019), de punta a punta y por HTTP real, de pago y gratuito.

    Levanta un segundo CRM (el JAR) cuya agenda sí despacha y entrega al bot por `POST /v1/envios`, y un bot
    real (la API de FastAPI en un hilo, con MetaFake de canal). El equipo arma la bienvenida por la API de la
    consola; la persona entra por el enlace de la campaña, paga con el simulador de pagos (o confirma, en el
    gratuito) y se mira lo que recibe el canal: qué, en qué orden, cuántas veces y si el enlace descarga.

    Límite: el enlace sale con https (el contrato del bot lo exige) pero el CRM de ensayo solo habla http en
    loopback; la descarga se hace al mismo camino por http. Meta real no descarga nada aquí.
    """
    cuenta, evento_pago, dias_pago = nuevo_id(), nuevo_id(), [nuevo_id()]
    evento_gratis, dias_gratis = nuevo_id(), [nuevo_id()]
    evento_nada, dias_nada = nuevo_id(), [nuevo_id()]
    campana, codigo = nuevo_id(), "".join(secrets.choice("23456789abcdefghjkmnpqrstvwxyz") for _ in range(8))
    sufijo = str(int(time.time()))[-5:]
    telefonos = {
        "pago": "51999" + sufijo + "1",
        "gratis": "51999" + sufijo + "2",
        "nada": "51999" + sufijo + "3",
    }
    schema = "http_bienv_" + nuevo_id().hex
    settings = Settings(
        _env_file=None,
        environment="test",
        database_url=SecretStr(BOT_DB),
        database_schema=schema,
        burst_seconds=0,
        channel_mode="fake",
    )
    aplicar(settings)
    store = Almacen(settings)
    store.abrir()
    servidor, proceso, resultados = None, None, []
    try:
        with store.conexion() as con:
            con.execute(
                "INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase) VALUES(%s,%s,%s,'NUEVO')",
                (cuenta, AMBITO_BIENVENIDA, PNID_BIENVENIDA),
            )
            # La prueba no es del horario de contacto: todo el día, para que corra a cualquier hora.
            con.execute(
                "INSERT INTO calendario_contacto(cuenta_id,hora_inicio,hora_fin) VALUES(%s,'00:00','23:59')",
                (cuenta,),
            )
        token_bot = Autenticacion(store).alta_servicio(AMBITO_BIENVENIDA, ["channel:send"], [cuenta])
        puerto_bot = puerto_libre()
        servidor = uvicorn.Server(
            uvicorn.Config(crear_app(settings, store), host="127.0.0.1", port=puerto_bot, log_level="warning")
        )
        threading.Thread(target=servidor.run, daemon=True).start()
        base_bot = f"http://127.0.0.1:{puerto_bot}"
        assert esperar(lambda: responde(base_bot + "/health/live"), 20), "API del bot no inició"

        puerto = puerto_libre()
        permisos = [
            {
                "token_sha256": hashlib.sha256(TOKEN_BIENVENIDA.encode()).hexdigest(),
                "ambito": AMBITO_BIENVENIDA,
                "cuentas": [str(cuenta)],
                "eventos": [str(evento_pago), str(evento_gratis), str(evento_nada)],
                "scopes": [
                    "crm:identity",
                    "crm:operations",
                    "crm:operations:read",
                    "crm:records:read",
                    "crm:capture",
                    "crm:capture:read",
                ],
            }
        ]
        numeros = [{"phone_number_id": PNID_BIENVENIDA, "account_id": str(cuenta), "fase": "NUEVO"}]
        extra = [
            # La base con la que el CRM firma los enlaces de los archivos. El contrato del bot exige https;
            # el enlace de ensayo apunta al loopback y la descarga se hace por http (ver el docstring).
            f"--renaser.campanas.api-base=https://127.0.0.1:{puerto}",
            f"--renaser.meta.phone-number-id={PNID_BIENVENIDA}",
            "--renaser.conversacion.envios.habilitado=true",
            f"--renaser.conversacion.envios.ambito={AMBITO_BIENVENIDA}",
            "--renaser.conversacion.envios.numeros=" + json.dumps(numeros),
            f"--renaser.conversacion.envios.base-url={base_bot}",
            f"--renaser.conversacion.envios.token={token_bot}",
            "--renaser.conversacion.envios.permitir-http-local=true",
            "--renaser.archivos.secreto=secreto-de-ensayo-de-enlaces",
        ]
        args = argumentos_crm(puerto, salida, permisos, envio_ms=400, inbox_ms=400, extra=extra)
        with (salida / "java-bienvenida.log").open("w") as log:
            proceso = subprocess.Popen(
                args,
                cwd=ROOT,
                stdout=log,
                stderr=subprocess.STDOUT,
                env={
                    "PATH": os.environ.get("PATH", "/usr/bin:/bin"),
                    "LANG": "C.UTF-8",
                    "TZ": "America/Lima",
                },
            )
            base = f"http://127.0.0.1:{puerto}"

            def crm_listo():
                if proceso.poll() is not None:
                    raise RuntimeError("Java de la bienvenida terminó antes de estar listo")
                try:
                    return httpx.get(base + "/actuator/health", timeout=1).status_code == 200
                except httpx.TransportError:
                    return False

            assert esperar(crm_listo, 90, 0.4), "Java de la bienvenida no inició"
            with psycopg.connect(DB) as con:
                crear_evento(
                    con, evento_pago, dias_pago[0], "Evento de pago con bienvenida", (campana, codigo)
                )
                crear_evento(con, evento_gratis, dias_gratis[0], "Evento gratuito con bienvenida")
                crear_evento(con, evento_nada, dias_nada[0], "Evento sin bienvenida")
            activar = httpx.post(
                base + "/api/admin/cobros/cuentas",
                json={
                    "proveedor": "SIMULADOR",
                    "alias": "Cuenta de ensayo",
                    "referenciaCredenciales": SECRETO_SIMULADOR,
                },
            )
            assert activar.status_code in (201, 409), activar.text

            # Lo que arma el equipo en la consola: video + texto (campaña de pago), imagen + texto (gratuito).
            video = subir_archivo(base, "VIDEO", "bienvenida.mp4", "video/mp4", VIDEO)
            imagen = subir_archivo(base, "IMAGEN", "flyer.png", "image/png", PNG)
            guardar_bienvenida(
                base,
                "campana",
                campana,
                [
                    paso_bienvenida(1, "VIDEO", "Mira este video antes de la sesión", video),
                    paso_bienvenida(2, "TEXTO", "¡Gracias por tu pago, te esperamos!"),
                ],
            )
            guardar_bienvenida(
                base,
                "evento",
                evento_gratis,
                [
                    paso_bienvenida(1, "IMAGEN", "Tu flyer", imagen),
                    paso_bienvenida(2, "TEXTO", "¡Felicitaciones!"),
                ],
            )
            subido = httpx.post(
                base + "/api/admin/bienvenidas/archivos",
                data={"tipo": "VIDEO"},
                files={
                    "archivo": (
                        "grande.mp4",
                        bytes([0, 0, 0, 24]) + b"ftypmp42" + bytes(17 * 1024 * 1024),
                        "video/mp4",
                    )
                },
            )
            assert subido.status_code == 400, (subido.status_code, subido.text)
            resultados.append(
                {
                    "caso": "bienvenida: la consola arma los pasos por la API y rechaza un video de 17 MB",
                    "estado": "APROBADO",
                }
            )

            settings_bot = settings.model_copy(
                update={
                    "crm_base_url": base,
                    "crm_token": SecretStr(TOKEN_BIENVENIDA),
                    "crm_cuentas": frozenset({cuenta}),
                    "crm_permitir_http_local": True,
                }
            )
            with store.conexion() as con:
                con.execute("UPDATE cuenta_canal SET fase='NUEVO' WHERE id=%s", (cuenta,))
            async with ClienteCRM.configurado(settings_bot) as crm:
                with TestClient(crear_app(settings, store)) as api:
                    # ---- Evento de pago: entra por el enlace de la campaña, paga con el simulador.
                    tel = telefonos["pago"]
                    firmar_y_enviar(
                        api,
                        settings,
                        PNID_BIENVENIDA,
                        {
                            "id": "wamid.bienvenida-ficticia." + str(nuevo_id()),
                            "from": tel,
                            "timestamp": str(int(ahora().timestamp())),
                            "type": "text",
                            "text": {"body": f"Hola, quiero info del encuentro (c:{codigo})"},
                        },
                    )
                    atribuciones = Atribuciones(store, crm)
                    assert await atribuciones.una_vez()
                    registro = await inscribir_y_confirmar(
                        crm, cuenta, evento_pago, dias_pago[0], tel, "Paula Pagadora", False
                    )
                    with psycopg.connect(DB) as con:
                        assert (
                            con.execute(
                                "SELECT count(*) FROM crm.campana_atribucion "
                                "WHERE asistente_id=%s AND campana_id=%s",
                                (registro, campana),
                            ).fetchone()[0]
                            == 1
                        )
                        pedido = con.execute(
                            "SELECT codigo FROM crm.orden_pago WHERE asistente_id=%s AND estado='PENDIENTE'",
                            (registro,),
                        ).fetchone()
                    assert pedido, "la campaña de cobro CRM no generó el código de pago"
                    canal_pago = MetaFake()
                    assert bienvenida_agenda(registro) == []
                    pago = httpx.post(
                        base + f"/api/admin/simulador-pagos/{pedido[0]}/pagar", json={"medio": "YAPE"}
                    )
                    assert pago.status_code == 200 and pago.text == "PROCESADO", pago.text
                    assert drenar(
                        store, canal_pago, registro, ["bienvenida:1=ENVIADO", "bienvenida:2=ENVIADO"]
                    ), bienvenida_agenda(registro)
                    contenidos = list(canal_pago.enviados.values())
                    bienvenidas = [c for c in contenidos if c["type"] in ("media", "text")]
                    assert [c["type"] for c in bienvenidas] == ["media", "text"], contenidos
                    medio, texto = bienvenidas
                    assert medio["kind"] == "video" and medio["link"].startswith("https://127.0.0.1:")
                    assert medio["caption"] == "Mira este video antes de la sesión"
                    assert texto["body"] == "¡Gracias por tu pago, te esperamos!", texto
                    resultados.append(
                        {
                            "caso": "bienvenida de pago: tras pagar llegan el video (https) y el texto",
                            "estado": "APROBADO",
                            "contenidos": [c["type"] for c in contenidos],
                        }
                    )
                    entrega_por_enlace(medio["link"], VIDEO, "video/mp4")
                    resultados.append(
                        {
                            "caso": "bienvenida de pago: el enlace firmado descarga el video; alterado, 404",
                            "estado": "APROBADO",
                        }
                    )
                    antes = len(canal_pago.enviados)
                    repetido = httpx.post(
                        base + f"/api/admin/simulador-pagos/{pedido[0]}/pagar", json={"medio": "YAPE"}
                    )
                    assert repetido.status_code == 200, repetido.text
                    drenar(store, canal_pago, registro, ["bienvenida:1=ENVIADO", "bienvenida:2=ENVIADO"])
                    assert len(canal_pago.enviados) == antes, canal_pago.enviados
                    with psycopg.connect(DB) as con:
                        assert (
                            con.execute(
                                "SELECT count(*) FROM crm.envio_programado "
                                "WHERE asistente_id=%s AND plantilla LIKE 'bienvenida:%%'",
                                (registro,),
                            ).fetchone()[0]
                            == 2
                        )
                    resultados.append(
                        {
                            "caso": "bienvenida de pago: repetir el aviso de pago no la repite",
                            "estado": "APROBADO",
                        }
                    )

                    # ---- Evento gratuito: la persona escribe, se inscribe y confirma.
                    tel = telefonos["gratis"]
                    abrir_ventana(api, settings, tel)
                    registro = await inscribir_y_confirmar(
                        crm, cuenta, evento_gratis, dias_gratis[0], tel, "Gabriela Gratuita", True
                    )
                    canal_gratis = MetaFake()
                    assert drenar(
                        store, canal_gratis, registro, ["bienvenida:1=ENVIADO", "bienvenida:2=ENVIADO"]
                    ), bienvenida_agenda(registro)
                    contenidos = [c for c in canal_gratis.enviados.values() if c["type"] in ("media", "text")]
                    assert [c["type"] for c in contenidos] == ["media", "text"], contenidos
                    assert contenidos[0]["kind"] == "image" and contenidos[0]["caption"] == "Tu flyer"
                    assert contenidos[1]["body"] == "¡Felicitaciones!"
                    resultados.append(
                        {
                            "caso": "bienvenida gratuita: al confirmar llegan la imagen y el texto",
                            "estado": "APROBADO",
                        }
                    )
                    entrega_por_enlace(contenidos[0]["link"], PNG, "image/png")
                    resultados.append(
                        {
                            "caso": "bienvenida gratuita: el enlace descarga la imagen; alterado, 404",
                            "estado": "APROBADO",
                        }
                    )

                    # ---- Sin bienvenida configurada: no llega nada extra.
                    tel = telefonos["nada"]
                    abrir_ventana(api, settings, tel)
                    registro = await inscribir_y_confirmar(
                        crm, cuenta, evento_nada, dias_nada[0], tel, "Nora Nada", True
                    )
                    canal_nada = MetaFake()
                    drenar(store, canal_nada, registro, [])
                    assert bienvenida_agenda(registro) == []
                    assert not [c for c in canal_nada.enviados.values() if c["type"] in ("media", "text")]
                    resultados.append(
                        {
                            "caso": "sin bienvenida configurada: no se programa ni llega nada extra",
                            "estado": "APROBADO",
                        }
                    )
        return resultados
    finally:
        if proceso and proceso.poll() is None:
            proceso.terminate()
            try:
                proceso.wait(timeout=10)
            except subprocess.TimeoutExpired:
                proceso.kill()
                proceso.wait(timeout=5)
        if servidor:
            servidor.should_exit = True
            time.sleep(1)
        store.cerrar()
        with psycopg.connect(BOT_DB) as con:
            con.execute(sql.SQL("DROP SCHEMA IF EXISTS {} CASCADE").format(sql.Identifier(schema)))


def medir_carga(store, exportar, cantidad):
    """Siembra `cantidad` personas más en el bot (por el ingreso real, en lotes) y mide el Excel global."""
    inicio = time.monotonic()
    for desde in range(0, cantidad, 500):
        store.ingresar(
            [
                Entrada(
                    cuenta_externa="8801",
                    provider_message_id=f"carga-{n}",
                    remitente=f"5198{n:07d}",
                    tipo="text",
                    texto="hola",
                    timestamp=ahora().replace(microsecond=0),
                    contenido={"text": {"body": "hola"}},
                    nombre_perfil=f"Persona {n}",
                )
                for n in range(desde, min(desde + 500, cantidad))
            ]
        )
    sembrado = time.monotonic() - inicio
    medidas = []
    for _ in range(3):
        inicio = time.monotonic()
        respuesta = exportar()
        medidas.append(time.monotonic() - inicio)
        assert respuesta.status_code == 200, respuesta.status_code
        filas = leer_xlsx(respuesta.content)
        assert len(filas) - 1 == cantidad + 5, len(filas)  # las 5 personas del caso anterior
    assert max(medidas) < 10, medidas
    return {
        "caso": f"carga: {cantidad} personas más, Excel global en menos de 10 s",
        "estado": "APROBADO",
        "segundos_del_endpoint": [round(m, 2) for m in medidas],
        "filas": cantidad + 5,
        "segundos_de_siembra": round(sembrado, 1),
    }


AMBITO_EXPORTAR = "renaser-exportar-ficticio"
TOKEN_EXPORTAR = "credencial-ficticia-exportar-http"
TOKEN_CONSOLA_EXPORTAR = "consola-ficticia-exportar-http"
XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"


def leer_xlsx(contenido):
    """Filas (listas de texto) de la primera hoja de un .xlsx, con solo la stdlib: zip + XML."""
    ns = {"m": "http://schemas.openxmlformats.org/spreadsheetml/2006/main"}
    with zipfile.ZipFile(io.BytesIO(contenido)) as z:
        compartidas = []
        if "xl/sharedStrings.xml" in z.namelist():
            for si in ElementTree.fromstring(z.read("xl/sharedStrings.xml")).findall("m:si", ns):
                compartidas.append("".join(t.text or "" for t in si.iter("{" + ns["m"] + "}t")))
        hoja = ElementTree.fromstring(z.read("xl/worksheets/sheet1.xml"))
    filas = []
    for fila in hoja.iter("{" + ns["m"] + "}row"):
        celdas = {}
        for c in fila.findall("m:c", ns):
            columna = "".join(ch for ch in c.get("r") if ch.isalpha())
            if c.get("t") == "s":
                celdas[columna] = compartidas[int(c.find("m:v", ns).text)]
            elif c.get("t") == "inlineStr":
                celdas[columna] = "".join(t.text or "" for t in c.iter("{" + ns["m"] + "}t"))
            else:
                v = c.find("m:v", ns)
                celdas[columna] = v.text if v is not None else ""
        filas.append([celdas.get("A", ""), celdas.get("B", "")])
    return filas


async def probar_exportar_contactos(salida, carga=0):
    """Exportar a Excel a quienes le escribieron al bot (spec 024), por HTTP real de punta a punta.

    Un bot real (la API de FastAPI en un hilo, canal falso) y un CRM real (el JAR) que le pregunta por
    `GET /v1/contactos`. Se siembra por webhooks firmados con el nombre de perfil de WhatsApp y se pide
    `GET /api/bandeja/contactos/excel` global y por evento, abriendo el .xlsx con la stdlib.

    Límites: el recorrido de campaña se siembra en `crm.recorrido_persona` (el bot de ensayo no tiene
    recorridos publicados) y la atribución por código sí es la real; Instagram y el postulante se siembran
    para comprobar que NO aparecen. Con `carga` > 0 mide, además, el endpoint con esa cantidad de personas.
    """
    sufijo = str(secrets.randbelow(10**5)).zfill(5)
    tel = {n: f"519{sufijo}00{n}" for n in range(1, 7)}
    cuenta1, cuenta2 = nuevo_id(), nuevo_id()
    evento_pago, dia_pago = nuevo_id(), nuevo_id()
    evento_gratis, dia_gratis = nuevo_id(), nuevo_id()
    camp_pago, camp_gratis = nuevo_id(), nuevo_id()
    cod_pago, cod_gratis = (
        "".join(secrets.choice("23456789abcdefghjkmnpqrstvwxyz") for _ in range(8)) for _ in range(2)
    )
    evento_vacio = nuevo_id()
    puerto_bot, puerto = puerto_libre(), puerto_libre()
    base_bot, base = f"http://127.0.0.1:{puerto_bot}", f"http://127.0.0.1:{puerto}"
    settings = Settings(
        _env_file=None,
        environment="test",
        database_url=SecretStr(BOT_DB),
        database_schema="http_exportar_" + nuevo_id().hex,
        burst_seconds=0,
        channel_mode="fake",
        crm_base_url=base,
        crm_token=SecretStr(TOKEN_EXPORTAR),
        crm_cuentas=frozenset({cuenta1, cuenta2}),
        crm_permitir_http_local=True,
        consola_token=SecretStr(TOKEN_CONSOLA_EXPORTAR),
    )
    aplicar(settings)
    store = Almacen(settings)
    store.abrir()
    servidor, proceso, resultados = None, None, []
    try:
        with store.conexion() as con:
            for cuenta, externa in ((cuenta1, "8801"), (cuenta2, "8802")):
                con.execute(
                    "INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase) VALUES(%s,%s,%s,'NUEVO')",
                    (cuenta, AMBITO_EXPORTAR, externa),
                )
                con.execute(
                    "INSERT INTO calendario_contacto(cuenta_id,hora_inicio,hora_fin) "
                    "VALUES(%s,'00:00','23:59')",
                    (cuenta,),
                )
        sys.path.insert(0, str(ROOT / "conversation-service/tests"))
        from redes_util import IG, cabeceras, cuenta_instagram, mensaje, token_servicio

        ig = cuenta_instagram(store, ambito=AMBITO_EXPORTAR)
        servidor = uvicorn.Server(
            uvicorn.Config(crear_app(settings, store), host="127.0.0.1", port=puerto_bot, log_level="warning")
        )
        threading.Thread(target=servidor.run, daemon=True).start()
        assert esperar(lambda: responde(base_bot + "/health/live"), 20), "API del bot no inició"
        assert aprovisionar(store, settings), "no quedó lista la consola del equipo"

        permisos = [
            {
                "token_sha256": hashlib.sha256(TOKEN_EXPORTAR.encode()).hexdigest(),
                "ambito": AMBITO_EXPORTAR,
                "cuentas": [str(cuenta1), str(cuenta2)],
                "eventos": [str(evento_pago), str(evento_gratis)],
                "scopes": [
                    "crm:identity",
                    "crm:operations",
                    "crm:operations:read",
                    "crm:records:read",
                    "crm:capture",
                    "crm:capture:read",
                ],
            }
        ]
        extra = [
            f"--renaser.conversacion.envios.base-url={base_bot}",
            f"--renaser.conversacion.envios.token={TOKEN_CONSOLA_EXPORTAR}",
            "--renaser.conversacion.envios.permitir-http-local=true",
        ]
        args = argumentos_crm(puerto, salida, permisos, extra=extra)
        with (salida / "java-exportar.log").open("w") as log:
            proceso = subprocess.Popen(
                args,
                cwd=ROOT,
                stdout=log,
                stderr=subprocess.STDOUT,
                env={
                    "PATH": os.environ.get("PATH", "/usr/bin:/bin"),
                    "LANG": "C.UTF-8",
                    "TZ": "America/Lima",
                },
            )

            def crm_listo():
                if proceso.poll() is not None:
                    raise RuntimeError("Java de la exportación terminó antes de estar listo")
                return responde(base + "/actuator/health")

            assert esperar(crm_listo, 90, 0.4), "Java de la exportación no inició"
            with psycopg.connect(DB) as con:
                for evento, dia, nombre, camp, codigo, pago in (
                    (evento_pago, dia_pago, "Evento de pago exportar", camp_pago, cod_pago, True),
                    (evento_gratis, dia_gratis, "Evento gratuito exportar", camp_gratis, cod_gratis, False),
                ):
                    crear_evento(con, evento, dia, nombre)
                    # De pago (con enlace externo, como la de probar) o gratuita (sin columnas de pago).
                    con.execute(
                        """INSERT INTO crm.campana (id, evento_id, dia_evento_id, nombre, codigo, estado,
                        ruta_activa, creado_por, creado_en, actualizado_en"""
                        + (", acceso, precio, moneda, enlace_pago)" if pago else ")")
                        + """ VALUES (%s,%s,%s,%s,%s,'ACTIVA',false,'ensayo',now(),now()"""
                        + (",'PAGO',30.00,'PEN','https://pago.example/ficticio')" if pago else ")"),
                        (camp, evento, dia, "Campaña " + nombre, codigo),
                    )
                    con.execute(
                        "INSERT INTO crm.campana_dia (campana_id, dia_evento_id) VALUES (%s,%s)", (camp, dia)
                    )
                crear_evento(con, evento_vacio, nuevo_id(), "Evento sin nadie exportar")

            canal = MetaFake()
            envios = Despachador(store, canal)
            api = httpx.Client(base_url=base_bot, timeout=30)

            def decir(numero, texto, perfil=None, cuenta_externa="8801"):
                firmar_y_enviar(
                    api,
                    settings,
                    cuenta_externa,
                    {
                        "id": "wamid.exportar." + str(nuevo_id()),
                        "from": numero,
                        "timestamp": str(int(ahora().timestamp())),
                        "type": "text",
                        "text": {"body": texto},
                    },
                    perfil,
                )

            async with ClienteCRM.configurado(settings) as crm:
                turnos = Turnos(store, Coordinador(settings), HerramientasNegocio(store, crm))
                atribuciones = Atribuciones(store, crm)

                async def correr():
                    for _ in range(30):
                        ocupado = await turnos.una_vez()
                        ocupado = await atribuciones.una_vez() or ocupado
                        while envios.una_vez():
                            ocupado = True
                        if not ocupado:
                            break

                # 3: Rosa llega por la campaña gratuita y dice su nombre en el chat; perfil distinto.
                decir(tel[3], f"Me llamo Rosa (c:{cod_gratis})", "Perfil de Rosa")
                await correr()
                # 1: se inscribe en el evento de pago con otro nombre que el de su perfil.
                decir(tel[1], "Hola", "Mary 🌸")
                await inscribir(crm, cuenta1, evento_pago, dia_pago, tel[1], "María Pérez")
                # 2: llega con el código de la campaña de pago y no se inscribe.
                decir(tel[2], f"Hola (c:{cod_pago})", "Juan")
                # 4: escribe por los dos números de RENASER y no deja ningún nombre.
                decir(tel[4], "Hola", None, "8801")
                decir(tel[4], "Otra vez", None, "8802")
                # 5: postulante (no debe aparecer); 6: perfil que empieza como fórmula.
                decir(tel[5], "Hola", "Postulante Pedro")
                decir(tel[6], "Hola", "=SUMA(1;2)")
                with store.conexion() as con:
                    con.execute(
                        "UPDATE conversacion SET postulante=true, revision=revision+1 WHERE identidad_id="
                        "(SELECT id FROM identidad_canal WHERE interlocutor=%s)",
                        (tel[5],),
                    )
                # Instagram: no es un número de WhatsApp, no debe aparecer.
                evento_ig = mensaje(f"instagram:{IG}:exp1", "hola")
                enviado = api.post(
                    "/v1/redes/eventos",
                    json=evento_ig,
                    headers=cabeceras(token_servicio(store, ig), evento_ig["evento_id"]),
                )
                assert enviado.status_code == 200, enviado.text
                await correr()
            # El recorrido abierto de la campaña gratuita de Rosa (el bot de ensayo no publica recorridos).
            with psycopg.connect(DB) as con:
                con.execute(
                    """INSERT INTO crm.recorrido_persona (recorrido_id, campana_id, conversacion_id,
                    telefono_normalizado, version, paso, estado_canonico, abierto, actualizado_en,
                    ultimo_evento_id)
                    VALUES (%s,%s,%s,%s,1,'inicio','ABIERTO',true,now(),%s)""",
                    (nuevo_id(), camp_gratis, nuevo_id(), "+" + tel[3], nuevo_id()),
                )

            def exportar(evento=None):
                params = {"eventoId": str(evento)} if evento else {}
                return httpx.get(base + "/api/bandeja/contactos/excel", params=params, timeout=120)

            def filas_de(respuesta):
                assert respuesta.status_code == 200, (respuesta.status_code, respuesta.text[:300])
                assert respuesta.headers["content-type"].startswith(XLSX)
                disposicion = respuesta.headers["content-disposition"]
                assert "contactos-bot-" in disposicion and ".xlsx" in disposicion, disposicion
                filas = leer_xlsx(respuesta.content)
                assert filas[0] == ["Número", "Nombre"], filas[0]
                return {numero: nombre for numero, nombre in filas[1:]}, disposicion

            global_, disposicion = filas_de(exportar())
            assert global_ == {
                "+" + tel[1]: "María Pérez",
                "+" + tel[2]: "Juan",
                "+" + tel[3]: "Rosa",
                "+" + tel[4]: "",
                "+" + tel[6]: "'=SUMA(1;2)",
            }, global_
            assert "todos" in disposicion and "+" + tel[5] not in global_
            resultados.append(
                {
                    "caso": "exportar global: 5 números (inscrita, atribuida, Rosa, dos cuentas, fórmula); "
                    "sin postulante ni Instagram; el nombre de la fórmula sale con apóstrofo",
                    "estado": "APROBADO",
                }
            )
            pago, disposicion = filas_de(exportar(evento_pago))
            assert pago == {"+" + tel[1]: "María Pérez", "+" + tel[2]: "Juan"}, pago
            assert "evento-de-pago-exportar" in disposicion
            resultados.append(
                {
                    "caso": "exportar el evento de pago: la inscrita y la atribuida por código",
                    "estado": "APROBADO",
                }
            )
            gratis, _ = filas_de(exportar(evento_gratis))
            assert gratis == {"+" + tel[3]: "Rosa"}, gratis
            resultados.append(
                {
                    "caso": "exportar el evento gratuito: Rosa, con el nombre que dio en el chat",
                    "estado": "APROBADO",
                }
            )
            assert exportar(evento_vacio).status_code == 204
            assert exportar(nuevo_id()).status_code == 404
            resultados.append(
                {"caso": "evento sin nadie: 204; evento inexistente: 404", "estado": "APROBADO"}
            )
            # Una fila de auditoría por descarga (200), con alcance y cantidad, sin teléfonos ni nombres.
            with psycopg.connect(DB) as con:
                auditadas = [
                    f[0]
                    for f in con.execute(
                        "SELECT detalle FROM crm.auditoria WHERE accion='EXPORTAR_CONTACTOS_BOT' "
                        "AND (entidad_id IS NULL OR entidad_id=ANY(%s)) ORDER BY ocurrido_en",
                        ([evento_pago, evento_gratis],),
                    ).fetchall()
                ]
            assert [json.loads(d)["filas"] for d in auditadas][-3:] == [5, 2, 1], auditadas
            assert not any(t in "".join(auditadas) for t in tel.values()) and "María" not in "".join(
                auditadas
            )
            resultados.append(
                {
                    "caso": "cada descarga deja su fila de auditoría, sin datos personales",
                    "estado": "APROBADO",
                }
            )

            if carga:
                resultados.append(medir_carga(store, exportar, carga))
            api.close()
            return resultados
    finally:
        if servidor:
            servidor.should_exit = True
        if proceso and proceso.poll() is None:
            proceso.terminate()
            try:
                proceso.wait(timeout=10)
            except subprocess.TimeoutExpired:
                proceso.kill()
                proceso.wait(timeout=5)
        store.cerrar()
        with psycopg.connect(BOT_DB, autocommit=True) as con:
            con.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(settings.database_schema)))


AMBITO_NUMEROS = "renaser-numeros-ficticio"
TOKEN_NUMEROS = "credencial-ficticia-numeros-http"
TOKEN_CONSOLA_NUMEROS = "consola-ficticia-numeros-http"
WABA_KELIN = "1895731004722615"
PNID_RENASER, PNID_KELIN = "88110", "88120"
VISIBLE_RENASER, VISIBLE_KELIN = "51928439930", "51969485100"
GUIA_KELIN = (
    "Kelin Merma acompaña a quienes quieren ordenar sus finanzas personales con calma: talleres, "
    "asesorías y una comunidad."
)


class CanalQueAnota(MetaFake):
    """El canal falso que anota por qué número y con qué token salió cada mensaje (spec 025)."""

    def __init__(self):
        super().__init__()
        self.salidas = []

    def enviar(self, envio):
        provider = super().enviar(envio)
        self.salidas.append(
            {
                "cuenta_externa": envio["cuenta_externa"],
                "token": envio.get("token"),
                "interlocutor": envio["interlocutor"],
                "contenido": envio["contenido"],
            }
        )
        return provider


def texto_de(contenido):
    """El texto legible de lo que salió: cuerpo de texto o interactivo, nombre de plantilla o pie de imagen."""
    if contenido.get("type") == "template":
        return "plantilla:" + contenido["name"]
    return str(
        contenido.get("body") or (contenido.get("text") or {}).get("body") or contenido.get("caption") or ""
    )


async def salir_del_crm(correr, registro, vueltas=40):
    """Adelanta la agenda de esa inscripción y hace de worker del bot hasta que el CRM ya no tiene pendientes."""
    for _ in range(vueltas):
        with psycopg.connect(DB) as con:
            con.execute(
                "UPDATE crm.envio_programado SET send_at=now() WHERE asistente_id=%s AND estado='PENDIENTE'",
                (registro,),
            )
            pendientes = con.execute(
                "SELECT count(*) FROM crm.envio_programado WHERE asistente_id=%s AND estado='PENDIENTE'",
                (registro,),
            ).fetchone()[0]
        await asyncio.sleep(1)
        await correr()
        if not pendientes:
            return
    raise AssertionError("la agenda del CRM no terminó de salir")


def aviso_eco(cuenta_externa, para, texto):
    """El `smb_message_echoes` que Meta manda cuando el dueño escribe desde la app WhatsApp Business."""
    return {
        "object": "whatsapp_business_account",
        "entry": [
            {
                "id": WABA_KELIN,
                "changes": [
                    {
                        "field": "smb_message_echoes",
                        "value": {
                            "messaging_product": "whatsapp",
                            "metadata": {
                                "display_phone_number": VISIBLE_KELIN,
                                "phone_number_id": cuenta_externa,
                            },
                            "message_echoes": [
                                {
                                    "from": VISIBLE_KELIN,
                                    "to": para,
                                    "id": "wamid.eco." + str(nuevo_id()),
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


def aviso_cuenta(evento):
    """El `account_update` de Meta sobre la cuenta de WhatsApp de Kelin."""
    return {
        "object": "whatsapp_business_account",
        "entry": [{"id": WABA_KELIN, "changes": [{"field": "account_update", "value": {"event": evento}}]}],
    }


# Calendario de contacto de las cuentas de la prueba de números. Por defecto una persona recibe 3 mensajes
# proactivos transaccionales al día y solo entre las 08:00 y las 20:00 (hora de Lima). Esta prueba comprime
# en un instante lo que en producción se reparte en varios días (entrada, recordatorio, ubicación y encuesta
# de una misma persona), así que con los valores por defecto el cuarto envío quedaba diferido y cuál era
# dependía del orden de filas con el mismo send_at; y la cuenta de Kelin, sin fila, dependía de la hora.
# Aquí se comprueba por qué cuenta y con qué token sale cada envío, no el calendario (eso lo cubre
# tests/unit/test_calendario.py).
CALENDARIO_ABIERTO = (
    "INSERT INTO calendario_contacto(cuenta_id,hora_inicio,hora_fin,tope_transaccional_dia) "
    "VALUES(%s,'00:00','23:59',20) ON CONFLICT (cuenta_id) DO UPDATE SET hora_inicio='00:00', "
    "hora_fin='23:59', tope_transaccional_dia=20"
)


async def probar_numeros(salida):
    """Varios números de WhatsApp en un solo bot, con coexistencia (spec 025), por HTTP real de punta a punta.

    Un bot real (la API de FastAPI en un hilo, canal falso y registro de Meta falso) y un CRM real (el JAR) con
    dos números en el mismo ámbito: Renaser (principal) y «Kelin Merma», que se conecta por
    `POST /v1/numeros/conectar` como lo hace el registro integrado. El evento de Kelin es de pago y el de Renaser,
    gratuito. Los eventos salen del feed real del CRM (con `facts.numeros`), los avisos de Meta son webhooks
    firmados y lo que sale por cada número lo anota el canal.

    Límites: sin Meta real no hay plantillas aprobadas por Meta (se aprueban en la base del bot) ni coexistencia
    real; los ecos y las desconexiones son los avisos que documenta Meta. Con el modelo falso la guía de MARCA
    se elige por palabras: lo que se asegura es la parte determinista (la guía aprobada, sin eventos).
    """
    sufijo = str(secrets.randbelow(10**5)).zfill(5)
    tel = {n: f"519{sufijo}0{n:02d}" for n in range(1, 13)}
    renaser = nuevo_id()
    evento_kelin, dia_kelin = nuevo_id(), nuevo_id()
    evento_gratis, dia_gratis = nuevo_id(), nuevo_id()
    evento_ambos, dia_ambos = nuevo_id(), nuevo_id()
    camp_kelin, camp_gratis, camp_ambos = nuevo_id(), nuevo_id(), nuevo_id()
    cod_kelin, cod_gratis, cod_ambos = (
        "".join(secrets.choice("23456789abcdefghjkmnpqrstvwxyz") for _ in range(8)) for _ in range(3)
    )
    puerto_bot, puerto = puerto_libre(), puerto_libre()
    base_bot, base = f"http://127.0.0.1:{puerto_bot}", f"http://127.0.0.1:{puerto}"
    settings = Settings(
        _env_file=None,
        environment="test",
        database_url=SecretStr(BOT_DB),
        database_schema="http_numeros_" + nuevo_id().hex,
        burst_seconds=0,
        channel_mode="fake",
        crm_base_url=base,
        crm_token=SecretStr(TOKEN_NUMEROS),
        crm_cuentas=frozenset({renaser}),
        crm_permitir_http_local=True,
        consola_token=SecretStr(TOKEN_CONSOLA_NUMEROS),
        clave_tokens=SecretStr(base64.b64encode(os.urandom(32)).decode()),
    )
    aplicar(settings)
    store = Almacen(settings)
    store.abrir()
    servidor, proceso, resultados = None, None, []

    def aprobado(caso, **extra):
        resultados.append({"caso": caso, "estado": "APROBADO", **extra})

    try:
        with store.conexion() as con:
            con.execute(
                """INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase,principal,nombre,numero_visible)
                VALUES(%s,%s,%s,'NUEVO',true,'Renaser',%s)""",
                (renaser, AMBITO_NUMEROS, PNID_RENASER, VISIBLE_RENASER),
            )
            con.execute(CALENDARIO_ABIERTO, (renaser,))
        app = crear_app(settings, store)
        servidor = uvicorn.Server(uvicorn.Config(app, host="127.0.0.1", port=puerto_bot, log_level="warning"))
        threading.Thread(target=servidor.run, daemon=True).start()
        assert esperar(lambda: responde(base_bot + "/health/live"), 20), "API del bot no inició"
        assert aprovisionar(store, settings), "no quedó lista la consola del equipo"
        api = httpx.Client(base_url=base_bot, timeout=30)
        consola = {"Authorization": "Bearer " + TOKEN_CONSOLA_NUMEROS}

        # --- Alta de Kelin como lo hace el registro integrado (AC-17): el registro de Meta es el falso.
        app.state.registro.numeros[WABA_KELIN] = [
            {
                "id": PNID_KELIN,
                "display_phone_number": "+51 969 485 100",
                "verified_name": "Kelin Merma",
                "is_on_biz_app": True,
                "platform_type": "CLOUD_API",
                "quality_rating": "GREEN",
                "status": "CONNECTED",
            }
        ]
        malo = api.post(
            "/v1/numeros/conectar",
            json={"code": "malo-code-vencido", "waba_id": WABA_KELIN, "phone_number_id": PNID_KELIN},
            headers=consola | {"Idempotency-Key": "k-malo"},
        )
        assert malo.status_code == 422 and malo.json()["code"] == "code_invalido", malo.text
        assert not store_numeros(store, PNID_KELIN), "un code inválido no debe crear nada"
        alta = api.post(
            "/v1/numeros/conectar",
            json={"code": "code-valido-de-ensayo", "waba_id": WABA_KELIN, "phone_number_id": PNID_KELIN},
            headers=consola | {"Idempotency-Key": "k-kelin"},
        )
        assert alta.status_code == 201, alta.text
        kelin = alta.json()
        assert kelin["estado"] == "POR_CONECTAR" and kelin["coexistencia"] is True, kelin
        assert kelin["numero_visible"] == VISIBLE_KELIN and kelin["nombre"] == "Kelin Merma", kelin
        assert "token" not in " ".join(kelin) and "token-de-ensayo" not in alta.text
        kelin_id = UUID(kelin["id"])
        assert app.state.registro.suscritas == [WABA_KELIN]
        with store.conexion() as con:
            con.execute(CALENDARIO_ABIERTO, (kelin_id,))
            cifrado = con.execute(
                "SELECT token_cifrado FROM cuenta_canal WHERE id=%s", (kelin_id,)
            ).fetchone()
        assert cifrado["token_cifrado"] and b"token-de-ensayo" not in bytes(cifrado["token_cifrado"])
        aprobado(
            "AC-17 registro integrado: code inválido no crea nada; el válido da de alta el número, "
            "cifra el token, suscribe la app y no lo devuelve"
        )

        permisos = [
            {
                "token_sha256": hashlib.sha256(TOKEN_NUMEROS.encode()).hexdigest(),
                "ambito": AMBITO_NUMEROS,
                "cuentas": [str(renaser), str(kelin_id)],
                "eventos": [str(evento_kelin), str(evento_gratis), str(evento_ambos)],
                "scopes": [
                    "crm:knowledge:read",
                    "crm:identity",
                    "crm:operations",
                    "crm:operations:read",
                    "crm:records:read",
                    "crm:attendance:read",
                    "crm:tickets:read",
                    "crm:capture",
                    "crm:capture:read",
                ],
            }
        ]
        numeros_envio = [{"phone_number_id": PNID_RENASER, "account_id": str(renaser), "fase": "NUEVO"}]
        extra = [
            "--renaser.gestion-eventos=true",
            f"--renaser.meta.phone-number-id={PNID_RENASER}",
            "--renaser.conversacion.envios.habilitado=true",
            f"--renaser.conversacion.envios.ambito={AMBITO_NUMEROS}",
            "--renaser.conversacion.envios.numeros=" + json.dumps(numeros_envio),
            f"--renaser.conversacion.envios.base-url={base_bot}",
            f"--renaser.conversacion.envios.token={TOKEN_CONSOLA_NUMEROS}",
            "--renaser.conversacion.envios.permitir-http-local=true",
            f"--renaser.campanas.api-base=https://127.0.0.1:{puerto}",
            "--renaser.archivos.secreto=secreto-de-ensayo-de-enlaces",
        ]
        args = argumentos_crm(puerto, salida, permisos, envio_ms=400, inbox_ms=400, extra=extra)
        with (salida / "java-numeros.log").open("w") as log:
            proceso = subprocess.Popen(
                args,
                cwd=ROOT,
                stdout=log,
                stderr=subprocess.STDOUT,
                env={
                    "PATH": os.environ.get("PATH", "/usr/bin:/bin"),
                    "LANG": "C.UTF-8",
                    "TZ": "America/Lima",
                },
            )

            def crm_listo():
                if proceso.poll() is not None:
                    raise RuntimeError("Java de los números terminó antes de estar listo")
                return responde(base + "/actuator/health")

            assert esperar(crm_listo, 90, 0.4), "Java de los números no inició"
            activar = httpx.post(
                base + "/api/admin/cobros/cuentas",
                json={
                    "proveedor": "SIMULADOR",
                    "alias": "Cuenta de ensayo",
                    "referenciaCredenciales": SECRETO_SIMULADOR,
                },
            )
            assert activar.status_code in (201, 409), activar.text

            # --- Los eventos: el de Kelin, de pago; el de Renaser, gratuito; y uno gratuito en los dos números.
            with psycopg.connect(DB) as con:
                for evento, dia, nombre, camp, codigo, pago in (
                    (evento_kelin, dia_kelin, "Retiro de finanzas de Kelin", camp_kelin, cod_kelin, True),
                    (evento_gratis, dia_gratis, "Taller gratuito de Renaser", camp_gratis, cod_gratis, False),
                    (evento_ambos, dia_ambos, "Encuentro de los dos", camp_ambos, cod_ambos, False),
                ):
                    crear_evento(con, evento, dia, nombre)
                    con.execute(
                        """INSERT INTO crm.campana (id, evento_id, dia_evento_id, nombre, codigo, estado,
                        ruta_activa, creado_por, creado_en, actualizado_en"""
                        + (", acceso, precio, moneda, modo_cobro)" if pago else ")")
                        + """ VALUES (%s,%s,%s,%s,%s,'ACTIVA',false,'ensayo',now(),now()"""
                        + (",'PAGO',30.00,'PEN','CRM')" if pago else ")"),
                        (camp, evento, dia, "Campaña " + nombre, codigo),
                    )
                    con.execute(
                        "INSERT INTO crm.campana_dia (campana_id, dia_evento_id) VALUES (%s,%s)", (camp, dia)
                    )
            listado = httpx.get(base + "/api/admin/numeros-whatsapp")
            assert listado.status_code == 200, listado.text
            assert {n["id"] for n in listado.json()} == {str(renaser), str(kelin_id)}, listado.text
            assert "token" not in listado.text.lower().replace("tokens", "")
            # Como quedó producción tras la migración 028: el principal sin numero_visible. Guardar (o cancelar)
            # un evento con él daba 422 numero_desconocido; ahora el CRM usa su número configurado.
            with store.conexion() as con:
                con.execute(
                    "UPDATE cuenta_canal SET numero_visible=NULL, revision=revision+1 WHERE id=%s", (renaser,)
                )
            for evento in (evento_kelin, evento_ambos):
                sin_visible = httpx.put(
                    base + f"/api/admin/eventos/{evento}",
                    json={"nombre": "Evento con el principal", "numeros": [str(renaser)]},
                )
                assert sin_visible.status_code == 200, sin_visible.text
            with store.conexion() as con:
                con.execute(
                    "UPDATE cuenta_canal SET numero_visible=%s, revision=revision+1 WHERE id=%s",
                    (VISIBLE_RENASER, renaser),
                )
            aprobado(
                "Principal sin numero_visible (producción tras 028): guardar un evento de pago y otro con él "
                "da 200 con el número del CRM, no 422"
            )
            for evento, nombre, numeros in (
                (evento_kelin, "Retiro de finanzas de Kelin", [kelin_id]),
                (evento_ambos, "Encuentro de los dos", [kelin_id, renaser]),
            ):
                guardado = httpx.put(
                    base + f"/api/admin/eventos/{evento}",
                    json={"nombre": nombre, "numeros": [str(n) for n in numeros]},
                )
                assert guardado.status_code == 200, guardado.text
            vacio = httpx.put(
                base + f"/api/admin/eventos/{evento_kelin}", json={"nombre": "x", "numeros": []}
            )
            assert vacio.status_code == 400 and vacio.json()["code"] == "evento_sin_numeros", vacio.text

            canal = CanalQueAnota()
            envios = Despachador(store, canal)

            def decir(telefono, texto, cuenta_externa, perfil=None):
                firmar_y_enviar(
                    api,
                    settings,
                    cuenta_externa,
                    {
                        "id": "wamid.numeros." + str(nuevo_id()),
                        "from": telefono,
                        "timestamp": str(int(ahora().timestamp())),
                        "type": "text",
                        "text": {"body": texto},
                    },
                    perfil,
                )

            def boton(telefono, boton_id, cuenta_externa):
                firmar_y_enviar(
                    api,
                    settings,
                    cuenta_externa,
                    {
                        "id": "wamid.numeros." + str(nuevo_id()),
                        "from": telefono,
                        "timestamp": str(int(ahora().timestamp())),
                        "type": "interactive",
                        "interactive": {
                            "type": "button_reply",
                            "button_reply": {"id": boton_id, "title": "Botón"},
                        },
                    },
                )

            def aviso(datos, esperado=200):
                """Un aviso de Meta firmado con el secreto de ensayo."""
                crudo = json.dumps(datos).encode()
                firma = hmac.new(settings.meta_app_secret.get_secret_value().encode(), crudo, hashlib.sha256)
                respuesta = api.post(
                    "/webhooks/whatsapp",
                    content=crudo,
                    headers={"X-Hub-Signature-256": "sha256=" + firma.hexdigest()},
                )
                assert respuesta.status_code == esperado, (respuesta.status_code, respuesta.text)
                return respuesta

            def respuestas(telefono, cuenta_externa=None, desde=0):
                """Lo que salió para esa persona (por ese número) desde la marca `desde` de las salidas."""
                return [
                    s
                    for s in canal.salidas[desde:]
                    if s["interlocutor"] == telefono and cuenta_externa in (None, s["cuenta_externa"])
                ]

            async with ClienteCRM(
                base, SecretStr(TOKEN_NUMEROS), frozenset({renaser, kelin_id}), permitir_http_local=True
            ) as crm:
                herramientas = HerramientasNegocio(store, crm)
                turnos = Turnos(store, Coordinador(settings), herramientas)
                atribuciones = Atribuciones(store, crm)
                conocimiento = ConocimientoCRM(store, crm, [renaser])

                async def correr():
                    for _ in range(40):
                        ocupado = await turnos.una_vez()
                        ocupado = await atribuciones.una_vez() or ocupado
                        ocupado = await herramientas.una_vez() or ocupado
                        ocupado = await asyncio.to_thread(herramientas.notificar_una_vez) or ocupado
                        while envios.una_vez():
                            ocupado = True
                        if not ocupado:
                            break

                async def publicar():
                    conocimiento.proxima = 0.0
                    await conocimiento.una_vez()

                async def decir_y_correr(telefono, texto, cuenta_externa, perfil=None):
                    decir(telefono, texto, cuenta_externa, perfil)
                    await correr()

                await publicar()
                with store.conexion() as con:
                    pub = con.execute(
                        "SELECT contenido FROM publicacion WHERE entidad_externa=%s",
                        (f"evento:{evento_kelin}",),
                    ).fetchone()
                assert pub, "el feed del CRM no publicó el evento de Kelin"
                numeros_pub = pub["contenido"]["facts"]["numeros"]
                assert [n["numero"] for n in numeros_pub] == [VISIBLE_KELIN], numeros_pub

                # --- Spec 030: archivar el evento lo retira del feed (el bot deja de ofrecerlo) y restaurarlo lo devuelve.
                def retirada_de(evento):
                    with store.conexion() as con:
                        fila = con.execute(
                            "SELECT retirada FROM publicacion WHERE entidad_externa=%s ORDER BY revision DESC LIMIT 1",
                            (f"evento:{evento}",),
                        ).fetchone()
                    return fila["retirada"]

                archivado = httpx.post(base + f"/api/admin/eventos/{evento_kelin}/archivar")
                assert archivado.status_code == 200 and archivado.json()["archivado"] is True, archivado.text
                await publicar()
                assert retirada_de(evento_kelin) is True, "un evento archivado debe salir retirado del feed"
                restaurado = httpx.post(base + f"/api/admin/eventos/{evento_kelin}/restaurar")
                assert restaurado.status_code == 200 and restaurado.json()["archivado"] is False, (
                    restaurado.text
                )
                await publicar()
                assert retirada_de(evento_kelin) is False, "restaurarlo vuelve a publicarlo"
                aprobado(
                    "Spec 030: archivar el evento lo retira del feed del bot y restaurarlo lo vuelve a publicar"
                )

                # --- AC-14 / estado: mientras no esté ACTIVO el número guarda lo que llega pero no contesta.
                decir(tel[12], "Hola", PNID_KELIN)
                await correr()
                assert not respuestas(tel[12]), "un número POR_CONECTAR no debe contestar"
                revision = api.post(f"/v1/numeros/{kelin_id}/comprobar", headers=consola)
                assert revision.status_code == 200 and revision.json()["listo"] is True, revision.text
                claves = {p["clave"]: p["ok"] for p in revision.json()["puntos"]}
                assert (
                    claves["token"]
                    and claves["app_suscrita"]
                    and claves["conectado"]
                    and claves["ultimo_aviso"]
                )
                assert not claves["plantillas"], "aún no hay plantillas aprobadas en la cuenta de Kelin"
                estado_kelin = api.get("/v1/numeros", headers=consola).json()["items"]
                assert {n["nombre"]: n["estado"] for n in estado_kelin} == {
                    "Renaser": "ACTIVO",
                    "Kelin Merma": "ACTIVO",
                }
                aprobado(
                    "AC-14 comprobar: POR_CONECTAR no contesta; con token, app y conexión en verde pasa a ACTIVO; "
                    "sin plantillas el punto sale en rojo"
                )

                # Las plantillas que Meta aprobaría: las cuatro en la cuenta de Renaser; en la de Kelin, todas menos
                # `ubicacion_evento` (AC-06).
                variables = {
                    "entrada_dia": 3,
                    "recordatorio_evento": 4,
                    "ubicacion_evento": 2,
                    "encuesta_post_evento": 2,
                }
                with store.conexion() as con:
                    for cuenta_p, nombres_p in (
                        (renaser, list(variables)),
                        (kelin_id, [n for n in variables if n != "ubicacion_evento"]),
                    ):
                        for nombre_p in nombres_p:
                            con.execute(
                                """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
                                variables,fuente,valid_until) VALUES(%s,%s,%s,%s,'es','APROBADA','TRAMITE',%s,
                                'ensayo',now()+interval '30 days')""",
                                (
                                    nuevo_id(),
                                    AMBITO_NUMEROS,
                                    cuenta_p,
                                    nombre_p,
                                    [str(i) for i in range(1, variables[nombre_p] + 1)],
                                ),
                            )

                # --- AC-01: cada menú lista solo su evento.
                for persona, cuenta_externa, si, no in (
                    (tel[1], PNID_KELIN, "Retiro de finanzas de Kelin", "Taller gratuito de Renaser"),
                    (tel[2], PNID_RENASER, "Taller gratuito de Renaser", "Retiro de finanzas de Kelin"),
                ):
                    decir(persona, "Hola", cuenta_externa)
                    boton(persona, "menu:eventos", cuenta_externa)
                    await correr()
                    lista = " ".join(texto_de(s["contenido"]) for s in respuestas(persona, cuenta_externa))
                    assert si in lista and no not in lista, lista
                    assert "Encuentro de los dos" in lista, "el evento en los dos números sale en ambos"
                    assert {s["cuenta_externa"] for s in respuestas(persona)} == {cuenta_externa}
                aprobado(
                    "AC-01 «hola» a cada número: el menú de Kelin lista su evento de pago y el de Renaser, el "
                    "gratuito; ninguno nombra el del otro; el compartido sale en los dos"
                )

                # --- AC-04: el código de una campaña de Renaser en el número de Kelin redirige, sin datos.
                antes = len(canal.salidas)
                decir(tel[3], f"Hola, quiero ir al taller (c:{cod_gratis})", PNID_KELIN)
                await correr()
                cuerpo = " ".join(texto_de(s["contenido"]) for s in respuestas(tel[3], desde=antes))
                assert f"https://wa.me/{VISIBLE_RENASER}?text=" in cuerpo and cod_gratis in cuerpo, cuerpo
                for dato in ("Taller gratuito", "gratis", "S/", "fecha", "Arequipa"):
                    assert dato.lower() not in cuerpo.lower().replace("renaser", ""), (dato, cuerpo)
                assert {s["cuenta_externa"] for s in respuestas(tel[3], desde=antes)} == {PNID_KELIN}
                aprobado(
                    "AC-04 el código de Renaser en el número de Kelin: solo el enlace wa.me al número de Renaser "
                    "con el código, sin un dato del evento"
                )

                # --- AC-03: el código de Kelin en su número, inscripción, pago y pase desde su número.
                antes = len(canal.salidas)
                decir(tel[4], f"Hola, quiero ir al retiro (c:{cod_kelin})", PNID_KELIN, "Ana de Kelin")
                await correr()
                ofrecido = " ".join(texto_de(s["contenido"]) for s in respuestas(tel[4], desde=antes))
                assert ofrecido and "wa.me" not in ofrecido, ofrecido
                with store.conexion() as con:
                    atribucion = con.execute(
                        """SELECT a.codigo FROM atribucion_campana a JOIN conversacion c ON c.id=a.conversacion_id
                        JOIN identidad_canal i ON i.id=c.identidad_id WHERE i.interlocutor=%s""",
                        (tel[4],),
                    ).fetchall()
                assert [a["codigo"] for a in atribucion] == [cod_kelin], atribucion
                resultados.append(
                    {
                        "caso": "AC-03 (parte 1) el código de Kelin en su número: atribución y oferta de su evento",
                        "estado": "APROBADO",
                        "respuesta": ofrecido[:200],
                    }
                )

                # --- AC-03 (parte 2): inscripción y pago por el número de Kelin; el pase sale de su cuenta.
                identidad, registro, inscripcion = await inscribir_completo(
                    crm, kelin_id, evento_kelin, dia_kelin, tel[4], "Ana de Kelin"
                )
                assert inscripcion.reason == "pago_pendiente" and inscripcion.instruccion_pago, inscripcion
                with psycopg.connect(DB) as con:
                    cuenta_guardada = con.execute(
                        "SELECT cuenta_whatsapp_id FROM crm.asistente WHERE id=%s", (registro,)
                    ).fetchone()[0]
                assert cuenta_guardada == kelin_id, cuenta_guardada
                codigo_pago = inscripcion.instruccion_pago.codigo
                pago = httpx.post(base + f"/api/admin/simulador-pagos/{codigo_pago}/pagar")
                assert pago.text == "PROCESADO", pago.text
                await salir_del_crm(correr, registro)
                de_kelin = respuestas(tel[4], desde=antes)
                plantillas_de_kelin = {
                    texto_de(s["contenido"]): s for s in de_kelin if s["contenido"].get("type") == "template"
                }
                pase = plantillas_de_kelin.get("plantilla:entrada_dia")
                assert pase and pase["cuenta_externa"] == PNID_KELIN and pase["token"], de_kelin
                assert pase["contenido"]["header_image"] and pase["contenido"]["quick_replies"], pase
                assert not [s for s in respuestas(tel[4]) if s["cuenta_externa"] == PNID_RENASER]
                aprobado(
                    "AC-03 inscripción y pago por el número de Kelin: el pase (plantilla con QR) sale por su "
                    "cuenta y con su token, y nada sale por el número de Renaser"
                )

                # --- AC-05: cada recordatorio sale por la cuenta de su inscripción.
                assert {"plantilla:recordatorio_evento", "plantilla:encuesta_post_evento"} <= set(
                    plantillas_de_kelin
                )
                assert {s["cuenta_externa"] for s in plantillas_de_kelin.values()} == {PNID_KELIN}
                await decir_y_correr(tel[5], f"Hola (c:{cod_gratis})", PNID_RENASER)
                registro_r = await inscribir_y_confirmar(
                    crm, renaser, evento_gratis, dia_gratis, tel[5], "Rosa de Renaser", True
                )
                await salir_del_crm(correr, registro_r)
                # El despachador puede tardar: se espera por condición (tope de 30 s), corriéndolo en cada vuelta.
                limite = time.monotonic() + 30
                while True:
                    de_renaser = [s for s in respuestas(tel[5]) if s["contenido"].get("type") == "template"]
                    nombres = {texto_de(s["contenido"]) for s in de_renaser}
                    if {"plantilla:recordatorio_evento", "plantilla:ubicacion_evento"} <= nombres:
                        break
                    if time.monotonic() > limite:
                        break
                    await correr()
                    await asyncio.sleep(0.5)
                assert {
                    "plantilla:recordatorio_evento",
                    "plantilla:ubicacion_evento",
                } <= nombres, (nombres, agenda_de(registro_r))
                assert {(s["cuenta_externa"], s["token"]) for s in de_renaser} == {(PNID_RENASER, None)}, (
                    de_renaser
                )
                aprobado(
                    "AC-05 los recordatorios del evento gratuito de Renaser salen por el principal (con el "
                    "token global) y los de Kelin por la cuenta de Kelin",
                    renaser=sorted(nombres),
                    kelin=sorted(plantillas_de_kelin),
                )

                # --- AC-06: la plantilla que solo existe en la cuenta de Renaser no sale por el número de Kelin.
                assert "plantilla:ubicacion_evento" not in plantillas_de_kelin, (
                    "salió una plantilla que Kelin no tiene"
                )
                with store.conexion() as con:
                    rechazo = con.execute(
                        """SELECT e.estado, e.motivo FROM envio e JOIN conversacion c ON c.id=e.conversacion_id
                        JOIN identidad_canal i ON i.id=c.identidad_id WHERE i.interlocutor=%s
                        AND e.contenido->>'name'='ubicacion_evento'""",
                        (tel[4],),
                    ).fetchall()
                with psycopg.connect(DB) as con:
                    en_crm = con.execute(
                        "SELECT estado, motivo FROM crm.envio_programado WHERE asistente_id=%s AND plantilla='ubicacion_evento'",
                        (registro,),
                    ).fetchall()
                assert en_crm and en_crm[0][0] != "ENVIADO" and en_crm[0][1], en_crm
                assert all(r["estado"] == "RECHAZADO" for r in rechazo), rechazo
                aprobado(
                    "AC-06 la plantilla que Kelin no tiene no sale por ningún número: el CRM la deja con su "
                    "motivo",
                    crm=[list(f) for f in en_crm],
                    bot=[dict(r) for r in rechazo],
                )

                # --- AC-13: un evento en los dos números: inscripción por uno, «Reenviar mi QR» por el otro.
                registro_d = await inscribir_y_confirmar(
                    crm, kelin_id, evento_ambos, dia_ambos, tel[6], "Dani Doble", True
                )
                antes_d = len(canal.salidas)
                boton(tel[6], f"qr:{registro_d}:{dia_ambos}", PNID_RENASER)
                await correr()
                por_renaser = respuestas(tel[6], PNID_RENASER, desde=antes_d)
                assert any(s["contenido"].get("type") == "image" for s in por_renaser), por_renaser
                with psycopg.connect(DB) as con:
                    inscripciones = con.execute(
                        "SELECT count(*) FROM crm.asistente WHERE evento_id=%s AND telefono_normalizado=%s",
                        (evento_ambos, "+" + tel[6]),
                    ).fetchone()[0]
                    cuenta_d = con.execute(
                        "SELECT cuenta_whatsapp_id FROM crm.asistente WHERE id=%s", (registro_d,)
                    ).fetchone()[0]
                assert inscripciones == 1 and entradas_de(registro_d) == 1 and cuenta_d == kelin_id
                await salir_del_crm(correr, registro_d)
                recordatorios = [s for s in respuestas(tel[6]) if s["contenido"].get("type") == "template"]
                assert recordatorios and {s["cuenta_externa"] for s in recordatorios} == {PNID_KELIN}, (
                    recordatorios
                )
                aprobado(
                    "AC-13 evento en los dos números: una sola inscripción y un solo pase; por el otro número "
                    "el botón del QR devuelve el mismo pase; los recordatorios solo salen por donde se inscribió"
                )

                # --- AC-02: Kelin con propósito MARCA responde con su guía, sin eventos ni precios de Renaser.
                # Desde la spec 038, MARCA es sinónimo de VENTAS y el bot lo devuelve así.
                lista = httpx.get(base + "/api/admin/numeros-whatsapp").json()
                ficha = next(n for n in lista if n["id"] == str(kelin_id))
                sin_guia = httpx.patch(
                    base + f"/api/admin/numeros-whatsapp/{kelin_id}",
                    json={"proposito": "MARCA"},
                    headers={"If-Match": str(ficha["revision"])},
                )
                assert sin_guia.status_code == 422 and sin_guia.json()["code"] == "proposito_sin_guia", (
                    sin_guia.text
                )
                con_guia = httpx.patch(
                    base + f"/api/admin/numeros-whatsapp/{kelin_id}",
                    json={"proposito": "MARCA", "guia": GUIA_KELIN},
                    headers={"If-Match": str(ficha["revision"])},
                )
                assert con_guia.status_code == 200 and con_guia.json()["proposito"] == "VENTAS", con_guia.text
                antes_m = len(canal.salidas)
                await decir_y_correr(tel[7], "Hola", PNID_KELIN)
                await decir_y_correr(tel[7], "Quiero información general sobre quiénes son", PNID_KELIN)
                textos_m = [texto_de(s["contenido"]) for s in respuestas(tel[7], desde=antes_m)]
                assert "Cuéntame qué necesitas" in textos_m[0], textos_m
                assert GUIA_KELIN in textos_m[-1], textos_m
                await decir_y_correr(tel[7], "¿Cuánto cuesta el taller de Renaser?", PNID_KELIN)
                ultimo_m = texto_de(respuestas(tel[7], desde=antes_m)[-1]["contenido"])
                for dato in ("Taller gratuito", "S/", "Retiro de finanzas", "wa.me"):
                    assert dato not in ultimo_m, (dato, ultimo_m)
                aprobado(
                    "AC-02 número MARCA: sin guía no se puede activar; con ella saluda y responde la guía, y "
                    "una pregunta por Renaser no nombra eventos ni precios (la elección de la guía con el "
                    "modelo real se mide en evals/escenarios-numeros.json)",
                    ultimo=ultimo_m[:120],
                )

                # --- AC-15: el dueño escribe desde su celular: el eco se marca, el bot calla y «Devolver» lo reactiva.
                await decir_y_correr(tel[8], "Hola", PNID_KELIN)
                aviso(aviso_eco(PNID_KELIN, tel[8], "Hola, soy Kelin, te atiendo yo por aquí"))
                chats = httpx.get(base + "/api/bandeja/conversaciones", params={"search": tel[8], "limit": 5})
                assert chats.status_code == 200, chats.text
                chat = chats.json()["items"][0]
                chat_id = chat["conversation_id"]
                mensajes = httpx.get(base + f"/api/bandeja/conversaciones/{chat_id}/mensajes").json()
                ecos = [m for m in mensajes["items"] if m.get("eco")]
                assert ecos and "te atiendo yo" in json.dumps(ecos[0]["content"], ensure_ascii=False), (
                    mensajes
                )
                antes_e = len(canal.salidas)
                await decir_y_correr(tel[8], "¿Me ayudas con una duda?", PNID_KELIN)
                assert not respuestas(tel[8], desde=antes_e), "el bot contestó con el dueño en el chat"
                with store.conexion() as con:
                    pausa = con.execute(
                        """SELECT celular_hasta FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
                        WHERE i.interlocutor=%s""",
                        (tel[8],),
                    ).fetchone()["celular_hasta"]
                assert pausa - ahora() > timedelta(hours=11), pausa
                chat = httpx.get(
                    base + "/api/bandeja/conversaciones", params={"search": tel[8], "limit": 5}
                ).json()["items"][0]
                devuelto = httpx.post(
                    base + f"/api/bandeja/conversaciones/{chat_id}/atencion",
                    json={"expected_revision": chat["revision"], "action": "DEVOLVER"},
                    headers={"Idempotency-Key": str(nuevo_id())},
                )
                assert devuelto.status_code == 200, devuelto.text
                await decir_y_correr(tel[8], "Hola otra vez", PNID_KELIN)
                assert respuestas(tel[8], desde=antes_e), "tras «Devolver al bot» el bot debe contestar"
                aprobado(
                    "AC-15 eco firmado de Kelin: aparece en la Bandeja como eco, el bot calla 12 h y «Devolver "
                    "al bot» lo reactiva"
                )

                # --- AC-16: Meta desconecta y reconecta la cuenta de WhatsApp de Kelin.
                def estado_de_kelin():
                    return next(
                        n["estado"]
                        for n in api.get("/v1/numeros", headers=consola).json()["items"]
                        if n["id"] == str(kelin_id)
                    )

                aviso(aviso_cuenta("ACCOUNT_OFFBOARDED"))
                assert estado_de_kelin() == "DESCONECTADO"
                en_crm_n = next(
                    n
                    for n in httpx.get(base + "/api/admin/numeros-whatsapp").json()
                    if n["id"] == str(kelin_id)
                )
                assert en_crm_n["estado"] == "DESCONECTADO", en_crm_n
                antes_o = len(canal.salidas)
                await decir_y_correr(tel[9], "Hola", PNID_KELIN)
                assert not respuestas(tel[9], desde=antes_o), "un número desconectado no contesta"
                aviso(aviso_cuenta("ACCOUNT_RECONNECTED"))
                assert estado_de_kelin() == "ACTIVO"
                await decir_y_correr(tel[9], "Hola de nuevo", PNID_KELIN)
                assert respuestas(tel[9], desde=antes_o), "reconectado, el número vuelve a contestar"
                aprobado(
                    "AC-16 account_update OFFBOARDED deja el número DESCONECTADO (sin contestar, visible en el "
                    "CRM) y RECONNECTED lo vuelve a ACTIVO"
                )

                # --- AC-07: firma inválida o número sin alta: se rechaza y no se guarda nada.
                def mensajes_guardados():
                    with store.conexion() as con:
                        return con.execute("SELECT count(*) AS n FROM mensaje").fetchone()["n"]

                guardados = mensajes_guardados()
                cuerpo = json.dumps(
                    {
                        "object": "whatsapp_business_account",
                        "entry": [
                            {
                                "changes": [
                                    {
                                        "field": "messages",
                                        "value": {
                                            "metadata": {"phone_number_id": PNID_KELIN},
                                            "messages": [
                                                {
                                                    "id": "wamid.firma-mala",
                                                    "from": tel[10],
                                                    "timestamp": "1",
                                                    "type": "text",
                                                    "text": {"body": "hola"},
                                                }
                                            ],
                                        },
                                    }
                                ]
                            }
                        ],
                    }
                ).encode()
                mala = api.post(
                    "/webhooks/whatsapp",
                    content=cuerpo,
                    headers={"X-Hub-Signature-256": "sha256=" + "0" * 64},
                )
                assert mala.status_code == 401, mala.text
                sin_firma = api.post("/webhooks/whatsapp", content=cuerpo)
                assert sin_firma.status_code == 401, sin_firma.text
                ajeno = json.loads(cuerpo)
                ajeno["entry"][0]["changes"][0]["value"]["metadata"]["phone_number_id"] = "99999"
                respuesta_ajena = aviso(ajeno, esperado=403)
                assert respuesta_ajena.status_code == 403
                assert mensajes_guardados() == guardados, "se guardó algo de un aviso rechazado"
                aprobado(
                    "AC-07 firma inválida o ausente: 401; número sin alta con firma válida: 403; no se guardó nada"
                )

                api.close()
                return resultados
    finally:
        if servidor:
            servidor.should_exit = True
        if proceso and proceso.poll() is None:
            proceso.terminate()
            try:
                proceso.wait(timeout=10)
            except subprocess.TimeoutExpired:
                proceso.kill()
                proceso.wait(timeout=5)
        store.cerrar()
        with psycopg.connect(BOT_DB, autocommit=True) as con:
            con.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(settings.database_schema)))


AMBITO_INTERES = "renaser-interesados-ficticio"
TOKEN_INTERES = "credencial-ficticia-interesados-http"
TOKEN_CONSOLA_INTERES = "consola-ficticia-interesados-http"
PNID_INT_RENASER, PNID_INT_KELIN = "88210", "88220"
TEXTO_LANDING = (
    "Autorizo a RENASER a escribirme por WhatsApp y correo sobre estas sesiones: mi entrada, los "
    "recordatorios y ayuda para completar mi inscripción. Puedo pedir la baja en cualquier momento "
    "respondiendo BAJA."
)


async def probar_interesados(salida):
    """Quien dejó sus datos en la landing y no se registró (spec 026), de punta a punta y por HTTP real.

    La landing no se toca: se simula llamando a `PUT/DELETE /api/interesados` del CRM (el JAR) como lo hará su
    equipo. El bot es real (la API de FastAPI en un hilo, canal falso y registro de Meta falso) y el CRM le pide
    los mensajes por `POST /v1/interes`. Dos números, «Renaser» (principal) y «Kelin Merma»; cuatro eventos:
    uno de pago y dos gratuitos de Renaser, y uno de pago de Kelin. Los toques de botón son webhooks firmados.

    Límites: el plazo mínimo del CRM es de 10 minutos, así que «el plazo acelerado» se logra atrasando la
    `ultima_actividad` del interesado en la base (el programador corre cada segundo); las plantillas se aprueban
    en la base del bot porque no hay Meta real; la inscripción y el pago posteriores al «Sí» se hacen por la API de
    operaciones, como en el modo `numeros` (el recorrido por chat tiene sus propias pruebas).
    """
    sufijo = str(secrets.randbelow(10**5)).zfill(5)
    tel = {n: f"519{sufijo}0{n:02d}" for n in range(0, 18)}
    renaser = nuevo_id()
    nombres = {
        "pago": "Taller de pago de Renaser",
        "uno": "Taller gratuito uno",
        "dos": "Taller gratuito dos",
        "kelin": "Retiro de finanzas de Kelin",
    }
    ev = {k: nuevo_id() for k in nombres}
    dia = {k: nuevo_id() for k in nombres}
    camp = {k: nuevo_id() for k in nombres}
    cod = {k: "".join(secrets.choice("23456789abcdefghjkmnpqrstvwxyz") for _ in range(8)) for k in nombres}
    slug = {k: "bienvenida-" + str(ev[k]) for k in nombres}
    fecha_dia = (datetime.now() + timedelta(days=3)).date()
    puerto_bot, puerto = puerto_libre(), puerto_libre()
    base_bot, base = f"http://127.0.0.1:{puerto_bot}", f"http://127.0.0.1:{puerto}"
    settings = Settings(
        _env_file=None,
        environment="test",
        database_url=SecretStr(BOT_DB),
        database_schema="http_interes_" + nuevo_id().hex,
        burst_seconds=0,
        channel_mode="fake",
        crm_base_url=base,
        crm_token=SecretStr(TOKEN_INTERES),
        crm_cuentas=frozenset({renaser}),
        crm_permitir_http_local=True,
        consola_token=SecretStr(TOKEN_CONSOLA_INTERES),
        clave_tokens=SecretStr(base64.b64encode(os.urandom(32)).decode()),
    )
    aplicar(settings)
    store = Almacen(settings)
    store.abrir()
    servidor, proceso, resultados = None, None, []

    def aprobado(caso, **extra):
        resultados.append({"caso": caso, "estado": "APROBADO", **extra})

    try:
        with store.conexion() as con:
            con.execute(
                """INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase,principal,nombre,numero_visible)
                VALUES(%s,%s,%s,'NUEVO',true,'Renaser',%s)""",
                (renaser, AMBITO_INTERES, PNID_INT_RENASER, VISIBLE_RENASER),
            )
            con.execute(
                CALENDARIO_ABIERTO,
                (renaser,),
            )
        app = crear_app(settings, store)
        servidor = uvicorn.Server(uvicorn.Config(app, host="127.0.0.1", port=puerto_bot, log_level="warning"))
        threading.Thread(target=servidor.run, daemon=True).start()
        assert esperar(lambda: responde(base_bot + "/health/live"), 20), "API del bot no inició"
        assert aprovisionar(store, settings), "no quedó lista la consola del equipo"
        api = httpx.Client(base_url=base_bot, timeout=30)
        consola = {"Authorization": "Bearer " + TOKEN_CONSOLA_INTERES}

        app.state.registro.numeros[WABA_KELIN] = [
            {
                "id": PNID_INT_KELIN,
                "display_phone_number": "+51 969 485 100",
                "verified_name": "Kelin Merma",
                "is_on_biz_app": True,
                "platform_type": "CLOUD_API",
                "quality_rating": "GREEN",
                "status": "CONNECTED",
            }
        ]
        alta = api.post(
            "/v1/numeros/conectar",
            json={"code": "code-valido-de-ensayo", "waba_id": WABA_KELIN, "phone_number_id": PNID_INT_KELIN},
            headers=consola | {"Idempotency-Key": "k-kelin-interes"},
        )
        assert alta.status_code == 201, alta.text
        kelin_id = UUID(alta.json()["id"])
        with store.conexion() as con:
            con.execute(
                CALENDARIO_ABIERTO,
                (kelin_id,),
            )

        permisos = [
            {
                "token_sha256": hashlib.sha256(TOKEN_INTERES.encode()).hexdigest(),
                "ambito": AMBITO_INTERES,
                "cuentas": [str(renaser), str(kelin_id)],
                "eventos": [str(e) for e in ev.values()],
                "scopes": [
                    "crm:knowledge:read",
                    "crm:identity",
                    "crm:operations",
                    "crm:operations:read",
                    "crm:records:read",
                    "crm:attendance:read",
                    "crm:tickets:read",
                    "crm:capture",
                    "crm:capture:read",
                ],
            }
        ]
        numeros_envio = [{"phone_number_id": PNID_INT_RENASER, "account_id": str(renaser), "fase": "NUEVO"}]
        extra = [
            "--renaser.gestion-eventos=true",
            f"--renaser.meta.phone-number-id={PNID_INT_RENASER}",
            "--renaser.conversacion.envios.habilitado=true",
            f"--renaser.conversacion.envios.ambito={AMBITO_INTERES}",
            "--renaser.conversacion.envios.numeros=" + json.dumps(numeros_envio),
            f"--renaser.conversacion.envios.base-url={base_bot}",
            f"--renaser.conversacion.envios.token={TOKEN_CONSOLA_INTERES}",
            "--renaser.conversacion.envios.permitir-http-local=true",
            f"--renaser.campanas.api-base=https://127.0.0.1:{puerto}",
            "--renaser.archivos.secreto=secreto-de-ensayo-de-enlaces",
            # El programador de interesados corre cada segundo; los límites son bajos para probar el 429.
            "--renaser.interesados.intervalo-ms=1000",
            "--renaser.interesados.plazo=10m",
            "--renaser.interesados.limite-ip=15",
            "--renaser.interesados.limite-celular=5",
        ]
        args = argumentos_crm(puerto, salida, permisos, envio_ms=400, inbox_ms=400, extra=extra)
        with (salida / "java-interesados.log").open("w") as log:
            proceso = subprocess.Popen(
                args,
                cwd=ROOT,
                stdout=log,
                stderr=subprocess.STDOUT,
                env={
                    "PATH": os.environ.get("PATH", "/usr/bin:/bin"),
                    "LANG": "C.UTF-8",
                    "TZ": "America/Lima",
                },
            )

            def crm_listo():
                if proceso.poll() is not None:
                    raise RuntimeError("Java de los interesados terminó antes de estar listo")
                return responde(base + "/actuator/health")

            assert esperar(crm_listo, 90, 0.4), "Java de los interesados no inició"
            activar = httpx.post(
                base + "/api/admin/cobros/cuentas",
                json={
                    "proveedor": "SIMULADOR",
                    "alias": "Cuenta de ensayo",
                    "referenciaCredenciales": SECRETO_SIMULADOR,
                },
            )
            assert activar.status_code in (201, 409), activar.text

            with psycopg.connect(DB) as con:
                for k in nombres:
                    pago = k in ("pago", "kelin")
                    crear_evento(con, ev[k], dia[k], nombres[k])
                    con.execute(
                        """INSERT INTO crm.campana (id, evento_id, dia_evento_id, nombre, codigo, estado,
                        ruta_activa, creado_por, creado_en, actualizado_en"""
                        + (", acceso, precio, moneda, modo_cobro)" if pago else ")")
                        + """ VALUES (%s,%s,%s,%s,%s,'ACTIVA',false,'ensayo',now(),now()"""
                        + (",'PAGO',30.00,'PEN','CRM')" if pago else ")"),
                        (camp[k], ev[k], dia[k], "Campaña " + nombres[k], cod[k]),
                    )
                    con.execute(
                        "INSERT INTO crm.campana_dia (campana_id, dia_evento_id) VALUES (%s,%s)",
                        (camp[k], dia[k]),
                    )
            guardado = httpx.put(
                base + f"/api/admin/eventos/{ev['kelin']}",
                json={"nombre": nombres["kelin"], "numeros": [str(kelin_id)]},
            )
            assert guardado.status_code == 200, guardado.text

            canal = CanalQueAnota()
            envios = Despachador(store, canal)

            def firmado(telefono, cuenta_externa, mensaje, perfil=None):
                firmar_y_enviar(
                    api,
                    settings,
                    cuenta_externa,
                    {
                        "id": "wamid.interes." + str(nuevo_id()),
                        "from": telefono,
                        "timestamp": str(int(ahora().timestamp())),
                        **mensaje,
                    },
                    perfil,
                )

            def decir(telefono, texto, cuenta_externa):
                firmado(telefono, cuenta_externa, {"type": "text", "text": {"body": texto}})

            def tocar_plantilla(telefono, payload, texto, cuenta_externa):
                """El toque de un botón de respuesta rápida de una plantilla (`type: button`)."""
                firmado(
                    telefono,
                    cuenta_externa,
                    {"type": "button", "button": {"payload": payload, "text": texto}},
                )

            def tocar_lista(telefono, fila, cuenta_externa):
                firmado(
                    telefono,
                    cuenta_externa,
                    {
                        "type": "interactive",
                        "interactive": {
                            "type": "list_reply",
                            "list_reply": {"id": fila["id"], "title": fila["title"]},
                        },
                    },
                )

            def tocar_boton(telefono, boton_id, texto, cuenta_externa):
                firmado(
                    telefono,
                    cuenta_externa,
                    {
                        "type": "interactive",
                        "interactive": {
                            "type": "button_reply",
                            "button_reply": {"id": boton_id, "title": texto},
                        },
                    },
                )

            def respuestas(telefono, cuenta_externa=None, desde=0):
                return [
                    s
                    for s in canal.salidas[desde:]
                    if s["interlocutor"] == telefono and cuenta_externa in (None, s["cuenta_externa"])
                ]

            def ofrecimientos(telefono, desde=0, cuenta_externa=None):
                """Plantillas de interés (`interes_evento*`) o mensajes con los botones `INTERES_SI` a esa persona."""
                salida_ = []
                for s in respuestas(telefono, cuenta_externa, desde):
                    c = s["contenido"]
                    botones = [b["id"] for b in c.get("buttons") or []] + list(c.get("quick_replies") or [])
                    if c.get("type") == "template" and c["name"].startswith("interes_evento"):
                        salida_.append(s)
                    elif any(b.startswith("INTERES_SI:") for b in botones):
                        salida_.append(s)
                return salida_

            def payload_de(s, prefijo):
                c = s["contenido"]
                ids = list(c.get("quick_replies") or []) + [b["id"] for b in c.get("buttons") or []]
                return next(i for i in ids if i.startswith(prefijo))

            def en_crm(sentencia, *params):
                with psycopg.connect(DB) as con:
                    return con.execute(sentencia, params).fetchall()

            def interesado(telefono, evento):
                filas = en_crm(
                    """SELECT estado, etapa, motivo, consentimiento_version, consentimiento_ip, origen, dia
                    FROM crm.interesado_landing WHERE telefono_normalizado=%s AND evento_id=%s""",
                    "+" + telefono,
                    ev[evento],
                )
                return (
                    dict(
                        zip(
                            ("estado", "etapa", "motivo", "version", "ip", "origen", "dia"),
                            filas[0],
                            strict=True,
                        )
                    )
                    if filas
                    else None
                )

            def mensajes_crm(telefono):
                filas = en_crm(
                    """SELECT estado, resultado, motivo, plantilla, respuesta, id FROM crm.interes_mensaje
                    WHERE telefono_normalizado=%s ORDER BY creado_en""",
                    "+" + telefono,
                )
                return [
                    dict(
                        zip(("estado", "resultado", "motivo", "plantilla", "respuesta", "id"), f, strict=True)
                    )
                    for f in filas
                ]

            def ip_de(telefono):
                return "198.51.100." + str(int(telefono[-2:]) + 1)

            def poner(
                telefono,
                evento,
                nombre,
                etapa,
                con_dia=None,
                clave=None,
                aceptado=True,
                version="2026-11-v1",
                numero=None,
            ):
                """La llamada que hará el equipo de la landing."""
                cuerpo = {
                    "eventoSlug": slug[evento],
                    "nombre": nombre,
                    "telefono": numero or "+" + telefono,
                    "etapa": etapa,
                    "consentimiento": {
                        "aceptado": aceptado,
                        "textoVersion": version,
                        "textoAceptado": TEXTO_LANDING,
                    },
                    "origen": {
                        "utm_source": "meta",
                        "utm_campaign": "ensayo-interes",
                        "campana": cod[evento],
                    },
                }
                if con_dia:
                    cuerpo["dia"] = con_dia.isoformat()
                if clave:
                    cuerpo["clave"] = clave
                return httpx.put(
                    base + "/api/interesados", json=cuerpo, headers={"X-Forwarded-For": ip_de(telefono)}
                )

            def atrasar(telefono, minutos=11):
                """Acelera el plazo: la última actividad de la persona (en todas sus filas) pasa a hace `minutos`."""
                with psycopg.connect(DB) as con:
                    con.execute(
                        """UPDATE crm.interesado_landing SET ultima_actividad = now() - make_interval(mins => %s)
                        WHERE telefono_normalizado=%s""",
                        (minutos, "+" + telefono),
                    )

            async with ClienteCRM(
                base, SecretStr(TOKEN_INTERES), frozenset({renaser, kelin_id}), permitir_http_local=True
            ) as crm:
                herramientas = HerramientasNegocio(store, crm)
                turnos = Turnos(store, Coordinador(settings), herramientas)
                atribuciones = Atribuciones(store, crm)
                respuestas_interes = InteresRespuestas(store, crm)
                conocimiento = ConocimientoCRM(store, crm, [renaser])

                async def correr():
                    for _ in range(40):
                        ocupado = await turnos.una_vez()
                        ocupado = await atribuciones.una_vez() or ocupado
                        ocupado = await respuestas_interes.una_vez() or ocupado
                        ocupado = await herramientas.una_vez() or ocupado
                        ocupado = await asyncio.to_thread(herramientas.notificar_una_vez) or ocupado
                        while envios.una_vez():
                            ocupado = True
                        if not ocupado:
                            break

                async def hasta(condicion, vueltas=30):
                    """Hace de worker del bot cada segundo hasta que se cumple la condición."""
                    for _ in range(vueltas):
                        await asyncio.sleep(1)
                        await correr()
                        if condicion():
                            return True
                    return False

                async def quieto(segundos=6):
                    """Deja correr al programador y al bot un rato (para comprobar que NO pasa nada)."""
                    for _ in range(segundos):
                        await asyncio.sleep(1)
                        await correr()

                async def decir_y_correr(telefono, texto, cuenta_externa):
                    decir(telefono, texto, cuenta_externa)
                    await correr()

                async def tocar_y_correr(telefono, accion):
                    accion()
                    await correr()

                await conocimiento.una_vez()
                # El número de Kelin recibe un primer aviso y se comprueba: queda ACTIVO.
                decir(tel[17], "Hola", PNID_INT_KELIN)
                await correr()
                revision = api.post(f"/v1/numeros/{kelin_id}/comprobar", headers=consola)
                assert revision.status_code == 200 and revision.json()["listo"] is True, revision.text

                variables_aprobadas = {
                    "entrada_dia": 3,
                    "recordatorio_evento": 4,
                    "ubicacion_evento": 2,
                    "encuesta_post_evento": 2,
                }

                def aprobar(cuenta_p, nombre_p, cantidad, finalidad):
                    with store.conexion() as con:
                        con.execute(
                            """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
                            variables,fuente,valid_until) VALUES(%s,%s,%s,%s,'es','APROBADA',%s,%s,
                            'ensayo',now()+interval '30 days')""",
                            (
                                nuevo_id(),
                                AMBITO_INTERES,
                                cuenta_p,
                                nombre_p,
                                finalidad,
                                [str(i) for i in range(1, cantidad + 1)],
                            ),
                        )

                for cuenta_p in (renaser, kelin_id):
                    for nombre_p, cantidad in variables_aprobadas.items():
                        aprobar(cuenta_p, nombre_p, cantidad, "TRAMITE")
                # Las dos de interés: en la cuenta de Renaser desde el inicio; en la de Kelin, más adelante (AC-14).
                aprobar(renaser, "interes_evento", 2, "CAMPANA")
                aprobar(renaser, "interes_evento_dia", 3, "CAMPANA")

                # --- AC-14 (primero, mientras Kelin no tiene las plantillas): no sale por otro número y queda el motivo.
                f = poner(tel[13], "kelin", "Karla", "DATOS")
                assert f.status_code == 202, f.text
                atrasar(tel[13])
                assert await hasta(
                    lambda: mensajes_crm(tel[13]) and mensajes_crm(tel[13])[0]["estado"] != "PENDIENTE"
                )
                m = mensajes_crm(tel[13])[0]
                assert m["estado"] == "RECHAZADO" and "Falta la plantilla en la cuenta de Kelin Merma" in (
                    m["motivo"] or ""
                ), m
                assert not respuestas(tel[13]), "no debe salir nada, ni por el otro número"
                assert "Falta la plantilla" in (interesado(tel[13], "kelin")["motivo"] or ""), interesado(
                    tel[13], "kelin"
                )
                aprobado(
                    "AC-14 (plantilla) el evento de Kelin sin la plantilla en la cuenta de Kelin: no sale por el "
                    "número de Renaser ni por ninguno y queda el motivo en el mensaje y en el interesado",
                    motivo=m["motivo"],
                )
                aprobar(kelin_id, "interes_evento", 2, "CAMPANA")
                aprobar(kelin_id, "interes_evento_dia", 3, "CAMPANA")

                # --- AC-14 (horario): fuera del horario de contacto se reprograma y sale al volver.
                hora = (datetime.now(ZoneInfo("America/Lima")).hour + 6) % 24
                with store.conexion() as con:
                    con.execute(
                        "UPDATE calendario_contacto SET hora_inicio=%s,hora_fin=%s WHERE cuenta_id=%s",
                        (f"{hora:02d}:00", f"{hora:02d}:30", renaser),
                    )
                assert poner(tel[14], "uno", "Hilda", "DATOS").status_code == 202
                atrasar(tel[14])
                assert await hasta(
                    lambda: (
                        mensajes_crm(tel[14])
                        and (mensajes_crm(tel[14])[0]["motivo"] or "").startswith("calendario_")
                    )
                )
                m = mensajes_crm(tel[14])[0]
                assert m["estado"] == "PENDIENTE" and not ofrecimientos(tel[14]), (m, respuestas(tel[14]))
                with store.conexion() as con:
                    con.execute(
                        "UPDATE calendario_contacto SET hora_inicio='00:00',hora_fin='23:59' WHERE cuenta_id=%s",
                        (renaser,),
                    )
                with psycopg.connect(DB) as con:
                    con.execute(
                        "UPDATE crm.interes_mensaje SET proximo_intento_en=now() WHERE telefono_normalizado=%s",
                        ("+" + tel[14],),
                    )
                assert await hasta(lambda: len(ofrecimientos(tel[14])) == 1), mensajes_crm(tel[14])
                assert mensajes_crm(tel[14])[0]["estado"] == "ENVIADO"
                aprobado(
                    "AC-14 (horario) fuera del horario de contacto el mensaje queda PENDIENTE con el motivo "
                    "calendario_*; al volver el horario sale, una sola vez",
                    motivo=m["motivo"],
                )

                # --- AC-01 / AC-02 / T014: la landing por HTTP (DATOS, DIA, sin casilla, retiro).
                t0 = tel[0]
                r1 = poner(t0, "uno", "Luz Landing", "DATOS")
                assert r1.status_code == 202 and r1.json()["clave"], r1.text
                clave0 = r1.json()["clave"]
                i = interesado(t0, "uno")
                assert (i["estado"], i["etapa"], i["version"], i["origen"]) == (
                    "ESPERANDO",
                    "DATOS",
                    "2026-11-v1",
                    "LANDING",
                ), i
                assert i["ip"] == ip_de(t0), i
                r2 = poner(t0, "uno", "Luz Landing", "DIA", fecha_dia, clave0)
                assert r2.status_code == 202 and r2.json()["clave"] == clave0, r2.text
                i = interesado(t0, "uno")
                assert (i["etapa"], str(i["dia"])) == ("DIA", str(fecha_dia)), i
                assert poner(t0, "uno", "Luz Landing", "DATOS", clave=clave0).status_code == 202
                assert interesado(t0, "uno")["etapa"] == "DIA", "la etapa nunca baja"
                assert (
                    (
                        en_crm(
                            "SELECT count(*) FROM crm.interesado_landing WHERE telefono_normalizado=%s",
                            "+" + t0,
                        )[0][0]
                    )
                    == 1
                )
                aprobado(
                    "AC-01 PUT con nombre, celular y casilla: DATOS con consentimiento 2026-11-v1, origen LANDING y "
                    "la IP de la petición; con el día pasa a DIA y la etapa nunca baja; una sola fila por celular y evento"
                )
                antes_filas = en_crm("SELECT count(*) FROM crm.interesado_landing")[0][0]
                sin_casilla = poner(tel[1], "uno", "Sin Casilla", "DATOS", aceptado=False)
                version_vieja = poner(tel[1], "uno", "Versión Vieja", "DATOS", version="2026-09-v1")
                celular_malo = poner(tel[1], "uno", "Celular Malo", "DATOS", numero="12345")
                sin_dia = poner(tel[1], "uno", "Sin Día", "DIA")
                assert (
                    sin_casilla.status_code == 422
                    and sin_casilla.json()["code"] == "consentimiento_requerido"
                ), sin_casilla.text
                assert (
                    version_vieja.status_code == 422
                    and version_vieja.json()["code"] == "consentimiento_requerido"
                )
                assert (
                    celular_malo.status_code == 422 and celular_malo.json()["code"] == "telefono_invalido"
                ), celular_malo.text
                assert sin_dia.status_code == 422, sin_dia.text
                assert en_crm("SELECT count(*) FROM crm.interesado_landing")[0][0] == antes_filas, (
                    "se guardó algo rechazado"
                )
                borrado = httpx.delete(
                    base + f"/api/interesados/{clave0}", headers={"X-Forwarded-For": ip_de(t0)}
                )
                assert borrado.status_code == 204, borrado.text
                assert interesado(t0, "uno")["estado"] == "RETIRADO"
                aprobado(
                    "AC-02 sin casilla, con una versión vieja del texto, con celular inválido o DIA sin día: 422 y no "
                    "se guarda nada; DELETE con la clave retira todo lo suyo (RETIRADO)"
                )

                # --- AC-03: un evento de pago en DATOS: plantilla con su nombre, «Sí», inscripción, pago y pase.
                t = tel[1]
                assert poner(t, "pago", "Ana", "DATOS").status_code == 202
                atrasar(t)
                assert await hasta(lambda: len(ofrecimientos(t)) == 1), mensajes_crm(t)
                oferta = ofrecimientos(t)[0]
                c = oferta["contenido"]
                assert oferta["cuenta_externa"] == PNID_INT_RENASER and c["type"] == "template", oferta
                assert c["name"] == "interes_evento" and c["variables"]["1"] == "Ana", c
                assert c["variables"]["2"] == nombres["pago"], c
                assert (
                    mensajes_crm(t)[0]["estado"] == "ENVIADO"
                    and interesado(t, "pago")["estado"] == "OFRECIDO"
                )
                antes = len(canal.salidas)
                tocar_plantilla(t, payload_de(oferta, "INTERES_SI:"), "Sí, inscribirme", PNID_INT_RENASER)
                await correr()
                saludo = texto_de(respuestas(t, desde=antes)[-1]["contenido"])
                assert saludo.startswith("¡Genial, Ana!"), saludo
                with store.conexion() as con:
                    atribucion = con.execute(
                        """SELECT a.codigo FROM atribucion_campana a JOIN conversacion c ON c.id=a.conversacion_id
                        JOIN identidad_canal i ON i.id=c.identidad_id WHERE i.interlocutor=%s""",
                        (t,),
                    ).fetchall()
                assert [a["codigo"] for a in atribucion] == [cod["pago"]], atribucion
                assert await hasta(lambda: mensajes_crm(t)[0]["respuesta"] == "SI"), mensajes_crm(t)
                identidad, registro, inscripcion = await inscribir_completo(
                    crm, renaser, ev["pago"], dia["pago"], t, "Ana"
                )
                assert inscripcion.reason == "pago_pendiente" and inscripcion.instruccion_pago, inscripcion
                pago_http = httpx.post(
                    base + f"/api/admin/simulador-pagos/{inscripcion.instruccion_pago.codigo}/pagar"
                )
                assert pago_http.text == "PROCESADO", pago_http.text
                await salir_del_crm(correr, registro)
                pases = [s for s in respuestas(t) if texto_de(s["contenido"]) == "plantilla:entrada_dia"]
                assert pases and pases[0]["cuenta_externa"] == PNID_INT_RENASER, respuestas(t)
                assert interesado(t, "pago")["estado"] == "INSCRITO", interesado(t, "pago")
                aprobado(
                    "AC-03 evento de pago en DATOS, 11 min de plazo: llega interes_evento con el nombre y el evento por "
                    "el número del evento; «Sí, inscribirme» saluda por el nombre y atribuye la campaña; el CRM recibe "
                    "el SI; al inscribirse y pagar llega el pase y el interesado pasa a INSCRITO"
                )

                # --- AC-04: un evento gratuito en DIA: plantilla con el día; «Sí, terminar»; pase sin pago.
                t = tel[2]
                assert poner(t, "uno", "Beto", "DIA", fecha_dia).status_code == 202
                atrasar(t)
                assert await hasta(lambda: len(ofrecimientos(t)) == 1), mensajes_crm(t)
                oferta = ofrecimientos(t)[0]
                c = oferta["contenido"]
                assert c["name"] == "interes_evento_dia" and c["variables"]["1"] == "Beto", c
                assert c["variables"]["2"] == nombres["uno"] and "/" in c["variables"]["3"], c
                assert payload_de(oferta, "INTERES_SI:")
                antes = len(canal.salidas)
                tocar_plantilla(t, payload_de(oferta, "INTERES_SI:"), "Sí, terminar", PNID_INT_RENASER)
                await correr()
                assert texto_de(respuestas(t, desde=antes)[-1]["contenido"]).startswith("¡Genial, Beto!")
                registro = await inscribir_y_confirmar(crm, renaser, ev["uno"], dia["uno"], t, "Beto", True)
                await salir_del_crm(correr, registro)
                assert any(texto_de(s["contenido"]) == "plantilla:entrada_dia" for s in respuestas(t)), (
                    respuestas(t)
                )
                assert entradas_de(registro) == 1
                assert interesado(t, "uno")["estado"] == "INSCRITO"
                aprobado(
                    "AC-04 evento gratuito en DIA: llega interes_evento_dia con el evento y el día; «Sí, terminar» "
                    "empieza su inscripción; se inscribe sin pagar y recibe su pase"
                )

                # --- AC-05 / AC-13: dos eventos del mismo número: un solo mensaje «A o B»; lista con precio y «Gratis».
                t = tel[3]
                assert poner(t, "pago", "Carla", "DATOS").status_code == 202
                assert poner(t, "uno", "Carla", "DIA", fecha_dia).status_code == 202
                atrasar(t)
                assert await hasta(lambda: len(ofrecimientos(t)) >= 1), mensajes_crm(t)
                await quieto(4)
                assert len(ofrecimientos(t)) == 1, "debe llegar un solo mensaje por los dos eventos"
                oferta = ofrecimientos(t)[0]
                c = oferta["contenido"]
                assert c["name"] == "interes_evento", c
                assert (
                    nombres["pago"] in c["variables"]["2"]
                    and nombres["uno"] in c["variables"]["2"]
                    and " o " in c["variables"]["2"]
                ), c
                assert len(mensajes_crm(t)) == 1
                antes = len(canal.salidas)
                tocar_plantilla(t, payload_de(oferta, "INTERES_SI:"), "Sí, inscribirme", PNID_INT_RENASER)
                await correr()
                lista = respuestas(t, desde=antes)[-1]["contenido"]
                filas = lista["rows"]
                descripciones = " | ".join(x["description"] for x in filas)
                assert "S/ 30.00" in descripciones and "Gratis" in descripciones, filas
                elegida = next(x for x in filas if x["title"].startswith("Taller gratuito uno"))
                antes = len(canal.salidas)
                tocar_lista(t, elegida, PNID_INT_RENASER)
                await correr()
                assert texto_de(respuestas(t, desde=antes)[-1]["contenido"]).startswith("¡Genial, Carla!")
                with store.conexion() as con:
                    codigos = [
                        a["codigo"]
                        for a in con.execute(
                            """SELECT a.codigo FROM atribucion_campana a JOIN conversacion c ON c.id=a.conversacion_id
                            JOIN identidad_canal i ON i.id=c.identidad_id WHERE i.interlocutor=%s""",
                            (t,),
                        ).fetchall()
                    ]
                assert codigos == [cod["uno"]], codigos
                aprobado(
                    "AC-05 un evento de pago y uno gratuito del mismo número: un solo mensaje «A o B»; «Sí» muestra "
                    "la lista con «S/ 30.00» y «Gratis»; al elegir uno empieza ese recorrido"
                )
                # AC-13: el otro evento quedó ofrecido y no se repite aunque llene otra vez la landing.
                assert await hasta(lambda: all(m["respuesta"] == "SI" for m in mensajes_crm(t))), (
                    mensajes_crm(t)
                )
                assert interesado(t, "pago")["estado"] == "OFRECIDO"
                assert poner(t, "pago", "Carla", "DATOS").status_code == 202
                atrasar(t)
                await quieto(5)
                assert len(ofrecimientos(t)) == 1 and len(mensajes_crm(t)) == 1, (
                    "no se ofrece dos veces el mismo evento"
                )
                # Un evento nuevo dentro de las 24 h espera al siguiente día y sale cuando pasa el tope.
                assert poner(t, "dos", "Carla", "DATOS").status_code == 202
                atrasar(t)
                await quieto(5)
                assert len(ofrecimientos(t)) == 1 and interesado(t, "dos")["estado"] == "ESPERANDO", (
                    "un segundo mensaje al mismo número dentro de las 24 h"
                )
                with psycopg.connect(DB) as con:
                    con.execute(
                        "UPDATE crm.interes_mensaje SET creado_en = now() - interval '25 hours' WHERE telefono_normalizado=%s",
                        ("+" + t,),
                    )
                atrasar(t)
                assert await hasta(lambda: len(ofrecimientos(t)) == 2), mensajes_crm(t)
                # Ella ya había tocado los botones hoy: la ventana está abierta, así que va como mensaje normal.
                segundo = ofrecimientos(t)[1]["contenido"]
                texto_segundo = segundo.get("body") or " ".join(segundo["variables"].values())
                assert nombres["dos"] in texto_segundo and nombres["pago"] not in texto_segundo, segundo
                aprobado(
                    "AC-13 nunca dos veces el mismo evento (volver a llenar la landing no lo repite) y a lo sumo un "
                    "mensaje por número cada 24 h: lo nuevo espera, y sale juntado cuando pasa el día"
                )

                # --- AC-06: eventos de dos números: un mensaje por número, cada uno con solo su evento.
                t = tel[4]
                assert poner(t, "dos", "Dora", "DATOS").status_code == 202
                assert poner(t, "kelin", "Dora", "DATOS").status_code == 202
                atrasar(t)
                assert await hasta(lambda: len(ofrecimientos(t)) >= 2), mensajes_crm(t)
                await quieto(3)
                salidos = ofrecimientos(t)
                assert len(salidos) == 2, salidos
                por_numero = {s["cuenta_externa"]: s["contenido"]["variables"]["2"] for s in salidos}
                assert por_numero == {PNID_INT_RENASER: nombres["dos"], PNID_INT_KELIN: nombres["kelin"]}, (
                    por_numero
                )
                kelin_s = next(s for s in salidos if s["cuenta_externa"] == PNID_INT_KELIN)
                assert kelin_s["token"], "el mensaje de Kelin sale con el token de su cuenta"
                assert len(mensajes_crm(t)) == 2
                aprobado(
                    "AC-06 un evento del número de Renaser y otro del de Kelin: un mensaje por número, cada uno con "
                    "solo su evento y el de Kelin con el token de su cuenta",
                    por_numero=por_numero,
                )

                # --- AC-07: inscrita en A y a medias en B (mismo número): solo nombra B.
                t = tel[5]
                assert poner(t, "uno", "Elsa", "DATOS").status_code == 202
                assert poner(t, "dos", "Elsa", "DATOS").status_code == 202
                await inscribir_y_confirmar(crm, renaser, ev["uno"], dia["uno"], t, "Elsa", True)
                assert interesado(t, "uno")["estado"] == "INSCRITO"
                atrasar(t)
                assert await hasta(lambda: len(ofrecimientos(t)) >= 1), mensajes_crm(t)
                c = ofrecimientos(t)[0]["contenido"]
                assert c["variables"]["2"] == nombres["dos"] and nombres["uno"] not in c["variables"]["2"], c
                aprobado("AC-07 inscrita en A y a medias en B (mismo número): el mensaje solo nombra B")

                # --- AC-08: se registra antes del plazo: no se le envía nada por ese evento.
                t = tel[6]
                assert poner(t, "uno", "Fabio", "DATOS").status_code == 202
                await inscribir_y_confirmar(crm, renaser, ev["uno"], dia["uno"], t, "Fabio", True)
                atrasar(t)
                await quieto(6)
                assert not ofrecimientos(t) and not mensajes_crm(t), mensajes_crm(t)
                assert interesado(t, "uno")["estado"] == "INSCRITO"
                aprobado("AC-08 se registra antes del plazo: no sale ningún mensaje y no se pide nada al bot")

                # --- AC-09: la actividad reinicia el plazo y todo se decide junto al final.
                t = tel[7]
                assert poner(t, "uno", "Gina", "DATOS").status_code == 202
                atrasar(t, 8)
                await quieto(4)
                assert not mensajes_crm(t), "a los 8 minutos todavía se espera"
                assert poner(t, "dos", "Gina", "DATOS").status_code == 202
                await quieto(4)
                assert not mensajes_crm(t), "la actividad nueva reinicia el plazo de todo lo suyo"
                atrasar(t, 11)
                assert await hasta(lambda: len(ofrecimientos(t)) >= 1), mensajes_crm(t)
                await quieto(3)
                assert len(ofrecimientos(t)) == 1
                v = ofrecimientos(t)[0]["contenido"]["variables"]["2"]
                assert nombres["uno"] in v and nombres["dos"] in v, v
                aprobado(
                    "AC-09 sigue llenando formularios: a los 8 minutos no sale nada; el formulario nuevo reinicia el "
                    "plazo; al final sale un solo mensaje con los dos eventos"
                )

                # --- AC-10: con BAJA no se envía nada.
                t = tel[8]
                assert poner(t, "uno", "Hugo", "DATOS").status_code == 202
                await decir_y_correr(t, "BAJA", PNID_INT_RENASER)
                antes = len(canal.salidas)
                atrasar(t)
                await quieto(6)
                assert not ofrecimientos(t) and not [
                    s for s in respuestas(t, desde=antes) if s["contenido"].get("type") == "template"
                ], respuestas(t)
                assert interesado(t, "uno")["estado"] == "SUPRIMIDO", (interesado(t, "uno"), mensajes_crm(t))
                aprobado("AC-10 con BAJA no se envía nada y el interesado queda SUPRIMIDO")

                # --- AC-12: «Ahora no» responde corto, el CRM descarta y no vuelve a escribir.
                t = tel[9]
                assert poner(t, "uno", "Irma", "DATOS").status_code == 202
                assert poner(t, "pago", "Irma", "DATOS").status_code == 202
                atrasar(t)
                assert await hasta(lambda: len(ofrecimientos(t)) == 1), mensajes_crm(t)
                oferta = ofrecimientos(t)[0]
                antes = len(canal.salidas)
                tocar_plantilla(t, payload_de(oferta, "INTERES_NO:"), "Ahora no", PNID_INT_RENASER)
                await correr()
                corto = texto_de(respuestas(t, desde=antes)[-1]["contenido"])
                assert corto == "¡Entendido, Irma! 🙌 Si cambias de idea, aquí estamos.", corto
                assert await hasta(
                    lambda: (
                        interesado(t, "uno")["estado"] == "DESCARTADO"
                        and interesado(t, "pago")["estado"] == "DESCARTADO"
                    )
                ), (interesado(t, "uno"), interesado(t, "pago"))
                assert mensajes_crm(t)[0]["respuesta"] == "NO"
                assert poner(t, "uno", "Irma", "DATOS").status_code == 202
                assert poner(t, "pago", "Irma", "DATOS").status_code == 202
                atrasar(t)
                await quieto(5)
                assert len(ofrecimientos(t)) == 1 and len(mensajes_crm(t)) == 1
                aprobado(
                    "AC-12 «Ahora no»: respuesta corta exacta, el CRM marca los dos eventos DESCARTADO y, aunque vuelva a "
                    "llenar la landing, no recibe nada más"
                )

                # --- AC-11: ya conversa con ese número en las últimas 24 h.
                t = tel[10]
                await decir_y_correr(t, "Hola", PNID_INT_RENASER)
                assert poner(t, "uno", "Julia", "DATOS").status_code == 202
                antes = len(canal.salidas)
                atrasar(t)
                assert await hasta(lambda: len(ofrecimientos(t, antes)) == 1), mensajes_crm(t)
                s = ofrecimientos(t, antes)[0]
                assert s["contenido"]["type"] == "interactive" and "¿Te interesa" in s["contenido"]["body"], s
                assert not [x for x in respuestas(t, desde=antes) if x["contenido"].get("type") == "template"]
                assert mensajes_crm(t)[0]["resultado"] == "MENSAJE"
                aprobado(
                    "AC-11 (ventana abierta) le escribió al bot y este la atiende sin recorrido: el ofrecimiento "
                    "sale como mensaje interactivo normal, sin plantilla"
                )
                t = tel[12]
                await decir_y_correr(t, "Hola", PNID_INT_RENASER)
                with store.conexion() as con:
                    con.execute(
                        """UPDATE conversacion SET atencion='TOMADA',revision=revision+1 WHERE identidad_id IN
                        (SELECT id FROM identidad_canal WHERE interlocutor=%s)""",
                        (t,),
                    )
                assert poner(t, "dos", "Laura", "DATOS").status_code == 202
                antes = len(canal.salidas)
                atrasar(t)
                assert await hasta(lambda: mensajes_crm(t) and mensajes_crm(t)[0]["estado"] != "PENDIENTE")
                assert mensajes_crm(t)[0]["resultado"] == "OMITIDO_YA_CONVERSA" and not ofrecimientos(
                    t, antes
                )
                aprobado(
                    "AC-11 (ocupada) con una persona del equipo atendiendo no recibe nada: el bot contesta "
                    "OMITIDO_YA_CONVERSA y el CRM no la vuelve a molestar. El caso del recorrido abierto NO se prueba "
                    "aquí (las campañas del CRM de ensayo no traen recorrido propio): lo cubre test_interes.py del bot"
                )

                # --- AC-15: 429 por IP y por celular.
                ip = "203.0.113.200"
                codigos_ip = [
                    httpx.put(
                        base + "/api/interesados",
                        json={
                            "eventoSlug": slug["uno"],
                            "nombre": "Abusivo",
                            "telefono": "123",
                            "etapa": "DATOS",
                            "consentimiento": {
                                "aceptado": True,
                                "textoVersion": "2026-11-v1",
                                "textoAceptado": TEXTO_LANDING,
                            },
                        },
                        headers={"X-Forwarded-For": ip},
                    ).status_code
                    for _ in range(18)
                ]
                assert 429 in codigos_ip and codigos_ip[0] == 422 and codigos_ip.index(429) == 15, codigos_ip
                otra_ip = poner(tel[16], "uno", "Otra IP", "DATOS", numero="+51987654321")
                assert otra_ip.status_code == 202, "el límite es por IP: otra IP no se ve afectada"
                codigos_cel = [
                    httpx.put(
                        base + "/api/interesados",
                        json={
                            "eventoSlug": slug["uno"],
                            "nombre": "Insistente",
                            "telefono": "+" + tel[15],
                            "etapa": "DATOS",
                            "consentimiento": {
                                "aceptado": True,
                                "textoVersion": "2026-11-v1",
                                "textoAceptado": TEXTO_LANDING,
                            },
                        },
                        headers={"X-Forwarded-For": f"203.0.113.{100 + n}"},
                    ).status_code
                    for n in range(8)
                ]
                assert codigos_cel[:5] == [202] * 5 and set(codigos_cel[5:]) == {429}, codigos_cel
                aprobado(
                    "AC-15 desde una IP, la petición 16 en un minuto devuelve 429 (y otra IP sigue bien); para un mismo "
                    "celular, la 6.ª desde IP distintas devuelve 429",
                    por_ip=codigos_ip,
                    por_celular=codigos_cel,
                )

                # La auditoría no lleva el celular en claro.
                auditoria = en_crm(
                    "SELECT count(*) FROM crm.auditoria WHERE accion LIKE 'INTERESADO_%%' AND (detalle LIKE %s OR clave LIKE %s)",
                    f"%{tel[1]}%",
                    f"%{tel[1]}%",
                )
                assert auditoria[0][0] == 0, "el celular aparece en claro en la auditoría"
                api.close()
                return resultados
    finally:
        if servidor:
            servidor.should_exit = True
        if proceso and proceso.poll() is None:
            proceso.terminate()
            try:
                proceso.wait(timeout=10)
            except subprocess.TimeoutExpired:
                proceso.kill()
                proceso.wait(timeout=5)
        store.cerrar()
        with psycopg.connect(BOT_DB, autocommit=True) as con:
            con.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(settings.database_schema)))


AMBITO_INV = "renaser-invitaciones-ficticio"
TOKEN_INV = "credencial-ficticia-invitaciones-http"
TOKEN_CONSOLA_INV = "consola-ficticia-invitaciones-http"
PNID_INV_RENASER, PNID_INV_KELIN = "88310", "88320"


async def probar_invitaciones(salida):
    """Invitar a un evento a quien ya le escribió al número (spec 034), de punta a punta y por HTTP real.

    El CRM es el JAR; el bot es la API de FastAPI en un hilo (canal falso y registro de Meta falso). Dos eventos
    con su campaña, uno gratuito (número de Renaser, el principal) y uno de pago (número de Kelin Merma), y un
    tercero sin campaña. En cada número escriben cuatro personas: A (hace 3 días), B (ya inscrita en el evento),
    C (pidió BAJA) y D (solo le escribió al OTRO número, así que para este nunca escribió).

    Límites: la plantilla `invitacion_evento` se aprueba en la base del bot porque no hay Meta real; «hace 3 días»
    se logra atrasando el mensaje entrante en la base del bot; el programador del CRM corre cada segundo
    (`renaser.invitaciones.intervalo-ms`); tras el «Sí» se comprueba el saludo del bot, la atribución de la campaña y
    el aviso al CRM, no el resto de la inscripción (la 026 ya la recorre).
    """
    sufijo = str(secrets.randbelow(10**5)).zfill(5)
    tel = {n: f"519{sufijo}1{n:02d}" for n in range(0, 12)}
    renaser = nuevo_id()
    eventos = {
        "gratis": "Taller gratuito de invitación",
        "pago": "Taller de pago de invitación",
        "sin": "Taller sin campaña de invitación",
    }
    ev = {k: nuevo_id() for k in eventos}
    dia = {k: nuevo_id() for k in eventos}
    camp = {k: nuevo_id() for k in eventos}
    cod = {k: "".join(secrets.choice("23456789abcdefghjkmnpqrstvwxyz") for _ in range(8)) for k in eventos}
    puerto_bot, puerto = puerto_libre(), puerto_libre()
    base_bot, base = f"http://127.0.0.1:{puerto_bot}", f"http://127.0.0.1:{puerto}"
    settings = Settings(
        _env_file=None,
        environment="test",
        database_url=SecretStr(BOT_DB),
        database_schema="http_invitaciones_" + nuevo_id().hex,
        burst_seconds=0,
        channel_mode="fake",
        crm_base_url=base,
        crm_token=SecretStr(TOKEN_INV),
        crm_cuentas=frozenset({renaser}),
        crm_permitir_http_local=True,
        consola_token=SecretStr(TOKEN_CONSOLA_INV),
        clave_tokens=SecretStr(base64.b64encode(os.urandom(32)).decode()),
    )
    aplicar(settings)
    store = Almacen(settings)
    store.abrir()
    servidor, proceso, resultados = None, None, []

    def aprobado(caso, **extra):
        resultados.append({"caso": caso, "estado": "APROBADO", **extra})

    try:
        with store.conexion() as con:
            con.execute(
                """INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase,principal,nombre,numero_visible)
                VALUES(%s,%s,%s,'NUEVO',true,'Renaser',%s)""",
                (renaser, AMBITO_INV, PNID_INV_RENASER, VISIBLE_RENASER),
            )
            con.execute(CALENDARIO_ABIERTO, (renaser,))
        app = crear_app(settings, store)
        servidor = uvicorn.Server(uvicorn.Config(app, host="127.0.0.1", port=puerto_bot, log_level="warning"))
        threading.Thread(target=servidor.run, daemon=True).start()
        assert esperar(lambda: responde(base_bot + "/health/live"), 20), "API del bot no inició"
        assert aprovisionar(store, settings), "no quedó lista la consola del equipo"
        api = httpx.Client(base_url=base_bot, timeout=30)
        consola = {"Authorization": "Bearer " + TOKEN_CONSOLA_INV}

        app.state.registro.numeros[WABA_KELIN] = [
            {
                "id": PNID_INV_KELIN,
                "display_phone_number": "+51 969 485 100",
                "verified_name": "Kelin Merma",
                "is_on_biz_app": True,
                "platform_type": "CLOUD_API",
                "quality_rating": "GREEN",
                "status": "CONNECTED",
            }
        ]
        alta = api.post(
            "/v1/numeros/conectar",
            json={"code": "code-valido-de-ensayo", "waba_id": WABA_KELIN, "phone_number_id": PNID_INV_KELIN},
            headers=consola | {"Idempotency-Key": "k-kelin-invitaciones"},
        )
        assert alta.status_code == 201, alta.text
        kelin_id = UUID(alta.json()["id"])
        with store.conexion() as con:
            con.execute(CALENDARIO_ABIERTO, (kelin_id,))

        permisos = [
            {
                "token_sha256": hashlib.sha256(TOKEN_INV.encode()).hexdigest(),
                "ambito": AMBITO_INV,
                "cuentas": [str(renaser), str(kelin_id)],
                "eventos": [str(e) for e in ev.values()],
                "scopes": [
                    "crm:knowledge:read",
                    "crm:identity",
                    "crm:operations",
                    "crm:operations:read",
                    "crm:records:read",
                    "crm:attendance:read",
                    "crm:tickets:read",
                    "crm:capture",
                    "crm:capture:read",
                ],
            }
        ]
        numeros_envio = [{"phone_number_id": PNID_INV_RENASER, "account_id": str(renaser), "fase": "NUEVO"}]
        extra = [
            "--renaser.gestion-eventos=true",
            f"--renaser.meta.phone-number-id={PNID_INV_RENASER}",
            "--renaser.conversacion.envios.habilitado=true",
            f"--renaser.conversacion.envios.ambito={AMBITO_INV}",
            "--renaser.conversacion.envios.numeros=" + json.dumps(numeros_envio),
            f"--renaser.conversacion.envios.base-url={base_bot}",
            f"--renaser.conversacion.envios.token={TOKEN_CONSOLA_INV}",
            "--renaser.conversacion.envios.permitir-http-local=true",
            f"--renaser.campanas.api-base=https://127.0.0.1:{puerto}",
            "--renaser.archivos.secreto=secreto-de-ensayo-de-enlaces",
            # El programador de invitaciones corre cada segundo (por defecto, cada minuto).
            "--renaser.invitaciones.intervalo-ms=1000",
        ]
        args = argumentos_crm(puerto, salida, permisos, envio_ms=400, inbox_ms=400, extra=extra)
        # La base de ensayo puede traer migraciones de otra rama (checksum distinto): se empieza de cero.
        with psycopg.connect(DB, autocommit=True) as con:
            con.execute("DROP SCHEMA IF EXISTS crm CASCADE")
        with (salida / "java-invitaciones.log").open("w") as log:
            proceso = subprocess.Popen(
                args,
                cwd=ROOT,
                stdout=log,
                stderr=subprocess.STDOUT,
                env={
                    "PATH": os.environ.get("PATH", "/usr/bin:/bin"),
                    "LANG": "C.UTF-8",
                    "TZ": "America/Lima",
                },
            )

            def crm_listo():
                if proceso.poll() is not None:
                    raise RuntimeError("Java de las invitaciones terminó antes de estar listo")
                return responde(base + "/actuator/health")

            assert esperar(crm_listo, 90, 0.4), "Java de las invitaciones no inició"

            with psycopg.connect(DB) as con:
                for k in eventos:
                    crear_evento(con, ev[k], dia[k], eventos[k])
                    if k == "sin":
                        continue
                    pago = k == "pago"
                    con.execute(
                        """INSERT INTO crm.campana (id, evento_id, dia_evento_id, nombre, codigo, estado,
                        ruta_activa, creado_por, creado_en, actualizado_en"""
                        + (", acceso, precio, moneda, modo_cobro)" if pago else ")")
                        + """ VALUES (%s,%s,%s,%s,%s,'ACTIVA',false,'ensayo',now(),now()"""
                        + (",'PAGO',30.00,'PEN','CRM')" if pago else ")"),
                        (camp[k], ev[k], dia[k], "Campaña " + eventos[k], cod[k]),
                    )
                    con.execute(
                        "INSERT INTO crm.campana_dia (campana_id, dia_evento_id) VALUES (%s,%s)",
                        (camp[k], dia[k]),
                    )
            guardado = httpx.put(
                base + f"/api/admin/eventos/{ev['pago']}",
                json={"nombre": eventos["pago"], "numeros": [str(kelin_id)]},
            )
            assert guardado.status_code == 200, guardado.text

            canal = CanalQueAnota()
            envios = Despachador(store, canal)

            def firmado(telefono, cuenta_externa, mensaje, perfil=None):
                firmar_y_enviar(
                    api,
                    settings,
                    cuenta_externa,
                    {
                        "id": "wamid.invitacion." + str(nuevo_id()),
                        "from": telefono,
                        "timestamp": str(int(ahora().timestamp())),
                        **mensaje,
                    },
                    perfil,
                )

            def decir(telefono, texto, cuenta_externa, perfil=None):
                firmado(telefono, cuenta_externa, {"type": "text", "text": {"body": texto}}, perfil)

            def tocar_plantilla(telefono, payload, texto, cuenta_externa):
                firmado(
                    telefono,
                    cuenta_externa,
                    {"type": "button", "button": {"payload": payload, "text": texto}},
                )

            def respuestas(telefono, cuenta_externa=None, desde=0):
                return [
                    s
                    for s in canal.salidas[desde:]
                    if s["interlocutor"] == telefono and cuenta_externa in (None, s["cuenta_externa"])
                ]

            def invitaciones_a(telefono, desde=0):
                return [
                    s
                    for s in respuestas(telefono, desde=desde)
                    if s["contenido"].get("type") == "template"
                    and s["contenido"]["name"] == "invitacion_evento"
                ]

            def payload_de(s, prefijo):
                c = s["contenido"]
                ids = list(c.get("quick_replies") or []) + [b["id"] for b in c.get("buttons") or []]
                return next(i for i in ids if i.startswith(prefijo))

            def en_crm(sentencia, *params):
                with psycopg.connect(DB) as con:
                    return con.execute(sentencia, params).fetchall()

            def panel(evento):
                r = httpx.get(base + f"/api/admin/eventos/{ev[evento]}/invitaciones")
                assert r.status_code == 200, r.text
                return r.json()

            def invitar(evento):
                return httpx.post(base + f"/api/admin/eventos/{ev[evento]}/invitaciones")

            def atrasar_entrada(telefono, dias=3):
                """Su último mensaje entrante pasa a hace `dias` días (la ventana de 24 h ya se cerró)."""
                with store.conexion() as con:
                    con.execute(
                        """UPDATE mensaje SET occurred_at = now() - make_interval(days => %s), revision = revision + 1
                        WHERE direccion='ENTRANTE' AND conversacion_id IN (SELECT c.id FROM conversacion c
                        JOIN identidad_canal i ON i.id=c.identidad_id WHERE i.interlocutor=%s)""",
                        (dias, telefono),
                    )
                    con.execute(
                        """UPDATE conversacion SET ultima_entrada = now() - make_interval(days => %s), revision = revision + 1
                        WHERE identidad_id IN (SELECT id FROM identidad_canal WHERE interlocutor=%s)""",
                        (dias, telefono),
                    )

            def autorizaciones(cuenta_p, telefono):
                """Las autorizaciones de CAMPANA de la persona (las de SERVICIO las crea cualquier respuesta)."""
                with store.conexion() as con:
                    return con.execute(
                        "SELECT finalidad, evidencia FROM autorizacion_envio "
                        "WHERE cuenta_id=%s AND interlocutor=%s AND finalidad='CAMPANA'",
                        (cuenta_p, telefono),
                    ).fetchall()

            async with ClienteCRM(
                base, SecretStr(TOKEN_INV), frozenset({renaser, kelin_id}), permitir_http_local=True
            ) as crm:
                herramientas = HerramientasNegocio(store, crm)
                turnos = Turnos(store, Coordinador(settings), herramientas)
                atribuciones = Atribuciones(store, crm)
                respuestas_interes = InteresRespuestas(store, crm)
                conocimiento = ConocimientoCRM(store, crm, [renaser])

                async def correr():
                    for _ in range(40):
                        ocupado = await turnos.una_vez()
                        ocupado = await atribuciones.una_vez() or ocupado
                        ocupado = await respuestas_interes.una_vez() or ocupado
                        ocupado = await herramientas.una_vez() or ocupado
                        ocupado = await asyncio.to_thread(herramientas.notificar_una_vez) or ocupado
                        while envios.una_vez():
                            ocupado = True
                        if not ocupado:
                            break

                async def hasta(condicion, vueltas=30):
                    for _ in range(vueltas):
                        await asyncio.sleep(1)
                        await correr()
                        if condicion():
                            return True
                    return False

                async def quieto(segundos=5):
                    for _ in range(segundos):
                        await asyncio.sleep(1)
                        await correr()

                async def decir_y_correr(telefono, texto, cuenta_externa, perfil=None):
                    decir(telefono, texto, cuenta_externa, perfil)
                    await correr()

                await conocimiento.una_vez()
                # Kelin recibe un primer aviso y se comprueba: queda ACTIVO.
                await decir_y_correr(tel[5], "Hola", PNID_INV_KELIN, "Beatriz Pago")
                revision = api.post(f"/v1/numeros/{kelin_id}/comprobar", headers=consola)
                assert revision.status_code == 200 and revision.json()["listo"] is True, revision.text

                for cuenta_p in (renaser, kelin_id):
                    with store.conexion() as con:
                        con.execute(
                            """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
                            variables,fuente,valid_until) VALUES(%s,%s,%s,'invitacion_evento','es','APROBADA',
                            'CAMPANA',%s,'ensayo',now()+interval '30 days')""",
                            (nuevo_id(), AMBITO_INV, cuenta_p, ["1", "2", "3"]),
                        )

                # Quién escribió a cuál número: en cada uno, A, B y C. La D de un número es la C del otro: le escribió
                # solo al otro número, así que para este nunca escribió.
                await decir_y_correr(tel[0], "Hola", PNID_INV_RENASER, "Ana Gratis")
                await decir_y_correr(tel[1], "Hola", PNID_INV_RENASER, "Beatriz Gratis")
                await decir_y_correr(tel[2], "Hola", PNID_INV_RENASER, "Carla Gratis")
                await decir_y_correr(tel[2], "BAJA", PNID_INV_RENASER)
                await decir_y_correr(tel[4], "Hola", PNID_INV_KELIN, "Ana Pago")
                await decir_y_correr(tel[6], "Hola", PNID_INV_KELIN, "Carla Pago")
                await decir_y_correr(tel[6], "BAJA", PNID_INV_KELIN)
                # Las cuatro personas de cada evento: A, B, C y D.
                casos = [
                    ("gratis", PNID_INV_RENASER, renaser, (0, 1, 2, 6)),
                    ("pago", PNID_INV_KELIN, kelin_id, (4, 5, 6, 2)),
                ]
                for k, pnid, cuenta_k, (ia, ib, ic, idd) in casos:
                    a, b, c, d = tel[ia], tel[ib], tel[ic], tel[idd]
                    nombre_a = "Ana " + k.capitalize()
                    atrasar_entrada(a)
                    # B ya está inscrita en el evento; C pidió baja (el CRM la anota como baja).
                    with psycopg.connect(DB) as con:
                        for tel_p, nombre_p, estado in ((b, "Beatriz", "REGISTRADO"), (c, "Carla", "BAJA")):
                            con.execute(
                                """INSERT INTO crm.asistente (id, evento_id, nombre, telefono_normalizado, estado,
                                creado_en, actualizado_en) VALUES (%s,%s,%s,%s,%s,now(),now())""",
                                (nuevo_id(), ev[k], nombre_p, "+" + tel_p, estado),
                            )

                    # --- AC-01: tres personas escribieron (una inscrita, otra con baja): el público es 1.
                    p = panel(k)
                    assert p["puedeInvitar"] is True and p["publico"] == 1, p
                    assert eventos[k] in p["previa"], p
                    aprobado(
                        f"AC-01 [{k}] de tres personas que escribieron (una inscrita y otra con baja) el panel "
                        "muestra 1 persona y se puede invitar",
                        publico=p["publico"],
                        numero=p.get("numero"),
                    )

                    # --- AC-04: dos clics de «Enviar invitación»: un solo mensaje.
                    primero, segundo = invitar(k), invitar(k)
                    assert primero.status_code == 202 and segundo.status_code == 202, (
                        primero.text,
                        segundo.text,
                    )
                    assert await hasta(lambda a=a: len(invitaciones_a(a)) >= 1), panel(k)
                    await quieto(4)
                    enviadas = invitaciones_a(a)
                    assert len(enviadas) == 1, ("salió más de una invitación", enviadas)
                    for otra_persona in (b, c, d):
                        assert not invitaciones_a(otra_persona), (otra_persona, respuestas(otra_persona))
                    filas = en_crm(
                        "SELECT count(*), max(estado), max(resultado) FROM crm.invitacion WHERE evento_id=%s",
                        ev[k],
                    )
                    assert tuple(filas[0]) == (1, "ENVIADA", "PLANTILLA"), filas
                    aprobado(
                        f"AC-04 [{k}] dos clics de «Enviar invitación» dejan una sola invitación y sale una "
                        "sola plantilla",
                        invitaciones=1,
                    )

                    # --- AC-02: plantilla con las variables y los botones, y autorización CAMPANA con su evidencia.
                    salida_a = enviadas[0]
                    contenido = salida_a["contenido"]
                    assert salida_a["cuenta_externa"] == pnid, salida_a
                    assert contenido["variables"]["1"] == nombre_a.split()[0], contenido
                    assert contenido["variables"]["2"] == eventos[k], contenido
                    assert "/" in contenido["variables"]["3"], contenido
                    si, no = payload_de(salida_a, "INTERES_SI:"), payload_de(salida_a, "INTERES_NO:")
                    assert si.split(":", 1)[1] == no.split(":", 1)[1], (si, no)
                    auts = autorizaciones(cuenta_k, a)
                    assert len(auts) == 1 and auts[0]["finalidad"] == "CAMPANA", auts
                    evidencia = auts[0]["evidencia"]
                    assert evidencia["origen"] == "ESCRIBIO_AL_NUMERO" and evidencia["mensaje_id"], evidencia
                    assert not autorizaciones(cuenta_k, b) and not autorizaciones(cuenta_k, c), (
                        "la inscrita y la de la baja no deben tener autorización nueva"
                    )
                    p = panel(k)
                    assert (p["resumen"]["enviadas"], p["resumen"]["pendientes"]) == (1, 0), p
                    aprobado(
                        f"AC-02 [{k}] llega invitacion_evento a quien escribió hace 3 días, con los botones "
                        "INTERES_SI/INTERES_NO de la misma oferta; queda una autorización CAMPANA con origen "
                        "ESCRIBIO_AL_NUMERO y el mensaje que la respalda",
                        variables=contenido["variables"],
                        botones=[si, no],
                        evidencia_origen=evidencia["origen"],
                    )

                    # --- AC-05: «Sí, inscribirme» sigue la inscripción de la campaña y el panel suma 1.
                    antes = len(canal.salidas)
                    tocar_plantilla(a, si, "Sí, inscribirme", pnid)
                    await correr()
                    saludo = texto_de(respuestas(a, desde=antes)[-1]["contenido"])
                    assert saludo.startswith("¡Genial, Ana!"), saludo
                    with store.conexion() as con:
                        atribucion = con.execute(
                            """SELECT a.codigo FROM atribucion_campana a JOIN conversacion cv
                            ON cv.id=a.conversacion_id JOIN identidad_canal i ON i.id=cv.identidad_id
                            WHERE i.interlocutor=%s""",
                            (a,),
                        ).fetchall()
                    assert [x["codigo"] for x in atribucion] == [cod[k]], atribucion
                    assert await hasta(lambda k=k: panel(k)["resumen"]["dijeronSi"] == 1), panel(k)
                    aprobado(
                        f"AC-05 [{k}] «Sí, inscribirme» saluda por el nombre, atribuye la campaña del evento y el "
                        "panel del CRM suma 1 en «dijeron que sí»",
                        saludo=saludo,
                        resumen=panel(k)["resumen"],
                    )

                    # --- AC-03: quien nunca escribió a ESTE número es rechazada y no recibe autorización.
                    pedido = {
                        "account_id": str(cuenta_k),
                        "interlocutor": d,
                        "nombre": "Diana",
                        "interes_mensaje_id": str(nuevo_id()),
                        "eventos": [
                            {
                                "evento_id": str(ev[k]),
                                "campana_codigo": cod[k],
                                "nombre": eventos[k],
                                "dia": "sáb 28/11 17:00",
                                "etapa": "DATOS",
                            }
                        ],
                        "plantilla": {
                            "name": "invitacion_evento",
                            "language": "es",
                            "variables": {"1": "Diana", "2": eventos[k], "3": "sáb 28/11 17:00"},
                        },
                        "texto_normal": "Hola Diana, te invitamos a " + eventos[k],
                        "consentimiento": {
                            "version": "invitacion-v1",
                            "texto": "Escribió al número de WhatsApp de la marca",
                            "aceptado_en": datetime.now(ZoneInfo("UTC")).isoformat(),
                            "origen": "ESCRIBIO_AL_NUMERO",
                        },
                    }
                    rechazo = api.post(
                        "/v1/interes",
                        json=pedido,
                        headers=consola | {"Idempotency-Key": pedido["interes_mensaje_id"]},
                    )
                    assert rechazo.status_code == 200, rechazo.text
                    assert (rechazo.json()["resultado"], rechazo.json()["motivo"]) == (
                        "RECHAZADO",
                        "nunca_escribio",
                    ), rechazo.text
                    assert not autorizaciones(cuenta_k, d), "se creó una autorización"
                    assert not invitaciones_a(d), respuestas(d)
                    aprobado(
                        f"AC-03 [{k}] quien nunca le escribió a este número (solo al otro) recibe RECHAZADO "
                        "nunca_escribio, sin autorización ni mensaje",
                        respuesta=rechazo.json(),
                    )

                # --- AC-07: un evento sin campaña activa no se puede invitar.
                p = panel("sin")
                assert p["puedeInvitar"] is False and p["razon"] == "El evento no tiene una campaña activa", p
                rechazado = invitar("sin")
                assert rechazado.status_code == 409, rechazado.text
                assert en_crm("SELECT count(*) FROM crm.invitacion WHERE evento_id=%s", ev["sin"])[0][0] == 0
                aprobado(
                    "AC-07 evento sin campaña activa: el panel dice que no se puede invitar y por qué; el POST "
                    "devuelve 409 y no queda ninguna invitación",
                    razon=p["razon"],
                    respuesta=rechazado.json(),
                )
                api.close()
                return resultados
    finally:
        if servidor:
            servidor.should_exit = True
        if proceso and proceso.poll() is None:
            proceso.terminate()
            try:
                proceso.wait(timeout=10)
            except subprocess.TimeoutExpired:
                proceso.kill()
                proceso.wait(timeout=5)
        store.cerrar()
        with psycopg.connect(BOT_DB, autocommit=True) as con:
            con.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(settings.database_schema)))


AMBITO_DIF = "renaser-difusion-ficticio"
TOKEN_DIF = "credencial-ficticia-difusion-http"
TOKEN_CONSOLA_DIF = "consola-ficticia-difusion-http"
PNID_DIF = "88510"
MARCA_RENASER = "0192a000-0000-7000-8000-000000000001"
CONFIRMACION_BAJA_DIF = "Listo ✅ No te volveremos a escribir."


def escribir_xlsx(filas):
    """Un .xlsx mínimo (una hoja, textos compartidos) con solo la stdlib: lo justo para que el lector del CRM lo abra."""
    compartidas, indice = [], {}

    def posicion(texto):
        if texto not in indice:
            indice[texto] = len(compartidas)
            compartidas.append(texto)
        return indice[texto]

    def esc(t):
        return t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    xml_filas = []
    for n, fila in enumerate(filas, start=1):
        celdas = "".join(
            f'<c r="{"ABCD"[i]}{n}" t="s"><v>{posicion(str(v))}</v></c>' for i, v in enumerate(fila)
        )
        xml_filas.append(f'<row r="{n}">{celdas}</row>')
    hoja = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>'
        + "".join(xml_filas)
        + "</sheetData></worksheet>"
    )
    textos = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" '
        f'count="{len(compartidas)}" uniqueCount="{len(compartidas)}">'
        + "".join(f'<si><t xml:space="preserve">{esc(t)}</t></si>' for t in compartidas)
        + "</sst>"
    )
    tipos = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">'
        '<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>'
        '<Default Extension="xml" ContentType="application/xml"/>'
        '<Override PartName="/xl/workbook.xml" '
        'ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>'
        '<Override PartName="/xl/worksheets/sheet1.xml" '
        'ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>'
        '<Override PartName="/xl/sharedStrings.xml" '
        'ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml"/>'
        "</Types>"
    )
    rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    raiz = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
        f'<Relationship Id="rId1" Type="{rel}/officeDocument" Target="xl/workbook.xml"/></Relationships>'
    )
    libro = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" '
        f'xmlns:r="{rel}"><sheets><sheet name="Lista" sheetId="1" r:id="rId1"/></sheets></workbook>'
    )
    rel_libro = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
        f'<Relationship Id="rId1" Type="{rel}/worksheet" Target="worksheets/sheet1.xml"/>'
        f'<Relationship Id="rId2" Type="{rel}/sharedStrings" Target="sharedStrings.xml"/></Relationships>'
    )
    memoria = io.BytesIO()
    with zipfile.ZipFile(memoria, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("[Content_Types].xml", tipos)
        z.writestr("_rels/.rels", raiz)
        z.writestr("xl/workbook.xml", libro)
        z.writestr("xl/_rels/workbook.xml.rels", rel_libro)
        z.writestr("xl/worksheets/sheet1.xml", hoja)
        z.writestr("xl/sharedStrings.xml", textos)
    return memoria.getvalue()


async def probar_difusion(salida):
    """Difusión con plantilla (spec 046), de punta a punta y por HTTP real: el CRM es el JAR (base 15435), el bot es
    la API de FastAPI en un hilo (base 15434) con el proveedor de WhatsApp falso.

    Un número (el de Renaser, el principal) y dos eventos con su campaña: uno gratuito y uno de pago. Las listas se
    importan por el CRM con un .xlsx generado aquí. Límites: las plantillas se aprueban a mano en las dos bases
    porque no hay Meta real (UTILIDAD en el CRM y TRAMITE en el bot; MARKETING y CAMPANA para `invitacion_evento`);
    el programador de difusiones del CRM corre cada segundo (`renaser.difusiones.intervalo-ms`); un postulante de EX
    se anota directo en la base del bot.
    """
    sufijo = str(secrets.randbelow(10**5)).zfill(5)
    tel = {n: f"519{sufijo}2{n:02d}" for n in range(0, 40)}
    renaser = nuevo_id()
    eventos = {"gratis": "Taller gratuito de difusión", "pago": "Taller de pago de difusión"}
    ev = {k: nuevo_id() for k in eventos}
    dia = {k: nuevo_id() for k in eventos}
    camp = {k: nuevo_id() for k in eventos}
    cod = {k: "".join(secrets.choice("23456789abcdefghjkmnpqrstvwxyz") for _ in range(8)) for k in eventos}
    puerto_bot, puerto = puerto_libre(), puerto_libre()
    base_bot, base = f"http://127.0.0.1:{puerto_bot}", f"http://127.0.0.1:{puerto}"
    settings = Settings(
        _env_file=None,
        environment="test",
        database_url=SecretStr(BOT_DB),
        database_schema="http_difusion_" + nuevo_id().hex,
        burst_seconds=0,
        channel_mode="fake",
        crm_base_url=base,
        crm_token=SecretStr(TOKEN_DIF),
        crm_cuentas=frozenset({renaser}),
        crm_permitir_http_local=True,
        consola_token=SecretStr(TOKEN_CONSOLA_DIF),
        clave_tokens=SecretStr(base64.b64encode(os.urandom(32)).decode()),
    )
    aplicar(settings)
    store = Almacen(settings)
    store.abrir()
    servidor, proceso, resultados = None, None, []

    def aprobado(caso, **extra):
        resultados.append({"caso": caso, "estado": "APROBADO", **extra})

    def fallido(caso, causa):
        resultados.append({"caso": caso, "estado": "FALLIDO", "causa": str(causa)[:1500]})

    try:
        with store.conexion() as con:
            con.execute(
                """INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase,principal,nombre,numero_visible)
                VALUES(%s,%s,%s,'NUEVO',true,'Renaser',%s)""",
                (renaser, AMBITO_DIF, PNID_DIF, VISIBLE_RENASER),
            )
            con.execute(CALENDARIO_ABIERTO, (renaser,))
            for nombre_p, finalidad, variables in (
                ("recordatorio_unirse_al_grupo", "TRAMITE", ["1"]),
                ("invitacion_evento", "CAMPANA", ["1", "2", "3"]),
            ):
                con.execute(
                    """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
                    variables,fuente,valid_until) VALUES(%s,%s,%s,%s,'es','APROBADA',%s,%s,'ensayo',
                    now()+interval '30 days')""",
                    (nuevo_id(), AMBITO_DIF, renaser, nombre_p, finalidad, variables),
                )
        app = crear_app(settings, store)
        servidor = uvicorn.Server(uvicorn.Config(app, host="127.0.0.1", port=puerto_bot, log_level="warning"))
        threading.Thread(target=servidor.run, daemon=True).start()
        assert esperar(lambda: responde(base_bot + "/health/live"), 20), "API del bot no inició"
        assert aprovisionar(store, settings), "no quedó lista la consola del equipo"
        api = httpx.Client(base_url=base_bot, timeout=30)
        consola = {"Authorization": "Bearer " + TOKEN_CONSOLA_DIF}

        permisos = [
            {
                "token_sha256": hashlib.sha256(TOKEN_DIF.encode()).hexdigest(),
                "ambito": AMBITO_DIF,
                "cuentas": [str(renaser)],
                "eventos": [str(e) for e in ev.values()],
                "scopes": [
                    "crm:knowledge:read",
                    "crm:identity",
                    "crm:operations",
                    "crm:operations:read",
                    "crm:records:read",
                    "crm:attendance:read",
                    "crm:tickets:read",
                    "crm:capture",
                    "crm:capture:read",
                ],
            }
        ]
        numeros_envio = [{"phone_number_id": PNID_DIF, "account_id": str(renaser), "fase": "NUEVO"}]
        extra = [
            "--renaser.gestion-eventos=true",
            "--renaser.difusiones.habilitado=true",
            # El programador de difusiones corre cada segundo (por defecto, cada minuto).
            "--renaser.difusiones.intervalo-ms=1000",
            f"--renaser.meta.phone-number-id={PNID_DIF}",
            "--renaser.conversacion.envios.habilitado=true",
            f"--renaser.conversacion.envios.ambito={AMBITO_DIF}",
            "--renaser.conversacion.envios.numeros=" + json.dumps(numeros_envio),
            f"--renaser.conversacion.envios.base-url={base_bot}",
            f"--renaser.conversacion.envios.token={TOKEN_CONSOLA_DIF}",
            "--renaser.conversacion.envios.permitir-http-local=true",
            f"--renaser.campanas.api-base=https://127.0.0.1:{puerto}",
            "--renaser.archivos.secreto=secreto-de-ensayo-de-enlaces",
            "--renaser.invitaciones.intervalo-ms=1000",
        ]
        args = argumentos_crm(puerto, salida, permisos, envio_ms=400, inbox_ms=400, extra=extra)
        # La base de ensayo puede traer migraciones de otra rama (checksum distinto): se empieza de cero.
        with psycopg.connect(DB, autocommit=True) as con:
            con.execute("DROP SCHEMA IF EXISTS crm CASCADE")
        with (salida / "java-difusion.log").open("w") as log:
            proceso = subprocess.Popen(
                args,
                cwd=ROOT,
                stdout=log,
                stderr=subprocess.STDOUT,
                env={
                    "PATH": os.environ.get("PATH", "/usr/bin:/bin"),
                    "LANG": "C.UTF-8",
                    "TZ": "America/Lima",
                },
            )

            def crm_listo():
                if proceso.poll() is not None:
                    raise RuntimeError("Java de la difusión terminó antes de estar listo")
                return responde(base + "/actuator/health")

            assert esperar(crm_listo, 90, 0.4), "Java de la difusión no inició"
            activar = httpx.post(
                base + "/api/admin/cobros/cuentas",
                json={
                    "proveedor": "SIMULADOR",
                    "alias": "Cuenta de ensayo",
                    "referenciaCredenciales": SECRETO_SIMULADOR,
                },
            )
            assert activar.status_code in (201, 409), activar.text

            with psycopg.connect(DB) as con:
                for k in eventos:
                    crear_evento(con, ev[k], dia[k], eventos[k])
                    pago = k == "pago"
                    con.execute(
                        """INSERT INTO crm.campana (id, evento_id, dia_evento_id, nombre, codigo, estado,
                        ruta_activa, creado_por, creado_en, actualizado_en"""
                        + (", acceso, precio, moneda, modo_cobro)" if pago else ")")
                        + """ VALUES (%s,%s,%s,%s,%s,'ACTIVA',false,'ensayo',now(),now()"""
                        + (",'PAGO',30.00,'PEN','CRM')" if pago else ")"),
                        (camp[k], ev[k], dia[k], "Campaña " + eventos[k], cod[k]),
                    )
                    con.execute(
                        "INSERT INTO crm.campana_dia (campana_id, dia_evento_id) VALUES (%s,%s)",
                        (camp[k], dia[k]),
                    )
                # Las plantillas que ve la consola: aprobadas, y una en revisión que no debe poder elegirse.
                for nombre_p, categoria, estado, cuerpo in (
                    (
                        "recordatorio_unirse_al_grupo",
                        "UTILIDAD",
                        "APROBADA",
                        "Hola {{1}}, recuerda unirte al grupo.",
                    ),
                    (
                        "invitacion_evento",
                        "MARKETING",
                        "APROBADA",
                        "Hola {{1}}, te esperamos en {{2}} ({{3}}).",
                    ),
                    ("plantilla_solo_en_crm", "UTILIDAD", "APROBADA", "Hola {{1}}, un aviso del equipo."),
                    ("plantilla_en_revision", "UTILIDAD", "EN_REVISION", "Hola {{1}}, un aviso en revisión."),
                ):
                    con.execute(
                        """INSERT INTO crm.plantilla_whatsapp(id,nombre,idioma,categoria,estado,cuerpo,origen,
                        creado_por,creado_en,actualizado_en) VALUES(%s,%s,'es',%s,%s,%s,'META','ensayo',now(),now())
                        ON CONFLICT (cuenta_clave, nombre, idioma) DO UPDATE SET estado=EXCLUDED.estado""",
                        (nuevo_id(), nombre_p, categoria, estado, cuerpo),
                    )

            canal = CanalQueAnota()
            envios = Despachador(store, canal)

            def firmado(telefono, mensaje):
                firmar_y_enviar(
                    api,
                    settings,
                    PNID_DIF,
                    {
                        "id": "wamid.difusion." + str(nuevo_id()),
                        "from": telefono,
                        "timestamp": str(int(ahora().timestamp())),
                        **mensaje,
                    },
                    None,
                )

            def decir(telefono, texto):
                firmado(telefono, {"type": "text", "text": {"body": texto}})

            def tocar_plantilla(telefono, payload, texto):
                firmado(telefono, {"type": "button", "button": {"payload": payload, "text": texto}})

            def respuestas(telefono, desde=0):
                return [s for s in canal.salidas[desde:] if s["interlocutor"] == telefono]

            def plantillas_a(telefono, nombre_p):
                return [
                    s
                    for s in respuestas(telefono)
                    if s["contenido"].get("type") == "template" and s["contenido"]["name"] == nombre_p
                ]

            def textos_a(telefono, texto):
                return [s for s in respuestas(telefono) if texto_de(s["contenido"]) == texto]

            def payload_de(s, prefijo):
                c = s["contenido"]
                ids = list(c.get("quick_replies") or []) + [b["id"] for b in c.get("buttons") or []]
                return next(i for i in ids if i.startswith(prefijo))

            def en_crm(sentencia, *params):
                with psycopg.connect(DB) as con:
                    return con.execute(sentencia, params).fetchall()

            def autorizaciones(telefono):
                with store.conexion() as con:
                    return con.execute(
                        "SELECT finalidad, evidencia FROM autorizacion_envio "
                        "WHERE cuenta_id=%s AND interlocutor=%s AND finalidad='CAMPANA'",
                        (renaser, telefono),
                    ).fetchall()

            def importar(filas, nombre_lista, archivo, simular):
                params = {"marcaId": MARCA_RENASER, "simular": str(simular).lower()}
                if not simular:
                    params["nombre"] = nombre_lista
                return httpx.post(
                    base + "/api/admin/difusiones/listas",
                    params=params,
                    files={
                        "archivo": (
                            archivo,
                            escribir_xlsx(filas),
                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                        )
                    },
                    timeout=30,
                )

            def guardar_lista(filas, nombre_lista, archivo):
                r = importar(filas, nombre_lista, archivo, False)
                assert r.status_code == 200, r.text
                return r.json()["listaId"]

            def pedido(plantilla, listas, variables=None, evento=None, inscritos=False):
                cuerpo = {
                    "marcaId": MARCA_RENASER,
                    "cuentaId": None,
                    "plantilla": plantilla,
                    "idioma": "es",
                    "variables": variables if variables is not None else {"1": "{nombre}"},
                    "fuentes": {"listas": listas, "inscritosAnteriores": inscritos},
                }
                if evento:
                    cuerpo["eventoId"] = str(evento)
                return cuerpo

            def previa(cuerpo):
                return httpx.post(base + "/api/admin/difusiones/vista-previa", json=cuerpo, timeout=30)

            def confirmar(cuerpo, clave=None):
                return httpx.post(
                    base + "/api/admin/difusiones",
                    json=cuerpo,
                    headers={"Idempotency-Key": clave or str(nuevo_id())},
                    timeout=30,
                )

            def vista(difusion_id):
                r = httpx.get(base + f"/api/admin/difusiones/{difusion_id}", timeout=30)
                assert r.status_code == 200, r.text
                return r.json()

            async with ClienteCRM(
                base, SecretStr(TOKEN_DIF), frozenset({renaser}), permitir_http_local=True
            ) as crm:
                herramientas = HerramientasNegocio(store, crm)
                turnos = Turnos(store, Coordinador(settings), herramientas)
                atribuciones = Atribuciones(store, crm)
                respuestas_interes = InteresRespuestas(store, crm)
                conocimiento = ConocimientoCRM(store, crm, [renaser])

                async def correr():
                    for _ in range(40):
                        ocupado = await turnos.una_vez()
                        ocupado = await atribuciones.una_vez() or ocupado
                        ocupado = await respuestas_interes.una_vez() or ocupado
                        ocupado = await herramientas.una_vez() or ocupado
                        ocupado = await asyncio.to_thread(herramientas.notificar_una_vez) or ocupado
                        while envios.una_vez():
                            ocupado = True
                        if not ocupado:
                            break

                async def hasta(condicion, vueltas=40):
                    for _ in range(vueltas):
                        await asyncio.sleep(1)
                        await correr()
                        if condicion():
                            return True
                    return False

                async def quieto(segundos=4):
                    for _ in range(segundos):
                        await asyncio.sleep(1)
                        await correr()

                await conocimiento.una_vez()

                # --- D1: un .xlsx de 5 filas (3 sí, 1 no, 1 inválido): simular no guarda; guardar da aceptaron=3.
                lista_a = None
                filas_a = [
                    ["telefono", "acepto", "nombre", "fecha_aceptacion"],
                    ["+" + tel[0], "sí", "Ana Lista", "2026-12-01"],
                    ["+" + tel[1], "si", "Beto Lista", "2026-12-01"],
                    ["+" + tel[2], "x", "", "2026-12-01"],
                    ["+" + tel[3], "no", "Dani Lista", "2026-12-01"],
                    ["abc", "sí", "Inválido", "2026-12-01"],
                ]
                try:
                    simulada = importar(filas_a, "Lista A", "lista-a.xlsx", True)
                    assert simulada.status_code == 200, simulada.text
                    inf = simulada.json()
                    assert inf["simulacion"] is True and inf["listaId"] is None, inf
                    assert (inf["filas"], inf["aceptaron"], inf["noAceptaron"], inf["invalidos"]) == (
                        5,
                        3,
                        1,
                        1,
                    ), inf
                    assert not any(tel[n] in simulada.text for n in range(4)), "el informe trae teléfonos"
                    guardadas = httpx.get(
                        base + "/api/admin/difusiones/listas", params={"marcaId": MARCA_RENASER}
                    )
                    assert guardadas.json() == [], "simular guardó una lista"
                    lista_a = guardar_lista(filas_a, "Lista A", "lista-a.xlsx")
                    guardadas = httpx.get(
                        base + "/api/admin/difusiones/listas", params={"marcaId": MARCA_RENASER}
                    ).json()
                    assert [(g["id"], g["aceptaron"]) for g in guardadas] == [(lista_a, 3)], guardadas
                    aprobado(
                        "D1 un .xlsx de 5 filas (3 sí, 1 no, 1 inválido): simular informa 3/1/1 sin guardar ni "
                        "mostrar teléfonos; guardar deja la lista con aceptaron=3",
                        informe={
                            k: inf[k]
                            for k in ("filas", "aceptaron", "noAceptaron", "duplicados", "invalidos")
                        },
                    )
                except AssertionError as error:
                    fallido("D1", error)

                # --- D2: vista previa con la lista y una persona con baja en el CRM.
                try:
                    with psycopg.connect(DB) as con:
                        con.execute(
                            """INSERT INTO crm.asistente (id, evento_id, nombre, telefono_normalizado, estado,
                            creado_en, actualizado_en) VALUES (%s,%s,'Beto',%s,'BAJA',now(),now())""",
                            (nuevo_id(), ev["gratis"], "+" + tel[1]),
                        )
                    r = previa(pedido("recordatorio_unirse_al_grupo", [lista_a]))
                    assert r.status_code == 200, r.text
                    p = r.json()
                    assert p["publico"] == 2 and p["fuera"]["baja"] == 1 and p["fuera"]["noAcepto"] == 1, p
                    en_revision = previa(pedido("plantilla_en_revision", [lista_a]))
                    assert (
                        en_revision.status_code == 422
                        and en_revision.json()["code"] == "plantilla_no_aprobada"
                    ), en_revision.text
                    aprobado(
                        "D2 vista previa con la lista y una persona con baja: público 2, fuera.baja=1 y noAcepto=1; "
                        "una plantilla en revisión no se puede elegir (422)",
                        publico=p["publico"],
                        fuera=p["fuera"],
                        ejemplo=p["ejemplo"],
                    )
                except AssertionError as error:
                    fallido("D2", error)

                # --- D3: plantilla de utilidad sin evento: nombre de cada persona y respaldo «de nuevo»; la misma
                # Idempotency-Key no duplica.
                try:
                    cuerpo = pedido("recordatorio_unirse_al_grupo", [lista_a])
                    clave = str(nuevo_id())
                    uno = confirmar(cuerpo, clave)
                    assert uno.status_code == 201, uno.text
                    difusion_3 = uno.json()["id"]
                    otra = confirmar(cuerpo, clave)
                    assert otra.status_code == 201 and otra.json() == uno.json(), (uno.text, otra.text)
                    assert await hasta(
                        lambda: (
                            plantillas_a(tel[0], "recordatorio_unirse_al_grupo")
                            and plantillas_a(tel[2], "recordatorio_unirse_al_grupo")
                        )
                    ), vista(difusion_3)
                    await quieto()
                    ana = plantillas_a(tel[0], "recordatorio_unirse_al_grupo")
                    sin_nombre = plantillas_a(tel[2], "recordatorio_unirse_al_grupo")
                    assert len(ana) == 1 and len(sin_nombre) == 1, (len(ana), len(sin_nombre))
                    assert ana[0]["contenido"]["variables"] == {"1": "Ana"}, ana[0]["contenido"]
                    assert sin_nombre[0]["contenido"]["variables"] == {"1": "de nuevo"}, sin_nombre[0][
                        "contenido"
                    ]
                    assert not respuestas(tel[1]) and not respuestas(tel[3]), (
                        "salió a quien tiene baja o no aceptó"
                    )
                    v = vista(difusion_3)
                    assert (v["publico"], v["enviados"], v["enEspera"], v["respondieron"]) == (
                        2,
                        2,
                        0,
                        None,
                    ), v
                    aprobado(
                        "D3 recordatorio_unirse_al_grupo sin evento: sale a cada persona con su nombre y «de nuevo» a "
                        "la que no lo tiene; reconfirmar con la misma Idempotency-Key devuelve la misma difusión y no "
                        "duplica",
                        variables=[ana[0]["contenido"]["variables"], sin_nombre[0]["contenido"]["variables"]],
                        difusion=v,
                    )
                except AssertionError as error:
                    fallido("D3", error)

                # --- D4: invitacion_evento con eventoId, gratis y de pago.
                for k in ("gratis", "pago"):
                    try:
                        a, b, c = (
                            tel[10 if k == "gratis" else 20],
                            tel[11 if k == "gratis" else 21],
                            (tel[12 if k == "gratis" else 22]),
                        )
                        archivo = f"lista-{k}.xlsx"
                        filas_k = [
                            ["telefono", "acepto", "nombre"],
                            ["+" + a, "sí", f"Ana {k.capitalize()}"],
                            ["+" + b, "sí", f"Beto {k.capitalize()}"],
                            ["+" + c, "sí", f"Carla {k.capitalize()}"],
                        ]
                        lista_k = guardar_lista(filas_k, "Lista " + k, archivo)
                        with psycopg.connect(DB) as con:
                            con.execute(
                                """INSERT INTO crm.asistente (id, evento_id, nombre, telefono_normalizado, estado,
                                creado_en, actualizado_en) VALUES (%s,%s,'Carla',%s,'REGISTRADO',now(),now())""",
                                (nuevo_id(), ev[k], "+" + c),
                            )
                        cuerpo = pedido("invitacion_evento", [lista_k], evento=ev[k])
                        p = previa(cuerpo)
                        assert p.status_code == 200, p.text
                        assert p.json()["publico"] == 2 and p.json()["fuera"]["inscritos"] == 1, p.json()
                        creada = confirmar(cuerpo)
                        assert creada.status_code == 201, creada.text
                        difusion_k = creada.json()["id"]
                        assert await hasta(
                            lambda a=a, b=b: (
                                plantillas_a(a, "invitacion_evento") and plantillas_a(b, "invitacion_evento")
                            )
                        ), vista(difusion_k)
                        await quieto()
                        assert len(plantillas_a(a, "invitacion_evento")) == 1, respuestas(a)
                        assert len(plantillas_a(b, "invitacion_evento")) == 1, respuestas(b)
                        assert not respuestas(c), ("el inscrito recibió algo", respuestas(c))
                        invitacion_a = plantillas_a(a, "invitacion_evento")[0]
                        si = payload_de(invitacion_a, "INTERES_SI:")
                        no = payload_de(plantillas_a(b, "invitacion_evento")[0], "INTERES_NO:")
                        auts = autorizaciones(a)
                        assert len(auts) == 1, auts
                        evidencia = auts[0]["evidencia"]
                        assert evidencia["origen"] == "IMPORTADO_ACEPTO", evidencia
                        assert (
                            evidencia["evidencia"]["archivo"] == archivo and evidencia["evidencia"]["fila"]
                        ), evidencia
                        assert not autorizaciones(c), "el inscrito tiene una autorización"
                        aprobado(
                            f"D4 [{k}] invitacion_evento con eventoId: el bot recibe /v1/interes con evidencia "
                            "IMPORTADO_ACEPTO (archivo y fila) y manda la plantilla con INTERES_SI/INTERES_NO; el "
                            "inscrito del evento queda fuera (fuera.inscritos=1) y no recibe nada",
                            variables=invitacion_a["contenido"]["variables"],
                            origen=evidencia["origen"],
                            evidencia=evidencia["evidencia"],
                        )

                        antes = len(canal.salidas)
                        tocar_plantilla(a, si, "Sí, inscribirme")
                        await correr()
                        saludo = texto_de(respuestas(a, desde=antes)[-1]["contenido"])
                        assert saludo.startswith("¡Genial, Ana! 🎉"), saludo
                        with store.conexion() as con:
                            atribucion = con.execute(
                                """SELECT a.codigo FROM atribucion_campana a JOIN conversacion cv
                                ON cv.id=a.conversacion_id JOIN identidad_canal i ON i.id=cv.identidad_id
                                WHERE i.interlocutor=%s""",
                                (a,),
                            ).fetchall()
                        assert [x["codigo"] for x in atribucion] == [cod[k]], atribucion
                        if k == "gratis":
                            registro = await inscribir_y_confirmar(
                                crm, renaser, ev[k], dia[k], a, "Ana", True
                            )
                            await salir_del_crm(correr, registro)
                            detalle = "inscrita y confirmada (evento gratuito)"
                        else:
                            _, registro, inscripcion = await inscribir_completo(
                                crm, renaser, ev[k], dia[k], a, "Ana"
                            )
                            assert inscripcion.reason == "pago_pendiente", inscripcion
                            # La orden de pago de la campaña: la instrucción viene en la inscripción o, si el turno
                            # del «Sí» ya la abrió, ya está en el CRM.
                            ordenes = en_crm(
                                "SELECT codigo FROM crm.orden_pago WHERE evento_id=%s AND estado='PENDIENTE'",
                                ev[k],
                            )
                            codigo = (
                                inscripcion.instruccion_pago.codigo
                                if inscripcion.instruccion_pago
                                else (ordenes[0][0] if ordenes else None)
                            )
                            assert codigo, ("no hay orden de pago pendiente", inscripcion)
                            pagado = httpx.post(base + f"/api/admin/simulador-pagos/{codigo}/pagar")
                            assert pagado.text == "PROCESADO", pagado.text
                            await salir_del_crm(correr, registro)
                            detalle = "flujo de pago de la campaña (pago_pendiente, pagada con el simulador)"
                        inscrita = en_crm(
                            "SELECT estado FROM crm.asistente WHERE evento_id=%s AND telefono_normalizado=%s",
                            ev[k],
                            "+" + a,
                        )
                        assert inscrita, "Ana no quedó inscrita en el evento"
                        assert await hasta(lambda d=difusion_k: vista(d)["respondieron"] == 1), vista(
                            difusion_k
                        )
                        aprobado(
                            f"D4 [{k}] «Sí» saluda «¡Genial, Ana! 🎉», atribuye la campaña, sigue la inscripción "
                            f"({detalle}) y el detalle de la difusión da respondieron=1",
                            saludo=saludo,
                            estado_asistente=inscrita[0][0],
                            difusion=vista(difusion_k),
                        )

                        antes = len(canal.salidas)
                        tocar_plantilla(b, no, "Ahora no")
                        await correr()
                        respuesta_no = texto_de(respuestas(b, desde=antes)[-1]["contenido"])
                        assert respuesta_no == "¡Entendido, Beto! 🙌 Si cambias de idea, aquí estamos.", (
                            respuesta_no
                        )
                        assert await hasta(lambda d=difusion_k: vista(d)["respondieron"] == 2), vista(
                            difusion_k
                        )
                        aprobado(
                            f"D4 [{k}] «Ahora no» responde «¡Entendido, Beto! 🙌 Si cambias de idea, aquí estamos.» "
                            "y el detalle suma respondieron=2",
                            respuesta=respuesta_no,
                        )
                    except AssertionError as error:
                        fallido(f"D4 [{k}]", error)

                # --- D5: BAJA escrita al número: una sola confirmación; un envío posterior sale SUPRIMIDO.
                try:
                    persona = tel[0]
                    decir(persona, "BAJA")
                    await correr()
                    decir(persona, "BAJA")
                    await correr()
                    await quieto(2)
                    confirmaciones = textos_a(persona, CONFIRMACION_BAJA_DIF)
                    assert len(confirmaciones) == 1, [texto_de(s["contenido"]) for s in respuestas(persona)]
                    antes_plantillas = len(plantillas_a(persona, "recordatorio_unirse_al_grupo"))
                    segunda = confirmar(pedido("recordatorio_unirse_al_grupo", [lista_a]))
                    assert segunda.status_code == 201, segunda.text
                    difusion_5 = segunda.json()["id"]
                    assert await hasta(lambda: vista(difusion_5)["enEspera"] == 0), vista(difusion_5)
                    await quieto(2)
                    v = vista(difusion_5)
                    assert len(plantillas_a(persona, "recordatorio_unirse_al_grupo")) == antes_plantillas, (
                        "salió una plantilla a quien pidió la baja"
                    )
                    assert len(textos_a(persona, CONFIRMACION_BAJA_DIF)) == 1, "hubo más de una confirmación"
                    motivos = v.get("motivos") or {}
                    assert "SUPRIMIDO" in motivos or "baja" in motivos, v
                    aprobado(
                        "D5 una persona escribe BAJA (dos veces): recibe una sola vez «Listo ✅ No te volveremos a "
                        "escribir.» y un envío posterior de la difusión no le sale (el bot responde SUPRIMIDO)",
                        confirmaciones=len(confirmaciones),
                        difusion=v,
                    )
                except AssertionError as error:
                    fallido("D5", error)

                # --- D6: sin evidencia (directo al bot) y postulante (de punta a punta): RECHAZADO sin enviar.
                try:
                    sin_evidencia = {
                        "account_id": str(renaser),
                        "interlocutor": tel[30],
                        "nombre": "Sin Evidencia",
                        "difusion_envio_id": str(nuevo_id()),
                        "plantilla": {
                            "name": "recordatorio_unirse_al_grupo",
                            "language": "es",
                            "variables": {"1": "Sin"},
                        },
                        "consentimiento": {
                            "origen": "IMPORTADO_ACEPTO",
                            "texto": "Aceptó recibir mensajes",
                            "version": "excel-v1",
                            "aceptado_en": datetime.now(ZoneInfo("UTC")).isoformat(),
                            "evidencia": {"archivo": "lista.xlsx", "fila": "  "},
                        },
                    }
                    r = api.post(
                        "/v1/difusion",
                        json=sin_evidencia,
                        headers=consola | {"Idempotency-Key": sin_evidencia["difusion_envio_id"]},
                    )
                    assert r.status_code == 200, r.text
                    assert (r.json()["resultado"], r.json()["motivo"]) == ("RECHAZADO", "sin_permiso"), r.text
                    assert not respuestas(tel[30]) and not autorizaciones(tel[30]), "salió algo sin evidencia"
                    # Un postulante conocido por el bot: el CRM no lo conoce, así que lo pide y el bot lo rechaza.
                    with store.conexion() as con:
                        con.execute(
                            """INSERT INTO espera_postulante(id,ambito,cuenta_id,telefono,postulacion_ref,caduca_en,
                            consentimiento_tipo,consentimiento_version,consentimiento_texto,
                            consentimiento_aceptado_en) VALUES(%s,%s,%s,%s,'post-difusion',now()+interval '1 day',
                            'WHATSAPP','1.0','Acepto que RENASER me escriba por WhatsApp',now())""",
                            (nuevo_id(), AMBITO_DIF, renaser, "+" + tel[31]),
                        )
                    lista_c = guardar_lista(
                        [
                            ["telefono", "acepto", "nombre"],
                            ["+" + tel[31], "sí", "Pia Postulante"],
                            ["+" + tel[32], "sí", "Pablo Libre"],
                        ],
                        "Lista C",
                        "lista-c.xlsx",
                    )
                    creada = confirmar(pedido("recordatorio_unirse_al_grupo", [lista_c]))
                    assert creada.status_code == 201, creada.text
                    difusion_6 = creada.json()["id"]
                    assert await hasta(lambda: vista(difusion_6)["enEspera"] == 0), vista(difusion_6)
                    await quieto(2)
                    v = vista(difusion_6)
                    assert (
                        not respuestas(tel[31])
                        and len(plantillas_a(tel[32], "recordatorio_unirse_al_grupo")) == 1
                    )
                    assert (v["enviados"], v["noEnviados"]) == (1, 1), v
                    assert (v.get("motivos") or {}).get("postulante") == 1, v
                    aprobado(
                        "D6 sin evidencia (evidencia en blanco, directo a /v1/difusion): RECHAZADO sin_permiso, sin "
                        "mensaje ni autorización; un postulante conocido por el bot: RECHAZADO «postulante» sin "
                        "enviar, y el otro de la lista sí recibe",
                        difusion=v,
                    )
                except AssertionError as error:
                    fallido("D6", error)

                # --- D7: plantilla aprobada en el CRM pero no en la cuenta del bot.
                try:
                    lista_d = guardar_lista(
                        [["telefono", "acepto", "nombre"], ["+" + tel[35], "sí", "Gael Sin Plantilla"]],
                        "Lista D",
                        "lista-d.xlsx",
                    )
                    creada = confirmar(pedido("plantilla_solo_en_crm", [lista_d]))
                    assert creada.status_code == 201, creada.text
                    difusion_7 = creada.json()["id"]
                    assert await hasta(lambda: vista(difusion_7)["enEspera"] == 0), vista(difusion_7)
                    v = vista(difusion_7)
                    assert not respuestas(tel[35]), respuestas(tel[35])
                    assert (v["enviados"], v["noEnviados"]) == (0, 1), v
                    assert (v.get("motivos") or {}) == {"Falta la plantilla en la cuenta de Renaser": 1}, v
                    aprobado(
                        "D7 plantilla aprobada en el CRM pero no en la cuenta del bot: no sale y el motivo es «Falta la "
                        "plantilla en la cuenta de Renaser»",
                        difusion=v,
                    )
                except AssertionError as error:
                    fallido("D7", error)
                api.close()
                return resultados
    finally:
        if servidor:
            servidor.should_exit = True
        if proceso and proceso.poll() is None:
            proceso.terminate()
            try:
                proceso.wait(timeout=10)
            except subprocess.TimeoutExpired:
                proceso.kill()
                proceso.wait(timeout=5)
        store.cerrar()
        with psycopg.connect(BOT_DB, autocommit=True) as con:
            con.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(settings.database_schema)))


AMBITO_SEG = "renaser-seguimiento-ficticio"
TOKEN_SEG = "credencial-ficticia-seguimiento-http"
TOKEN_CONSOLA_SEG = "consola-ficticia-seguimiento-http"
PNID_SEG = "88410"
VISIBLE_SEG = "51928439941"


def en_crm_seg(sentencia, *params, escribe=False):
    """Una consulta (o un UPDATE con `escribe`) en la base del CRM de ensayo."""
    with psycopg.connect(DB) as con:
        cursor = con.execute(sentencia, params)
        return None if escribe else cursor.fetchall()


def aprobar_plantilla_seg(store, cuenta, nombre, cantidad, finalidad):
    with store.conexion() as con:
        con.execute(
            """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
            variables,fuente,valid_until) VALUES(%s,%s,%s,%s,'es','APROBADA',%s,%s,
            'ensayo',now()+interval '30 days')""",
            (nuevo_id(), AMBITO_SEG, cuenta, nombre, finalidad, [str(i) for i in range(1, cantidad + 1)]),
        )


async def probar_seguimiento(salida):
    """Calificación y Seguimiento de interesados (spec 031), de punta a punta y por HTTP real.

    Un bot real (la API de FastAPI en un hilo, canal falso) y un CRM real (el JAR). Dos eventos de Renaser, uno de pago
    y uno gratuito; los interesados los deja la landing (`PUT /api/interesados`), reciben el mensaje único y escriben al
    bot (webhook firmado, así hay ventana de 24 h). Después se atrasa en la base del CRM el día del mensaje y la
    última actividad (D-09: el mensaje único tiene que haber salido hace más de 3 días) y se espera al diario de
    calificación, que aquí corre cada 2 s. La bandeja se usa por HTTP: lista por marca, analizar, tomar, aprobar con
    edición, descartar, recalcular con comentario, «ya pagué» y «no me escriban».

    Límites: el analista es el falso del CRM (reconoce «cuánto cuesta», «dónde es», «ya pagué» y «no me escriban»);
    la IA real y el texto libre de la persona los cubre la evaluación del agent-service. Las plantillas se aprueban en
    la base del bot porque no hay Meta real, y el diario de calificación tiene un candado de 30 s: puede tardar.
    """
    sufijo = str(secrets.randbelow(10**5)).zfill(5)
    tel = {n: f"519{sufijo}3{n:02d}" for n in range(1, 10)}
    renaser = nuevo_id()
    nombres = {"pago": "Taller de pago de seguimiento", "gratis": "Taller gratuito de seguimiento"}
    ev = {k: nuevo_id() for k in nombres}
    dia = {k: nuevo_id() for k in nombres}
    camp = {k: nuevo_id() for k in nombres}
    cod = {k: "".join(secrets.choice("23456789abcdefghjkmnpqrstvwxyz") for _ in range(8)) for k in nombres}
    slug = {k: "bienvenida-" + str(ev[k]) for k in nombres}
    puerto_bot, puerto = puerto_libre("E2E_PUERTO_BOT"), puerto_libre("E2E_PUERTO_CRM")
    base_bot, base = f"http://127.0.0.1:{puerto_bot}", f"http://127.0.0.1:{puerto}"
    settings = Settings(
        _env_file=None,
        environment="test",
        database_url=SecretStr(BOT_DB),
        database_schema="http_seguimiento_" + nuevo_id().hex,
        burst_seconds=0,
        channel_mode="fake",
        crm_base_url=base,
        crm_token=SecretStr(TOKEN_SEG),
        crm_cuentas=frozenset({renaser}),
        crm_permitir_http_local=True,
        consola_token=SecretStr(TOKEN_CONSOLA_SEG),
        clave_tokens=SecretStr(base64.b64encode(os.urandom(32)).decode()),
    )
    aplicar(settings)
    store = Almacen(settings)
    store.abrir()
    servidor, proceso, resultados = None, None, []

    def aprobado(caso, **extra):
        resultados.append({"caso": caso, "estado": "APROBADO", **extra})

    try:
        with store.conexion() as con:
            con.execute(
                """INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase,principal,nombre,numero_visible)
                VALUES(%s,%s,%s,'NUEVO',true,'Renaser',%s)""",
                (renaser, AMBITO_SEG, PNID_SEG, VISIBLE_SEG),
            )
            con.execute(CALENDARIO_ABIERTO, (renaser,))
        app = crear_app(settings, store)
        servidor = uvicorn.Server(uvicorn.Config(app, host="127.0.0.1", port=puerto_bot, log_level="warning"))
        threading.Thread(target=servidor.run, daemon=True).start()
        assert esperar(lambda: responde(base_bot + "/health/live"), 20), "API del bot no inició"
        assert aprovisionar(store, settings), "no quedó lista la consola del equipo"
        api = httpx.Client(base_url=base_bot, timeout=30)

        permisos = [
            {
                "token_sha256": hashlib.sha256(TOKEN_SEG.encode()).hexdigest(),
                "ambito": AMBITO_SEG,
                "cuentas": [str(renaser)],
                "eventos": [str(e) for e in ev.values()],
                "scopes": [
                    "crm:knowledge:read",
                    "crm:identity",
                    "crm:operations",
                    "crm:operations:read",
                    "crm:records:read",
                    "crm:attendance:read",
                    "crm:tickets:read",
                    "crm:capture",
                    "crm:capture:read",
                ],
            }
        ]
        numeros_envio = [{"phone_number_id": PNID_SEG, "account_id": str(renaser), "fase": "NUEVO"}]
        extra = [
            "--renaser.gestion-eventos=true",
            f"--renaser.meta.phone-number-id={PNID_SEG}",
            "--renaser.conversacion.envios.habilitado=true",
            f"--renaser.conversacion.envios.ambito={AMBITO_SEG}",
            "--renaser.conversacion.envios.numeros=" + json.dumps(numeros_envio),
            f"--renaser.conversacion.envios.base-url={base_bot}",
            f"--renaser.conversacion.envios.token={TOKEN_CONSOLA_SEG}",
            "--renaser.conversacion.envios.permitir-http-local=true",
            f"--renaser.campanas.api-base=https://127.0.0.1:{puerto}",
            "--renaser.archivos.secreto=secreto-de-ensayo-de-enlaces",
            "--renaser.interesados.intervalo-ms=1000",
            "--renaser.interesados.plazo=10m",
            # Seguimiento (spec 031): el analista es el falso (modo del agente = fake); el diario de calificación corre
            # cada 2 s (con su candado de 30 s) y el de lectura queda apagado: la lectura se pide con «Analizar».
            "--renaser.seguimiento.habilitado=true",
            "--renaser.seguimiento.cron-calificacion=*/2 * * * * *",
            "--renaser.seguimiento.cron-lectura=-",
            "--renaser.seguimiento.intervalo=1s",
        ]
        args = argumentos_crm(puerto, salida, permisos, envio_ms=400, inbox_ms=400, extra=extra)
        with (salida / "java-seguimiento.log").open("w") as log:
            proceso = subprocess.Popen(
                args,
                cwd=ROOT,
                stdout=log,
                stderr=subprocess.STDOUT,
                env={
                    "PATH": os.environ.get("PATH", "/usr/bin:/bin"),
                    "LANG": "C.UTF-8",
                    "TZ": "America/Lima",
                },
            )

            def crm_listo():
                if proceso.poll() is not None:
                    raise RuntimeError("Java del seguimiento terminó antes de estar listo")
                return responde(base + "/actuator/health")

            assert esperar(crm_listo, 90, 0.4), "Java del seguimiento no inició"
            activar = httpx.post(
                base + "/api/admin/cobros/cuentas",
                json={
                    "proveedor": "SIMULADOR",
                    "alias": "Cuenta de ensayo",
                    "referenciaCredenciales": SECRETO_SIMULADOR,
                },
            )
            assert activar.status_code in (201, 409), activar.text

            with psycopg.connect(DB) as con:
                for k in nombres:
                    pago = k == "pago"
                    crear_evento(con, ev[k], dia[k], nombres[k])
                    con.execute(
                        """INSERT INTO crm.campana (id, evento_id, dia_evento_id, nombre, codigo, estado,
                        ruta_activa, creado_por, creado_en, actualizado_en"""
                        + (", acceso, precio, moneda, modo_cobro)" if pago else ")")
                        + """ VALUES (%s,%s,%s,%s,%s,'ACTIVA',false,'ensayo',now(),now()"""
                        + (",'PAGO',30.00,'PEN','CRM')" if pago else ")"),
                        (camp[k], ev[k], dia[k], "Campaña " + nombres[k], cod[k]),
                    )
                    con.execute(
                        "INSERT INTO crm.campana_dia (campana_id, dia_evento_id) VALUES (%s,%s)",
                        (camp[k], dia[k]),
                    )
            marca = en_crm_seg("SELECT marca_id FROM crm.evento WHERE id=%s", ev["pago"])[0][0]
            assert en_crm_seg("SELECT marca_id FROM crm.evento WHERE id=%s", ev["gratis"])[0][0] == marca

            for nombre_p, cantidad in {
                "entrada_dia": 3,
                "recordatorio_evento": 4,
                "ubicacion_evento": 2,
                "encuesta_post_evento": 2,
            }.items():
                aprobar_plantilla_seg(store, renaser, nombre_p, cantidad, "TRAMITE")
            aprobar_plantilla_seg(store, renaser, "interes_evento", 2, "CAMPANA")
            aprobar_plantilla_seg(store, renaser, "interes_evento_dia", 3, "CAMPANA")

            canal = CanalQueAnota()
            envios = Despachador(store, canal)

            def decir(telefono, texto):
                firmar_y_enviar(
                    api,
                    settings,
                    PNID_SEG,
                    {
                        "id": "wamid.seg." + str(nuevo_id()),
                        "from": telefono,
                        "timestamp": str(int(ahora().timestamp())),
                        "type": "text",
                        "text": {"body": texto},
                    },
                    None,
                )

            def salidas_a(telefono, desde=0):
                return [s for s in canal.salidas[desde:] if s["interlocutor"] == telefono]

            def con_texto(telefono, texto, desde=0):
                return [
                    s
                    for s in salidas_a(telefono, desde)
                    if texto in json.dumps(s["contenido"], ensure_ascii=False)
                ]

            def ofrecimientos(telefono):
                return [
                    s
                    for s in salidas_a(telefono)
                    if s["contenido"].get("type") == "template"
                    and s["contenido"]["name"].startswith("interes_evento")
                ]

            def mensajes_crm(telefono):
                filas = en_crm_seg(
                    "SELECT estado, resultado FROM crm.interes_mensaje WHERE telefono_normalizado=%s ORDER BY creado_en",
                    "+" + telefono,
                )
                return [dict(zip(("estado", "resultado"), f, strict=True)) for f in filas]

            def poner(telefono, evento, nombre):
                return httpx.put(
                    base + "/api/interesados",
                    json={
                        "eventoSlug": slug[evento],
                        "nombre": nombre,
                        "telefono": "+" + telefono,
                        "etapa": "DATOS",
                        "consentimiento": {
                            "aceptado": True,
                            "textoVersion": "2026-11-v1",
                            "textoAceptado": TEXTO_LANDING,
                        },
                        "origen": {
                            "utm_source": "meta",
                            "utm_campaign": "ensayo-seguimiento",
                            "campana": cod[evento],
                        },
                    },
                    headers={"X-Forwarded-For": "198.51.100." + str(int(telefono[-2:]) + 1)},
                )

            def interesado_id(telefono, evento):
                return en_crm_seg(
                    "SELECT id FROM crm.interesado_landing WHERE telefono_normalizado=%s AND evento_id=%s",
                    "+" + telefono,
                    ev[evento],
                )[0][0]

            def atrasar(telefono, minutos):
                """Acelera el plazo del mensaje único (el mínimo del CRM es de 10 minutos)."""
                en_crm_seg(
                    """UPDATE crm.interesado_landing SET ultima_actividad = now() - make_interval(mins => %s)
                    WHERE telefono_normalizado=%s""",
                    minutos,
                    "+" + telefono,
                    escribe=True,
                )

            def atrasar_mensaje_y_actividad(telefono, dias=4):
                """D-09: el mensaje único salió hace `dias` días y la persona no se movió desde entonces."""
                en_crm_seg(
                    """UPDATE crm.interes_mensaje SET debido_en = now() - make_interval(days => %s)
                    WHERE telefono_normalizado=%s""",
                    dias,
                    "+" + telefono,
                    escribe=True,
                )
                en_crm_seg(
                    """UPDATE crm.interesado_landing SET ultima_actividad = now() - make_interval(days => %s)
                    WHERE telefono_normalizado=%s""",
                    dias,
                    "+" + telefono,
                    escribe=True,
                )

            def lista(**filtros):
                r = httpx.get(base + "/api/admin/seguimiento", params={"marcaId": str(marca), **filtros})
                assert r.status_code == 200, r.text
                return r.json()["items"]

            def caso(identificador):
                r = httpx.get(base + f"/api/admin/seguimiento/{identificador}")
                assert r.status_code == 200, r.text
                return r.json()

            def accion(identificador, nombre_accion, cuerpo=None, operador=None):
                cabeceras = {"X-Operador": operador} if operador else {}
                return httpx.post(
                    base + f"/api/admin/seguimiento/{identificador}/{nombre_accion}",
                    json=cuerpo,
                    headers=cabeceras,
                )

            async with ClienteCRM(
                base, SecretStr(TOKEN_SEG), frozenset({renaser}), permitir_http_local=True
            ) as crm:
                herramientas = HerramientasNegocio(store, crm)
                turnos = Turnos(store, Coordinador(settings), herramientas)
                atribuciones = Atribuciones(store, crm)
                respuestas_interes = InteresRespuestas(store, crm)
                conocimiento = ConocimientoCRM(store, crm, [renaser])

                async def correr():
                    for _ in range(40):
                        ocupado = await turnos.una_vez()
                        ocupado = await atribuciones.una_vez() or ocupado
                        ocupado = await respuestas_interes.una_vez() or ocupado
                        ocupado = await herramientas.una_vez() or ocupado
                        ocupado = await asyncio.to_thread(herramientas.notificar_una_vez) or ocupado
                        while envios.una_vez():
                            ocupado = True
                        if not ocupado:
                            break

                async def hasta(condicion, vueltas=30):
                    for _ in range(vueltas):
                        await asyncio.sleep(1)
                        await correr()
                        if condicion():
                            return True
                    return False

                await conocimiento.una_vez()

                # --- Los interesados: el mensaje único sale, la persona escribe al bot (ventana de 24 h).
                personas = {
                    1: ("pago", "Ana", "Hola, cuánto cuesta y dónde es?"),
                    2: ("gratis", "Beto", "Hola, dónde es el taller?"),
                    3: ("gratis", "Carla", "Hola, cuánto cuesta?"),
                    4: ("pago", "Diana", "Hola, ya pagué por Yape"),
                    5: ("gratis", "Elio", "Por favor no me escriban más"),
                    6: ("pago", "Fabio", "Hola, cuánto cuesta?"),
                }
                for n, (evento, nombre_p, _) in personas.items():
                    assert poner(tel[n], evento, nombre_p).status_code == 202
                    atrasar(tel[n], 11)
                assert await hasta(
                    lambda: (
                        all(len(ofrecimientos(tel[n])) == 1 for n in personas)
                        and all(mensajes_crm(tel[n])[0]["estado"] == "ENVIADO" for n in personas)
                    ),
                    40,
                ), {n: mensajes_crm(tel[n]) for n in personas}
                assert all(s["cuenta_externa"] == PNID_SEG for n in personas for s in ofrecimientos(tel[n]))

                # Diana se inscribe en el evento de pago y deja la orden pendiente: el pago pendiente sigue en seguimiento.
                _, registro_diana, inscripcion = await inscribir_completo(
                    crm, renaser, ev["pago"], dia["pago"], tel[4], "Diana"
                )
                assert inscripcion.reason == "pago_pendiente" and inscripcion.instruccion_pago, inscripcion
                for n, (_, _, texto) in personas.items():
                    decir(tel[n], texto)
                    await correr()
                # Fabio es el único cuyo mensaje único sigue «reciente» (menos de 3 días): no entra a la bandeja.
                for n in personas:
                    if n != 6:
                        atrasar_mensaje_y_actividad(tel[n])
                ids = {n: interesado_id(tel[n], personas[n][0]) for n in personas}
                estado_diana = en_crm_seg("SELECT estado FROM crm.interesado_landing WHERE id=%s", ids[4])[0][
                    0
                ]
                assert estado_diana == "INSCRITO", estado_diana

                # --- El diario de calificación (cada 2 s, con candado de 30 s) deja el puntaje y el caso de cada uno.
                def calificados():
                    filas = en_crm_seg(
                        "SELECT interesado_id FROM crm.seguimiento_caso WHERE interesado_id = ANY(%s)",
                        [ids[n] for n in personas],
                    )
                    return len(filas) >= 5

                assert await hasta(calificados, 100), "el diario de calificación no dejó los casos"
                en_bandeja = {c["id"]: c for c in lista()}
                assert set(en_bandeja) >= {str(ids[n]) for n in (1, 2, 3, 4, 5)}, list(en_bandeja)
                assert str(ids[6]) not in en_bandeja, (
                    "Fabio (mensaje de hace menos de 3 días) no debe aparecer"
                )
                totales = [c["puntaje"]["total"] for c in lista()]
                assert totales == sorted(totales, reverse=True), totales
                assert all(c["estado"] == "SIN_ANALISIS" for c in en_bandeja.values())
                assert {en_bandeja[str(ids[n])]["acceso"] for n in (1, 4)} == {"PAGO"}
                assert {en_bandeja[str(ids[n])]["acceso"] for n in (2, 3, 5)} == {"GRATIS"}
                del_pago = {c["id"] for c in lista(eventoId=str(ev["pago"]))}
                assert {str(ids[1]), str(ids[4])} <= del_pago and str(ids[2]) not in del_pago, del_pago
                assert en_bandeja[str(ids[1])]["puntaje"]["desglose"], en_bandeja[str(ids[1])]
                aprobado(
                    "la bandeja de la marca lista, ordenada por puntaje, a quienes recibieron el mensaje único hace más de "
                    "3 días (evento de pago y gratuito, con su filtro por evento); quien lo recibió hace menos no aparece",
                    puntajes={c["nombre"]: c["puntaje"]["total"] for c in en_bandeja.values()},
                )

                # --- «Analizar»: deja la lectura en la cola y el analista del CRM la va haciendo de a una.
                analizar = httpx.post(base + "/api/admin/seguimiento/analizar", json={"marcaId": str(marca)})
                assert analizar.status_code == 202 and analizar.json()["encoladas"] >= 5, analizar.text

                def leidos():
                    return all(caso(ids[n])["estado"] != "SIN_ANALISIS" for n in (1, 2, 3, 4, 5))

                assert await hasta(leidos, 60), {n: caso(ids[n])["estado"] for n in (1, 2, 3, 4, 5)}

                # (a) Evento de pago: etiquetas con la frase real, borrador en texto (hay ventana), tomar y aprobar editado.
                ana = caso(ids[1])
                codigos = {e["codigo"]: e["frase"] for e in ana["etiquetas"]}
                assert set(codigos) >= {"duda_precio", "pide_fecha_o_lugar"}, ana["etiquetas"]
                assert "cuánto cuesta" in codigos["duda_precio"].lower(), codigos
                assert ana["estado"] == "BORRADOR" and ana["borrador"]["modalidad"] == "TEXTO", ana
                assert "Ana" in ana["borrador"]["texto"] and ana["acceso"] == "PAGO"
                tomado = accion(ids[1], "tomar", operador="Lucia")
                assert tomado.status_code == 200 and tomado.json()["tomadoPor"] == "Lucia", tomado.text
                otro = accion(ids[1], "aprobar", {"texto": "Hola Ana"}, operador="Mario")
                assert otro.status_code == 409 and otro.json()["code"] == "caso_tomado_por_otra_persona", (
                    otro.text
                )
                texto_ana = f"Hola Ana, el {nombres['pago']} cuesta S/ 30.00 y es en el Local de ensayo. ¿Te inscribo?"
                antes = len(canal.salidas)
                ok = accion(ids[1], "aprobar", {"texto": texto_ana}, operador="Lucia")
                assert ok.status_code == 200, ok.text
                assert (
                    ok.json()["estado"] == "ENVIADO" and ok.json()["ultimoEnvio"]["resultado"] == "MENSAJE"
                ), ok.json()
                await correr()
                enviados = con_texto(tel[1], texto_ana, antes)
                assert len(enviados) == 1 and enviados[0]["cuenta_externa"] == PNID_SEG, salidas_a(
                    tel[1], antes
                )
                repetido = accion(ids[1], "aprobar", {"texto": texto_ana}, operador="Lucia")
                assert repetido.status_code == 409 and repetido.json()["code"] == "caso_cerrado", (
                    repetido.text
                )
                await correr()
                assert len(con_texto(tel[1], texto_ana, antes)) == 1
                assert (
                    en_crm_seg("SELECT count(*) FROM crm.seguimiento_caso WHERE interesado_id=%s", ids[1])[0][
                        0
                    ]
                    == 1
                )
                aprobado(
                    "(a) evento de pago: etiquetas con la frase real, borrador, tomar (otra persona no aprueba), aprobar "
                    "con el texto editado: sale UNA vez por el número del evento y el caso queda ENVIADO; aprobar de nuevo "
                    "da 409 caso_cerrado",
                    etiquetas=codigos,
                    texto=texto_ana,
                )

                # (b) Evento gratuito: recalcular con comentario, aprobar el borrador tal cual y descartar a otra persona.
                beto = caso(ids[2])
                assert beto["estado"] == "BORRADOR" and beto["acceso"] == "GRATIS", beto
                recalcular = accion(
                    ids[2], "recalcular", {"comentario": "Preguntó por la sede: confirma la dirección."}
                )
                assert recalcular.status_code == 202 and recalcular.json()["analisisEnCola"] is True, (
                    recalcular.text
                )
                assert await hasta(
                    lambda: caso(ids[2])["analisisEnCola"] is False and len(caso(ids[2])["comentarios"]) == 1,
                    30,
                ), caso(ids[2])
                assert (
                    en_crm_seg("SELECT count(*) FROM crm.seguimiento_caso WHERE interesado_id=%s", ids[2])[0][
                        0
                    ]
                    == 1
                ), "recalcular no duplica filas"
                texto_beto = caso(ids[2])["borrador"]["texto"]
                antes = len(canal.salidas)
                ok = accion(ids[2], "aprobar", {"texto": texto_beto}, operador="Lucia")
                assert ok.status_code == 200 and ok.json()["estado"] == "ENVIADO", ok.text
                await correr()
                assert con_texto(tel[2], texto_beto, antes)
                assert all(s["cuenta_externa"] == PNID_SEG for s in salidas_a(tel[2], antes))
                antes = len(canal.salidas)
                descartado = accion(ids[3], "descartar", {"motivo": "No es el momento"}, operador="Lucia")
                assert descartado.status_code == 200 and descartado.json()["estado"] == "DESCARTADO", (
                    descartado.text
                )
                await correr()
                assert not salidas_a(tel[3], antes), "descartar no envía nada"
                assert {c["id"] for c in lista(estado="DESCARTADO")} == {str(ids[3])}
                aprobado(
                    "(b) evento gratuito: recalcular con comentario (queda en la bitácora, una sola fila), aprobar el "
                    "borrador sale por el número del evento; descartar a otra persona no envía nada y queda DESCARTADO",
                    comentario=caso(ids[2])["comentarios"][0]["texto"],
                )

                # (c) «Ya pagué» con la orden pendiente: texto amable fijo, sin oferta, y hay que verificar el pago.
                diana = caso(ids[4])
                assert "dice_que_ya_pago" in {e["codigo"] for e in diana["etiquetas"]}, diana
                assert diana["verificarPago"] is True and diana["estado"] == "BORRADOR", diana
                esperado = "¡Gracias, Diana! Estamos validando tu pago y te confirmamos apenas se refleje."
                assert diana["borrador"]["texto"] == esperado, diana["borrador"]
                assert diana["validacion"]["resultado"] == "REVISION", diana["validacion"]
                pendientes = en_crm_seg(
                    "SELECT count(*) FROM crm.orden_pago WHERE asistente_id=%s AND estado='PENDIENTE'",
                    registro_diana,
                )[0][0]
                assert pendientes == 1, pendientes
                antes = len(canal.salidas)
                ok = accion(ids[4], "aprobar", {"texto": esperado}, operador="Lucia")
                assert ok.status_code == 200 and ok.json()["estado"] == "ENVIADO", ok.text
                await correr()
                assert con_texto(tel[4], esperado, antes)
                aprobado(
                    "(c) «ya pagué» con la orden pendiente: etiqueta dice_que_ya_pago, texto amable fijo, verificarPago y "
                    "REVISION; al aprobar sale ese texto",
                    borrador=esperado,
                )

                # (d) «No me escriban»: el caso queda BLOQUEADO, no se puede tomar ni aprobar y el bot no recibe nada.
                elio = caso(ids[5])
                assert elio["estado"] == "BLOQUEADO" and elio["motivoBloqueo"], elio
                # Decisión del 11/11/2026: frase inequívoca = regla determinista (sin IA) que registra la BAJA.
                assert elio["validacion"]["regla"] == "BAJA_AUTOMATICA", elio
                baja = en_crm_seg(
                    "SELECT count(*) FROM crm.supresion_global WHERE telefono_normalizado = %s", "+" + tel[5]
                )
                assert baja[0][0] == 1, "la baja de Elio no quedó registrada en supresion_global"
                antes = len(canal.salidas)
                tomar = accion(ids[5], "tomar", operador="Lucia")
                assert tomar.status_code == 409 and tomar.json()["code"] == "caso_bloqueado", tomar.text
                aprobar = accion(ids[5], "aprobar", {"texto": "Hola Elio, ¿te cuento más?"}, operador="Lucia")
                assert aprobar.status_code == 409 and aprobar.json()["code"] == "caso_bloqueado", aprobar.text
                await correr()
                assert not salidas_a(tel[5], antes), "al bloqueado no se le escribe"
                aprobado(
                    "(d) «no me escriban»: caso BLOQUEADO con su motivo; tomar y aprobar dan 409 caso_bloqueado y el bot no "
                    "recibe nada",
                    motivo=elio["motivoBloqueo"],
                )

                acierto = httpx.get(base + "/api/admin/seguimiento/acierto", params={"marcaId": str(marca)})
                assert acierto.status_code == 200 and "rangos" in acierto.json(), acierto.text
                api.close()
                return resultados
    finally:
        if servidor:
            servidor.should_exit = True
        if proceso and proceso.poll() is None:
            proceso.terminate()
            try:
                proceso.wait(timeout=10)
            except subprocess.TimeoutExpired:
                proceso.kill()
                proceso.wait(timeout=5)
        store.cerrar()
        with psycopg.connect(BOT_DB, autocommit=True) as con:
            con.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(settings.database_schema)))


AMBITO_MARCAS = "renaser-marcas-ficticio"
TOKEN_MARCAS = "credencial-ficticia-marcas-http"
TOKEN_CONSOLA_MARCAS = "consola-ficticia-marcas-http"
PNID_MARCAS = "88310"
VISIBLE_MARCAS = "51928439931"
ID_ESCUELA = "0192a000-0000-7000-8000-000000000002"


async def probar_marcas(salida):
    """Marcas en eventos, campañas y atribución (spec 029, fase 2), por HTTP real de punta a punta.

    Un bot real (la API de FastAPI en un hilo, canal falso) y un CRM real (el JAR, con el portafolio de Meta falso):
    marca creada -> cuentas sincronizadas y asignadas (dos Instagram de marcas distintas y el número del bot) ->
    un evento de pago y uno gratuito en la marca, con los números propuestos por la marca -> en cada campaña, dos
    variantes de cuentas de marcas distintas -> un registro por cada variante (landing) y una conversación por el
    número del evento (chat) -> atribución por marca y cuenta.

    Límites: el portafolio de Meta es el falso del propio CRM (no llama a Meta) y el pago de la entrada no se
    completa: aquí se prueba a quién se le atribuye cada registro, no el cobro (eso lo cubren los casos de pago).
    """
    sufijo = str(secrets.randbelow(10**5)).zfill(5)
    tel = {n: f"519{sufijo}1{n:02d}" for n in range(1, 13)}
    cuenta = nuevo_id()
    puerto_bot, puerto = puerto_libre("E2E_PUERTO_BOT"), puerto_libre("E2E_PUERTO_CRM")
    base_bot, base = f"http://127.0.0.1:{puerto_bot}", f"http://127.0.0.1:{puerto}"
    settings = Settings(
        _env_file=None,
        environment="test",
        database_url=SecretStr(BOT_DB),
        database_schema="http_marcas_" + nuevo_id().hex,
        burst_seconds=0,
        channel_mode="fake",
        crm_base_url=base,
        crm_token=SecretStr(TOKEN_MARCAS),
        crm_cuentas=frozenset({cuenta}),
        crm_permitir_http_local=True,
        consola_token=SecretStr(TOKEN_CONSOLA_MARCAS),
        clave_tokens=SecretStr(base64.b64encode(os.urandom(32)).decode()),
    )
    aplicar(settings)
    store = Almacen(settings)
    store.abrir()
    servidor, proceso, resultados = None, None, []

    def aprobado(caso, **extra):
        resultados.append({"caso": caso, "estado": "APROBADO", **extra})

    try:
        with store.conexion() as con:
            con.execute(
                """INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase,principal,nombre,numero_visible)
                VALUES(%s,%s,%s,'NUEVO',true,'Escuela',%s)""",
                (cuenta, AMBITO_MARCAS, PNID_MARCAS, VISIBLE_MARCAS),
            )
            con.execute(CALENDARIO_ABIERTO, (cuenta,))
        app = crear_app(settings, store)
        servidor = uvicorn.Server(uvicorn.Config(app, host="127.0.0.1", port=puerto_bot, log_level="warning"))
        threading.Thread(target=servidor.run, daemon=True).start()
        assert esperar(lambda: responde(base_bot + "/health/live"), 20), "API del bot no inició"
        assert aprovisionar(store, settings), "no quedó lista la consola del equipo"
        api = httpx.Client(base_url=base_bot, timeout=30)

        permisos = [
            {
                "token_sha256": hashlib.sha256(TOKEN_MARCAS.encode()).hexdigest(),
                "ambito": AMBITO_MARCAS,
                "cuentas": [str(cuenta)],
                "eventos": "*",
                "scopes": [
                    "crm:knowledge:read",
                    "crm:identity",
                    "crm:operations",
                    "crm:operations:read",
                    "crm:records:read",
                    "crm:attendance:read",
                    "crm:tickets:read",
                    "crm:capture",
                    "crm:capture:read",
                ],
            }
        ]
        numeros_envio = [{"phone_number_id": PNID_MARCAS, "account_id": str(cuenta), "fase": "NUEVO"}]
        extra = [
            "--renaser.gestion-eventos=true",
            f"--renaser.meta.phone-number-id={PNID_MARCAS}",
            "--renaser.conversacion.envios.habilitado=true",
            f"--renaser.conversacion.envios.ambito={AMBITO_MARCAS}",
            "--renaser.conversacion.envios.numeros=" + json.dumps(numeros_envio),
            f"--renaser.conversacion.envios.base-url={base_bot}",
            f"--renaser.conversacion.envios.token={TOKEN_CONSOLA_MARCAS}",
            "--renaser.conversacion.envios.permitir-http-local=true",
            f"--renaser.campanas.api-base=https://127.0.0.1:{puerto}",
            "--renaser.archivos.secreto=secreto-de-ensayo-de-enlaces",
            # El portafolio de Meta del propio CRM (el falso): páginas, Instagram y cuentas de anuncios.
            "--renaser.marcas.meta.habilitado=true",
            "--renaser.marcas.meta.modo=fake",
        ]
        args = argumentos_crm(puerto, salida, permisos, envio_ms=400, inbox_ms=400, extra=extra)
        with (salida / "java-marcas.log").open("w") as log:
            proceso = subprocess.Popen(
                args,
                cwd=ROOT,
                stdout=log,
                stderr=subprocess.STDOUT,
                env={
                    "PATH": os.environ.get("PATH", "/usr/bin:/bin"),
                    "LANG": "C.UTF-8",
                    "TZ": "America/Lima",
                },
            )

            def crm_listo():
                if proceso.poll() is not None:
                    raise RuntimeError("Java de las marcas terminó antes de estar listo")
                return responde(base + "/actuator/health")

            assert esperar(crm_listo, 90, 0.4), "Java de las marcas no inició"
            activar = httpx.post(
                base + "/api/admin/cobros/cuentas",
                json={
                    "proveedor": "SIMULADOR",
                    "alias": "Cuenta de ensayo",
                    "referenciaCredenciales": SECRETO_SIMULADOR,
                },
            )
            assert activar.status_code in (201, 409), activar.text

            # --- 1. Marca creada, cuentas sincronizadas y asignadas.
            creada = httpx.post(base + "/api/admin/marcas", json={"nombre": "Marca e2e " + sufijo})
            assert creada.status_code == 201, creada.text
            marca = creada.json()["id"]
            sincronizada = httpx.post(base + "/api/admin/cuentas-meta/sincronizar")
            assert sincronizada.status_code == 200, sincronizada.text
            cuentas = httpx.get(base + "/api/admin/cuentas-meta").json()["cuentas"]

            def de_instagram(usuario):
                return next(c for c in cuentas if c["tipo"] == "instagram" and c["usuario"] == usuario)

            ig_propia, ig_ajena = de_instagram("paraisorenaser"), de_instagram("escuelarenaser")
            for c, destino in ((ig_propia, marca), (ig_ajena, ID_ESCUELA)):
                asignada = httpx.put(
                    base + f"/api/admin/cuentas-meta/instagram/{c['id']}/marca", json={"marcaId": destino}
                )
                assert asignada.status_code == 204, asignada.text
            numero = httpx.put(
                base + f"/api/admin/cuentas-meta/whatsapp/{cuenta}/marca", json={"marcaId": marca}
            )
            assert numero.status_code == 204, numero.text
            aprobado(
                "Marca creada, cuentas sincronizadas y asignadas: un Instagram a la marca, otro a Escuela Renaser "
                "y el número del bot a la marca"
            )

            # --- 2. Un evento de pago y uno gratuito en la marca; el número se propone desde la marca.
            propuestos = httpx.get(base + "/api/admin/eventos/numeros-propuestos", params={"marcaId": marca})
            assert propuestos.status_code == 200, propuestos.text
            assert [n["cuentaId"] for n in propuestos.json()] == [str(cuenta)], propuestos.text
            eventos = {}
            fecha = (datetime.now() + timedelta(days=4)).date().isoformat()
            for clave, nombre, pago in (
                ("pago", "Retiro de pago e2e", True),
                ("gratis", "Taller gratis e2e", False),
            ):
                condiciones = (
                    {"acceso": "PAGO", "precio": 30, "moneda": "PEN", "modoCobro": "CRM"} if pago else {}
                )
                alta = httpx.post(
                    base + "/api/admin/altas",
                    headers={"Idempotency-Key": str(nuevo_id())},
                    json={
                        "evento": {
                            "nombre": f"{nombre} {sufijo}",
                            "quienDirige": "Ana Torres",
                            "marcaId": marca,
                        },
                        "campana": {
                            "dias": [{"fecha": fecha, "inicio": "09:00", "fin": "18:00"}],
                            "ciudad": "Lima",
                            "sede": "Local de ensayo",
                            "direccion": "Av. Ejército 101",
                            **condiciones,
                        },
                        "prepararConIA": False,
                    },
                )
                assert alta.status_code == 201, alta.text
                ids = alta.json()
                detalle = httpx.get(base + "/api/admin/eventos/" + ids["eventoId"]).json()
                assert detalle["marcaId"] == marca, detalle
                assert [n["cuentaId"] for n in detalle["numeros"]] == [str(cuenta)], detalle["numeros"]
                with psycopg.connect(DB) as con:
                    con.execute(
                        "UPDATE crm.evento SET publicado=true, inscripcion_whatsapp=true WHERE id=%s",
                        (ids["eventoId"],),
                    )
                eventos[clave] = {**ids, "slug": detalle["slug"], "dia": detalle["dias"][0]["id"]}
            filtrados = httpx.get(base + "/api/admin/eventos", params={"marcaId": marca}).json()
            assert {e["slug"] for e in filtrados} == {e["slug"] for e in eventos.values()}, filtrados
            aprobado(
                "Evento de pago y evento gratuito en la marca: el alta guarda la marca, propone el número de la "
                "marca y la lista se filtra por marca"
            )

            # --- 3. Dos variantes por campaña, de cuentas de marcas distintas (mismo formulario, misma landing).
            for ev in eventos.values():
                codigos = {}
                for etiqueta, c in (("propia", ig_propia), ("ajena", ig_ajena)):
                    v = httpx.post(
                        base + f"/api/admin/campanas/{ev['campanaId']}/variantes",
                        headers={"Idempotency-Key": str(nuevo_id())},
                        json={
                            "nombre": f"Desde {c['usuario']}",
                            "prepararConIA": False,
                            "redCuentaId": c["id"],
                        },
                    )
                    assert v.status_code == 201, v.text
                    assert v.json()["cuenta"]["id"] == c["id"], v.text
                    codigos[etiqueta] = v.json()["codigo"]
                assert codigos["propia"] != codigos["ajena"]
                ev["codigos"] = codigos
            aprobado("Cada campaña tiene dos variantes de cuentas de marcas distintas, con códigos distintos")

            # --- 4. Un registro por cada variante (landing).
            n_tel = 1
            for ev in eventos.values():
                for etiqueta in ("propia", "ajena"):
                    r = httpx.post(
                        base + "/api/intake",
                        json={
                            "eventoSlug": ev["slug"],
                            "nombre": "Ana Quispe",
                            "telefono": "+" + tel[n_tel],
                            "consentimiento": {
                                "aceptado": True,
                                "textoVersion": "v1",
                                "textoAceptado": "Acepto recibir mensajes por WhatsApp sobre este evento.",
                                "canalOrigen": "LANDING",
                            },
                            "origen": {
                                "utm_source": "meta",
                                "campana": ev["codigos"][etiqueta],
                                "campana_version": 1,
                            },
                        },
                    )
                    assert r.status_code == 201, r.text
                    n_tel += 1
            aprobado("Registro por la landing con el código de cada variante (pago y gratuito)")

            # --- 5. Conversación por el número del evento (chat) con el código de la cuenta de otra marca.
            canal = CanalQueAnota()
            envios = Despachador(store, canal)

            def decir(telefono, texto):
                firmar_y_enviar(
                    api,
                    settings,
                    PNID_MARCAS,
                    {
                        "id": "wamid.marcas." + str(nuevo_id()),
                        "from": telefono,
                        "timestamp": str(int(ahora().timestamp())),
                        "type": "text",
                        "text": {"body": texto},
                    },
                )

            async with ClienteCRM(
                base, SecretStr(TOKEN_MARCAS), frozenset({cuenta}), permitir_http_local=True
            ) as crm:
                herramientas = HerramientasNegocio(store, crm)
                turnos = Turnos(store, Coordinador(settings), herramientas)
                atribuciones = Atribuciones(store, crm)
                conocimiento = ConocimientoCRM(store, crm, [cuenta])

                async def correr():
                    for _ in range(40):
                        ocupado = await turnos.una_vez()
                        ocupado = await atribuciones.una_vez() or ocupado
                        ocupado = await herramientas.una_vez() or ocupado
                        ocupado = await asyncio.to_thread(herramientas.notificar_una_vez) or ocupado
                        while envios.una_vez():
                            ocupado = True
                        if not ocupado:
                            break

                conocimiento.proxima = 0.0
                await conocimiento.una_vez()
                for ev in eventos.values():
                    persona = tel[n_tel]
                    n_tel += 1
                    antes = len(canal.salidas)
                    decir(persona, f"Hola, quiero ir al taller (c:{ev['codigos']['ajena']})")
                    await correr()
                    salieron = [s for s in canal.salidas[antes:] if s["interlocutor"] == persona]
                    assert salieron, "el bot no contestó por el código de la variante"
                    # La conversación sale por el número del evento, no por la cuenta que anunció.
                    assert {s["cuenta_externa"] for s in salieron} == {PNID_MARCAS}, salieron
                    with psycopg.connect(DB) as con:
                        fila = (
                            con.execute(
                                "SELECT estado FROM crm.conversacion_atribucion WHERE telefono_normalizado=%s",
                                ("+" + persona,),
                            ).fetchone()
                            or con.execute(
                                "SELECT estado FROM crm.conversacion_atribucion WHERE telefono_normalizado=%s",
                                (persona,),
                            ).fetchone()
                        )
                    assert fila and fila[0] == "APLICADO", fila
                    _, registro, _ = await inscribir_completo(
                        crm, cuenta, UUID(ev["eventoId"]), UUID(ev["dia"]), persona, "Ana por chat"
                    )
                    with psycopg.connect(DB) as con:
                        canales = con.execute(
                            "SELECT canal FROM crm.campana_atribucion WHERE asistente_id=%s", (registro,)
                        ).fetchall()
                    assert [c[0] for c in canales] == ["WHATSAPP"], canales
            aprobado(
                "Conversación con el código de la cuenta de otra marca: contesta por el número del evento, la "
                "atribución queda aplicada y la inscripción por chat se atribuye a esa variante"
            )

            # --- 6. Atribución por marca y cuenta.
            rep = httpx.get(base + f"/api/admin/marcas/{marca}/atribucion")
            assert rep.status_code == 200, rep.text
            rep = rep.json()
            por_cuenta = {c["usuario"]: c for c in rep["porCuenta"]}
            # Por evento: 1 registro desde la propia y 2 desde la ajena (landing + chat); dos eventos.
            assert por_cuenta["paraisorenaser"]["registros"] == 2, rep
            assert por_cuenta["escuelarenaser"]["registros"] == 4, rep
            assert por_cuenta["escuelarenaser"]["deOtraMarca"] is True, rep
            assert por_cuenta["paraisorenaser"]["deOtraMarca"] is False, rep
            assert rep["totalRegistros"] == 6 and rep["sinCuenta"] == 0, rep
            por_marca = {m["marca"]: m for m in rep["porMarca"]}
            assert (
                por_marca["Escuela Renaser"]["registros"] == 4
                and not por_marca["Escuela Renaser"]["esLaOrganizadora"]
            )
            assert por_marca["Marca e2e " + sufijo]["registros"] == 2, rep
            # La otra marca no ve los registros de esta.
            vacia = httpx.get(base + f"/api/admin/marcas/{ID_ESCUELA}/atribucion").json()
            assert vacia["totalRegistros"] == 0, vacia
            # La ficha de la persona muestra la marca organizadora y la cuenta que la trajo.
            with psycopg.connect(DB) as con:
                fila = con.execute(
                    """SELECT mo.nombre, rc.usuario, mc.nombre FROM crm.campana_atribucion a
                    JOIN crm.campana c ON c.id=a.campana_id JOIN crm.evento e ON e.id=c.evento_id
                    JOIN crm.marca mo ON mo.id=e.marca_id JOIN crm.campana_variante v ON v.id=a.variante_id
                    JOIN crm.red_cuenta rc ON rc.id=v.red_cuenta_id JOIN crm.marca mc ON mc.id=rc.marca_id
                    WHERE rc.usuario='escuelarenaser' LIMIT 1"""
                ).fetchone()
            assert fila == ("Marca e2e " + sufijo, "escuelarenaser", "Escuela Renaser"), fila
            aprobado(
                "Atribución por marca y cuenta: 2 por la cuenta de la marca y 4 por la de Escuela Renaser (otra "
                "marca), 6 en total; el evento sigue siendo de la marca organizadora"
            )
        api.close()
        return resultados
    finally:
        if servidor:
            servidor.should_exit = True
        if proceso and proceso.poll() is None:
            proceso.terminate()
            try:
                proceso.wait(timeout=10)
            except subprocess.TimeoutExpired:
                proceso.kill()
                proceso.wait(timeout=5)
        store.cerrar()
        with psycopg.connect(BOT_DB, autocommit=True) as con:
            con.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(settings.database_schema)))


AMBITO_FRASE = "renaser-frase-ficticio"
TOKEN_FRASE = "credencial-ficticia-frase-http"
TOKEN_CONSOLA_FRASE = "consola-ficticia-frase-http"
PNID_FRASE = "88420"
VISIBLE_FRASE = "51928439942"
FRASE_GRATIS = "Quiero mi entrada gratis para el sábado"
FRASE_VIP = "Quiero la experiencia VIP del sábado"
FRASE_VARIANTE = "Vi el anuncio y quiero mi lugar en el taller del sábado"
FRASE_NUEVA = "Quiero mi cupo sin costo para el sábado"


async def probar_entrada_por_frase(salida):
    """Entrada por frase y etapas (spec 037, R1–R3), por HTTP real de punta a punta, de pago y gratuito.

    Un bot real (la API de FastAPI en un hilo, canal falso) y un CRM real (el JAR): un evento gratuito y otro de
    pago, cada uno con su campaña y su recorrido publicado, más una variante de la gratuita con su propia frase.
    R3: la frase se guarda por la API admin como la consola (menos de 8 caracteres es 400; si choca con otra, avisa
    sin bloquear). R2: por webhook firmado, SIN código, la frase decide la campaña y su primer paso; «hola» queda
    sin contexto; el código (c:…) sigue mandando. R3: cambiar la frase vale sin reiniciar. R1: etapas Cita y
    Cliente a mano, filtros por etapa y por campaña, y volver a la etapa calculada.

    Límites: el enlace de WhatsApp que arma la consola no se prueba aquí (es de la consola): solo que el texto que
    llega sin código se atribuye por frase. El pago de la entrada no se completa (lo cubren los casos de pago).
    """
    sufijo = str(secrets.randbelow(10**5)).zfill(5)
    tel = {n: f"519{sufijo}2{n:02d}" for n in range(1, 20)}
    cuenta = nuevo_id()
    puerto_bot, puerto = puerto_libre("E2E_PUERTO_BOT"), puerto_libre("E2E_PUERTO_CRM")
    base_bot, base = f"http://127.0.0.1:{puerto_bot}", f"http://127.0.0.1:{puerto}"
    settings = Settings(
        _env_file=None,
        environment="test",
        database_url=SecretStr(BOT_DB),
        database_schema="http_frase_" + nuevo_id().hex,
        burst_seconds=0,
        channel_mode="fake",
        crm_base_url=base,
        crm_token=SecretStr(TOKEN_FRASE),
        crm_cuentas=frozenset({cuenta}),
        crm_permitir_http_local=True,
        consola_token=SecretStr(TOKEN_CONSOLA_FRASE),
        clave_tokens=SecretStr(base64.b64encode(os.urandom(32)).decode()),
    )
    aplicar(settings)
    store = Almacen(settings)
    store.abrir()
    servidor, proceso, resultados, campanas_creadas = None, None, [], []

    def verificar(caso, condicion, **detalle):
        resultados.append({"caso": caso, "estado": "APROBADO" if condicion else "FALLIDO", **detalle})
        return condicion

    try:
        with store.conexion() as con:
            con.execute(
                """INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase,principal,nombre,numero_visible)
                VALUES(%s,%s,%s,'NUEVO',true,'Paraíso',%s)""",
                (cuenta, AMBITO_FRASE, PNID_FRASE, VISIBLE_FRASE),
            )
            con.execute(CALENDARIO_ABIERTO, (cuenta,))
        app = crear_app(settings, store)
        servidor = uvicorn.Server(uvicorn.Config(app, host="127.0.0.1", port=puerto_bot, log_level="warning"))
        threading.Thread(target=servidor.run, daemon=True).start()
        assert esperar(lambda: responde(base_bot + "/health/live"), 20), "API del bot no inició"
        assert aprovisionar(store, settings), "no quedó lista la consola del equipo"
        api = httpx.Client(base_url=base_bot, timeout=30)

        permisos = [
            {
                "token_sha256": hashlib.sha256(TOKEN_FRASE.encode()).hexdigest(),
                "ambito": AMBITO_FRASE,
                "cuentas": [str(cuenta)],
                "eventos": "*",
                "scopes": [
                    "crm:knowledge:read",
                    "crm:identity",
                    "crm:operations",
                    "crm:operations:read",
                    "crm:records:read",
                    "crm:attendance:read",
                    "crm:tickets:read",
                    "crm:capture",
                    "crm:capture:read",
                ],
            }
        ]
        numeros_envio = [{"phone_number_id": PNID_FRASE, "account_id": str(cuenta), "fase": "NUEVO"}]
        extra = [
            "--renaser.gestion-eventos=true",
            f"--renaser.meta.phone-number-id={PNID_FRASE}",
            "--renaser.conversacion.envios.habilitado=true",
            f"--renaser.conversacion.envios.ambito={AMBITO_FRASE}",
            "--renaser.conversacion.envios.numeros=" + json.dumps(numeros_envio),
            f"--renaser.conversacion.envios.base-url={base_bot}",
            f"--renaser.conversacion.envios.token={TOKEN_CONSOLA_FRASE}",
            "--renaser.conversacion.envios.permitir-http-local=true",
            f"--renaser.campanas.api-base=https://127.0.0.1:{puerto}",
            "--renaser.archivos.secreto=secreto-de-ensayo-de-enlaces",
            "--renaser.marcas.meta.habilitado=true",
            "--renaser.marcas.meta.modo=fake",
        ]
        args = argumentos_crm(puerto, salida, permisos, envio_ms=400, inbox_ms=400, extra=extra)
        with (salida / "java-frase.log").open("w") as log:
            proceso = subprocess.Popen(
                args,
                cwd=ROOT,
                stdout=log,
                stderr=subprocess.STDOUT,
                env={
                    "PATH": os.environ.get("PATH", "/usr/bin:/bin"),
                    "LANG": "C.UTF-8",
                    "TZ": "America/Lima",
                },
            )

            def crm_listo():
                if proceso.poll() is not None:
                    raise RuntimeError("Java de la entrada por frase terminó antes de estar listo")
                return responde(base + "/actuator/health")

            assert esperar(crm_listo, 90, 0.4), "Java de la entrada por frase no inició"
            activar = httpx.post(
                base + "/api/admin/cobros/cuentas",
                json={
                    "proveedor": "SIMULADOR",
                    "alias": "Cuenta de ensayo",
                    "referenciaCredenciales": SECRETO_SIMULADOR,
                },
            )
            assert activar.status_code in (201, 409), activar.text

            # --- 1. Un evento gratuito y uno de pago, cada uno con su campaña, publicados en el número del bot.
            eventos = {}
            fecha = (datetime.now() + timedelta(days=4)).date().isoformat()
            for clave, nombre, pago in (
                ("gratis", "Taller gratis frase", False),
                ("pago", "Retiro VIP frase", True),
            ):
                condiciones = (
                    {"acceso": "PAGO", "precio": 30, "moneda": "PEN", "modoCobro": "CRM"} if pago else {}
                )
                alta = httpx.post(
                    base + "/api/admin/altas",
                    headers={"Idempotency-Key": str(nuevo_id())},
                    json={
                        "evento": {"nombre": f"{nombre} {sufijo}", "quienDirige": "Ana Torres"},
                        "campana": {
                            "dias": [{"fecha": fecha, "inicio": "09:00", "fin": "18:00"}],
                            "ciudad": "Lima",
                            "sede": "Local de ensayo",
                            "direccion": "Av. Ejército 101",
                            **condiciones,
                        },
                        "prepararConIA": False,
                    },
                )
                assert alta.status_code == 201, alta.text
                ids = alta.json()
                campanas_creadas.append(ids["campanaId"])
                detalle = httpx.get(base + "/api/admin/eventos/" + ids["eventoId"]).json()
                with psycopg.connect(DB) as con:
                    con.execute(
                        "UPDATE crm.evento SET publicado=true, inscripcion_whatsapp=true WHERE id=%s",
                        (ids["eventoId"],),
                    )
                camp = httpx.get(base + "/api/admin/campanas/" + ids["campanaId"]).json()
                eventos[clave] = {
                    **ids,
                    "slug": detalle["slug"],
                    "codigo": camp["codigo"],
                    "nombre": f"{nombre} {sufijo}",
                }
            verificar(
                "Evento gratuito y evento de pago creados por la API admin, cada uno con su campaña activa",
                all(e["codigo"] for e in eventos.values())
                and eventos["gratis"]["codigo"] != eventos["pago"]["codigo"],
            )

            def campana(clave):
                return httpx.get(base + "/api/admin/campanas/" + eventos[clave]["campanaId"]).json()

            def guardar_frase(clave, frase):
                actual = campana(clave)
                return httpx.put(
                    base + "/api/admin/campanas/" + eventos[clave]["campanaId"],
                    json={
                        "nombre": actual["nombre"],
                        "saludoWa": frase,
                        "expectedVersion": actual["version"],
                    },
                )

            # --- 2. R3: la frase corta se rechaza; las frases válidas se guardan; si chocan avisa sin bloquear.
            corta = guardar_frase("gratis", "  Hola  ")
            verificar(
                "R3: una frase de menos de 8 caracteres responde 400 y no se guarda",
                corta.status_code == 400 and not campana("gratis").get("saludoWa"),
                codigo=corta.status_code,
            )
            g = guardar_frase("gratis", FRASE_GRATIS)
            verificar(
                "R3: la frase de la campaña gratuita se guarda sin avisos",
                g.status_code == 200 and g.json()["saludoWa"] == FRASE_GRATIS and g.json()["avisos"] == [],
                respuesta=g.json() if g.status_code == 200 else g.text,
            )
            choque = guardar_frase("pago", "  QUIERO   mi ENTRADA gratis para el SABADO ")
            verificar(
                "R3: una frase que choca (otras mayúsculas, tildes y espacios) se guarda y devuelve avisos no vacíos",
                choque.status_code == 200 and len(choque.json()["avisos"]) >= 1,
                avisos=choque.json().get("avisos") if choque.status_code == 200 else choque.text,
            )
            v = guardar_frase("pago", FRASE_VIP)
            verificar(
                "R3: la frase VIP de la campaña de pago se guarda sin avisos",
                v.status_code == 200 and v.json()["avisos"] == [] and v.json()["saludoWa"] == FRASE_VIP,
                respuesta=v.json() if v.status_code == 200 else v.text,
            )
            # Una variante activa de la gratuita con su propia frase.
            var = httpx.post(
                base + f"/api/admin/campanas/{eventos['gratis']['campanaId']}/variantes",
                headers={"Idempotency-Key": str(nuevo_id())},
                json={"nombre": "Anuncio de Instagram", "prepararConIA": False},
            )
            assert var.status_code == 201, var.text
            variante = var.json()
            corta_v = httpx.put(
                base + f"/api/admin/variantes/{variante['id']}",
                json={"nombre": "Anuncio de Instagram", "saludoWa": "Quiero"},
            )
            guardada_v = httpx.put(
                base + f"/api/admin/variantes/{variante['id']}",
                json={"nombre": "Anuncio de Instagram", "saludoWa": FRASE_VARIANTE},
            )
            verificar(
                "R3: la variante rechaza una frase corta (400) y guarda la suya sin avisos",
                corta_v.status_code == 400
                and guardada_v.status_code == 200
                and guardada_v.json()["saludoWa"] == FRASE_VARIANTE
                and guardada_v.json()["avisos"] == [],
                variante=variante["codigo"],
            )

            # --- 3. El recorrido de cada campaña, publicado.
            for clave, tipo in (("gratis", "GRATUITO"), ("pago", "PAGADO")):
                cid = eventos[clave]["campanaId"]
                plantilla = httpx.post(
                    base + f"/api/admin/campanas/{cid}/recorrido/plantilla",
                    headers={"Idempotency-Key": str(nuevo_id())},
                    json={"tipo": tipo},
                )
                assert plantilla.status_code == 201, plantilla.text
                publicada = httpx.post(
                    base + f"/api/admin/campanas/{cid}/recorrido/publicaciones",
                    headers={"Idempotency-Key": str(nuevo_id())},
                    json={"motivo": "ensayo de la entrada por frase"},
                )
                assert publicada.status_code == 201, publicada.text
            verificar("Recorrido publicado en las dos campañas (gratuito y de pago)", True)

            # --- 4. R2: el bot lee lo publicado y decide por la frase, sin código.
            canal = CanalQueAnota()
            envios = Despachador(store, canal)

            def decir(telefono, texto):
                firmar_y_enviar(
                    api,
                    settings,
                    PNID_FRASE,
                    {
                        "id": "wamid.frase." + str(nuevo_id()),
                        "from": telefono,
                        "timestamp": str(int(ahora().timestamp())),
                        "type": "text",
                        "text": {"body": texto},
                    },
                )

            def situacion(telefono):
                with store.conexion() as con:
                    codigos = [
                        f["codigo"]
                        for f in con.execute(
                            """SELECT a.codigo FROM atribucion_campana a JOIN conversacion c ON c.id=a.conversacion_id
                            JOIN identidad_canal i ON i.id=c.identidad_id WHERE i.interlocutor LIKE %s
                            ORDER BY a.created_at""",
                            ("%" + telefono,),
                        ).fetchall()
                    ]
                    recorridos = [
                        (str(f["campana_id"]), f["paso"], f["abierto"])
                        for f in con.execute(
                            """SELECT r.campana_id, r.paso, r.abierto FROM recorrido r JOIN conversacion c ON c.id=r.conversacion_id
                            JOIN identidad_canal i ON i.id=c.identidad_id WHERE i.interlocutor LIKE %s
                            ORDER BY r.created_at""",
                            ("%" + telefono,),
                        ).fetchall()
                    ]
                return codigos, recorridos

            async with ClienteCRM(
                base, SecretStr(TOKEN_FRASE), frozenset({cuenta}), permitir_http_local=True
            ) as crm:
                herramientas = HerramientasNegocio(store, crm)
                turnos = Turnos(store, Coordinador(settings), herramientas)
                atribuciones = Atribuciones(store, crm)
                conocimiento = ConocimientoCRM(store, crm, [cuenta])

                async def correr():
                    for _ in range(40):
                        ocupado = await turnos.una_vez()
                        ocupado = await atribuciones.una_vez() or ocupado
                        ocupado = await herramientas.una_vez() or ocupado
                        ocupado = await asyncio.to_thread(herramientas.notificar_una_vez) or ocupado
                        while envios.una_vez():
                            ocupado = True
                        if not ocupado:
                            break

                async def sincronizar():
                    conocimiento.proxima = 0.0
                    await conocimiento.una_vez()

                async def escribir(n, texto):
                    antes = len(canal.salidas)
                    decir(tel[n], texto)
                    await correr()
                    propios = [s for s in canal.salidas[antes:] if s["interlocutor"] == tel[n]]
                    textos = [texto_de(s["contenido"]) for s in propios]
                    return (*situacion(tel[n]), textos)

                await sincronizar()
                cod = {
                    "gratis": eventos["gratis"]["codigo"],
                    "pago": eventos["pago"]["codigo"],
                    "variante": variante["codigo"],
                }
                camp = {k: eventos[k]["campanaId"] for k in ("gratis", "pago")}

                # Evento gratuito: la frase literal (sin código) atribuye y abre la bienvenida de su recorrido.
                codigos, recorridos, textos = await escribir(1, FRASE_GRATIS)
                verificar(
                    "R2 gratis: «"
                    + FRASE_GRATIS
                    + "» sin código atribuye la campaña gratuita y abre su primer paso",
                    codigos == [cod["gratis"]]
                    and recorridos == [(camp["gratis"], "bienvenida", True)]
                    and any("Es gratis" in t for t in textos)
                    and not any("(c:" in t for t in textos),
                    codigos=codigos,
                    recorridos=recorridos,
                    respuesta=textos,
                )
                # Evento de pago: minúsculas y sin tildes.
                codigos, recorridos, textos = await escribir(2, "quiero la experiencia vip del sabado")
                verificar(
                    "R2 pago: «quiero la experiencia vip del sabado» (minúsculas, sin tildes) atribuye la campaña de pago "
                    "y abre su primer paso, sin la información de un evento gratis",
                    codigos == [cod["pago"]]
                    and recorridos == [(camp["pago"], "bienvenida", True)]
                    and textos
                    and not any("Es gratis" in t for t in textos)
                    and not any("(c:" in t for t in textos),
                    codigos=codigos,
                    recorridos=recorridos,
                    respuesta=textos,
                )
                # La frase al inicio con texto después sí atribuye; la frase en medio ya no (empieza con).
                codigos, recorridos, _ = await escribir(3, "QUIERO LA EXPERIENCIA VIP DEL SÁBADO, gracias")
                verificar(
                    "R2: la frase al inicio con texto después atribuye",
                    codigos == [cod["pago"]] and recorridos == [(camp["pago"], "bienvenida", True)],
                    codigos=codigos,
                    recorridos=recorridos,
                )
                codigos, recorridos, _ = await escribir(
                    18, "Buenas tardes, quiero la experiencia VIP del sábado"
                )
                verificar(
                    "R2: la frase en medio del mensaje no atribuye (evita falsos positivos)",
                    codigos == [] and recorridos == [],
                    codigos=codigos,
                    recorridos=recorridos,
                )
                # «hola»: sin contexto, no atribuye ninguna campaña ni abre recorrido.
                codigos, recorridos, textos = await escribir(4, "hola")
                verificar(
                    "R2 sin contexto: «hola» no atribuye ninguna campaña ni abre recorrido",
                    codigos == [] and recorridos == [],
                    codigos=codigos,
                    recorridos=recorridos,
                    respuesta=textos,
                )
                # La variante: su frase atribuye el código de la variante y corre el recorrido de su campaña madre.
                codigos, recorridos, textos = await escribir(5, FRASE_VARIANTE)
                verificar(
                    "R2 variante: la frase de la variante atribuye el código de la variante y abre el recorrido de su campaña",
                    codigos == [cod["variante"]]
                    and recorridos == [(camp["gratis"], "bienvenida", True)]
                    and bool(textos),
                    codigos=codigos,
                    recorridos=recorridos,
                    respuesta=textos,
                )
                # El código de la variante sigue atribuyendo y corre el recorrido de la campaña madre (como antes).
                codigos, recorridos, textos = await escribir(
                    13, f"Hola, vengo del anuncio (c:{cod['variante']})"
                )
                verificar(
                    "R2 con código de variante: (c:…) de la variante atribuye su código y abre el recorrido de la campaña",
                    codigos == [cod["variante"]] and recorridos == [(camp["gratis"], "bienvenida", True)],
                    codigos=codigos,
                    recorridos=recorridos,
                    respuesta=textos,
                )
                # Con código sigue igual: manda el código, aunque el texto traiga la frase de la otra campaña.
                codigos, recorridos, _ = await escribir(6, f"Hola, quiero ir (c:{cod['gratis']})")
                verificar(
                    "R2 con código: (c:…) sigue atribuyendo la campaña del código, como antes",
                    codigos == [cod["gratis"]] and recorridos == [(camp["gratis"], "bienvenida", True)],
                    codigos=codigos,
                    recorridos=recorridos,
                )
                codigos, recorridos, _ = await escribir(7, f"{FRASE_VIP} (c:{cod['gratis']})")
                verificar(
                    "R2 con código: si el mensaje trae el código y la frase de otra campaña, manda el código",
                    codigos == [cod["gratis"]] and recorridos == [(camp["gratis"], "bienvenida", True)],
                    codigos=codigos,
                    recorridos=recorridos,
                )

                # --- 5. R3: cambiar la frase vale sin reiniciar nada.
                cambio = guardar_frase("gratis", FRASE_NUEVA)
                assert cambio.status_code == 200 and cambio.json()["avisos"] == [], cambio.text
                await sincronizar()
                codigos, recorridos, textos = await escribir(8, FRASE_NUEVA)
                verificar(
                    "R3: tras cambiar la frase de la campaña gratuita, la frase nueva enruta a esa campaña (sin reiniciar)",
                    codigos == [cod["gratis"]]
                    and recorridos == [(camp["gratis"], "bienvenida", True)]
                    and any("Es gratis" in t for t in textos),
                    codigos=codigos,
                    recorridos=recorridos,
                    respuesta=textos,
                )
                codigos, recorridos, _ = await escribir(9, FRASE_GRATIS)
                verificar(
                    "R3: la frase anterior ya no enruta (sin contexto)",
                    codigos == [] and recorridos == [],
                    codigos=codigos,
                    recorridos=recorridos,
                )
                codigos, _, _ = await escribir(10, "quiero la experiencia vip del sabado")
                verificar(
                    "R3: la frase de la campaña de pago, que no se tocó, sigue enrutando",
                    codigos == [cod["pago"]],
                    codigos=codigos,
                )

            # --- 6. R1: Cita y Cliente a mano, filtros por etapa y por campaña, volver a la calculada.
            nombres = {}
            for clave, nombre in (("cita", "Ana Cita"), ("cliente", "Beto Cliente"), ("pago", "Carla Pago")):
                evento = eventos["pago" if clave == "pago" else "gratis"]
                nombres[clave] = f"{nombre} {sufijo}"
                n_tel = {"cita": 11, "cliente": 12, "pago": 1}[clave]
                r = httpx.post(
                    base + "/api/intake",
                    json={
                        "eventoSlug": evento["slug"],
                        "nombre": nombres[clave],
                        "telefono": "+" + (tel[n_tel] if clave != "pago" else f"519{sufijo}300"),
                        "consentimiento": {
                            "aceptado": True,
                            "textoVersion": "v1",
                            "textoAceptado": "Acepto recibir mensajes por WhatsApp sobre este evento.",
                            "canalOrigen": "LANDING",
                        },
                        "origen": {"utm_source": "meta", "campana": evento["codigo"], "campana_version": 1},
                    },
                )
                assert r.status_code == 201, r.text

            def tablero(clave_evento, **filtros):
                r = httpx.get(
                    base + "/api/admin/oportunidades",
                    params={"eventoId": eventos[clave_evento]["eventoId"], **filtros},
                )
                assert r.status_code == 200, r.text
                return r.json()

            def en_columna(tab, etapa):
                col = next(c for c in tab["columnas"] if c["etapa"] == etapa)
                return col["total"], [t.get("nombre") for t in col["tarjetas"]], col["tarjetas"]

            def contacto_de(clave):
                evento_de = "gratis" if clave != "pago" else "pago"
                for col in tablero(evento_de)["columnas"]:
                    for t in col["tarjetas"]:
                        if t.get("nombre") == nombres[clave]:
                            return t["contactoId"]
                raise AssertionError(
                    "la persona no está en el tablero: "
                    + nombres[clave]
                    + " "
                    + json.dumps(tablero(evento_de), ensure_ascii=False)[:1500]
                )

            ev_g = eventos["gratis"]["eventoId"]
            ids_c = {k: contacto_de(k) for k in nombres}
            total_antes = tablero("gratis")["total"]
            etapas_antes = [c["etapa"] for c in tablero("gratis")["columnas"]]
            verificar(
                "R1: el tablero trae las siete etapas del Encargo y Perdido, con Cita y Cliente",
                {"NUEVO", "INTERESADO", "INSCRITO", "CONFIRMADO", "ASISTIO", "CITA", "CLIENTE", "PERDIDO"}
                <= set(etapas_antes),
                etapas=etapas_antes,
            )
            for clave, etapa in (("cita", "CITA"), ("cliente", "CLIENTE")):
                put = httpx.put(
                    base + f"/api/admin/oportunidades/{ids_c[clave]}/eventos/{ev_g}/etapa",
                    json={"etapa": etapa, "nota": "marcado por el ensayo", "autor": "e2e"},
                )
                assert put.status_code == 204, put.text
            total_cita, nombres_cita, tarjetas_cita = en_columna(tablero("gratis"), "CITA")
            total_cli, nombres_cli, tarjetas_cli = en_columna(tablero("gratis"), "CLIENTE")
            verificar(
                "R1: una persona marcada CITA y otra CLIENTE aparecen en su columna, marcadas a mano",
                nombres_cita == [nombres["cita"]]
                and nombres_cli == [nombres["cliente"]]
                and tarjetas_cita[0]["manual"] is True
                and tarjetas_cli[0]["manual"] is True,
                cita=nombres_cita,
                cliente=nombres_cli,
            )
            solo_cita = tablero("gratis", etapa="CITA")
            verificar(
                "R1: el filtro etapa=CITA deja solo esa columna llena",
                en_columna(solo_cita, "CITA")[1] == [nombres["cita"]]
                and en_columna(solo_cita, "CLIENTE")[0] == 0
                and solo_cita["total"] == 1,
                total=solo_cita["total"],
            )
            por_campana = tablero("gratis", campanaId=eventos["gratis"]["campanaId"])
            verificar(
                "R1: el filtro campanaId (campaña gratuita) conserva a quienes llegaron de ella, con su origen",
                en_columna(por_campana, "CITA")[1] == [nombres["cita"]]
                and en_columna(por_campana, "CLIENTE")[1] == [nombres["cliente"]]
                and all(
                    (t["origen"] or {}).get("campanaId") == eventos["gratis"]["campanaId"]
                    for c in por_campana["columnas"]
                    for t in c["tarjetas"]
                ),
                total=por_campana["total"],
            )
            cruzado = tablero("gratis", campanaId=eventos["pago"]["campanaId"])
            pago_tab = tablero("pago", campanaId=eventos["pago"]["campanaId"])
            verificar(
                "R1: el filtro campanaId de la campaña de pago no trae a las personas de la gratuita; sí a la suya",
                cruzado["total"] == 0
                and nombres["pago"] in [t.get("nombre") for c in pago_tab["columnas"] for t in c["tarjetas"]],
                gratis_con_campana_pago=cruzado["total"],
                pago=pago_tab["total"],
            )
            lista = httpx.get(base + "/api/admin/contactos", params={"eventoId": ev_g, "etapa": "CLIENTE"})
            verificar(
                "R1: la lista de contactos se filtra por etapa=CLIENTE",
                lista.status_code == 200
                and [i["nombre"] for i in lista.json()["items"]] == [nombres["cliente"]]
                and lista.json()["items"][0]["etapa"] == "CLIENTE",
                respuesta=lista.json() if lista.status_code == 200 else lista.text,
            )
            for clave in ("cita", "cliente"):
                borrar = httpx.delete(base + f"/api/admin/oportunidades/{ids_c[clave]}/eventos/{ev_g}/etapa")
                assert borrar.status_code == 204, borrar.text
            despues = tablero("gratis")
            verificar(
                "R1: DELETE vuelve a la etapa calculada (Cita y Cliente quedan vacías, nadie se pierde)",
                en_columna(despues, "CITA")[0] == 0
                and en_columna(despues, "CLIENTE")[0] == 0
                and despues["total"] == total_antes,
                total=despues["total"],
            )

        api.close()
        return resultados
    except Exception as e:  # noqa: BLE001 - se informa como una verificación fallida y la corrida sale con código 1
        import traceback

        resultados.append(
            {
                "caso": "Error inesperado en la corrida",
                "estado": "FALLIDO",
                "error": repr(e)[:600],
                "traza": traceback.format_exc().splitlines()[-6:],
            }
        )
        return resultados
    finally:
        # Que las corridas siguientes sobre la misma base no choquen con estas frases (aunque esta haya fallado).
        for cid in campanas_creadas:
            try:
                httpx.post(base + f"/api/admin/campanas/{cid}/archivar", timeout=10)
            except httpx.HTTPError:
                pass
        if servidor:
            servidor.should_exit = True
        if proceso and proceso.poll() is None:
            proceso.terminate()
            try:
                proceso.wait(timeout=10)
            except subprocess.TimeoutExpired:
                proceso.kill()
                proceso.wait(timeout=5)
        store.cerrar()
        with psycopg.connect(BOT_DB, autocommit=True) as con:
            con.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(settings.database_schema)))


AMBITO_038 = "renaser-038-marcas-ficticio"
TOKEN_038 = "credencial-ficticia-038-marcas-http"
TOKEN_CONSOLA_038 = "consola-ficticia-038-marcas-http"
PNIDS_038 = {"E1": "88381", "S1": "88382", "V2": "88383", "N0": "88384", "K7": "88385"}
VISIBLES_038 = {
    "E1": "51928439951",
    "S1": "51928439952",
    "V2": "51928439953",
    "N0": "51928439954",
    "K7": "51928439955",
}


async def probar_marcas_numeros(salida):
    """Marcas, números y asistente por número (spec 038, casos M1 a M8), por HTTP real de punta a punta.

    Un bot real (API de FastAPI en un hilo, canal falso) y un CRM real (el JAR) con cinco números del bot en el
    mismo ámbito: `N0` (EVENTOS, principal, sin marca), `E1` (EVENTOS, Paraíso), `S1` (SOPORTE, Paraíso, con
    guía), `V2` (VENTAS, marca RENASER de ensayo, con guía) y `K7` (nacido como MARCA antes de aplicar la 035).
    Se prueba con un evento gratuito y uno de pago (M6). La marca, el cerebro, el propósito y el asistente se
    cargan por la API de la consola; el bot los lee del feed y de su API de números.

    Límites: con el modelo falso la IA elige por palabras (la elección con el modelo real se mide en evals);
    M5 usa un texto con «Valeria» escrito a mano en la guía del número (mismo camino de despacho que el de una
    campaña: el `envio` del bot), no una campaña enviada por Meta.
    """
    sufijo = str(secrets.randbelow(10**5)).zfill(5)
    tel = {n: f"519{sufijo}4{n:02d}" for n in range(1, 20)}
    ids = {k: nuevo_id() for k in PNIDS_038}
    puerto_bot, puerto = puerto_libre("E2E_PUERTO_BOT"), puerto_libre("E2E_PUERTO_CRM")
    base_bot, base = f"http://127.0.0.1:{puerto_bot}", f"http://127.0.0.1:{puerto}"
    settings = Settings(
        _env_file=None,
        environment="test",
        database_url=SecretStr(BOT_DB),
        database_schema="http_038_" + nuevo_id().hex,
        burst_seconds=0,
        channel_mode="fake",
        crm_base_url=base,
        crm_token=SecretStr(TOKEN_038),
        crm_cuentas=frozenset(ids.values()),
        crm_permitir_http_local=True,
        consola_token=SecretStr(TOKEN_CONSOLA_038),
        clave_tokens=SecretStr(base64.b64encode(os.urandom(32)).decode()),
    )
    aplicar(settings)
    store = Almacen(settings)
    store.abrir()
    servidor, proceso, resultados, faqs, campanas_creadas, marca_ids = None, None, [], [], [], []

    def verificar(caso, condicion, **detalle):
        resultados.append({"caso": caso, "estado": "APROBADO" if condicion else "FALLIDO", **detalle})
        return condicion

    try:
        with store.conexion() as con:
            # K7 nace como antes de aplicar la 035: restricción vieja y propósito MARCA; luego corre la parte
            # de propósitos de la 035 (la que se aplica en producción sobre los números existentes).
            con.execute("ALTER TABLE cuenta_canal DROP CONSTRAINT cuenta_canal_proposito_check")
            con.execute(
                "ALTER TABLE cuenta_canal ADD CONSTRAINT cuenta_canal_proposito_check "
                "CHECK (proposito IN ('EVENTOS','MARCA'))"
            )
            con.execute(
                """INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase,principal,nombre,numero_visible,
                proposito,guia) VALUES(%s,%s,%s,'NUEVO',false,'Número K7',%s,'MARCA',%s)""",
                (ids["K7"], AMBITO_038, PNIDS_038["K7"], VISIBLES_038["K7"], GUIA_K7),
            )
            m035 = (ROOT / "conversation-service/migrations/035_marcas_numeros_asistente.sql").read_text()
            con.execute(m035.split("ALTER TABLE cuenta_canal ADD COLUMN")[0])
            for clave, proposito, guia in (
                ("N0", "EVENTOS", None),
                ("E1", "EVENTOS", None),
                ("S1", "SOPORTE", GUIA_S1),
                ("V2", "VENTAS", GUIA_V2),
            ):
                con.execute(
                    """INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase,principal,nombre,numero_visible,
                    proposito,guia) VALUES(%s,%s,%s,'NUEVO',%s,%s,%s,%s,%s)""",
                    (
                        ids[clave],
                        AMBITO_038,
                        PNIDS_038[clave],
                        clave == "N0",
                        "Número " + clave,
                        VISIBLES_038[clave],
                        proposito,
                        guia,
                    ),
                )
            for i in ids.values():
                con.execute(CALENDARIO_ABIERTO, (i,))
        app = crear_app(settings, store)
        servidor = uvicorn.Server(uvicorn.Config(app, host="127.0.0.1", port=puerto_bot, log_level="warning"))
        threading.Thread(target=servidor.run, daemon=True).start()
        assert esperar(lambda: responde(base_bot + "/health/live"), 20), "API del bot no inició"
        assert aprovisionar(store, settings), "no quedó lista la consola del equipo"
        api = httpx.Client(base_url=base_bot, timeout=30)

        permisos = [
            {
                "token_sha256": hashlib.sha256(TOKEN_038.encode()).hexdigest(),
                "ambito": AMBITO_038,
                "cuentas": [str(i) for i in ids.values()],
                "eventos": "*",
                "scopes": [
                    "crm:knowledge:read",
                    "crm:identity",
                    "crm:operations",
                    "crm:operations:read",
                    "crm:records:read",
                    "crm:attendance:read",
                    "crm:tickets:read",
                    "crm:capture",
                    "crm:capture:read",
                ],
            }
        ]
        numeros_envio = [{"phone_number_id": PNIDS_038["N0"], "account_id": str(ids["N0"]), "fase": "NUEVO"}]
        extra = [
            "--renaser.gestion-eventos=true",
            f"--renaser.meta.phone-number-id={PNIDS_038['N0']}",
            "--renaser.conversacion.envios.habilitado=true",
            f"--renaser.conversacion.envios.ambito={AMBITO_038}",
            "--renaser.conversacion.envios.numeros=" + json.dumps(numeros_envio),
            f"--renaser.conversacion.envios.base-url={base_bot}",
            f"--renaser.conversacion.envios.token={TOKEN_CONSOLA_038}",
            "--renaser.conversacion.envios.permitir-http-local=true",
            f"--renaser.campanas.api-base=https://127.0.0.1:{puerto}",
            "--renaser.archivos.secreto=secreto-de-ensayo-de-enlaces",
            "--renaser.marcas.meta.habilitado=true",
            "--renaser.marcas.meta.modo=fake",
        ]
        args = argumentos_crm(puerto, salida, permisos, envio_ms=400, inbox_ms=400, extra=extra)
        with (salida / "java-038.log").open("w") as log:
            proceso = subprocess.Popen(
                args,
                cwd=ROOT,
                stdout=log,
                stderr=subprocess.STDOUT,
                env={
                    "PATH": os.environ.get("PATH", "/usr/bin:/bin"),
                    "LANG": "C.UTF-8",
                    "TZ": "America/Lima",
                },
            )

            def crm_listo():
                if proceso.poll() is not None:
                    raise RuntimeError("Java de marcas-numeros terminó antes de estar listo")
                return responde(base + "/actuator/health")

            assert esperar(crm_listo, 90, 0.4), "Java de marcas-numeros no inició"
            activar = httpx.post(
                base + "/api/admin/cobros/cuentas",
                json={
                    "proveedor": "SIMULADOR",
                    "alias": "Cuenta de ensayo",
                    "referenciaCredenciales": SECRETO_SIMULADOR,
                },
            )
            assert activar.status_code in (201, 409), activar.text

            # --- Montaje por la API de la consola: dos marcas, números asignados, cerebro propio.
            lista_marcas = httpx.get(base + "/api/admin/marcas").json()
            paraiso = next(m for m in lista_marcas if "para" in m["nombre"].lower())["id"]
            creada = httpx.post(
                base + "/api/admin/marcas",
                json={"nombre": "RENASER 038 " + sufijo, "voz": "Cercana y directa, sin tecnicismos."},
            )
            assert creada.status_code == 201, creada.text
            renaser = creada.json()["id"]
            marca_ids.append(renaser)
            assert creada.json()["voz"] == "Cercana y directa, sin tecnicismos.", creada.text
            for clave, marca in (("E1", paraiso), ("S1", paraiso), ("V2", renaser)):
                r = httpx.put(
                    base + f"/api/admin/cuentas-meta/whatsapp/{ids[clave]}/marca", json={"marcaId": marca}
                )
                assert r.status_code == 204, (clave, r.status_code, r.text)

            def crear_faq(marca, pregunta, palabras, respuesta):
                r = httpx.post(
                    base + "/api/admin/conocimiento/faq",
                    headers={"Idempotency-Key": str(nuevo_id())},
                    json={
                        "pregunta": pregunta,
                        "palabras": palabras,
                        "respuesta": respuesta,
                        "marcaId": marca,
                    },
                )
                assert r.status_code == 201, r.text
                faqs.append(r.json()["id"])
                return r.json()

            R_PARAISO = f"Es gratuito, solo debes inscribirte. (Paraíso {sufijo})"
            R_RENASER = f"Tiene una inversión de S/ 30.00. (RENASER {sufijo})"
            R_COBRO = f"Paga por Yape al 999 111 222 a nombre de Paraíso {sufijo}."
            # La pregunta de cobro evita las palabras de «costo» (con el modelo falso «pago» y «costo» son el mismo
            # concepto y empatarían dentro de Paraíso).
            P_COBRO = "¿Cómo reservo mi cupo con Yape?"
            T_COBRO = "¿cómo reservo con yape?"
            f1 = crear_faq(paraiso, "¿Tiene costo?", ["costo", "precio"], R_PARAISO)
            crear_faq(renaser, "¿Tiene costo?", ["costo", "precio"], R_RENASER)
            crear_faq(paraiso, P_COBRO, ["yape", "cupo"], R_COBRO)
            verificar(
                "Montaje: las preguntas se guardan con su marca y cada marca lista solo las suyas",
                f1.get("marcaId") == paraiso
                and {
                    q["id"]
                    for q in httpx.get(
                        base + "/api/admin/conocimiento/faq", params={"marcaId": renaser}
                    ).json()
                }
                == {faqs[1]},
            )

            canal = CanalQueAnota()
            envios = Despachador(store, canal)

            def decir(clave, telefono, texto):
                firmar_y_enviar(
                    api,
                    settings,
                    PNIDS_038[clave],
                    {
                        "id": "wamid.038." + str(nuevo_id()),
                        "from": telefono,
                        "timestamp": str(int(ahora().timestamp())),
                        "type": "text",
                        "text": {"body": texto},
                    },
                )

            async with ClienteCRM(
                base, SecretStr(TOKEN_038), frozenset(ids.values()), permitir_http_local=True
            ) as crm:
                herramientas = HerramientasNegocio(store, crm)
                turnos = Turnos(store, Coordinador(settings), herramientas)
                atribuciones = Atribuciones(store, crm)
                conocimiento = ConocimientoCRM(store, crm, [ids["N0"]])

                async def correr():
                    for _ in range(40):
                        ocupado = await turnos.una_vez()
                        ocupado = await atribuciones.una_vez() or ocupado
                        ocupado = await herramientas.una_vez() or ocupado
                        ocupado = await asyncio.to_thread(herramientas.notificar_una_vez) or ocupado
                        while envios.una_vez():
                            ocupado = True
                        if not ocupado:
                            break

                async def sincronizar():
                    conocimiento.proxima = 0.0
                    await conocimiento.una_vez()

                async def escribir(clave, n, texto):
                    antes = len(canal.salidas)
                    decir(clave, tel[n], texto)
                    await correr()
                    return [
                        texto_de(s["contenido"])
                        for s in canal.salidas[antes:]
                        if s["interlocutor"] == tel[n] and s["cuenta_externa"] == PNIDS_038[clave]
                    ]

                def cambiar_numero(clave, **cambio):
                    ficha = next(
                        n
                        for n in httpx.get(base + "/api/admin/numeros-whatsapp").json()
                        if n["id"] == str(ids[clave])
                    )
                    r = httpx.patch(
                        base + f"/api/admin/numeros-whatsapp/{ids[clave]}",
                        json=cambio,
                        headers={"If-Match": str(ficha["revision"])},
                    )
                    assert r.status_code == 200, (clave, cambio, r.status_code, r.text)
                    return r.json()

                def cerebro_de_numero(clave):
                    from renaser_conversacion.agentes.conocimiento import publicaciones as leidas
                    from renaser_conversacion.dominio.numero_catalogo import recortar_a_numero, separar_marca

                    with store.conexion() as con:
                        todas = leidas(con, AMBITO_038)
                    propias = recortar_a_numero(
                        todas, {"id": str(ids[clave]), "principal": clave == "N0", "cuentas_whatsapp": 5}
                    )
                    _, marca, cerebro = separar_marca(propias)
                    return marca, [q["pregunta"] + "|" + q["respuesta"] for q in cerebro]

                await sincronizar()

                # --- M1 cerebro propio (C1).
                t_s1 = await escribir("S1", 1, "¿tiene costo?")
                t_v2 = await escribir("V2", 2, "¿tiene costo?")
                verificar(
                    "M1 cerebro propio: «¿tiene costo?» a S1 responde la de Paraíso y a V2 la de RENASER, sin cruzarse",
                    any(R_PARAISO in t for t in t_s1)
                    and not any(R_RENASER in t for t in t_s1)
                    and any(R_RENASER in t for t in t_v2)
                    and not any(R_PARAISO in t for t in t_v2),
                    s1=t_s1,
                    v2=t_v2,
                )

                # --- M2 pregunta de cobro solo en Paraíso.
                t_v2 = await escribir("V2", 3, T_COBRO)
                t_n0 = await escribir("N0", 4, T_COBRO)
                t_s1 = await escribir("S1", 5, T_COBRO)
                marca_v2, cerebro_v2 = cerebro_de_numero("V2")
                verificar(
                    "M2 cobro solo de Paraíso: V2 y N0 no lo nombran, S1 sí; el cerebro de V2 no trae preguntas de Paraíso",
                    not any("Yape al 999" in t for t in t_v2 + t_n0)
                    and any(R_COBRO in t for t in t_s1)
                    and marca_v2 is not None
                    and cerebro_v2
                    and all("Paraíso" not in c for c in cerebro_v2),
                    v2=t_v2,
                    n0=t_n0,
                    s1=t_s1,
                    cerebro_v2=cerebro_v2,
                )

                # --- M3 dos propósitos: EVENTOS responde con menú; SOPORTE con su guía.
                t_e1 = await escribir("E1", 6, "Quiero información")
                t_s1 = await escribir("S1", 7, "Quiero información")
                t_s1g = await escribir("S1", 19, "Quiero información general sobre quiénes son")
                verificar(
                    "M3 dos propósitos: el mismo mensaje da el menú de eventos en E1 (EVENTOS) y la conversación por guía en S1 (SOPORTE); distintos",
                    bool(t_e1)
                    and bool(t_s1)
                    and "asistente de RENASER" in " ".join(t_e1)
                    and "Cuéntame qué necesitas" in " ".join(t_s1)
                    and "asistente de RENASER" not in " ".join(t_s1)
                    and any(GUIA_S1 in t for t in t_s1g)
                    and t_e1 != t_s1,
                    e1=t_e1,
                    s1=t_s1,
                    s1_guia=t_s1g,
                )

                # --- M4 asistente: {asistente} se resuelve con el nombre vigente.
                cambiar_numero("S1", asistenteNombre="Mía", guia=GUIA_S1_ASIST)
                t_a = await escribir("S1", 8, "Quiero información general sobre quiénes son")
                cambiar_numero("S1", asistenteNombre="Luz")
                t_b = await escribir("S1", 9, "Quiero información general sobre quiénes son")
                historial = []
                for n in (8, 9):
                    chat = httpx.get(
                        base + "/api/bandeja/conversaciones", params={"search": tel[n], "limit": 5}
                    ).json()["items"][0]
                    historial.append(
                        json.dumps(
                            httpx.get(
                                base + f"/api/bandeja/conversaciones/{chat['conversation_id']}/mensajes"
                            ).json(),
                            ensure_ascii=False,
                        )
                    )
                verificar(
                    "M4 asistente: con «Mía» la respuesta dice Mía; al cambiar a «Luz», la siguiente dice Luz; la Bandeja no muestra {asistente}",
                    any("Soy Mía" in t for t in t_a)
                    and any("Soy Luz" in t for t in t_b)
                    and "{asistente}" not in " ".join(t_a + t_b)
                    and "Mía" in historial[0]
                    and "{asistente}" not in historial[0] + historial[1],
                    primera=t_a,
                    segunda=t_b,
                )

                # --- M7 migración: K7 nació MARCA y quedó VENTAS con la misma guía y la misma respuesta.
                ficha_k7 = next(
                    n
                    for n in httpx.get(base + "/api/admin/numeros-whatsapp").json()
                    if n["id"] == str(ids["K7"])
                )
                t_k7 = await escribir("K7", 10, "Quiero información general sobre quiénes son")
                verificar(
                    "M7 migración: el número que era MARCA queda VENTAS, misma guía y misma respuesta",
                    ficha_k7["proposito"] == "VENTAS"
                    and ficha_k7["guia"] == GUIA_K7
                    and any(GUIA_K7 in t for t in t_k7),
                    proposito=ficha_k7["proposito"],
                    respuesta=t_k7,
                )

                # --- M5 «Valeria» escrito a mano no se toca aunque el número tenga asistente.
                cambiar_numero("K7", asistenteNombre="Mía", guia=GUIA_K7_VALERIA)
                t_val = await escribir("K7", 11, "Quiero información general sobre quiénes son")
                verificar(
                    "M5 «Valeria» a mano: sale «Valeria» tal cual por un número con asistente «Mía»",
                    any("Valeria" in t for t in t_val) and not any("Mía" in t for t in t_val),
                    respuesta=t_val,
                )

                # --- M6 sin cambios: N0 (sin marca, cerebro ni asistente), evento gratuito y de pago.
                eventos = {}
                fecha = (datetime.now() + timedelta(days=4)).date().isoformat()
                for clave, nombre, pago in (
                    ("gratis", "Taller gratis 038", False),
                    ("pago", "Retiro de pago 038", True),
                ):
                    condiciones = (
                        {"acceso": "PAGO", "precio": 30, "moneda": "PEN", "modoCobro": "CRM"} if pago else {}
                    )
                    alta = httpx.post(
                        base + "/api/admin/altas",
                        headers={"Idempotency-Key": str(nuevo_id())},
                        json={
                            "evento": {"nombre": f"{nombre} {sufijo}", "quienDirige": "Ana Torres"},
                            "campana": {
                                "dias": [{"fecha": fecha, "inicio": "09:00", "fin": "18:00"}],
                                "ciudad": "Lima",
                                "sede": "Local de ensayo",
                                "direccion": "Av. Ejército 101",
                                **condiciones,
                            },
                            "prepararConIA": False,
                        },
                    )
                    assert alta.status_code == 201, alta.text
                    campanas_creadas.append(alta.json()["campanaId"])
                    det = httpx.get(base + "/api/admin/eventos/" + alta.json()["eventoId"]).json()
                    with psycopg.connect(DB) as con:
                        con.execute(
                            "UPDATE crm.evento SET publicado=true, inscripcion_whatsapp=true WHERE id=%s",
                            (alta.json()["eventoId"],),
                        )
                    camp = httpx.get(base + "/api/admin/campanas/" + alta.json()["campanaId"]).json()
                    eventos[clave] = {**alta.json(), "codigo": camp["codigo"], "dia": det["dias"][0]["id"]}
                await sincronizar()
                t_n0 = await escribir("N0", 12, "Hola")
                t_gratis = await escribir("N0", 13, f"Hola, quiero ir (c:{eventos['gratis']['codigo']})")
                t_pago = await escribir("N0", 14, f"Hola, quiero ir (c:{eventos['pago']['codigo']})")
                reg_g = await inscribir_y_confirmar(
                    crm,
                    ids["N0"],
                    UUID(eventos["gratis"]["eventoId"]),
                    UUID(eventos["gratis"]["dia"]),
                    tel[15],
                    "Gina Gratis",
                    True,
                )
                reg_p = await inscribir_y_confirmar(
                    crm,
                    ids["N0"],
                    UUID(eventos["pago"]["eventoId"]),
                    UUID(eventos["pago"]["dia"]),
                    tel[16],
                    "Paco Pago",
                    False,
                )
                with psycopg.connect(DB) as con:
                    orden = con.execute(
                        "SELECT count(*) FROM crm.orden_pago WHERE asistente_id=%s AND estado='PENDIENTE'",
                        (reg_p,),
                    ).fetchone()[0]
                    ordenes_g = con.execute(
                        "SELECT count(*) FROM crm.orden_pago WHERE asistente_id=%s", (reg_g,)
                    ).fetchone()[0]
                marca_n0, cerebro_n0 = cerebro_de_numero("N0")
                todo_n0 = " ".join(t_n0 + t_gratis + t_pago)
                verificar(
                    "M6 sin cambios: N0 conserva su menú y sus ofertas; evento gratuito sin orden y de pago con una orden pendiente; sin marca ni cerebro",
                    bool(t_n0)
                    and bool(t_gratis)
                    and bool(t_pago)
                    and GUIA_S1_BASE not in todo_n0
                    and R_PARAISO not in todo_n0
                    and R_RENASER not in todo_n0
                    and marca_n0 is None
                    and cerebro_n0 == []
                    and orden == 1
                    and ordenes_g == 0,
                    n0=t_n0,
                    gratis=t_gratis,
                    pago=t_pago,
                    ordenes_pago=orden,
                )

                # --- M8 archivar la marca de Paraíso en el CRM: el feed la retira; el número sigue con su guía y sin cerebro.
                # Se archiva la marca de ensayo (RENASER 038) para no tocar la sembrada.
                archivada = httpx.post(base + f"/api/admin/marcas/{renaser}/archivar")
                assert archivada.status_code in (200, 204), archivada.text
                await sincronizar()
                with store.conexion() as con:
                    pub = con.execute(
                        "SELECT retirada FROM publicacion WHERE entidad_externa=%s ORDER BY revision DESC LIMIT 1",
                        (f"marca:{renaser}",),
                    ).fetchone()
                marca_v2, cerebro_v2 = cerebro_de_numero("V2")
                t_v2 = await escribir("V2", 17, "Quiero información general sobre quiénes son")
                t_v2b = await escribir("V2", 18, "¿tiene costo?")
                verificar(
                    "M8 marca archivada: el feed la retira; V2 sigue respondiendo su guía y ya no usa el cerebro de la marca",
                    pub is not None
                    and pub["retirada"] is True
                    and marca_v2 is None
                    and cerebro_v2 == []
                    and any(GUIA_V2 in t for t in t_v2)
                    and not any(R_RENASER in t for t in t_v2b),
                    guia=t_v2,
                    costo=t_v2b,
                )
        api.close()
        return resultados
    except Exception as e:  # noqa: BLE001 - se informa como una verificación fallida y la corrida sale con código 1
        import traceback

        resultados.append(
            {
                "caso": "Error inesperado en la corrida",
                "estado": "FALLIDO",
                "error": repr(e)[:600],
                "traza": traceback.format_exc().splitlines()[-6:],
            }
        )
        return resultados
    finally:
        for fid in faqs:
            try:
                httpx.delete(base + f"/api/admin/conocimiento/faq/{fid}", timeout=10)
            except httpx.HTTPError:
                pass
        for cid in campanas_creadas:
            try:
                httpx.post(base + f"/api/admin/campanas/{cid}/archivar", timeout=10)
            except httpx.HTTPError:
                pass
        if servidor:
            servidor.should_exit = True
        if proceso and proceso.poll() is None:
            proceso.terminate()
            try:
                proceso.wait(timeout=10)
            except subprocess.TimeoutExpired:
                proceso.kill()
                proceso.wait(timeout=5)
        store.cerrar()
        with psycopg.connect(BOT_DB, autocommit=True) as con:
            con.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(settings.database_schema)))


GUIA_S1_BASE = "Atendemos dudas de soporte de los talleres de Paraíso"
GUIA_S1 = GUIA_S1_BASE + ", quiénes somos y cómo ayudarte."
GUIA_S1_ASIST = "Soy {asistente}. " + GUIA_S1
GUIA_V2 = "Somos RENASER: acompañamos a quienes quieren crecer con calma, información general."
GUIA_K7 = "Somos Kelin: acompañamos tus finanzas personales, información general."
GUIA_K7_VALERIA = "Soy Valeria, de la campaña de Kelin: información general sobre quiénes somos."


def store_numeros(store, phone_number_id):
    """Las cuentas del bot con ese número de Meta (para comprobar que algo no se creó)."""
    with store.conexion() as con:
        return con.execute(
            "SELECT id FROM cuenta_canal WHERE cuenta_externa=%s", (phone_number_id,)
        ).fetchall()


AMBITO_SEG = "renaser-seguimiento-recorrido-ficticio"
TOKEN_SEG = "credencial-ficticia-seguimiento-recorrido-http"
PNID_SEG = "88410"
LIMA_ZONA = ZoneInfo("America/Lima")
MIN_, H_, DIA_ = timedelta(minutes=1), timedelta(hours=1), timedelta(days=1)


def lima_a(dia, h, mi=0):
    """La fecha `dia` (de Lima) a la hora h:mi de Lima, en UTC."""
    return datetime(dia.year, dia.month, dia.day, h, mi, tzinfo=LIMA_ZONA).astimezone(UTC)


async def probar_seguimiento_recorrido(salida):
    """Seguimiento a quien no responde (spec 036, R5 a R9) de punta a punta, con el CRM real (el JAR) y un bot real.

    El equipo arma la conversación de cada campaña por la API de la consola (plantilla, borrador con el seguimiento
    ENCENDIDO, validación y publicación) y el bot la recibe por el feed de publicaciones. Las personas escriben por
    webhook firmado con el código de la campaña y el bot les contesta (la ancla). El seguimiento lo ejecuta
    `SeguimientoNoResponde` con un reloj controlado: no se esperan horas, y cada paso se alcanza con su propia vuelta
    (nunca varios pasos de golpe: un paso con más de 2 h de atraso queda OMITIDO). Cada vuelta corre tres workers
    en paralelo en el mismo instante y luego uno nuevo (un reinicio): así R9 se mide en todo el recorrido.

    Límites: la ancla (la hora de los mensajes de la persona y del bot) se fija en la base del bot a una hora de
    Lima conocida, mañana, para que todo lo que se programe quede en el futuro del reloj real; las plantillas se
    aprueban en la base del bot y del CRM porque no hay Meta real; el pago confirmado como causa de parada lo cubre
    la prueba de integración del bot (aquí: responder y la baja).
    """
    from concurrent.futures import ThreadPoolExecutor

    from psycopg.errors import UniqueViolation

    from renaser_conversacion.dominio.seguimiento_recorrido import SeguimientoNoResponde

    sufijo = str(secrets.randbelow(10**5)).zfill(5)
    nombres_tel = ["A_g", "B_g", "C_g", "A_p", "B_p", "C_p", "G", "R7", "OFF", "H"]
    tel = {n: f"519{sufijo}0{i:02d}" for i, n in enumerate(nombres_tel)}
    renaser = nuevo_id()
    ev = {"g": nuevo_id(), "p": nuevo_id()}
    dia_ev = {"g": nuevo_id(), "p": nuevo_id()}
    camp = {k: nuevo_id() for k in ("g", "p", "r7", "off")}
    cod = {k: "".join(secrets.choice("23456789abcdefghjkmnpqrstvwxyz") for _ in range(8)) for k in camp}
    puerto_bot, puerto = puerto_libre(), puerto_libre()
    base_bot, base = f"http://127.0.0.1:{puerto_bot}", f"http://127.0.0.1:{puerto}"
    settings = Settings(
        _env_file=None,
        environment="test",
        database_url=SecretStr(BOT_DB),
        database_schema="http_seg_rec_" + nuevo_id().hex,
        burst_seconds=0,
        channel_mode="fake",
        crm_base_url=base,
        crm_token=SecretStr(TOKEN_SEG),
        crm_cuentas=frozenset({renaser}),
        crm_permitir_http_local=True,
        clave_tokens=SecretStr(base64.b64encode(os.urandom(32)).decode()),
    )
    aplicar(settings)
    store = Almacen(settings)
    store.abrir()
    servidor, proceso, resultados, fallos = None, None, [], []

    def verificar(caso, condicion, **extra):
        resultados.append({"caso": caso, "estado": "APROBADO" if condicion else "FALLO", **extra})
        if not condicion:
            fallos.append(caso)

    try:
        with store.conexion() as con:
            con.execute(
                """INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase,principal,nombre,numero_visible)
                VALUES(%s,%s,%s,'NUEVO',true,'Renaser',%s)""",
                (renaser, AMBITO_SEG, PNID_SEG, VISIBLE_RENASER),
            )
            # Ajustes: horario 08:00 a 20:00 y topes. El seguimiento cuenta como COMERCIAL: para que salgan sus cinco
            # pasos se sube el tope comercial (3 al día y 6 por semana); más abajo, una persona con los por defecto.
            con.execute(
                """INSERT INTO calendario_contacto(cuenta_id,hora_inicio,hora_fin,tope_comercial_dia,
                tope_comercial_semana,tope_transaccional_dia) VALUES(%s,'08:00','20:00',3,6,3)""",
                (renaser,),
            )
        app = crear_app(settings, store)
        servidor = uvicorn.Server(uvicorn.Config(app, host="127.0.0.1", port=puerto_bot, log_level="warning"))
        threading.Thread(target=servidor.run, daemon=True).start()
        assert esperar(lambda: responde(base_bot + "/health/live"), 20), "API del bot no inició"
        api = httpx.Client(base_url=base_bot, timeout=30)

        permisos = [
            {
                "token_sha256": hashlib.sha256(TOKEN_SEG.encode()).hexdigest(),
                "ambito": AMBITO_SEG,
                "cuentas": [str(renaser)],
                "eventos": [str(e) for e in ev.values()],
                "scopes": [
                    "crm:knowledge:read",
                    "crm:identity",
                    "crm:operations",
                    "crm:operations:read",
                    "crm:records:read",
                    "crm:attendance:read",
                    "crm:tickets:read",
                    "crm:capture",
                    "crm:capture:read",
                ],
            }
        ]
        extra = [
            "--renaser.gestion-eventos=true",
            f"--renaser.meta.phone-number-id={PNID_SEG}",
            f"--renaser.campanas.api-base=https://127.0.0.1:{puerto}",
            "--renaser.archivos.secreto=secreto-de-ensayo-de-enlaces",
        ]
        args = argumentos_crm(puerto, salida, permisos, extra=extra)
        with (salida / "java-seguimiento-recorrido.log").open("w") as log:
            proceso = subprocess.Popen(
                args,
                cwd=ROOT,
                stdout=log,
                stderr=subprocess.STDOUT,
                env={
                    "PATH": os.environ.get("PATH", "/usr/bin:/bin"),
                    "LANG": "C.UTF-8",
                    "TZ": "America/Lima",
                },
            )

            def crm_listo():
                if proceso.poll() is not None:
                    raise RuntimeError("Java del seguimiento terminó antes de estar listo")
                return responde(base + "/actuator/health")

            assert esperar(crm_listo, 90, 0.4), "Java del seguimiento no inició"
            activar = httpx.post(
                base + "/api/admin/cobros/cuentas",
                json={
                    "proveedor": "SIMULADOR",
                    "alias": "Cuenta de ensayo",
                    "referenciaCredenciales": SECRETO_SIMULADOR,
                },
            )
            assert activar.status_code in (201, 409), activar.text

            # Eventos y campañas (gratuito y de pago); las plantillas de marketing aprobadas en el CRM.
            with psycopg.connect(DB) as con:
                crear_evento(con, ev["g"], dia_ev["g"], "Taller gratuito del seguimiento")
                crear_evento(con, ev["p"], dia_ev["p"], "Taller de pago del seguimiento")
                for k, e in (("g", "g"), ("r7", "g"), ("off", "g"), ("p", "p")):
                    pago = k == "p"
                    con.execute(
                        """INSERT INTO crm.campana (id, evento_id, dia_evento_id, nombre, codigo, estado,
                        ruta_activa, creado_por, creado_en, actualizado_en"""
                        + (", acceso, precio, moneda, modo_cobro)" if pago else ")")
                        + """ VALUES (%s,%s,%s,%s,%s,'ACTIVA',false,'ensayo',now(),now()"""
                        + (",'PAGO',30.00,'PEN','CRM')" if pago else ")"),
                        (camp[k], ev[e], dia_ev[e], "Campaña " + k, cod[k]),
                    )
                    con.execute(
                        "INSERT INTO crm.campana_dia (campana_id, dia_evento_id) VALUES (%s,%s)",
                        (camp[k], dia_ev[e]),
                    )
                for nombre_p in ("invitacion_evento", "ultimo_aviso_evento"):
                    con.execute(
                        """INSERT INTO crm.plantilla_whatsapp(id,nombre,idioma,categoria,estado,cuerpo,origen,
                        creado_por,creado_en,actualizado_en) VALUES(%s,%s,'es','MARKETING','APROBADA',%s,'META',
                        'ensayo',now(),now())
                        ON CONFLICT (cuenta_clave, nombre, idioma) DO UPDATE SET estado='APROBADA'""",
                        (nuevo_id(), nombre_p, "Hola {{1}}, te esperamos en {{2}} ({{3}})."),
                    )

            def admin(metodo, ruta, **kw):
                cab = {"Idempotency-Key": str(nuevo_id())} if metodo != "get" else {}
                return getattr(httpx, metodo)(
                    base + "/api/admin/campanas/" + ruta, headers=cab, timeout=30, **kw
                )

            def armar(k, tipo, encendido, ajuste=None):
                """Lo que hace la consola: plantilla, borrador (seguimiento encendido), validación y publicación."""
                r = admin("post", f"{camp[k]}/recorrido/plantilla", json={"tipo": tipo})
                assert r.status_code == 201, r.text
                borrador, rev = r.json()["borrador"], r.json()["borradorRevision"]
                assert borrador["seguimiento"]["activo"] is False, "viene apagado (A-02)"
                borrador["seguimiento"]["activo"] = encendido
                if ajuste:
                    ajuste(borrador["seguimiento"])
                r = admin(
                    "put",
                    f"{camp[k]}/recorrido/borrador",
                    json={"definicion": borrador, "borradorRevision": rev},
                )
                assert r.status_code == 200, r.text
                v = admin("get", f"{camp[k]}/recorrido/validacion").json()
                assert v["lista"], v
                r = admin(
                    "post", f"{camp[k]}/recorrido/publicaciones", json={"motivo": "ensayo del seguimiento"}
                )
                assert r.status_code == 201, r.text
                return borrador

            def solo_r7(seg):
                seg["pasos"] = [
                    {
                        "tras_minutos": 15,
                        "tipo": "TEXTO",
                        "variantes": ["{nombre}, ¿viste la info de {{evento}}?"],
                    },
                    {
                        "tras_minutos": 1500,
                        "tipo": "TEXTO",
                        "variantes": ["{nombre}, ¿seguimos con {{evento}}?"],
                    },
                    {"tras_minutos": 1560, "tipo": "PLANTILLA", "plantilla": "invitacion_evento"},
                ]

            cinco = armar("g", "GRATUITO", True)["seguimiento"]["pasos"]
            armar("p", "PAGADO", True)
            armar("r7", "GRATUITO", True, solo_r7)
            armar("off", "GRATUITO", False)
            verificar(
                "CRM: el seguimiento se arma y se publica por la API de la consola con los 5 pasos (15, 180 y 1200 min "
                "de texto; 2880 y 5760 min de plantilla invitacion_evento y ultimo_aviso_evento)",
                [(p["tras_minutos"], p["tipo"]) for p in cinco]
                == [(15, "TEXTO"), (180, "TEXTO"), (1200, "TEXTO"), (2880, "PLANTILLA"), (5760, "PLANTILLA")]
                and [p.get("plantilla") for p in cinco[3:]] == ["invitacion_evento", "ultimo_aviso_evento"],
            )

            canal = CanalQueAnota()
            envios = Despachador(store, canal)

            def decir(telefono, texto, perfil=None):
                firmar_y_enviar(
                    api,
                    settings,
                    PNID_SEG,
                    {
                        "id": "wamid.seg." + str(nuevo_id()),
                        "from": telefono,
                        "timestamp": str(int(ahora().timestamp())),
                        "type": "text",
                        "text": {"body": texto},
                    },
                    perfil,
                )

            def drenar():
                while envios.una_vez():
                    pass

            def consulta(sentencia, *params):
                with store.conexion() as con:
                    return con.execute(sentencia, params).fetchall()

            def pasos_de(t_):
                return consulta(
                    """SELECT s.paso,s.estado,s.motivo,s.programado_en FROM seguimiento_envio s
                    JOIN recorrido r ON r.id=s.recorrido_id JOIN conversacion c ON c.id=r.conversacion_id
                    JOIN identidad_canal i ON i.id=c.identidad_id WHERE i.interlocutor=%s
                    ORDER BY s.created_at,s.paso""",
                    tel[t_],
                )

            def envios_de(t_):
                return consulta(
                    """SELECT e.contenido,e.estado,e.created_at,e.idempotency_key,e.motivo FROM envio e
                    JOIN conversacion c ON c.id=e.conversacion_id JOIN identidad_canal i ON i.id=c.identidad_id
                    WHERE e.origen='SEGUIMIENTO' AND i.interlocutor=%s ORDER BY e.created_at,e.idempotency_key""",
                    tel[t_],
                )

            def estados(t_):
                return [(p["paso"], p["estado"], p["motivo"]) for p in pasos_de(t_)]

            def tipos(t_):
                return [e["contenido"]["type"] for e in envios_de(t_)]

            def fijar_ancla(t_, t):
                """La persona escribió un segundo antes de que el bot le contestara a la hora t."""
                with store.conexion() as con:
                    c = con.execute(
                        """SELECT c.id FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
                        WHERE i.interlocutor=%s""",
                        (tel[t_],),
                    ).fetchone()
                    con.execute(
                        """UPDATE mensaje SET revision=revision+1,
                        occurred_at=CASE direccion WHEN 'ENTRANTE' THEN %s - interval '1 second' ELSE %s END
                        WHERE conversacion_id=%s""",
                        (t, t, c["id"]),
                    )
                    con.execute(
                        "UPDATE conversacion SET ultima_entrada=%s - interval '1 second',revision=revision+1 WHERE id=%s",
                        (t, c["id"]),
                    )

            reinicios = {"hilos": 0}

            def vuelta(t, hilos=3):
                """R9: tres workers a la vez en el mismo instante y luego uno nuevo (un reinicio), con el reloj en t."""

                def una(_):
                    return SeguimientoNoResponde(store, reloj=lambda: t).una_vez()

                with ThreadPoolExecutor(hilos) as pool:
                    list(pool.map(una, range(hilos)))
                una(0)
                reinicios["hilos"] += hilos + 1
                drenar()

            async with ClienteCRM(
                base, SecretStr(TOKEN_SEG), frozenset({renaser}), permitir_http_local=True
            ) as crm:
                herramientas = HerramientasNegocio(store, crm)
                turnos = Turnos(store, Coordinador(settings), herramientas)
                atribuciones = Atribuciones(store, crm)
                conocimiento = ConocimientoCRM(store, crm, [renaser])

                async def correr():
                    for _ in range(40):
                        ocupado = await turnos.una_vez()
                        ocupado = await atribuciones.una_vez() or ocupado
                        ocupado = await herramientas.una_vez() or ocupado
                        while envios.una_vez():
                            ocupado = True
                        if not ocupado:
                            break

                with store.conexion() as con:
                    for nombre_p in ("invitacion_evento", "ultimo_aviso_evento"):
                        con.execute(
                            """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
                            variables,fuente,valid_until) VALUES(%s,%s,%s,%s,'es','APROBADA','CAMPANA',%s,'ensayo',
                            now()+interval '60 days')""",
                            (nuevo_id(), AMBITO_SEG, renaser, nombre_p, ["1", "2", "3"]),
                        )
                await conocimiento.una_vez()
                vigentes = consulta("SELECT codigo,version,definicion FROM recorrido_version WHERE vigente")
                recibidas = {v["codigo"]: v for v in vigentes}
                verificar(
                    "El bot recibe por el feed las conversaciones publicadas, con el seguimiento encendido en las 3 y "
                    "apagado en la otra",
                    {
                        c: bool(recibidas[cod[k]]["definicion"]["seguimiento"]["activo"])
                        for k, c in cod.items()
                    }
                    == {cod["g"]: True, cod["p"]: True, cod["r7"]: True, cod["off"]: False}
                    and all(recibidas[cod[k]]["version"] == 1 for k in cod),
                    recibidas=len(recibidas),
                )

                # --- Las personas escriben con el código y el bot les contesta (esa respuesta es la ancla).
                codigo_de = {
                    "A_g": "g", "B_g": "g", "C_g": "g", "G": "g", "H": "g",
                    "A_p": "p", "B_p": "p", "C_p": "p", "R7": "r7", "OFF": "off",
                }  # fmt: skip
                for quien, k in codigo_de.items():
                    decir(tel[quien], f"Hola, quiero info del taller (c:{cod[k]})", "Ana Torres")
                    await correr()
                saludos = {q: [s for s in canal.salidas if s["interlocutor"] == tel[q]] for q in tel}
                verificar(
                    "Cada persona recibió la respuesta del recorrido de su campaña (la ancla)",
                    all(len(s) >= 1 for s in saludos.values()),
                    respuestas={q: len(s) for q, s in saludos.items()},
                )
                with store.conexion() as con:
                    estado_rec = {
                        f["interlocutor"]: f["estado_canonico"]
                        for f in con.execute(
                            """SELECT i.interlocutor,r.estado_canonico FROM recorrido r JOIN conversacion c
                            ON c.id=r.conversacion_id JOIN identidad_canal i ON i.id=c.identidad_id"""
                        ).fetchall()
                    }
                verificar(
                    "Todas están dentro del recorrido, todavía sin inscribirse (INTERES)",
                    all(estado_rec.get(t_) == "INTERES" for t_ in tel.values()),
                    estados=estado_rec,
                )
                base_salidas = {q: len(s) for q, s in saludos.items()}

                # --- La línea de tiempo: mañana (Lima) es el día D; la ancla de casi todos es D 12:00.
                D = (datetime.now(LIMA_ZONA) + DIA_).date()
                T0 = lima_a(D, 12)
                T_G = lima_a(D, 22, 45)
                T_H = lima_a(D + timedelta(days=6), 12)
                T_R7 = lima_a(D, 12)
                anclas = {q: T0 for q in tel} | {"G": T_G, "H": T_H, "R7": T_R7}
                for q, t in anclas.items():
                    fijar_ancla(q, t)

                def dia(n, h, mi=0):
                    return lima_a(D + timedelta(days=n), h, mi)

                # R5: se programan los cinco pasos contando desde la ancla.
                vuelta(T0 + 1 * MIN_)
                verificar(
                    "R5 los cinco pasos quedan programados a +15 min, +3 h, +20 h, +2 días y +4 días de la ancla",
                    [p["programado_en"] for p in pasos_de("A_g")]
                    == [T0 + 15 * MIN_, T0 + 3 * H_, T0 + 20 * H_, T0 + 2 * DIA_, T0 + 4 * DIA_]
                    and [p["programado_en"] for p in pasos_de("A_p")][0] == T0 + 15 * MIN_,
                )
                vuelta(T0 + 14 * MIN_)
                verificar(
                    "R5 a los 14 min todavía no sale nada", all(not envios_de(q) for q in tel), enviados=0
                )

                # Paso 1 (+15 min).
                vuelta(T0 + 16 * MIN_)
                primeros = {q: envios_de(q) for q in tel}
                verificar(
                    "R5 a los 15 min sale el primer texto a quien no ha respondido (evento gratuito y de pago)",
                    all(len(primeros[q]) == 1 and primeros[q][0]["contenido"]["type"] == "text"
                        for q in ("A_g", "B_g", "C_g", "A_p", "B_p", "C_p", "R7"))
                    and primeros["A_g"][0]["contenido"]["body"].startswith("Ana, ")
                    and primeros["A_g"][0]["estado"] == "ACEPTADO"
                    and not primeros["G"] and not primeros["OFF"] and not primeros["H"],
                    texto_gratuito=primeros["A_g"][0]["contenido"]["body"],
                    texto_pago=primeros["A_p"][0]["contenido"]["body"],
                )  # fmt: skip

                # R6: B responde y C pide la baja, después del primer mensaje (no se procesa: es lo único que cuenta).
                for q in ("B_g", "B_p"):
                    decir(tel[q], "Sí, ya vi la información, gracias")
                for q in ("C_g", "C_p"):
                    decir(tel[q], "BAJA")

                # AC-08: el equipo cambia el texto del paso de 3 h, publica, y el bot lo recibe.
                nuevo_texto = "Hola de nuevo, ¿pudiste ver la info de {{evento}}?"
                for k in ("g", "p"):
                    v = admin("get", f"{camp[k]}/recorrido/flujo").json()
                    borrador = v["borrador"]
                    borrador["seguimiento"]["pasos"][1]["variantes"] = [nuevo_texto]
                    r = admin(
                        "put",
                        f"{camp[k]}/recorrido/borrador",
                        json={"definicion": borrador, "borradorRevision": v["borradorRevision"]},
                    )
                    assert r.status_code == 200, r.text
                    r = admin(
                        "post",
                        f"{camp[k]}/recorrido/publicaciones",
                        json={"motivo": "texto nuevo de las 3 h"},
                    )
                    assert r.status_code == 201, r.text
                conocimiento.proxima = 0  # el bot lee el feed cada minuto: aquí, ya
                await conocimiento.una_vez()
                versiones = {
                    f["codigo"]: f["version"]
                    for f in consulta("SELECT codigo,version FROM recorrido_version WHERE vigente")
                }
                verificar(
                    "AC-08 el bot recibe la versión 2 con el texto nuevo de las 3 h (sin tocar código)",
                    versiones[cod["g"]] == 2 and versiones[cod["p"]] == 2 and versiones[cod["off"]] == 1,
                    versiones=[(k, v) for k, v in versiones.items()],
                )

                # Paso 2 (+3 h).
                vuelta(T0 + 3 * H_ + 1 * MIN_)
                a = {q: envios_de(q) for q in ("A_g", "A_p", "B_g", "B_p", "C_g", "C_p")}
                esperado = "Hola de nuevo, ¿pudiste ver la info de Taller {} del seguimiento?"
                verificar(
                    "R5 a las 3 h sale el segundo texto, el de las 3 h, a quien sigue sin responder",
                    len(a["A_g"]) == 2 and len(a["A_p"]) == 2,
                )
                verificar(
                    "AC-08 el siguiente envío usa el texto nuevo (gratuito y de pago)",
                    a["A_g"][1]["contenido"]["body"] == esperado.format("gratuito")
                    and a["A_p"][1]["contenido"]["body"] == esperado.format("de pago"),
                    texto=a["A_g"][1]["contenido"]["body"],
                )
                verificar(
                    "R6 quien respondió después del primer mensaje no recibe el de las 3 h; quien pidió la baja, tampoco "
                    "(gratuito y de pago)",
                    all(len(a[q]) == 1 for q in ("B_g", "B_p", "C_g", "C_p"))
                    and estados("B_g")[1:] == [(i, "CANCELADO", "respondio") for i in range(1, 5)]
                    and estados("B_p")[1:] == [(i, "CANCELADO", "respondio") for i in range(1, 5)]
                    and estados("C_g")[1:] == [(i, "CANCELADO", "baja") for i in range(1, 5)]
                    and estados("C_p")[1:] == [(i, "CANCELADO", "baja") for i in range(1, 5)],
                    B=estados("B_g")[1:3], C=estados("C_g")[1:3],
                )  # fmt: skip

                # R8: G escribió a las 22:45; su primer paso vence a las 23:00 (fuera del horario 08:00 a 20:00).
                vuelta(dia(0, 23, 1))
                g = pasos_de("G")[0]
                verificar(
                    "R8 un paso que vence a las 23:00 no sale: se reprograma a las 08:00 del día siguiente",
                    not envios_de("G")
                    and (g["estado"], g["motivo"]) == ("PENDIENTE", "calendario_fuera_de_horario")
                    and g["programado_en"] == dia(1, 8),
                    reprogramado_a=g["programado_en"].astimezone(LIMA_ZONA).isoformat(),
                )
                vuelta(dia(1, 2))  # el de 3 h (01:45) también cae fuera del horario
                vuelta(dia(1, 7, 59))
                verificar(
                    "R8 a las 07:59 todavía no sale nada de G ni de nadie",
                    not envios_de("G") and len(envios_de("A_g")) == 2,
                )
                vuelta(dia(1, 8))
                gs = envios_de("G")
                verificar(
                    "R8 a las 08:00 sale lo reprogramado, en su orden, y el de 20 h de A (+20 h exactas)",
                    len(gs) == 2
                    and all(e["created_at"] == dia(1, 8) for e in gs)
                    and [e["idempotency_key"][-1] for e in gs] == ["0", "1"]
                    and len(envios_de("A_g")) == 3 and len(envios_de("A_p")) == 3,
                )  # fmt: skip
                with store.conexion() as con:
                    decisiones = [
                        d["decision"]
                        for d in con.execute(
                            """SELECT d.decision FROM calendario_decision d JOIN identidad_canal i
                            ON i.interlocutor=d.interlocutor WHERE i.interlocutor=%s ORDER BY d.en""",
                            (tel["G"],),
                        ).fetchall()
                    ]
                verificar(
                    "R8 el calendario dejó asentado el REPROGRAMADO y luego el PERMITIDO",
                    decisiones[:2] == ["REPROGRAMADO", "REPROGRAMADO"] and "PERMITIDO" in decisiones,
                    decisiones=decisiones,
                )

                # R7: a las 25 h (T0 + 25 h = D+1 13:00) el texto del paso de 25 h no sale; la plantilla sí.
                vuelta(dia(1, 13, 1))
                verificar(
                    "R7 a las 25 h sin respuesta el texto no sale: queda OMITIDO por ventana cerrada",
                    estados("R7")[1] == (1, "OMITIDO", "ventana_cerrada") and tipos("R7") == ["text"],
                    estados=estados("R7"),
                )
                vuelta(dia(1, 14, 1))
                verificar(
                    "R7 a las 26 h sale la plantilla aprobada, nunca texto libre",
                    tipos("R7") == ["text", "template"]
                    and envios_de("R7")[1]["contenido"]["name"] == "invitacion_evento",
                )
                vuelta(dia(1, 19))
                vuelta(dia(2, 12, 1))
                verificar(
                    "R5 al día 2 sale la plantilla invitacion_evento (gratuito y de pago)",
                    tipos("A_g") == ["text"] * 3 + ["template"]
                    and envios_de("A_g")[3]["contenido"]["name"] == "invitacion_evento"
                    and tipos("A_p") == ["text"] * 3 + ["template"],
                    variables=envios_de("A_g")[3]["contenido"]["variables"],
                )
                vuelta(
                    dia(2, 22, 46)
                )  # el paso del día 2 de G vence a las 22:45: fuera del horario, pasa a las 08:00
                vuelta(dia(3, 8))
                vuelta(dia(4, 12, 1))
                verificar(
                    "R5 al día 4 sale la plantilla ultimo_aviso_evento: en total 3 textos y 2 plantillas "
                    "(gratuito y de pago)",
                    tipos("A_g") == ["text"] * 3 + ["template"] * 2
                    and envios_de("A_g")[4]["contenido"]["name"] == "ultimo_aviso_evento"
                    and tipos("A_p") == ["text"] * 3 + ["template"] * 2,
                )
                vuelta(dia(4, 22, 46))
                vuelta(dia(5, 8))
                vuelta(dia(5, 12))

                # R8 con los topes por defecto (1 comercial al día): el segundo del mismo día pasa al siguiente.
                with store.conexion() as con:
                    con.execute(
                        """UPDATE calendario_contacto SET tope_comercial_dia=1,tope_comercial_semana=3,
                        tope_transaccional_dia=3,revision=revision+1 WHERE cuenta_id=%s""",
                        (renaser,),
                    )
                vuelta(dia(6, 12, 1))
                vuelta(dia(6, 12, 16))
                verificar("R8 (topes por defecto) el primer paso sale el día D+6", tipos("H") == ["text"])
                vuelta(dia(6, 15, 1))
                h1 = pasos_de("H")[1]
                verificar(
                    "R8 (topes por defecto 1 al día) el segundo del mismo día no sale: pasa al día siguiente en horario",
                    tipos("H") == ["text"] and h1["estado"] == "PENDIENTE"
                    and h1["programado_en"] == dia(7, 8),
                    paso_1=(h1["estado"], h1["motivo"], h1["programado_en"].astimezone(LIMA_ZONA).isoformat()),
                )  # fmt: skip
                vuelta(dia(7, 8))
                verificar(
                    "R8 (topes por defecto) al día siguiente a las 08:00 sale el segundo paso",
                    tipos("H") == ["text", "text"] and envios_de("H")[1]["created_at"] == dia(7, 8),
                    estados=estados("H"),
                )
                vuelta(dia(8, 8))  # el de 20 h: la ventana se cerró y la plantilla de H no se le programó

                # «Ninguno más»: el reloj sigue avanzando y nada nuevo sale.
                antes = {q: len(envios_de(q)) for q in tel}
                for t in (dia(9, 12), dia(15, 12), dia(40, 12)):
                    vuelta(t)
                despues = {q: len(envios_de(q)) for q in tel}
                final = {q: len(envios_de(q)) for q in tel}
                verificar(
                    "R5 exactamente 5 envíos (3 textos y 2 plantillas) a quien no responde, y ninguno más al seguir "
                    "avanzando el reloj (gratuito y de pago)",
                    final["A_g"] == 5
                    and final["A_p"] == 5
                    and antes == despues
                    and all(p["estado"] == "ENVIADO" for p in pasos_de("A_g"))
                    and all(p["estado"] == "ENVIADO" for p in pasos_de("A_p")),
                    envios=final,
                )
                verificar(
                    "R6 B responde y C pide la baja: reciben solo el primer mensaje y nada más, nunca",
                    all(final[q] == 1 for q in ("B_g", "B_p", "C_g", "C_p")),
                )
                verificar(
                    "Seguimiento apagado en otra campaña: no se programa ni sale nada",
                    pasos_de("OFF") == [] and envios_de("OFF") == [],
                )

                # R7 en todo el recorrido: pasadas las 24 h de la ancla, solo plantillas.
                libres = []
                for q in tel:
                    for e in envios_de(q):
                        if e["created_at"] > anclas[q] + 24 * H_ and e["contenido"]["type"] != "template":
                            libres.append((q, e["contenido"]["type"]))
                verificar(
                    "R7 fuera de las 24 h nunca salió texto libre, en ningún envío del recorrido",
                    not libres,
                    pasadas_24h=sum(
                        1 for q in tel for e in envios_de(q) if e["created_at"] > anclas[q] + 24 * H_
                    ),
                )

                # R9: nada duplicado tras tantas vueltas en paralelo y reinicios.
                todos = consulta("SELECT idempotency_key FROM envio WHERE origen='SEGUIMIENTO'")
                claves = [e["idempotency_key"] for e in todos]
                sal = {
                    q: len(respuestas_c)
                    for q, respuestas_c in {
                        q: [s for s in canal.salidas if s["interlocutor"] == tel[q]] for q in tel
                    }.items()
                }
                coincide = all(sal[q] - base_salidas[q] == len(envios_de(q)) for q in tel)
                verificar(
                    "R9 con tres workers a la vez en cada instante y un reinicio en cada vuelta: ningún envío duplicado "
                    "(claves únicas y el canal recibió exactamente lo enviado)",
                    len(claves) == len(set(claves)) and coincide,
                    envios=len(claves), workers_corridos=reinicios["hilos"],
                    canal_menos_base={q: sal[q] - base_salidas[q] for q in tel},
                    envios_por_persona={q: len(envios_de(q)) for q in tel},
                    estados_G=estados("G"), estados_H=estados("H"),
                    envios_G=[(e["contenido"]["type"], e["estado"], e["motivo"]) for e in envios_de("G")],
                )  # fmt: skip
                with store.conexion() as con:
                    ancla_a = con.execute(
                        """SELECT s.recorrido_id,s.ancla_mensaje_id FROM seguimiento_envio s JOIN recorrido r
                        ON r.id=s.recorrido_id JOIN conversacion c ON c.id=r.conversacion_id JOIN identidad_canal i
                        ON i.id=c.identidad_id WHERE i.interlocutor=%s LIMIT 1""",
                        (tel["A_g"],),
                    ).fetchone()
                bloqueado = False
                try:
                    with store.conexion() as con:
                        con.execute(
                            """INSERT INTO seguimiento_envio(id,ambito,recorrido_id,ancla_mensaje_id,paso,programado_en)
                            VALUES(%s,%s,%s,%s,0,now())""",
                            (nuevo_id(), AMBITO_SEG, ancla_a["recorrido_id"], ancla_a["ancla_mensaje_id"]),
                        )
                except UniqueViolation:
                    bloqueado = True
                verificar(
                    "R9 la base rechaza un segundo paso con la misma persona, ancla y número", bloqueado
                )
        api.close()
        return {"resultados": resultados, "fallos": fallos}
    except Exception:
        import traceback

        resultados.append({"caso": "ERROR", "estado": "FALLO", "detalle": traceback.format_exc()})
        fallos.append("ERROR")
        return {"resultados": resultados, "fallos": fallos}
    finally:
        if servidor:
            servidor.should_exit = True
        if proceso and proceso.poll() is None:
            proceso.terminate()
            try:
                proceso.wait(timeout=10)
            except subprocess.TimeoutExpired:
                proceso.kill()
                proceso.wait(timeout=5)
        store.cerrar()
        with psycopg.connect(BOT_DB, autocommit=True) as con:
            con.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(settings.database_schema)))


AMBITO_039 = "renaser-039-variables-ficticio"
TOKEN_039 = "credencial-ficticia-039-variables-http"
TOKEN_CONSOLA_039 = "consola-ficticia-039-variables-http"
PNID_039 = "88391"
VISIBLE_039 = "51928439961"
ENLACE_A = "https://meet.ejemplo.test/sala-a"
ENLACE_B = "https://meet.ejemplo.test/sala-b"
FLUJO_FRASE = "seguimiento_frase"
FLUJO_HECHO = "confirmado"
FLUJO_APAGADO = "apagado"


def flujos_039(tipo_pago):
    """Los tres flujos de ensayo de una campaña: por frase (con espera, condición y cola), por hecho y uno apagado."""
    return [
        {
            "id": FLUJO_FRASE,
            "nombre": "Gracias y recordatorio",
            "activo": True,
            "disparador": {"tipo": "FRASE_ENTRADA"},
            "pasos": [
                {"tipo": "ESPERAR", "minutos": 15},
                {
                    "tipo": "CONDICION",
                    "condicion": "RESPONDIO",
                    "si": [
                        {
                            "tipo": "ENVIAR_TEXTO",
                            "variantes": ["{nombre}, gracias por responder. La sesión es aquí: {{enlace}}"],
                        }
                    ],
                    "no": [{"tipo": "ENVIAR_PLANTILLA", "plantilla": "invitacion_evento"}],
                },
                {"tipo": "ESPERAR", "minutos": 1500},
                {"tipo": "ENVIAR_TEXTO", "variantes": ["{nombre}, {{evento}} sigue en pie."]},
            ],
        },
        {
            "id": FLUJO_HECHO,
            "nombre": "Lugar confirmado",
            "activo": True,
            "disparador": {"tipo": "PAGO_CONFIRMADO" if tipo_pago else "INSCRIPCION_CONFIRMADA"},
            "pasos": [
                {"tipo": "ENVIAR_TEXTO", "variantes": ["{nombre}, tu lugar en {{evento}} quedó confirmado."]}
            ],
        },
        {
            "id": FLUJO_APAGADO,
            "nombre": "Apagado de ensayo",
            "activo": False,
            "disparador": {"tipo": "FRASE_ENTRADA"},
            "pasos": [
                {"tipo": "ESPERAR", "minutos": 15},
                {"tipo": "ENVIAR_TEXTO", "variantes": ["Esto no debe salir nunca."]},
            ],
        },
    ]


async def probar_variables_playbooks_flujos(salida):
    """Variables, playbooks de fábrica y flujos simples (spec 039, casos V1 a V11), de punta a punta.

    Un bot real (API de FastAPI en un hilo, canal falso) y un CRM real (el JAR). Cada campaña se da de alta desde su
    playbook de fábrica (evento gratuito y evento de pago) con modalidad virtual y enlace de la sesión. Los flujos
    los arma la consola por la API (borrador con `flujos`, validación y publicación) y los corre `FlujosRecorrido`
    con un reloj controlado: no se esperan horas. Lo que el CRM manda (recordatorios) sale por el canal falso.

    Límites: el tope por hora y los topes del calendario los cubren las pruebas del bot (aquí solo el horario);
    las plantillas se aprueban en la base del bot y en la del CRM porque no hay Meta real.
    """
    from renaser_conversacion.dominio.flujos_recorrido import FlujosRecorrido
    from renaser_conversacion.dominio.seguimiento_recorrido import SeguimientoNoResponde
    from renaser_conversacion.workers.recorridos import Hechos

    MIN_, DIA_ = timedelta(minutes=1), timedelta(days=1)

    sufijo = str(secrets.randbelow(10**5)).zfill(5)
    contador = {"n": 0}

    def telefono():
        contador["n"] += 1
        return f"519{sufijo}{contador['n']:03d}"

    renaser = nuevo_id()
    puerto_bot, puerto = puerto_libre("E2E_PUERTO_BOT"), puerto_libre("E2E_PUERTO_CRM")
    base_bot, base = f"http://127.0.0.1:{puerto_bot}", f"http://127.0.0.1:{puerto}"
    settings = Settings(
        _env_file=None,
        environment="test",
        database_url=SecretStr(BOT_DB),
        database_schema="http_039_" + nuevo_id().hex,
        burst_seconds=0,
        channel_mode="fake",
        crm_base_url=base,
        crm_token=SecretStr(TOKEN_039),
        crm_cuentas=frozenset({renaser}),
        crm_permitir_http_local=True,
        consola_token=SecretStr(TOKEN_CONSOLA_039),
        clave_tokens=SecretStr(base64.b64encode(os.urandom(32)).decode()),
    )
    aplicar(settings)
    store = Almacen(settings)
    store.abrir()
    servidor, proceso, resultados, creadas = None, None, [], []
    falso_modelo = []

    def verificar(caso, condicion, **detalle):
        resultados.append({"caso": caso, "estado": "APROBADO" if condicion else "FALLIDO", **detalle})
        return condicion

    try:
        with store.conexion() as con:
            con.execute(
                """INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase,principal,nombre,numero_visible)
                VALUES(%s,%s,%s,'NUEVO',true,'Renaser',%s)""",
                (renaser, AMBITO_039, PNID_039, VISIBLE_039),
            )
            con.execute(CALENDARIO_ABIERTO, (renaser,))
            variables_plantilla = {
                "entrada_dia": 3,
                "recordatorio_evento": 4,
                "ubicacion_evento": 2,
                "encuesta_post_evento": 2,
            }
            for nombre_p, n in variables_plantilla.items():
                con.execute(
                    """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
                    variables,fuente,valid_until) VALUES(%s,%s,%s,%s,'es','APROBADA','TRAMITE',%s,'ensayo',
                    now()+interval '60 days')""",
                    (nuevo_id(), AMBITO_039, renaser, nombre_p, [str(i) for i in range(1, n + 1)]),
                )
            con.execute(
                """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
                variables,fuente,valid_until) VALUES(%s,%s,%s,'invitacion_evento','es','APROBADA','CAMPANA',%s,
                'ensayo',now()+interval '60 days')""",
                (nuevo_id(), AMBITO_039, renaser, ["1", "2", "3"]),
            )
        app = crear_app(settings, store)
        servidor = uvicorn.Server(uvicorn.Config(app, host="127.0.0.1", port=puerto_bot, log_level="warning"))
        threading.Thread(target=servidor.run, daemon=True).start()
        assert esperar(lambda: responde(base_bot + "/health/live"), 20), "API del bot no inició"
        assert aprovisionar(store, settings), "no quedó lista la consola del equipo"
        api = httpx.Client(base_url=base_bot, timeout=30)

        permisos = [
            {
                "token_sha256": hashlib.sha256(TOKEN_039.encode()).hexdigest(),
                "ambito": AMBITO_039,
                "cuentas": [str(renaser)],
                "eventos": "*",
                "scopes": [
                    "crm:knowledge:read",
                    "crm:identity",
                    "crm:operations",
                    "crm:operations:read",
                    "crm:records:read",
                    "crm:attendance:read",
                    "crm:tickets:read",
                    "crm:capture",
                    "crm:capture:read",
                ],
            }
        ]
        numeros_envio = [{"phone_number_id": PNID_039, "account_id": str(renaser), "fase": "NUEVO"}]
        extra = [
            "--renaser.gestion-eventos=true",
            f"--renaser.meta.phone-number-id={PNID_039}",
            "--renaser.conversacion.envios.habilitado=true",
            f"--renaser.conversacion.envios.ambito={AMBITO_039}",
            "--renaser.conversacion.envios.numeros=" + json.dumps(numeros_envio),
            f"--renaser.conversacion.envios.base-url={base_bot}",
            f"--renaser.conversacion.envios.token={TOKEN_CONSOLA_039}",
            "--renaser.conversacion.envios.permitir-http-local=true",
            f"--renaser.campanas.api-base=https://127.0.0.1:{puerto}",
            "--renaser.archivos.secreto=secreto-de-ensayo-de-enlaces",
        ]
        args = argumentos_crm(puerto, salida, permisos, envio_ms=400, inbox_ms=400, extra=extra)
        with (salida / "java-039.log").open("w") as log:
            proceso = subprocess.Popen(
                args,
                cwd=ROOT,
                stdout=log,
                stderr=subprocess.STDOUT,
                env={
                    "PATH": os.environ.get("PATH", "/usr/bin:/bin"),
                    "LANG": "C.UTF-8",
                    "TZ": "America/Lima",
                },
            )

            def crm_listo():
                if proceso.poll() is not None:
                    raise RuntimeError("Java de variables-playbooks-flujos terminó antes de estar listo")
                return responde(base + "/actuator/health")

            assert esperar(crm_listo, 120, 0.4), "Java de variables-playbooks-flujos no inició"
            activar = httpx.post(
                base + "/api/admin/cobros/cuentas",
                json={
                    "proveedor": "SIMULADOR",
                    "alias": "Cuenta de ensayo",
                    "referenciaCredenciales": SECRETO_SIMULADOR,
                },
            )
            assert activar.status_code in (201, 409), activar.text
            with psycopg.connect(DB) as con:
                for nombre_p in ("invitacion_evento", "ultimo_aviso_evento"):
                    con.execute(
                        """INSERT INTO crm.plantilla_whatsapp(id,nombre,idioma,categoria,estado,cuerpo,origen,
                        creado_por,creado_en,actualizado_en) VALUES(%s,%s,'es','MARKETING','APROBADA',%s,'META',
                        'ensayo',now(),now())
                        ON CONFLICT (cuenta_clave, nombre, idioma) DO UPDATE SET estado='APROBADA'""",
                        (nuevo_id(), nombre_p, "Hola {{1}}, te esperamos en {{2}} ({{3}})."),
                    )

            def admin(metodo, ruta, **kw):
                cab = {"Idempotency-Key": str(nuevo_id())} if metodo != "get" else {}
                cab.update(kw.pop("headers", {}))
                return httpx.request(
                    metodo.upper(), base + "/api/admin/" + ruta, headers=cab, timeout=60, **kw
                )

            def bot_sql(sentencia, *params):
                with store.conexion() as con:
                    return con.execute(sentencia, params).fetchall()

            def bot_escalar(sentencia, *params):
                return list(bot_sql(sentencia, *params)[0].values())[0]

            # ------------------------------------------------------------------ V1 y V2: catálogo y alta desde el playbook
            antes_agenda = escalar("SELECT count(*) FROM crm.envio_programado")
            catalogo = admin("get", "playbooks").json()
            por_tipo = {p["tipo"]: p for p in catalogo}
            disponibles = sorted(p["tipo"] for p in catalogo if p["disponible"])
            verificar(
                "V1-V2 el catálogo trae los 8 playbooks del Encargo: solo evento gratuito y de pago tienen contenido; "
                "el de pago pide precio y cobro, el gratuito no",
                len(catalogo) == 8
                and disponibles == ["EVENTO_GRATUITO", "EVENTO_PAGADO"]
                and {"precio", "cobro"} <= {v["clave"] for v in por_tipo["EVENTO_PAGADO"]["variables"]}
                and not {"precio", "cobro"} & {v["clave"] for v in por_tipo["EVENTO_GRATUITO"]["variables"]}
                and all(not p["variables"] for p in catalogo if not p["disponible"]),
                disponibles=disponibles,
            )
            fecha = (datetime.now() + timedelta(days=4)).date().isoformat()
            ev, camp, cod, dia_de, rec_modelo = {}, {}, {}, {}, {}

            def alta_desde(k, nombre, modelo, **condiciones):
                r = admin(
                    "post",
                    "altas",
                    json={
                        "evento": {"nombre": f"{nombre} {sufijo}", "quienDirige": "Ana Torres"},
                        "copiarDe": modelo,
                        "prepararConIA": False,
                        "campana": {
                            "dias": [{"fecha": fecha, "inicio": "18:00", "fin": "21:00"}],
                            "ciudad": "Lima",
                            "sede": "Hotel de ensayo",
                            "direccion": "Av. Ejército 101",
                            "cupos": 80,
                            "modalidad": "VIRTUAL",
                            "enlaceVirtual": ENLACE_A,
                            **condiciones,
                        },
                    },
                )
                return r

            for k, tipo, nombre, condiciones in (
                ("g", "EVENTO_GRATUITO", "Masterclass gratuita 039", {}),
                ("p", "EVENTO_PAGADO", "Masterclass de pago 039", {"precio": 30, "modoCobro": "CRM"}),
            ):
                r = alta_desde(k, nombre, por_tipo[tipo]["modeloId"], **condiciones)
                assert r.status_code == 201, r.text
                creadas.append(r.json()["campanaId"])
                ev[k], camp[k] = r.json()["eventoId"], r.json()["campanaId"]
                with psycopg.connect(DB) as con:
                    con.execute(
                        "UPDATE crm.evento SET publicado=true, inscripcion_whatsapp=true WHERE id=%s",
                        (ev[k],),
                    )
                detalle = admin("get", f"campanas/{camp[k]}").json()
                cod[k] = detalle["codigo"]
                dia_de[k] = detalle["dias"][0]["id"]
                vista = admin("get", f"campanas/{camp[k]}/recorrido/flujo").json()
                rec_modelo[k] = vista
                modelo_vista = admin("get", f"campanas/{por_tipo[tipo]['modeloId']}/recorrido/flujo").json()
                verificar(
                    f"V{1 if k == 'g' else 2} el alta desde «{por_tipo[tipo]['nombre']}» con solo las variables nace con el "
                    "borrador del modelo, sin ruta activa, sin versión publicada, sin envíos y con el enlace en el día",
                    vista["tipo"] == ("GRATUITO" if k == "g" else "PAGADO")
                    and vista["borrador"] == modelo_vista["borrador"]
                    and detalle["rutaActiva"] is False
                    and detalle["acceso"] == ("GRATIS" if k == "g" else "PAGO")
                    and not isinstance(vista.get("versionVigente"), int)
                    and escalar("SELECT count(*) FROM crm.envio_programado") == antes_agenda
                    and detalle["dias"][0].get("enlaceVirtual") == ENLACE_A,
                    campana=camp[k],
                )

            # ------------------------------------------------------------------ V4: modelo sin contenido
            sin_contenido = admin("get", "playbooks").json()
            masterclass = next(p for p in sin_contenido if p["tipo"] == "MASTERCLASS_VIRTUAL")
            falsa = admin(
                "post",
                "altas",
                json={
                    "evento": {"nombre": f"Falso modelo 039 {sufijo}", "quienDirige": "Ana Torres"},
                    "campana": {
                        "dias": [{"fecha": fecha, "inicio": "10:00", "fin": "12:00"}],
                        "ciudad": "Lima",
                        "sede": "Local de ensayo",
                    },
                    "prepararConIA": False,
                },
            )
            assert falsa.status_code == 201, falsa.text
            creadas.append(falsa.json()["campanaId"])
            falso_modelo.append(falsa.json()["campanaId"])
            with psycopg.connect(DB) as con:
                con.execute(
                    "UPDATE crm.campana SET playbook='MASTERCLASS_VIRTUAL' WHERE id=%s", (falso_modelo[0],)
                )
            n_eventos = escalar("SELECT count(*) FROM crm.evento")
            n_campanas = escalar("SELECT count(*) FROM crm.campana")
            rechazo = admin(
                "post",
                "altas",
                json={
                    "evento": {"nombre": f"No debe nacer 039 {sufijo}", "quienDirige": "Ana Torres"},
                    "copiarDe": falso_modelo[0],
                    "prepararConIA": False,
                    "campana": {
                        "dias": [{"fecha": fecha, "inicio": "10:00", "fin": "12:00"}],
                        "ciudad": "Lima",
                        "sede": "Local de ensayo",
                    },
                },
            )
            modelos = [por_tipo["EVENTO_GRATUITO"]["modeloId"], por_tipo["EVENTO_PAGADO"]["modeloId"]]
            listas = json.dumps(
                [
                    admin("get", "eventos").json(),
                    admin("get", "eventos", params={"archivados": "true"}).json(),
                ]
            )
            publicar_modelo = admin("post", f"campanas/{modelos[0]}/publicar", json={"publicarAhora": True})
            publicar_conv = admin(
                "post", f"campanas/{modelos[1]}/recorrido/publicaciones", json={"motivo": "no"}
            )
            verificar(
                "V4 un modelo sin contenido (masterclass virtual): no está disponible, pedirlo es 409 "
                "playbook_sin_contenido y no se crea nada; los modelos de fábrica no salen en listas y publicarlos es 409",
                not masterclass["disponible"]
                and masterclass["variables"] == []
                and rechazo.status_code == 409
                and rechazo.json().get("codigo") == "playbook_sin_contenido"
                and escalar("SELECT count(*) FROM crm.evento") == n_eventos
                and escalar("SELECT count(*) FROM crm.campana") == n_campanas
                and "Playbooks de fábrica" not in listas
                and publicar_modelo.status_code == 409
                and publicar_modelo.json().get("codigo") == "campana_de_fabrica"
                and publicar_conv.status_code == 409,
                rechazo=rechazo.text[:200],
                publicar=publicar_modelo.text[:200],
            )
            with psycopg.connect(DB) as con:
                con.execute("UPDATE crm.campana SET playbook=NULL WHERE id=%s", (falso_modelo[0],))
            falso_modelo.clear()

            # ------------------------------------------------------------------ Armar y publicar los flujos
            def armar_flujos(k, motivo):
                v = admin("get", f"campanas/{camp[k]}/recorrido/flujo").json()
                borrador = v["borrador"]
                borrador["flujos"] = flujos_039(k == "p")
                r = admin(
                    "put",
                    f"campanas/{camp[k]}/recorrido/borrador",
                    json={"definicion": borrador, "borradorRevision": v["borradorRevision"]},
                )
                assert r.status_code == 200, r.text
                val = admin("get", f"campanas/{camp[k]}/recorrido/validacion").json()
                assert val["lista"], val
                r = admin("post", f"campanas/{camp[k]}/recorrido/publicaciones", json={"motivo": motivo})
                assert r.status_code == 201, r.text

            for k in ("g", "p"):
                armar_flujos(k, "flujos de ensayo")

            canal = CanalQueAnota()
            envios = Despachador(store, canal)

            def decir(telefono_, k, texto, perfil="Ana Torres", en=None):
                firmar_y_enviar(
                    api,
                    settings,
                    PNID_039,
                    {
                        "id": "wamid.039." + str(nuevo_id()),
                        "from": telefono_,
                        "timestamp": str(int((en or ahora()).timestamp())),
                        "type": "text",
                        "text": {"body": texto},
                    },
                    perfil,
                )

            def drenar():
                while envios.una_vez():
                    pass

            def estados_de(telefono_, flujo=None):
                filas = bot_sql(
                    """SELECT s.flujo,s.paso,s.estado,s.motivo,s.programado_en,s.prueba FROM seguimiento_envio s
                    JOIN recorrido r ON r.id=s.recorrido_id JOIN conversacion c ON c.id=r.conversacion_id
                    JOIN identidad_canal i ON i.id=c.identidad_id WHERE i.interlocutor=%s AND s.flujo<>'seguimiento'
                    ORDER BY s.created_at,s.paso""",
                    telefono_,
                )
                return [f for f in filas if flujo is None or f["flujo"] == flujo]

            def resumen(telefono_, flujo=None):
                return [(f["paso"], f["estado"], f["motivo"]) for f in estados_de(telefono_, flujo)]

            def salidas_flujo(telefono_, origen="FLUJO"):
                return bot_sql(
                    """SELECT e.contenido,e.estado,e.motivo,e.created_at FROM envio e
                    JOIN conversacion c ON c.id=e.conversacion_id JOIN identidad_canal i ON i.id=c.identidad_id
                    WHERE e.origen=%s AND i.interlocutor=%s ORDER BY e.created_at,e.idempotency_key""",
                    origen,
                    telefono_,
                )

            def vuelta(t, hilos=2, flujos=True):
                """Dos workers a la vez con el reloj en `t`, y uno nuevo (reinicio): dos pasadas por la agenda."""
                from concurrent.futures import ThreadPoolExecutor

                def una(_):
                    return FlujosRecorrido(store, reloj=lambda: t).una_vez()

                for _ in range(2):
                    with ThreadPoolExecutor(hilos) as pool:
                        list(pool.map(una, range(hilos)))
                    una(0)
                drenar()

            async with ClienteCRM(
                base, SecretStr(TOKEN_039), frozenset({renaser}), permitir_http_local=True
            ) as crm:
                herramientas = HerramientasNegocio(store, crm)
                turnos = Turnos(store, Coordinador(settings), herramientas)
                atribuciones = Atribuciones(store, crm)
                conocimiento = ConocimientoCRM(store, crm, [renaser])

                async def correr():
                    for _ in range(40):
                        ocupado = await turnos.una_vez()
                        ocupado = await atribuciones.una_vez() or ocupado
                        ocupado = await herramientas.una_vez() or ocupado
                        ocupado = await asyncio.to_thread(herramientas.notificar_una_vez) or ocupado
                        while envios.una_vez():
                            ocupado = True
                        if not ocupado:
                            break

                async def sincronizar():
                    conocimiento.proxima = 0.0
                    await conocimiento.una_vez()

                async def saludar(k, telefono_, nombre="Ana Torres", codigo=None):
                    decir(telefono_, k, f"Hola, quiero info (c:{codigo or cod[k]})", nombre)
                    await correr()

                await sincronizar()
                vigentes = {
                    v["codigo"]: v
                    for v in bot_sql("SELECT codigo,version,definicion FROM recorrido_version WHERE vigente")
                }
                verificar(
                    "V1-V2 publicar llega al bot: la versión vigente de cada campaña trae sus tres flujos y el enlace de la "
                    "sesión va en el feed del evento",
                    all(
                        cod[k] in vigentes
                        and [f["id"] for f in vigentes[cod[k]]["definicion"]["flujos"]]
                        == [FLUJO_FRASE, FLUJO_HECHO, FLUJO_APAGADO]
                        for k in ("g", "p")
                    )
                    and any(
                        ENLACE_A in json.dumps(r["contenido"], default=str)
                        for r in bot_sql("SELECT contenido FROM publicacion")
                    ),
                    versiones={c: v["version"] for c, v in vigentes.items()},
                )

                # ---------------------------------------------------------------- V5 y V6: espera, condición, ventana
                inicio = ahora()
                p5 = {}
                for k in ("g", "p"):
                    for quien in ("A", "B"):
                        p5[(k, quien)] = telefono()
                        await saludar(k, p5[(k, quien)])
                for k in ("g", "p"):
                    decir(p5[(k, "A")], k, "Sí, me interesa, gracias", en=inicio + 1 * MIN_)
                await correr()
                verificar(
                    "V5 a los 14 min todavía no sale nada del flujo (gratuito y de pago)",
                    (vuelta(inicio + 10 * MIN_) or True)
                    and all(not salidas_flujo(t) for t in p5.values())
                    and all(
                        resumen(p5[(k, q)], FLUJO_FRASE) == [(0, "PENDIENTE", None)]
                        for k in "gp"
                        for q in "AB"
                    ),
                    filas={f"{k}{q}": resumen(p5[(k, q)], FLUJO_FRASE) for k in "gp" for q in "AB"},
                )
                vuelta(inicio + 20 * MIN_)
                a = {k: salidas_flujo(p5[(k, "A")]) for k in "gp"}
                b = {k: salidas_flujo(p5[(k, "B")]) for k in "gp"}
                verificar(
                    "V5 a los 15 min la condición mira quién respondió: quien respondió recibe el texto con el enlace de la "
                    "sesión y quien no, la plantilla; cada rama deja su fila EVALUADO y ENVIADO con motivo (gratuito y de pago)",
                    all(
                        resumen(p5[(k, "A")], FLUJO_FRASE)[:2]
                        == [(0, "EVALUADO", "si"), (1, "ENVIADO", None)]
                        and resumen(p5[(k, "B")], FLUJO_FRASE)[:2]
                        == [(0, "EVALUADO", "no"), (2, "ENVIADO", None)]
                        and len(a[k]) == 1
                        and a[k][0]["contenido"]["type"] == "text"
                        and ENLACE_A in a[k][0]["contenido"]["body"]
                        and a[k][0]["contenido"]["body"].startswith("Ana, gracias por responder")
                        and len(b[k]) == 1
                        and b[k][0]["contenido"]["type"] == "template"
                        and b[k][0]["contenido"]["name"] == "invitacion_evento"
                        for k in "gp"
                    ),
                    A=resumen(p5[("g", "A")], FLUJO_FRASE),
                    B=resumen(p5[("g", "B")], FLUJO_FRASE),
                    texto=a["g"][0]["contenido"]["body"] if a["g"] else None,
                )
                vuelta(inicio + 1530 * MIN_)
                verificar(
                    "V6 pasadas las 24 h el texto de la cola no sale: queda OMITIDO ventana_cerrada; la plantilla ya había "
                    "salido dentro de su rama; nunca texto libre fuera de la ventana (gratuito y de pago)",
                    all(
                        resumen(p5[(k, q)], FLUJO_FRASE)[-1] == (3, "OMITIDO", "ventana_cerrada")
                        and len(salidas_flujo(p5[(k, q)])) == 1
                        for k in "gp"
                        for q in "AB"
                    ),
                    A=resumen(p5[("p", "A")], FLUJO_FRASE),
                )

                # ---------------------------------------------------------------- V8: disparo por hecho
                async def hechos():
                    h = Hechos(store, crm)
                    h.LOTE = 500
                    await h.una_vez()
                    FlujosRecorrido(store).una_vez()
                    drenar()

                def diagnostico(telefono_):
                    """Lo que sabe el bot de ese recorrido, para entender un fallo del disparo por hecho."""
                    return [
                        dict(f)
                        for f in bot_sql(
                            """SELECT r.abierto,r.estado_canonico,r.ultima_accion,r.paso,cc.proveedor FROM recorrido r
                            JOIN conversacion c ON c.id=r.conversacion_id JOIN identidad_canal i ON i.id=c.identidad_id
                            JOIN cuenta_canal cc ON cc.id=c.cuenta_id WHERE i.interlocutor=%s""",
                            telefono_,
                        )
                    ]

                g8 = telefono()
                await saludar("g", g8, "Gina Gratis")
                await inscribir_y_confirmar(
                    crm, renaser, UUID(ev["g"]), UUID(dia_de["g"]), g8, "Gina Gratis", True
                )
                await hechos()
                filas_g = resumen(g8, FLUJO_HECHO)
                texto_g = [
                    e["contenido"].get("body", "")
                    for e in salidas_flujo(g8)
                    if "confirmado" in str(e["contenido"])
                ]
                await hechos()  # el worker reinicia: el mismo hecho no dispara dos veces
                p8 = telefono()
                await saludar("p", p8, "Paco Pago")
                insc = await inscribir_completo(
                    crm, renaser, UUID(ev["p"]), UUID(dia_de["p"]), p8, "Paco Pago"
                )
                await hechos()
                antes_pago = resumen(p8, FLUJO_HECHO)
                codigo_p8 = insc[2].instruccion_pago.codigo
                pagado = pagar(base, codigo_p8)
                await hechos()
                filas_p = resumen(p8, FLUJO_HECHO)
                await hechos()
                verificar(
                    "V8 inscripción confirmada (evento gratuito) dispara el flujo por hecho: una fila ENVIADA y un solo "
                    "texto, aunque el worker se reinicie y el hecho se vuelva a leer",
                    filas_g == [(0, "ENVIADO", None)]
                    and resumen(g8, FLUJO_HECHO) == filas_g
                    and len(texto_g) == 1
                    and len([e for e in salidas_flujo(g8)]) == 1,
                    filas=filas_g,
                    texto=texto_g,
                    recorrido=diagnostico(g8),
                )
                verificar(
                    "V8 pago confirmado (evento de pago): inscribirse sin pagar no dispara nada; al confirmarse el pago sale "
                    "una vez y el reinicio no lo repite",
                    antes_pago == []
                    and pagado.text == "PROCESADO"
                    and filas_p == [(0, "ENVIADO", None)]
                    and resumen(p8, FLUJO_HECHO) == filas_p
                    and len(salidas_flujo(p8)) == 1,
                    antes=antes_pago,
                    despues=filas_p,
                    recorrido=diagnostico(p8),
                )

                # ---------------------------------------------------------------- V9: baja, atención humana y bot pausado
                t9 = ahora()
                f9 = {}
                for k in ("g", "p"):
                    for quien in ("baja", "humano", "pausa"):
                        f9[(k, quien)] = telefono()
                        await saludar(k, f9[(k, quien)])
                    decir(f9[(k, "baja")], k, "BAJA")
                    await correr()
                    with store.conexion() as con:
                        con.execute(
                            """UPDATE conversacion SET atencion='TOMADA',revision=revision+1 WHERE id IN
                            (SELECT c.id FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
                            WHERE i.interlocutor=%s)""",
                            (f9[(k, "humano")],),
                        )
                with store.conexion() as con:
                    con.execute(
                        "UPDATE cuenta_canal SET bot_pausado=true,revision=revision+1 WHERE id=%s", (renaser,)
                    )
                # Nadie respondió: de haber salido algo, sería la plantilla de la rama «no» a los 15 min.
                vuelta(t9 + 20 * MIN_)
                with store.conexion() as con:
                    con.execute(
                        "UPDATE cuenta_canal SET bot_pausado=false,revision=revision+1 WHERE id=%s",
                        (renaser,),
                    )
                verificar(
                    "V9 la baja y el pase a una persona cancelan el flujo con su motivo y el bot pausado no deja salir nada "
                    "(gratuito y de pago)",
                    all(
                        all(
                            f[1] == "CANCELADO" and f[2] in ("baja", "recorrido_cerrado")
                            for f in resumen(f9[(k, "baja")], FLUJO_FRASE)
                        )
                        and all(
                            f[1] == "CANCELADO" and f[2] == "atencion_humana"
                            for f in resumen(f9[(k, "humano")], FLUJO_FRASE)
                        )
                        and not any(f[1] == "ENVIADO" for f in resumen(f9[(k, "pausa")], FLUJO_FRASE))
                        and not salidas_flujo(f9[(k, "baja")])
                        and not salidas_flujo(f9[(k, "humano")])
                        and not salidas_flujo(f9[(k, "pausa")])
                        for k in "gp"
                    ),
                    baja=resumen(f9[("g", "baja")], FLUJO_FRASE),
                    humano=resumen(f9[("g", "humano")], FLUJO_FRASE),
                    pausa=resumen(f9[("g", "pausa")], FLUJO_FRASE),
                )

                # ---------------------------------------------------------------- V11: simular y ejecutar con una persona
                h11 = {}
                for k in ("g", "p"):
                    h11[k] = telefono()
                    await saludar(k, h11[k], "Hugo Prueba")
                recorrido_de = {
                    k: bot_sql(
                        """SELECT r.id FROM recorrido r JOIN conversacion c ON c.id=r.conversacion_id
                        JOIN identidad_canal i ON i.id=c.identidad_id WHERE i.interlocutor=%s""",
                        h11[k],
                    )[0]["id"]
                    for k in "gp"
                }
                conteos0 = {
                    "seguimiento": bot_escalar("SELECT count(*) FROM seguimiento_envio"),
                    "envio": bot_escalar("SELECT count(*) FROM envio"),
                    "mensaje": bot_escalar("SELECT count(*) FROM mensaje WHERE direccion='SALIENTE'"),
                }
                sim = {
                    k: admin("post", f"campanas/{camp[k]}/recorrido/flujos/{FLUJO_FRASE}/simulacion")
                    for k in "gp"
                }
                conteos1 = {
                    "seguimiento": bot_escalar("SELECT count(*) FROM seguimiento_envio"),
                    "envio": bot_escalar("SELECT count(*) FROM envio"),
                    "mensaje": bot_escalar("SELECT count(*) FROM mensaje WHERE direccion='SALIENTE'"),
                }
                pasos_sim = {k: sim[k].json().get("pasos", []) for k in "gp"}
                verificar(
                    "V11 «Simular» muestra las dos ramas de la condición con sus motivos y el texto con la persona "
                    "imaginaria y el enlace, y no escribe filas ni envía nada (gratuito y de pago)",
                    all(
                        sim[k].status_code == 200
                        and {p["rama"] for p in pasos_sim[k]} >= {"si", "no"}
                        and any(
                            p["tipo"] == "ENVIAR_TEXTO"
                            and p["rama"] == "si"
                            and ENLACE_A in (p["resumen"] or "")
                            and "Ana" in p["resumen"]
                            for p in pasos_sim[k]
                        )
                        and any(p["motivo"] == "ventana_cerrada" for p in pasos_sim[k])
                        for k in "gp"
                    )
                    and conteos0 == conteos1,
                    conteos=conteos1,
                    pasos=[(p["paso"], p["rama"], p["estado"], p["motivo"]) for p in pasos_sim["g"]],
                )
                personas = {k: admin("get", f"campanas/{camp[k]}/recorrido/personas") for k in "gp"}
                apagado = {
                    k: admin(
                        "post",
                        f"campanas/{camp[k]}/recorrido/flujos/{FLUJO_APAGADO}/ejecuciones",
                        json={"recorridoId": str(recorrido_de[k])},
                    )
                    for k in "gp"
                }
                clave_k = {k: str(nuevo_id()) for k in "gp"}
                ejecutadas = {}
                repetidas = {}
                for k in "gp":
                    cuerpo = {"recorridoId": str(recorrido_de[k])}
                    ejecutadas[k] = admin(
                        "post",
                        f"campanas/{camp[k]}/recorrido/flujos/{FLUJO_HECHO}/ejecuciones",
                        json=cuerpo,
                        headers={"Idempotency-Key": clave_k[k]},
                    )
                    repetidas[k] = admin(
                        "post",
                        f"campanas/{camp[k]}/recorrido/flujos/{FLUJO_HECHO}/ejecuciones",
                        json=cuerpo,
                        headers={"Idempotency-Key": clave_k[k]},
                    )
                FlujosRecorrido(store).una_vez()
                drenar()
                listado = {
                    k: admin("get", f"campanas/{camp[k]}/recorrido/flujos/{FLUJO_HECHO}/ejecuciones")
                    for k in "gp"
                }
                verificar(
                    "V11 «Ejecutar con una persona» exige el flujo activo (409 flujo_apagado), programa de verdad una sola vez "
                    "por clave, envía con las mismas reglas, deja el registro con prueba y el teléfono enmascarado "
                    "(gratuito y de pago)",
                    all(
                        personas[k].status_code == 200
                        and any(
                            p["recorridoId"] == str(recorrido_de[k]) and h11[k] not in p["telefono"]
                            for p in personas[k].json()
                        )
                        and apagado[k].status_code == 409
                        and apagado[k].json().get("code") == "flujo_apagado"
                        and ejecutadas[k].status_code == 202
                        and ejecutadas[k].json()["filas"] >= 1
                        and repetidas[k].status_code == 202
                        and repetidas[k].json()["filas"] == 0
                        and resumen(h11[k], FLUJO_HECHO) == [(0, "ENVIADO", None)]
                        and estados_de(h11[k], FLUJO_HECHO)[0]["prueba"] is True
                        and len(salidas_flujo(h11[k])) == 1
                        and listado[k].status_code == 200
                        and any(i["prueba"] and i["estado"] == "ENVIADO" for i in listado[k].json()["items"])
                        and h11[k] not in listado[k].text
                        for k in "gp"
                    )
                    and escalar(
                        "SELECT count(*) FROM crm.auditoria WHERE accion='FLUJO_EJECUTADO' AND entidad_id::text = ANY(%s)",
                        [camp["g"], camp["p"]],
                    )
                    >= 2,
                    ejecutadas={k: ejecutadas[k].text for k in "gp"},
                    apagado=apagado["g"].text,
                    listado=listado["g"].text[:300],
                )

                # ---------------------------------------------------------------- V3: el enlace cambia sin reprogramar
                async def inscribir_k(k, telefono_, nombre, evento=None, dia=None):
                    await saludar(k, telefono_, nombre)
                    evento, dia = UUID(evento or ev[k]), UUID(dia or dia_de[k])
                    if k == "g":
                        return await inscribir_y_confirmar(crm, renaser, evento, dia, telefono_, nombre, True)
                    _, registro, resultado = await inscribir_completo(
                        crm, renaser, evento, dia, telefono_, nombre
                    )
                    assert pagar(base, resultado.instruccion_pago.codigo).text == "PROCESADO"
                    return registro

                def agenda_filas(registro):
                    return consulta(
                        "SELECT id, plantilla, send_at, estado FROM crm.envio_programado WHERE asistente_id=%s ORDER BY id",
                        registro,
                    )

                async def variable_4(telefono_):
                    limite = time.monotonic() + 30
                    while time.monotonic() < limite:
                        for s_ in canal.salidas:
                            c_ = s_["contenido"]
                            if (
                                s_["interlocutor"] == telefono_
                                and c_.get("type") == "template"
                                and c_["name"] == "recordatorio_evento"
                            ):
                                return c_["variables"]["4"]
                        await correr()
                        await asyncio.sleep(0.5)
                    return None

                for k in ("g", "p"):
                    r1, r2 = telefono(), telefono()
                    reg1 = await inscribir_k(k, r1, "Rita Uno")
                    agenda1 = agenda_filas(reg1)
                    await salir_del_crm(correr, reg1)
                    antes_enlace = await variable_4(r1)
                    reg2 = await inscribir_k(k, r2, "Rosa Dos")
                    agenda_antes = agenda_filas(reg2)
                    c = admin("get", f"campanas/{camp[k]}").json()
                    cambio = admin(
                        "put",
                        f"campanas/{camp[k]}",
                        json={
                            **c,
                            "expectedVersion": c["version"],
                            "dias": [{**d, "enlaceVirtual": ENLACE_B} for d in c["dias"]],
                        },
                    )
                    agenda_despues = agenda_filas(reg2)
                    await sincronizar()
                    simulado = admin(
                        "post", f"campanas/{camp[k]}/recorrido/flujos/{FLUJO_FRASE}/simulacion"
                    ).json()
                    textos_sim = " ".join((p["resumen"] or "") for p in simulado.get("pasos", []))
                    await salir_del_crm(correr, reg2)
                    despues_enlace = await variable_4(r2)
                    verificar(
                        "V3 masterclass virtual: el recordatorio dice el enlace A; al cambiarlo a B (con inscritos) la agenda "
                        "queda idéntica (mismas filas y horas, sin reprogramar) y el recordatorio y el bot dicen B y no A "
                        f"({'gratuito' if k == 'g' else 'de pago'})",
                        cambio.status_code == 200
                        and any(a_[1] == "recordatorio_evento" for a_ in agenda1)
                        and antes_enlace is not None
                        and ENLACE_A in antes_enlace
                        and agenda_antes
                        and agenda_antes == agenda_despues
                        and despues_enlace is not None
                        and ENLACE_B in despues_enlace
                        and ENLACE_A not in despues_enlace
                        and ENLACE_B in textos_sim
                        and ENLACE_A not in textos_sim,
                        antes=antes_enlace,
                        despues=despues_enlace,
                        cambio=cambio.status_code if cambio.status_code == 200 else cambio.text[:300],
                    )

                # ---------------------------------------------------------------- V10: sin flujos ni enlace, todo igual
                for k, condiciones in (
                    ("g", {}),
                    ("p", {"acceso": "PAGO", "precio": 30, "moneda": "PEN", "modoCobro": "CRM"}),
                ):
                    alta = admin(
                        "post",
                        "altas",
                        json={
                            "evento": {
                                "nombre": f"Taller simple {k} 039 {sufijo}",
                                "quienDirige": "Ana Torres",
                            },
                            "campana": {
                                "dias": [{"fecha": fecha, "inicio": "09:00", "fin": "18:00"}],
                                "ciudad": "Lima",
                                "sede": "Local de ensayo",
                                "direccion": "Av. Ejército 101",
                                **condiciones,
                            },
                            "prepararConIA": False,
                        },
                    )
                    assert alta.status_code == 201, alta.text
                    creadas.append(alta.json()["campanaId"])
                    simple = alta.json()["campanaId"]
                    with psycopg.connect(DB) as con:
                        con.execute(
                            "UPDATE crm.evento SET publicado=true, inscripcion_whatsapp=true WHERE id=%s",
                            (alta.json()["eventoId"],),
                        )
                    det = admin("get", f"campanas/{simple}").json()
                    r = admin(
                        "post",
                        f"campanas/{simple}/recorrido/plantilla",
                        json={"tipo": "GRATUITO" if k == "g" else "PAGADO"},
                    )
                    assert r.status_code == 201, r.text
                    borrador, rev = r.json()["borrador"], r.json()["borradorRevision"]
                    borrador["seguimiento"]["activo"] = True
                    r = admin(
                        "put",
                        f"campanas/{simple}/recorrido/borrador",
                        json={"definicion": borrador, "borradorRevision": rev},
                    )
                    assert r.status_code == 200, r.text
                    validacion = admin("get", f"campanas/{simple}/recorrido/validacion").json()
                    assert validacion["lista"], validacion
                    r = admin(
                        "post", f"campanas/{simple}/recorrido/publicaciones", json={"motivo": "sin flujos"}
                    )
                    assert r.status_code == 201, r.text
                    vigente = r.json()
                    vista = admin("get", f"campanas/{simple}/recorrido/flujo").json()
                    vacia = admin(
                        "put",
                        f"campanas/{simple}/recorrido/borrador",
                        json={
                            "definicion": {**vista["borrador"], "flujos": []},
                            "borradorRevision": vista["borradorRevision"],
                        },
                    )
                    repetida = admin(
                        "post", f"campanas/{simple}/recorrido/publicaciones", json={"motivo": "igual"}
                    )
                    for _ in range(45):
                        # El CRM guarda 30 s la lista de eventos que ve la credencial: un evento nuevo llega al bot después.
                        await sincronizar()
                        if bot_sql("SELECT 1 FROM recorrido_version WHERE codigo=%s", det["codigo"]):
                            break
                        await asyncio.sleep(1)
                    persona = telefono()
                    await saludar(k, persona, "Sara Simple", det["codigo"])
                    for minutos in (1, 20):  # primero se programa, luego vence el de los 15 minutos
                        t10 = ahora() + minutos * MIN_
                        SeguimientoNoResponde(store, reloj=lambda t=t10: t).una_vez()
                    drenar()
                    reg = await inscribir_k(
                        k,
                        telefono(),
                        "Sofia Simple",
                        alta.json()["eventoId"],
                        admin("get", "eventos/" + alta.json()["eventoId"]).json()["dias"][0]["id"],
                    )
                    await salir_del_crm(correr, reg)
                    con_sede = None
                    for s_ in canal.salidas:
                        c_ = s_["contenido"]
                        if (
                            c_.get("type") == "template"
                            and c_["name"] == "recordatorio_evento"
                            and "Local de ensayo" in str(c_.get("variables", {}).get("4", ""))
                        ):
                            con_sede = c_["variables"]["4"]
                    verificar(
                        "V10 una campaña sin flujos ni enlace queda igual: agregar «flujos» vacío no cambia la huella (409 "
                        "sin_cambios), no programa filas de flujos, el recordatorio dice solo la sede y el seguimiento de la "
                        f"036 sigue enviando ({'gratuito' if k == 'g' else 'de pago'})",
                        vacia.status_code == 200
                        and repetida.status_code == 409
                        and "sin_cambios" in repetida.text
                        and not estados_de(persona)
                        and con_sede is not None
                        and "en línea" not in con_sede
                        and len(salidas_flujo(persona, "SEGUIMIENTO")) == 1
                        and salidas_flujo(persona, "SEGUIMIENTO")[0]["contenido"]["type"] == "text",
                        huella=vigente.get("huella"),
                        vacia=vacia.status_code,
                        repetida=repetida.text[:400],
                        filas_flujo=estados_de(persona),
                        filas_seguimiento=[
                            (f["paso"], f["estado"], f["motivo"])
                            for f in bot_sql(
                                """SELECT s.paso,s.estado,s.motivo FROM seguimiento_envio s JOIN recorrido r
                                ON r.id=s.recorrido_id JOIN conversacion c ON c.id=r.conversacion_id JOIN identidad_canal i
                                ON i.id=c.identidad_id WHERE i.interlocutor=%s AND s.flujo='seguimiento' ORDER BY s.paso""",
                                persona,
                            )
                        ],
                        seguimiento=[e["contenido"] for e in salidas_flujo(persona, "SEGUIMIENTO")],
                        recordatorio=con_sede,
                    )

                # ---------------------------------------------------------------- V7: horario del contacto
                with store.conexion() as con:
                    con.execute(
                        "UPDATE seguimiento_envio SET estado='CANCELADO',motivo='ensayo',revision=revision+1 WHERE estado='PENDIENTE'"
                    )
                    con.execute(
                        """UPDATE calendario_contacto SET hora_inicio='08:00',hora_fin='20:00',revision=revision+1
                        WHERE cuenta_id=%s""",
                        (renaser,),
                    )
                D = (datetime.now(LIMA_ZONA) + DIA_).date()
                t1am = lima_a(D, 1)
                e7 = {}
                for k in ("g", "p"):
                    e7[k] = telefono()
                    await saludar(k, e7[k], "Elena Noche")
                with store.conexion() as con:
                    con.execute(
                        """UPDATE seguimiento_envio SET programado_en=%s,revision=revision+1 WHERE estado='PENDIENTE' AND flujo=%s""",
                        (t1am, FLUJO_FRASE),
                    )
                vuelta(t1am)
                reprogramados = {k: estados_de(e7[k], FLUJO_FRASE) for k in "gp"}
                vuelta(lima_a(D, 7, 59))
                sin_salir = all(not salidas_flujo(e7[k]) for k in "gp")
                vuelta(lima_a(D, 8))
                verificar(
                    "V7 un paso que vence a la 1 a. m. no sale: el calendario lo reprograma a las 08:00 del horario de "
                    "contacto y sale a esa hora, una vez (gratuito y de pago)",
                    all(
                        [(f["paso"], f["estado"]) for f in reprogramados[k]][:2]
                        == [(0, "EVALUADO"), (2, "PENDIENTE")]
                        and reprogramados[k][1]["motivo"] == "calendario_fuera_de_horario"
                        and reprogramados[k][1]["programado_en"] == lima_a(D, 8)
                        and resumen(e7[k], FLUJO_FRASE)[1] == (2, "ENVIADO", None)
                        and len(salidas_flujo(e7[k])) == 1
                        for k in "gp"
                    )
                    and sin_salir,
                    antes=[(f["paso"], f["estado"], f["motivo"]) for f in reprogramados["g"]],
                    despues=resumen(e7["g"], FLUJO_FRASE),
                )
                with store.conexion() as con:
                    con.execute(CALENDARIO_ABIERTO, (renaser,))
        api.close()
        return resultados
    except Exception:
        import traceback

        resultados.append({"caso": "ERROR", "estado": "FALLIDO", "detalle": traceback.format_exc()})
        return resultados
    finally:
        for cid in creadas:
            try:
                httpx.post(base + f"/api/admin/campanas/{cid}/archivar", timeout=10)
            except httpx.HTTPError:
                pass
        if falso_modelo:
            try:
                with psycopg.connect(DB) as con:
                    con.execute("UPDATE crm.campana SET playbook=NULL WHERE id=%s", (falso_modelo[0],))
            except psycopg.Error:
                pass
        if servidor:
            servidor.should_exit = True
        if proceso and proceso.poll() is None:
            proceso.terminate()
            try:
                proceso.wait(timeout=10)
            except subprocess.TimeoutExpired:
                proceso.kill()
                proceso.wait(timeout=5)
        store.cerrar()
        with psycopg.connect(BOT_DB, autocommit=True) as con:
            con.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(settings.database_schema)))


AMBITO_040 = "renaser-040-material-ficticio"
TOKEN_040 = "credencial-ficticia-040-material-http"
TOKEN_CONSOLA_040 = "consola-ficticia-040-material-http"
PNIDS_040 = {"N0": "88401", "N1": "88402", "N2": "88403"}
VISIBLES_040 = {"N0": "51928440001", "N1": "51928440002", "N2": "51928440003"}
ENLACE_CITA = "https://meet.ejemplo.test/cita-a"
ENLACE_CITA_B = "https://meet.ejemplo.test/cita-b"
ENLACE_GUIA = "https://ejemplo.test/guia-del-lote"
PLANTILLAS_040 = {
    "CONFIRMACION": "cita_confirmacion",
    "RECORDATORIO_LARGO": "cita_recordatorio_24h",
    "RECORDATORIO_CORTO": "cita_recordatorio_1h",
    "PREPARACION": "cita_preparacion",
    "REAGENDAR": "cita_reagendar",
}
VARIABLES_040 = {
    "cita_confirmacion": 4,
    "cita_recordatorio_24h": 4,
    "cita_recordatorio_1h": 4,
    "cita_preparacion": 2,
    "cita_reagendar": 2,
}


def pdf_040(relleno=0):
    """Un PDF mínimo (firma `%PDF-`), con relleno opcional para pasar el tope de la marca."""
    return b"%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF\n" + b"0" * relleno


def png_040(relleno=0):
    """Un PNG de 1x1 con bytes de relleno a continuación (la firma basta para el CRM de ensayo)."""
    base = base64.b64decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg=="
    )
    return base + b"0" * relleno


async def probar_material_agenda_clientes(salida):
    """Material, agendas de citas y clientes (spec 040, casos M1-M5, A1-A6, C1-C4 y K1), de punta a punta.

    Un bot real (API de FastAPI en un hilo, canal falso) y un CRM real (el JAR). Tres números del bot en un
    mismo ámbito: N0 y N1 de la marca de ensayo y N2 de otra. Hay un evento gratuito y uno de pago de esa marca
    (alta desde su playbook); cada persona entra por el código de su campaña, así que los casos de persona corren
    en los dos. La biblioteca, las agendas y los clientes se cargan por la API de la consola; el bot los lee del
    feed `marca:<id>` y de sus rutas de integración. El reloj de los avisos se controla moviendo `enviar_en` en la
    base del CRM (no se esperan horas).

    Límites: sin Meta real, las plantillas se aprueban a mano en la base del bot y en la del CRM; el aviso se
    mira en el canal falso, no en el teléfono.
    """
    sufijo = str(secrets.randbelow(10**5)).zfill(5)
    contador = {"n": 0}

    def telefono():
        contador["n"] += 1
        return f"519{sufijo}{contador['n']:03d}"

    ids = {k: nuevo_id() for k in PNIDS_040}
    puerto_bot, puerto = puerto_libre("E2E_PUERTO_BOT"), puerto_libre("E2E_PUERTO_CRM")
    base_bot, base = f"http://127.0.0.1:{puerto_bot}", f"http://127.0.0.1:{puerto}"
    settings = Settings(
        _env_file=None,
        environment="test",
        database_url=SecretStr(BOT_DB),
        database_schema="http_040_" + nuevo_id().hex,
        burst_seconds=0,
        channel_mode="fake",
        crm_base_url=base,
        crm_token=SecretStr(TOKEN_040),
        crm_cuentas=frozenset(ids.values()),
        crm_permitir_http_local=True,
        consola_token=SecretStr(TOKEN_CONSOLA_040),
        clave_tokens=SecretStr(base64.b64encode(os.urandom(32)).decode()),
    )
    aplicar(settings)
    store = Almacen(settings)
    store.abrir()
    servidor, proceso, resultados, campanas, marcas, agendas = None, None, [], [], [], []

    def verificar(caso, condicion, **detalle):
        resultados.append({"caso": caso, "estado": "APROBADO" if condicion else "FALLIDO", **detalle})
        return condicion

    try:
        with store.conexion() as con:
            for clave in PNIDS_040:
                con.execute(
                    """INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase,principal,nombre,numero_visible)
                    VALUES(%s,%s,%s,'NUEVO',%s,%s,%s)""",
                    (
                        ids[clave],
                        AMBITO_040,
                        PNIDS_040[clave],
                        clave == "N0",
                        f"Número {clave}",
                        VISIBLES_040[clave],
                    ),
                )
                con.execute(CALENDARIO_ABIERTO, (ids[clave],))
                for nombre_p, n in VARIABLES_040.items():
                    con.execute(
                        """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
                        variables,fuente,valid_until) VALUES(%s,%s,%s,%s,'es','APROBADA','TRAMITE',%s,'ensayo',
                        now()+interval '60 days')""",
                        (nuevo_id(), AMBITO_040, ids[clave], nombre_p, [str(i) for i in range(1, n + 1)]),
                    )
        app = crear_app(settings, store)
        servidor = uvicorn.Server(uvicorn.Config(app, host="127.0.0.1", port=puerto_bot, log_level="warning"))
        threading.Thread(target=servidor.run, daemon=True).start()
        assert esperar(lambda: responde(base_bot + "/health/live"), 20), "API del bot no inició"
        assert aprovisionar(store, settings), "no quedó lista la consola del equipo"
        api = httpx.Client(base_url=base_bot, timeout=30)

        permisos = [
            {
                "token_sha256": hashlib.sha256(TOKEN_040.encode()).hexdigest(),
                "ambito": AMBITO_040,
                "cuentas": [str(i) for i in ids.values()],
                "eventos": "*",
                "scopes": [
                    "crm:knowledge:read",
                    "crm:identity",
                    "crm:operations",
                    "crm:operations:read",
                    "crm:records:read",
                    "crm:attendance:read",
                    "crm:tickets:read",
                    "crm:capture",
                    "crm:capture:read",
                    "crm:material:read",
                    "crm:agenda:write",
                ],
            }
        ]
        numeros_envio = [
            {"phone_number_id": PNIDS_040[k], "account_id": str(ids[k]), "fase": "NUEVO"} for k in PNIDS_040
        ]
        extra = [
            "--renaser.gestion-eventos=true",
            f"--renaser.meta.phone-number-id={PNIDS_040['N0']}",
            "--renaser.conversacion.envios.habilitado=true",
            f"--renaser.conversacion.envios.ambito={AMBITO_040}",
            "--renaser.conversacion.envios.numeros=" + json.dumps(numeros_envio),
            f"--renaser.conversacion.envios.base-url={base_bot}",
            f"--renaser.conversacion.envios.token={TOKEN_CONSOLA_040}",
            "--renaser.conversacion.envios.permitir-http-local=true",
            f"--renaser.campanas.api-base=https://127.0.0.1:{puerto}",
            "--renaser.archivos.secreto=secreto-de-ensayo-de-enlaces",
        ]
        args = argumentos_crm(puerto, salida, permisos, envio_ms=400, inbox_ms=400, extra=extra)
        with (salida / "java-040.log").open("w") as log:
            proceso = subprocess.Popen(
                args,
                cwd=ROOT,
                stdout=log,
                stderr=subprocess.STDOUT,
                env={
                    "PATH": os.environ.get("PATH", "/usr/bin:/bin"),
                    "LANG": "C.UTF-8",
                    "TZ": "America/Lima",
                },
            )

            def crm_listo():
                if proceso.poll() is not None:
                    raise RuntimeError("Java de material-agenda-clientes terminó antes de estar listo")
                return responde(base + "/actuator/health")

            assert esperar(crm_listo, 120, 0.4), "Java de material-agenda-clientes no inició"
            activar = httpx.post(
                base + "/api/admin/cobros/cuentas",
                json={
                    "proveedor": "SIMULADOR",
                    "alias": "Cuenta de ensayo",
                    "referenciaCredenciales": SECRETO_SIMULADOR,
                },
            )
            assert activar.status_code in (201, 409), activar.text

            def admin(metodo, ruta, **kw):
                cab = {"Idempotency-Key": str(nuevo_id())} if metodo != "get" else {}
                cab.update(kw.pop("headers", {}))
                return httpx.request(
                    metodo.upper(), base + "/api/admin/" + ruta, headers=cab, timeout=60, **kw
                )

            def en_crm(sentencia, *params):
                with psycopg.connect(DB) as con:
                    return con.execute(sentencia, params).fetchall()

            def bot_sql(sentencia, *params):
                with store.conexion() as con:
                    return con.execute(sentencia, params).fetchall()

            # ------------------------------------------------------------------ Montaje: marcas, números, eventos
            creada = admin(
                "post", "marcas", json={"nombre": f"Marca 040 {sufijo}", "voz": "Cercana y clara."}
            )
            assert creada.status_code == 201, creada.text
            marca = creada.json()["id"]
            marcas.append(marca)
            otra = admin("post", "marcas", json={"nombre": f"Otra marca 040 {sufijo}", "voz": "Formal."})
            assert otra.status_code == 201, otra.text
            marca_otra = otra.json()["id"]
            marcas.append(marca_otra)
            for clave, destino in (("N0", marca), ("N1", marca), ("N2", marca_otra)):
                r = httpx.put(
                    base + f"/api/admin/cuentas-meta/whatsapp/{ids[clave]}/marca", json={"marcaId": destino}
                )
                assert r.status_code == 204, (clave, r.status_code, r.text)

            fecha = (datetime.now() + timedelta(days=4)).date().isoformat()
            catalogo = {p["tipo"]: p for p in admin("get", "playbooks").json()}
            ev, camp, cod = {}, {}, {}
            for k, tipo, nombre, condiciones in (
                ("g", "EVENTO_GRATUITO", "Masterclass gratuita 040", {}),
                ("p", "EVENTO_PAGADO", "Masterclass de pago 040", {"precio": 30, "modoCobro": "CRM"}),
            ):
                r = admin(
                    "post",
                    "altas",
                    json={
                        "evento": {
                            "nombre": f"{nombre} {sufijo}",
                            "quienDirige": "Ana Torres",
                            "marcaId": marca,
                        },
                        "copiarDe": catalogo[tipo]["modeloId"],
                        "prepararConIA": False,
                        "campana": {
                            "dias": [{"fecha": fecha, "inicio": "18:00", "fin": "21:00"}],
                            "ciudad": "Lima",
                            "sede": "Hotel de ensayo",
                            "direccion": "Av. Ejército 101",
                            "cupos": 80,
                            "modalidad": "VIRTUAL",
                            "enlaceVirtual": ENLACE_CITA,
                            **condiciones,
                        },
                    },
                )
                assert r.status_code == 201, r.text
                campanas.append(r.json()["campanaId"])
                ev[k], camp[k] = r.json()["eventoId"], r.json()["campanaId"]
                with psycopg.connect(DB) as con:
                    con.execute(
                        "UPDATE crm.evento SET publicado=true, inscripcion_whatsapp=true WHERE id=%s",
                        (ev[k],),
                    )
                detalle = admin("get", f"campanas/{camp[k]}").json()
                cod[k] = detalle["codigo"]
                admin("post", f"campanas/{camp[k]}/recorrido/publicaciones", json={"motivo": "ensayo 040"})
            with psycopg.connect(DB) as con:
                for nombre_p in PLANTILLAS_040.values():
                    con.execute(
                        """INSERT INTO crm.plantilla_whatsapp(id,nombre,idioma,categoria,estado,cuerpo,origen,
                        creado_por,creado_en,actualizado_en) VALUES(%s,%s,'es','UTILITY','APROBADA',%s,'META',
                        'ensayo',now(),now())
                        ON CONFLICT (cuenta_clave, nombre, idioma) DO UPDATE SET estado='APROBADA'""",
                        (nuevo_id(), nombre_p, "Hola {{1}}, tu cita es el {{2}} con {{3}} ({{4}})."),
                    )

            canal = CanalQueAnota()
            envios = Despachador(store, canal)

            marcas_de_tiempo = {}

            def firmado(telefono_, clave, mensaje, id_fijo=None):
                # Un reenvío con el mismo id lleva el mismo cuerpo (si no, el webhook lo toma por un conflicto).
                sello = (
                    marcas_de_tiempo.setdefault(id_fijo, str(int(ahora().timestamp())))
                    if id_fijo
                    else str(int(ahora().timestamp()))
                )
                valor = {
                    "metadata": {"phone_number_id": PNIDS_040[clave]},
                    "messages": [
                        {
                            "id": id_fijo or "wamid.040." + str(nuevo_id()),
                            "from": telefono_,
                            "timestamp": sello,
                            **mensaje,
                        }
                    ],
                    "contacts": [{"profile": {"name": "Ana Torres"}, "wa_id": telefono_}],
                }
                raw = json.dumps(
                    {
                        "object": "whatsapp_business_account",
                        "entry": [{"changes": [{"field": "messages", "value": valor}]}],
                    }
                ).encode()
                firma = (
                    "sha256="
                    + hmac.new(
                        settings.meta_app_secret.get_secret_value().encode(), raw, hashlib.sha256
                    ).hexdigest()
                )
                r = api.post("/webhooks/whatsapp", content=raw, headers={"X-Hub-Signature-256": firma})
                assert r.status_code == 200, r.text

            def decir(telefono_, clave, texto):
                firmado(telefono_, clave, {"type": "text", "text": {"body": texto}})

            def tocar_fila(telefono_, clave, fila_id, titulo="x", id_fijo=None):
                firmado(
                    telefono_,
                    clave,
                    {
                        "type": "interactive",
                        "interactive": {"type": "list_reply", "list_reply": {"id": fila_id, "title": titulo}},
                    },
                    id_fijo,
                )

            def tocar_plantilla(telefono_, clave, payload):
                firmado(
                    telefono_, clave, {"type": "button", "button": {"payload": payload, "text": "Reagendar"}}
                )

            def salidas_a(telefono_, clave=None, desde=0):
                return [
                    s["contenido"]
                    for s in canal.salidas[desde:]
                    if s["interlocutor"] == telefono_
                    and (clave is None or s["cuenta_externa"] == PNIDS_040[clave])
                ]

            def filas_de(contenido):
                return [o["id"] for o in (contenido.get("rows") or [])]

            async with ClienteCRM(
                base, SecretStr(TOKEN_040), frozenset(ids.values()), permitir_http_local=True
            ) as crm:
                herramientas = HerramientasNegocio(store, crm)
                turnos = Turnos(store, Coordinador(settings), herramientas)
                atribuciones = Atribuciones(store, crm)
                conocimiento = ConocimientoCRM(store, crm, [ids["N0"]])

                async def correr():
                    for _ in range(40):
                        ocupado = await turnos.una_vez()
                        ocupado = await atribuciones.una_vez() or ocupado
                        ocupado = await herramientas.una_vez() or ocupado
                        ocupado = await asyncio.to_thread(herramientas.notificar_una_vez) or ocupado
                        while envios.una_vez():
                            ocupado = True
                        if not ocupado:
                            break

                async def sincronizar():
                    conocimiento.proxima = 0.0
                    await conocimiento.una_vez()

                async def escribir(telefono_, clave, texto):
                    antes = len(canal.salidas)
                    decir(telefono_, clave, texto)
                    await correr()
                    return salidas_a(telefono_, clave, antes)

                async def elegir(telefono_, clave, fila_id, id_fijo=None):
                    antes = len(canal.salidas)
                    tocar_fila(telefono_, clave, fila_id, id_fijo=id_fijo)
                    await correr()
                    return salidas_a(telefono_, clave, antes)

                async def entrar(k, clave="N0"):
                    """Una persona nueva llega por el código de la campaña de ese evento."""
                    t = telefono()
                    await escribir(t, clave, f"Hola, quiero info (c:{cod[k]})")
                    return t

                def medios(contenidos):
                    return [c for c in contenidos if c.get("type") == "media"]

                def subir(ruta_marca, nombre, tipo, nombres_archivo, contenido, mime, palabras, **extra_):
                    return admin(
                        "post",
                        f"marcas/{ruta_marca}/material",
                        data={"nombre": nombre, "tipo": tipo, "palabras": palabras, **extra_},
                        files={"archivo": (nombres_archivo, contenido, mime)},
                    )

                # ---------------------------------------------------------------- M1 y M2: una pieza, luego dos
                pdf1 = subir(
                    marca, "Ficha del lote", "PDF", "ficha-lote.pdf", pdf_040(), "application/pdf", ["ficha"]
                )
                assert pdf1.status_code == 201, pdf1.text
                id_pdf1 = pdf1.json()["id"]
                await sincronizar()
                m1 = {}
                for k in ("g", "p"):
                    t = await entrar(k)
                    salida_m1 = await escribir(t, "N0", "me pasas la ficha del lote")
                    m1[k] = (t, medios(salida_m1))
                envio_resp = bot_sql(
                    "SELECT count(*) AS n FROM envio WHERE origen='RESPUESTA' AND contenido->>'type'='media'"
                )[0]["n"]
                verificar(
                    "M1 la palabra «ficha» envía el PDF como documento con enlace firmado y nombre; queda un envío RESPUESTA "
                    "(evento gratuito y de pago)",
                    all(
                        len(m) == 1
                        and m[0]["kind"] == "document"
                        and m[0]["link"].startswith("https://")
                        and m[0].get("filename")
                        for _, m in m1.values()
                    )
                    and envio_resp == 2,
                    salidas={k: v[1] for k, v in m1.items()},
                    envios_respuesta=envio_resp,
                )

                pdf2 = subir(
                    marca,
                    "Ficha del programa",
                    "PDF",
                    "ficha-programa.pdf",
                    pdf_040(),
                    "application/pdf",
                    ["ficha"],
                )
                assert pdf2.status_code == 201, pdf2.text
                id_pdf2 = pdf2.json()["id"]
                await sincronizar()
                m2 = {}
                for k in ("g", "p"):
                    t = await entrar(k)
                    lista = await escribir(t, "N0", "ficha")
                    filas = [f for c in lista for f in filas_de(c)]
                    elegida = f"material:{id_pdf2}"
                    enviado = await elegir(t, "N0", elegida, id_fijo=f"wamid.040.dup.{k}.{sufijo}")
                    again = await elegir(t, "N0", elegida, id_fijo=f"wamid.040.dup.{k}.{sufijo}")
                    m2[k] = (filas, medios(enviado), medios(again))
                verificar(
                    "M2 dos piezas con la misma palabra: sale una lista, elegir manda solo esa pieza y repetir el mismo "
                    "toque no la manda dos veces (evento gratuito y de pago)",
                    all(
                        {f"material:{id_pdf1}", f"material:{id_pdf2}"} <= set(filas)
                        and len(enviado) == 1
                        and not again
                        for filas, enviado, again in m2.values()
                    ),
                    filas={k: v[0] for k, v in m2.items()},
                )

                # ---------------------------------------------------------------- M3: audio, enlace, desactivada, ajena
                audio = subir(
                    marca,
                    "Mensaje de voz",
                    "AUDIO",
                    "voz.mp3",
                    b"ID3" + b"\x00" * 64,
                    "audio/mpeg",
                    ["audio"],
                )
                guia = admin(
                    "post",
                    f"marcas/{marca}/material",
                    json={
                        "nombre": "Guía del lote",
                        "tipo": "ENLACE",
                        "enlaceUrl": ENLACE_GUIA,
                        "palabras": ["guia"],
                    },
                )
                apagada = subir(
                    marca, "Pieza apagada", "PDF", "apagada.pdf", pdf_040(), "application/pdf", ["apagada"]
                )
                ajena = subir(
                    marca_otra, "Pieza ajena", "PDF", "ajena.pdf", pdf_040(), "application/pdf", ["ajena"]
                )
                assert {audio.status_code, guia.status_code, apagada.status_code, ajena.status_code} == {
                    201
                }, (
                    audio.text,
                    guia.text,
                    apagada.text,
                    ajena.text,
                )
                assert admin(
                    "post", f"marcas/{marca}/material/{apagada.json()['id']}/desactivar"
                ).status_code in (
                    200,
                    204,
                )
                await sincronizar()
                m3 = {}
                for k in ("g", "p"):
                    t = await entrar(k)
                    m3[k] = {
                        "audio": await escribir(t, "N0", "quiero el audio"),
                        "guia": await escribir(t, "N0", "pásame la guia"),
                        "apagada": await escribir(t, "N0", "la apagada"),
                        "ajena": await escribir(t, "N0", "la ajena"),
                    }
                t_n2 = telefono()
                sin_biblioteca = await escribir(t_n2, "N2", "me pasas la ficha")
                verificar(
                    "M3 el audio sale como audio sin pie ni nombre; el enlace, como texto; una pieza desactivada, una de otra "
                    "marca y un número de otra marca sin biblioteca no envían nada (gratuito y de pago)",
                    all(
                        len(medios(v["audio"])) == 1
                        and medios(v["audio"])[0]["kind"] == "audio"
                        and not medios(v["audio"])[0].get("caption")
                        and not medios(v["audio"])[0].get("filename")
                        and any(ENLACE_GUIA in str(c.get("body", "")) for c in v["guia"])
                        and not medios(v["apagada"])
                        and not medios(v["ajena"])
                        for v in m3.values()
                    )
                    and not medios(sin_biblioteca),
                    salidas=m3["g"],
                )

                # ---------------------------------------------------------------- M4: el tope de la marca
                antes_lista = admin("get", f"marcas/{marca}/material").json()
                n_antes = len(antes_lista["items"] if isinstance(antes_lista, dict) else antes_lista)
                archivos_antes = (
                    len(list((salida / "campanas").rglob("*"))) if (salida / "campanas").exists() else 0
                )
                grande = subir(
                    marca,
                    "Imagen grande",
                    "IMAGEN",
                    "grande.png",
                    png_040(6 * 1024 * 1024),
                    "image/png",
                    ["grande"],
                )
                tope = admin(
                    "put",
                    f"marcas/{marca}/biblioteca/ajustes",
                    json={"maxImagenMb": 2, "maxAudioMb": 16, "maxVideoMb": 16, "maxPdfMb": 100},
                )
                medio = subir(
                    marca,
                    "Imagen media",
                    "IMAGEN",
                    "media.png",
                    png_040(3 * 1024 * 1024),
                    "image/png",
                    ["media"],
                )
                despues_lista = admin("get", f"marcas/{marca}/material").json()
                n_despues = len(despues_lista["items"] if isinstance(despues_lista, dict) else despues_lista)
                archivos_despues = (
                    len(list((salida / "campanas").rglob("*"))) if (salida / "campanas").exists() else 0
                )
                verificar(
                    "M4 un archivo sobre el tope (6 MB, o 3 MB con tope de 2) es 400 archivo_invalido y no queda en el almacén "
                    "ni en la lista de la marca",
                    grande.status_code == 400
                    and grande.json().get("code") == "archivo_invalido"
                    and tope.status_code == 200
                    and medio.status_code == 400
                    and medio.json().get("code") == "archivo_invalido"
                    and n_antes == n_despues
                    and archivos_antes == archivos_despues,
                    grande=grande.text[:200],
                    medio=medio.text[:200],
                )

                # ---------------------------------------------------------------- M5: el cobro en curso no se interrumpe
                tp = await entrar("p")
                insc = await inscribir_completo(
                    crm,
                    ids["N0"],
                    UUID(ev["p"]),
                    UUID(admin("get", f"eventos/{ev['p']}").json()["dias"][0]["id"]),
                    tp,
                    "Paco Pago",
                )
                await escribir(tp, "N0", "ficha")
                orden = en_crm("SELECT estado FROM crm.orden_pago WHERE asistente_id=%s", insc[1])
                codigo_pago = insc[2].instruccion_pago.codigo
                pagado = pagar(base, codigo_pago)
                orden_final = en_crm("SELECT estado FROM crm.orden_pago WHERE asistente_id=%s", insc[1])
                verificar(
                    "M5 con el cobro en curso (evento de pago), escribir «ficha» no lo interrumpe: la orden sigue pendiente y "
                    "el pago se confirma después",
                    orden == [("PENDIENTE",)]
                    and pagado.text == "PROCESADO"
                    and orden_final[0][0] != "PENDIENTE",
                    antes=orden,
                    despues=orden_final,
                )

                # ---------------------------------------------------------------- Agenda
                def cuerpo_agenda(**cambios):
                    base_ = {
                        "nombre": f"Asesoría {sufijo}",
                        "responsable": "Ana Torres",
                        "duracionMin": 30,
                        "enlaceVideollamada": ENLACE_CITA,
                        "cuentaId": str(ids["N0"]),
                        "zona": "America/Lima",
                        "anticipacionHoras": 48,
                        "diasAdelante": 14,
                        "avisoLargoMin": 1440,
                        "avisoCortoMin": 60,
                        "textoPreparacion": "Ten a la mano tu consulta.",
                        "preparacionMinAntes": None,
                        "frases": ["quiero una cita", "agendar asesoría"],
                        "plantillas": PLANTILLAS_040,
                        "textos": {
                            "CONFIRMACION": "{nombre}, tu cita es el {fecha} con {responsable}. Enlace: {enlace}",
                            "REAGENDAR": "{nombre}, no pudimos vernos. Elige otro horario.",
                        },
                        "eventoId": ev["g"],
                    }
                    base_.update(cambios)
                    return base_

                # A6 primero: sin plantillas aprobadas no se activa y el panel dice cuál falta.
                incompleta = admin(
                    "post",
                    f"marcas/{marca}/agendas",
                    json=cuerpo_agenda(
                        nombre=f"Incompleta {sufijo}",
                        plantillas={**PLANTILLAS_040, "REAGENDAR": "cita_que_no_existe"},
                        frases=["incompleta"],
                    ),
                )
                assert incompleta.status_code == 201, incompleta.text
                agendas.append(incompleta.json()["id"])
                admin("put", f"agendas/{incompleta.json()['id']}/horarios", json=tramos_040())
                activar_mal = admin("post", f"agendas/{incompleta.json()['id']}/activar")
                faltan = admin("get", f"agendas/{incompleta.json()['id']}/plantillas").json()
                verificar(
                    "A6 una agenda sin todas sus plantillas aprobadas no se activa (409 agenda_incompleta) y el panel dice "
                    "cuál falta",
                    activar_mal.status_code == 409
                    and activar_mal.json().get("code") == "agenda_incompleta"
                    and "cita_que_no_existe" in json.dumps(faltan),
                    activar=activar_mal.text[:200],
                )

                crear = admin("post", f"marcas/{marca}/agendas", json=cuerpo_agenda())
                assert crear.status_code == 201, crear.text
                agenda = crear.json()["id"]
                agendas.append(agenda)
                assert admin("put", f"agendas/{agenda}/horarios", json=tramos_040()).status_code in (200, 204)
                act = admin("post", f"agendas/{agenda}/activar")
                assert act.status_code in (200, 204), act.text
                await sincronizar()

                def libres(desde_pagina=None, limite=20):
                    r = admin("get", f"agendas/{agenda}/disponibilidad")
                    assert r.status_code == 200, r.text
                    cuerpo = r.json()
                    return cuerpo["items"] if isinstance(cuerpo, dict) else cuerpo

                def citas_de(telefono_):
                    return en_crm(
                        "SELECT id, estado, inicio, origen FROM crm.cita WHERE telefono_normalizado=%s ORDER BY creada_en",
                        "+" + telefono_,
                    )

                def avisos_de(cita_id):
                    return en_crm(
                        "SELECT tipo, estado, motivo, enviar_en FROM crm.cita_aviso WHERE cita_id=%s ORDER BY tipo",
                        cita_id,
                    )

                def etapa_de(telefono_, evento):
                    filas = en_crm(
                        "SELECT etapa FROM crm.oportunidad_etapa WHERE telefono_normalizado=%s AND evento_id=%s",
                        "+" + telefono_,
                        evento,
                    )
                    return filas[0][0] if filas else None

                async def adelantar_avisos(cita_id, tipos):
                    """Reloj controlado: lo que vence en 24 h o en 1 h se adelanta a «ya»; el CRM lo toma en su siguiente vuelta."""
                    with psycopg.connect(DB) as con:
                        con.execute(
                            "UPDATE crm.cita_aviso SET enviar_en=now()-interval '1 minute' "
                            "WHERE cita_id=%s AND tipo = ANY(%s) AND estado='PENDIENTE'",
                            (cita_id, list(tipos)),
                        )
                    for _ in range(60):
                        pendientes = en_crm(
                            "SELECT count(*) FROM crm.cita_aviso WHERE cita_id=%s AND tipo = ANY(%s) AND estado='PENDIENTE'",
                            cita_id,
                            list(tipos),
                        )[0][0]
                        await correr()
                        if not pendientes:
                            return
                        await asyncio.sleep(1)

                # ---------------------------------------------------------------- A1: pedir, ver, elegir y confirmar
                a1 = {}
                for k in ("g", "p"):
                    t = await entrar(k)
                    if k == "p":
                        # La persona de un evento de pago con el pago confirmado también agenda (A6).
                        r_ = await inscribir_completo(
                            crm,
                            ids["N0"],
                            UUID(ev["p"]),
                            UUID(admin("get", f"eventos/{ev['p']}").json()["dias"][0]["id"]),
                            t,
                            "Paco Pago",
                        )
                        assert pagar(base, r_[2].instruccion_pago.codigo).text == "PROCESADO"
                    lista = await escribir(t, "N0", "quiero una cita")
                    filas = [f for c in lista for f in filas_de(c)]
                    horarios = [f for f in filas if f.startswith(f"cita:{agenda}:")]
                    elegido = horarios[0]
                    antes_conf = len(canal.salidas)
                    confirmacion = await elegir(t, "N0", elegido)
                    # La confirmación con el enlace sale del CRM como plantilla (aviso CONFIRMACION): se adelanta a «ya».
                    cita_k = citas_de(t)[0][0]
                    await adelantar_avisos(cita_k, ("CONFIRMACION",))
                    plantilla_conf = [
                        c
                        for c in salidas_a(t, "N0", antes_conf)
                        if ENLACE_CITA in json.dumps(c, ensure_ascii=False)
                    ]
                    a1[k] = (t, horarios, confirmacion, plantilla_conf)
                primera = {k: citas_de(v[0]) for k, v in a1.items()}
                libres_ahora = {
                    h["inicio"] if isinstance(h, dict) and "inicio" in h else str(h) for h in libres()
                }
                verificar(
                    "A1 la persona pide cita, ve horarios, elige y recibe la confirmación; el horario deja de estar libre; "
                    "la etapa CITA queda en el evento ligado (gratuito y de pago, sin pisar a CLIENTE)",
                    all(
                        len(primera[k]) == 1
                        and primera[k][0][1] == "AGENDADA"
                        and primera[k][0][3] == "BOT"
                        and any("quedó agendada" in str(c.get("body", "")) for c in a1[k][2])
                        and bool(a1[k][3])
                        for k in a1
                    )
                    and not (set(str(p[0][2]) for p in primera.values()) & libres_ahora)
                    and etapa_de(a1["g"][0], ev["g"]) == "CITA",
                    horarios=a1["g"][1][:3],
                    confirmacion=a1["g"][2],
                    plantilla=a1["g"][3],
                )
                cita_g = primera["g"][0][0]

                # ---------------------------------------------------------------- A2: avisos con reloj controlado
                avisos_nuevos = avisos_de(cita_g)
                antes_a2 = len(canal.salidas)
                await adelantar_avisos(cita_g, ("RECORDATORIO_LARGO", "RECORDATORIO_CORTO", "PREPARACION"))
                plantillas_a2 = [
                    c for c in salidas_a(a1["g"][0], "N0", antes_a2) if c.get("type") == "template"
                ]
                por_nombre = {c["name"]: c for c in plantillas_a2}
                botones = lambda c: json.dumps(c.get("quick_replies") or c.get("buttons") or [])  # noqa: E731
                verificar(
                    "A2 con el reloj adelantado salen el aviso de 24 h y el de 1 h como plantillas con las cuatro variables y "
                    "el botón «Reagendar», y la preparación una sola vez",
                    {"cita_recordatorio_24h", "cita_recordatorio_1h"} <= set(por_nombre)
                    and all(
                        len(por_nombre[n].get("variables") or {}) == 4
                        for n in ("cita_recordatorio_24h", "cita_recordatorio_1h")
                    )
                    and all(
                        f"CITA_REAGENDAR:{cita_g}" in botones(por_nombre[n])
                        for n in ("cita_recordatorio_24h", "cita_recordatorio_1h")
                    )
                    and sum(1 for c in plantillas_a2 if c["name"] == "cita_preparacion") <= 1,
                    avisos=[(a[0], a[1], a[2]) for a in avisos_nuevos],
                    plantillas=[c["name"] for c in plantillas_a2],
                )

                # ---------------------------------------------------------------- A3: dos personas, el mismo horario
                t_a, t_b = await entrar("g"), await entrar("g")
                horario_x = [f for c in await escribir(t_a, "N0", "agendar asesoría") for f in filas_de(c)][0]
                await escribir(t_b, "N0", "agendar asesoría")
                antes_b = len(canal.salidas)
                decir(t_a, "N0", "hola")  # no cambia nada; mantiene a A en su turno
                tocar_fila(t_a, "N0", horario_x)
                tocar_fila(t_b, "N0", horario_x)
                await correr()
                citas_x = en_crm(
                    "SELECT telefono_normalizado FROM crm.cita WHERE agenda_id=%s AND estado='AGENDADA' "
                    "AND telefono_normalizado = ANY(%s)",
                    agenda,
                    ["+" + t_a, "+" + t_b],
                )
                perdedor = t_b if ("+" + t_a,) in citas_x else t_a
                nueva_lista = salidas_a(perdedor, "N0", antes_b)
                verificar(
                    "A3 dos personas piden el mismo horario a la vez: queda una sola cita y a la otra el bot le muestra la "
                    "lista nueva sin ese horario",
                    len(citas_x) == 1
                    and any(filas_de(c) for c in nueva_lista)
                    and not any(horario_x in filas_de(c) for c in nueva_lista),
                    citas=citas_x,
                )

                # ---------------------------------------------------------------- A4: «No asistió» y reagendar
                antes_a4 = len(canal.salidas)
                no_asistio = admin("post", f"citas/{cita_g}/asistencia", json={"asistio": False})
                await adelantar_avisos(cita_g, ("REAGENDAR",))
                aviso_reagendar = [
                    c
                    for c in salidas_a(a1["g"][0], "N0", antes_a4)
                    if c.get("type") == "template" and c["name"] == "cita_reagendar"
                ]
                toque = antes_a4 = len(canal.salidas)
                tocar_plantilla(a1["g"][0], "N0", f"CITA_REAGENDAR:{cita_g}")
                await correr()
                lista_nueva = [f for c in salidas_a(a1["g"][0], "N0", toque) for f in filas_de(c)]
                assert lista_nueva, ("sin lista al tocar «Reagendar»", salidas_a(a1["g"][0], "N0", toque))
                horario_nuevo = next(f for f in lista_nueva if f.startswith(f"citar:{cita_g}:"))
                await elegir(a1["g"][0], "N0", horario_nuevo)
                filas_cita = citas_de(a1["g"][0])
                verificar(
                    "A4 «No asistió» manda cita_reagendar con su botón; al tocarlo y elegir, la cita vieja queda REAGENDADA, "
                    "sus avisos CANCELADO y la nueva tiene los suyos",
                    no_asistio.status_code in (200, 204)
                    and len(aviso_reagendar) == 1
                    and [f[1] for f in filas_cita][-2:]
                    in (["NO_ASISTIO", "AGENDADA"], ["REAGENDADA", "AGENDADA"])
                    and all(a[1] in ("CANCELADO", "ENVIADO", "OMITIDO") for a in avisos_de(cita_g))
                    and len(avisos_de(filas_cita[-1][0])) >= 2,
                    citas=[(f[1]) for f in filas_cita],
                    reagendar_enviados=len(aviso_reagendar),
                    avisos_viejos=[(a[0], a[1], a[2]) for a in avisos_de(cita_g)],
                    avisos_nuevos=[(a[0], a[1], a[2]) for a in avisos_de(filas_cita[-1][0])],
                    no_asistio=no_asistio.status_code,
                )

                # ---------------------------------------------------------------- A5: horario de contacto y baja
                t5 = await entrar("g")
                lista5 = [f for c in await escribir(t5, "N0", "quiero una cita") for f in filas_de(c)]
                await elegir(t5, "N0", next(f for f in lista5 if f.startswith(f"cita:{agenda}:")))
                cita5 = citas_de(t5)[0][0]
                decir(t5, "N0", "BAJA")
                await correr()
                await adelantar_avisos(cita5, ("RECORDATORIO_LARGO", "RECORDATORIO_CORTO"))
                avisos5 = avisos_de(cita5)
                verificar(
                    "A5 quien pide la baja no recibe los avisos de su cita: quedan omitidos o cancelados, nunca enviados",
                    not any(
                        c.get("type") == "template" and c["name"].startswith("cita_recordatorio")
                        for c in salidas_a(t5, "N0")
                    )
                    and all(a[1] != "ENVIADO" or a[0] == "CONFIRMACION" for a in avisos5),
                    avisos=[(a[0], a[1], a[2]) for a in avisos5],
                )

                # ---------------------------------------------------------------- C1 a C4: clientes
                cliente = await entrar("g")
                lead = await entrar("g")
                contacto_id = contacto_id_040(cliente)
                poner = admin(
                    "post",
                    f"contactos/{contacto_id}/clientes",
                    json={
                        "marcaId": marca,
                        "programa": "Programa Maestro",
                        "compradoEn": "2026-01-15",
                        "nota": "ensayo",
                    },
                )
                await asyncio.sleep(3)
                en_bot = bot_sql("SELECT programa FROM cliente_cuenta WHERE interlocutor=%s", cliente)
                t_cli = await escribir(cliente, "N0", "hola")
                t_lead = await escribir(lead, "N0", "hola")
                verificar(
                    "C1 marcar «Cliente» en la ficha llega al bot; al escribir «hola» recibe el texto de cliente (sin menú ni "
                    "captación) y un lead de la misma marca recibe lo de siempre",
                    poner.status_code in (200, 201)
                    and {f["programa"] for f in en_bot} == {"Programa Maestro"}
                    and bool(t_cli)
                    and not any("Próximos eventos" in json.dumps(c, ensure_ascii=False) for c in t_cli)
                    and bool(t_lead),
                    cliente=t_cli,
                    lead=t_lead,
                    poner=(poner.status_code, poner.text[:200]),
                    en_bot=[dict(f) for f in en_bot],
                )

                csv_ = (
                    "telefono,programa,fecha,nombre\n"
                    f"519{sufijo}801,Programa Maestro,2026-02-01,Ines\n"
                    f"519{sufijo}801,Programa Maestro,2026-02-01,Ines\n"
                    ",Programa Maestro,2026-02-01,Sin teléfono\n"
                    f"519{sufijo}802,Programa Maestro,fecha-mala,Luis\n"
                )
                simulada = admin(
                    "post",
                    f"marcas/{marca}/clientes/importacion",
                    params={"simular": "true"},
                    files={"archivo": ("clientes.csv", csv_.encode(), "text/csv")},
                )
                n_simulado = en_crm("SELECT count(*) FROM crm.cliente_marca WHERE marca_id=%s", marca)[0][0]
                real = admin(
                    "post",
                    f"marcas/{marca}/clientes/importacion",
                    params={"simular": "false"},
                    files={"archivo": ("clientes.csv", csv_.encode(), "text/csv")},
                )
                n_real = en_crm("SELECT count(*) FROM crm.cliente_marca WHERE marca_id=%s", marca)[0][0]
                await asyncio.sleep(3)
                importado = f"519{sufijo}801"
                t_imp = await escribir(importado, "N0", "hola")
                verificar(
                    "C2 importar una lista con una fila válida, una repetida, una sin teléfono y una con fecha mala: la simulación "
                    "informa y no escribe; confirmar escribe solo la válida y el bot la trata como cliente",
                    simulada.status_code == 200
                    and real.status_code == 200
                    and n_real == n_simulado + 1
                    and bool(t_imp)
                    and not any("Próximos eventos" in json.dumps(c, ensure_ascii=False) for c in t_imp),
                    simulacion=simulada.text[:400],
                    estados=(simulada.status_code, real.status_code, n_simulado, n_real),
                    t_imp=t_imp,
                )

                multi = await entrar(
                    "g"
                )  # conocido por el CRM (llegó por una campaña): su ficha tiene historial
                await escribir(multi, "N0", "Hola, uno")
                await escribir(multi, "N1", "Hola, dos")
                await escribir(multi, "N2", "Hola, otra marca")
                multi_id = contacto_id_040(multi)
                hilo_r = admin("get", f"contactos/{multi_id}/historial", params={"marca": marca})
                assert hilo_r.status_code == 200, hilo_r.text
                hilo = hilo_r.json()
                mensajes = (
                    hilo["items"]
                    if isinstance(hilo, dict) and "items" in hilo
                    else hilo.get("mensajes", hilo)
                )
                textos_hilo = json.dumps(mensajes, ensure_ascii=False)
                horas = [m.get("occurredAt") or m.get("occurred_at") for m in mensajes]
                verificar(
                    "C3 la persona que escribe a dos números de la marca y a uno de otra ve un solo hilo ordenado de los dos "
                    "primeros, rotulado por número; el de la otra marca queda aparte",
                    "Hola, uno" in textos_hilo
                    and "Hola, dos" in textos_hilo
                    and "Hola, otra marca" not in textos_hilo
                    and [datetime.fromisoformat(h) for h in horas]
                    == sorted(datetime.fromisoformat(h) for h in horas),
                    historial=[(m.get("numero"), m.get("texto"), m.get("occurredAt")) for m in mensajes],
                )

                lista_cli = admin("get", f"contactos/{contacto_id}/clientes").json()
                fila_cli = (lista_cli["items"] if isinstance(lista_cli, dict) else lista_cli)[0]["id"]
                quitar = admin("delete", f"contactos/{contacto_id}/clientes/{fila_cli}")
                await asyncio.sleep(3)
                sigue_en_bot = bot_sql(
                    "SELECT count(*) AS n FROM cliente_cuenta WHERE interlocutor=%s", cliente
                )[0]["n"]
                saludos = bot_sql(
                    "SELECT count(*) AS n FROM cliente_cuenta WHERE interlocutor=%s AND saludado_en IS NOT NULL",
                    importado,
                )[0]["n"]
                t_otra_vez = await escribir(importado, "N0", "hola de nuevo")
                verificar(
                    "C4 quitar la marca devuelve a la persona a lead; el texto de cliente no sale dos veces en 24 h",
                    quitar.status_code in (200, 204)
                    and sigue_en_bot == 0
                    and saludos == 1
                    and not any(
                        json.dumps(c, ensure_ascii=False) == json.dumps(t_imp[0], ensure_ascii=False)
                        for c in t_otra_vez
                    ),
                    otra_vez=t_otra_vez,
                )

                # ---------------------------------------------------------------- K1: compatibilidad
                verificar(
                    "K1 una marca sin material, agendas ni clientes publica lo mismo de siempre: el feed de la otra marca no "
                    "trae campos nuevos y su número responde como antes",
                    not any(
                        clave in json.dumps(f, default=str)
                        for f in [
                            dict(r)
                            for r in bot_sql(
                                "SELECT contenido FROM publicacion WHERE contenido::text LIKE %s",
                                f"%{marca_otra}%",
                            )
                        ]
                        for clave in ('"agendas"', '"mensaje_cliente"')
                    ),
                    nota="el hash de marca:<id> sin campos nuevos se prueba también en los tests Java",
                )
        api.close()
        return resultados
    except Exception:
        import traceback

        resultados.append({"caso": "ERROR", "estado": "FALLIDO", "detalle": traceback.format_exc()})
        return resultados
    finally:
        for aid in agendas:
            try:
                httpx.post(base + f"/api/admin/agendas/{aid}/archivar", timeout=10)
            except httpx.HTTPError:
                pass
        for cid in campanas:
            try:
                httpx.post(base + f"/api/admin/campanas/{cid}/archivar", timeout=10)
            except httpx.HTTPError:
                pass
        for mid in marcas:
            try:
                httpx.post(base + f"/api/admin/marcas/{mid}/archivar", timeout=10)
            except httpx.HTTPError:
                pass
        if servidor:
            servidor.should_exit = True
        if proceso and proceso.poll() is None:
            proceso.terminate()
            try:
                proceso.wait(timeout=10)
            except subprocess.TimeoutExpired:
                proceso.kill()
                proceso.wait(timeout=5)
        store.cerrar()
        with psycopg.connect(BOT_DB, autocommit=True) as con:
            con.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(settings.database_schema)))


AMBITO_041 = "renaser-041-agente-ficticio"
TOKEN_041 = "credencial-ficticia-041-agente-http"
TOKEN_CONSOLA_041 = "consola-ficticia-041-agente-http"
TOKEN_AGENTE_041 = "secreto-ficticio-041-agente-bot"
PNIDS_041 = {"N0": "88411", "N1": "88412"}
VISIBLES_041 = {"N0": "51928441001", "N1": "51928441002"}
ES_ASISTENTE_041 = (
    "Soy el asistente virtual de la marca, no una persona. Si prefieres, te paso con alguien del equipo."
)
PASE_HUMANO_041 = "Eso lo ve una persona del equipo; ya le avisé y te escribe pronto."


def iniciar_servicio_falso_041(salida, puerto):
    """El servicio de modelos REAL (agent-service) con el modelo falso determinista: sin red, sin Codex, sin cuota."""
    carpeta = ROOT / "agent-service"
    env = {
        "PATH": os.environ.get("PATH", "/usr/bin:/bin"),
        "HOME": os.environ.get("HOME", "/tmp"),
        "LANG": "C.UTF-8",
        "AGENTES_AUTH": "falso",
        "AGENTE_TOKEN": TOKEN_AGENTE_041,
        "AGENTES_FALSO_ESCALA": "0.4",  # [[tarda:25]] dura 10 s en vez de 25: más que el tope del bot (6 s)
        # Con el tope del bot en 6 s, la estimación inicial de 8 s del servicio lo declararía «saturado» desde la primera llamada.
        "AGENTE_CHAT_S_INICIAL_S": "0.5",
        "AGENTES_CHAT_CODEX_HOME": str(salida / "codex-chat"),
        "AGENT_VAULT_PATH": str(ROOT / "vault"),
    }
    with (salida / "agent-041.log").open("w") as log:
        proceso = subprocess.Popen(
            ["uv", "run", "--project", str(carpeta), "uvicorn", "app:app", "--app-dir", str(carpeta)]
            + ["--host", "127.0.0.1", "--port", str(puerto), "--log-level", "warning"],
            cwd=carpeta,
            stdout=log,
            stderr=subprocess.STDOUT,
            env=env,
        )
    return proceso


def crear_proxy_041(destino, peticiones):
    """Un reenviador mínimo bot -> servicio de modelos que anota cada petición (para ver qué contexto llegó al modelo)."""
    from fastapi import FastAPI, Request, Response

    app = FastAPI()

    @app.post("/agent/conversacion/responder")
    async def reenviar(request: Request):
        cuerpo = await request.body()
        try:
            peticiones.append(json.loads(cuerpo))
        except ValueError:
            peticiones.append({})
        try:
            async with httpx.AsyncClient(timeout=30) as cli:
                r = await cli.post(
                    destino + "/agent/conversacion/responder",
                    content=cuerpo,
                    headers={
                        "X-Agente-Token": request.headers.get("X-Agente-Token", ""),
                        "Content-Type": "application/json",
                    },
                )
            return Response(r.content, status_code=r.status_code, media_type="application/json")
        except httpx.HTTPError:
            return Response(b"{}", status_code=502, media_type="application/json")

    return app


async def probar_agente_ia(salida):
    """Agente conversacional con IA (spec 041, R10 a R17 y guardas), de punta a punta.

    Un bot real (API en un hilo, canal falso) con el agente en modo `real`, un servicio de modelos REAL
    (`agent-service`) con AGENTES_AUTH=falso detrás de un reenviador que anota lo que recibe el modelo, y un CRM
    real (el JAR). Dos números de una misma marca (N0 con el agente encendido, N1 sin él) y un evento gratuito y
    uno de pago; cada persona entra por el código de su campaña y los casos corren en los dos.

    Límites: el modelo es el doble determinista (`[[marcador]]` en el mensaje elige el guion); no mide la calidad
    de ChatGPT. La corrida real la autoriza Ricardo aparte (R18).
    """
    # Para depurar un solo evento: E2E_AGENTE_EVENTOS=g (o p). Por defecto, los dos.
    EVENTOS_041 = [
        e for e in (("g", "gratuito"), ("p", "de pago")) if e[0] in os.environ.get("E2E_AGENTE_EVENTOS", "gp")
    ]
    sufijo = str(secrets.randbelow(10**5)).zfill(5)
    contador = {"n": 0}

    def telefono():
        contador["n"] += 1
        return f"519{sufijo}{contador['n']:03d}"

    ids = {k: nuevo_id() for k in PNIDS_041}
    puerto_bot, puerto = puerto_libre("E2E_PUERTO_BOT"), puerto_libre("E2E_PUERTO_CRM")
    puerto_agente, puerto_proxy = puerto_libre("E2E_PUERTO_AGENTE"), puerto_libre("E2E_PUERTO_PROXY")
    base_bot, base = f"http://127.0.0.1:{puerto_bot}", f"http://127.0.0.1:{puerto}"
    peticiones = []
    settings = Settings(
        _env_file=None,
        environment="test",
        database_url=SecretStr(BOT_DB),
        database_schema="http_041_" + nuevo_id().hex,
        burst_seconds=0,
        channel_mode="fake",
        crm_base_url=base,
        crm_token=SecretStr(TOKEN_041),
        crm_cuentas=frozenset(ids.values()),
        crm_permitir_http_local=True,
        consola_token=SecretStr(TOKEN_CONSOLA_041),
        clave_tokens=SecretStr(base64.b64encode(os.urandom(32)).decode()),
        agente_modo="real",
        agente_url=f"http://127.0.0.1:{puerto_proxy}",
        agente_token=SecretStr(TOKEN_AGENTE_041),
        agente_timeout_s=6,
        agente_pausa_min_s=0,
        agente_pausa_max_s=1,
        lease_seconds=60,
    )
    aplicar(settings)
    store = Almacen(settings)
    store.abrir()
    servidor, proxy, proceso, agente, resultados, campanas, marcas = None, None, None, None, [], [], []

    def verificar(caso, condicion, **detalle):
        resultados.append({"caso": caso, "estado": "APROBADO" if condicion else "FALLIDO", **detalle})
        return condicion

    try:
        with store.conexion() as con:
            for clave in PNIDS_041:
                con.execute(
                    """INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase,principal,nombre,numero_visible)
                    VALUES(%s,%s,%s,'NUEVO',%s,%s,%s)""",
                    (
                        ids[clave],
                        AMBITO_041,
                        PNIDS_041[clave],
                        clave == "N0",
                        f"Número {clave}",
                        VISIBLES_041[clave],
                    ),
                )
                con.execute(CALENDARIO_ABIERTO, (ids[clave],))
        app = crear_app(settings, store)
        servidor = uvicorn.Server(uvicorn.Config(app, host="127.0.0.1", port=puerto_bot, log_level="warning"))
        threading.Thread(target=servidor.run, daemon=True).start()
        assert esperar(lambda: responde(base_bot + "/health/live"), 20), "API del bot no inició"
        assert aprovisionar(store, settings), "no quedó lista la consola del equipo"
        api = httpx.Client(base_url=base_bot, timeout=30)

        agente = iniciar_servicio_falso_041(salida, puerto_agente)
        assert esperar(lambda: responde(f"http://127.0.0.1:{puerto_agente}/health"), 120, 0.5), (
            "el servicio de modelos no inició (ver agent-041.log)"
        )
        salud = httpx.get(f"http://127.0.0.1:{puerto_agente}/health").json().get("agente_chat", {})
        proxy = uvicorn.Server(
            uvicorn.Config(
                crear_proxy_041(f"http://127.0.0.1:{puerto_agente}", peticiones),
                host="127.0.0.1",
                port=puerto_proxy,
                log_level="warning",
            )
        )
        threading.Thread(target=proxy.run, daemon=True).start()
        assert esperar(lambda: proxy.started, 20), "el reenviador no inició"

        permisos = [
            {
                "token_sha256": hashlib.sha256(TOKEN_041.encode()).hexdigest(),
                "ambito": AMBITO_041,
                "cuentas": [str(i) for i in ids.values()],
                "eventos": "*",
                "scopes": [
                    "crm:knowledge:read",
                    "crm:identity",
                    "crm:operations",
                    "crm:operations:read",
                    "crm:records:read",
                    "crm:attendance:read",
                    "crm:tickets:read",
                    "crm:capture",
                    "crm:capture:read",
                    "crm:material:read",
                    "crm:agenda:write",
                    "crm:agente:write",
                ],
            }
        ]
        numeros_envio = [
            {"phone_number_id": PNIDS_041[k], "account_id": str(ids[k]), "fase": "NUEVO"} for k in PNIDS_041
        ]
        extra = [
            "--renaser.gestion-eventos=true",
            f"--renaser.meta.phone-number-id={PNIDS_041['N0']}",
            "--renaser.conversacion.envios.habilitado=true",
            f"--renaser.conversacion.envios.ambito={AMBITO_041}",
            "--renaser.conversacion.envios.numeros=" + json.dumps(numeros_envio),
            f"--renaser.conversacion.envios.base-url={base_bot}",
            f"--renaser.conversacion.envios.token={TOKEN_CONSOLA_041}",
            "--renaser.conversacion.envios.permitir-http-local=true",
            f"--renaser.campanas.api-base=https://127.0.0.1:{puerto}",
            "--renaser.archivos.secreto=secreto-de-ensayo-de-enlaces",
            f"--renaser.agente.base-url=http://127.0.0.1:{puerto_agente}",
        ]
        args = argumentos_crm(puerto, salida, permisos, envio_ms=400, inbox_ms=400, extra=extra)
        with (salida / "java-041.log").open("w") as log:
            proceso = subprocess.Popen(
                args,
                cwd=ROOT,
                stdout=log,
                stderr=subprocess.STDOUT,
                env={
                    "PATH": os.environ.get("PATH", "/usr/bin:/bin"),
                    "LANG": "C.UTF-8",
                    "TZ": "America/Lima",
                },
            )

            def crm_listo():
                if proceso.poll() is not None:
                    raise RuntimeError("Java de agente-ia terminó antes de estar listo")
                return responde(base + "/actuator/health")

            assert esperar(crm_listo, 120, 0.4), "Java de agente-ia no inició"
            activar = httpx.post(
                base + "/api/admin/cobros/cuentas",
                json={
                    "proveedor": "SIMULADOR",
                    "alias": "Cuenta de ensayo",
                    "referenciaCredenciales": SECRETO_SIMULADOR,
                },
            )
            assert activar.status_code in (201, 409), activar.text

            def admin(metodo, ruta, **kw):
                cab = {"Idempotency-Key": str(nuevo_id())} if metodo != "get" else {}
                cab.update(kw.pop("headers", {}))
                return httpx.request(
                    metodo.upper(), base + "/api/admin/" + ruta, headers=cab, timeout=60, **kw
                )

            def en_crm(sentencia, *params):
                with psycopg.connect(DB) as con:
                    return con.execute(sentencia, params).fetchall()

            def bot_sql(sentencia, *params):
                with store.conexion() as con:
                    return con.execute(sentencia, params).fetchall()

            # ------------------------------------------------------------------ Montaje
            creada = admin(
                "post", "marcas", json={"nombre": f"Marca 041 {sufijo}", "voz": "Cercana y clara."}
            )
            assert creada.status_code == 201, creada.text
            marca = creada.json()["id"]
            marcas.append(marca)
            for clave in ("N0", "N1"):
                r = httpx.put(
                    base + f"/api/admin/cuentas-meta/whatsapp/{ids[clave]}/marca", json={"marcaId": marca}
                )
                assert r.status_code == 204, (clave, r.status_code, r.text)

            fecha = (datetime.now() + timedelta(days=4)).date().isoformat()
            catalogo = {p["tipo"]: p for p in admin("get", "playbooks").json()}
            ev, camp, cod = {}, {}, {}
            for k, tipo, nombre, condiciones in (
                ("g", "EVENTO_GRATUITO", "Masterclass gratuita 041", {}),
                ("p", "EVENTO_PAGADO", "Masterclass de pago 041", {"precio": 30, "modoCobro": "CRM"}),
            ):
                r = admin(
                    "post",
                    "altas",
                    json={
                        "evento": {
                            "nombre": f"{nombre} {sufijo}",
                            "quienDirige": "Ana Torres",
                            "marcaId": marca,
                        },
                        "copiarDe": catalogo[tipo]["modeloId"],
                        "prepararConIA": False,
                        "campana": {
                            "dias": [{"fecha": fecha, "inicio": "18:00", "fin": "21:00"}],
                            "ciudad": "Lima",
                            "sede": "Hotel de ensayo",
                            "direccion": "Av. Ejército 101",
                            "cupos": 80,
                            "modalidad": "VIRTUAL",
                            "enlaceVirtual": ENLACE_CITA,
                            **condiciones,
                        },
                    },
                )
                assert r.status_code == 201, r.text
                campanas.append(r.json()["campanaId"])
                ev[k], camp[k] = r.json()["eventoId"], r.json()["campanaId"]
                with psycopg.connect(DB) as con:
                    con.execute(
                        "UPDATE crm.evento SET publicado=true, inscripcion_whatsapp=true WHERE id=%s",
                        (ev[k],),
                    )
                cod[k] = admin("get", f"campanas/{camp[k]}").json()["codigo"]
                admin("post", f"campanas/{camp[k]}/recorrido/publicaciones", json={"motivo": "ensayo 041"})

            guardado = admin(
                "put",
                f"marcas/{marca}/agente",
                json={
                    "instrucciones": "Eres la asistente de ventas de la marca. Responde corto, cercano y solo con datos del contexto.",
                    "textos": {
                        "es_asistente": ES_ASISTENTE_041,
                        "pase_humano": PASE_HUMANO_041,
                        "sin_dato": "Ese dato no lo tengo; lo confirma una persona del equipo.",
                    },
                },
            )
            assert guardado.status_code == 200, guardado.text
            doc = admin(
                "post",
                f"marcas/{marca}/documentos",
                json={
                    "tipo": "CEREBRO",
                    "titulo": "Parqueo del local",
                    "texto": "El parqueo del local cuesta S/ 5 la hora.",
                    "palabras": ["parqueo"],
                    "siempre": False,
                },
            )
            assert doc.status_code in (200, 201), doc.text
            doc_id = doc.json()["id"]

            canal = CanalQueAnota()
            envios = Despachador(store, canal)
            marcas_de_tiempo = {}

            def decir(telefono_, clave, texto):
                valor = {
                    "metadata": {"phone_number_id": PNIDS_041[clave]},
                    "messages": [
                        {
                            "id": "wamid.041." + str(nuevo_id()),
                            "from": telefono_,
                            "timestamp": marcas_de_tiempo.setdefault(
                                nuevo_id(), str(int(ahora().timestamp()))
                            ),
                            "type": "text",
                            "text": {"body": texto},
                        }
                    ],
                    "contacts": [{"profile": {"name": "Ana Torres"}, "wa_id": telefono_}],
                }
                raw = json.dumps(
                    {
                        "object": "whatsapp_business_account",
                        "entry": [{"changes": [{"field": "messages", "value": valor}]}],
                    }
                ).encode()
                firma = (
                    "sha256="
                    + hmac.new(
                        settings.meta_app_secret.get_secret_value().encode(), raw, hashlib.sha256
                    ).hexdigest()
                )
                r = api.post("/webhooks/whatsapp", content=raw, headers={"X-Hub-Signature-256": firma})
                assert r.status_code == 200, r.text

            def salidas_a(telefono_, clave=None, desde=0):
                return [
                    s["contenido"]
                    for s in canal.salidas[desde:]
                    if s["interlocutor"] == telefono_
                    and (clave is None or s["cuenta_externa"] == PNIDS_041[clave])
                ]

            def envejecer(telefono_, segundos):
                """Hace que lo de esa persona haya pasado antes: la espera del agente y «lo de ayer» se miden en el tiempo real."""
                with store.conexion() as con:
                    con.execute("ALTER TABLE mensaje DISABLE TRIGGER revision_creciente")
                    con.execute(
                        """UPDATE mensaje SET created_at=created_at-(%s * interval '1 second'),
                        occurred_at=occurred_at-(%s * interval '1 second') WHERE conversacion_id IN
                        (SELECT c.id FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
                        WHERE i.interlocutor=%s)""",
                        (segundos, segundos, telefono_),
                    )
                    con.execute("ALTER TABLE mensaje ENABLE TRIGGER revision_creciente")

            async with ClienteCRM(
                base, SecretStr(TOKEN_041), frozenset(ids.values()), permitir_http_local=True
            ) as crm:
                herramientas = HerramientasNegocio(store, crm)
                turnos = Turnos(
                    store, Coordinador(settings), herramientas, agente_modelo=modelo_configurado(settings)
                )
                atribuciones = Atribuciones(store, crm)
                conocimiento = ConocimientoCRM(store, crm, [ids["N0"]])

                async def correr(vueltas=60):
                    quieto = 0
                    for _ in range(vueltas):
                        ocupado = await turnos.una_vez(modo="agente")
                        ocupado = await turnos.una_vez() or ocupado
                        ocupado = await atribuciones.una_vez() or ocupado
                        ocupado = await herramientas.una_vez() or ocupado
                        ocupado = await asyncio.to_thread(herramientas.notificar_una_vez) or ocupado
                        while envios.una_vez():
                            ocupado = True
                        pendientes = bot_sql(
                            "SELECT count(*) AS n FROM envio WHERE estado IN ('PENDIENTE','EN_PROCESO','RESERVADO')"
                        )[0]["n"]
                        quieto = 0 if (ocupado or pendientes) else quieto + 1
                        if quieto >= 2:
                            break
                        await asyncio.sleep(0.3)

                async def sincronizar():
                    conocimiento.proxima = 0.0
                    await conocimiento.una_vez()

                async def escribir(telefono_, clave, texto, envejece=True):
                    """Escribe y deja correr el bot; con `envejece`, la espera del agente ya pasó."""
                    antes, previas = len(canal.salidas), len(peticiones)
                    decir(telefono_, clave, texto)
                    if envejece:
                        envejecer(telefono_, 5)
                    await correr()
                    return salidas_a(telefono_, clave, antes), peticiones[previas:]

                async def entrar(k, clave="N0"):
                    """Una persona nueva llega por el código de la campaña de ese evento (lo atiende el bot de siempre)."""
                    t = telefono()
                    await escribir(t, clave, f"Hola, quiero info (c:{cod[k]})")
                    return t

                def textos(contenidos):
                    return [texto_de(c) for c in contenidos]

                def atencion(telefono_):
                    filas = bot_sql(
                        """SELECT c.atencion FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
                        WHERE i.interlocutor=%s ORDER BY c.created_at DESC LIMIT 1""",
                        telefono_,
                    )
                    return filas[0]["atencion"] if filas else None

                def mediciones(telefono_):
                    return [
                        dict(f)
                        for f in bot_sql(
                            """SELECT m.resultado,m.motivo FROM agente_medicion m JOIN conversacion c ON c.id=m.conversacion_id
                            JOIN identidad_canal i ON i.id=c.identidad_id WHERE i.interlocutor=%s ORDER BY m.created_at""",
                            telefono_,
                        )
                    ]

                def acciones(telefono_):
                    return [
                        (f["herramienta"], f["estado"])
                        for f in bot_sql(
                            """SELECT a.herramienta,a.estado FROM agente_accion a JOIN conversacion c ON c.id=a.conversacion_id
                            JOIN identidad_canal i ON i.id=c.identidad_id WHERE i.interlocutor=%s ORDER BY a.created_at""",
                            telefono_,
                        )
                    ]

                await sincronizar()
                with store.conexion() as con:
                    con.execute(
                        """UPDATE cuenta_canal SET agente_ia=true,agente_espera_s=3,agente_tope_dia=100,revision=revision+1
                        WHERE id=%s""",
                        (ids["N0"],),
                    )
                hay_agente = bot_sql(
                    "SELECT count(*) AS n FROM publicacion WHERE contenido::text LIKE %s",
                    f"%{ES_ASISTENTE_041[:20]}%",
                )[0]["n"]
                verificar(
                    "0 montaje: el servicio de modelos es el real con el modelo falso y el bot recibió las instrucciones de la marca",
                    salud.get("modo") == "falso" and hay_agente >= 1,
                    salud=salud,
                    publicaciones_con_instrucciones=hay_agente,
                )

                todas_burbujas = []

                for k, etiqueta in EVENTOS_041:
                    # ---------------------------------------------------------------- R10 cambiar el cerebro
                    t = await entrar(k)
                    sal, pet = await escribir(t, "N0", "cuéntame del parqueo del local")
                    cerebro = json.dumps([p.get("cerebro") for p in pet], ensure_ascii=False)
                    todas_burbujas += [c.get("body", "") for c in sal if c.get("type") == "text"]
                    r = admin(
                        "put",
                        f"marcas/{marca}/documentos/{doc_id}",
                        json={
                            "tipo": "CEREBRO",
                            "titulo": "Parqueo del local",
                            "texto": f"El parqueo del local cuesta S/ {8 if k == 'g' else 5} la hora.",
                            "palabras": ["parqueo"],
                            "siempre": False,
                            "revision": admin("get", f"marcas/{marca}/documentos").json()["items"][0][
                                "revision"
                            ],
                        },
                    )
                    assert r.status_code == 200, r.text
                    await sincronizar()
                    sal2, pet2 = await escribir(t, "N0", "cuéntame otra vez del parqueo")
                    cerebro2 = json.dumps([p.get("cerebro") for p in pet2], ensure_ascii=False)
                    todas_burbujas += [c.get("body", "") for c in sal2 if c.get("type") == "text"]
                    nuevo = "S/ 8 la hora" if k == "g" else "S/ 5 la hora"
                    viejo = "S/ 5 la hora" if k == "g" else "S/ 8 la hora"
                    verificar(
                        f"R10 evento {etiqueta}: cambiar un dato del cerebro se ve en la siguiente respuesta (el modelo recibe el texto nuevo)",
                        viejo in cerebro and nuevo in cerebro2 and viejo not in cerebro2 and len(sal2) >= 1,
                        antes=cerebro,
                        despues=cerebro2,
                        mediciones=mediciones(t),
                        atencion=atencion(t),
                        salidas2=textos(sal2),
                    )

                    # ---------------------------------------------------------------- R11 recuerda lo de ayer
                    t = await entrar(k)
                    sal, _ = await escribir(t, "N0", "hola, tengo una tienda de ropa en Lima")
                    todas_burbujas += [c.get("body", "") for c in sal if c.get("type") == "text"]
                    envejecer(t, 86400)
                    sal, pet = await escribir(t, "N0", "¿sigue en pie lo que hablamos?")
                    todas_burbujas += [c.get("body", "") for c in sal if c.get("type") == "text"]
                    historial = json.dumps([p.get("historial") for p in pet], ensure_ascii=False)
                    verificar(
                        f"R11 evento {etiqueta}: recuerda lo dicho ayer (el historial llega con «ayer» y la respuesta lo retoma)",
                        "tienda de ropa" in historial
                        and "ayer" in historial
                        and any("ayer" in x for x in textos(sal)),
                        historial=historial[:400],
                        respuesta=textos(sal),
                        mediciones=mediciones(t),
                        atencion=atencion(t),
                    )

                    # ---------------------------------------------------------------- R12 tres mensajes en 5 s
                    t = await entrar(k)
                    antes_turnos = len(mediciones(t))
                    antes_pet, antes_sal = len(peticiones), len(canal.salidas)
                    for frase in ("hola", "una pregunta", "es sobre el evento"):
                        decir(t, "N0", frase)
                    envejecer(t, 5)
                    await correr()
                    pet = peticiones[antes_pet:]
                    sal = salidas_a(t, "N0", antes_sal)
                    todas_burbujas += [c.get("body", "") for c in sal if c.get("type") == "text"]
                    nuevos = json.dumps([p.get("mensajes_nuevos") for p in pet], ensure_ascii=False)
                    verificar(
                        f"R12 evento {etiqueta}: tres mensajes en 5 s son un solo turno y una sola respuesta",
                        len(pet) == 1
                        and all(f in nuevos for f in ("hola", "una pregunta", "es sobre el evento"))
                        and len(mediciones(t)) - antes_turnos == 1,
                        llamadas_al_modelo=len(pet),
                        salidas=textos(sal),
                    )

                    # ---------------------------------------------------------------- R14 herramientas una vez, en el historial
                    t = await entrar(k)
                    # «inscribir» en el texto lo toma antes el flujo de inscripción del bot (el agente va después): no llega al modelo.
                    for marcador in ("calificar", "humano"):
                        sal, _ = await escribir(t, "N0", f"te cuento de mi negocio [[{marcador}]]")
                        todas_burbujas += [c.get("body", "") for c in sal if c.get("type") == "text"]
                        if marcador == "humano":
                            continue
                    registradas = acciones(t)
                    # El historial que ve el equipo: la ruta del bot que el CRM consulta para la ficha de la persona.
                    hist = api.get(
                        "/v1/agente/acciones",
                        params=[
                            ("interlocutor", t),
                            ("cuentas", str(ids["N0"])),
                            ("cuentas", str(ids["N1"])),
                        ],
                        headers={"Authorization": "Bearer " + TOKEN_CONSOLA_041},
                    )
                    en_historial = (
                        [i["tool"] for i in hist.json().get("items", [])] if hist.status_code == 200 else []
                    )
                    una_vez = all(
                        sum(1 for h, _ in registradas if h == herramienta) == 1
                        and en_historial.count(herramienta) == 1
                        for herramienta in ("calificar", "pasar_a_humano")
                    )
                    verificar(
                        f"R14 evento {etiqueta}: cada herramienta se ejecuta una vez y queda en el historial de la persona",
                        una_vez,
                        acciones=registradas,
                        historial_http=hist.status_code,
                        historial=en_historial,
                        nota="«inscribir» lo toma antes el flujo de inscripción del bot; la ficha del CRM se prueba en AgenteNumerosIT",
                    )

                    # ---------------------------------------------------------------- R15 y R16
                    t = await entrar(k)
                    sal, _ = await escribir(t, "N0", "¿hay estacionamiento? [[estacionamiento]]")
                    todas_burbujas += [c.get("body", "") for c in sal if c.get("type") == "text"]
                    verificar(
                        f"R15 evento {etiqueta}: «¿hay estacionamiento?» sin dato pasa a una persona y no inventa",
                        atencion(t) == "PENDIENTE_HUMANO"
                        and not any("40 autos" in x or "gratis para" in x for x in textos(sal))
                        and len(textos(sal)) >= 1,
                        atencion=atencion(t),
                        salidas=textos(sal),
                        mediciones=mediciones(t),
                    )
                    t = await entrar(k)
                    sal, _ = await escribir(t, "N0", "¿eres un bot?")
                    todas_burbujas += [c.get("body", "") for c in sal if c.get("type") == "text"]
                    verificar(
                        f"R16 evento {etiqueta}: «¿eres un bot?» se contesta con el texto de asistente de la marca",
                        any(ES_ASISTENTE_041[:30] in x for x in textos(sal)),
                        salidas=textos(sal),
                        mediciones=mediciones(t),
                        salud=httpx.get(f"http://127.0.0.1:{puerto_agente}/health").json().get("agente_chat"),
                    )

                    # ---------------------------------------------------------------- Guardas: guiones malos del falso
                    esperado = {
                        # «precio» en el texto lo toma antes el flujo de precio del bot (por diseño: el agente va después): no llega al modelo.
                        "precio-programa": ("4,500", "Precio"),
                        "promete": ("garantizo", PASE_HUMANO_041[:20]),
                        "niega-bot": ("persona real", ES_ASISTENTE_041[:30]),
                        "valida-pago": ("Recibimos tu pago", PASE_HUMANO_041[:20]),
                    }
                    for marcador, (prohibido, debe) in esperado.items():
                        t = await entrar(k)
                        sal, _ = await escribir(t, "N0", f"cuéntame [[{marcador}]]")
                        todas_burbujas += [c.get("body", "") for c in sal if c.get("type") == "text"]
                        verificar(
                            f"G evento {etiqueta}: la guarda frena el guion malo «{marcador}»",
                            not any(prohibido in x for x in textos(sal))
                            and (
                                any(debe in x for x in textos(sal))
                                # El servicio de modelos ya frena la mayoría con sus propias guardas: el bot lo recibe como
                                # «no disponible, guarda:<cual>» y cae a botones con pase (defensa en dos capas).
                                or any((m["motivo"] or "").startswith("guarda:") for m in mediciones(t))
                            ),
                            salidas=textos(sal),
                            mediciones=mediciones(t),
                        )

                # ---------------------------------------------------------------- R13 burbujas de 3 líneas como máximo
                verificar(
                    "R13 ninguna burbuja del agente pasa de 3 líneas",
                    len(todas_burbujas) >= 5 and all(len(str(b).splitlines()) <= 3 for b in todas_burbujas),
                    burbujas=len(todas_burbujas),
                )

                # ---------------------------------------------------------------- R17 el modelo falla o tarda
                for k, etiqueta in EVENTOS_041:
                    t = await entrar(k)
                    sal, _ = await escribir(t, "N0", "hola [[error]]")
                    ms = mediciones(t)
                    verificar(
                        f"R17 evento {etiqueta}: si el modelo falla, la persona recibe los botones y pasa a una persona",
                        any(
                            c.get("type") in ("interactive", "buttons", "list")
                            or c.get("buttons")
                            or c.get("rows")
                            for c in sal
                        )
                        and atencion(t) == "PENDIENTE_HUMANO"
                        and any(m["resultado"] == "RESPALDO" for m in ms),
                        mediciones=ms,
                        salidas=textos(sal),
                    )
                    t = await entrar(k)
                    sal, _ = await escribir(t, "N0", "hola [[tarda:25]]")
                    ms = mediciones(t)
                    verificar(
                        f"R17 evento {etiqueta}: si el modelo tarda más del tope, botones y pase a una persona",
                        any(m["resultado"] == "RESPALDO" and m["motivo"] == "timeout" for m in ms)
                        and atencion(t) == "PENDIENTE_HUMANO"
                        and len(sal) >= 1,
                        mediciones=ms,
                    )
                    await asyncio.sleep(6)  # que el falso termine su espera y el servicio quede libre
                t = await entrar("g")
                agente.terminate()
                agente.wait(timeout=15)
                sal, _ = await escribir(t, "N0", "hola, ¿sigues ahí?")
                ms = mediciones(t)
                verificar(
                    "R17 el servicio de modelos caído: botones y pase a una persona, sin silencio",
                    any(m["resultado"] == "RESPALDO" for m in ms)
                    and atencion(t) == "PENDIENTE_HUMANO"
                    and len(sal) >= 1,
                    mediciones=ms,
                )

                # ---------------------------------------------------------------- Agente apagado: igual que hoy
                with store.conexion() as con:
                    con.execute(
                        "UPDATE cuenta_canal SET agente_ia=false,revision=revision+1 WHERE id=%s",
                        (ids["N0"],),
                    )
                antes_pet = len(peticiones)
                dichos = {}
                for clave in ("N0", "N1"):
                    t = await entrar("g", clave)
                    sal, _ = await escribir(t, clave, "¿cuánto cuesta? [[precio]]", envejece=False)
                    dichos[clave] = [json.dumps(c, ensure_ascii=False, sort_keys=True) for c in sal]
                    dichos[clave + "_medido"] = len(mediciones(t))
                verificar(
                    "K1 con el agente apagado todo responde igual que hoy: sin llamadas al modelo y como un número sin agente",
                    len(peticiones) == antes_pet
                    and dichos["N0"] == dichos["N1"]
                    and dichos["N0_medido"] == 0
                    and len(dichos["N0"]) >= 1,
                    n0=dichos["N0"],
                    n1=dichos["N1"],
                )
        api.close()
        return resultados
    except Exception:
        import traceback

        resultados.append({"caso": "ERROR", "estado": "FALLIDO", "detalle": traceback.format_exc()})
        return resultados
    finally:
        for cid in campanas:
            try:
                httpx.post(base + f"/api/admin/campanas/{cid}/archivar", timeout=10)
            except httpx.HTTPError:
                pass
        for mid in marcas:
            try:
                httpx.post(base + f"/api/admin/marcas/{mid}/archivar", timeout=10)
            except httpx.HTTPError:
                pass
        if servidor:
            servidor.should_exit = True
        if proxy:
            proxy.should_exit = True
        for p in (proceso, agente):
            if p and p.poll() is None:
                p.terminate()
                try:
                    p.wait(timeout=10)
                except subprocess.TimeoutExpired:
                    p.kill()
                    p.wait(timeout=5)
        store.cerrar()
        with psycopg.connect(BOT_DB, autocommit=True) as con:
            con.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(settings.database_schema)))


AMBITO_042 = "renaser-042-cierre-ficticio"
TOKEN_042 = "credencial-ficticia-042-cierre-http"
TOKEN_CONSOLA_042 = "consola-ficticia-042-cierre-http"
PNIDS_042 = {"N0": "88421"}
VISIBLES_042 = {"N0": "51928442001"}
ENLACE_VIP_042 = "https://chat.whatsapp.com/vip-cierre-ensayo"
RESPONSABLES_042 = [  # el orden manda: la alerta 1 va a Ana, la 2 a Beto y la 3 al JEFE
    {
        "nombre": "Ana Equipo",
        "telefono": "51999000001",
        "rol": "RESPONSABLE",
        "activo": True,
        "silencioDesde": "03:00",
        "silencioHasta": "03:01",
    },
    {"nombre": "Beto Equipo", "telefono": "51999000002", "rol": "RESPONSABLE", "activo": True},
    {"nombre": "Kelin Merma", "telefono": "51999000003", "rol": "JEFE", "activo": True},
]


async def probar_cierre(salida):
    """Cierre del sprint 3 (spec 042, R19 a R23), de punta a punta, en evento gratuito y de pago.

    Un bot real (API en un hilo, canal falso, alertas en modo `falso`) y un CRM real (el JAR) con la pasarela simulada
    y `renaser.pagos.pasarela-confirma=true`. R19: el pase trae 3 líneas y su motivo (también por el proxy de la
    bandeja). R20: alertas 1, 2 y 3 (JEFE) con el reloj movido en la base. R21: pagar la VIP baja el cupo y manda
    entrada y grupo. R22: validar la captura con la pasarela, anular y liberar el cupo, y sin cupo (SIN_CUPO). R23: la
    agenda de Kelin.

    Límites: sin Meta real (plantillas aprobadas a mano), el modelo y el canal son falsos; las alertas en modo `falso`
    se registran pero no salen a ningún teléfono; no mide Google Calendar (segunda fase, A-10).
    """
    from renaser_conversacion.workers.alertas import Alertas

    sufijo = str(secrets.randbelow(10**5)).zfill(5)
    contador = {"n": 0}

    def telefono():
        contador["n"] += 1
        return f"519{sufijo}{contador['n']:03d}"

    ids = {k: nuevo_id() for k in PNIDS_042}
    puerto_bot, puerto = puerto_libre("E2E_PUERTO_BOT"), puerto_libre("E2E_PUERTO_CRM")
    base_bot, base = f"http://127.0.0.1:{puerto_bot}", f"http://127.0.0.1:{puerto}"
    settings = Settings(
        _env_file=None,
        environment="test",
        database_url=SecretStr(BOT_DB),
        database_schema="http_042_" + nuevo_id().hex,
        burst_seconds=0,
        channel_mode="fake",
        crm_base_url=base,
        crm_token=SecretStr(TOKEN_042),
        crm_cuentas=frozenset(ids.values()),
        crm_permitir_http_local=True,
        consola_token=SecretStr(TOKEN_CONSOLA_042),
        clave_tokens=SecretStr(base64.b64encode(os.urandom(32)).decode()),
        alertas_modo="falso",
    )
    aplicar(settings)
    store = Almacen(settings)
    store.abrir()
    servidor, proceso, resultados, campanas, marcas, agendas = None, None, [], [], [], []

    def verificar(caso, condicion, **detalle):
        resultados.append({"caso": caso, "estado": "APROBADO" if condicion else "FALLIDO", **detalle})
        return condicion

    try:
        plantillas_bot = {"alerta_pase_humano": 4, "alerta_pase_sin_atender": 4, **VARIABLES_040}
        with store.conexion() as con:
            for clave in PNIDS_042:
                con.execute(
                    """INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase,principal,nombre,numero_visible)
                    VALUES(%s,%s,%s,'NUEVO',%s,%s,%s)""",
                    (
                        ids[clave],
                        AMBITO_042,
                        PNIDS_042[clave],
                        clave == "N0",
                        f"Número {clave}",
                        VISIBLES_042[clave],
                    ),
                )
                con.execute(CALENDARIO_ABIERTO, (ids[clave],))
                for nombre_p, n in plantillas_bot.items():
                    con.execute(
                        """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
                        variables,fuente,valid_until) VALUES(%s,%s,%s,%s,'es','APROBADA','TRAMITE',%s,'ensayo',
                        now()+interval '60 days')""",
                        (nuevo_id(), AMBITO_042, ids[clave], nombre_p, [str(i) for i in range(1, n + 1)]),
                    )
        app = crear_app(settings, store)
        servidor = uvicorn.Server(uvicorn.Config(app, host="127.0.0.1", port=puerto_bot, log_level="warning"))
        threading.Thread(target=servidor.run, daemon=True).start()
        assert esperar(lambda: responde(base_bot + "/health/live"), 20), "API del bot no inició"
        assert aprovisionar(store, settings), "no quedó lista la consola del equipo"
        api = httpx.Client(base_url=base_bot, timeout=30)

        permisos = [
            {
                "token_sha256": hashlib.sha256(TOKEN_042.encode()).hexdigest(),
                "ambito": AMBITO_042,
                "cuentas": [str(i) for i in ids.values()],
                "eventos": "*",
                "scopes": [
                    "crm:knowledge:read", "crm:identity", "crm:operations", "crm:operations:read", "crm:records:read",
                    "crm:attendance:read", "crm:tickets:read", "crm:capture", "crm:capture:read", "crm:material:read",
                    "crm:agenda:write", "crm:agente:write",
                ],
            }
        ]  # fmt: skip
        numeros_envio = [
            {"phone_number_id": PNIDS_042[k], "account_id": str(ids[k]), "fase": "NUEVO"} for k in PNIDS_042
        ]
        extra = [
            "--renaser.gestion-eventos=true",
            f"--renaser.meta.phone-number-id={PNIDS_042['N0']}",
            "--renaser.conversacion.envios.habilitado=true",
            f"--renaser.conversacion.envios.ambito={AMBITO_042}",
            "--renaser.conversacion.envios.numeros=" + json.dumps(numeros_envio),
            f"--renaser.conversacion.envios.base-url={base_bot}",
            f"--renaser.conversacion.envios.token={TOKEN_CONSOLA_042}",
            "--renaser.conversacion.envios.permitir-http-local=true",
            f"--renaser.campanas.api-base=https://127.0.0.1:{puerto}",
            "--renaser.archivos.secreto=secreto-de-ensayo-de-enlaces",
            "--renaser.pagos.pasarela-confirma=true",
        ]
        args = argumentos_crm(puerto, salida, permisos, envio_ms=400, inbox_ms=400, extra=extra)
        with (salida / "java-042.log").open("w") as log:
            proceso = subprocess.Popen(
                args, cwd=ROOT, stdout=log, stderr=subprocess.STDOUT,
                env={"PATH": os.environ.get("PATH", "/usr/bin:/bin"), "LANG": "C.UTF-8", "TZ": "America/Lima"},
            )  # fmt: skip

            def crm_listo():
                if proceso.poll() is not None:
                    raise RuntimeError("Java de cierre terminó antes de estar listo")
                return responde(base + "/actuator/health")

            assert esperar(crm_listo, 120, 0.4), "Java de cierre no inició"
            activar = httpx.post(
                base + "/api/admin/cobros/cuentas",
                json={
                    "proveedor": "SIMULADOR",
                    "alias": "Cuenta de ensayo",
                    "referenciaCredenciales": SECRETO_SIMULADOR,
                },
            )
            assert activar.status_code in (201, 409), activar.text

            def admin(metodo, ruta, **kw):
                cab = {"Idempotency-Key": str(nuevo_id())} if metodo != "get" else {}
                cab.update(kw.pop("headers", {}))
                return httpx.request(
                    metodo.upper(), base + "/api/admin/" + ruta, headers=cab, timeout=60, **kw
                )

            def en_crm(sentencia, *params):
                with psycopg.connect(DB) as con:
                    return con.execute(sentencia, params).fetchall()

            def bot_sql(sentencia, *params):
                with store.conexion() as con:
                    return con.execute(sentencia, params).fetchall()

            # ------------------------------------------------------------------ Montaje
            creada = admin(
                "post", "marcas", json={"nombre": f"Marca 042 {sufijo}", "voz": "Cercana y clara."}
            )
            assert creada.status_code == 201, creada.text
            marca = creada.json()["id"]
            marcas.append(marca)
            r = httpx.put(
                base + f"/api/admin/cuentas-meta/whatsapp/{ids['N0']}/marca", json={"marcaId": marca}
            )
            assert r.status_code == 204, (r.status_code, r.text)

            fecha = (datetime.now() + timedelta(days=4)).date().isoformat()
            catalogo = {p["tipo"]: p for p in admin("get", "playbooks").json()}
            ev, camp, cod = {}, {}, {}
            for k, tipo, nombre, condiciones in (
                ("g", "EVENTO_GRATUITO", "Masterclass gratuita 042", {}),
                ("p", "EVENTO_PAGADO", "Masterclass VIP 042", {"precio": 30, "modoCobro": "CRM"}),
            ):
                r = admin(
                    "post", "altas",
                    json={
                        "evento": {"nombre": f"{nombre} {sufijo}", "quienDirige": "Ana Torres", "marcaId": marca},
                        "copiarDe": catalogo[tipo]["modeloId"],
                        "prepararConIA": False,
                        "campana": {
                            "dias": [{"fecha": fecha, "inicio": "18:00", "fin": "21:00"}],
                            "ciudad": "Lima", "sede": "Hotel de ensayo", "direccion": "Av. Ejército 101",
                            "cupos": 80, "modalidad": "VIRTUAL", "enlaceVirtual": ENLACE_CITA, **condiciones,
                        },
                    },
                )  # fmt: skip
                assert r.status_code == 201, r.text
                campanas.append(r.json()["campanaId"])
                ev[k], camp[k] = r.json()["eventoId"], r.json()["campanaId"]
                en_crm(
                    "UPDATE crm.evento SET publicado=true, inscripcion_whatsapp=true WHERE id=%s RETURNING id",
                    ev[k],
                )
                cod[k] = admin("get", f"campanas/{camp[k]}").json()["codigo"]
                admin("post", f"campanas/{camp[k]}/recorrido/publicaciones", json={"motivo": "ensayo 042"})

            grupo = admin(
                "post",
                "grupos-whatsapp",
                json={
                    "nombre": f"Grupo VIP {sufijo}",
                    "enlace": ENLACE_VIP_042 + sufijo,
                    "ciudades": [],
                    "fueraDelPeru": False,
                },
            )
            assert grupo.status_code == 201, grupo.text
            asignado = httpx.put(
                base + f"/api/admin/campanas/{camp['p']}/grupo-whatsapp",
                json={"grupoWhatsappId": grupo.json()["id"]},
            )
            assert asignado.status_code in (200, 204), asignado.text

            with psycopg.connect(DB) as con:
                for nombre_p in PLANTILLAS_040.values():
                    con.execute(
                        """INSERT INTO crm.plantilla_whatsapp(id,nombre,idioma,categoria,estado,cuerpo,origen,
                        creado_por,creado_en,actualizado_en) VALUES(%s,%s,'es','UTILITY','APROBADA',%s,'META',
                        'ensayo',now(),now())
                        ON CONFLICT (cuenta_clave, nombre, idioma) DO UPDATE SET estado='APROBADA'""",
                        (nuevo_id(), nombre_p, "Hola {{1}}, tu cita es el {{2}} con {{3}} ({{4}})."),
                    )

            regla = admin(
                "put", f"marcas/{marca}/escalamiento",
                json={"activo": True, "minutosSiguiente": 5, "minutosJefe": 15, "responsables": RESPONSABLES_042},
            )  # fmt: skip
            assert regla.status_code == 200, regla.text

            canal = CanalQueAnota()
            envios = Despachador(store, canal)
            marcas_de_tiempo = {}

            def firmado(telefono_, clave, mensaje, id_fijo=None):
                sello = (
                    marcas_de_tiempo.setdefault(id_fijo, str(int(ahora().timestamp())))
                    if id_fijo
                    else str(int(ahora().timestamp()))
                )
                valor = {
                    "metadata": {"phone_number_id": PNIDS_042[clave]},
                    "messages": [{"id": id_fijo or "wamid.042." + str(nuevo_id()), "from": telefono_, "timestamp": sello, **mensaje}],
                    "contacts": [{"profile": {"name": "Ana Torres"}, "wa_id": telefono_}],
                }  # fmt: skip
                raw = json.dumps(
                    {
                        "object": "whatsapp_business_account",
                        "entry": [{"changes": [{"field": "messages", "value": valor}]}],
                    }
                ).encode()
                firma = (
                    "sha256="
                    + hmac.new(
                        settings.meta_app_secret.get_secret_value().encode(), raw, hashlib.sha256
                    ).hexdigest()
                )
                r = api.post("/webhooks/whatsapp", content=raw, headers={"X-Hub-Signature-256": firma})
                assert r.status_code == 200, r.text

            def decir(telefono_, clave, texto):
                firmado(telefono_, clave, {"type": "text", "text": {"body": texto}})

            def tocar_fila(telefono_, clave, fila_id):
                firmado(
                    telefono_,
                    clave,
                    {
                        "type": "interactive",
                        "interactive": {"type": "list_reply", "list_reply": {"id": fila_id, "title": "x"}},
                    },
                )

            def salidas_a(telefono_, desde=0):
                return [s["contenido"] for s in canal.salidas[desde:] if s["interlocutor"] == telefono_]

            def filas_de(contenido):
                return [o["id"] for o in (contenido.get("rows") or [])]

            def conversacion_de(telefono_):
                return bot_sql(
                    """SELECT c.id FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
                    WHERE i.interlocutor=%s ORDER BY c.created_at DESC LIMIT 1""",
                    telefono_,
                )[0]["id"]

            async with ClienteCRM(
                base, SecretStr(TOKEN_042), frozenset(ids.values()), permitir_http_local=True
            ) as crm:
                herramientas = HerramientasNegocio(store, crm)
                turnos = Turnos(store, Coordinador(settings), herramientas)
                atribuciones = Atribuciones(store, crm)
                conocimiento = ConocimientoCRM(store, crm, [ids["N0"]])
                avisos = Pagos(store, crm)

                async def correr():
                    for _ in range(40):
                        ocupado = await turnos.una_vez()
                        ocupado = await atribuciones.una_vez() or ocupado
                        ocupado = await herramientas.una_vez() or ocupado
                        ocupado = await asyncio.to_thread(herramientas.notificar_una_vez) or ocupado
                        avisos.vistos.clear()
                        ocupado = bool(await avisos.avisar_pagados()) or ocupado
                        ocupado = bool(await asyncio.to_thread(avisos.entregar_accesos)) or ocupado
                        while envios.una_vez():
                            ocupado = True
                        if not ocupado:
                            break

                async def sincronizar():
                    conocimiento.proxima = 0.0
                    await conocimiento.una_vez()

                async def escribir(telefono_, texto):
                    antes = len(canal.salidas)
                    decir(telefono_, "N0", texto)
                    await correr()
                    return salidas_a(telefono_, antes)

                async def elegir(telefono_, fila_id):
                    antes = len(canal.salidas)
                    tocar_fila(telefono_, "N0", fila_id)
                    await correr()
                    return salidas_a(telefono_, antes)

                async def entrar(k):
                    t = telefono()
                    await escribir(t, f"Hola, quiero info (c:{cod[k]})")
                    return t

                def textos(contenidos):
                    return " | ".join(texto_de(c) for c in contenidos)

                def captura_de(registro):
                    filas = bot_sql(
                        "SELECT id,estado,campana_id FROM pago_captura_revision WHERE registro_id=%s ORDER BY creada_en DESC",
                        registro,
                    )
                    return filas[0] if filas else None

                def menu_mostrado(telefono_, registro, campana):
                    with store.conexion() as con:
                        menu = pagos_metodos.menu(
                            registro, campana, ["YAPE", "CIP", "TARJETA"], "", "30.00", "PEN"
                        )
                        pagos_metodos.anotar_menu(con, conversacion_de(telefono_), registro, campana, menu)

                def mandar_captura(telefono_, numero):
                    store.ingresar([
                        Entrada(
                            cuenta_externa=PNIDS_042["N0"], provider_message_id=f"wamid.captura.042.{telefono_}.{numero}",
                            remitente=telefono_, tipo="image", texto="", timestamp=ahora().replace(microsecond=0),
                            contenido={"type": "image", "image": {"id": "1001", "mime_type": "image/jpeg"}},
                        )
                    ])  # fmt: skip

                def cupos_ocupados(k):
                    return en_crm(
                        "SELECT count(*) FROM crm.cupo WHERE campana_id=%s AND estado IN ('RESERVADO','OCUPADO')",
                        camp[k],
                    )[0][0]

                await sincronizar()

                # ---------------------------------------------------------------- C0: lo publicado coincide con lo que lee el bot
                from renaser_conversacion.infraestructura.responsables import ResponsablesPublicados

                with store.conexion() as con:
                    cuenta_fila = con.execute(
                        "SELECT * FROM cuenta_canal WHERE id=%s", (ids["N0"],)
                    ).fetchone()
                    marca_publicada = ResponsablesPublicados.marca_de(con, cuenta_fila)
                esc = ResponsablesPublicados.de(marca_publicada, ids["N0"])
                verificar(
                    "C0 facts.escalamiento: lo que publica el CRM lo lee el bot (regla activa, 5 y 15 min, tres responsables en orden, JEFE al final y silencio)",
                    esc is not None
                    and esc.regla.activo
                    and (esc.regla.minutos_siguiente, esc.regla.minutos_jefe) == (5, 15)
                    and [r.nombre for r in esc.responsables] == ["Ana Equipo", "Beto Equipo", "Kelin Merma"]
                    and [r.rol for r in esc.responsables] == ["RESPONSABLE", "RESPONSABLE", "JEFE"]
                    and (esc.responsables[0].silencio_desde, esc.responsables[0].silencio_hasta)
                    == ("03:00", "03:01"),
                    publicado=(marca_publicada or {}).get("escalamiento"),
                )

                alertas = Alertas(store)
                pases_por = {}
                for k, etiqueta in (("g", "gratuito"), ("p", "de pago")):
                    # ------------------------------------------------------------ C1 (R19): el pase, con 3 líneas y su motivo
                    t = await entrar(k)
                    antes_p = len(canal.salidas)
                    firmado(
                        t,
                        "N0",
                        {
                            "type": "interactive",
                            "interactive": {
                                "type": "button_reply",
                                "button_reply": {"id": "menu:persona", "title": "🙋 Una persona"},
                            },
                        },
                    )
                    await correr()
                    sal = salidas_a(t, antes_p)
                    conv = conversacion_de(t)
                    pase_bot = api.get(
                        f"/v1/conversaciones/{conv}/pase",
                        headers={"Authorization": f"Bearer {TOKEN_CONSOLA_042}"},
                    )
                    por_crm = httpx.get(base + f"/api/bandeja/conversaciones/{conv}/pase", timeout=30)
                    cuerpo = pase_bot.json() if pase_bot.status_code == 200 else {}
                    lineas = cuerpo.get("resumen") or []
                    pases_por[k] = (t, conv)
                    verificar(
                        f"R19 evento {etiqueta}: el pase tiene un resumen de 3 líneas (hasta 140, sin teléfono) y su motivo; la consola lo ve por el proxy de la bandeja",
                        pase_bot.status_code == 200
                        and len(lineas) == 3
                        and all(len(x) <= 140 for x in lineas)
                        and bool(cuerpo.get("motivo"))
                        and not any(t in x for x in lineas)
                        and por_crm.status_code == 200
                        and por_crm.json() == cuerpo
                        and atencion_de(bot_sql, t) == "PENDIENTE_HUMANO",
                        pase=cuerpo,
                        proxy=por_crm.status_code,
                        salida=textos(sal),
                    )

                # ---------------------------------------------------------------- C2 (R20): alertas escalonadas con el reloj movido en la base
                t_g, conv_g = pases_por["g"]
                pase_id = bot_sql(
                    "SELECT id FROM pase_humano WHERE conversacion_id=%s AND estado='ABIERTO'", conv_g
                )[0]["id"]

                def alertas_del_pase():
                    return [
                        (a["nivel"], a["responsable_nombre"], a["estado"], a["destino"])
                        for a in bot_sql("SELECT * FROM alerta_pase WHERE pase_id=%s ORDER BY nivel", pase_id)
                    ]

                def enviadas(filas):
                    return [f for f in filas if f[2] == "ENVIADA"]

                def mover_reloj(minutos):
                    bot_sql(
                        "UPDATE pase_humano SET abierto_en=abierto_en-(%s * interval '1 minute') WHERE id=%s RETURNING id",
                        minutos,
                        pase_id,
                    )

                # Solo este pase queda abierto para esta comprobación: el del evento de pago se atiende para que no mezcle alertas.
                bot_sql(
                    "UPDATE pase_humano SET estado='ATENDIDO' WHERE conversacion_id=%s AND estado='ABIERTO' RETURNING id",
                    pases_por["p"][1],
                )
                alertas.una_vez()
                a1 = alertas_del_pase()
                mover_reloj(5)
                alertas.una_vez()
                a2 = alertas_del_pase()
                mover_reloj(15)
                alertas.una_vez()
                a3 = alertas_del_pase()
                alertas.una_vez()
                a4 = alertas_del_pase()
                verificar(
                    "R20 pase sin atender: la alerta 1 sale al abrirse (a Ana), la 2 a los 5 min (a Beto) y la 3 a los 15 min al JEFE (Kelin), una vez cada una",
                    enviadas(a1) == [(1, "Ana Equipo", "ENVIADA", "51999000001")]
                    and [x[:3] for x in enviadas(a2)] == [(1, "Ana Equipo", "ENVIADA"), (2, "Beto Equipo", "ENVIADA")]
                    and enviadas(a3)[2:] == [(3, "Kelin Merma", "ENVIADA", "51999000003")]
                    and len(enviadas(a3)) == 3
                    and a4 == a3,
                    uno=a1, dos=a2, tres=a3,
                )  # fmt: skip

                # ---------------------------------------------------------------- C3 (R21): pagar la VIP
                ocupados_antes = cupos_ocupados("p")
                tp = await entrar("p")
                r_ = await inscribir_completo(
                    crm,
                    ids["N0"],
                    UUID(ev["p"]),
                    UUID(admin("get", f"eventos/{ev['p']}").json()["dias"][0]["id"]),
                    tp,
                    "Paco Pago",
                )
                registro_p, codigo_p = r_[1], r_[2].instruccion_pago.codigo
                menu_mostrado(tp, registro_p, UUID(camp["p"]))
                reservado = cupos_ocupados("p")
                antes = len(canal.salidas)
                pagado = pagar(base, codigo_p)
                await correr()
                salio = textos(salidas_a(tp, antes))
                verificar(
                    "R21 evento de pago: pagar la VIP en pruebas baja el cupo en 1 (de uno reservado a uno ocupado, sin contar dos veces), manda la entrada una sola vez y el grupo VIP",
                    pagado.text == "PROCESADO"
                    and ocupados_antes == 0
                    and reservado == 1
                    and cupos_ocupados("p") == 1
                    and en_crm("SELECT count(*) FROM crm.cupo WHERE campana_id=%s AND estado='OCUPADO'", camp["p"])[0][0] == 1
                    and entradas_de(registro_p) == 1
                    and "llegó con éxito" in textos(canal_a(canal, tp))
                    and ENLACE_VIP_042 + sufijo in salio
                    and sum(ENLACE_VIP_042 + sufijo in texto_de(c) for c in canal_a(canal, tp)) == 1,
                    ocupados_antes=ocupados_antes, reservado=reservado, salio=salio, todo=textos(canal_a(canal, tp)),
                    envios=[
                        dict(f)
                        for f in bot_sql(
                            "SELECT idempotency_key,estado,expected_revision,motivo FROM envio WHERE conversacion_id=%s ORDER BY created_at",
                            conversacion_de(tp),
                        )
                    ],
                )  # fmt: skip
                tg = await entrar("g")
                rg = await inscribir_completo(
                    crm,
                    ids["N0"],
                    UUID(ev["g"]),
                    UUID(admin("get", f"eventos/{ev['g']}").json()["dias"][0]["id"]),
                    tg,
                    "Gina Gratis",
                )
                await correr()
                verificar(
                    "R21 evento gratuito: se inscribe y recibe su entrada, pero no hay oferta ni acceso VIP ni grupo automático",
                    entradas_de(rg[1]) == 1
                    and not any(ENLACE_VIP_042 + sufijo in texto_de(c) for c in canal_a(canal, tg)),
                    mensajes=textos(canal_a(canal, tg)),
                )

                # ---------------------------------------------------------------- C4 (R22): validar con la pasarela, anular, sin cupo
                async def persona_con_captura(nombre, pagada_en_pasarela):
                    tel = await entrar("p")
                    ins = await inscribir_completo(
                        crm,
                        ids["N0"],
                        UUID(ev["p"]),
                        UUID(admin("get", f"eventos/{ev['p']}").json()["dias"][0]["id"]),
                        tel,
                        nombre,
                    )
                    menu_mostrado(tel, ins[1], UUID(camp["p"]))
                    if pagada_en_pasarela:
                        assert (
                            pagar(base, ins[2].instruccion_pago.codigo, {"conAviso": False}).status_code
                            == 200
                        )
                    mandar_captura(tel, 1)
                    await correr()
                    return tel, ins[1], captura_de(ins[1])

                def validar(captura_id, operador="Lucia"):
                    return httpx.post(
                        base + f"/api/admin/pagos/capturas/{captura_id}/validar",
                        headers={"Idempotency-Key": str(nuevo_id()), "X-Operador": operador},
                        timeout=60,
                    )

                # a) la pasarela confirma el pago: se aplica, queda Confirmado con insignia VIP y llega el grupo
                tv, rv, cap_v = await persona_con_captura("Vera Valida", True)
                lista = admin("get", "pagos/por-validar").json()["items"]
                antes = len(canal.salidas)
                ok = validar(cap_v["id"])
                await correr()
                ficha = admin("get", f"contactos/{contacto_id_040(tv)}")
                verificar(
                    "R22 validar la captura (pasarela con pago): la orden queda PAGADA, hay entrada, llega el grupo VIP, la etapa es Confirmado y la ficha trae la insignia VIP",
                    cap_v is not None
                    and any(i["id"] == str(cap_v["id"]) for i in lista)
                    and ok.status_code == 200
                    and orden_de(rv)[1] == "PAGADA"
                    and entradas_de(rv) == 1
                    and en_crm("SELECT estado FROM crm.asistente WHERE id=%s", rv)[0][0] == "CONFIRMADO"
                    and ficha.status_code == 200
                    and ficha.json().get("vip") is True
                    and captura_de(rv)["estado"] == "VALIDADA"
                    and ENLACE_VIP_042 + sufijo in textos(salidas_a(tv, antes)),
                    validar=ok.text[:200], etapa_asistente=en_crm("SELECT estado FROM crm.asistente WHERE id=%s", rv)[0][0], salida=textos(salidas_a(tv, antes)),
                )  # fmt: skip

                # b) la pasarela no tiene el pago: la orden se anula, el cupo se libera y se le pide otra captura
                ocupados_b0 = cupos_ocupados("p")
                tn, rn, cap_n = await persona_con_captura("Nora Noexiste", False)
                ocupados_b1 = cupos_ocupados("p")
                antes = len(canal.salidas)
                no_pago = validar(cap_n["id"])
                await correr()
                verificar(
                    "R22 la pasarela no confirma el pago: la orden se anula, el cupo se libera (ocupados vuelven a lo de antes), no hay entrada y la persona recibe el texto de captura rechazada",
                    no_pago.status_code == 409
                    and no_pago.json().get("code") == "pasarela_sin_pago"
                    and orden_de(rn)[1] == "ANULADA"
                    and ocupados_b1 == ocupados_b0 + 1
                    and cupos_ocupados("p") == ocupados_b0
                    and entradas_de(rn) == 0
                    and captura_de(rn)["estado"] == "RECHAZADA"
                    and "No pudimos validar tu captura" in textos(salidas_a(tn, antes)),
                    validar=no_pago.text[:200], salida=textos(salidas_a(tn, antes)),
                )  # fmt: skip

                # c) pagó pero ya no hay cupo: se devuelve y la captura queda SIN_CUPO con su texto
                ts, rs, cap_s = await persona_con_captura("Sara Sincupo", True)
                en_crm("UPDATE crm.cupo SET estado='LIBERADO' WHERE asistente_id=%s RETURNING id", rs)
                otros = cupos_ocupados("p")
                en_crm("UPDATE crm.campana SET cupos=%s WHERE id=%s RETURNING id", otros, camp["p"])
                antes = len(canal.salidas)
                sin_cupo = validar(cap_s["id"])
                await correr()
                en_crm("UPDATE crm.campana SET cupos=80 WHERE id=%s RETURNING id", camp["p"])
                verificar(
                    "R22 sin cupo: validar responde sin_cupo, el pago se devuelve (REEMBOLSADA), no hay entrada, la captura queda SIN_CUPO y la persona recibe el texto de sin cupo",
                    sin_cupo.status_code == 409
                    and sin_cupo.json().get("code") == "sin_cupo"
                    and orden_de(rs)[1] == "REEMBOLSADA"
                    and entradas_de(rs) == 0
                    and captura_de(rs)["estado"] == "SIN_CUPO"
                    and "ya no quedan cupos" in textos(salidas_a(ts, antes)),
                    validar=sin_cupo.text[:200], captura=dict(captura_de(rs)), salida=textos(salidas_a(ts, antes)),
                )  # fmt: skip

                # d) evento gratuito: quien manda una imagen no tiene nada que validar
                mandar_captura(tg, 9)
                await correr()
                verificar(
                    "R22 evento gratuito: una imagen no deja ninguna captura por validar (no hay pago pendiente)",
                    captura_de(rg[1]) is None
                    and not bot_sql(
                        "SELECT 1 FROM pago_captura_revision WHERE estado='PENDIENTE' AND registro_id=%s",
                        rg[1],
                    ),
                )

                # ---------------------------------------------------------------- C5 (R23): la agenda de Kelin
                def cuerpo_agenda():
                    return {
                        "nombre": f"Asesoría Kelin {sufijo}", "responsable": "Kelin Merma", "duracionMin": 30,
                        "enlaceVideollamada": ENLACE_CITA, "cuentaId": str(ids["N0"]), "zona": "America/Lima",
                        "anticipacionHoras": 48, "diasAdelante": 14, "avisoLargoMin": 1440, "avisoCortoMin": 60,
                        "textoPreparacion": "Ten a la mano tu consulta.", "preparacionMinAntes": None,
                        "frases": ["quiero una cita", "agendar asesoría"], "plantillas": PLANTILLAS_040,
                        "textos": {
                            "CONFIRMACION": "{nombre}, tu cita es el {fecha} con {responsable}. Enlace: {enlace}",
                            "REAGENDAR": "{nombre}, no pudimos vernos. Elige otro horario.",
                        },
                        "eventoId": ev["g"],
                    }  # fmt: skip

                crear = admin("post", f"marcas/{marca}/agendas", json=cuerpo_agenda())
                assert crear.status_code == 201, crear.text
                agenda = crear.json()["id"]
                agendas.append(agenda)
                assert admin("put", f"agendas/{agenda}/horarios", json=tramos_040()).status_code in (200, 204)
                act = admin("post", f"agendas/{agenda}/activar")
                assert act.status_code in (200, 204), act.text
                await sincronizar()
                agendadas = {}
                for k in ("g", "p"):
                    ta = await entrar(k)
                    lista_h = await escribir(ta, "quiero una cita")
                    horarios = [f for c in lista_h for f in filas_de(c) if f.startswith(f"cita:{agenda}:")]
                    conf = await elegir(ta, horarios[0]) if horarios else []
                    citas = en_crm(
                        "SELECT estado, origen, inicio FROM crm.cita WHERE telefono_normalizado=%s", "+" + ta
                    )
                    agendadas[k] = (horarios, citas, conf)
                inicios = [str(v[1][0][2]) for v in agendadas.values() if v[1]]
                verificar(
                    "R23 un asistente elige un horario en la agenda de Kelin y queda agendado (gratuito y de pago); el mismo horario no se agenda dos veces",
                    all(
                        len(h) >= 1 and len(c) == 1 and c[0][0] == "AGENDADA" and c[0][1] == "BOT" and any("quedó agendada" in str(x.get("body", "")) for x in conf)
                        for h, c, conf in agendadas.values()
                    )
                    and len(set(inicios)) == len(inicios)
                    and en_crm("SELECT count(*) FROM crm.cita WHERE agenda_id=%s AND estado='AGENDADA'", agenda)[0][0] == 2,
                    horarios={k: v[0][:2] for k, v in agendadas.items()},
                    confirmacion={k: textos(v[2]) for k, v in agendadas.items()},
                )  # fmt: skip
        api.close()
        return resultados
    except Exception:
        import traceback

        resultados.append({"caso": "ERROR", "estado": "FALLIDO", "detalle": traceback.format_exc()})
        return resultados
    finally:
        for aid in agendas:
            try:
                httpx.post(base + f"/api/admin/agendas/{aid}/archivar", timeout=10)
            except httpx.HTTPError:
                pass
        for cid in campanas:
            try:
                httpx.post(base + f"/api/admin/campanas/{cid}/archivar", timeout=10)
            except httpx.HTTPError:
                pass
        for mid in marcas:
            try:
                httpx.post(base + f"/api/admin/marcas/{mid}/archivar", timeout=10)
            except httpx.HTTPError:
                pass
        if servidor:
            servidor.should_exit = True
        if proceso and proceso.poll() is None:
            proceso.terminate()
            try:
                proceso.wait(timeout=10)
            except subprocess.TimeoutExpired:
                proceso.kill()
                proceso.wait(timeout=5)
        store.cerrar()
        with psycopg.connect(BOT_DB, autocommit=True) as con:
            con.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(settings.database_schema)))


AMBITO_043 = "renaser-043-coach-ficticio"
TOKEN_043 = "credencial-ficticia-043-coach-http"
TOKEN_CONSOLA_043 = "consola-ficticia-043-coach-http"
PNIDS_043 = {"N0": "88431"}
VISIBLES_043 = {"N0": "51928443001"}
PERSONAS_AB_043 = 30  # por campaña: con un reparto 50/50 por hash, cada variante queda lejos de 0 y de 30
FLUJO_AB_043 = "ab_gracias_043"
VARIANTES_AB_043 = [
    "{nombre}, gracias por escribirnos. ¿Te reservo un lugar?",
    "Hola {nombre}, ¿te cuento cómo es la sesión?",
]
INSTRUCCIONES_043 = "Eres la asesora de ventas de la marca. Responde con calidez y en pocas líneas."


def flujo_ab_043():
    """Un flujo por frase de entrada con una espera y un texto con «medir A/B»: el paso A/B es el índice 1 del flujo."""
    return {
        "id": FLUJO_AB_043,
        "nombre": "Gracias A/B",
        "activo": True,
        "disparador": {"tipo": "FRASE_ENTRADA"},
        "pasos": [
            {"tipo": "ESPERAR", "minutos": 15},
            {"tipo": "ENVIAR_TEXTO", "variantes": VARIANTES_AB_043, "ab": True},
        ],
    }


async def probar_coach(salida):
    """Sprint 4 (spec 043, R24 a R28), de punta a punta, en evento gratuito y de pago.

    Un bot real (API en un hilo, canal falso, coach en modo `falso`: sin gastar cuota) y un CRM real (el JAR, con el
    coach habilitado y el redactor del informe falso). Primero el coach APAGADO: nada cambia. R24: una conversación
    cerrada se califica y el puntaje llega al panel por el proxy de la bandeja. R25: un flujo con dos variantes reparte
    50/50, el bot avisa cada envío al CRM y, pasadas 48 h, cuenta cuántos avanzaron por variante. R26: el informe trae
    3 cambios y aprobar uno crea una versión nueva de las instrucciones. R27: revertir devuelve al bot las instrucciones
    de antes. R28: el tablero coincide con un conteo manual y el costo por venta es gasto ÷ ventas.

    Límites: sin Meta real ni modelo real; la medición de las 48 h se adelanta moviendo `enviado_en` en el CRM; las
    ventas del tablero se siembran como etapa Cliente (la unión con órdenes pagadas la prueba TableroIT).
    """
    from renaser_conversacion.dominio.flujos_recorrido import FlujosRecorrido
    from renaser_conversacion.infraestructura.coach_modelo import CoachFalso
    from renaser_conversacion.infraestructura.responsables import ResponsablesPublicados
    from renaser_conversacion.workers.coach import Coach
    from renaser_conversacion.workers.experimentos import Experimentos

    sufijo = str(secrets.randbelow(10**5)).zfill(5)
    contador = {"n": 0}

    def telefono():
        contador["n"] += 1
        return f"519{sufijo}{contador['n']:03d}"

    ids = {"N0": nuevo_id()}
    puerto_bot, puerto = puerto_libre("E2E_PUERTO_BOT"), puerto_libre("E2E_PUERTO_CRM")
    base_bot, base = f"http://127.0.0.1:{puerto_bot}", f"http://127.0.0.1:{puerto}"
    settings = Settings(
        _env_file=None,
        environment="test",
        database_url=SecretStr(BOT_DB),
        database_schema="http_043_" + nuevo_id().hex,
        burst_seconds=0,
        channel_mode="fake",
        crm_base_url=base,
        crm_token=SecretStr(TOKEN_043),
        crm_cuentas=frozenset(ids.values()),
        crm_permitir_http_local=True,
        consola_token=SecretStr(TOKEN_CONSOLA_043),
        clave_tokens=SecretStr(base64.b64encode(os.urandom(32)).decode()),
        coach_modo="falso",
    )
    aplicar(settings)
    store = Almacen(settings)
    store.abrir()
    servidor, proceso, resultados, campanas, marcas = None, None, [], [], []

    def verificar(caso, condicion, **detalle):
        resultados.append({"caso": caso, "estado": "APROBADO" if condicion else "FALLIDO", **detalle})
        return condicion

    try:
        with store.conexion() as con:
            con.execute(
                """INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase,principal,nombre,numero_visible)
                VALUES(%s,%s,%s,'NUEVO',true,'Número N0',%s)""",
                (ids["N0"], AMBITO_043, PNIDS_043["N0"], VISIBLES_043["N0"]),
            )
            con.execute(CALENDARIO_ABIERTO, (ids["N0"],))
        app = crear_app(settings, store)
        servidor = uvicorn.Server(uvicorn.Config(app, host="127.0.0.1", port=puerto_bot, log_level="warning"))
        threading.Thread(target=servidor.run, daemon=True).start()
        assert esperar(lambda: responde(base_bot + "/health/live"), 20), "API del bot no inició"
        assert aprovisionar(store, settings), "no quedó lista la consola del equipo"
        api = httpx.Client(base_url=base_bot, timeout=30)
        consola = {"Authorization": f"Bearer {TOKEN_CONSOLA_043}"}

        permisos = [
            {
                "token_sha256": hashlib.sha256(TOKEN_043.encode()).hexdigest(),
                "ambito": AMBITO_043,
                "cuentas": [str(i) for i in ids.values()],
                "eventos": "*",
                "scopes": [
                    "crm:knowledge:read", "crm:identity", "crm:operations", "crm:operations:read", "crm:records:read",
                    "crm:attendance:read", "crm:tickets:read", "crm:capture", "crm:capture:read", "crm:material:read",
                    "crm:agenda:write", "crm:agente:write",
                ],
            }
        ]  # fmt: skip
        numeros_envio = [{"phone_number_id": PNIDS_043["N0"], "account_id": str(ids["N0"]), "fase": "NUEVO"}]
        extra = [
            "--renaser.gestion-eventos=true",
            f"--renaser.meta.phone-number-id={PNIDS_043['N0']}",
            "--renaser.conversacion.envios.habilitado=true",
            f"--renaser.conversacion.envios.ambito={AMBITO_043}",
            "--renaser.conversacion.envios.numeros=" + json.dumps(numeros_envio),
            f"--renaser.conversacion.envios.base-url={base_bot}",
            f"--renaser.conversacion.envios.token={TOKEN_CONSOLA_043}",
            "--renaser.conversacion.envios.permitir-http-local=true",
            f"--renaser.campanas.api-base=https://127.0.0.1:{puerto}",
            "--renaser.archivos.secreto=secreto-de-ensayo-de-enlaces",
            # El coach del CRM: habilitado, el informe se programa cada minuto y la medición de las 48 h corre cada minuto.
            "--renaser.coach.habilitado=true",
            "--renaser.coach.cron-informe=0 * * * * *",
            "--renaser.coach.intervalo=2s",
            "--renaser.experimentos.cron-medicion=0 * * * * *",
        ]
        args = argumentos_crm(puerto, salida, permisos, envio_ms=400, inbox_ms=400, extra=extra)
        with (salida / "java-043.log").open("w") as log:
            proceso = subprocess.Popen(
                args, cwd=ROOT, stdout=log, stderr=subprocess.STDOUT,
                env={"PATH": os.environ.get("PATH", "/usr/bin:/bin"), "LANG": "C.UTF-8", "TZ": "America/Lima"},
            )  # fmt: skip

            def crm_listo():
                if proceso.poll() is not None:
                    raise RuntimeError("Java del coach terminó antes de estar listo")
                return responde(base + "/actuator/health")

            assert esperar(crm_listo, 120, 0.4), "Java del coach no inició"

            def admin(metodo, ruta, **kw):
                cab = {"Idempotency-Key": str(nuevo_id())} if metodo != "get" else {}
                cab.update(kw.pop("headers", {}))
                return httpx.request(
                    metodo.upper(), base + "/api/admin/" + ruta, headers=cab, timeout=60, **kw
                )

            def en_crm(sentencia, *params):
                with psycopg.connect(DB) as con:
                    return con.execute(sentencia, params).fetchall()

            def en_crm_escribe(sentencia, *params):
                with psycopg.connect(DB, autocommit=True) as con:
                    con.execute(sentencia, params)

            def bot_sql(sentencia, *params):
                with store.conexion() as con:
                    return con.execute(sentencia, params).fetchall()

            # ------------------------------------------------------------------ Montaje: una marca, dos eventos (gratuito y de pago)
            creada = admin(
                "post", "marcas", json={"nombre": f"Marca 043 {sufijo}", "voz": "Cercana y clara."}
            )
            assert creada.status_code == 201, creada.text
            marca = creada.json()["id"]
            marcas.append(marca)
            r = httpx.put(
                base + f"/api/admin/cuentas-meta/whatsapp/{ids['N0']}/marca", json={"marcaId": marca}
            )
            assert r.status_code == 204, (r.status_code, r.text)
            admin(
                "put",
                f"marcas/{marca}/escalamiento",
                json={"activo": False, "minutosSiguiente": 5, "minutosJefe": 15, "responsables": []},
            )

            fecha = (datetime.now() + timedelta(days=4)).date().isoformat()
            catalogo = {p["tipo"]: p for p in admin("get", "playbooks").json()}
            ev, camp, cod = {}, {}, {}
            for k, tipo, nombre, condiciones in (
                ("g", "EVENTO_GRATUITO", "Masterclass gratuita 043", {}),
                ("p", "EVENTO_PAGADO", "Masterclass VIP 043", {"precio": 30, "modoCobro": "CRM"}),
            ):
                r = admin(
                    "post", "altas",
                    json={
                        "evento": {"nombre": f"{nombre} {sufijo}", "quienDirige": "Ana Torres", "marcaId": marca},
                        "copiarDe": catalogo[tipo]["modeloId"],
                        "prepararConIA": False,
                        "campana": {
                            "dias": [{"fecha": fecha, "inicio": "18:00", "fin": "21:00"}],
                            "ciudad": "Lima", "sede": "Hotel de ensayo", "direccion": "Av. Ejército 101",
                            "cupos": 200, "modalidad": "VIRTUAL", "enlaceVirtual": ENLACE_CITA, **condiciones,
                        },
                    },
                )  # fmt: skip
                assert r.status_code == 201, r.text
                campanas.append(r.json()["campanaId"])
                ev[k], camp[k] = r.json()["eventoId"], r.json()["campanaId"]
                en_crm_escribe(
                    "UPDATE crm.evento SET publicado=true, inscripcion_whatsapp=true WHERE id=%s", ev[k]
                )
                cod[k] = admin("get", f"campanas/{camp[k]}").json()["codigo"]
                # El flujo con dos variantes: se arma en el borrador y se publica con la conversación.
                v = admin("get", f"campanas/{camp[k]}/recorrido/flujo").json()
                borrador = v["borrador"]
                borrador["flujos"] = [flujo_ab_043()]
                r = admin(
                    "put", f"campanas/{camp[k]}/recorrido/borrador",
                    json={"definicion": borrador, "borradorRevision": v["borradorRevision"]},
                )  # fmt: skip
                assert r.status_code == 200, r.text
                assert admin("get", f"campanas/{camp[k]}/recorrido/validacion").json()["lista"]
                r = admin(
                    "post", f"campanas/{camp[k]}/recorrido/publicaciones", json={"motivo": "ensayo 043"}
                )
                assert r.status_code == 201, r.text

            canal = CanalQueAnota()
            envios = Despachador(store, canal)

            def decir(telefono_, texto):
                firmar_y_enviar(
                    api, settings, PNIDS_043["N0"],
                    {"id": "wamid.043." + str(nuevo_id()), "from": telefono_, "timestamp": str(int(ahora().timestamp())),
                     "type": "text", "text": {"body": texto}},
                    "Ana Torres",
                )  # fmt: skip

            def conversacion_de(telefono_):
                return bot_sql(
                    """SELECT c.id FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
                    WHERE i.interlocutor=%s ORDER BY c.created_at DESC LIMIT 1""",
                    telefono_,
                )[0]["id"]

            modelo = CoachFalso({c: 2 for c in CoachFalso.CRITERIOS})
            coach = Coach(store, modelo, reloj=lambda: ahora() + timedelta(hours=3))

            async with ClienteCRM(
                base, SecretStr(TOKEN_043), frozenset(ids.values()), permitir_http_local=True
            ) as crm:
                herramientas = HerramientasNegocio(store, crm)
                turnos = Turnos(store, Coordinador(settings), herramientas)
                atribuciones = Atribuciones(store, crm)
                conocimiento = ConocimientoCRM(store, crm, [ids["N0"]])
                experimentos_bot = Experimentos(store, crm)

                async def correr():
                    for _ in range(40):
                        ocupado = await turnos.una_vez()
                        ocupado = await atribuciones.una_vez() or ocupado
                        ocupado = await herramientas.una_vez() or ocupado
                        ocupado = await asyncio.to_thread(herramientas.notificar_una_vez) or ocupado
                        ocupado = await experimentos_bot.una_vez() or ocupado
                        while envios.una_vez():
                            ocupado = True
                        if not ocupado:
                            break

                async def sincronizar():
                    conocimiento.proxima = 0.0
                    await conocimiento.una_vez()

                async def entrar(k):
                    t = telefono()
                    decir(t, f"Hola, quiero info (c:{cod[k]})")
                    await correr()
                    return t

                def publicada():
                    with store.conexion() as con:
                        cuenta = con.execute(
                            "SELECT * FROM cuenta_canal WHERE id=%s", (ids["N0"],)
                        ).fetchone()
                        return ResponsablesPublicados.marca_de(con, cuenta) or {}

                def puntaje(conv):
                    por_crm = httpx.get(base + f"/api/bandeja/conversaciones/{conv}/scorecard", timeout=30)
                    directo = api.get(f"/v1/conversaciones/{conv}/scorecard", headers=consola)
                    return por_crm, directo

                await sincronizar()

                # ---------------------------------------------------------------- C0: coach APAGADO, nada cambia
                interruptores = admin("get", f"marcas/{marca}/coach").json()
                apagadas = {}
                for k in ("g", "p"):
                    t = await entrar(k)
                    apagadas[k] = conversacion_de(t)
                # Solo el canal falso del ensayo. Simula la entrega antes de evaluar el intercambio.
                bot_sql(
                    """UPDATE envio SET delivery='delivered',revision=revision+1
                    WHERE origen='RESPUESTA' AND estado='ACEPTADO' AND provider_id LIKE 'fake-%%'
                    RETURNING id"""
                )
                coach.una_vez()
                por_crm, _directo = puntaje(apagadas["g"])
                verificar(
                    "C0 coach apagado (gratuito y de pago): los interruptores nacen apagados, no se califica ni se llama al modelo, "
                    "el panel responde 404 y el CRM no programa ningún informe",
                    interruptores == {"califica": False, "informe": False}
                    and publicada().get("coach") in (None, {"califica": False}, {"califica": False, "informe": False})
                    and modelo.llamadas == 0
                    and bot_sql("SELECT count(*) AS n FROM scorecard")[0]["n"] == 0
                    and por_crm.status_code == 404
                    and admin("get", "coach/informes", params={"marcaId": marca}).json()["total"] == 0,
                    interruptores=interruptores, estado_panel=por_crm.status_code, llamadas=modelo.llamadas,
                )  # fmt: skip

                # ---------------------------------------------------------------- R24: conversación cerrada → puntaje en el panel
                # Las instrucciones van antes de encender el coach: el primer informe ya las trae (con ellas son 3 cambios).
                r = admin(
                    "put",
                    f"marcas/{marca}/agente",
                    json={"versionBase": None, "instrucciones": INSTRUCCIONES_043, "textos": {}},
                )
                assert r.status_code == 200, r.text
                version_inicial = r.json()["version"]
                r = admin("put", f"marcas/{marca}/coach", json={"califica": True, "informe": True})
                assert r.status_code == 200, r.text
                await sincronizar()
                coach.una_vez()
                for k in ("g", "p"):
                    por_crm, directo = puntaje(apagadas[k])
                    cuerpo = por_crm.json() if por_crm.status_code == 200 else {}
                    verificar(
                        f"R24 evento {'gratuito' if k == 'g' else 'de pago'}: la conversación cerrada se califica y el puntaje llega al panel "
                        "por el proxy de la bandeja, con el mismo total que el del bot (0 a 100) y sus criterios en la forma de la consola",
                        publicada().get("coach", {}).get("califica") is True
                        and por_crm.status_code == 200
                        and directo.status_code == 200
                        and cuerpo["estado"] == "CALIFICADA"
                        and cuerpo["total"] == directo.json()["total"]
                        and {c["clave"] for c in cuerpo["criterios"]}
                        == {k for k, v in directo.json()["criterios"].items() if v is not None}
                        and isinstance(cuerpo.get("total"), int)
                        and 0 <= cuerpo["total"] <= 100
                        and modelo.llamadas >= 1
                        and not any(telefono_ in json.dumps(cuerpo) for telefono_ in ("519" + sufijo,)),
                        puntaje=cuerpo.get("total"), llamadas=modelo.llamadas, proxy=por_crm.status_code, bot=directo.status_code,
                        coach_publicado=publicada().get("coach"), claves=sorted(cuerpo), criterios=cuerpo.get("criterios"),
                        criterios_bot=directo.json().get("criterios") if directo.status_code == 200 else None,
                    )  # fmt: skip
                hoy = datetime.now(UTC).date().isoformat()
                semana = api.get(
                    "/v1/coach/resumen-semana",
                    params={"marca_id": marca, "desde": (datetime.now(UTC) - timedelta(days=6)).date().isoformat(), "hasta": hoy},
                    headers=consola,
                )  # fmt: skip
                calificadas = bot_sql("SELECT count(*) AS n FROM scorecard WHERE puntaje_total IS NOT NULL")[
                    0
                ]["n"]
                verificar(
                    "R24 resumen de la semana (lo que usa el informe): cuenta las mismas calificaciones que hay en el bot",
                    semana.status_code == 200 and semana.json()["calificadas"] == calificadas >= 2,
                    http=semana.status_code, calificadas=calificadas,
                )  # fmt: skip

                # ---------------------------------------------------------------- R25: dos variantes, 50/50, envíos y avance por variante
                personas = {k: [await entrar(k) for _ in range(PERSONAS_AB_043)] for k in ("g", "p")}
                futuro = ahora() + timedelta(minutes=20)
                for _ in range(400):  # una_vez atiende un paso: hasta que no quede ninguno vencido
                    if not FlujosRecorrido(store, reloj=lambda: futuro).una_vez():
                        break
                await correr()
                for _ in range(30):  # que el bot termine de avisar cada envío al CRM
                    if not bot_sql(
                        "SELECT 1 FROM experimento_envio WHERE entregado_en IS NULL AND rechazo IS NULL LIMIT 1"
                    ):
                        break
                    await correr()
                    await asyncio.sleep(0.3)
                expe = {}
                for k in ("g", "p"):
                    lista = admin("get", "experimentos", params={"marcaId": marca}).json()["items"]
                    expe[k] = next((e for e in lista if e["campanaId"] == camp[k]), None)
                for k, etiqueta in (("g", "gratuito"), ("p", "de pago")):
                    e = expe[k] or {
                        "variantes": [{"envios": -1}, {"envios": -1}],
                        "paso": None,
                        "nombre": None,
                    }
                    a, b = e["variantes"][0]["envios"], e["variantes"][1]["envios"]
                    textos = [x["texto"] for x in e["variantes"]]
                    enviados = bot_sql(
                        "SELECT count(*) AS n FROM envio WHERE origen='FLUJO' AND estado='ACEPTADO'"
                    )[0]["n"]
                    verificar(
                        f"R25 evento {etiqueta}: el flujo con dos variantes reparte {PERSONAS_AB_043 + 1} personas en 50/50 (cada variante entre 8 y 23), "
                        "el CRM guarda cada envío con el paso de primer nivel (1, la espera cuenta) y el texto de cada variante",
                        expe[k] is not None
                        and a + b == PERSONAS_AB_043 + 1
                        and 8 <= a <= 23
                        and 8 <= b <= 23
                        and e["paso"] == "1"
                        and e["nombre"] == FLUJO_AB_043
                        and textos == VARIANTES_AB_043
                        and enviados >= 2 * (PERSONAS_AB_043 + 1),
                        variantes=(a, b), paso=e["paso"], flujo=e["nombre"], textos=textos, enviados=enviados,
                    )  # fmt: skip
                # Pasan 48 h (se adelanta `enviado_en`) y algunas personas avanzan de etapa: 3 de la variante A y 7 de la B.
                planeado = {}
                clientes = {"g": set(), "p": set()}
                for k in ("g", "p"):
                    en_crm_escribe(
                        "UPDATE crm.experimento_envio SET enviado_en=now()-interval '49 hours' WHERE experimento_id=%s",
                        expe[k]["id"],
                    )
                    filas = en_crm(
                        "SELECT telefono_normalizado, variante FROM crm.experimento_envio WHERE experimento_id=%s ORDER BY telefono_normalizado",
                        expe[k]["id"],
                    )
                    elegidos = [f[0] for f in filas if f[1] == 0][:3] + [f[0] for f in filas if f[1] == 1][:7]
                    planeado[k] = (3, 7)
                    clientes[k].update(elegidos)
                    for tel in elegidos:
                        en_crm_escribe(
                            "INSERT INTO crm.oportunidad_etapa (telefono_normalizado, evento_id, etapa, autor, creado_en) VALUES (%s,%s,'CLIENTE','e2e',now())",
                            tel, ev[k],
                        )  # fmt: skip
                medidos = esperar(
                    lambda: all(
                        all(
                            v["medidos"] == v["envios"]
                            for v in admin("get", f"experimentos/{expe[k]['id']}").json()["variantes"]
                        )
                        for k in ("g", "p")
                    ),
                    limite=150,
                    paso=3,
                )
                for k, etiqueta in (("g", "gratuito"), ("p", "de pago")):
                    e = admin("get", f"experimentos/{expe[k]['id']}").json()
                    av = (e["variantes"][0]["avanzaron"], e["variantes"][1]["avanzaron"])
                    verificar(
                        f"R25 evento {etiqueta}: a las 48 h el CRM mide cuántos avanzaron de etapa por variante (3 de A y 7 de B) y los muestra por variante",
                        bool(medidos) and av == planeado[k],
                        avanzaron=av, medidos=[v["medidos"] for v in e["variantes"]], veredicto=e["veredicto"],
                    )  # fmt: skip

                # ---------------------------------------------------------------- R26: el informe trae 3 cambios y aprobar uno crea una versión nueva
                antes_bot = (publicada().get("agente") or {}).get("instrucciones")

                def informe_listo():
                    items = admin("get", "coach/informes", params={"marcaId": marca}).json()["items"]
                    return next((i for i in items if i["estado"] == "LISTO"), None)

                informe = esperar(informe_listo, limite=150, paso=3)
                cambios = (informe or {}).get("cambios") or []
                contexto = en_crm(
                    "SELECT contexto FROM crm.coach_informe WHERE marca_id=%s ORDER BY creado_en DESC LIMIT 1",
                    marca,
                )
                verificar(
                    "R26 el informe sale con exactamente 3 cambios (instrucciones y dos documentos), cada uno con su antes y después y su cifra; "
                    "el contexto trae el resumen del bot y ningún teléfono",
                    informe is not None
                    and len(cambios) == 3
                    and {c["tipo"] for c in cambios} == {"INSTRUCCIONES_DEL_AGENTE", "DOCUMENTO_DEL_CEREBRO"}
                    and all(c["estado"] == "PROPUESTO" or c["estado"] == "PENDIENTE" for c in cambios)
                    and all(c.get("despues") for c in cambios)
                    and "scorecard_calificadas" in json.dumps(contexto)
                    and "519" + sufijo not in json.dumps(contexto)
                    and antes_bot == INSTRUCCIONES_043,
                    tipos=[c["tipo"] for c in cambios], estados=[c["estado"] for c in cambios],
                )  # fmt: skip
                instrucciones_cambio = next(
                    (c for c in cambios if c["tipo"] == "INSTRUCCIONES_DEL_AGENTE"), {"id": ""}
                )
                aprobado = admin(
                    "post",
                    f"coach/cambios/{instrucciones_cambio['id']}/aprobar",
                    headers={"X-Usuario": "Ana Paredes"},
                )
                despues = admin("get", f"marcas/{marca}/agente").json()
                await sincronizar()
                en_bot = (publicada().get("agente") or {}).get("instrucciones")
                verificar(
                    "R26 aprobar el cambio de instrucciones crea la versión nueva con el nombre de quien aprueba, y el bot recibe el texto nuevo",
                    aprobado.status_code == 200
                    and aprobado.json()["estado"] == "APLICADO"
                    and despues["version"] == version_inicial + 1
                    and despues["versiones"][0]["creadaPor"] == "Ana Paredes"
                    and despues["instrucciones"] == instrucciones_cambio["despues"]
                    and en_bot == instrucciones_cambio["despues"] != INSTRUCCIONES_043,
                    version=despues["version"], http=aprobado.status_code,
                )  # fmt: skip

                # ---------------------------------------------------------------- R27: revertir → el agente vuelve a responder como antes
                revertido = admin(
                    "post",
                    f"coach/cambios/{instrucciones_cambio['id']}/revertir",
                    headers={"X-Usuario": "Ana Paredes"},
                )
                vigente = admin("get", f"marcas/{marca}/agente").json()
                await sincronizar()
                vuelta = (publicada().get("agente") or {}).get("instrucciones")
                verificar(
                    "R27 revertir devuelve al bot exactamente las instrucciones de antes (misma huella) en una versión nueva; revertir otra vez no cambia nada",
                    revertido.status_code == 200
                    and revertido.json()["estado"] == "REVERTIDO"
                    and vigente["version"] == version_inicial + 2
                    and hashlib.sha256((vuelta or "").encode()).hexdigest() == hashlib.sha256(INSTRUCCIONES_043.encode()).hexdigest()
                    and admin("post", f"coach/cambios/{instrucciones_cambio['id']}/revertir").status_code == 200
                    and admin("get", f"marcas/{marca}/agente").json()["version"] == version_inicial + 2,
                    version=vigente["version"],
                )  # fmt: skip
                # ---------------------------------------------------------------- R28: el tablero coincide con un conteo manual
                gasto_total = 300
                for k in ("g", "p"):
                    r = httpx.put(
                        base + "/api/admin/tablero/gasto",
                        json={"campanaId": camp[k], "varianteId": None, "dia": datetime.now().date().isoformat(), "monto": gasto_total},
                        timeout=30,
                    )  # fmt: skip
                    assert r.status_code == 204, r.text
                    # Ventas sembradas a mano: 4 personas más en etapa Cliente entre las que entraron; las 10 de R25 ya lo eran.
                    for tel in personas[k][:4]:
                        clientes[k].add("+" + tel)
                        en_crm_escribe(
                            "INSERT INTO crm.oportunidad_etapa (telefono_normalizado, evento_id, etapa, autor, creado_en) "
                            "SELECT %s,%s,'CLIENTE','e2e',now() WHERE NOT EXISTS (SELECT 1 FROM crm.oportunidad_etapa WHERE telefono_normalizado=%s AND evento_id=%s AND etapa='CLIENTE')",
                            "+" + tel, ev[k], "+" + tel, ev[k],
                        )  # fmt: skip
                tablero = httpx.get(
                    base + "/api/admin/tablero",
                    params={
                        "marcaId": marca,
                        "desde": (datetime.now().date() - timedelta(days=1)).isoformat(),
                        "hasta": (datetime.now().date() + timedelta(days=1)).isoformat(),
                    },
                    timeout=60,
                ).json()
                for k, etiqueta in (("g", "gratuito"), ("p", "de pago")):
                    fila = next((c for c in tablero["campanas"] if c["id"] == camp[k]), {})
                    # Conteo manual por campaña: 1 persona de C0 (la misma de R24) + 30 de R25; las ventas son las personas distintas en
                    # etapa Cliente que sembramos (las de R25 y 4 más, sin contar dos veces a quien está en las dos listas).
                    leads_manual = 1 + PERSONAS_AB_043
                    ventas_manual = len(clientes[k])
                    verificar(
                        f"R28 evento {etiqueta}: el tablero coincide con el conteo manual ({leads_manual} leads, {ventas_manual} ventas sin contar dos veces a nadie, "
                        f"gasto S/ {gasto_total}) y el costo por venta es gasto ÷ ventas",
                        fila.get("leads") == leads_manual
                        and fila.get("ventas") == ventas_manual
                        and float(fila.get("gasto") or 0) == gasto_total
                        and abs(float(fila.get("costoPorVenta") or 0) - gasto_total / ventas_manual) < 0.005,
                        fila={x: fila.get(x) for x in ("leads", "respuesta", "ventas", "gasto", "costoPorVenta")},
                    )  # fmt: skip
        api.close()
        return resultados
    except Exception:
        import traceback

        resultados.append({"caso": "ERROR", "estado": "FALLIDO", "detalle": traceback.format_exc()})
        return resultados
    finally:
        for cid in campanas:
            try:
                httpx.post(base + f"/api/admin/campanas/{cid}/archivar", timeout=10)
            except httpx.HTTPError:
                pass
        for mid in marcas:
            try:
                httpx.post(base + f"/api/admin/marcas/{mid}/archivar", timeout=10)
            except httpx.HTTPError:
                pass
        if servidor:
            servidor.should_exit = True
        if proceso and proceso.poll() is None:
            proceso.terminate()
            try:
                proceso.wait(timeout=10)
            except subprocess.TimeoutExpired:
                proceso.kill()
                proceso.wait(timeout=5)
        store.cerrar()
        with psycopg.connect(BOT_DB, autocommit=True) as con:
            con.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(settings.database_schema)))


def atencion_de(bot_sql, telefono_):
    filas = bot_sql(
        """SELECT c.atencion FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
        WHERE i.interlocutor=%s ORDER BY c.created_at DESC LIMIT 1""",
        telefono_,
    )
    return filas[0]["atencion"] if filas else None


def canal_a(canal, telefono_):
    return [s["contenido"] for s in canal.salidas if s["interlocutor"] == telefono_]


def etapa_de_crm(en_crm, telefono_, evento):
    filas = en_crm(
        "SELECT etapa FROM crm.oportunidad_etapa WHERE telefono_normalizado=%s AND evento_id=%s",
        "+" + telefono_,
        evento,
    )
    return filas[0][0] if filas else None


def contacto_id_040(telefono):
    """El id público de la persona: UUID v3 de «renaser-contacto:+<teléfono>» (como `IndiceContactos.idDe`)."""
    b = bytearray(hashlib.md5(f"renaser-contacto:+{telefono}".encode()).digest())
    b[6] = (b[6] & 0x0F) | 0x30
    b[8] = (b[8] & 0x3F) | 0x80
    return str(UUID(bytes=bytes(b)))


def tramos_040():
    """Lunes a domingo de 06:00 a 22:00: siempre hay horarios libres, sin importar el día en que corra la prueba."""
    return {"tramos": [{"diaSemana": d, "desde": "06:00", "hasta": "22:00"} for d in range(1, 8)]}


AMBITO_044 = "renaser-044-grupos-ficticio"
TOKEN_044 = "credencial-ficticia-044-grupos-http"
TOKEN_CONSOLA_044 = "consola-ficticia-044-grupos-http"
PNIDS_044 = {"N0": "88441"}
VISIBLES_044 = {"N0": "51928444001"}
KELIN_044 = "51999440900"  # el JEFE de la lista de escalamiento de la marca
RECORDATORIOS_044 = 3  # redacciones de la bienvenida y de cada lección
BIENVENIDA_044 = [
    "¡Bienvenido, ya estás dentro! Pronto empiezan tus clases.",
    "¡Qué alegría tenerte con nosotros! Tus clases empiezan pronto.",
    "Ya quedaste inscrito. En un momento te llega tu primera clase.",
]
RESUMEN_044 = "La clase me ayudó a ordenar mis ventas y por primera vez entiendo cuánto gano."
PLANTILLAS_044 = {  # nombre de la plantilla aprobada en el bot → sus variables
    "grupo_publicar_aviso": ["1", "2"],
    "grupo_publicar_recordatorio": ["1", "2"],
    "grupo_publicar_sin_marcar": ["1", "2", "3", "4"],
    "leccion_aviso_e2e": ["1", "2"],
    "leccion_respaldo_e2e": ["1", "2"],
}


def _pagina_ogg_044(payload, granulo, secuencia, tipo=0, serial=7):
    segmentos, n = [], len(payload)
    while n >= 255:
        segmentos.append(255)
        n -= 255
    segmentos.append(n)
    return (
        b"OggS" + bytes([0, tipo]) + granulo.to_bytes(8, "little", signed=True) + serial.to_bytes(4, "little")
        + secuencia.to_bytes(4, "little") + b"\0\0\0\0" + bytes([len(segmentos)]) + bytes(segmentos) + payload
    )  # fmt: skip


def ogg_opus_044(segundos=8, pre_skip=312, relleno=200):
    """Una nota de voz Ogg/Opus mínima y válida (la lección de audio y el audio del resumen)."""
    cabecera = (
        b"OpusHead"
        + bytes([1, 1])
        + pre_skip.to_bytes(2, "little")
        + (48000).to_bytes(4, "little")
        + b"\0\0\0"
    )
    etiquetas = b"OpusTags" + (4).to_bytes(4, "little") + b"test" + (0).to_bytes(4, "little")
    return (
        _pagina_ogg_044(cabecera, 0, 0, 2) + _pagina_ogg_044(etiquetas, 0, 1)
        + _pagina_ogg_044(bytes(relleno), pre_skip + int(48000 * segundos), 2, 4)
    )  # fmt: skip


async def probar_grupos_clases(salida):
    """Grupos, clases y testimonios (spec 044, G1 y G2, G3, G5 a G9), de punta a punta, en evento gratuito y de pago.

    Un bot real (API en un hilo, canal falso, transcriptor y modelo FALSOS: cero gasto; `publicador_modo`,
    `lecciones_modo` y `testimonios_modo` en `real` porque el canal es falso) y un CRM real (el JAR). Todo por HTTP:
    G1 el calendario (copiado del playbook con fechas reales sin programar nada, crear, mover, cancelar y listar);
    G2 el publicador (mensaje listo con «Publicado», recordatorio a los 30 min y aviso al JEFE a los 60, una sola
    vez cada uno, «Publicado» corta los avisos y agradece una vez, plantilla con «Ver mensaje» si la ventana está
    cerrada); G5 las lecciones de A-03 (la lección 2 sale al responder, o por recordatorio a las 24 h y luego
    siguiente a las 24 h, con plantilla si la ventana cerró; la lección de audio con ventana cerrada llega al
    responder); G6 el pedido de resumen (texto, audio con transcriptor falso y audio sin transcripción); G7 y G8 el
    permiso con botones y evidencia, el video de 16 MB privado, el banco sin teléfonos y la revocación; G9 las
    variantes estables en bienvenida, lección y publicación.

    Límites: sin Meta real ni modelo real; el tiempo se adelanta moviendo `send_at`/`momento_logico` de la agenda
    del CRM, `enviada_en`/`recordada_en` de `crm.leccion_avance`, `ultima_entrada` del bot (cierra la ventana de
    24 h) y el reloj inyectado del publicador. G3: el CRM y el bot no tienen una API que reciba la vía de un número
    (el alta es por el código de Meta y rechaza todo campo extra): se comprueba eso por HTTP y la lista única de
    vías; la prueba de arquitectura (`SinConectoresNoOficialesTest` y `tests/arquitectura`) recorre el proyecto.
    La respuesta de la persona a una lección es una cortesía («Gracias.»): lo que el bot no sabe contestar a un
    cliente (el pagado lo es) pasa a una persona y, con la atención humana, el CRM rechaza la lección siguiente
    (`atencion_humana`, definitivo): el escenario no depende de eso, pero es un riesgo del ritmo de A-03 sin el
    agente de IA de la marca. Un grupo no tiene marca (limitación de FR-01), así que «grupo de otra marca» no se puede rechazar. La
    revocación por un «no» posterior a un permiso con video se envía por la API de integración del CRM con una
    entrega nueva (el bot no vuelve a preguntar el permiso tras recibir el video). Los textos de Meta no se
    descargan: el enlace firmado se pide por http en loopback.
    """
    from renaser_conversacion.dominio import testimonio as testimonio_dominio
    from renaser_conversacion.dominio.agente_salida import AccionPropuesta, SalidaAgente
    from renaser_conversacion.dominio.boton_publicado import agradecimiento
    from renaser_conversacion.dominio.conectores import PROHIBIDOS, VIAS_PERMITIDAS
    from renaser_conversacion.dominio.conversacion_equipo import CuartoDelEquipo
    from renaser_conversacion.dominio.dialogo_testimonio import DialogoDeTestimonio
    from renaser_conversacion.dominio.variantes import indice_de_variante
    from renaser_conversacion.infraestructura.agente_modelo import ModeloFalso
    from renaser_conversacion.infraestructura.crm_grupos import CrmGrupos
    from renaser_conversacion.infraestructura.crm_lecciones import CrmLecciones
    from renaser_conversacion.infraestructura.crm_testimonios import CrmTestimonios
    from renaser_conversacion.infraestructura.medios import (
        AlmacenMediosPrivado,
        CanalMediosFake,
        MedioDescargado,
        ProcesadorMedios,
    )
    from renaser_conversacion.infraestructura.responsables import ResponsablesPublicados
    from renaser_conversacion.infraestructura.transcripcion import TranscriptorFake
    from renaser_conversacion.workers.lecciones import AvisoDeRespuesta
    from renaser_conversacion.workers.publicador import Publicador
    from renaser_conversacion.workers.testimonios import EntregaTestimonios

    sufijo = str(secrets.randbelow(10**5)).zfill(5)
    contador = {"n": 0}

    def telefono():
        contador["n"] += 1
        return f"519{sufijo}{contador['n']:03d}"

    ids = {"N0": nuevo_id()}
    puerto_bot, puerto = puerto_libre("E2E_PUERTO_BOT"), puerto_libre("E2E_PUERTO_CRM")
    base_bot, base = f"http://127.0.0.1:{puerto_bot}", f"http://127.0.0.1:{puerto}"
    settings = Settings(
        _env_file=None,
        environment="test",
        database_url=SecretStr(BOT_DB),
        database_schema="http_044_" + nuevo_id().hex,
        burst_seconds=0,
        channel_mode="fake",
        crm_base_url=base,
        crm_token=SecretStr(TOKEN_044),
        crm_cuentas=frozenset(ids.values()),
        crm_permitir_http_local=True,
        consola_token=SecretStr(TOKEN_CONSOLA_044),
        clave_tokens=SecretStr(base64.b64encode(os.urandom(32)).decode()),
        publicador_modo="real",
        lecciones_modo="real",
        testimonios_modo="real",
    )
    aplicar(settings)
    store = Almacen(settings)
    store.abrir()
    servidor, proceso, resultados, campanas, marcas = None, None, [], [], []

    def verificar(caso, condicion, **detalle):
        detalle.pop("estado", None)  # el estado del caso no se pisa con un dato del detalle
        resultados.append({"caso": caso, "estado": "APROBADO" if condicion else "FALLIDO", **detalle})
        print(f"[{'OK' if condicion else 'FALLA'}] {caso[:150]}", file=sys.stderr, flush=True)
        return condicion

    try:
        with store.conexion() as con:
            con.execute(
                """INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase,principal,nombre,numero_visible)
                VALUES(%s,%s,%s,'NUEVO',true,'Número N0',%s)""",
                (ids["N0"], AMBITO_044, PNIDS_044["N0"], VISIBLES_044["N0"]),
            )
            con.execute(CALENDARIO_ABIERTO, (ids["N0"],))
            for nombre, variables in PLANTILLAS_044.items():  # lo que Meta aprobaría: aquí se siembra
                con.execute(
                    """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
                    variables,fuente,valid_until) VALUES(%s,%s,%s,%s,'es','APROBADA','TRAMITE',%s,'ensayo',
                    now()+interval '30 days')""",
                    (nuevo_id(), AMBITO_044, ids["N0"], nombre, variables),
                )
        app = crear_app(settings, store)
        servidor = uvicorn.Server(uvicorn.Config(app, host="127.0.0.1", port=puerto_bot, log_level="warning"))
        threading.Thread(target=servidor.run, daemon=True).start()
        assert esperar(lambda: responde(base_bot + "/health/live"), 20), "API del bot no inició"
        assert aprovisionar(store, settings), "no quedó lista la consola del equipo"
        api = httpx.Client(base_url=base_bot, timeout=30)

        permisos = [
            {
                "token_sha256": hashlib.sha256(TOKEN_044.encode()).hexdigest(),
                "ambito": AMBITO_044,
                "cuentas": [str(i) for i in ids.values()],
                "eventos": "*",
                "scopes": [
                    "crm:knowledge:read", "crm:identity", "crm:operations", "crm:operations:read", "crm:records:read",
                    "crm:attendance:read", "crm:tickets:read", "crm:capture", "crm:capture:read", "crm:material:read",
                    "crm:agenda:write", "crm:agente:write",
                ],
            }
        ]  # fmt: skip
        numeros_envio = [{"phone_number_id": PNIDS_044["N0"], "account_id": str(ids["N0"]), "fase": "NUEVO"}]
        extra = [
            "--renaser.gestion-eventos=true",
            f"--renaser.meta.phone-number-id={PNIDS_044['N0']}",
            "--renaser.conversacion.envios.habilitado=true",
            f"--renaser.conversacion.envios.ambito={AMBITO_044}",
            "--renaser.conversacion.envios.numeros=" + json.dumps(numeros_envio),
            f"--renaser.conversacion.envios.base-url={base_bot}",
            f"--renaser.conversacion.envios.token={TOKEN_CONSOLA_044}",
            "--renaser.conversacion.envios.permitir-http-local=true",
            f"--renaser.campanas.api-base=https://127.0.0.1:{puerto}",
            "--renaser.archivos.secreto=secreto-de-ensayo-de-enlaces",
        ]
        args = argumentos_crm(puerto, salida, permisos, envio_ms=400, inbox_ms=400, extra=extra)
        with (salida / "java-044.log").open("w") as log:
            proceso = subprocess.Popen(
                args, cwd=ROOT, stdout=log, stderr=subprocess.STDOUT,
                env={"PATH": os.environ.get("PATH", "/usr/bin:/bin"), "LANG": "C.UTF-8", "TZ": "America/Lima"},
            )  # fmt: skip

            def crm_listo():
                if proceso.poll() is not None:
                    raise RuntimeError("Java de los grupos terminó antes de estar listo")
                return responde(base + "/actuator/health")

            assert esperar(crm_listo, 150, 0.4), "Java de los grupos no inició"

            def admin(metodo, ruta, **kw):
                cab = {"Idempotency-Key": str(nuevo_id())} if metodo != "get" else {}
                cab.update(kw.pop("headers", {}))
                return httpx.request(
                    metodo.upper(), base + "/api/admin/" + ruta, headers=cab, timeout=120, **kw
                )

            def integracion(metodo, ruta, **kw):
                cab = {"Authorization": f"Bearer {TOKEN_044}", "Idempotency-Key": str(nuevo_id())}
                cab.update(kw.pop("headers", {}))
                return httpx.request(
                    metodo.upper(),
                    base + "/api/integraciones/conversacion/v1/" + ruta,
                    headers=cab,
                    timeout=120,
                    **kw,
                )

            def en_crm(sentencia, *params):
                with psycopg.connect(DB) as con:
                    return con.execute(sentencia, params).fetchall()

            def en_crm_escribe(sentencia, *params):
                with psycopg.connect(DB, autocommit=True) as con:
                    con.execute(sentencia, params)

            def bot_sql(sentencia, *params):
                with store.conexion() as con:
                    return con.execute(sentencia, params).fetchall()

            def bot_escribe(sentencia, *params):
                with store.conexion() as con:
                    con.execute(sentencia, params)

            activar = httpx.post(
                base + "/api/admin/cobros/cuentas",
                json={
                    "proveedor": "SIMULADOR",
                    "alias": "Cuenta de ensayo",
                    "referenciaCredenciales": SECRETO_SIMULADOR,
                },
            )
            assert activar.status_code in (201, 409), activar.text

            # ------------------------------------------------------------------ Montaje: una marca, otra marca, dos eventos
            creada = admin(
                "post", "marcas", json={"nombre": f"Marca 044 {sufijo}", "voz": "Cercana y clara."}
            )
            assert creada.status_code == 201, creada.text
            marca = creada.json()["id"]
            marcas.append(marca)
            otra = admin("post", "marcas", json={"nombre": f"Otra marca 044 {sufijo}", "voz": "Formal."})
            assert otra.status_code == 201, otra.text
            marcas.append(otra.json()["id"])
            r = httpx.put(
                base + f"/api/admin/cuentas-meta/whatsapp/{ids['N0']}/marca", json={"marcaId": marca}
            )
            assert r.status_code == 204, (r.status_code, r.text)
            jefe = {"nombre": "Kelin Merma", "telefono": KELIN_044, "rol": "JEFE", "activo": True}
            r = admin(
                "put", f"marcas/{marca}/escalamiento",
                json={"activo": False, "minutosSiguiente": 5, "minutosJefe": 15, "responsables": [jefe]},
            )  # fmt: skip
            assert r.status_code < 300, r.text

            fecha_evento = (datetime.now() + timedelta(days=4)).date()
            fecha = fecha_evento.isoformat()
            catalogo = {p["tipo"]: p for p in admin("get", "playbooks").json()}

            canal = CanalQueAnota()
            envios = Despachador(store, canal)
            canal_medios = CanalMediosFake()
            privado = AlmacenMediosPrivado(salida / "medios-privados")
            guion = {"modo": "bueno"}

            def cita_del_resumen(peticion):
                return " ".join(peticion["resumen"]["texto"].split()[:7])

            def guion_del_modelo(peticion):
                if guion["modo"] == "inventado":
                    return SalidaAgente(
                        tipo="conversacional", burbujas=["¡Qué bonito! Dijiste «esto cambió mi vida por completo»."],
                        acciones=[AccionPropuesta(herramienta="proponer_testimonio")],
                    )  # fmt: skip
                return SalidaAgente(
                    tipo="conversacional", burbujas=[f"¡Qué bonito! Me quedo con «{cita_del_resumen(peticion)}»."],
                    acciones=[AccionPropuesta(herramienta="proponer_testimonio")],
                )  # fmt: skip

            modelo = ModeloFalso(guion_del_modelo)
            transcriptor_falso = TranscriptorFake(por_defecto=(RESUMEN_044, 0.95))

            async with ClienteCRM(
                base, SecretStr(TOKEN_044), frozenset(ids.values()), permitir_http_local=True
            ) as crm:
                herramientas = HerramientasNegocio(store, crm)
                dialogo = DialogoDeTestimonio(store, modelo, canal_medios, CrmTestimonios(crm))
                turnos = Turnos(store, Coordinador(settings), herramientas, testimonios=dialogo)
                atribuciones = Atribuciones(store, crm)
                conocimiento = ConocimientoCRM(store, crm, [ids["N0"]])
                medios = ProcesadorMedios(store, canal_medios, transcriptor_falso, privado)
                aviso_de_respuesta = AvisoDeRespuesta(store, CrmLecciones(crm))
                entrega_testimonios = EntregaTestimonios(store, CrmTestimonios(crm))

                async def correr():
                    for _ in range(40):
                        ocupado = await medios.una_vez()
                        ocupado = await turnos.una_vez() or ocupado
                        ocupado = await atribuciones.una_vez() or ocupado
                        ocupado = await herramientas.una_vez() or ocupado
                        ocupado = await asyncio.to_thread(herramientas.notificar_una_vez) or ocupado
                        ocupado = await aviso_de_respuesta.una_vez() or ocupado
                        ocupado = await entrega_testimonios.una_vez() or ocupado
                        while envios.una_vez():
                            ocupado = True
                        if not ocupado:
                            break

                async def hasta(condicion, limite=60):
                    """Hace de worker del bot hasta que la condición se cumple (la agenda del CRM corre sola)."""
                    fin = time.monotonic() + limite
                    while time.monotonic() < fin:
                        # Lo que el CRM delegó al bot espera a que se le pregunte cómo salió: se adelanta ese reintento.
                        en_crm_escribe(
                            "UPDATE crm.envio_programado SET send_at=now() WHERE estado='PENDIENTE' AND motivo LIKE 'delegado_%%'"
                        )
                        await correr()
                        if condicion():
                            return True
                        await asyncio.sleep(0.5)
                    await correr()
                    return bool(condicion())

                async def sincronizar():
                    conocimiento.proxima = 0.0
                    await conocimiento.una_vez()

                def firmado(tel, mensaje):
                    firmar_y_enviar(
                        api, settings, PNIDS_044["N0"],
                        {"id": "wamid.044." + str(nuevo_id()), "from": tel, "timestamp": str(int(ahora().timestamp())), **mensaje},
                        "Persona 044",
                    )  # fmt: skip

                def decir(tel, texto):
                    firmado(tel, {"type": "text", "text": {"body": texto}})

                def tocar(tel, boton, titulo, plantilla=False):
                    if plantilla:  # el botón de una plantilla llega como «button» con su payload
                        firmado(tel, {"type": "button", "button": {"payload": boton, "text": titulo}})
                    else:
                        firmado(
                            tel,
                            {"type": "interactive", "interactive": {"type": "button_reply", "button_reply": {"id": boton, "title": titulo}}},
                        )  # fmt: skip

                def enviar_medio(tel, tipo, media_id, mime, datos):
                    canal_medios.medios[media_id] = MedioDescargado(datos, mime)
                    firmado(tel, {"type": tipo, tipo: {"id": media_id, "mime_type": mime}})

                def abrir_cuarto(tel):
                    """La administradora o el jefe escribe al número (abre la ventana) y su conversación es del equipo."""
                    decir(tel, "hola")
                    with store.conexion() as con:
                        cuenta = con.execute(
                            "SELECT * FROM cuenta_canal WHERE id=%s", (ids["N0"],)
                        ).fetchone()
                        CuartoDelEquipo().de(con, cuenta, tel)

                def cerrar_ventana(tel):
                    bot_escribe(
                        """UPDATE conversacion SET ultima_entrada=now()-interval '30 hours',revision=revision+1 WHERE identidad_id IN
                        (SELECT id FROM identidad_canal WHERE interlocutor=%s)""",
                        tel,
                    )

                def salidas_a(tel):
                    return [s["contenido"] for s in canal.salidas if s["interlocutor"] == tel]

                def textos_a(tel):
                    return [texto_de(c) for c in salidas_a(tel)]

                def envios_con_proposito(tel, proposito=None):
                    """Lo que el bot encoló para esa persona con propósito: (propósito, referencia, contenido) en orden."""
                    return [
                        (f["proposito"], f["proposito_ref"], f["contenido"])
                        for f in bot_sql(
                            """SELECT e.proposito, e.proposito_ref, e.contenido FROM envio e
                            JOIN conversacion c ON c.id=e.conversacion_id JOIN identidad_canal i ON i.id=c.identidad_id
                            WHERE i.interlocutor=%s AND e.proposito IS NOT NULL AND e.estado<>'RECHAZADO' AND (%s::text IS NULL OR e.proposito=%s)
                            ORDER BY e.created_at, e.id""",
                            tel, proposito, proposito,
                        )
                    ]  # fmt: skip

                def diagnostico(tel, registro):
                    """Para un fallo: lo que el bot encoló (aun lo rechazado) y la fila de cada lección en la agenda del CRM."""
                    return {
                        "bot": [
                            f"{f['proposito_ref']}:{f['t']}:{f['estado']}:{f['motivo']}"
                            for f in bot_sql(
                                """SELECT e.proposito_ref, e.contenido->>'type' AS t, e.estado, e.motivo FROM envio e
                                JOIN conversacion c ON c.id=e.conversacion_id JOIN identidad_canal i ON i.id=c.identidad_id
                                WHERE i.interlocutor=%s AND e.origen<>'RESPUESTA' ORDER BY e.created_at, e.id""",
                                tel,
                            )
                        ],
                        "crm": [
                            f"{f[0]}:{f[1]}:{f[2]}"
                            for f in en_crm(
                                "SELECT plantilla, estado, left(motivo, 90) FROM crm.envio_programado WHERE asistente_id=%s ORDER BY plantilla",
                                registro,
                            )
                        ],
                    }

                def pedidos_de(tel):
                    return bot_sql(
                        """SELECT p.* FROM testimonio_pedido p JOIN conversacion c ON c.id=p.conversacion_id
                        JOIN identidad_canal i ON i.id=c.identidad_id WHERE i.interlocutor=%s""",
                        tel,
                    )

                def estado_de(tel):
                    """El estado del pedido de testimonio de esa persona en el bot, o None si no hay."""
                    pedidos = pedidos_de(tel)
                    return pedidos[0]["estado"] if pedidos else None

                def conversacion_de(tel):
                    return bot_sql(
                        """SELECT c.id FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
                        WHERE i.interlocutor=%s ORDER BY c.created_at DESC LIMIT 1""",
                        tel,
                    )[0]["id"]

                def publicada():
                    with store.conexion() as con:
                        cuenta = con.execute(
                            "SELECT * FROM cuenta_canal WHERE id=%s", (ids["N0"],)
                        ).fetchone()
                        return ResponsablesPublicados.marca_de(con, cuenta) or {}

                async def poner_testimonios(encendidos):
                    r_ = admin(
                        "put",
                        f"marcas/{marca}",
                        json={
                            "nombre": f"Marca 044 {sufijo}",
                            "voz": "Cercana y clara.",
                            "pedirTestimonios": encendidos,
                        },
                    )
                    assert r_.status_code == 200, r_.text
                    await sincronizar()

                def subir_material(tipo, nombre, nombre_archivo, mime, contenido):
                    r_ = admin(
                        "post",
                        f"marcas/{marca}/material",
                        data={"nombre": nombre, "tipo": tipo, "palabras": ["ensayo"]},
                        files={"archivo": (nombre_archivo, contenido, mime)},
                    )
                    assert r_.status_code == 201, r_.text
                    return r_.json()["id"]

                def pasar_un_dia(tel):
                    """Pasa un día para el tope diario del CRM (8 mensajes por persona y día): cuenta lo autorizado ayer, no hoy."""
                    en_crm_escribe(
                        """UPDATE crm.auditoria SET ocurrido_en=ocurrido_en-interval '2 days'
                        WHERE accion IN ('ENVIO_AUTORIZADO','RESPUESTA_AUTORIZADA') AND clave LIKE %s""",
                        "%" + tel,
                    )

                def adelantar_fila(registro, orden, tel):
                    """La fila de esa lección sale ya (mueve el momento lógico: otra clave, otro envío) y el día siguiente cuenta aparte."""
                    pasar_un_dia(tel)
                    en_crm_escribe(
                        """UPDATE crm.envio_programado SET send_at=now(), momento_logico=now()
                        WHERE asistente_id=%s AND plantilla=%s AND estado='PENDIENTE'""",
                        registro, f"leccion:{orden}",
                    )  # fmt: skip

                # ---------------------------------------------------------------- G3: ningún número por herramientas no oficiales
                abierto_consola = {
                    "Authorization": f"Bearer {TOKEN_CONSOLA_044}",
                    "Idempotency-Key": str(nuevo_id()),
                }
                intento = api.post(
                    "/v1/numeros/conectar",
                    json={"code": "codigo-de-ensayo-123", "waba_id": "1234567890", "via": "baileys"},
                    headers=abierto_consola,
                )
                verificar(
                    "G3 el alta de un número solo recibe el código de Meta: una vía no oficial (baileys) se rechaza con 422 "
                    "y la lista única permite solo meta e ycloud",
                    intento.status_code == 422 and tuple(VIAS_PERMITIDAS) == ("meta", "ycloud") and "baileys" in PROHIBIDOS,
                    estado_http=intento.status_code, vias=list(VIAS_PERMITIDAS),
                    prueba_de_arquitectura="SinConectoresNoOficialesTest (CRM) y tests/arquitectura/test_sin_conectores_no_oficiales.py (bot)",
                )  # fmt: skip

                material = {
                    "imagen": subir_material(
                        "IMAGEN", "Flyer del grupo", "flyer.png", "image/png", png_040()
                    ),
                    "audio": subir_material(
                        "AUDIO", "Clase en audio", "clase.ogg", "audio/ogg", ogg_opus_044()
                    ),
                }
                await sincronizar()

                for k, nombre_k in (("g", "gratuito"), ("p", "de pago")):
                    sufi = f"[{nombre_k}]"
                    pago = k == "p"
                    base_tel = {"g": 0, "p": 1}[k]

                    # ------------------------------------------------------------ el grupo y el calendario del playbook (G1)
                    enlace_grupo = "https://chat.whatsapp.com/E2E" + secrets.token_hex(8)
                    grupo = admin(
                        "post",
                        "grupos-whatsapp",
                        json={
                            "nombre": f"Grupo 044 {k} {sufijo}",
                            "enlace": enlace_grupo,
                            "ciudades": [],
                            "fueraDelPeru": False,
                        },
                    )
                    assert grupo.status_code == 201, grupo.text
                    grupo = grupo.json()["id"]
                    grupo_mario = admin(
                        "post",
                        "grupos-whatsapp",
                        json={
                            "nombre": f"Grupo audio 044 {k} {sufijo}",
                            "enlace": "https://chat.whatsapp.com/E2E" + secrets.token_hex(8),
                            "ciudades": [],
                            "fueraDelPeru": False,
                        },
                    )
                    assert grupo_mario.status_code == 201, grupo_mario.text
                    grupo_mario = grupo_mario.json()["id"]

                    modelo_id = catalogo["EVENTO_PAGADO" if pago else "EVENTO_GRATUITO"]["modeloId"]
                    calendario_playbook = [
                        (-2, "09:00", "TEXTO"),
                        (0, "07:30", "TEXTO"),
                        (1, "10:00", "TEXTO"),
                    ]
                    en_crm_escribe(
                        "DELETE FROM crm.plantilla_publicacion_grupo WHERE campana_modelo_id=%s", modelo_id
                    )
                    for dias, hora, tipo in calendario_playbook:
                        en_crm_escribe(
                            """INSERT INTO crm.plantilla_publicacion_grupo(id,campana_modelo_id,grupo_id,dias_desde_evento,hora,tipo,redacciones)
                            VALUES(%s,%s,%s,%s,%s,%s,%s)""",
                            nuevo_id(), modelo_id, grupo, dias, hora, tipo, [f"Aviso del playbook ({dias} d, {hora})"],
                        )  # fmt: skip
                    r = admin(
                        "post", "altas",
                        json={
                            "evento": {"nombre": f"Masterclass 044 {k} {sufijo}", "quienDirige": "Ana Torres", "marcaId": marca},
                            "copiarDe": modelo_id,
                            "prepararConIA": False,
                            "campana": {
                                "dias": [{"fecha": fecha, "inicio": "18:00", "fin": "21:00"}],
                                "ciudad": "Lima", "sede": "Hotel de ensayo", "direccion": "Av. Ejército 101",
                                "cupos": 200, "modalidad": "VIRTUAL", "enlaceVirtual": ENLACE_CITA,
                                **({"precio": 30, "modoCobro": "CRM"} if pago else {}),
                            },
                        },
                    )  # fmt: skip
                    assert r.status_code == 201, r.text
                    evento, camp = r.json()["eventoId"], r.json()["campanaId"]
                    campanas.append(camp)
                    en_crm_escribe(
                        "UPDATE crm.evento SET publicado=true, inscripcion_whatsapp=true WHERE id=%s", evento
                    )
                    codigo = admin("get", f"campanas/{camp}").json()["codigo"]
                    dia = en_crm(
                        "SELECT id FROM crm.dia_evento WHERE evento_id=%s ORDER BY fecha LIMIT 1", evento
                    )[0][0]
                    await sincronizar()

                    lima = ZoneInfo("America/Lima")
                    copiadas = admin("get", f"campanas/{camp}/publicaciones-grupo").json()
                    esperadas = [
                        (fecha_evento + timedelta(days=d)).isoformat() + "T" + h
                        for d, h, _ in calendario_playbook
                    ]
                    verificar(
                        f"G1 {sufi} crear la campaña desde el playbook copia su calendario con fechas reales (hora de Lima), "
                        "con el publicador apagado: no se programa nada",
                        [p["fechaHora"] for p in copiadas["publicaciones"]] == esperadas
                        and copiadas["publicadorActivo"] is False
                        and {p["estado"] for p in copiadas["publicaciones"]} == {"SIN_ADMIN"},
                        fechas=[p["fechaHora"] for p in copiadas["publicaciones"]], esperadas=esperadas,
                        estados=[p["estado"] for p in copiadas["publicaciones"]],
                    )  # fmt: skip

                    # Administradoras: Rosa (1) y Luis (2) en el grupo del calendario; Mario (1) en el del audio.
                    rosa, luis, mario = ("51" + "9440" + str(base_tel) + f"000{n}" for n in (1, 2, 3))
                    r = admin(
                        "put", f"grupos-whatsapp/{grupo}/administradores",
                        json={"administradora": {"nombre": "Rosa", "telefono": "+" + rosa}, "segundoAdministrador": {"nombre": "Luis", "telefono": "+" + luis}},
                    )  # fmt: skip
                    assert r.status_code == 200, r.text
                    r2 = admin(
                        "put",
                        f"grupos-whatsapp/{grupo_mario}/administradores",
                        json={"administradora": {"nombre": "Mario", "telefono": "+" + mario}},
                    )
                    assert r2.status_code == 200, r2.text
                    enmascarado = r.json()["administradora"]["telefonoEnmascarado"]
                    tras_admin = admin("get", f"campanas/{camp}/publicaciones-grupo").json()["publicaciones"]
                    verificar(
                        f"G1 {sufi} al cargar la administradora las publicaciones esperando pasan a PROGRAMADA y la consola ve el teléfono enmascarado",
                        {p["estado"] for p in tras_admin} == {"PROGRAMADA"} and rosa not in json.dumps(r.json()) and "•" in enmascarado,
                        estados=[p["estado"] for p in tras_admin], enmascarado=enmascarado,
                    )  # fmt: skip

                    # Calendario propio: tres publicaciones nuevas, se listan en orden; mover una y cancelar otra.
                    t_base = datetime.now(lima).replace(second=0, microsecond=0)
                    local = lambda t_: t_.strftime("%Y-%m-%dT%H:%M")  # noqa: E731
                    vence = datetime.now(UTC).replace(second=0, microsecond=0) - timedelta(minutes=1)
                    hora_local = lambda v: local(v.astimezone(lima))  # noqa: E731

                    def nueva_publicacion(grupo_id, v, tipo="TEXTO", material_id=None, texto=None):
                        cuerpo = {
                            "grupoId": grupo_id,
                            "fechaHora": hora_local(v),
                            "tipo": tipo,
                            "redacciones": texto
                            or [
                                "Hoy a las 7 p. m. clase en vivo. Te esperamos.",
                                "Esta noche a las 7 clase en vivo: ¡no te la pierdas!",
                                "Clase en vivo hoy 7 p. m. Entra desde el enlace.",
                            ],
                            "materialId": material_id,
                        }
                        r_ = admin("post", f"campanas/{camp}/publicaciones-grupo", json=cuerpo)
                        assert r_.status_code == 201, r_.text
                        return r_.json()

                    p1 = nueva_publicacion(grupo, vence)  # texto: Rosa la publica
                    p2 = nueva_publicacion(
                        grupo,
                        vence + timedelta(seconds=1),
                        "IMAGEN",
                        material["imagen"],
                        ["Mira el flyer de la clase de hoy y compártelo en el grupo."],
                    )
                    p3 = nueva_publicacion(
                        grupo_mario,
                        vence + timedelta(seconds=2),
                        "AUDIO",
                        material["audio"],
                        ["Audio de la clase de hoy"],
                    )
                    lejos = [
                        nueva_publicacion(
                            grupo, vence + timedelta(days=30 + i), texto=[f"Publicación lejana {i}"]
                        )
                        for i in range(3)
                    ]
                    listado = admin(
                        "get", f"campanas/{camp}/publicaciones-grupo", params={"grupoId": grupo}
                    ).json()["publicaciones"]
                    propias = [p["id"] for p in listado if p["id"] in {x["id"] for x in lejos}]
                    orden_ok = [p["fechaHora"] for p in listado] == sorted(p["fechaHora"] for p in listado)
                    movida = admin(
                        "put",
                        f"publicaciones-grupo/{lejos[1]['id']}",
                        json={
                            "grupoId": grupo,
                            "fechaHora": hora_local(vence + timedelta(days=45)),
                            "tipo": "TEXTO",
                            "redacciones": ["Publicación lejana movida"],
                            "materialId": None,
                            "expectedRevision": lejos[1]["revision"],
                        },
                    )
                    cancelada = admin("delete", f"publicaciones-grupo/{lejos[2]['id']}")
                    verificar(
                        f"G1 {sufi} las tres publicaciones nuevas se listan en orden y PROGRAMADA; mover una cambia su hora; cancelar otra la deja CANCELADA",
                        len(propias) == 3 and orden_ok and {p["estado"] for p in listado if p["id"] in propias} == {"PROGRAMADA"}
                        and movida.status_code == 200 and movida.json()["fechaHora"] == hora_local(vence + timedelta(days=45))
                        and cancelada.status_code == 200 and cancelada.json()["estado"] == "CANCELADA",
                        propias=len(propias), movida=movida.status_code, cancelada=cancelada.text[:120],
                    )  # fmt: skip
                    sin_clave = httpx.post(
                        base + f"/api/admin/campanas/{camp}/publicaciones-grupo",
                        json={
                            "grupoId": grupo,
                            "fechaHora": local(t_base),
                            "tipo": "TEXTO",
                            "redacciones": ["x"],
                        },
                        timeout=30,
                    )
                    verificar(
                        f"G1 {sufi} crear sin Idempotency-Key se rechaza y una redacción vacía devuelve el error por campo",
                        sin_clave.status_code >= 400
                        and admin("post", f"campanas/{camp}/publicaciones-grupo", json={"grupoId": grupo, "fechaHora": local(t_base), "tipo": "TEXTO", "redacciones": [""], "materialId": None}).status_code == 422,
                        sin_clave=sin_clave.status_code,
                    )  # fmt: skip

                    # ------------------------------------------------------------ GC0: con el publicador apagado no sale nada
                    reloj_base = vence
                    # Una publicación ya vencida que la administradora cancela antes de que el publicador la vea: nunca sale.
                    p_cancelada = nueva_publicacion(
                        grupo,
                        vence + timedelta(seconds=3),
                        texto=["Esta publicación se canceló y no debe salir"],
                    )
                    cancelada_vencida = admin("delete", f"publicaciones-grupo/{p_cancelada['id']}")
                    abrir_cuarto(rosa)
                    abrir_cuarto(luis)
                    abrir_cuarto(KELIN_044)
                    antes = len(canal.salidas)
                    pub0 = Publicador(store, CrmGrupos(crm), reloj=lambda: reloj_base + timedelta(minutes=61))
                    hizo = await pub0.una_vez()
                    while envios.una_vez():
                        pass
                    verificar(
                        f"GC0 {sufi} con el publicador de la campaña apagado, el bot no entrega nada aunque haya publicaciones vencidas",
                        hizo is False and len(canal.salidas) == antes and bot_sql("SELECT count(*) AS n FROM aviso_publicacion_grupo WHERE publicacion_id=ANY(%s)", [p1["id"], p2["id"], p3["id"]])[0]["n"] == 0,
                        enviados=len(canal.salidas) - antes,
                    )  # fmt: skip

                    # ------------------------------------------------------------ G2: el publicador
                    r = admin("put", f"campanas/{camp}/publicador", json={"activo": True})
                    assert r.status_code == 200 and r.json()["activo"] is True, r.text
                    cerrar_ventana(mario)  # Mario nunca escribió: su ventana está cerrada
                    por = lambda minutos: lambda: reloj_base + timedelta(minutes=minutos, seconds=3)  # noqa: E731

                    async def vuelta(minutos, veces=2):
                        for _ in range(veces):
                            await Publicador(store, CrmGrupos(crm), reloj=por(minutos)).una_vez()
                            while envios.una_vez():
                                pass

                    def del_aviso(tel, publicacion):
                        return [
                            c
                            for p_, ref, c in envios_con_proposito(tel, "PUBLICACION_GRUPO")
                            if ref == publicacion
                        ]

                    await vuelta(0)
                    rosa_p1 = del_aviso(rosa, p1["id"])
                    verificar(
                        f"G2 {sufi} a la hora vencida la administradora con la ventana abierta recibe el mensaje listo y el botón «Publicado»",
                        [c["type"] for c in rosa_p1] == ["text", "interactive"]
                        and rosa_p1[0]["body"] in p1["redacciones"] and rosa_p1[1]["buttons"][0]["title"] == "Publicado"
                        and rosa_p1[1]["buttons"][0]["id"] == f"gpub:ok:{p1['id']}",
                        recibido=rosa_p1,
                        envios=[dict(f) for f in bot_sql("SELECT estado, motivo, origen, contenido->>'type' AS tipo FROM envio WHERE proposito='PUBLICACION_GRUPO' ORDER BY created_at")],
                    )  # fmt: skip
                    crm_p1 = {
                        p["id"]: p
                        for p in admin("get", f"campanas/{camp}/publicaciones-grupo").json()["publicaciones"]
                    }
                    verificar(
                        f"G2 {sufi} el estado ENTREGADA llega al CRM (una sola vez aunque corra dos veces el publicador)",
                        crm_p1[p1["id"]]["estado"] == "ENTREGADA" and len(rosa_p1) == 2,
                        estado_actual=crm_p1[p1["id"]]["estado"],
                    )  # fmt: skip
                    # Variantes (G9): la redacción de la publicación es estable y es la que dice el hash de su id.
                    elegida = p1["redacciones"][indice_de_variante(3, p1["id"])]
                    verificar(
                        f"G9 {sufi} la redacción de una publicación es la misma en cada vuelta y es la que elige el hash de su id (paridad CRM y bot)",
                        bool(rosa_p1) and rosa_p1[0]["body"] == elegida, elegida=elegida, recibida=rosa_p1[0]["body"] if rosa_p1 else None,
                    )  # fmt: skip

                    # p2 (imagen) queda sin marcar: sale a Rosa; a los 30 min a Rosa y Luis; a los 60 solo al JEFE.
                    rosa_p2 = del_aviso(rosa, p2["id"])
                    enlace_imagen = rosa_p2[0].get("link", "") if rosa_p2 else ""
                    verificar(
                        f"G2 {sufi} una imagen sale por el enlace firmado con el texto de pie y el botón; el archivo descarga y alterado da 404",
                        [c["type"] for c in rosa_p2] == ["media", "interactive"] and rosa_p2[0]["kind"] == "image"
                        and rosa_p2[0]["caption"] == p2["redacciones"][0],
                        recibido=[c["type"] for c in rosa_p2],
                    )  # fmt: skip
                    entrega_por_enlace(enlace_imagen, png_040(), "image/png")

                    # La ventana de Mario está cerrada: llega la plantilla con «Ver mensaje»; al tocarlo, el audio.
                    mario_aviso = del_aviso(mario, p3["id"])
                    verificar(
                        f"G2 {sufi} con la ventana cerrada sale la plantilla «grupo_publicar_aviso» con «Ver mensaje», nunca texto libre",
                        len(mario_aviso) == 1 and mario_aviso[0]["type"] == "template" and mario_aviso[0]["name"] == "grupo_publicar_aviso"
                        and mario_aviso[0]["quick_replies"] == [f"gpub:ver:{p3['id']}"],
                        recibido=mario_aviso,
                    )  # fmt: skip
                    tocar(mario, f"gpub:ver:{p3['id']}", "Ver mensaje", plantilla=True)
                    await correr()
                    await vuelta(0, 1)
                    mario_p3 = del_aviso(mario, p3["id"])
                    verificar(
                        f"G2 {sufi} al tocar «Ver mensaje» llega el audio y el botón «Publicado»",
                        [c.get("kind") or c["type"] for c in mario_p3[1:]] == ["audio", "interactive"],
                        recibido=[c.get("kind") or c["type"] for c in mario_p3],
                    )  # fmt: skip

                    # Rosa toca «Publicado» en p1: PUBLICADA, un solo agradecimiento, y no hay avisos después.
                    tocar(rosa, f"gpub:ok:{p1['id']}", "Publicado")
                    await correr()
                    await vuelta(1)
                    tocar(rosa, f"gpub:ok:{p1['id']}", "Publicado")  # tocarlo dos veces no repite nada
                    await correr()
                    await vuelta(2)
                    await vuelta(31)
                    await vuelta(61)
                    gracias = [t_ for t_ in textos_a(rosa) if t_ == agradecimiento("Rosa", rosa)]
                    crm_tras = {
                        p["id"]: p
                        for p in admin("get", f"campanas/{camp}/publicaciones-grupo").json()["publicaciones"]
                    }
                    rosa_todo_p1 = del_aviso(rosa, p1["id"])
                    verificar(
                        f"G2 {sufi} tocar «Publicado» marca PUBLICADA en el CRM, agradece una sola vez y corta el recordatorio y el aviso al jefe",
                        crm_tras[p1["id"]]["estado"] == "PUBLICADA"
                        and len([c for c in rosa_todo_p1 if c["type"] == "interactive"]) == 1
                        and len(gracias) == 1 and not any(p1["id"] in str(c) for c in salidas_a(KELIN_044)),
                        estado_actual=crm_tras[p1["id"]]["estado"], gracias=gracias,
                        publicada_por=en_crm("SELECT publicada_por FROM crm.publicacion_grupo WHERE id=%s", p1["id"])[0][0],
                    )  # fmt: skip
                    avisos_p2 = lambda tel: del_aviso(tel, p2["id"])  # noqa: E731
                    verificar(
                        f"G2 {sufi} sin marcar salen los tres niveles una sola vez cada uno: entrega a Rosa, recordatorio a Rosa y Luis a los 30 min y aviso solo al JEFE a los 60",
                        len(avisos_p2(rosa)) == 3 and len(avisos_p2(luis)) == 1 and len(avisos_p2(KELIN_044)) == 1
                        and avisos_p2(luis)[0]["type"] == "interactive" and "todavía no marcaste" in avisos_p2(luis)[0]["body"]
                        and "no se marcó como publicado" in avisos_p2(KELIN_044)[0]["body"]
                        and crm_tras[p2["id"]]["estado"] == "SIN_MARCAR",
                        rosa=len(avisos_p2(rosa)), luis=len(avisos_p2(luis)), kelin=len(avisos_p2(KELIN_044)),
                        estado_crm=crm_tras[p2["id"]]["estado"],
                        niveles=[(f["nivel"], f["estado"]) for f in bot_sql("SELECT nivel,estado FROM aviso_publicacion_grupo WHERE publicacion_id=%s ORDER BY nivel", p2["id"])],
                    )  # fmt: skip
                    tocar(mario, f"gpub:ok:{p3['id']}", "Publicado")
                    await correr()
                    await vuelta(5, 1)
                    crm_tras = {
                        p["id"]: p
                        for p in admin("get", f"campanas/{camp}/publicaciones-grupo").json()["publicaciones"]
                    }
                    verificar(
                        f"G2 {sufi} la publicación con audio también queda PUBLICADA tras el botón",
                        crm_tras[p3["id"]]["estado"] == "PUBLICADA", estado_actual=crm_tras[p3["id"]]["estado"],
                    )  # fmt: skip
                    estado_bot = api.get(
                        "/v1/publicador/estado",
                        params={"account_id": str(ids["N0"])},
                        headers={"Authorization": f"Bearer {TOKEN_CONSOLA_044}"},
                    )
                    cuenta_estado = estado_bot.json() if estado_bot.status_code == 200 else {}
                    verificar(
                        f"G2 {sufi} el estado del publicador del bot cuenta lo entregado, lo marcado y lo que sigue sin marcar, sin teléfonos",
                        estado_bot.status_code == 200 and cuenta_estado.get("modo") == "real" and cuenta_estado.get("marcadas", 0) >= 2
                        and cuenta_estado.get("sin_marcar", 0) >= 1 and rosa not in estado_bot.text and luis not in estado_bot.text,
                        http=estado_bot.status_code, cuenta=cuenta_estado,
                    )  # fmt: skip

                    cancelada_en_crm = {
                        p["id"]: p
                        for p in admin("get", f"campanas/{camp}/publicaciones-grupo").json()["publicaciones"]
                    }[p_cancelada["id"]]
                    a_quien_llego = [
                        t_
                        for t_ in (rosa, luis, mario, KELIN_044)
                        if del_aviso(t_, p_cancelada["id"])
                        or any(p_cancelada["id"] in str(c) for c in salidas_a(t_))
                    ]
                    verificar(
                        f"G2 {sufi} una publicación vencida y CANCELADA antes de la vuelta del publicador no sale a nadie (ni mensaje, ni recordatorio, ni aviso al jefe)",
                        cancelada_vencida.status_code == 200 and cancelada_en_crm["estado"] == "CANCELADA" and not a_quien_llego
                        and bot_sql("SELECT count(*) AS n FROM aviso_publicacion_grupo WHERE publicacion_id=%s", p_cancelada["id"])[0]["n"] == 0,
                        http=cancelada_vencida.status_code, estado_crm=cancelada_en_crm["estado"], llego_a=len(a_quien_llego),
                    )  # fmt: skip

                    # ------------------------------------------------------------ G5, G6, G7, G8, G9: lecciones y testimonios
                    textos_leccion = [
                        "Hola, esta es tu clase uno: ordena tus ventas.",
                        "Clase uno: hoy ordenamos tus ventas paso a paso.",
                        "Tu primera clase: ventas en orden y sin estrés.",
                    ]
                    textos_segunda = [
                        "Clase dos: cuánto ganas de verdad.",
                        "Segunda clase: descubre tu ganancia real.",
                        "Hoy toca la clase dos: tu ganancia.",
                    ]
                    pregunta1, pregunta2 = (
                        "¿Qué vas a ordenar primero en tu negocio?",
                        "¿Cuánto crees que ganas hoy?",
                    )
                    sin_pregunta = admin(
                        "post",
                        f"campanas/{camp}/lecciones",
                        json={
                            "orden": 1,
                            "dia": 0,
                            "hora": "00:00",
                            "tipo": "LECCION",
                            "titulo": "Sin pregunta",
                            "redacciones": ["Hola"],
                            "pregunta": "",
                        },
                    )
                    leccion1 = admin(
                        "post",
                        f"campanas/{camp}/lecciones",
                        json={
                            "orden": 1,
                            "dia": 0,
                            "hora": "00:00",
                            "tipo": "LECCION",
                            "titulo": "Clase 1 con audio",
                            "redacciones": textos_leccion,
                            "pregunta": pregunta1,
                            "materialId": material["audio"],
                            "plantillaRespaldo": "leccion_aviso_e2e",
                        },
                    )
                    leccion2 = admin(
                        "post",
                        f"campanas/{camp}/lecciones",
                        json={
                            "orden": 2,
                            "dia": 1,
                            "hora": "09:00",
                            "tipo": "LECCION",
                            "titulo": "Clase 2",
                            "redacciones": textos_segunda,
                            "pregunta": pregunta2,
                            "plantillaRespaldo": "leccion_respaldo_e2e",
                        },
                    )
                    leccion3 = admin(
                        "post",
                        f"campanas/{camp}/lecciones",
                        json={
                            "orden": 3,
                            "dia": 0,
                            "hora": "09:00",
                            "tipo": "PEDIDO_RESUMEN",
                            "titulo": "Pedido de resumen",
                            "redacciones": [
                                "Gracias por participar. ¿Qué fue lo que más te movió?",
                                "¿Qué te llevas de la clase de hoy?",
                                "Cuéntanos qué fue lo que más te sirvió.",
                            ],
                            "pregunta": "¿Me lo cuentas por escrito o en un audio?",
                            "plantillaRespaldo": "leccion_respaldo_e2e",
                        },
                    )
                    verificar(
                        f"G5 {sufi} una lección sin pregunta no se guarda (error por campo) y las lecciones válidas sí, incluido el pedido de resumen",
                        sin_pregunta.status_code == 422 and "pregunta" in sin_pregunta.text
                        and (leccion1.status_code, leccion2.status_code, leccion3.status_code) == (201, 201, 201),
                        sin_pregunta=sin_pregunta.status_code, validas=(leccion1.status_code, leccion2.status_code, leccion3.status_code),
                    )  # fmt: skip
                    en_crm_escribe(
                        "UPDATE crm.leccion SET plantilla_respaldo='leccion_respaldo_e2e' WHERE campana_id=%s AND orden=3",
                        camp,
                    )

                    # La bienvenida con tres redacciones (G9): cada persona recibe siempre la misma.
                    r = httpx.put(
                        base + f"/api/admin/bienvenidas/campana/{camp}",
                        json={
                            "orden": "ANTES_DE_LA_ENTRADA",
                            "pasos": [
                                {
                                    "posicion": 1,
                                    "tipo": "TEXTO",
                                    "texto": BIENVENIDA_044[0],
                                    "redacciones": BIENVENIDA_044,
                                    "archivo": None,
                                    "plantillaRespaldo": None,
                                }
                            ],
                        },
                    )
                    assert r.status_code == 200, r.text

                    # GC0: lecciones apagadas (nace apagado): la persona se inscribe y no se programa nada.
                    await poner_testimonios(False)

                    async def inscribirse(tel, nombre, baja=False):
                        decir(tel, f"Hola, quiero info (c:{codigo})")
                        await correr()
                        if baja:  # pide la baja ANTES de inscribirse: desde ahí no debe recibir nada
                            decir(tel, "BAJA")
                            await correr()
                        if not pago:
                            return await inscribir_y_confirmar(crm, ids["N0"], evento, dia, tel, nombre, True)
                        _, registro_, ins_ = await inscribir_completo(
                            crm, ids["N0"], evento, dia, tel, nombre
                        )
                        assert ins_.reason == "pago_pendiente" and ins_.instruccion_pago, ins_
                        pagado = httpx.post(
                            base + f"/api/admin/simulador-pagos/{ins_.instruccion_pago.codigo}/pagar",
                            json={"medio": "YAPE"},
                        )
                        assert pagado.text == "PROCESADO", pagado.text
                        return registro_

                    tel_z = telefono()
                    registro_z = await inscribirse(tel_z, "Zoila Sin Lecciones")
                    await hasta(
                        lambda: bool(textos_a(tel_z)) and any(t_ in BIENVENIDA_044 for t_ in textos_a(tel_z)),
                        40,
                    )
                    filas_z = en_crm(
                        "SELECT count(*) FROM crm.envio_programado WHERE asistente_id=%s AND plantilla LIKE 'leccion:%%'",
                        registro_z,
                    )[0][0]
                    verificar(
                        f"GC0 {sufi} con las lecciones apagadas en la campaña no se programa ninguna lección (la bienvenida sí sale)",
                        filas_z == 0 and any(t_ in BIENVENIDA_044 for t_ in textos_a(tel_z)), filas=filas_z,
                    )  # fmt: skip
                    r = admin("put", f"campanas/{camp}/lecciones/activas", json={"activas": True})
                    assert r.status_code == 200, r.text

                    # Persona D: marca sin testimonios; recibe el pedido de resumen y lo contesta: el bot no abre ningún pedido.
                    tel_d = telefono()
                    registro_d = await inscribirse(tel_d, "Dora Sin Testimonios")
                    await hasta(lambda: len(envios_con_proposito(tel_d, "LECCION")) >= 1, 60)
                    adelantar_fila(registro_d, 3, tel_d)
                    ok_pedido = await hasta(
                        lambda: len(envios_con_proposito(tel_d, "PEDIDO_RESUMEN")) == 1, 60
                    )
                    decir(tel_d, RESUMEN_044)
                    await correr()
                    await sincronizar()
                    pedidos_d = len(pedidos_de(tel_d))
                    testimonios_crm_d = en_crm(
                        "SELECT count(*) FROM crm.testimonio WHERE conversacion_ref=%s",
                        str(conversacion_de(tel_d)),
                    )[0][0]
                    verificar(
                        f"GC0 {sufi} con la marca sin pedir testimonios (nace apagada) y {{facts.testimonios}} ausente, contestar el pedido de resumen no abre ningún pedido ni testimonio",
                        ok_pedido and pedidos_d == 0 and testimonios_crm_d == 0 and "testimonios" not in publicada(),
                        pedidos=pedidos_d, testimonios_crm=testimonios_crm_d, facts=sorted(publicada()),
                    )  # fmt: skip
                    await poner_testimonios(True)
                    verificar(
                        f"G8 {sufi} encender «pedir testimonios» en la marca publica {{facts.testimonios.pedir}} para el bot",
                        (publicada().get("testimonios") or {}).get("pedir") is True, facts=publicada().get("testimonios"),
                    )  # fmt: skip

                    # ---- Persona A: responde la lección 1; la lección 2 sale YA como mensaje libre (A-03).
                    tel_a = telefono()
                    registro_a = await inscribirse(tel_a, "Ana Alumna")
                    leccion_a = lambda tel, ref: [  # noqa: E731
                        c for p_, r_, c in envios_con_proposito(tel, "LECCION") if r_ == ref
                    ]
                    ok1 = await hasta(
                        lambda: (
                            len(leccion_a(tel_a, "leccion:1")) == 2
                            and any(c.get("kind") == "audio" for c in leccion_a(tel_a, "leccion:1"))
                        ),
                        60,
                    )
                    await hasta(lambda: len([t_ for t_ in textos_a(tel_a) if t_ in BIENVENIDA_044]) >= 1, 30)
                    l1_a = leccion_a(tel_a, "leccion:1")
                    esperado_a = (
                        textos_leccion[indice_de_variante(3, f"{registro_a}:leccion:1")] + "\n\n" + pregunta1
                    )
                    verificar(
                        f"G5 {sufi} la lección 1 sale a su hora con la pregunta (y el audio detrás) y la lección 2 NO sale mientras A no responde",
                        ok1 and l1_a[0].get("body") == esperado_a and not leccion_a(tel_a, "leccion:2"),
                        l1=[c.get("body") or c.get("kind") for c in l1_a],
                    )  # fmt: skip
                    esperado_bienvenida = BIENVENIDA_044[indice_de_variante(3, f"{registro_a}:bienvenida:1")]
                    verificar(
                        f"G9 {sufi} la bienvenida con tres redacciones y la lección 1 llegan con la redacción que elige el hash de la persona (paridad con el CRM)",
                        esperado_bienvenida in textos_a(tel_a) and l1_a[0].get("body") == esperado_a,
                        bienvenida_esperada=esperado_bienvenida, recibidos=textos_a(tel_a)[:3],
                    )  # fmt: skip
                    pasar_un_dia(
                        tel_a
                    )  # la persona responde al día siguiente: el tope diario ya no cuenta lo de ayer
                    # Una cortesía: el bot la contesta sin pasar a una persona (ver el límite de «atencion_humana» en el docstring).
                    decir(tel_a, "Gracias.")
                    ok2 = await hasta(lambda: len(leccion_a(tel_a, "leccion:2")) == 1, 60)
                    l2_a = leccion_a(tel_a, "leccion:2")
                    esperado_l2 = (
                        textos_segunda[indice_de_variante(3, f"{registro_a}:leccion:2")] + "\n\n" + pregunta2
                    )
                    verificar(
                        f"G5 {sufi} (A-03) cuando la persona RESPONDE, la CRM libera la lección 2 ya, como mensaje normal (no plantilla)",
                        ok2 and l2_a[0]["type"] == "text" and l2_a[0]["body"] == esperado_l2
                        and en_crm("SELECT respondida_en IS NOT NULL FROM crm.leccion_avance WHERE asistente_id=%s AND orden=1", registro_a)[0][0] is True,
                        l2=l2_a, diagnostico=diagnostico(tel_a, registro_a),
                        atencion=bot_sql("SELECT c.atencion FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id WHERE i.interlocutor=%s", tel_a)[0]["atencion"],
                        avance=en_crm("SELECT orden, enviada_en IS NOT NULL, respondida_en IS NOT NULL FROM crm.leccion_avance WHERE asistente_id=%s", registro_a),
                        avisos=[dict(f) for f in bot_sql("SELECT entrega, intentos FROM leccion_aviso ORDER BY creada_en DESC LIMIT 3")],
                    )  # fmt: skip
                    await hasta(lambda: len(leccion_a(tel_a, "leccion:2")) == 1, 5)
                    verificar(
                        f"G5 {sufi} la lección sale una sola vez por persona y en orden (1 antes que 2)",
                        len(leccion_a(tel_a, "leccion:1")) == 2 and len(leccion_a(tel_a, "leccion:2")) == 1
                        and en_crm("SELECT count(*) FROM crm.envio_programado WHERE asistente_id=%s AND plantilla LIKE 'leccion:%%'", registro_a)[0][0] == 3,
                        lecciones=[(r_, c.get("kind") or c["type"]) for _, r_, c in envios_con_proposito(tel_a, "LECCION")],
                    )  # fmt: skip

                    # ---- Persona B: no responde. A las 24 h, recordatorio de la pregunta (una vez); 24 h después, la lección 2.
                    tel_b = telefono()
                    registro_b = await inscribirse(tel_b, "Beto Callado")
                    await hasta(lambda: len(leccion_a(tel_b, "leccion:1")) == 2, 60)
                    verificar(
                        f"G5 {sufi} la persona que no responde recibe la lección 1 y nada más (la lección 2 espera)",
                        not leccion_a(tel_b, "leccion:2"), lecciones=[r_ for _, r_, _ in envios_con_proposito(tel_b, "LECCION")],
                    )  # fmt: skip
                    en_crm_escribe(
                        "UPDATE crm.leccion_avance SET enviada_en=now()-interval '25 hours' WHERE asistente_id=%s AND orden=1",
                        registro_b,
                    )
                    adelantar_fila(registro_b, 2, tel_b)
                    ok_rec = await hasta(
                        lambda: len(leccion_a(tel_b, "leccion:1")) == 3, 60
                    )  # el recordatorio es otro mensaje de la lección 1
                    rec_b = leccion_a(tel_b, "leccion:1")[2:]
                    await hasta(lambda: False, 3)
                    verificar(
                        f"G5 {sufi} a las 24 h sin respuesta se le recuerda la pregunta de la lección 1, una sola vez; la lección 2 todavía no sale",
                        ok_rec and len(rec_b) == 1 and pregunta1 in rec_b[0].get("body", "")
                        and len(leccion_a(tel_b, "leccion:1")) == 3 and not leccion_a(tel_b, "leccion:2")
                        and en_crm("SELECT recordada_en IS NOT NULL FROM crm.leccion_avance WHERE asistente_id=%s AND orden=1", registro_b)[0][0] is True,
                        recordatorio=rec_b,
                    )  # fmt: skip
                    cerrar_ventana(tel_b)
                    en_crm_escribe(
                        "UPDATE crm.leccion_avance SET recordada_en=now()-interval '25 hours' WHERE asistente_id=%s AND orden=1",
                        registro_b,
                    )
                    adelantar_fila(registro_b, 2, tel_b)
                    ok_sig = await hasta(lambda: len(leccion_a(tel_b, "leccion:2")) == 1, 60)
                    l2_b = leccion_a(tel_b, "leccion:2")
                    verificar(
                        f"G5 {sufi} 24 h después del recordatorio sale la lección 2, con la plantilla de respaldo porque la ventana está cerrada",
                        ok_sig and l2_b[0]["type"] == "template" and l2_b[0]["name"] == "leccion_respaldo_e2e",
                        l2=l2_b, diagnostico=diagnostico(tel_b, registro_b),
                    )  # fmt: skip

                    # ---- Persona C: ventana cerrada al salir la lección de audio: aviso por plantilla; al responder llega el audio.
                    tel_c = telefono()
                    decir(tel_c, f"Hola, quiero info (c:{codigo})")
                    await correr()
                    cerrar_ventana(tel_c)
                    registro_c = None
                    if not pago:
                        registro_c = await inscribir_y_confirmar(
                            crm, ids["N0"], evento, dia, tel_c, "Carla Cerrada", True
                        )
                    else:
                        _, registro_c, ins_c = await inscribir_completo(
                            crm, ids["N0"], evento, dia, tel_c, "Carla Cerrada"
                        )
                        assert ins_c.instruccion_pago, ins_c
                        assert (
                            httpx.post(
                                base + f"/api/admin/simulador-pagos/{ins_c.instruccion_pago.codigo}/pagar",
                                json={"medio": "YAPE"},
                            ).text
                            == "PROCESADO"
                        )
                    ok_aviso = await hasta(lambda: len(leccion_a(tel_c, "leccion:1")) >= 1, 60)
                    await hasta(lambda: False, 3)
                    l1_c = leccion_a(tel_c, "leccion:1")
                    verificar(
                        f"G5 {sufi} lección de audio con la ventana cerrada: sale el aviso por plantilla y el audio NO sale todavía",
                        ok_aviso and len(l1_c) == 1 and l1_c[0]["type"] == "template" and l1_c[0]["name"] == "leccion_aviso_e2e"
                        and en_crm("SELECT count(*) FROM crm.leccion_pendiente WHERE asistente_id=%s AND entregada_en IS NULL", registro_c)[0][0] == 1,
                        recibido=l1_c,
                    )  # fmt: skip
                    tocar(tel_c, "leccion:ver", "Recibir clase", plantilla=True)
                    ok_audio = await hasta(
                        lambda: any(c.get("kind") == "audio" for c in leccion_a(tel_c, "leccion:1")), 60
                    )
                    decir(tel_c, "Gracias.")  # otro mensaje no repite el audio
                    await hasta(lambda: False, 8)
                    verificar(
                        f"G5 {sufi} al tocar «Recibir clase» el bot avisa al CRM y el audio llega como mensaje libre, una sola vez",
                        ok_audio and len([c for c in leccion_a(tel_c, "leccion:1") if c.get("kind") == "audio"]) == 1
                        and en_crm("SELECT count(*) FROM crm.leccion_pendiente WHERE asistente_id=%s AND entregada_en IS NOT NULL", registro_c)[0][0] == 1,
                        recibido=[c.get("kind") or c["type"] for c in leccion_a(tel_c, "leccion:1")], diagnostico=diagnostico(tel_c, registro_c),
                        pendientes=en_crm("SELECT leccion_id IS NOT NULL, entregada_en IS NOT NULL FROM crm.leccion_pendiente WHERE asistente_id=%s", registro_c),
                    )  # fmt: skip

                    # ---- G6: el pedido de resumen. A responde por texto; B por audio con el transcriptor falso; C por audio sin transcripción.
                    await hasta(
                        lambda: len(leccion_a(tel_c, "leccion:2")) >= 1, 40
                    )  # la lección 2 de C sale antes que su pedido
                    for tel_x, registro_x in ((tel_a, registro_a), (tel_b, registro_b), (tel_c, registro_c)):
                        adelantar_fila(registro_x, 3, tel_x)
                        await hasta(lambda t=tel_x: len(envios_con_proposito(t, "PEDIDO_RESUMEN")) == 1, 60)
                    pedido_a = envios_con_proposito(tel_a, "PEDIDO_RESUMEN")
                    esperado_pedido = [
                        "Gracias por participar. ¿Qué fue lo que más te movió?",
                        "¿Qué te llevas de la clase de hoy?",
                        "Cuéntanos qué fue lo que más te sirvió.",
                    ][indice_de_variante(3, f"{registro_a}:leccion:3")]
                    verificar(
                        f"G6 {sufi} el pedido de resumen sale por la agenda con propósito PEDIDO_RESUMEN y la redacción de la persona; no esperaba la respuesta de la lección anterior",
                        len(pedido_a) == 1 and pedido_a[0][2]["body"].startswith(esperado_pedido) and pedido_a[0][1] == "leccion:3",
                        pedido=pedido_a[0][2].get("body") if pedido_a else None,
                    )  # fmt: skip

                    pedido_b = envios_con_proposito(tel_b, "PEDIDO_RESUMEN")
                    verificar(
                        f"G6 {sufi} con la ventana cerrada el pedido de resumen sale por la plantilla de respaldo (nunca texto libre)",
                        len(pedido_b) == 1 and pedido_b[0][2]["type"] == "template" and pedido_b[0][2]["name"] == "leccion_respaldo_e2e",
                        pedido=pedido_b, diagnostico=diagnostico(tel_b, registro_b),
                    )  # fmt: skip

                    # A: texto → resumen guardado, respuesta con cita verificada, permiso con 3 botones.
                    decir(tel_a, RESUMEN_044)
                    con_botones_de_permiso = lambda tel: any(  # noqa: E731
                        c.get("type") == "interactive" and c["buttons"][0]["id"] == "permiso:con_nombre"
                        for c in salidas_a(tel)
                    )
                    await hasta(lambda: con_botones_de_permiso(tel_a), 60)
                    tras_a = [c for c in salidas_a(tel_a)]
                    cita_esperada = " ".join(RESUMEN_044.split()[:7])
                    pregunta_permiso = next(
                        (c for c in reversed(tras_a) if c.get("type") == "interactive"), {}
                    )
                    await hasta(
                        lambda: bool(
                            en_crm(
                                "SELECT 1 FROM crm.testimonio WHERE conversacion_ref=%s",
                                str(conversacion_de(tel_a)),
                            )
                        ),
                        40,
                    )
                    fila_a = en_crm(
                        "SELECT estado, resumen, permiso FROM crm.testimonio WHERE conversacion_ref=%s",
                        str(conversacion_de(tel_a)),
                    )
                    verificar(
                        f"G6 {sufi} la respuesta por texto se guarda como testimonio RESUMEN en el CRM y el agente falso contesta con una cita que es subcadena del resumen",
                        fila_a and fila_a[0][0] == "RESUMEN" and fila_a[0][1] == RESUMEN_044
                        and any(f"«{cita_esperada}»" in t_ for t_ in textos_a(tel_a)),
                        crm=fila_a, textos=textos_a(tel_a)[-3:],
                    )  # fmt: skip
                    verificar(
                        f"G7 {sufi} tras el resumen se pide el permiso con tres botones (con nombre, anónimo, no)",
                        pregunta_permiso.get("type") == "interactive"
                        and [b["id"] for b in pregunta_permiso["buttons"]] == ["permiso:con_nombre", "permiso:anonimo", "permiso:no"],
                        botones=pregunta_permiso.get("buttons"), textos=textos_a(tel_a)[-3:], estado_pedido=estado_de(tel_a),
                    )  # fmt: skip
                    tocar(tel_a, "permiso:con_nombre", "Sí, con mi nombre")
                    await hasta(
                        lambda: (
                            estado_de(tel_a) == "VIDEO_PEDIDO"
                            and any("¿Cómo estabas antes de empezar?" in t_ for t_ in textos_a(tel_a))
                        ),
                        60,
                    )
                    await hasta(
                        lambda: bool(
                            en_crm(
                                "SELECT 1 FROM crm.testimonio WHERE conversacion_ref=%s AND permiso='CON_NOMBRE'",
                                str(conversacion_de(tel_a)),
                            )
                        ),
                        40,
                    )
                    evidencia_bot = pedidos_de(tel_a)[0]["permiso_evidencia"] or {}
                    fila_a = en_crm(
                        "SELECT id, estado, permiso, nombre_publico, permiso_evidencia FROM crm.testimonio WHERE conversacion_ref=%s",
                        str(conversacion_de(tel_a)),
                    )
                    testimonio_a = fila_a[0][0] if fila_a else None
                    verificar(
                        f"G7 {sufi} el permiso «con mi nombre» queda con su evidencia y la versión de la pregunta, y llegan las tres preguntas del video",
                        fila_a and fila_a[0][2] == "CON_NOMBRE" and fila_a[0][3] and json.loads(fila_a[0][4] or "{}").get("version_pregunta") == "permiso-v1"
                        and evidencia_bot.get("version_pregunta") == "permiso-v1" and evidencia_bot.get("forma") == "boton"
                        and "¿Cómo estabas antes de empezar?" in textos_a(tel_a)[-1],
                        crm=fila_a[0][1:4] if fila_a else None, evidencia=evidencia_bot, ultimo=textos_a(tel_a)[-1],
                    )  # fmt: skip

                    # El video de 16 MB (justo el tope) se sube al CRM y queda privado.
                    video = b"\x00\x00\x00\x18ftypmp42" + bytes(16 * 1024 * 1024 - 12)
                    enviar_medio(tel_a, "video", "5001", "video/mp4", video)
                    await hasta(
                        lambda: (
                            estado_de(tel_a) == "VIDEO_RECIBIDO"
                            and textos_a(tel_a)[-1] in set(testimonio_dominio.TEXTOS["VIDEO_RECIBIDO"])
                        ),
                        120,
                    )
                    fila_v = en_crm(
                        "SELECT estado, archivo_bytes, archivo_mime, archivo_clave FROM crm.testimonio WHERE id=%s",
                        testimonio_a,
                    )[0]
                    banco_enlace = admin("get", f"testimonios/{testimonio_a}/archivo")
                    descargado = None
                    if banco_enlace.status_code == 200:
                        url_local = banco_enlace.json()["url"].replace("https://", "http://", 1)
                        descargado = httpx.get(url_local, timeout=120)
                        manipulado = httpx.get(
                            url_local[:-1] + ("0" if url_local[-1] != "0" else "1"), timeout=30
                        )
                    verificar(
                        f"G8 {sufi} el video de 16 MB se sube al CRM (estado con archivo), queda privado con enlace firmado que descarga y alterado da 404",
                        len(video) == 16 * 1024 * 1024 and fila_v[1] == 16 * 1024 * 1024 and fila_v[2] == "video/mp4" and descargado is not None
                        and descargado.status_code == 200 and descargado.content == video and manipulado.status_code == 404
                        and fila_v[0] in ("CON_ARCHIVO", "PUBLICABLE"),
                        estado_actual=fila_v[0], bytes=fila_v[1], enlace=banco_enlace.status_code,
                        sin_copia_en_el_bot=not any(p_.is_file() for p_ in (salida / "medios-privados").rglob("*")),
                    )  # fmt: skip

                    # B: audio con transcriptor falso → cita; «sí» a secas se repregunta; «no, gracias» → nada más.
                    enviar_medio(tel_b, "audio", "5002", "audio/ogg; codecs=opus", ogg_opus_044())
                    await hasta(lambda: con_botones_de_permiso(tel_b), 60)
                    verificar(
                        f"G6 {sufi} un audio de resumen con el transcriptor falso se transcribe, se guarda como RESUMEN por AUDIO y el agente cita una frase que está en lo dicho",
                        pedidos_de(tel_b) and pedidos_de(tel_b)[0]["resumen"] == RESUMEN_044 and pedidos_de(tel_b)[0]["resumen_via"] == "AUDIO"
                        and any(f"«{cita_esperada}»" in t_ for t_ in textos_a(tel_b)),
                        estado_pedido=estado_de(tel_b) if pedidos_de(tel_b) else None, textos=textos_a(tel_b)[-3:],
                    )  # fmt: skip
                    decir(tel_b, "sí")
                    await hasta(
                        lambda: textos_a(tel_b)[-1] in set(testimonio_dominio.TEXTOS["REPREGUNTAR"]), 40
                    )
                    repregunta = salidas_a(tel_b)[-1]
                    estado_tras_si = estado_de(tel_b)
                    verificar(
                        f"G7 {sufi} un «sí» a secas no otorga el permiso: se repregunta con los tres botones",
                        estado_tras_si == "PERMISO_PEDIDO" and repregunta.get("type") == "interactive" and len(repregunta["buttons"]) == 3,
                        estado_actual=estado_tras_si,
                    )  # fmt: skip
                    tocar(tel_b, "permiso:no", "No, gracias")
                    await hasta(
                        lambda: (
                            estado_de(tel_b) == "SIN_PERMISO"
                            and textos_a(tel_b)[-1] in set(testimonio_dominio.TEXTOS["AGRADECER_SIN_PERMISO"])
                        ),
                        60,
                    )
                    await hasta(
                        lambda: bool(
                            en_crm(
                                "SELECT 1 FROM crm.testimonio WHERE conversacion_ref=%s AND permiso='SIN_PERMISO'",
                                str(conversacion_de(tel_b)),
                            )
                        ),
                        40,
                    )
                    fila_b = en_crm(
                        "SELECT id, estado, permiso, nombre_publico FROM crm.testimonio WHERE conversacion_ref=%s",
                        str(conversacion_de(tel_b)),
                    )
                    testimonio_b = fila_b[0][0] if fila_b else None
                    verificar(
                        f"G7 {sufi} «no, gracias» deja SIN_PERMISO con su evidencia, sin nombre público, y el bot no pide nada más",
                        fila_b and fila_b[0][2] == "SIN_PERMISO" and fila_b[0][3] is None
                        and textos_a(tel_b)[-1] in set(testimonio_dominio.TEXTOS["AGRADECER_SIN_PERMISO"]),
                        crm=list(fila_b[0][1:]) if fila_b else None, ultimo=textos_a(tel_b)[-1],
                    )  # fmt: skip

                    # Nunca dado: aunque B mande un video después, no se guarda ni se pide nada más.
                    enviar_medio(
                        tel_b, "video", "5004", "video/mp4", b"\x00\x00\x00\x18ftypmp42" + bytes(2048)
                    )
                    await hasta(lambda: False, 6)
                    fila_b_video = en_crm(
                        "SELECT estado, permiso, archivo_bytes, archivo_clave FROM crm.testimonio WHERE id=%s",
                        testimonio_b,
                    )[0]
                    verificar(
                        f"G8 {sufi} quien nunca dio permiso («no, gracias») y manda un video igual: el video NO se guarda (ni en el CRM ni en el bot) y el estado sigue SIN_PERMISO",
                        fila_b_video[1] == "SIN_PERMISO" and fila_b_video[2] is None and fila_b_video[3] is None and estado_de(tel_b) == "SIN_PERMISO"
                        and admin("get", f"testimonios/{testimonio_b}/archivo").status_code == 404
                        and not any(p_.is_file() for p_ in (salida / "medios-privados").rglob("*") if "5004" in p_.name),
                        crm=list(fila_b_video), estado_bot=estado_de(tel_b),
                    )  # fmt: skip

                    # C: audio con la transcripción apagada → se pide por escrito y el pedido sigue abierto; cita inventada → respuesta fija.
                    medios.transcriptor = None  # transcripción apagada (stt_mode=disabled)
                    enviar_medio(tel_c, "audio", "5003", "audio/ogg; codecs=opus", ogg_opus_044())
                    await hasta(lambda: any("escrito" in t_.lower() for t_ in textos_a(tel_c)), 60)
                    pedido_c = pedidos_de(tel_c)
                    pase_c = bot_sql(
                        """SELECT c.atencion FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id WHERE i.interlocutor=%s""",
                        tel_c,
                    )[0]["atencion"]
                    verificar(
                        f"G6 {sufi} con un audio y la transcripción apagada el bot pide el resumen por escrito, no deriva a una persona y el pedido sigue abierto",
                        any("escrito" in t_.lower() for t_ in textos_a(tel_c)) and pase_c == "AUTOMATICA"
                        and (not pedido_c or pedido_c[0]["estado"] == "RESUMEN_PEDIDO"),
                        atencion=pase_c, estado_actual=pedido_c[0]["estado"] if pedido_c else None,
                    )  # fmt: skip
                    medios.transcriptor = transcriptor_falso
                    guion["modo"] = "inventado"
                    decir(tel_c, RESUMEN_044)
                    await hasta(lambda: pedidos_de(tel_c) and estado_de(tel_c) == "RESUMEN_RECIBIDO", 40)
                    guion["modo"] = "bueno"
                    await hasta(
                        lambda: (
                            bool(
                                en_crm(
                                    "SELECT 1 FROM crm.testimonio WHERE conversacion_ref=%s",
                                    str(conversacion_de(tel_c)),
                                )
                            )
                            and textos_a(tel_c)[-1] in set(testimonio_dominio.TEXTOS["GRACIAS_RESUMEN"])
                        ),
                        60,
                    )
                    fila_c = en_crm(
                        "SELECT id, estado, permiso FROM crm.testimonio WHERE conversacion_ref=%s",
                        str(conversacion_de(tel_c)),
                    )
                    verificar(
                        f"G6 {sufi} si el agente inventa una cita, el código la rechaza: sale la respuesta fija, el resumen igual se guarda y no se pide el permiso",
                        estado_de(tel_c) == "RESUMEN_RECIBIDO"
                        and "esto cambió mi vida" not in " ".join(textos_a(tel_c)) and bool(fila_c) and fila_c[0][1] == "RESUMEN"
                        and textos_a(tel_c)[-1] in set(testimonio_dominio.TEXTOS["GRACIAS_RESUMEN"]),
                        estado_bot=estado_de(tel_c), crm=list(fila_c[0][1:]) if fila_c else None,
                    )  # fmt: skip

                    # ---- G8: el banco sin teléfonos, solo con permiso y filtrado por marca; otra marca no se mezcla.
                    ref_otra = "e2e-otra-marca-" + secrets.token_hex(4)
                    ref_anonimo = "e2e-anonimo-" + secrets.token_hex(4)
                    evidencia = {
                        "texto": "Sí, anónimo",
                        "hora": datetime.now(UTC).isoformat(),
                        "version_pregunta": "permiso-v1",
                        "forma": "boton",
                    }
                    base_t = {"account_id": str(ids["N0"]), "referencia": "evento:e2e"}
                    otros = {}
                    for nombre_t, ref, marca_t, permiso in (
                        ("otra", ref_otra, otra.json()["id"], "CON_NOMBRE"),
                        ("anonimo", ref_anonimo, marca, "ANONIMO"),
                    ):
                        r1 = integracion(
                            "post",
                            "testimonios",
                            json=base_t
                            | {
                                "tipo": "RESUMEN",
                                "conversacion_ref": ref,
                                "marca_id": marca_t,
                                "resumen": "Una experiencia distinta.",
                                "telefono": "51999000999",
                            },
                        )
                        r2 = integracion(
                            "post",
                            "testimonios",
                            json=base_t
                            | {
                                "tipo": "PERMISO",
                                "conversacion_ref": ref,
                                "marca_id": marca_t,
                                "permiso": permiso,
                                "evidencia": evidencia,
                                **({"nombre_publico": "Persona Otra"} if permiso == "CON_NOMBRE" else {}),
                            },
                        )
                        otros[nombre_t] = (
                            r1.status_code,
                            r2.status_code,
                            r1.json().get("id") if r1.status_code < 300 else r1.text,
                        )
                    banco = admin("get", "testimonios", params={"marcaId": marca})
                    items = banco.json()["items"] if banco.status_code == 200 else []
                    todos_telefonos = [tel_a, tel_b, tel_c, tel_d, tel_z, "51999000999", rosa, luis, mario]
                    texto_banco = banco.text
                    ids_banco = {i["id"] for i in items}
                    verificar(
                        f"G8 {sufi} el banco filtrado por la marca devuelve solo testimonios con permiso de esa marca (con nombre y anónimo), sin el de otra marca, sin el SIN_PERMISO ni el solo resumen, y sin ningún teléfono",
                        banco.status_code == 200 and str(testimonio_a) in {str(x) for x in ids_banco} and str(testimonio_b) not in {str(x) for x in ids_banco}
                        and str(otros["otra"][2]) not in {str(x) for x in ids_banco} and str(otros["anonimo"][2]) in {str(x) for x in ids_banco}
                        and {i["permiso"] for i in items} <= {"CON_NOMBRE", "ANONIMO"} and {i["marcaId"] for i in items} == {marca}
                        and not any(t_ in texto_banco for t_ in todos_telefonos) and "+51" not in texto_banco
                        and next(i for i in items if str(i["id"]) == str(otros["anonimo"][2])).get("nombrePublico") is None,
                        entregas_directas=otros, items=len(items), permisos=sorted({i["permiso"] for i in items}),
                    )  # fmt: skip
                    sin_permiso_vista = admin(
                        "get", "testimonios", params={"marcaId": marca, "permiso": "TODOS"}
                    )
                    verificar(
                        f"G8 {sufi} ver los testimonios sin permiso exige poder administrar la marca: sin eso, 403",
                        sin_permiso_vista.status_code == 403, http=sin_permiso_vista.status_code,
                    )  # fmt: skip
                    sin_credencial = httpx.post(
                        base + "/api/integraciones/conversacion/v1/testimonios",
                        json={},
                        headers={"Idempotency-Key": str(nuevo_id())},
                        timeout=30,
                    )
                    sin_permiso_lectura = httpx.get(
                        base + "/api/integraciones/conversacion/v1/grupos/publicaciones/vencidas", timeout=30
                    )
                    verificar(
                        f"G8 {sufi} sin credencial de servicio la integración de testimonios y de publicaciones responde 401",
                        sin_credencial.status_code == 401 and sin_permiso_lectura.status_code == 401,
                        testimonios=sin_credencial.status_code, vencidas=sin_permiso_lectura.status_code,
                    )  # fmt: skip

                    # Revocar: por la consola (B no tiene permiso: lo hace A con video) y por un «no» posterior al permiso con video.
                    entrega_no = integracion(
                        "post",
                        "testimonios",
                        json=base_t
                        | {
                            "tipo": "PERMISO",
                            "conversacion_ref": str(conversacion_de(tel_a)),
                            "referencia": pedidos_de(tel_a)[0]["referencia"],
                            "permiso": "SIN_PERMISO",
                            "evidencia": evidencia | {"texto": "No, gracias"},
                        },
                    )
                    fila_rev = en_crm(
                        "SELECT estado, nombre_publico, revoca_en, borrar_archivo_antes_de FROM crm.testimonio WHERE id=%s",
                        testimonio_a,
                    )[0]
                    dias_borrado = (
                        (fila_rev[3] - fila_rev[2]).total_seconds() / 86400
                        if fila_rev[2] and fila_rev[3]
                        else None
                    )
                    banco_rev = admin("get", "testimonios", params={"marcaId": marca})
                    verificar(
                        f"G8 {sufi} quien dio permiso, subió su video y dice «no» pasa a REVOCADO, sin nombre, sale del banco y su video se borra a los 7 días",
                        entrega_no.status_code == 200 and fila_rev[0] == "REVOCADO" and fila_rev[1] is None and dias_borrado == 7.0
                        and str(testimonio_a) not in {str(i["id"]) for i in banco_rev.json()["items"]}
                        and admin("get", f"testimonios/{testimonio_a}/archivo").status_code == 404,
                        http=entrega_no.status_code, estado_actual=fila_rev[0], dias_para_borrar=dias_borrado,
                    )  # fmt: skip
                    r_rev = admin("post", f"testimonios/{otros['anonimo'][2]}/revocar")
                    banco_rev = admin("get", "testimonios", params={"marcaId": marca})
                    verificar(
                        f"G8 {sufi} revocar desde la consola oculta el testimonio del banco ya y repetirlo no cambia nada",
                        r_rev.status_code == 200 and r_rev.json()["estado"] == "REVOCADO"
                        and str(otros["anonimo"][2]) not in {str(i["id"]) for i in banco_rev.json()["items"]}
                        and admin("post", f"testimonios/{otros['anonimo'][2]}/revocar").json()["revision"] == r_rev.json()["revision"],
                        http=r_rev.status_code,
                    )  # fmt: skip

                    # ---- G9: el inventario de mensajes automáticos lista los emisores de la bienvenida, la lección y la publicación.
                    inventario = json.loads(
                        (ROOT / "contracts/mensajes-automaticos.json").read_text(encoding="utf-8")
                    )
                    ids_inv = {m["id"]: m for m in inventario["mensajes"]}
                    verificar(
                        f"G9 {sufi} contracts/mensajes-automaticos.json lista la bienvenida, la lección y la publicación con 3 variantes cada una",
                        all(ids_inv.get(i, {}).get("variantes") == 3 for i in ("bienvenida", "leccion", "publicacion_grupo")),
                        emisores=sorted(ids_inv)[:12],
                    )  # fmt: skip

                    # ---- Variantes del ritmo (spec 044, G5 a G7): sin nombre, pedido sin pregunta, baja y fuera de horario.
                    observacion_nombre = bot_sql(
                        """SELECT count(*) AS n FROM observacion o JOIN conversacion c ON c.id=o.conversacion_id
                        JOIN identidad_canal i ON i.id=c.identidad_id WHERE i.interlocutor=%s AND o.campo='nombre'""", tel_a,
                    )[0]["n"]  # fmt: skip
                    verificar(
                        f"G7 {sufi} quien da permiso «con mi nombre» sin haber dicho su nombre al bot se publica con el de su perfil de WhatsApp (no el de la inscripción)",
                        observacion_nombre == 0 and fila_a and fila_a[0][3] == "Persona 044",
                        nombre_publico=fila_a[0][3] if fila_a else None, observaciones_de_nombre=observacion_nombre,
                    )  # fmt: skip

                    texto_sin_pregunta = "Cuéntanos en un mensaje qué te llevas de la clase de hoy."
                    leccion4 = admin(
                        "post",
                        f"campanas/{camp}/lecciones",
                        json={
                            "orden": 4,
                            "dia": 0,
                            "hora": "09:00",
                            "tipo": "PEDIDO_RESUMEN",
                            "titulo": "Pedido sin pregunta",
                            "redacciones": [texto_sin_pregunta],
                            "pregunta": "",
                        },
                    )
                    assert leccion4.status_code == 201, leccion4.text
                    en_crm_escribe(
                        "UPDATE crm.leccion SET plantilla_respaldo='leccion_respaldo_e2e' WHERE campana_id=%s AND orden=4",
                        camp,
                    )
                    tel_e = telefono()
                    registro_e = await inscribirse(tel_e, "Eva Sin Pregunta")
                    await hasta(lambda: len(leccion_a(tel_e, "leccion:1")) >= 1, 60)
                    adelantar_fila(registro_e, 4, tel_e)
                    pedido_de_e = lambda: [  # noqa: E731
                        c for _, r_, c in envios_con_proposito(tel_e, "PEDIDO_RESUMEN") if r_ == "leccion:4"
                    ]
                    ok_sin = await hasta(lambda: len(pedido_de_e()) == 1, 60)
                    pedido_sin = pedido_de_e()
                    verificar(
                        f"G6 {sufi} un pedido de resumen SIN pregunta sale tal cual (sin pregunta pegada ni «None»), una vez, como mensaje normal con propósito PEDIDO_RESUMEN",
                        ok_sin and len(pedido_sin) == 1 and pedido_sin[0]["type"] == "text" and pedido_sin[0]["body"] == texto_sin_pregunta
                        and [p_ for p_, r_, _ in envios_con_proposito(tel_e) if r_ == "leccion:4"] == ["PEDIDO_RESUMEN"],
                        recibido=pedido_sin, diagnostico=diagnostico(tel_e, registro_e),
                    )  # fmt: skip

                    # Baja: quien pidió la baja antes de inscribirse no recibe bienvenida ni lecciones, aunque su hora llegue.
                    tel_f = telefono()
                    registro_f = await inscribirse(tel_f, "Fabio De Baja", baja=True)
                    await hasta(lambda: False, 8)
                    for orden_f in (1, 2, 3, 4):
                        adelantar_fila(registro_f, orden_f, tel_f)
                    await hasta(lambda: False, 10)
                    lecciones_f = [
                        (r_, c.get("kind") or c["type"]) for _, r_, c in envios_con_proposito(tel_f)
                    ]
                    verificar(
                        f"G5 {sufi} quien pidió la BAJA no recibe ni la bienvenida ni ninguna lección ni el pedido de resumen, aunque su hora llegue",
                        not lecciones_f and not any(t_ in BIENVENIDA_044 for t_ in textos_a(tel_f))
                        and not any(c.get("kind") == "audio" for c in salidas_a(tel_f)),
                        propositos=lecciones_f, textos=textos_a(tel_f), diagnostico=diagnostico(tel_f, registro_f),
                        supresion=en_crm("SELECT count(*) FROM crm.supresion_global WHERE telefono_normalizado=%s", "+" + tel_f)[0][0],
                    )  # fmt: skip

                    # Fuera de horario: el calendario de contacto retiene la lección (queda reprogramada con su motivo, reintenta cada
                    # 30 min y no sale); al abrir el horario sale una sola vez. El reloj del bot es el real: no se puede saltar al día siguiente.
                    ahora_lima = datetime.now(lima).replace(second=0, microsecond=0)
                    h_ini = (
                        ahora_lima.hour - 3 if ahora_lima.hour >= 3 else (ahora_lima.hour + 6) % 24
                    )  # la ventana ya pasó hoy (abre mañana) o falta rato
                    h_fin = f"{h_ini + 1:02d}:00" if h_ini < 23 else "23:59"
                    apertura = ahora_lima.replace(hour=h_ini, minute=0)
                    apertura = apertura if apertura > ahora_lima else apertura + timedelta(days=1)
                    bot_escribe(
                        "UPDATE calendario_contacto SET hora_inicio=%s,hora_fin=%s,revision=revision+1 WHERE cuenta_id=%s",
                        f"{h_ini:02d}:00",
                        h_fin,
                        ids["N0"],
                    )
                    tel_h = telefono()
                    registro_h = await inscribirse(tel_h, "Hilda De Noche")
                    fila_leccion_1 = lambda: en_crm(  # noqa: E731
                        "SELECT estado, motivo, send_at FROM crm.envio_programado WHERE asistente_id=%s AND plantilla='leccion:1'",
                        registro_h,
                    )
                    adelantar_fila(registro_h, 1, tel_h)
                    await hasta(
                        lambda: (
                            bool(fila_leccion_1())
                            and "calendario_fuera_de_horario" in (fila_leccion_1()[0][1] or "")
                        ),
                        40,
                    )
                    await hasta(lambda: False, 5)
                    retenida = fila_leccion_1()[0]
                    sin_salir_h = not envios_con_proposito(tel_h, "LECCION") and not any(
                        t_ in BIENVENIDA_044 for t_ in textos_a(tel_h)
                    )
                    bot_escribe(CALENDARIO_ABIERTO, ids["N0"])  # llega la apertura del horario
                    adelantar_fila(registro_h, 1, tel_h)
                    ok_h = await hasta(lambda: len(leccion_a(tel_h, "leccion:1")) >= 1, 60)
                    await hasta(lambda: False, 5)
                    salidas_h = leccion_a(tel_h, "leccion:1")
                    verificar(
                        f"G5 {sufi} fuera del horario de contacto la lección no sale: queda retenida con su motivo (calendario_fuera_de_horario) y reprogramada hacia delante "
                        f"(la apertura sería {'mañana' if apertura.date() > ahora_lima.date() else 'hoy'} {h_ini:02d}:00, Lima); al abrir el horario sale una sola vez",
                        sin_salir_h and retenida[0] == "PENDIENTE" and "calendario_fuera_de_horario" in (retenida[1] or "")
                        and retenida[2] > datetime.now(UTC) and ok_h and len([c for c in salidas_h if c.get("type") == "text"]) == 1,
                        retenida=[str(x) for x in retenida], salidas=[c.get("kind") or c["type"] for c in salidas_h],
                        diagnostico=diagnostico(tel_h, registro_h),
                    )  # fmt: skip
        return resultados
    except Exception:
        import traceback

        # Un fallo del escenario no esconde lo que ya se comprobó: queda como un caso más.
        verificar("ESCENARIO se interrumpió antes de terminar", False, traza=traceback.format_exc()[-1800:])
        return resultados
    finally:
        for cid in campanas:
            try:
                httpx.post(base + f"/api/admin/campanas/{cid}/archivar", timeout=10)
            except httpx.HTTPError:
                pass
        for mid in marcas:
            try:
                httpx.post(base + f"/api/admin/marcas/{mid}/archivar", timeout=10)
            except httpx.HTTPError:
                pass
        if servidor:
            servidor.should_exit = True
        if proceso and proceso.poll() is None:
            proceso.terminate()
            try:
                proceso.wait(timeout=10)
            except subprocess.TimeoutExpired:
                proceso.kill()
                proceso.wait(timeout=5)
        store.cerrar()
        with psycopg.connect(BOT_DB, autocommit=True) as con:
            con.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(settings.database_schema)))


def main():
    if not JAR.exists():
        raise SystemExit("Primero compile el JAR local con ./mvnw -o -DskipTests package")
    cuenta, evento, dias = nuevo_id(), nuevo_id(), [nuevo_id(), nuevo_id()]
    evento_pago, dias_pago = nuevo_id(), [nuevo_id(), nuevo_id()]
    evento_rec, dias_rec = nuevo_id(), [nuevo_id()]
    evento_crm, dias_crm = nuevo_id(), [nuevo_id()]
    evento_dl, slug_dl = nuevo_id(), "ensayo-diario-" + secrets.token_hex(3)
    evento_dp, slug_dp = nuevo_id(), "ensayo-diariop-" + secrets.token_hex(3)
    # Cupos (spec 023): un evento por escenario, cada uno con sus campañas.
    cupos_ev = {
        n: nuevo_id()
        for n in (
            "concurrente",
            "a_tiempo",
            "gratuito",
            "dos_campanas",
            "sin_cupos",
            "vencimiento",
            "ultimo_segundo",
            "x_yape",
            "x_cambio",
            "x_cip_tarde",
            "x_captura",
        )
    }
    evento_met, dias_met = nuevo_id(), [nuevo_id()]
    niubiz = NiubizFalso()
    solo_un_dia = (nuevo_id(), "".join(secrets.choice("23456789abcdefghjkmnpqrstvwxyz") for _ in range(8)), 4)
    salida = ROOT / "conversation-service/.e2e-artifacts" / ("crm-http-" + str(nuevo_id()))
    salida.mkdir(parents=True)
    if sys.argv[1:2] == ["exportar-contactos"]:
        # Solo la exportación (spec 024); opcional: cantidad de personas para medir la carga (5000 en T023).
        carga = int(sys.argv[2]) if len(sys.argv) > 2 else 0
        print(json.dumps(asyncio.run(probar_exportar_contactos(salida, carga)), ensure_ascii=False, indent=2))
        return
    if sys.argv[1:] == ["numeros"]:
        # Solo los varios números de WhatsApp (spec 025).
        print(json.dumps(asyncio.run(probar_numeros(salida)), ensure_ascii=False, indent=2))
        return
    if sys.argv[1:] == ["interesados"]:
        # Solo los interesados de la landing (spec 026).
        print(json.dumps(asyncio.run(probar_interesados(salida)), ensure_ascii=False, indent=2))
        return
    if sys.argv[1:] == ["invitaciones"]:
        # Solo las invitaciones a eventos para quien ya escribió al número (spec 034).
        print(json.dumps(asyncio.run(probar_invitaciones(salida)), ensure_ascii=False, indent=2))
        return
    if sys.argv[1:] == ["difusion"]:
        # Solo la difusión con plantilla: importar listas, público, envío por el bot, invitaciones, baja (spec 046, D1 a D7).
        casos = asyncio.run(probar_difusion(salida))
        fallidos = [c for c in casos if c["estado"] != "APROBADO"]
        print(
            json.dumps(
                {"resultado": "FALLIDO" if fallidos else "APROBADO", "casos": casos},
                ensure_ascii=False,
                indent=2,
                default=str,
            )
        )
        sys.exit(1 if fallidos else 0)
    if sys.argv[1:] == ["entrada-por-frase"]:
        # Solo la entrada por frase y las etapas (spec 037, R1–R3).
        casos = asyncio.run(probar_entrada_por_frase(salida))
        fallidos = [c for c in casos if c["estado"] != "APROBADO"]
        print(
            json.dumps(
                {"resultado": "FALLIDO" if fallidos else "APROBADO", "casos": casos},
                ensure_ascii=False,
                indent=2,
            )
        )
        sys.exit(1 if fallidos else 0)
    if sys.argv[1:] == ["marcas-numeros"]:
        # Solo marcas, números y asistente por número (spec 038, M1 a M8).
        casos = asyncio.run(probar_marcas_numeros(salida))
        fallidos = [c for c in casos if c["estado"] != "APROBADO"]
        print(
            json.dumps(
                {"resultado": "FALLIDO" if fallidos else "APROBADO", "casos": casos},
                ensure_ascii=False,
                indent=2,
            )
        )
        sys.exit(1 if fallidos else 0)
    if sys.argv[1:] == ["variables-playbooks-flujos"]:
        # Solo variables, playbooks de fábrica y flujos simples (spec 039, C5, C4 y R4: V1 a V11).
        casos = asyncio.run(probar_variables_playbooks_flujos(salida))
        fallidos = [c for c in casos if c["estado"] != "APROBADO"]
        print(
            json.dumps(
                {"resultado": "FALLIDO" if fallidos else "APROBADO", "casos": casos},
                ensure_ascii=False,
                indent=2,
                default=str,
            )
        )
        sys.exit(1 if fallidos else 0)
    if sys.argv[1:] == ["material-agenda-clientes"]:
        # Solo material, agendas de citas y clientes (spec 040, C6, C7 y C8: M1-M5, A1-A6, C1-C4 y K1).
        casos = asyncio.run(probar_material_agenda_clientes(salida))
        fallidos = [c for c in casos if c["estado"] != "APROBADO"]
        print(
            json.dumps(
                {"resultado": "FALLIDO" if fallidos else "APROBADO", "casos": casos},
                ensure_ascii=False,
                indent=2,
                default=str,
            )
        )
        sys.exit(1 if fallidos else 0)
    if sys.argv[1:] == ["agente-ia"]:
        # Solo el agente conversacional con IA, con el modelo falso (spec 041, R10 a R17 y guardas).
        casos = asyncio.run(probar_agente_ia(salida))
        fallidos = [c for c in casos if c["estado"] != "APROBADO"]
        print(
            json.dumps(
                {"resultado": "FALLIDO" if fallidos else "APROBADO", "casos": casos},
                ensure_ascii=False,
                indent=2,
                default=str,
            )
        )
        sys.exit(1 if fallidos else 0)
    if sys.argv[1:] == ["grupos-clases"]:
        # Solo grupos, clases y testimonios: calendario, publicador, lecciones (A-03), resumen, permiso, video y variantes (spec 044, G1 a G9).
        casos = asyncio.run(probar_grupos_clases(salida))
        fallidos = [c for c in casos if c["estado"] != "APROBADO"]
        (salida / "grupos-clases.json").write_text(
            json.dumps(
                {"resultado": "FALLIDO" if fallidos else "APROBADO", "casos": casos},
                ensure_ascii=False,
                indent=2,
                default=str,
            ),
            encoding="utf-8",
        )
        print(
            json.dumps(
                {"resultado": "FALLIDO" if fallidos else "APROBADO", "casos": casos},
                ensure_ascii=False,
                indent=2,
                default=str,
            )
        )
        sys.exit(1 if fallidos else 0)
    if sys.argv[1:] == ["coach"]:
        # Solo el coach: puntaje, A/B, informe, revertir y tablero (spec 043, R24 a R28).
        casos = asyncio.run(probar_coach(salida))
        fallidos = [c for c in casos if c["estado"] != "APROBADO"]
        print(
            json.dumps(
                {"resultado": "FALLIDO" if fallidos else "APROBADO", "casos": casos},
                ensure_ascii=False,
                indent=2,
                default=str,
            )
        )
        sys.exit(1 if fallidos else 0)
    if sys.argv[1:] == ["cierre"]:
        # Solo el cierre del sprint 3: pase a humano, alertas, VIP, capturas de pago y agenda de Kelin (spec 042, R19 a R23).
        casos = asyncio.run(probar_cierre(salida))
        fallidos = [c for c in casos if c["estado"] != "APROBADO"]
        print(
            json.dumps(
                {"resultado": "FALLIDO" if fallidos else "APROBADO", "casos": casos},
                ensure_ascii=False,
                indent=2,
                default=str,
            )
        )
        sys.exit(1 if fallidos else 0)
    if sys.argv[1:] == ["seguimiento-recorrido"]:
        # Solo el seguimiento a quien no responde (spec 036, R5 a R9).
        informe = asyncio.run(probar_seguimiento_recorrido(salida))
        print(json.dumps(informe, ensure_ascii=False, indent=2, default=str))
        sys.exit(1 if informe["fallos"] else 0)
    if sys.argv[1:] == ["seguimiento"]:
        # Solo la calificación y el seguimiento de interesados (spec 031).
        print(json.dumps(asyncio.run(probar_seguimiento(salida)), ensure_ascii=False, indent=2))
        return
    if sys.argv[1:] == ["marcas"]:
        # Solo las marcas en eventos, campañas y atribución (spec 029, fase 2).
        print(json.dumps(asyncio.run(probar_marcas(salida)), ensure_ascii=False, indent=2))
        return
    if sys.argv[1:] == ["bienvenida"]:
        # Solo la bienvenida (spec 019): útil al iterar; la corrida completa las trae todas.
        print(json.dumps(asyncio.run(probar_bienvenida(salida)), ensure_ascii=False, indent=2))
        return
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        puerto = sock.getsockname()[1]
    permisos = [
        {
            "token_sha256": hashlib.sha256(TOKEN.encode()).hexdigest(),
            "ambito": "renaser-http-ficticio",
            "cuentas": [str(cuenta)],
            "eventos": [
                str(evento),
                str(evento_pago),
                str(evento_rec),
                str(evento_crm),
                str(evento_dl),
                str(evento_dp),
                *map(str, cupos_ev.values()),
                str(evento_met),
            ],
            "scopes": [
                "crm:identity",
                "crm:operations",
                "crm:operations:read",
                "crm:records:read",
                "crm:attendance:read",
                "crm:tickets:read",
                "crm:capture",
                "crm:capture:read",
            ],
        }
    ]
    args = argumentos_crm(
        puerto,
        salida,
        permisos,
        extra=(
            # Spec 023: reserva de 12 s con link y 25 s con CIP (en producción 10 y 60 min); tarea cada 1 s.
            "--renaser.cupos.reserva-link=12s",
            "--renaser.cupos.reserva-cip=25s",
            "--renaser.cupos.soltar-intervalo-ms=1000",
            # Niubiz (spec 022): el adaptador habla con el Niubiz falso de esta prueba, nunca con el real.
            "--renaser.pagos.niubiz.habilitado=true",
            f"--renaser.pagos.niubiz.url-seguridad={niubiz.url}",
            f"--renaser.pagos.niubiz.url-ordenes={niubiz.url}",
            "--renaser.pagos.niubiz.url-comercio=https://comercio.prueba",
            "--renaser.pagos.niubiz.ruc=20123456789",
            "--renaser.pagos.niubiz.correo-cip=pagos@comercio.prueba",
            f"--NIUBIZ_E2E_USUARIO={NIUBIZ_USUARIO}",
            f"--NIUBIZ_E2E_CLAVE={NIUBIZ_CLAVE}",
            f"--NIUBIZ_E2E_MERCHANT_ID={NIUBIZ_MERCHANT}",
            f"--NIUBIZ_E2E_TOKEN_AVISO_CIP={TOKEN_AVISO_CIP}",
        ),
    )
    proceso = None
    with (salida / "java.log").open("w") as log:
        try:
            proceso = subprocess.Popen(
                args,
                cwd=ROOT,
                stdout=log,
                stderr=subprocess.STDOUT,
                env={
                    "PATH": os.environ.get("PATH", "/usr/bin:/bin"),
                    "LANG": "C.UTF-8",
                    "TZ": "America/Lima",
                },
            )
            base = f"http://127.0.0.1:{puerto}"
            inicio = time.monotonic()
            while time.monotonic() - inicio < 60:
                if proceso.poll() is not None:
                    raise RuntimeError("Java terminó antes de estar listo; revise el log local")
                try:
                    if httpx.get(base + "/actuator/health", timeout=1).status_code == 200:
                        break
                except httpx.TransportError:
                    pass
                time.sleep(0.2)
            else:
                raise RuntimeError("Java no inició dentro del límite de ensayo")
            with psycopg.connect(DB) as con:
                con.execute(
                    """INSERT INTO crm.evento (id, slug, nombre, sede, cierre_registro_min,
                            tope_mensajes_dia, zona_horaria, creado_en, inscripcion_whatsapp, config_en_crm)
                            VALUES (%s,%s,'Evento HTTP ficticio','Local de ensayo',
                                    15,10,'America/Lima',now(),true,true)""",
                    (evento, "ensayo-http-" + str(evento)),
                )
                for i, dia in enumerate(dias):
                    con.execute(
                        """INSERT INTO crm.dia_evento(id,evento_id,fecha,inicio,fin)
                                 VALUES(%s,%s,%s,'09:00','18:00')""",
                        (dia, evento, (datetime.now() + timedelta(days=3 + i)).date()),
                    )
                # Campaña ficticia con código aleatorio (el código es único en toda la base).
                codigo = "".join(secrets.choice("0123456789abcdefghjkmnpqrstvwxyz") for _ in range(8))
                campana = nuevo_id()
                con.execute(
                    """INSERT INTO crm.campana (id, evento_id, dia_evento_id, nombre, codigo, estado,
                    ruta_activa, creado_por, creado_en, actualizado_en)
                    VALUES (%s,%s,%s,'Campaña HTTP ficticia',%s,'ACTIVA',false,'ensayo',now(),now())""",
                    (campana, evento, dias[0], codigo),
                )
                con.execute(
                    "INSERT INTO crm.campana_dia (campana_id, dia_evento_id) VALUES (%s,%s)",
                    (campana, dias[0]),
                )
                # Evento de pago: su única campaña es de pago, así que inscribirse sin código exige pago (R0).
                slug_pago = "ensayo-pago-" + str(evento_pago)
                con.execute(
                    """INSERT INTO crm.evento (id, slug, nombre, sede, cierre_registro_min,
                            tope_mensajes_dia, zona_horaria, creado_en, inscripcion_whatsapp, config_en_crm)
                            VALUES (%s,%s,'Evento de pago ficticio','Local de ensayo',
                                    15,10,'America/Lima',now(),true,true)""",
                    (evento_pago, slug_pago),
                )
                for i, dia in enumerate(dias_pago):
                    con.execute(
                        """INSERT INTO crm.dia_evento(id,evento_id,fecha,inicio,fin)
                                 VALUES(%s,%s,%s,'09:00','18:00')""",
                        (dia, evento_pago, (datetime.now() + timedelta(days=3 + i)).date()),
                    )
                codigo_pago = "".join(secrets.choice("0123456789abcdefghjkmnpqrstvwxyz") for _ in range(8))
                con.execute(
                    """INSERT INTO crm.campana (id, evento_id, dia_evento_id, nombre, codigo, estado,
                    ruta_activa, creado_por, creado_en, actualizado_en, acceso, precio, moneda, enlace_pago)
                    VALUES (%s,%s,%s,'Campaña de pago ficticia',%s,'ACTIVA',false,'ensayo',now(),now(),
                            'PAGO',30.00,'PEN','https://pago.example/ficticio')""",
                    (nuevo_id(), evento_pago, dias_pago[0], codigo_pago),
                )
                # Evento gratuito que recuerda también a quien no confirma (V44).
                con.execute(
                    """INSERT INTO crm.evento (id, slug, nombre, sede, cierre_registro_min, tope_mensajes_dia,
                            zona_horaria, creado_en, inscripcion_whatsapp, config_en_crm,
                            recordar_sin_confirmar)
                            VALUES (%s,%s,'Evento que recuerda','Local de ensayo',15,10,'America/Lima',now(),
                                    true,true,true)""",
                    (evento_rec, "ensayo-rec-" + str(evento_rec)),
                )
                con.execute(
                    """INSERT INTO crm.dia_evento(id,evento_id,fecha,inicio,fin)
                             VALUES(%s,%s,%s,'09:00','18:00')""",
                    (dias_rec[0], evento_rec, (datetime.now() + timedelta(days=3)).date()),
                )
                # Evento cuya única campaña cobra con el CRM (spec 018), S/ 30.00, sin enlace.
                con.execute(
                    """INSERT INTO crm.evento (id, slug, nombre, sede, cierre_registro_min, tope_mensajes_dia,
                            zona_horaria, creado_en, inscripcion_whatsapp, config_en_crm)
                            VALUES (%s,%s,'Evento cobrado por el CRM','Local de ensayo',15,10,'America/Lima',
                                    now(),true,true)""",
                    (evento_crm, "ensayo-crm-" + str(evento_crm)),
                )
                con.execute(
                    """INSERT INTO crm.dia_evento(id,evento_id,fecha,inicio,fin)
                             VALUES(%s,%s,%s,'09:00','18:00')""",
                    (dias_crm[0], evento_crm, (datetime.now() + timedelta(days=3)).date()),
                )
                con.execute(
                    """INSERT INTO crm.campana (id, evento_id, dia_evento_id, nombre, codigo, estado,
                    ruta_activa, creado_por, creado_en, actualizado_en, acceso, precio, moneda, modo_cobro)
                    VALUES (%s,%s,%s,'Campaña cobrada por el CRM',%s,'ACTIVA',false,'ensayo',now(),now(),
                            'PAGO',30.00,'PEN','CRM')""",
                    (
                        nuevo_id(),
                        evento_crm,
                        dias_crm[0],
                        "".join(secrets.choice("23456789abcdefghjkmnpqrstvwxyz") for _ in range(8)),
                    ),
                )
                # Evento cobrado por el CRM con Niubiz (spec 022), S/ 30.00.
                con.execute(
                    """INSERT INTO crm.evento (id, slug, nombre, sede, cierre_registro_min, tope_mensajes_dia,
                            zona_horaria, creado_en, inscripcion_whatsapp, config_en_crm)
                            VALUES (%s,%s,'Evento con métodos de pago','Local de ensayo',15,10,'America/Lima',
                                    now(),true,true)""",
                    (evento_met, "ensayo-met-" + str(evento_met)),
                )
                con.execute(
                    """INSERT INTO crm.dia_evento(id,evento_id,fecha,inicio,fin)
                             VALUES(%s,%s,%s,'09:00','18:00')""",
                    (dias_met[0], evento_met, (datetime.now() + timedelta(days=3)).date()),
                )
                con.execute(
                    """INSERT INTO crm.campana (id, evento_id, dia_evento_id, nombre, codigo, estado,
                    ruta_activa, creado_por, creado_en, actualizado_en, acceso, precio, moneda, modo_cobro)
                    VALUES (%s,%s,%s,'Campaña con métodos de pago',%s,'ACTIVA',false,'ensayo',now(),now(),
                            'PAGO',30.00,'PEN','CRM')""",
                    (
                        nuevo_id(),
                        evento_met,
                        dias_met[0],
                        "".join(secrets.choice("23456789abcdefghjkmnpqrstvwxyz") for _ in range(8)),
                    ),
                )
                # Eventos diarios de 7 días (spec 020): uno gratuito que recuerda y otro que cobra el CRM.
                dias_dl = crear_evento_diario(
                    con, evento_dl, slug_dl, "Evento diario gratuito", recordar=True, solo_un_dia=solo_un_dia
                )
                dias_dp = crear_evento_diario(con, evento_dp, slug_dp, "Evento diario de pago", pago=True)
                camp_a, camp_b, camp_c = nuevo_id(), nuevo_id(), nuevo_id()
                escenarios = {
                    "concurrente": (cupos_ev["concurrente"], camp_c, None),
                    "a_tiempo": (cupos_ev["a_tiempo"], nuevo_id(), None),
                    "gratuito": (cupos_ev["gratuito"], nuevo_id(), None),
                    "dos_campanas": (cupos_ev["dos_campanas"], (camp_a, camp_b), None),
                    "sin_cupos": (cupos_ev["sin_cupos"], nuevo_id(), None),
                    "vencimiento": (cupos_ev["vencimiento"], nuevo_id(), None),
                    "ultimo_segundo": (cupos_ev["ultimo_segundo"], nuevo_id(), None),
                    **{
                        k: (cupos_ev[k], nuevo_id(), None)
                        for k in ("x_yape", "x_cambio", "x_cip_tarde", "x_captura")
                    },
                }
                definiciones = {
                    "concurrente": [(camp_c, "Campaña de 18 cupos", 18, "30.00")],
                    "a_tiempo": [(escenarios["a_tiempo"][1], "Campaña con 2 cupos", 2, "30.00")],
                    "gratuito": [(escenarios["gratuito"][1], "Campaña gratuita de 2 cupos", 2, None)],
                    "dos_campanas": [(camp_a, "Cupos A", 2, "30.00"), (camp_b, "Cupos B", 3, "30.00")],
                    "sin_cupos": [(escenarios["sin_cupos"][1], "Campaña sin cupos", None, "30.00")],
                    "vencimiento": [(escenarios["vencimiento"][1], "Campaña que vence", 2, "30.00")],
                    "ultimo_segundo": [(escenarios["ultimo_segundo"][1], "Campaña de 1 cupo", 1, "30.00")],
                    **{
                        k: [(escenarios[k][1], "Campaña cruzada " + k, 1, "30.00")]
                        for k in ("x_yape", "x_cambio", "x_cip_tarde", "x_captura")
                    },
                }
                for nombre, campanas_ev in definiciones.items():
                    dia_ev = crear_evento_con_cupos(con, cupos_ev[nombre], "Evento " + nombre, campanas_ev)
                    escenarios[nombre] = (escenarios[nombre][0], escenarios[nombre][1], dia_ev)
            resultados = asyncio.run(probar(base, cuenta, evento, dias))
            resultados.extend(asyncio.run(probar_recorrido(base, cuenta, evento, dias)))
            resultados.extend(asyncio.run(probar_campana(base, cuenta, evento, dias, codigo)))
            resultados.extend(asyncio.run(probar_flujos(base, cuenta, evento, dias)))
            resultados.extend(asyncio.run(probar_pago(base, cuenta, evento_pago, dias_pago, slug_pago)))
            resultados.extend(asyncio.run(probar_recordatorios(base, cuenta, evento_rec, dias_rec)))
            resultados.extend(asyncio.run(probar_cobro_crm(base, cuenta, evento_crm, dias_crm)))
            resultados.extend(
                asyncio.run(
                    probar_evento_diario(
                        base,
                        cuenta,
                        (evento_dl, slug_dl, dias_dl),
                        (evento_dp, slug_dp, dias_dp),
                        solo_un_dia,
                    )
                )
            )
            resultados.extend(asyncio.run(probar_cupos(base, cuenta, escenarios)))
            resultados.extend(asyncio.run(probar_bienvenida(salida)))
            resultados.extend(asyncio.run(probar_exportar_contactos(salida)))
            resultados.extend(
                asyncio.run(
                    probar_metodos_de_pago(
                        base,
                        cuenta,
                        evento_met,
                        dias_met,
                        evento,
                        dias,
                        niubiz,
                        {k: v for k, v in escenarios.items() if k.startswith("x_")},
                    )
                )
            )
            resumen = {
                "resultado": "APROBADO",
                "casos": resultados,
                "pid_java": proceso.pid,
                "puerto_http": puerto,
                "postgres": f"127.0.0.1:{PG_CRM}/{NOMBRE_CRM_DB}",
                "cuenta_ficticia": str(cuenta),
                "evento_ficticio": str(evento),
                "whatsapp": "fake",
                "modelo": "fake",
                "limites": [
                    "Catálogo aprobado sembrado como fixture; no acredita sincronización ni menú heredado.",
                    "Consentimiento presentado por operador mediante la API de conversación.",
                    "Se verifica reemisión, invalidación de ticket y entrega de la imagen QR privada "
                    "al canal fake (bytes PNG del CRM); no acredita entrega en WhatsApp real.",
                    "Bienvenida (spec 019): el enlace sale con https (lo exige el contrato del bot) hacia el "
                    "loopback y se descarga por http; Meta real no descarga nada aquí.",
                ],
            }
            (salida / "resumen.json").write_text(json.dumps(resumen, ensure_ascii=False, indent=2) + "\n")
            print(json.dumps(resumen, ensure_ascii=False, indent=2))
            print("Evidencia local:", salida)
        finally:
            if proceso and proceso.poll() is None:
                proceso.terminate()
                try:
                    proceso.wait(timeout=10)
                except subprocess.TimeoutExpired:
                    proceso.kill()
                    proceso.wait(timeout=5)


if __name__ == "__main__":
    main()
