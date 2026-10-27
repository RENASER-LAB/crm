"""T049: recorridos de paridad del camino nuevo que no cubría la matriz (PAR-02, PAR-05, PAR-11).

Todo entra por el webhook firmado del servicio, pasa por turnos y sale por MetaFake: es el mismo
camino que tendrá el número en NUEVO, con modelo y CRM ficticios.
"""

import hashlib
import hmac
import json
import time

import pytest
from fastapi.testclient import TestClient
from test_inscripcion_automatica import (
    CONSENTIMIENTO,
    CRMFicticio,
    SinModelo,
    despachar,
    drenar,
    publicar,
    salientes,
)

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.modelos import nuevo_id
from renaser_conversacion.dominio.operaciones import PEDIR_NOMBRE, HerramientasNegocio
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.workers.turnos import Turnos

PERSONA = "51999999001"


def mensaje(tipo="text", texto="", opcion=None, remitente=PERSONA):
    m = {
        "id": "wamid.par." + nuevo_id().hex,
        "from": remitente,
        "timestamp": str(int(time.time())),
        "type": tipo,
    }
    if tipo == "text":
        m["text"] = {"body": texto}
    else:
        clase, (identificador, titulo) = opcion
        m["interactive"] = {"type": clase, clase: {"id": identificador, "title": titulo}}
    return m


def webhook(client, almacen, *mensajes):
    raw = json.dumps(
        {
            "object": "whatsapp_business_account",
            "entry": [
                {
                    "changes": [
                        {
                            "field": "messages",
                            "value": {"metadata": {"phone_number_id": "111"}, "messages": list(mensajes)},
                        }
                    ]
                }
            ],
        }  # fmt: skip
    ).encode()
    firma = hmac.new(almacen.settings.meta_app_secret.get_secret_value().encode(), raw, hashlib.sha256)
    r = client.post(
        "/webhooks/whatsapp", content=raw, headers={"x-hub-signature-256": "sha256=" + firma.hexdigest()}
    )
    assert r.status_code == 200, r.text
    return r.json()


@pytest.fixture
def client(almacen, cuenta):
    with TestClient(crear_app(almacen.settings, almacen)) as cliente:
        yield cliente


@pytest.mark.asyncio
async def test_par05_mas_de_tres_eventos_van_en_lista_y_la_fila_elegida_ofrece_ese_evento(
    almacen, cuenta, client
):
    publicados = [
        publicar(
            almacen, cuenta, entidad=f"evento:{i}", nombre=f"Taller ficticio {i}", slug=f"taller-{i}-26"
        )[0]
        for i in range(5)
    ]
    crm, canal = CRMFicticio(cuenta["id"]), MetaFake()
    turnos = Turnos(almacen, SinModelo(), HerramientasNegocio(almacen, crm))
    webhook(client, almacen, mensaje(texto="Quiero inscribirme"))
    await turnos.una_vez()
    assert salientes(almacen)[-1]["texto"] == PEDIR_NOMBRE
    despachar(almacen, canal)
    webhook(client, almacen, mensaje(texto="Me llamo Rosa"))
    await turnos.una_vez()
    menu = salientes(almacen)[-1]["contenido"]
    assert menu["button_text"] == "Ver eventos" and "buttons" not in menu
    assert [f["id"] for f in menu["rows"]] == [f"evento:{p}" for p in publicados]
    assert all(len(f["title"]) <= 24 and len(f.get("description", "")) <= 72 for f in menu["rows"])
    despachar(almacen, canal)
    assert list(canal.enviados.values())[-1]["rows"] == menu["rows"]

    elegido = menu["rows"][3]
    webhook(client, almacen, mensaje("interactive", opcion=("list_reply", (elegido["id"], elegido["title"]))))
    await turnos.una_vez()
    oferta = salientes(almacen)[-1]["contenido"]
    assert [b["id"] for b in oferta["buttons"]] == [
        f"inscribir:{publicados[3]}",
        f"inscribir-sin:{publicados[3]}",
    ]
    assert "Taller ficticio 3" in oferta["body"] and CONSENTIMIENTO in oferta["body"]
    assert not crm.aplicadas


@pytest.mark.asyncio
async def test_par11_pausa_no_responde_ni_inscribe_y_al_reanudar_atiende(almacen, cuenta, client):
    pub, _, _ = publicar(almacen, cuenta)
    crm, canal = CRMFicticio(cuenta["id"]), MetaFake()
    turnos = Turnos(almacen, SinModelo(), HerramientasNegocio(almacen, crm))
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE cuenta_canal SET bot_pausado=true,revision=revision+1 WHERE id=%s", (cuenta["id"],)
        )
    assert webhook(client, almacen, mensaje(texto="Hola, quiero inscribirme"))["aceptados"] == 1
    await turnos.una_vez()
    despachar(almacen, canal)
    # Pausado: el mensaje queda guardado para el equipo, pero el bot no contesta ni opera en el CRM.
    with almacen.conexion() as conn:
        entrantes = conn.execute("SELECT count(*) AS n FROM mensaje WHERE direccion='ENTRANTE'").fetchone()[
            "n"
        ]
    assert entrantes == 1 and canal.enviados == {} and not crm.aplicadas
    # Un botón viejo de consentimiento tampoco inscribe mientras dura la pausa.
    webhook(client, almacen, mensaje("interactive", opcion=("button_reply", (f"inscribir:{pub}", "Acepto"))))
    await turnos.una_vez()
    await drenar(HerramientasNegocio(almacen, crm), almacen, canal)
    assert canal.enviados == {} and not crm.aplicadas

    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE cuenta_canal SET bot_pausado=false,revision=revision+1 WHERE id=%s", (cuenta["id"],)
        )
    webhook(client, almacen, mensaje(texto="Hola, quiero inscribirme"))
    await turnos.una_vez()
    despachar(almacen, canal)
    assert list(canal.enviados.values())[-1] == {"type": "text", "body": PEDIR_NOMBRE}


