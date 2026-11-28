"""B-04 (spec 040, C7): pedir una cita por chat, elegir un horario y reagendar con el botón del aviso."""

from datetime import UTC, datetime, timedelta, timezone
from uuid import uuid4

import httpx
import pytest
from pydantic import SecretStr

from renaser_conversacion.dominio import citas
from renaser_conversacion.dominio.citas import Citas
from renaser_conversacion.dominio.modelos import ErrorDominio, nuevo_id
from renaser_conversacion.infraestructura.crm import ClienteCRM
from renaser_conversacion.infraestructura.crm_agenda import Cita, CrmAgenda, Horario, Horarios, Resultado

LIMA = timezone(timedelta(hours=-5))
CUENTA, AGENDA, CITA = nuevo_id(), str(uuid4()), str(uuid4())
BASE = datetime(2030, 3, 6, 20, 0, tzinfo=UTC)  # miércoles 6 de marzo, 15:00 en Lima


def horario(n):
    inicio = BASE + timedelta(hours=n)
    return Horario(inicio, inicio.astimezone(LIMA))


def horarios(n, mas=False):
    return Horarios([horario(i) for i in range(n)], horario(n).inicio_utc if mas else None)


def cita(n=0, id=CITA):
    h = horario(n)
    return Cita(id, h.inicio_utc, h.inicio_local)


class AgendaFalsa:
    def __init__(self, libres=None, resultado=None, error=None):
        self.libres, self.resultado, self.error = libres, resultado, error
        self.llamadas = []

    async def horarios(self, cuenta_id, agenda_id, limite, despues):
        self.llamadas.append(("horarios", agenda_id, limite, despues))
        if self.error:
            raise self.error
        return self.libres

    async def horarios_de_cita(self, cuenta_id, cita_id, limite, despues):
        self.llamadas.append(("horarios_de_cita", cita_id, limite, despues))
        return self.libres

    async def agendar(self, sujeto, agenda_id, inicio, clave):
        self.llamadas.append(("agendar", agenda_id, inicio, clave))
        if self.error:
            raise self.error
        return self.resultado

    async def reagendar(self, sujeto, cita_id, inicio, clave):
        self.llamadas.append(("reagendar", cita_id, inicio, clave))
        return self.resultado


def turno(texto="", agendas=None, elegida=None, payload=None, tipo="text"):
    contenido = {"text": {"body": texto}}
    if elegida:
        contenido, tipo = (
            {"interactive": {"type": "list_reply", "list_reply": {"id": elegida}}},
            "interactive",
        )
    if payload:
        contenido, tipo = {"button": {"payload": payload, "text": "Reagendar"}}, "button"
    entrada = {
        "id": nuevo_id(),
        "tipo": tipo,
        "texto": texto,
        "contenido": contenido,
        "provider_message_id": "wamid.1",
        "occurred_at": BASE,
        "payload_hash": "a" * 64,
    }
    marca = {} if agendas is None else {"agendas": agendas}
    return {
        "id": nuevo_id(),
        "cuenta_id": CUENTA,
        "interlocutor": "51999999001",
        "entradas": [entrada],
        "marca": marca,
    }


def agenda(frases=("agendar cita",), id=AGENDA, **extra):
    return {"id": id, "nombre": "Asesoría", "frases": list(frases), "activa": True} | extra


def filas(propuesta):
    return [(f.id, f.title) for f in propuesta.contenido.rows]


@pytest.mark.asyncio
async def test_sin_agendas_o_sin_frase_no_hace_nada_ni_consulta():
    crm = AgendaFalsa(horarios(3))
    c = Citas(crm)
    assert await c.atender(turno("quiero agendar cita")) is None
    assert await c.atender(turno("quiero agendar cita", agendas=[])) is None
    assert await c.atender(turno("hola", agendas=[agenda()])) is None
    assert await c.atender(turno("reagendar mi agendar citas", agendas=[agenda()])) is None
    assert await Citas(None).atender(turno("agendar cita", agendas=[agenda()])) is None
    assert crm.llamadas == []


