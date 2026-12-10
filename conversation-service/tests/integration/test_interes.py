"""Spec 026: `POST /v1/interes` y la respuesta de la persona a un ofrecimiento de la landing."""

import copy
import json
from datetime import timedelta
from uuid import uuid4

import httpx
import pytest
from conftest import entrada
from fastapi.testclient import TestClient
from postulantes_util import anunciar
from pydantic import SecretStr
from recorridos_util import CODIGO_A, CODIGO_B, Mundo, gratuita

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.contratos import InteresRespuestaCRM
from renaser_conversacion.dominio.modelos import Entrada, Propuesta, ahora, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.crm import ClienteCRM
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.atribuciones import Atribuciones, InteresRespuestas
from renaser_conversacion.workers.cola import Cola
from renaser_conversacion.workers.envios import Despachador
from renaser_conversacion.workers.turnos import Turnos

TELEFONO = "51999999001"


class HerramientasFalsas:
    async def atender_turno(self, turno):
        if turno.get("intencion") == "inscribir":
            return Propuesta(respuesta="Para inscribirte, ¿cómo te llamas?", motivo="inscripcion_pide_nombre")
        return None


@pytest.fixture
def api(almacen, cuenta):
    with almacen.conexion() as conn:
        # El horario de contacto no es lo que se prueba aquí (salvo el caso que lo cambia).
        conn.execute(
            "INSERT INTO calendario_contacto(cuenta_id,hora_inicio,hora_fin) VALUES(%s,'00:00','23:59:59')",
            (cuenta["id"],),
        )
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        yield client


@pytest.fixture
def token(almacen, cuenta):
    return Autenticacion(almacen).alta_servicio(cuenta["ambito"], ["channel:send"], [cuenta["id"]])


