"""Propósito EVENTO en el bot (spec 016): la campaña de la cuenta llega al bot, se registra como atribución,
abre el recorrido de la spec 012 en redes y recorta lo que se ofrece a esa campaña."""

from datetime import timedelta
from uuid import uuid4

import pytest
from fastapi.testclient import TestClient
from recorridos_util import campana_ficticia, gratuita, publicar, sembrar_version
from redes_util import cabeceras, cuenta_instagram, evento_base, filas, mensaje, token_servicio

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.modelos import ahora
from renaser_conversacion.workers.turnos import Turnos

IG = "17841400000001"
A, B, C = "abcd2345", "bcde3456", "cdef4567"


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


def recibir(api, token, evento):
    r = api.post("/v1/redes/eventos", json=evento, headers=cabeceras(token, evento["evento_id"]))
    assert r.status_code == 200, r.text
    return r.json()


def dm(n, texto="hola", codigo=None):
    extra = {"campana_codigo": codigo} if codigo else {}
    return mensaje(f"instagram:{IG}:m{n}", texto, **extra)


def boton(n, payload, codigo=None):
    extra = {"campana_codigo": codigo} if codigo else {}
    return evento_base("BOTON", f"instagram:{IG}:b{n}", payload=payload, **extra)


def publicar_campana(almacen, ambito, codigo, evento, con_recorrido=True):
    """Una campaña y su evento publicados, con el recorrido gratuito de las pruebas de la 012."""
    dia = {
        "dia_id": str(uuid4()),
        "fecha": (ahora() + timedelta(days=5)).date().isoformat(),
        "inicio": "09:00:00",
        "fin": "13:00:00",
        "inicio_utc": "2099-01-01T14:00:00Z",
        "lugar": {"sede": "Hotel Ficticio", "direccion": "Av. Ejército 101", "maps_url": None},
    }
    campana_id, evento_id, facts = campana_ficticia(codigo, ciudad="Arequipa")
    facts["dias"] = [dia["dia_id"]]
    pub_evento = {
        "evento_id": str(evento_id),
        "slug": "evento-" + codigo[:4],
        "nombre": evento,
        "inscripcion_whatsapp": True,
        "cierre_registro_min": 15,
        "consentimiento": {"texto": "Autorizo el uso de mis datos.", "version": "1"},
        "dias": [dia],
    }
    publicar(almacen, ambito, "crm:campana", f"campana:{campana_id}", "CAMPANA", facts)
    publicar(almacen, ambito, "crm:evento", f"evento:{evento_id}", "EVENTO", pub_evento, respuesta=evento)
    if con_recorrido:
        sembrar_version(almacen, ambito, campana_id, codigo, gratuita())
    return campana_id


def turnos(almacen):
    return Turnos(almacen, Coordinador(almacen.settings))


def ultimo_envio(almacen):
    return filas(almacen, "envio")[-1]


def cuerpo(envio) -> str:
    return envio["contenido"]["body"]


@pytest.fixture
def campanas(almacen, ig):
    return {
        A: publicar_campana(almacen, ig["ambito"], A, "Taller de liderazgo de Lima"),
        B: publicar_campana(almacen, ig["ambito"], B, "Retiro de ventas de Cusco"),
        C: publicar_campana(almacen, ig["ambito"], C, "Encuentro sin recorrido", con_recorrido=False),
    }


async def test_el_primer_dm_de_una_cuenta_de_evento_abre_el_recorrido_de_su_campana(
    almacen, api, token, campanas
):
    recibir(api, token, dm(1, "hola", A))
    # Es como si la persona hubiera escrito (c:código): queda la atribución y se encola para el CRM.
    [atribucion] = filas(almacen, "atribucion_campana")
    assert atribucion["codigo"] == A
    assert await turnos(almacen).una_vez() is True
    texto = cuerpo(ultimo_envio(almacen))
    assert "Taller de liderazgo de Lima" in texto and "Retiro" not in texto
    [rec] = filas(almacen, "recorrido")
    assert rec["campana_id"] == campanas[A] and rec["abierto"] is True
    botones = ultimo_envio(almacen)["contenido"].get("buttons") or []
    assert botones and all(b["id"].startswith("paso:") for b in botones)


async def test_los_mensajes_siguientes_no_reinician_el_recorrido_ni_repiten_la_atribucion(
    almacen, api, token, campanas
):
    recibir(api, token, dm(1, "hola", A))
    await turnos(almacen).una_vez()
    recibir(api, token, dm(2, "¿y cuánto cuesta?", A))
    await turnos(almacen).una_vez()
    assert len(filas(almacen, "atribucion_campana")) == 1
    [rec] = filas(almacen, "recorrido")
    assert rec["abierto"] is True and rec["campana_id"] == campanas[A]