@pytest.mark.asyncio
async def test_la_frase_muestra_la_lista_de_horarios_libres_con_sus_ids():
    crm = AgendaFalsa(horarios(3))
    propuesta = await Citas(crm).atender(
        turno("Hola, quiero AGENDAR una cita", agendas=[agenda(("agendar",))])
    )
    assert crm.llamadas == [("horarios", AGENDA, 9, None)]
    assert filas(propuesta) == [
        (f"cita:{AGENDA}:{int((BASE + timedelta(hours=n)).timestamp())}", etiqueta)
        for n, etiqueta in enumerate(["mié 06/03 15:00", "mié 06/03 16:00", "mié 06/03 17:00"])
    ]
    assert not propuesta.derivar


@pytest.mark.asyncio
async def test_nueve_horarios_y_una_fila_ver_mas_fechas_que_sigue_despues_del_ultimo():
    crm = AgendaFalsa(horarios(9, mas=True))
    propuesta = await Citas(crm).atender(turno("agendar cita", agendas=[agenda()]))
    lista = filas(propuesta)
    assert len(lista) == 10 and lista[-1][1] == "Ver más fechas"
    ultimo = int((BASE + timedelta(hours=8)).timestamp())
    assert lista[-1][0] == f"citamas:{AGENDA}:{ultimo}"
    # Tocar «Ver más fechas» pide los horarios después del último mostrado.
    crm.libres = horarios(2)
    await Citas(crm).atender(turno(elegida=lista[-1][0]))
    assert crm.llamadas[-1] == ("horarios", AGENDA, 9, datetime.fromtimestamp(ultimo, UTC))


@pytest.mark.asyncio
async def test_sin_horarios_lo_dice_y_pasa_a_una_persona():
    propuesta = await Citas(AgendaFalsa(horarios(0))).atender(turno("agendar cita", agendas=[agenda()]))
    assert propuesta.respuesta == citas.SIN_HORARIOS and propuesta.derivar


@pytest.mark.asyncio
async def test_elegir_un_horario_agenda_con_clave_estable_por_mensaje():
    crm = AgendaFalsa(resultado=Resultado(cita=cita(1)))
    inicio = BASE + timedelta(hours=1)
    t = turno(elegida=f"cita:{AGENDA}:{int(inicio.timestamp())}")
    propuesta = await Citas(crm).atender(t)
    assert crm.llamadas == [("agendar", AGENDA, inicio, f"cita:{t['entradas'][0]['id']}")]
    assert "mié 06/03 a las 16:00" in propuesta.respuesta and not propuesta.derivar
    assert propuesta.motivo == f"cita:agendada:{CITA}"


@pytest.mark.asyncio
async def test_si_el_horario_se_ocupo_muestra_la_lista_actualizada():
    crm = AgendaFalsa(horarios(2), Resultado(motivo="horario_ocupado"))
    propuesta = await Citas(crm).atender(turno(elegida=f"cita:{AGENDA}:{int(BASE.timestamp())}"))
    assert propuesta.respuesta == citas.OCUPADO and len(filas(propuesta)) == 2
    assert [c[0] for c in crm.llamadas] == ["agendar", "horarios"]


@pytest.mark.asyncio
async def test_si_ya_tiene_cita_ofrece_reagendar_con_el_boton_de_los_avisos():
    crm = AgendaFalsa(resultado=Resultado(motivo="ya_tiene_cita", existente=cita(2)))
    propuesta = await Citas(crm).atender(turno(elegida=f"cita:{AGENDA}:{int(BASE.timestamp())}"))
    assert "mié 06/03 a las 17:00" in propuesta.respuesta
    assert [(b.id, b.title) for b in propuesta.contenido.buttons] == [(f"CITA_REAGENDAR:{CITA}", "Reagendar")]


@pytest.mark.asyncio
async def test_el_boton_reagendar_muestra_los_horarios_de_la_agenda_de_esa_cita():
    crm = AgendaFalsa(horarios(2))
    propuesta = await Citas(crm).atender(turno(payload=f"CITA_REAGENDAR:{CITA}"))
    assert crm.llamadas == [("horarios_de_cita", CITA, 9, None)]
    assert [f[0] for f in filas(propuesta)][0].startswith(f"citar:{CITA}:")


