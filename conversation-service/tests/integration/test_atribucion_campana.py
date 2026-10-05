"""PAR-06: el enlace `(c:…)` de una campaña en el recorrido nuevo.

El servicio conserva el código con el mensaje, lo entrega al CRM por `/atribuciones` (mismo
protocolo recuperable que las observaciones) y el modelo nunca ve el código. El doble HTTP
reproduce el contrato; la resolución real la acredita `AtribucionesConversacionIT` en Java.
"""

import json

import httpx
from conftest import entrada
from pydantic import SecretStr

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.dominio.campanas import codigo_en, sin_codigo
from renaser_conversacion.dominio.contratos import AtribucionCRM
from renaser_conversacion.infraestructura.crm import ClienteCRM
from renaser_conversacion.workers.atribuciones import Atribuciones
from renaser_conversacion.workers.retencion import Retencion
from renaser_conversacion.workers.sincronizacion import Sincronizacion
from renaser_conversacion.workers.turnos import Turnos

CODIGO = "7k2m9qxa"


class CRMFalso:
    """Adaptador de atribuciones en memoria: dedup por event_id y códigos conocidos."""

    def __init__(self, conocidos=(CODIGO,)):
        self.conocidos, self.resultados, self.posts = set(conocidos), {}, []
        self.perder_ack = 0

    def __call__(self, request):
        ruta = request.url.path.removeprefix("/api/integraciones/conversacion/v1")
        if request.method == "GET":
            assert ruta.startswith("/atribuciones/") and request.url.params["account_id"]
            event_id = ruta.rsplit("/", 1)[1]
            if event_id in self.resultados:
                return httpx.Response(200, json=self.resultados[event_id])
            return httpx.Response(404)
        assert request.method == "POST" and ruta == "/atribuciones"
        body = json.loads(request.content)
        assert request.headers["Idempotency-Key"] == body["event_id"]
        self.posts.append(body)
        if body["event_id"] not in self.resultados:
            codigo = AtribucionCRM.model_validate(body["payload"]).codigo
            self.resultados[body["event_id"]] = {"event_id": body["event_id"], "revision": 1} | (
                {"estado": "APLICADO"}
                if codigo in self.conocidos
                else {"estado": "RECHAZADO", "reason": "codigo_desconocido"}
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


def test_codigo_mismo_patron_que_el_crm():
    assert codigo_en("Hola, quiero info de Riqueza (c:7K2M9QXA)") == CODIGO
    assert codigo_en("Hola (renaser-riqueza-16)") is None
    # i, l, o y u no existen en el alfabeto del código.
    assert codigo_en("(c:7k2m9qxi)") is None
    assert sin_codigo("Hola, quiero info de Riqueza (c:7k2m9qxa)") == "Hola, quiero info de Riqueza"
    assert sin_codigo("  sin código  ") == "  sin código  "


async def test_enlace_de_campana_se_conserva_y_llega_al_crm(almacen, cuenta):
    almacen.ingresar([entrada("c1", f"Hola, quiero info de Riqueza (c:{CODIGO})")])
    [a] = filas(almacen, "atribucion_campana")
    assert a["codigo"] == CODIGO
    [t] = filas(almacen, "trabajo_integracion")
    assert t["tipo"] == "atribucion.campana" and t["entidad_id"] == a["id"]

    crm = CRMFalso()
    crm.perder_ack = 1
    worker = Atribuciones(almacen, cliente(cuenta, crm))
    # La observación y la atribución comparten la cola sin pisarse: Sincronizacion no la toma.
    assert not await Sincronizacion(almacen, cliente(cuenta, crm)).una_vez()
    assert await worker.una_vez()
    [t] = filas(almacen, "trabajo_integracion")
    # El ACK perdido se reconcilia por GET: un solo efecto, resultado APLICADO.
    assert t["estado"] == "APLICADO" and len(crm.posts) == 1
    payload = crm.posts[0]["payload"]
    assert payload["codigo"] == CODIGO and payload["canal"] == "WHATSAPP"
    assert payload["subject_ref"]["interlocutor"] == "51999999001"
    assert not await worker.una_vez()


async def test_webhook_repetido_no_duplica_la_atribucion(almacen, cuenta):
    mensaje = entrada("c1", f"Quiero ir (c:{CODIGO})")
    almacen.ingresar([mensaje])
    assert almacen.ingresar([mensaje])["duplicados"] == 1
    assert len(filas(almacen, "atribucion_campana")) == 1
    assert len(filas(almacen, "trabajo_integracion")) == 1


async def test_codigo_desconocido_termina_sin_reintento(almacen, cuenta):
    almacen.ingresar([entrada("c1", "Hola (c:zzzzzzzz)")])
    crm = CRMFalso()
    assert await Atribuciones(almacen, cliente(cuenta, crm)).una_vez()
    [t] = filas(almacen, "trabajo_integracion")
    assert t["estado"] == "RECHAZADO" and t["resultado"]["reason"] == "codigo_desconocido"


async def test_sin_codigo_no_hay_atribucion(almacen, cuenta):
    almacen.ingresar([entrada("c1", "Hola, ¿cuál es el horario?")])
    assert filas(almacen, "atribucion_campana") == []
    assert filas(almacen, "trabajo_integracion") == []


async def test_atribucion_alterada_no_se_acredita(almacen, cuenta):
    almacen.ingresar([entrada("c1", f"Hola (c:{CODIGO})")])
    with almacen.conexion() as conn:
        # La fila ya no corresponde al código del sobre (ni al texto del mensaje).
        conn.execute("UPDATE atribucion_campana SET codigo='zzzzzzzz'")
    crm = CRMFalso()
    assert await Atribuciones(almacen, cliente(cuenta, crm)).una_vez()
    [t] = filas(almacen, "trabajo_integracion")
    assert t["estado"] == "INTERVENCION" and t["resultado"]["reason"] == "atribucion_no_acreditada"
    assert crm.posts == []


async def test_el_modelo_no_ve_el_codigo_y_la_captura_se_acredita(almacen, cuenta):
    vistos = []

    class Espia(Coordinador):
        async def responder_medido(self, contexto, **medicion):
            vistos.append([e["texto"] for e in contexto["entradas"]])
            return await super().responder_medido(contexto, **medicion)

    almacen.ingresar([entrada("c1", f"Me llamo Rosa (c:{CODIGO})")])
    assert await Turnos(almacen, Espia(almacen.settings)).una_vez()
    assert vistos == [["Me llamo Rosa"]]
    [o] = filas(almacen, "observacion")
    assert (o["valor"], o["evidencia"]) == ("Rosa", "Me llamo Rosa")
    [s] = [m for m in filas(almacen, "mensaje") if m["direccion"] == "SALIENTE"]
    assert CODIGO not in s["texto"]

    class CRMObservaciones:
        posts = []

        def __call__(self, request):
            if request.method == "GET":
                return httpx.Response(404)
            body = json.loads(request.content)
            self.posts.append(body)
            return httpx.Response(
                200, json={"event_id": body["event_id"], "estado": "APLICADO", "revision": 1}
            )

    crm = CRMObservaciones()
    # La observación se acredita contra el texto guardado sin el enlace; no queda en revisión humana.
    assert await Sincronizacion(almacen, cliente(cuenta, crm)).una_vez()
    observaciones = [t for t in filas(almacen, "trabajo_integracion") if t["tipo"] == "observacion.captada"]
    assert [t["estado"] for t in observaciones] == ["APLICADO"]


def test_eliminar_sujeto_borra_la_atribucion(almacen, cuenta):
    almacen.ingresar([entrada("c1", f"Hola (c:{CODIGO})")])
    conteos = Retencion(almacen).eliminar_sujeto(cuenta["ambito"], "51999999001", "prueba")
    assert filas(almacen, "atribucion_campana") == []
    assert filas(almacen, "trabajo_integracion") == []
    assert conteos
