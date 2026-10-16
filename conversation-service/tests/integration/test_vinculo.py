"""Vínculo `(r:…)` (spec 014 FR-026, SC-004): una red se une a un WhatsApp con su código Y la confirmación."""

import pytest
from conftest import entrada
from fastapi.testclient import TestClient
from redes_util import INTERLOCUTOR, PERSONA, cabeceras, cuenta_instagram, filas, mensaje, token_servicio
from test_inscripcion_automatica import SinModelo

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.modelos import Entrada, ahora
from renaser_conversacion.dominio.vinculo_red import ID_NO, ID_SI, emitir_token, suprimida
from renaser_conversacion.portero.dominio import vinculo
from renaser_conversacion.workers.turnos import Turnos

TELEFONO = "51999999001"
OTRO = "51999999002"


@pytest.fixture
def ig(almacen):
    return cuenta_instagram(almacen)


@pytest.fixture
def api(almacen, ig):
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        yield client


@pytest.fixture
def persona_de_red(almacen, ig, api):
    """La persona ya escribió por Instagram, así que existe su identidad (y su usuario)."""
    e = mensaje("instagram:17841400000001:m1", "hola")
    assert api.post(
        "/v1/redes/eventos", json=e, headers=cabeceras(token_servicio(almacen, ig), e["evento_id"])
    )
    sin_turno_pendiente(almacen)
    return ig


def sin_turno_pendiente(almacen):
    """Los turnos de estas pruebas son los de WhatsApp: el «hola» de Instagram ya se atendió."""
    with almacen.conexion() as conn:
        conn.execute("UPDATE conversacion SET procesada_hasta=ultima_entrada_secuencia,revision=revision+1")


def emitir(almacen, ig):
    with almacen.conexion() as conn:
        return emitir_token(conn, ig["id"], INTERLOCUTOR)