@pytest.mark.asyncio
async def test_elegir_un_horario_para_reagendar_reagenda_la_cita():
    crm = AgendaFalsa(resultado=Resultado(cita=cita(3, id=str(uuid4()))))
    inicio = BASE + timedelta(hours=3)
    t = turno(elegida=f"citar:{CITA}:{int(inicio.timestamp())}")
    propuesta = await Citas(crm).atender(t)
    assert crm.llamadas == [("reagendar", CITA, inicio, f"cita:{t['entradas'][0]['id']}")]
    assert "agendada" in propuesta.respuesta


@pytest.mark.asyncio
async def test_el_boton_reagendar_funciona_aunque_la_marca_no_publique_agendas():
    crm = AgendaFalsa(horarios(1))
    assert await Citas(crm).atender(turno(payload=f"CITA_REAGENDAR:{CITA}")) is not None


@pytest.mark.asyncio
async def test_dos_agendas_con_la_misma_frase_se_eligen_por_lista():
    otra = str(uuid4())
    agendas = [agenda(), agenda(id=otra, nombre="Otra")]
    propuesta = await Citas(AgendaFalsa(horarios(1))).atender(turno("agendar cita", agendas=agendas))
    assert [f[0] for f in filas(propuesta)] == [f"citaag:{AGENDA}", f"citaag:{otra}"]


@pytest.mark.asyncio
async def test_gana_la_frase_mas_larga_y_una_agenda_de_otro_numero_no_se_ofrece():
    otra = str(uuid4())
    agendas = [agenda(("cita",)), agenda(("agendar cita con asesor",), id=otra)]
    crm = AgendaFalsa(horarios(1))
    await Citas(crm).atender(turno("quiero agendar cita con asesor", agendas=agendas))
    assert crm.llamadas[0][1] == otra
    ajena = agenda(cuenta_id=str(uuid4()))
    assert await Citas(AgendaFalsa(horarios(1))).atender(turno("agendar cita", agendas=[ajena])) is None


@pytest.mark.asyncio
async def test_una_agenda_que_el_crm_no_ofrece_deja_seguir_si_solo_escribio_la_frase():
    crm = AgendaFalsa(libres=None)
    assert await Citas(crm).atender(turno("agendar cita", agendas=[agenda()])) is None
    dicho = await Citas(crm).atender(turno(elegida=f"citaag:{AGENDA}"))
    assert dicho.respuesta == citas.NO_DISPONIBLE


@pytest.mark.asyncio
async def test_si_el_crm_falla_no_se_confirma_nada_y_pasa_a_una_persona():
    error = ErrorDominio("crm_temporal", "no", 503, True)
    propuesta = await Citas(AgendaFalsa(error=error)).atender(turno("agendar cita", agendas=[agenda()]))
    assert propuesta.derivar and propuesta.respuesta == citas.NO_SE_PUDO
    propuesta = await Citas(AgendaFalsa(error=error)).atender(turno(elegida=f"cita:{AGENDA}:1900000000"))
    assert propuesta.derivar and "agendada" not in propuesta.respuesta


# ---- cliente HTTP -----------------------------------------------------------------------------------------
def crm_http(manejador):
    return ClienteCRM(
        "https://crm.invalid",
        SecretStr("credencial-ficticia"),
        frozenset({CUENTA}),
        transport=httpx.MockTransport(manejador),
    )


def json_cita(n=0):
    h = horario(n)
    return {"id": CITA, "inicio_utc": h.inicio_utc.isoformat(), "inicio_local": h.inicio_local.isoformat()}


@pytest.mark.asyncio
async def test_el_cliente_lee_los_horarios_y_el_cursor():
    vistos = []

    def manejador(request):
        vistos.append(request)
        items = [{k: v for k, v in json_cita(n).items() if k != "id"} for n in range(2)]
        return httpx.Response(200, json={"items": items, "next_cursor": horario(2).inicio_utc.isoformat()})

    libres = await CrmAgenda(crm_http(manejador)).horarios(CUENTA, AGENDA, 2, BASE)
    assert [h.inicio_utc for h in libres.items] == [BASE, BASE + timedelta(hours=1)]
    assert libres.siguiente == BASE + timedelta(hours=2)
    assert vistos[0].url.path.endswith(f"/agendas/{AGENDA}/horarios")
    assert vistos[0].url.params["limite"] == "2" and vistos[0].url.params["account_id"] == str(CUENTA)
    assert await CrmAgenda(crm_http(lambda r: httpx.Response(404))).horarios(CUENTA, AGENDA) is None