@pytest.mark.asyncio
async def test_par11_dos_personas_y_dos_eventos_no_se_mezclan(almacen, cuenta, client):
    pub_a, _, _ = publicar(almacen, cuenta, entidad="evento:a", nombre="Taller A", slug="taller-a-26")
    pub_b, _, _ = publicar(almacen, cuenta, entidad="evento:b", nombre="Taller B", slug="taller-b-26")
    turnos = Turnos(almacen, SinModelo(), HerramientasNegocio(almacen, CRMFicticio(cuenta["id"])))
    # Las dos personas escriben en el mismo lote, cada una con su nombre y el enlace de otro evento.
    webhook(
        client,
        almacen,
        mensaje(texto="Me llamo Rosa"),
        mensaje(texto="Me llamo Ana", remitente="51999999002"),
        mensaje(texto="Vengo por (taller-a-26)"),
        mensaje(texto="Vengo por (taller-b-26)", remitente="51999999002"),
    )
    while await turnos.una_vez():
        pass
    with almacen.conexion() as conn:
        ofertas = conn.execute(
            """SELECT i.interlocutor, m.contenido FROM mensaje m JOIN conversacion c
            ON c.id=m.conversacion_id JOIN identidad_canal i ON i.id=c.identidad_id
            WHERE m.direccion='SALIENTE' AND m.tipo='interactive' ORDER BY m.created_at"""
        ).fetchall()
        nombres = {
            r["interlocutor"]: r["valor"]
            for r in conn.execute(
                """SELECT i.interlocutor, o.valor FROM observacion o JOIN conversacion c
                ON c.id=o.conversacion_id JOIN identidad_canal i ON i.id=c.identidad_id
                WHERE o.campo='nombre'"""
            ).fetchall()
        }
    por_persona = {o["interlocutor"]: [b["id"] for b in o["contenido"]["buttons"]] for o in ofertas}
    assert por_persona == {
        PERSONA: [f"inscribir:{pub_a}", f"inscribir-sin:{pub_a}"],
        "51999999002": [f"inscribir:{pub_b}", f"inscribir-sin:{pub_b}"],
    }
    assert nombres == {PERSONA: "Rosa", "51999999002": "Ana"}


@pytest.mark.asyncio
async def test_par02_reinicio_a_mitad_de_la_inscripcion_retoma_sin_duplicar(almacen, cuenta, client):
    pub, _, _ = publicar(almacen, cuenta)
    crm, canal = CRMFicticio(cuenta["id"]), MetaFake()
    turnos = Turnos(almacen, SinModelo(), HerramientasNegocio(almacen, crm))
    webhook(client, almacen, mensaje(texto="Quiero inscribirme"))
    await turnos.una_vez()
    webhook(client, almacen, mensaje(texto="Rosa Pérez"))
    await turnos.una_vez()
    despachar(almacen, canal)
    oferta = salientes(almacen)[-1]["contenido"]
    # El proceso se cae justo después de recibir la aceptación, antes de atender el turno.
    webhook(client, almacen, mensaje("interactive", opcion=("button_reply", (f"inscribir:{pub}", "Acepto"))))
    settings = almacen.settings
    almacen.cerrar()
    nuevo = Almacen(settings)
    nuevo.abrir()
    try:
        herramientas = HerramientasNegocio(nuevo, crm)
        turnos = Turnos(nuevo, SinModelo(), herramientas)
        assert await turnos.una_vez()
        await drenar(herramientas, nuevo, canal)
        # Un segundo arranque no repite la operación ni el acuse.
        assert not await Turnos(nuevo, SinModelo(), HerramientasNegocio(nuevo, crm)).una_vez()
        await drenar(HerramientasNegocio(nuevo, crm), nuevo, canal)
        assert [s.operation.type for s in crm.aplicadas] == ["INSCRIBIR"]
        assert crm.aplicadas[0].operation.nombre == "Rosa Pérez"
        assert oferta["buttons"][0]["id"] == f"inscribir:{pub}"
        acuses = [c for c in canal.enviados.values() if "registrada" in c.get("body", "")]
        assert len(acuses) == 1
    finally:
        nuevo.cerrar()