async def test_cambiar_la_campana_de_la_cuenta_cierra_el_recorrido_anterior_con_cambio_de_campana(
    almacen, api, token, campanas
):
    recibir(api, token, dm(1, "hola", A))
    await turnos(almacen).una_vez()
    recibir(api, token, dm(2, "hola de nuevo", B))  # la cuenta pasó a la campaña B
    await turnos(almacen).una_vez()
    por_campana = {r["campana_id"]: r for r in filas(almacen, "recorrido")}
    assert por_campana[campanas[A]]["abierto"] is False
    assert por_campana[campanas[A]]["motivo_cierre"] == "CAMBIO_DE_CAMPANA"
    assert por_campana[campanas[B]]["abierto"] is True
    assert "Retiro de ventas de Cusco" in cuerpo(ultimo_envio(almacen))
    assert [a["codigo"] for a in filas(almacen, "atribucion_campana")] == [A, B]


async def test_volver_a_una_campana_ya_atribuida_no_reabre_nada_por_si_sola(almacen, api, token, campanas):
    recibir(api, token, dm(1, "hola", A))
    await turnos(almacen).una_vez()
    recibir(api, token, dm(2, "hola", B))
    await turnos(almacen).una_vez()
    recibir(api, token, dm(3, "hola", A))  # A ya estaba atribuida en esta conversación
    await turnos(almacen).una_vez()
    assert [a["codigo"] for a in filas(almacen, "atribucion_campana")] == [A, B]


async def test_una_campana_sin_recorrido_no_deja_ofrecer_los_eventos_de_otras(almacen, api, token, campanas):
    """El defecto que motivó la spec: la cuenta es de la campaña C (sin recorrido) y A y B siguen vigentes."""
    recibir(api, token, dm(1, "hola, ¿qué eventos tienen?", C))
    assert await turnos(almacen).una_vez() is True
    assert filas(almacen, "recorrido") == []  # ni el recorrido de A ni el de B
    texto = cuerpo(ultimo_envio(almacen))
    assert "Taller de liderazgo de Lima" not in texto and "Retiro de ventas de Cusco" not in texto


async def test_sin_campana_en_el_evento_todo_sigue_como_antes_y_no_hay_recorrido_en_redes(
    almacen, api, token, campanas
):
    recibir(api, token, dm(1, "hola"))
    assert await turnos(almacen).una_vez() is True
    assert filas(almacen, "recorrido") == [] and filas(almacen, "atribucion_campana") == []


async def test_inscribirse_desde_una_red_lleva_a_whatsapp_y_no_inscribe(
    almacen, api, token, campanas, monkeypatch
):
    monkeypatch.setenv("CONVERSATION_WHATSAPP_NUMERO", "+51 999 000 111")
    recibir(api, token, dm(1, "hola", A))
    await turnos(almacen).una_vez()
    id_boton = f"paso:{campanas[A]}:1:bienvenida:o1"  # «Quiero inscribirme»
    recibir(api, token, boton(1, id_boton, A))
    assert await turnos(almacen).una_vez() is True
    texto = cuerpo(ultimo_envio(almacen))
    assert "https://wa.me/51999000111" in texto
    assert (
        "(c%3A" in texto.replace("%28c%3A", "(c%3A") and A in texto
    )  # el enlace lleva el código de la cuenta
    assert [r["abierto"] for r in filas(almacen, "recorrido")] == [True]  # nada se inscribió, nada se cerró


async def test_el_recorrido_de_una_red_no_se_envia_al_crm_pero_la_atribucion_si(
    almacen, api, token, campanas
):
    recibir(api, token, dm(1, "hola", A))
    await turnos(almacen).una_vez()
    tipos = [t["entity_type"] for t in filas(almacen, "trabajo_integracion")]
    assert "recorrido" not in tipos and "atribucion" in tipos
    [evento] = [e for e in filas(almacen, "recorrido_evento") if e["tipo"] == "ABIERTO"]
    assert evento["a"] == "bienvenida"  # el historial local del recorrido sí queda


async def test_un_codigo_que_no_tiene_forma_de_campana_no_rompe_el_ingreso(almacen, api, token, campanas):
    recibir(api, token, dm(1, "hola", "CAT-OCT"))
    assert filas(almacen, "atribucion_campana") == []
    assert await turnos(almacen).una_vez() is True


async def test_el_codigo_que_la_persona_escribe_manda_sobre_el_de_la_cuenta(almacen, api, token, campanas):
    recibir(api, token, dm(1, f"hola (c:{B})", A))
    [atribucion] = filas(almacen, "atribucion_campana")
    assert atribucion["codigo"] == B
