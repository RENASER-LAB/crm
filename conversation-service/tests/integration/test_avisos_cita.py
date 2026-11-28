"""B-05 (spec 040, C7, FR-30): los avisos de la cita llegan por la cola del bot con origen AGENDA.

El CRM es dueño de la cita y programa sus avisos; el bot solo aplica las reglas de siempre (baja, pausa,
atención humana, horario de contacto, topes y plantilla aprobada). No hace falta ninguna autorización local
de la persona: a quien nunca se inscribió la acredita la credencial de servicio del CRM (finalidad TRAMITE).
"""

from datetime import UTC, datetime, timedelta
from zoneinfo import ZoneInfo

import pytest
from conftest import entrada
from fastapi.testclient import TestClient
from test_api_envios import enviar, envios, solicitud

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio import envios_crm
from renaser_conversacion.dominio.modelos import ahora, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.envios import Despachador

LIMA = ZoneInfo("America/Lima")
PERSONA = "51988880001"
CITA = "01a0fe7c-0000-7000-8000-0000000000c1"
VARIABLES = {"1": "Ana", "2": "mié 06/03 a las 15:00", "3": "Responsable", "4": "https://meet.example.pe/x"}


@pytest.fixture
def api(almacen, cuenta):
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        yield client


@pytest.fixture
def token(almacen, cuenta):
    return Autenticacion(almacen).alta_servicio(cuenta["ambito"], ["channel:send"], [cuenta["id"]])


@pytest.fixture
def reloj(monkeypatch):
    """Las 10:00 de Lima de hoy o ayer (pasado, para que una ventana de 24 h abierta lo siga estando)."""
    t = datetime.now(LIMA).replace(hour=10, minute=0, second=0, microsecond=0)
    if t > datetime.now(LIMA):
        t -= timedelta(days=1)
    estado = {"t": t.astimezone(UTC)}
    monkeypatch.setattr(envios_crm, "ahora", lambda: estado["t"])
    return estado


def aviso(cuenta, reloj, nombre="cita_recordatorio_24h", **extra):
    contenido = {
        "type": "template",
        "name": nombre,
        "language": "es",
        "variables": VARIABLES,
        "quick_replies": [f"CITA_REAGENDAR:{CITA}"],
    }
    cuerpo = solicitud(cuenta, "AGENDA", contenido, telefono=PERSONA)
    cuerpo["valid_until"] = (reloj["t"] + timedelta(minutes=10)).isoformat()
    return cuerpo | extra


