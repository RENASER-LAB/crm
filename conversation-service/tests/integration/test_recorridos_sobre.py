"""T016: cada cambio del recorrido llega al CRM como `recorrido.cambio`, en orden y sin duplicar."""

import json

import httpx
from pydantic import SecretStr
from recorridos_util import CODIGO_A, Mundo, gratuita

from renaser_conversacion.dominio.contratos import RecorridoCambioCRM
from renaser_conversacion.infraestructura.crm import ClienteCRM
from renaser_conversacion.workers.atribuciones import RecorridosCambio
from renaser_conversacion.workers.cola import ColaIntegracion


class CRMFalso:
    """Adaptador de `/recorridos` en memoria: dedup por event_id (el CRM proyecta, no decide)."""

    def __init__(self):
        self.resultados, self.posts = {}, []
        self.perder_ack = 0
        self.caido = False

    def __call__(self, request):
        if self.caido:
            return httpx.Response(503)
        ruta = request.url.path.removeprefix("/api/integraciones/conversacion/v1")
        if request.method == "GET":
            assert ruta.startswith("/recorridos/") and request.url.params["account_id"]
            event_id = ruta.rsplit("/", 1)[1]
            if event_id in self.resultados:
                return httpx.Response(200, json=self.resultados[event_id])
            return httpx.Response(404)
        assert request.method == "POST" and ruta == "/recorridos"
        body = json.loads(request.content)
        assert request.headers["Idempotency-Key"] == body["event_id"]
        self.posts.append(body)
        self.resultados.setdefault(
            body["event_id"], {"event_id": body["event_id"], "revision": 1, "estado": "APLICADO"}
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


async def entregar_todo(worker, tope=20):
    n = 0
    while n < tope and await worker.una_vez():
        n += 1
    return n


def trabajos(almacen):
    with almacen.conexion() as conn:
        return conn.execute(
            "SELECT * FROM trabajo_integracion WHERE tipo='recorrido.cambio' ORDER BY secuencia"
        ).fetchall()


async def recorrer(almacen, cuenta):
    mundo = Mundo(almacen, cuenta)
    campana = mundo.campana(definicion=gratuita())
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    await mundo.decir(boton=f"paso:{campana}:1:bienvenida:o2")
    await mundo.decir(boton=f"paso:{campana}:1:detalles:o3")
    return mundo, campana


async def test_cada_fila_de_evento_se_entrega_al_crm_en_orden(almacen, cuenta):
    _, campana = await recorrer(almacen, cuenta)
    assert [t["estado"] for t in trabajos(almacen)] == ["PENDIENTE"] * 3
    crm = CRMFalso()
    assert await entregar_todo(RecorridosCambio(almacen, cliente(cuenta, crm))) == 3
    assert [t["estado"] for t in trabajos(almacen)] == ["APLICADO"] * 3
    cuerpos = [RecorridoCambioCRM.model_validate(p["payload"]) for p in crm.posts]
    assert [p["entity_version"] for p in crm.posts] == [1, 2, 3]
    assert [c.paso for c in cuerpos] == ["bienvenida", "detalles", "bienvenida"]
    assert all(c.campana_id == campana and c.version == 1 and c.abierto for c in cuerpos)
    assert len({p["entity_id"] for p in crm.posts}) == 1  # un solo recorrido
    assert all(p["type"] == "recorrido.cambio" and p["entity_type"] == "recorrido" for p in crm.posts)


async def test_un_ack_perdido_se_reconcilia_sin_duplicar_el_efecto(almacen, cuenta):
    await recorrer(almacen, cuenta)
    crm = CRMFalso()
    crm.perder_ack = 1
    await entregar_todo(RecorridosCambio(almacen, cliente(cuenta, crm)))
    assert [t["estado"] for t in trabajos(almacen)] == ["APLICADO"] * 3
    assert len(crm.posts) == 3 and len(crm.resultados) == 3


async def test_con_el_crm_caido_los_cambios_esperan_y_no_se_pierden(almacen, cuenta):
    await recorrer(almacen, cuenta)
    crm = CRMFalso()
    crm.caido = True
    worker = RecorridosCambio(almacen, cliente(cuenta, crm))
    assert await worker.una_vez()  # lo intenta y lo deja para reintentar
    assert [t["estado"] for t in trabajos(almacen)] == ["PENDIENTE"] * 3
    assert crm.posts == []
    sin_crm = RecorridosCambio(almacen, None)
    assert not await sin_crm.una_vez()  # sin cliente no reclama nada


async def test_el_cierre_viaja_con_su_motivo(almacen, cuenta):
    mundo, campana = await recorrer(almacen, cuenta)
    with almacen.conexion() as conn:
        conn.execute("UPDATE recorrido SET paso='gracias',revision=revision+1")
    await mundo.decir(boton=f"paso:{campana}:1:gracias:o1")
    crm = CRMFalso()
    await entregar_todo(RecorridosCambio(almacen, cliente(cuenta, crm)))
    ultimo = RecorridoCambioCRM.model_validate(crm.posts[-1]["payload"])
    assert (ultimo.abierto, ultimo.motivo_cierre) == (False, "TERMINADO")


async def test_un_evento_alterado_no_se_acredita_y_no_sale(almacen, cuenta):
    await recorrer(almacen, cuenta)
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE trabajo_integracion SET entidad_id=%s,revision=revision+1 WHERE secuencia=2",
            (cuenta["id"],),
        )
    crm = CRMFalso()
    await entregar_todo(RecorridosCambio(almacen, cliente(cuenta, crm)))
    estados = {t["secuencia"]: t["estado"] for t in trabajos(almacen)}
    assert estados[1] == "APLICADO" and estados[2] != "APLICADO"
    assert [p["entity_version"] for p in crm.posts] == [1]


async def test_la_cola_no_mezcla_este_tipo_con_los_demas(almacen, cuenta):
    await recorrer(almacen, cuenta)
    assert (
        ColaIntegracion(almacen).tomar("atribucion.campana", "conversation-service") is not None
    )  # el código
    assert ColaIntegracion(almacen).tomar("observacion.captada", "conversation-service") is None