def aprobar(almacen, cuenta, nombre="interes_evento", variables=("1", "2")):
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,variables,
            fuente,valid_until) VALUES(%s,%s,%s,%s,'es','APROBADA','CAMPANA',%s,'fixture',%s)""",
            (
                nuevo_id(),
                cuenta["ambito"],
                cuenta["id"],
                nombre,
                list(variables),
                ahora() + timedelta(days=30),
            ),
        )


def evento(
    codigo=CODIGO_A, nombre="Taller de liderazgo", dia="sáb 15/11 18:00", precio="S/ 30.00", etapa="DIA"
):
    return {
        "evento_id": str(uuid4()),
        "campana_codigo": codigo,
        "nombre": nombre,
        "dia": dia,
        "precio": precio,
        "etapa": etapa,
    }


def pedido(cuenta, eventos, interlocutor=TELEFONO, nombre="Ana"):
    unico_dia = len(eventos) == 1 and eventos[0]["etapa"] == "DIA"
    nombres = " o ".join(e["nombre"] for e in eventos)
    variables = {"1": nombre, "2": nombres} | ({"3": eventos[0]["dia"]} if unico_dia else {})
    return {
        "account_id": str(cuenta["id"]),
        "interlocutor": interlocutor,
        "nombre": nombre,
        "interes_mensaje_id": str(nuevo_id()),
        "eventos": eventos,
        "plantilla": {
            "name": "interes_evento_dia" if unico_dia else "interes_evento",
            "language": "es",
            "variables": variables,
        },
        "texto_normal": f"Hola {nombre} 👋 ¿Te interesa {nombres}? ¿Te ayudo a inscribirte?",
        "consentimiento": {
            "version": "2026-11-v1",
            "texto": "Autorizo a RENASER a escribirme por WhatsApp y correo sobre estas sesiones…",
            "aceptado_en": "2026-11-02T15:00:00Z",
            "origen": "LANDING",
        },
    }


def ofrecer(api, token, cuerpo):
    cabeceras = {"Authorization": "Bearer " + token, "Idempotency-Key": cuerpo["interes_mensaje_id"]}
    return api.post("/v1/interes", json=cuerpo, headers=cabeceras)


def envios(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM envio ORDER BY created_at").fetchall()


def despachar(almacen, canal=None):
    canal = canal or MetaFake()
    while Despachador(almacen, canal).una_vez():
        pass
    return canal


def toque(almacen, n, payload, tipo="button", texto="Sí"):
    """Lo que llega al tocar un botón de la plantilla (`button`) o una fila o botón interactivo."""
    if tipo == "button":
        contenido = {"type": "button", "button": {"payload": payload, "text": texto}}
    else:
        respuesta = {"id": payload, "title": texto}
        clave = "list_reply" if payload.startswith("INTERES_EV") else "button_reply"
        contenido = {"interactive": {"type": clave, clave: respuesta}}
    almacen.ingresar(
        [
            Entrada(
                cuenta_externa="111",
                provider_message_id=f"toque{n}",
                remitente=TELEFONO,
                tipo=tipo,
                texto=texto,
                timestamp=ahora().replace(microsecond=0),
                contenido=contenido,
            )
        ]
    )


def conversar(almacen, cuenta):
    """La persona escribió y el bot le contestó: ventana de 24 h abierta, conversación en automático."""
    almacen.ingresar([entrada("hola1", "hola")])
    cola = Cola(almacen)
    turno = cola.tomar()
    assert turno is not None
    assert cola.completar(turno, Propuesta(respuesta="Hola, ¿en qué te ayudo?"), "fake")
    despachar(almacen)


def sin_pendientes(almacen):
    with almacen.conexion() as conn:
        conn.execute("UPDATE envio SET estado='ACEPTADO' WHERE estado='PENDIENTE'")


# --- POST /v1/interes ---------------------------------------------------------------------------------------


def test_un_evento_de_pago_sin_conversacion_sale_como_plantilla_comercial_con_sus_botones(
    almacen, cuenta, api, token
):
    aprobar(almacen, cuenta)
    cuerpo = pedido(cuenta, [evento(etapa="DATOS", dia=None)])
    r = ofrecer(api, token, cuerpo)
    assert r.status_code == 200 and r.json()["resultado"] == "PLANTILLA"
    [envio] = envios(almacen)
    assert envio["origen"] == "CAMPANA" and envio["estado"] == "PENDIENTE"
    contenido = envio["contenido"]
    assert contenido["name"] == "interes_evento" and contenido["variables"]["1"] == "Ana"
    with almacen.conexion() as conn:
        oferta = conn.execute("SELECT * FROM oferta_interes").fetchone()
        decision = conn.execute("SELECT clase,decision FROM calendario_decision").fetchone()
        evidencia = conn.execute("SELECT evidencia FROM autorizacion_envio").fetchone()["evidencia"]
    # La autorización cita la casilla que aceptó en la landing (constitución I), no una acreditación genérica.
    assert (evidencia["version"], evidencia["origen"]) == ("2026-11-v1", "LANDING")
    assert evidencia["texto"] == cuerpo["consentimiento"]["texto"]
    assert contenido["quick_replies"] == [f"INTERES_SI:{oferta['id']}", f"INTERES_NO:{oferta['id']}"]
    assert (oferta["resultado"], oferta["estado"], str(oferta["envio_id"])) == (
        "PLANTILLA",
        "ENVIADA",
        r.json()["envio_id"],
    )
    assert decision == {"clase": "COMERCIAL", "decision": "PERMITIDO"}
    canal = despachar(almacen)
    assert len(canal.enviados) == 1


def _cuerpo_escribio(cuenta):
    cuerpo = pedido(cuenta, [evento()])
    cuerpo["consentimiento"] = {
        "version": "invitacion-v1",
        "texto": "Escribió antes a este número y se le invita a un evento.",
        "aceptado_en": "2026-11-20T15:00:00Z",
        "origen": "ESCRIBIO_AL_NUMERO",
    }
    return cuerpo


def test_quien_escribio_hace_tres_dias_recibe_plantilla_y_la_autorizacion_cita_su_mensaje(
    almacen, cuenta, api, token
):
    aprobar(almacen, cuenta, "interes_evento_dia", ("1", "2", "3"))
    almacen.ingresar([entrada("viejo1", "hola, quiero info")])
    with almacen.conexion() as conn:
        hace3 = ahora() - timedelta(days=3)
        conn.execute("UPDATE mensaje SET occurred_at=%s,revision=revision+1", (hace3,))
        conn.execute("UPDATE conversacion SET ultima_entrada=%s,revision=revision+1", (hace3,))
        mensaje = conn.execute("SELECT id,occurred_at FROM mensaje WHERE direccion='ENTRANTE'").fetchone()
    cuerpo = _cuerpo_escribio(cuenta)
    r = ofrecer(api, token, cuerpo)
    assert r.status_code == 200 and r.json()["resultado"] == "PLANTILLA", r.json()
    with almacen.conexion() as conn:
        evidencia = conn.execute("SELECT evidencia FROM autorizacion_envio").fetchone()["evidencia"]
        oferta = conn.execute("SELECT id FROM oferta_interes").fetchone()
    assert evidencia["origen"] == "ESCRIBIO_AL_NUMERO"
    assert evidencia["texto"] == cuerpo["consentimiento"]["texto"]
    assert evidencia["version"] == "invitacion-v1"
    assert evidencia["aceptado_en"].startswith("2026-11-20T15:00:00")
    assert evidencia["mensaje_id"] == str(mensaje["id"])
    assert evidencia["ultima_entrada"] == mensaje["occurred_at"].isoformat()
    assert evidencia["interes_mensaje_id"] == cuerpo["interes_mensaje_id"]
    assert evidencia["oferta_id"] == str(oferta["id"])


def test_quien_nunca_escribio_al_numero_se_rechaza_sin_crear_autorizacion(almacen, cuenta, api, token):
    aprobar(almacen, cuenta, "interes_evento_dia", ("1", "2", "3"))
    r = ofrecer(api, token, _cuerpo_escribio(cuenta))
    assert r.status_code == 200
    assert (r.json()["resultado"], r.json()["motivo"]) == ("RECHAZADO", "nunca_escribio")
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM autorizacion_envio").fetchone()["n"] == 0
        oferta = conn.execute("SELECT resultado,motivo,estado FROM oferta_interes").fetchone()
    assert oferta == {"resultado": "RECHAZADO", "motivo": "nunca_escribio", "estado": "NO_ENVIADA"}
    assert envios(almacen) == []


def test_un_origen_desconocido_no_pasa_el_contrato(almacen, cuenta, api, token):
    cuerpo = pedido(cuenta, [evento()])
    cuerpo["consentimiento"]["origen"] = "OTRO"
    assert ofrecer(api, token, cuerpo).status_code == 422


def test_un_evento_gratuito_con_dia_usa_la_plantilla_del_dia(almacen, cuenta, api, token):
    aprobar(almacen, cuenta, "interes_evento_dia", ("1", "2", "3"))
    cuerpo = pedido(cuenta, [evento(precio=None)])
    assert ofrecer(api, token, cuerpo).json()["resultado"] == "PLANTILLA"
    [envio] = envios(almacen)
    assert envio["contenido"]["name"] == "interes_evento_dia"
    assert envio["contenido"]["variables"] == {"1": "Ana", "2": "Taller de liderazgo", "3": "sáb 15/11 18:00"}


def test_varios_eventos_salen_en_un_solo_envio(almacen, cuenta, api, token):
    aprobar(almacen, cuenta)
    cuerpo = pedido(cuenta, [evento(), evento(CODIGO_B, "Charla gratuita", "dom 16/11 10:00", None)])
    assert ofrecer(api, token, cuerpo).json()["resultado"] == "PLANTILLA"
    assert len(envios(almacen)) == 1


def test_repetir_la_peticion_devuelve_lo_mismo_y_no_envia_dos_veces(almacen, cuenta, api, token):
    aprobar(almacen, cuenta)
    cuerpo = pedido(cuenta, [evento()])
    primera = ofrecer(api, token, cuerpo)
    segunda = ofrecer(api, token, cuerpo)
    assert primera.json() == segunda.json() and primera.json()["envio_id"]
    assert len(envios(almacen)) == 1
    otro = dict(cuerpo, nombre="Rosa")
    r = ofrecer(api, token, otro)
    assert r.status_code == 409 and r.json()["code"] == "idempotencia_conflicto"


def test_clave_distinta_del_interes_mensaje_id_es_invalida(almacen, cuenta, api, token):
    cuerpo = pedido(cuenta, [evento()])
    r = api.post(
        "/v1/interes",
        json=cuerpo,
        headers={"Authorization": "Bearer " + token, "Idempotency-Key": str(uuid4())},
    )
    assert r.status_code == 422 and r.json()["code"] == "clave_invalida"


def test_con_baja_responde_suprimido_y_no_envia(almacen, cuenta, api, token):
    aprobar(almacen, cuenta)
    with almacen.conexion() as conn:
        conn.execute(
            "INSERT INTO supresion(id,ambito,interlocutor,motivo,procedencia) "
            "VALUES(%s,%s,%s,'BAJA','canal')",
            (nuevo_id(), cuenta["ambito"], TELEFONO),
        )
    r = ofrecer(api, token, pedido(cuenta, [evento()])).json()
    assert r["resultado"] == "SUPRIMIDO" and envios(almacen) == []


def test_numero_pausado_se_rechaza_con_motivo(almacen, cuenta, api, token):
    aprobar(almacen, cuenta)
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE cuenta_canal SET estado='PAUSADO',revision=revision+1 WHERE id=%s", (cuenta["id"],)
        )
    r = ofrecer(api, token, pedido(cuenta, [evento()])).json()
    assert (r["resultado"], r["motivo"]) == ("RECHAZADO", "numero_no_activo")


def test_sin_la_plantilla_en_la_cuenta_se_rechaza_con_el_nombre_del_numero(almacen, cuenta, api, token):
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE cuenta_canal SET nombre='Kelin Merma',revision=revision+1 WHERE id=%s", (cuenta["id"],)
        )
    r = ofrecer(api, token, pedido(cuenta, [evento()])).json()
    assert (r["resultado"], r["motivo"]) == ("RECHAZADO", "Falta la plantilla en la cuenta de Kelin Merma")


def test_fuera_de_horario_se_rechaza_con_retry_after_y_se_reevalua_al_repetir(almacen, cuenta, api, token):
    aprobar(almacen, cuenta, "interes_evento_dia", ("1", "2", "3"))
    with almacen.conexion() as conn:
        conn.execute("UPDATE calendario_contacto SET hora_inicio='00:00',hora_fin='00:01'")
    cuerpo = pedido(cuenta, [evento()])
    r = ofrecer(api, token, cuerpo).json()
    assert r["resultado"] == "RECHAZADO" and r["motivo"] == "calendario_fuera_de_horario" and r["retry_after"]
    with almacen.conexion() as conn:
        conn.execute("UPDATE calendario_contacto SET hora_inicio='00:00',hora_fin='23:59:59'")
    segunda = ofrecer(api, token, cuerpo).json()
    assert segunda["resultado"] == "PLANTILLA", segunda


def test_con_la_ventana_abierta_y_el_bot_atendiendo_va_el_mensaje_normal_con_botones(
    almacen, cuenta, api, token
):
    conversar(almacen, cuenta)
    cuerpo = pedido(cuenta, [evento()])
    assert ofrecer(api, token, cuerpo).json()["resultado"] == "MENSAJE"
    [_, envio] = envios(almacen)
    assert envio["origen"] == "RESPUESTA"
    contenido = envio["contenido"]
    assert contenido["type"] == "interactive" and contenido["body"] == cuerpo["texto_normal"]
    with almacen.conexion() as conn:
        oferta = conn.execute("SELECT id FROM oferta_interes").fetchone()
    assert contenido["buttons"] == [
        {"id": f"INTERES_SI:{oferta['id']}", "title": "Sí, terminar"},
        {"id": f"INTERES_NO:{oferta['id']}", "title": "Ahora no"},
    ]


@pytest.mark.parametrize(
    "ocupar",
    [
        "UPDATE conversacion SET atencion='TOMADA',revision=revision+1",
        "UPDATE conversacion SET celular_hasta=now()+interval '1 hour',revision=revision+1",
    ],
)
def test_con_una_persona_o_la_pausa_por_celular_no_se_manda_nada(almacen, cuenta, api, token, ocupar):
    conversar(almacen, cuenta)
    with almacen.conexion() as conn:
        conn.execute(ocupar)
    antes = len(envios(almacen))
    r = ofrecer(api, token, pedido(cuenta, [evento()])).json()
    assert r["resultado"] == "OMITIDO_YA_CONVERSA" and len(envios(almacen)) == antes


async def test_con_un_recorrido_abierto_no_se_manda_nada(almacen, cuenta, api, token):
    mundo = Mundo(almacen, cuenta)
    mundo.campana(definicion=gratuita())
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    antes = len(envios(almacen))
    r = ofrecer(api, token, pedido(cuenta, [evento()])).json()
    assert r["resultado"] == "OMITIDO_YA_CONVERSA" and len(envios(almacen)) == antes


# --- La respuesta de la persona ---------------------------------------------------------------------------


class Banco:
    """El bot completo (turnos y canal) con dos campañas con recorrido y la persona que responde."""

    def __init__(self, almacen, cuenta, api, token):
        self.almacen, self.cuenta, self.api, self.token = almacen, cuenta, api, token
        self.canal = MetaFake()
        self.turnos = Turnos(almacen, Coordinador(almacen.settings), HerramientasFalsas())
        self.mundo = Mundo(almacen, cuenta)
        self.mundo.motor = self.turnos.recorridos
        self.n = 0
        aprobar(almacen, cuenta)
        aprobar(almacen, cuenta, "interes_evento_dia", ("1", "2", "3"))

    def campana(self, codigo, nombre, acceso="GRATIS"):
        self.mundo.campana(codigo, definicion=gratuita(), acceso=acceso)
        return {"evento_id": str(self.mundo.eventos[codigo]), "campana_codigo": codigo, "nombre": nombre}

    def ofrecer(self, eventos):
        cuerpo = pedido(self.cuenta, eventos)
        assert ofrecer(self.api, self.token, cuerpo).json()["resultado"] == "PLANTILLA"
        despachar(self.almacen, self.canal)
        with self.almacen.conexion() as conn:
            return conn.execute(
                "SELECT * FROM oferta_interes WHERE interes_mensaje_id=%s", (cuerpo["interes_mensaje_id"],)
            ).fetchone()

    async def tocar(self, payload, tipo="button", texto="Sí"):
        self.n += 1
        toque(self.almacen, self.n, payload, tipo, texto)
        assert await self.turnos.una_vez()
        assert Despachador(self.almacen, self.canal).una_vez()
        return list(self.canal.enviados.values())[-1]

    def sobres(self):
        with self.almacen.conexion() as conn:
            return conn.execute(
                "SELECT * FROM trabajo_integracion WHERE tipo='interes.respuesta' ORDER BY secuencia"
            ).fetchall()

    def atribuciones(self):
        with self.almacen.conexion() as conn:
            return [
                f["codigo"] for f in conn.execute("SELECT codigo FROM atribucion_campana ORDER BY created_at")
            ]


@pytest.fixture
def banco(almacen, cuenta, api, token):
    return Banco(almacen, cuenta, api, token)


async def test_si_con_un_evento_empieza_su_recorrido_saluda_por_el_nombre_y_avisa_al_crm(banco):
    liderazgo = banco.campana(CODIGO_A, "Taller de liderazgo")
    oferta = banco.ofrecer([dict(liderazgo, dia="sáb 15/11 18:00", precio=None, etapa="DIA")])
    enviado = await banco.tocar(f"INTERES_SI:{oferta['id']}", texto="Sí, terminar")
    assert enviado["body"].startswith(
        "¡Genial, Ana! 🎉 ¡Hola! Gracias por escribir sobre Taller de liderazgo"
    )
    assert enviado["type"] == "interactive"
    assert banco.atribuciones() == [CODIGO_A]  # como si hubiera escrito (c:<código>)
    [sobre] = banco.sobres()
    payload = InteresRespuestaCRM.model_validate(sobre["payload"])
    assert (payload.respuesta, str(payload.evento_id), str(payload.interes_mensaje_id)) == (
        "SI",
        liderazgo["evento_id"],
        str(oferta["interes_mensaje_id"]),
    )
    assert (sobre["entity_type"], str(sobre["entidad_id"])) == (
        "interes_mensaje",
        str(oferta["interes_mensaje_id"]),
    )
    with banco.almacen.conexion() as conn:
        recorrido = conn.execute("SELECT abierto,paso FROM recorrido").fetchone()
        estado = conn.execute("SELECT estado FROM oferta_interes").fetchone()["estado"]
    assert recorrido == {"abierto": True, "paso": "bienvenida"} and estado == "SI"


async def test_si_con_un_evento_de_pago_tambien_empieza_su_recorrido(banco):
    banco.mundo.campana(CODIGO_A, definicion=gratuita(), acceso="PAGO")
    pago = {"evento_id": str(banco.mundo.eventos[CODIGO_A]), "campana_codigo": CODIGO_A, "nombre": "Taller"}
    oferta = banco.ofrecer([dict(pago, dia=None, precio="S/ 30.00", etapa="DATOS")])
    enviado = await banco.tocar(f"INTERES_SI:{oferta['id']}")
    assert enviado["body"].startswith("¡Genial, Ana! 🎉")
    assert banco.atribuciones() == [CODIGO_A]


async def test_si_con_varios_muestra_la_lista_y_elegir_una_fila_empieza_ese_recorrido(banco):
    a = banco.campana(CODIGO_A, "Taller de liderazgo")
    b = banco.campana(CODIGO_B, "Charla de finanzas", acceso="PAGO")
    oferta = banco.ofrecer(
        [
            dict(a, dia="sáb 15/11", precio=None, etapa="DIA"),
            dict(b, dia="dom 16/11", precio="S/ 30.00", etapa="DIA"),
        ]
    )
    lista = await banco.tocar(f"INTERES_SI:{oferta['id']}")
    assert lista["type"] == "interactive" and lista["body"].startswith("¡Genial, Ana! 🎉")
    assert [(f["title"], f["description"]) for f in lista["rows"]] == [
        ("Taller de liderazgo", "sáb 15/11 · Gratis"),
        ("Charla de finanzas", "dom 16/11 · S/ 30.00"),
    ]
    assert banco.atribuciones() == []  # elegir una fila es lo que atribuye
    elegido = await banco.tocar(
        f"INTERES_EV:{oferta['id']}:1", tipo="interactive", texto="Charla de finanzas"
    )
    assert elegido["body"].startswith("¡Genial, Ana! 🎉") and banco.atribuciones() == [CODIGO_B]
    # Después de terminar uno puede pedir el otro.
    otro = await banco.tocar(f"INTERES_EV:{oferta['id']}:0", tipo="interactive", texto="Taller de liderazgo")
    assert otro["body"].startswith("¡Genial, Ana! 🎉") and banco.atribuciones() == [CODIGO_B, CODIGO_A]
    respuestas = [InteresRespuestaCRM.model_validate(s["payload"]) for s in banco.sobres()]
    assert [(r.respuesta, str(r.evento_id) if r.evento_id else None) for r in respuestas] == [
        ("SI", None),
        ("SI", b["evento_id"]),
        ("SI", a["evento_id"]),
    ]
    assert [s["secuencia"] for s in banco.sobres()] == [1, 2, 3]


async def test_ahora_no_responde_corto_y_avisa_al_crm(banco):
    a = banco.campana(CODIGO_A, "Taller de liderazgo")
    oferta = banco.ofrecer([dict(a, dia=None, precio=None, etapa="DATOS")])
    enviado = await banco.tocar(f"INTERES_NO:{oferta['id']}", texto="Ahora no")
    assert enviado["body"] == "¡Entendido, Ana! 🙌 Si cambias de idea, aquí estamos."
    [sobre] = banco.sobres()
    assert (sobre["payload"]["respuesta"], sobre["payload"].get("evento_id")) == ("NO", None)
    assert banco.atribuciones() == []
    with banco.almacen.conexion() as conn:
        assert conn.execute("SELECT estado FROM oferta_interes").fetchone()["estado"] == "NO"
        assert conn.execute("SELECT count(*) AS n FROM recorrido").fetchone()["n"] == 0


async def test_el_toque_de_otra_persona_o_de_una_oferta_ajena_no_hace_nada(banco):
    a = banco.campana(CODIGO_A, "Taller de liderazgo")
    banco.ofrecer([dict(a, dia=None, precio=None, etapa="DATOS")])
    banco.n += 1
    toque(banco.almacen, banco.n, f"INTERES_SI:{nuevo_id()}")
    with banco.almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM interes_respuesta").fetchone()["n"] == 0
    assert banco.sobres() == []


async def test_el_texto_libre_lleva_los_eventos_ofrecidos_como_contexto_de_la_ia(banco):
    a = banco.campana(CODIGO_A, "Taller de liderazgo")
    banco.ofrecer([dict(a, dia="sáb 15/11", precio="S/ 30.00", etapa="DIA")])
    vistos = []

    class CoordinadorQueMira(Coordinador):
        async def responder_medido(self, contexto, **medicion):
            vistos.append(contexto.get("eventos_ofrecidos"))
            return await super().responder_medido(contexto, **medicion)

    banco.turnos.coordinador = CoordinadorQueMira(banco.almacen.settings)
    banco.almacen.ingresar([entrada("libre1", "tengo una duda sobre el estacionamiento del lugar")])
    assert await banco.turnos.una_vez()
    assert vistos == [[{"evento": "Taller de liderazgo", "dia": "sáb 15/11", "precio": "S/ 30.00"}]]


# --- El aviso al CRM por la cola de integración -----------------------------------------------------------


async def test_el_sobre_interes_respuesta_llega_al_crm_en_su_ruta(banco, almacen, cuenta):
    a = banco.campana(CODIGO_A, "Taller de liderazgo")
    oferta = banco.ofrecer([dict(a, dia=None, precio=None, etapa="DATOS")])
    await banco.tocar(f"INTERES_NO:{oferta['id']}")
    recibidos = []

    def crm(request):
        ruta = request.url.path.removeprefix("/api/integraciones/conversacion/v1")
        if request.method == "GET":
            return httpx.Response(404)
        body = json.loads(request.content)
        recibidos.append((ruta, body, request.headers["Idempotency-Key"]))
        return httpx.Response(200, json={"event_id": body["event_id"], "revision": 1, "estado": "APLICADO"})

    cliente = ClienteCRM(
        "https://crm.invalid", SecretStr("x"), frozenset({cuenta["id"]}), transport=httpx.MockTransport(crm)
    )
    # Las atribuciones y las respuestas de interés tienen cada una su cola: no se pisan.
    assert not await Atribuciones(almacen, cliente).una_vez()
    assert await InteresRespuestas(almacen, cliente).una_vez()
    [(ruta, body, clave)] = recibidos
    assert ruta == "/interes-respuestas" and clave == body["event_id"]
    assert (body["type"], body["entity_type"], body["entity_id"]) == (
        "interes.respuesta",
        "interes_mensaje",
        str(oferta["interes_mensaje_id"]),
    )
    assert body["payload"]["respuesta"] == "NO" and body["payload"]["subject_ref"]["interlocutor"] == TELEFONO
    assert not await InteresRespuestas(almacen, cliente).una_vez()


# Spec 046: la difusión con la plantilla invitacion_evento va por /v1/interes con el permiso de la difusión.
EVIDENCIA_EXCEL = {"archivo": "lista-diciembre.xlsx", "fila": "7", "importado_por": "equipo"}


def _cuerpo_difusion(banco, origen="IMPORTADO_ACEPTO", evidencia=None):
    liderazgo = banco.campana(CODIGO_A, "Taller de liderazgo")
    aprobar(banco.almacen, banco.cuenta, "invitacion_evento", ("1", "2", "3"))
    cuerpo = pedido(banco.cuenta, [dict(liderazgo, dia="sáb 15/11 18:00", precio=None, etapa="DIA")])
    cuerpo["plantilla"]["name"] = "invitacion_evento"
    cuerpo["consentimiento"] = {
        "version": "excel-v1",
        "texto": "Aceptó recibir mensajes de RENASER",
        "aceptado_en": "2026-12-01T15:00:00Z",
        "origen": origen,
        "evidencia": EVIDENCIA_EXCEL if evidencia is None else evidencia,
    }
    return cuerpo


@pytest.mark.parametrize("origen", ["IMPORTADO_ACEPTO", "INSCRITO_EVENTO"])
def test_la_difusion_manda_invitacion_evento_con_botones_y_cita_su_evidencia(
    almacen, cuenta, api, token, banco, origen
):
    cuerpo = _cuerpo_difusion(banco, origen)
    r = ofrecer(api, token, cuerpo)
    assert r.status_code == 200 and r.json()["resultado"] == "PLANTILLA", r.json()
    with almacen.conexion() as conn:
        oferta = conn.execute("SELECT id FROM oferta_interes").fetchone()
        envio = conn.execute("SELECT contenido FROM envio").fetchone()
        aut = conn.execute("SELECT finalidad,evidencia FROM autorizacion_envio").fetchone()
    contenido = envio["contenido"]
    assert contenido["name"] == "invitacion_evento"
    assert contenido["quick_replies"] == [f"INTERES_SI:{oferta['id']}", f"INTERES_NO:{oferta['id']}"]
    evidencia = aut["evidencia"]
    assert aut["finalidad"] == "CAMPANA"
    assert (evidencia["origen"], evidencia["version"]) == (origen, "excel-v1")
    assert evidencia["evidencia"] == EVIDENCIA_EXCEL
    assert evidencia["interes_mensaje_id"] == cuerpo["interes_mensaje_id"]


def test_la_difusion_con_evidencia_en_blanco_no_envia_ni_autoriza(almacen, cuenta, api, token, banco):
    cuerpo = _cuerpo_difusion(banco, evidencia={"archivo": "lista.xlsx", "fila": "  "})
    r = ofrecer(api, token, cuerpo).json()
    assert (r["resultado"], r["motivo"]) == ("RECHAZADO", "sin_permiso")
    with almacen.conexion() as conn:
        assert conn.execute("SELECT 1 FROM autorizacion_envio").fetchone() is None
    assert envios(almacen) == []


def test_el_contrato_exige_evidencia_con_los_origenes_de_difusion_y_no_con_los_otros(
    almacen, cuenta, api, token, banco
):
    base = _cuerpo_difusion(banco)
    for evidencia in ({}, None):
        cuerpo = copy.deepcopy(base)
        del cuerpo["consentimiento"]["evidencia"]
        if evidencia is not None:
            cuerpo["consentimiento"]["evidencia"] = evidencia
        assert ofrecer(api, token, cuerpo).status_code == 422
    landing = pedido(cuenta, [evento()])
    landing["consentimiento"]["evidencia"] = {"archivo": "x"}
    assert ofrecer(api, token, landing).status_code == 422


async def test_tocar_si_en_una_invitacion_de_difusion_inscribe_con_el_codigo_de_la_campana(banco):
    cuerpo = _cuerpo_difusion(banco)
    assert ofrecer(banco.api, banco.token, cuerpo).json()["resultado"] == "PLANTILLA"
    despachar(banco.almacen, banco.canal)
    with banco.almacen.conexion() as conn:
        oferta = conn.execute("SELECT id FROM oferta_interes").fetchone()
    enviado = await banco.tocar(f"INTERES_SI:{oferta['id']}", texto="Sí, terminar")
    assert enviado["body"].startswith("¡Genial, Ana! 🎉")
    assert banco.atribuciones() == [CODIGO_A]


def test_la_difusion_por_interes_rechaza_a_un_postulante_sin_enviar(almacen, cuenta, api, token, banco):
    anunciar(almacen, telefono="+" + TELEFONO)
    r = ofrecer(api, token, _cuerpo_difusion(banco)).json()
    assert (r["resultado"], r["motivo"]) == ("RECHAZADO", "postulante")
    with almacen.conexion() as conn:
        assert conn.execute("SELECT 1 FROM autorizacion_envio").fetchone() is None
    assert envios(almacen) == []


def test_la_landing_no_se_ve_afectada_por_la_regla_de_postulantes(almacen, cuenta, api, token):
    aprobar(almacen, cuenta, "interes_evento_dia", ("1", "2", "3"))
    anunciar(almacen, telefono="+" + TELEFONO)
    r = ofrecer(api, token, pedido(cuenta, [evento()])).json()
    assert r["resultado"] == "PLANTILLA", r