def plantilla_de_cita(almacen, cuenta, nombre="cita_recordatorio_24h"):
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
            variables,fuente,valid_until) VALUES(%s,%s,%s,%s,'es','APROBADA','TRAMITE',%s,'fixture',%s)""",
            (
                nuevo_id(),
                cuenta["ambito"],
                cuenta["id"],
                nombre,
                ["1", "2", "3", "4"],
                ahora() + timedelta(days=30),
            ),
        )


def test_una_persona_sin_inscripcion_ni_mensajes_recibe_el_aviso_como_plantilla_con_su_boton(
    almacen, cuenta, api, token, reloj
):
    plantilla_de_cita(almacen, cuenta)
    with almacen.conexion() as conn:  # el despacho usa el reloj real: un horario de todo el día
        conn.execute(
            "INSERT INTO calendario_contacto(cuenta_id,hora_inicio,hora_fin) VALUES(%s,'00:00','23:59:59')",
            (cuenta["id"],),
        )
    cuerpo = aviso(cuenta, reloj)
    cuerpo["valid_until"] = (ahora() + timedelta(minutes=10)).isoformat()  # el despacho usa el reloj real
    r = enviar(api, token, cuerpo)
    assert r.status_code == 202 and r.json()["execution"] == "PENDIENTE", r.text
    canal = MetaFake()
    while Despachador(almacen, canal).una_vez():
        pass
    [enviado] = canal.enviados.values()
    assert enviado["name"] == "cita_recordatorio_24h" and enviado["variables"] == VARIABLES
    assert enviado["quick_replies"] == [f"CITA_REAGENDAR:{CITA}"]
    with almacen.conexion() as conn:
        aut = conn.execute("SELECT finalidad FROM autorizacion_envio WHERE interlocutor=%s", (PERSONA,))
        assert [a["finalidad"] for a in aut.fetchall()] == ["TRAMITE"]


def test_una_plantilla_que_no_esta_aprobada_se_rechaza(almacen, cuenta, api, token, reloj):
    r = enviar(api, token, aviso(cuenta, reloj, nombre="cita_sin_aprobar"))
    assert r.json()["execution"] == "RECHAZADO" and r.json()["reason"] == "plantilla_no_aprobada"


def test_una_plantilla_con_otras_variables_se_rechaza(almacen, cuenta, api, token, reloj):
    plantilla_de_cita(almacen, cuenta)
    cuerpo = aviso(cuenta, reloj)
    cuerpo["content"]["variables"] = {"1": "Ana"}
    assert enviar(api, token, cuerpo).json()["reason"] == "variables_plantilla_invalidas"


def test_fuera_del_horario_de_contacto_se_difiere_con_retry_after(almacen, cuenta, api, token, reloj):
    plantilla_de_cita(almacen, cuenta)
    reloj["t"] = reloj["t"].astimezone(LIMA).replace(hour=22, minute=0).astimezone(UTC)
    r = enviar(api, token, aviso(cuenta, reloj))
    assert r.json()["reason"] == "calendario_fuera_de_horario"
    manana = (reloj["t"].astimezone(LIMA) + timedelta(days=1)).replace(hour=8, minute=0)
    assert datetime.fromisoformat(r.json()["retry_after"]) == manana


def test_la_baja_frena_el_aviso(almacen, cuenta, api, token, reloj):
    plantilla_de_cita(almacen, cuenta)
    with almacen.conexion() as conn:
        conn.execute(
            "INSERT INTO supresion(id,ambito,interlocutor,motivo,procedencia) VALUES(%s,%s,%s,'baja','test')",
            (nuevo_id(), cuenta["ambito"], PERSONA),
        )
    assert enviar(api, token, aviso(cuenta, reloj)).json()["reason"] == "baja"


def test_la_atencion_humana_frena_el_aviso(almacen, cuenta, api, token, reloj):
    plantilla_de_cita(almacen, cuenta)
    almacen.ingresar([entrada("m1", remitente=PERSONA)])
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE conversacion SET atencion='TOMADA',revision=revision+1 WHERE cuenta_id=%s",
            (cuenta["id"],),
        )
    assert enviar(api, token, aviso(cuenta, reloj)).json()["reason"] == "atencion_humana"


def test_la_confirmacion_por_chat_es_texto_libre_solo_con_la_ventana_abierta(
    almacen, cuenta, api, token, reloj
):
    texto = {"type": "text", "body": "Tu cita quedó agendada para el mié 06/03 a las 15:00."}
    cerrada = solicitud(cuenta, "AGENDA", texto, telefono=PERSONA)
    cerrada["valid_until"] = (reloj["t"] + timedelta(minutes=10)).isoformat()
    assert enviar(api, token, cerrada).json()["reason"] == "ventana_cerrada"
    almacen.ingresar([entrada("m2", remitente=PERSONA)])
    abierta = solicitud(cuenta, "AGENDA", texto, telefono=PERSONA)
    abierta["valid_until"] = (reloj["t"] + timedelta(minutes=10)).isoformat()
    assert enviar(api, token, abierta).json()["execution"] == "PENDIENTE"


def test_un_aviso_repetido_con_la_misma_clave_no_duplica_el_envio(almacen, cuenta, api, token, reloj):
    plantilla_de_cita(almacen, cuenta)
    cuerpo = aviso(cuenta, reloj)
    primero = enviar(api, token, cuerpo)
    for _ in range(5):
        assert enviar(api, token, cuerpo).json() == primero.json()
    assert len(envios(almacen)) == 1


def test_el_tope_transaccional_del_dia_alcanza_para_los_avisos_de_una_cita(
    almacen, cuenta, api, token, reloj
):
    """Confirmación, 24 h y 1 h el mismo día caben en el tope por defecto (3); el cuarto aviso del día no."""
    plantilla_de_cita(almacen, cuenta)
    plantilla_de_cita(almacen, cuenta, "cita_recordatorio_1h")
    plantilla_de_cita(almacen, cuenta, "cita_preparacion")
    pedidos = [
        enviar(api, token, aviso(cuenta, reloj, nombre=n)).json()["execution"]
        for n in ("cita_recordatorio_24h", "cita_recordatorio_1h", "cita_preparacion")
    ]
    assert pedidos == ["PENDIENTE"] * 3