def identidad_de_red(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM identidad_canal WHERE interlocutor=%s", (INTERLOCUTOR,)).fetchone()


def vinculo_de_red(almacen):
    return (identidad_de_red(almacen)["evidencia"] or {}).get("vinculo")


def whatsapp(almacen, texto, mid="w1", telefono=TELEFONO):
    almacen.ingresar([entrada(mid, texto, remitente=telefono)])


def boton(almacen, id_boton, mid, telefono=TELEFONO):
    titulo = "Sí, soy yo" if id_boton == ID_SI else "No"
    almacen.ingresar(
        [
            Entrada(
                cuenta_externa="111",
                provider_message_id=mid,
                remitente=telefono,
                tipo="interactive",
                texto=titulo,
                timestamp=ahora().replace(microsecond=0),
                contenido={
                    "type": "interactive",
                    "interactive": {"button_reply": {"id": id_boton, "title": titulo}},
                },
            )
        ]
    )


async def turno(almacen):
    return await Turnos(almacen, SinModelo()).una_vez()


def salientes(almacen, destino=None):
    return [e for e in filas(almacen, "envio") if destino is None or e["destino_remoto"] == destino]


async def vincular(almacen, ig, telefono=TELEFONO, mid="w"):
    token = emitir(almacen, ig)
    whatsapp(almacen, f"Hola, quiero inscribirme (r:{token})", mid + "1", telefono)
    assert await turno(almacen)
    boton(almacen, ID_SI, mid + "2", telefono)
    assert await turno(almacen)
    return token


async def test_el_codigo_solo_pregunta_y_no_une_todavia(almacen, cuenta, persona_de_red):
    token = emitir(almacen, persona_de_red)
    whatsapp(almacen, f"Hola, quiero inscribirme (r:{token})")
    assert not vinculo_de_red(almacen)  # el código por sí solo no une nada
    assert filas(almacen, "portero_sobre") == []
    assert await turno(almacen)
    [pregunta] = salientes(almacen, None)
    assert pregunta["contenido"]["body"].startswith("¿Eres @rosa_ig de Instagram?")
    assert [b["id"] for b in pregunta["contenido"]["buttons"]] == [ID_SI, ID_NO]
    assert not vinculo_de_red(almacen)
    [tk] = filas(almacen, "portero_vinculo_token", "expira_en")
    assert tk["pendiente_telefono"] == TELEFONO and tk["pregunta_en"] is not None and tk["usado_en"] is None


async def test_con_si_une_y_avisa_por_la_red_con_los_ultimos_digitos(almacen, cuenta, persona_de_red):
    token = await vincular(almacen, persona_de_red)
    v = vinculo_de_red(almacen)
    assert v["telefono"] == TELEFONO and v["metodo"] == "WHATSAPP_TOKEN" and not v["revocado"]
    assert v["token_hash"] == vinculo.hash_token(token) and len(v["evidence_hash"]) == 64
    assert v["confirmado_por_la_persona"] is True
    [sobre] = filas(almacen, "portero_sobre")
    assert sobre["tipo"] == "vinculo" and sobre["cuerpo"]["telefono"] == "+" + TELEFONO
    assert sobre["cuerpo"]["id_externo"] == PERSONA and sobre["cuerpo"]["red"] == "instagram"
    [tk] = filas(almacen, "portero_vinculo_token", "expira_en")
    assert tk["usado_en"] is not None and tk["pendiente_telefono"] is None
    # El aviso sale por Instagram (lo ejecuta el portero), con la terminación del número y la salida «NO».
    [aviso] = salientes(almacen, "portero")
    cuerpo = aviso["contenido"]["body"]
    assert "terminado en 9001" in cuerpo and "responde NO" in cuerpo
    assert TELEFONO not in cuerpo  # nunca el número completo


async def test_con_no_no_une_y_el_codigo_sigue_sirviendo_para_su_dueno(almacen, cuenta, persona_de_red):
    token = emitir(almacen, persona_de_red)
    whatsapp(almacen, f"(r:{token})", "w1", OTRO)  # un código reenviado a otra persona
    assert await turno(almacen)
    boton(almacen, ID_NO, "w2", OTRO)
    assert await turno(almacen)
    assert not vinculo_de_red(almacen) and filas(almacen, "portero_sobre") == []
    assert salientes(almacen, "portero") == []  # y no se le avisa a nadie por la red
    [tk] = filas(almacen, "portero_vinculo_token", "expira_en")
    assert tk["usado_en"] is None and tk["pendiente_telefono"] is None
    # La persona de verdad todavía puede usarlo.
    whatsapp(almacen, f"(r:{token})", "w3", TELEFONO)
    assert await turno(almacen)
    boton(almacen, ID_SI, "w4", TELEFONO)
    assert await turno(almacen)
    assert vinculo_de_red(almacen)["telefono"] == TELEFONO


async def test_un_si_sin_pregunta_previa_o_de_otro_telefono_no_une(almacen, cuenta, persona_de_red):
    token = emitir(almacen, persona_de_red)
    whatsapp(almacen, f"(r:{token})", "w1")
    # Responde «Sí» sin que el bot haya preguntado todavía (no hubo turno): no basta.
    boton(almacen, ID_SI, "w2")
    assert await turno(almacen)  # este turno hace la pregunta; el «Sí» anterior no cuenta
    assert not vinculo_de_red(almacen)
    # Otro teléfono que dice «sí» sin haber presentado el código: nada.
    boton(almacen, ID_SI, "w3", OTRO)
    await turno(almacen)
    assert not vinculo_de_red(almacen)


async def test_sin_codigo_no_hay_vinculo_aunque_diga_el_mismo_nombre(almacen, cuenta, persona_de_red):
    emitir(almacen, persona_de_red)
    whatsapp(almacen, "Hola, soy rosa_ig de Instagram, mi nombre es Rosa")
    await turno(almacen)
    assert not vinculo_de_red(almacen)
    assert filas(almacen, "portero_sobre") == []


async def test_codigo_usado_vencido_o_inventado_se_ignora(almacen, cuenta, persona_de_red):
    token = await vincular(almacen, persona_de_red, mid="a")
    whatsapp(almacen, f"(r:{token})", "w9", OTRO)  # reuso desde otro teléfono
    assert vinculo_de_red(almacen)["telefono"] == TELEFONO
    assert len(filas(almacen, "portero_sobre")) == 1
    whatsapp(almacen, "(r:zzzzzzzz)", "w3", "51999999003")
    assert len(filas(almacen, "portero_sobre")) == 1
    vencido = emitir(almacen, persona_de_red)
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE portero_vinculo_token SET expira_en=now()-interval '1 second' WHERE usado_en IS NULL"
        )
    whatsapp(almacen, f"(r:{vencido})", "w4", "51999999004")
    with almacen.conexion() as conn:
        pendientes = conn.execute(
            "SELECT 1 FROM portero_vinculo_token WHERE pendiente_telefono IS NOT NULL AND usado_en IS NULL"
        ).fetchall()
    assert pendientes == []