@pytest.mark.asyncio
async def test_el_cliente_agenda_con_clave_e_identidad_y_lee_los_rechazos_de_negocio():
    from renaser_conversacion.dominio.contratos import SujetoCanal

    sujeto = SujetoCanal(
        account_id=CUENTA,
        interlocutor="51999999001",
        conversation_id=nuevo_id(),
        message_id=nuevo_id(),
        provider_message_id="wamid.1",
        occurred_at=BASE,
        evidence_hash="a" * 64,
    )
    vistos = []

    def responder(estado, cuerpo):
        def manejador(request):
            vistos.append(request)
            return httpx.Response(estado, json=cuerpo)

        return manejador

    ok = await CrmAgenda(crm_http(responder(201, json_cita(1)))).agendar(sujeto, AGENDA, BASE, "cita:m1")
    assert ok.cita.id == CITA and vistos[0].headers["Idempotency-Key"] == "cita:m1"
    assert vistos[0].url.path.endswith(f"/agendas/{AGENDA}/citas")
    cuerpo = httpx.Response(200, content=vistos[0].content).json()
    assert cuerpo["subject_ref"]["message_id"] == str(sujeto.message_id) and cuerpo["inicio_utc"]

    ocupado = await CrmAgenda(crm_http(responder(409, {"codigo": "horario_ocupado"}))).agendar(
        sujeto, AGENDA, BASE, "k"
    )
    assert ocupado.motivo == "horario_ocupado" and ocupado.cita is None
    tiene = await CrmAgenda(
        crm_http(responder(409, {"codigo": "ya_tiene_cita", "cita": json_cita()}))
    ).agendar(sujeto, AGENDA, BASE, "k")
    assert tiene.motivo == "ya_tiene_cita" and tiene.existente.id == CITA
    invalido = await CrmAgenda(crm_http(responder(422, {"codigo": "horario_invalido"}))).reagendar(
        sujeto, CITA, BASE, "k"
    )
    assert invalido.motivo == "horario_invalido"
    with pytest.raises(ErrorDominio):  # un 409 que no es de la agenda sigue siendo un error
        await CrmAgenda(crm_http(responder(409, {"codigo": "otra_cosa"}))).agendar(sujeto, AGENDA, BASE, "k")
    with pytest.raises(ErrorDominio) as caida:
        await CrmAgenda(crm_http(responder(503, {}))).agendar(sujeto, AGENDA, BASE, "k")
    assert caida.value.retryable


@pytest.mark.asyncio
async def test_con_pago_antes_no_se_ofrecen_horarios_y_pasa_a_una_persona():
    crm = AgendaFalsa(horarios(3))
    c = Citas(crm)
    p = await c.atender(turno("agendar cita", agendas=[agenda(cobro="PAGO_ANTES")]))
    assert p.derivar and p.respuesta == citas.PAGO_PRIMERO and crm.llamadas == []
    p = await c.atender(turno(elegida=f"cita:{AGENDA}:1900000000", agendas=[agenda(cobro="PAGO_ANTES")]))
    assert p.derivar and crm.llamadas == []
    sin = await c.atender(turno("agendar cita", agendas=[agenda(cobro="PAGO_DESPUES")]))
    assert sin.contenido.rows and crm.llamadas


@pytest.mark.asyncio
async def test_con_pago_despues_agenda_y_pasa_a_una_persona_para_el_pago():
    crm = AgendaFalsa(horarios(3), Resultado(cita=cita(1)))
    c = Citas(crm)
    inicio = int(BASE.timestamp())
    p = await c.atender(turno(elegida=f"cita:{AGENDA}:{inicio}", agendas=[agenda(cobro="PAGO_DESPUES")]))
    assert p.derivar and "reservada" in p.respuesta and "pago" in p.respuesta
    assert p.motivo.startswith("cita:agendada_con_pago:") and crm.llamadas
    libre = await c.atender(turno(elegida=f"cita:{AGENDA}:{inicio}", agendas=[agenda()]))
    assert not libre.derivar and libre.motivo.startswith("cita:agendada:")
