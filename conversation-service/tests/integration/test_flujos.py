"""PAR-04: respuestas de WhatsApp Flows (encuesta de feedback, elección de días) en el recorrido nuevo.

El servicio conserva la respuesta con el mensaje, la entrega al CRM por `/flujos` (protocolo
recuperable de las observaciones) y el modelo nunca ve el JSON crudo ni responde a un formulario.
El doble HTTP reproduce el contrato; el efecto real lo acredita `FlujosConversacionIT` en Java.
"""

import json
from uuid import uuid4

import httpx
from conftest import entrada
from pydantic import SecretStr

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.dominio.contratos import FlujoCRM
from renaser_conversacion.dominio.flujos import respuesta
from renaser_conversacion.dominio.modelos import Entrada, ahora
from renaser_conversacion.infraestructura.crm import ClienteCRM
from renaser_conversacion.workers.atribuciones import Atribuciones, Flujos
from renaser_conversacion.workers.retencion import Retencion
from renaser_conversacion.workers.turnos import Turnos

ASISTENTE = str(uuid4())
FEEDBACK = {"calificacion": 5, "bien": "La charla", "mejorar": "El sonido"}


def formulario(message_id="f1", token=f"feedback_evento:{ASISTENTE}", datos=None, crudo=None):
    cuerpo = crudo if crudo is not None else json.dumps({"flow_token": token} | (datos or FEEDBACK))
    mensaje = {
        "id": message_id,
        "from": "51999999001",
        "type": "interactive",
        "interactive": {"type": "nfm_reply", "nfm_reply": {"name": "flow", "response_json": cuerpo}},
    }
    return Entrada(
        cuenta_externa="111",
        provider_message_id=message_id,
        remitente="51999999001",
        tipo="interactive",
        texto="",
        timestamp=ahora().replace(microsecond=0),
        contenido=mensaje,
    )


class CRMFalso:
    """Adaptador de flujos en memoria: dedup por event_id; el asistente conocido es ASISTENTE."""

    def __init__(self):
        self.resultados, self.posts = {}, []
        self.perder_ack = 0

    def __call__(self, request):
        ruta = request.url.path.removeprefix("/api/integraciones/conversacion/v1")
        if request.method == "GET":
            assert ruta.startswith("/flujos/") and request.url.params["account_id"]
            event_id = ruta.rsplit("/", 1)[1]
            if event_id in self.resultados:
                return httpx.Response(200, json=self.resultados[event_id])
            return httpx.Response(404)
        assert request.method == "POST" and ruta == "/flujos"
        body = json.loads(request.content)
        assert request.headers["Idempotency-Key"] == body["event_id"]
        self.posts.append(body)
        if body["event_id"] not in self.resultados:
            flujo = FlujoCRM.model_validate(body["payload"])
            propio = flujo.flow_token.endswith(ASISTENTE)
            self.resultados[body["event_id"]] = {"event_id": body["event_id"], "revision": 1} | (
                {"estado": "APLICADO"} if propio else {"estado": "RECHAZADO", "reason": "asistente_ajeno"}
            )
        if self.perder_ack:
            self.perder_ack -= 1
            raise httpx.ReadTimeout("ACK perdido", request=request)
        return httpx.Response(200, json=self.resultados[body["event_id"]])


def cliente(cuenta, crm):
    return ClienteCRM(
        "https://crm.invalid",
        SecretStr("credencial-ficticia"),
        frozenset({cuenta["id"]}),
        transport=httpx.MockTransport(crm),
    )


def filas(almacen, tabla):
    with almacen.conexion() as conn:
        return conn.execute(f"SELECT * FROM {tabla} ORDER BY created_at").fetchall()  # noqa: S608


def test_respuesta_acotada():
    assert respuesta(formulario().contenido) == (f"feedback_evento:{ASISTENTE}", FEEDBACK)
    dias = {"dias": [str(uuid4()), str(uuid4())]}
    assert respuesta(formulario(token=f"seleccion_dias:{ASISTENTE}", datos=dias).contenido)[1] == dias
    # Sin flow_token, con objetos anidados, demasiado grande o JSON roto: no se entrega nada.
    assert respuesta(formulario(crudo=json.dumps(FEEDBACK)).contenido) is None
    assert respuesta(formulario(datos={"x": {"y": 1}}).contenido) is None
    assert respuesta(formulario(datos={"bien": "a" * 3000}).contenido) is None
    assert respuesta(formulario(crudo="{roto").contenido) is None
    assert respuesta(formulario(crudo="x" * 20000).contenido) is None