async def test_una_persona_de_red_no_cambia_de_telefono_sin_revocar(almacen, cuenta, persona_de_red):
    await vincular(almacen, persona_de_red, mid="a")
    nuevo = emitir(almacen, persona_de_red)
    whatsapp(almacen, f"(r:{nuevo})", "w9", OTRO)
    await turno(almacen)  # un turno normal: ni siquiera se le pregunta, la persona ya tiene teléfono
    assert sum("¿Eres" in e["contenido"].get("body", "") for e in salientes(almacen)) == 1  # solo la primera
    assert vinculo_de_red(almacen)["telefono"] == TELEFONO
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


async def test_la_baja_vale_en_todos_los_canales_de_la_persona(almacen, cuenta, persona_de_red):
    await vincular(almacen, persona_de_red)
    whatsapp(almacen, "baja", "w9")  # BAJA por WhatsApp
    with almacen.conexion() as conn:
        assert suprimida(conn, cuenta["ambito"], TELEFONO)
        assert suprimida(conn, cuenta["ambito"], INTERLOCUTOR)  # y la persona de red vinculada


async def test_la_baja_en_la_red_suprime_tambien_el_whatsapp_vinculado(almacen, ig, cuenta, api):
    tk = token_servicio(almacen, ig)
    e = mensaje("instagram:17841400000001:m1", "hola")
    api.post("/v1/redes/eventos", json=e, headers=cabeceras(tk, e["evento_id"]))
    sin_turno_pendiente(almacen)
    await vincular(almacen, ig)
    e = mensaje("instagram:17841400000001:m2", "no me escriban más")
    api.post("/v1/redes/eventos", json=e, headers=cabeceras(tk, e["evento_id"]))
    with almacen.conexion() as conn:
        assert suprimida(conn, cuenta["ambito"], TELEFONO)
        assert suprimida(conn, cuenta["ambito"], INTERLOCUTOR)


async def test_responder_no_al_aviso_en_la_red_desvincula_y_lo_cuenta_al_crm(almacen, ig, cuenta, api):
    tk = token_servicio(almacen, ig)
    e = mensaje("instagram:17841400000001:m1", "hola")
    api.post("/v1/redes/eventos", json=e, headers=cabeceras(tk, e["evento_id"]))
    sin_turno_pendiente(almacen)
    await vincular(almacen, ig)
    assert vinculo_de_red(almacen)["telefono"] == TELEFONO
    e = mensaje("instagram:17841400000001:m2", "NO")
    api.post("/v1/redes/eventos", json=e, headers=cabeceras(tk, e["evento_id"]))
    v = vinculo_de_red(almacen)
    assert v["revocado"] is True and v["motivo_revocacion"] == "respuesta_no_al_aviso"
    sobres = [s for s in filas(almacen, "portero_sobre") if s["cuerpo"].get("revocado")]
    assert len(sobres) == 1 and sobres[0]["cuerpo"]["id_externo"] == PERSONA
    [tk_fila] = filas(almacen, "portero_vinculo_token", "expira_en")
    assert tk_fila["revocado_en"] is not None
    with almacen.conexion() as conn:  # y una baja en WhatsApp ya no alcanza a la persona de la red
        assert not suprimida(conn, cuenta["ambito"], INTERLOCUTOR)
    # El turno siguiente (el de Instagram) se lo confirma, una sola vez.
    assert await turno(almacen)
    ultimo = salientes(almacen, "portero")[-1]
    assert "desvinculamos" in ultimo["contenido"]["body"]
    assert not await turno(almacen)
    assert vinculo_de_red(almacen)["avisada"] is True


async def test_un_no_sin_aviso_previo_no_desvincula_nada(almacen, ig, cuenta, api):
    tk = token_servicio(almacen, ig)
    e = mensaje("instagram:17841400000001:m1", "no")
    api.post("/v1/redes/eventos", json=e, headers=cabeceras(tk, e["evento_id"]))
    assert not vinculo_de_red(almacen)
    assert all(not s["cuerpo"].get("revocado") for s in filas(almacen, "portero_sobre"))