async def test_encuesta_se_conserva_y_llega_al_crm_una_vez(almacen, cuenta):
    almacen.ingresar([formulario()])
    [f] = filas(almacen, "flujo_respuesta")
    assert f["flow_token"] == f"feedback_evento:{ASISTENTE}" and f["datos"] == FEEDBACK
    [t] = filas(almacen, "trabajo_integracion")
    assert t["tipo"] == "flujo.respondido" and t["entidad_id"] == f["id"]

    crm = CRMFalso()
    crm.perder_ack = 1
    # Atribuciones y flujos comparten la cola sin pisarse.
    assert not await Atribuciones(almacen, cliente(cuenta, crm)).una_vez()
    worker = Flujos(almacen, cliente(cuenta, crm))
    assert await worker.una_vez()
    [t] = filas(almacen, "trabajo_integracion")
    assert t["estado"] == "APLICADO" and len(crm.posts) == 1
    payload = crm.posts[0]["payload"]
    assert payload["datos"] == FEEDBACK and payload["subject_ref"]["interlocutor"] == "51999999001"
    assert not await worker.una_vez()


async def test_webhook_repetido_no_duplica(almacen, cuenta):
    mensaje = formulario()
    almacen.ingresar([mensaje])
    assert almacen.ingresar([mensaje])["duplicados"] == 1
    assert len(filas(almacen, "flujo_respuesta")) == 1
    assert len(filas(almacen, "trabajo_integracion")) == 1


async def test_token_de_otra_persona_termina_rechazado(almacen, cuenta):
    almacen.ingresar([formulario(token=f"feedback_evento:{uuid4()}")])
    assert await Flujos(almacen, cliente(cuenta, CRMFalso())).una_vez()
    [t] = filas(almacen, "trabajo_integracion")
    assert t["estado"] == "RECHAZADO" and t["resultado"]["reason"] == "asistente_ajeno"


async def test_respuesta_invalida_no_se_entrega(almacen, cuenta):
    almacen.ingresar([formulario(crudo=json.dumps(FEEDBACK))])
    assert filas(almacen, "flujo_respuesta") == []
    assert filas(almacen, "trabajo_integracion") == []


async def test_fila_alterada_no_se_acredita(almacen, cuenta):
    almacen.ingresar([formulario()])
    with almacen.conexion() as conn:
        conn.execute("""UPDATE flujo_respuesta SET datos='{"calificacion": 1}'""")
    crm = CRMFalso()
    assert await Flujos(almacen, cliente(cuenta, crm)).una_vez()
    [t] = filas(almacen, "trabajo_integracion")
    assert t["estado"] == "INTERVENCION" and t["resultado"]["reason"] == "evento_no_acreditado"
    assert crm.posts == []


async def test_un_formulario_no_abre_turno_ni_llega_crudo_al_modelo(almacen, cuenta, faq):
    vistos = []

    class Espia(Coordinador):
        async def responder_medido(self, contexto, **medicion):
            vistos.append([(m["tipo"], m["texto"], m["contenido"]) for m in contexto["historial"]])
            return await super().responder_medido(contexto, **medicion)

    almacen.ingresar([formulario()])
    # Sin nada pendiente, la respuesta del Flow no pide contestación del bot.
    assert not await Turnos(almacen, Espia(almacen.settings)).una_vez()
    with almacen.conexion() as conn:
        c = conn.execute("SELECT * FROM conversacion").fetchone()
    assert c["procesada_hasta"] == c["ultima_entrada_secuencia"] and c["ultima_entrada"] is not None

    almacen.ingresar([entrada("t1", "¿Cuál es el horario?")])
    assert await Turnos(almacen, Espia(almacen.settings)).una_vez()
    [historial] = vistos
    formulario_visto = historial[0]
    assert formulario_visto == (
        "interactive",
        "",
        {"type": "interactive", "interactive": {"type": "nfm_reply"}},
    )
    assert "response_json" not in json.dumps(historial, default=str)


def test_eliminar_sujeto_borra_la_respuesta(almacen, cuenta):
    almacen.ingresar([formulario()])
    Retencion(almacen).eliminar_sujeto(cuenta["ambito"], "51999999001", "prueba")
    assert filas(almacen, "flujo_respuesta") == []
    assert filas(almacen, "trabajo_integracion") == []
