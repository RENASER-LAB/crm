"""T030/T032: observaciones hacia el CRM con un doble HTTP del adaptador Java (T031 aún en curso).

El doble reproduce el contrato previsto: deduplicación por event_id, resultado consultable y
conflicto cuando el CRM tiene una corrección posterior. No acredita la implementación Java.
"""

import json
from datetime import timedelta

import httpx
import pytest
from conftest import entrada
from pydantic import SecretStr

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.dominio.contratos import CapturaCRM, SobreIntegracion, SujetoCanal
from renaser_conversacion.dominio.modelos import ahora, digest, nuevo_id
from renaser_conversacion.infraestructura.crm import ClienteCRM
from renaser_conversacion.workers.cola import ColaIntegracion
from renaser_conversacion.workers.sincronizacion import Sincronizacion
from renaser_conversacion.workers.turnos import Turnos


class CRMFalso:
    """Adaptador de observaciones en memoria; cada efecto y su resultado se guardan juntos."""

    def __init__(self):
        self.resultados, self.fichas, self.posts, self.gets = {}, {}, [], 0
        self.perder_ack = 0
        self.caido = False
        self.get_caido_tras_post = False
        self.estado_http = None

    def corregir(self, interlocutor, campo, valor, version=5):
        # Corrección comercial hecha por una persona en el CRM después de la captura.
        self.fichas[(interlocutor, campo)] = {
            "valor": valor,
            "version": version,
            "origen": "CRM",
            "at": ahora() + timedelta(seconds=1),
        }

    def __call__(self, request):
        if self.caido:
            raise httpx.ConnectError("CRM caído", request=request)
        ruta = request.url.path.removeprefix("/api/integraciones/conversacion/v1")
        if request.method == "GET":
            if self.get_caido_tras_post and self.posts:
                raise httpx.ConnectError("CRM caído", request=request)
            self.gets += 1
            event_id = ruta.rsplit("/", 1)[1]
            assert request.url.params["account_id"]
            if event_id in self.resultados:
                return httpx.Response(200, json=self.resultados[event_id])
            return httpx.Response(404)
        assert request.method == "POST" and ruta == "/observaciones"
        body = json.loads(request.content)
        assert request.headers["Idempotency-Key"] == body["event_id"]
        self.posts.append(body)
        if self.estado_http:
            return httpx.Response(self.estado_http, json={"message": "detalle-interno"})
        if body["event_id"] not in self.resultados:
            self.resultados[body["event_id"]] = self._aplicar(body)
        if self.perder_ack:
            self.perder_ack -= 1
            raise httpx.ReadTimeout("ACK perdido", request=request)
        return httpx.Response(200, json=self.resultados[body["event_id"]])

    def _aplicar(self, sobre):
        captura = CapturaCRM.model_validate(sobre["payload"])
        clave = (captura.subject_ref.interlocutor, captura.campo)
        ficha = self.fichas.get(clave)
        resultado = {"event_id": sobre["event_id"]}
        if ficha and ficha["origen"] == "CRM" and ficha["at"] > captura.subject_ref.occurred_at:
            return resultado | {
                "estado": "CONFLICTO",
                "revision": ficha["version"],
                "reason": "correccion_crm_posterior",
            }
        if captura.version_base_crm is not None and (
            not ficha or ficha["version"] != captura.version_base_crm
        ):
            return resultado | {"estado": "CONFLICTO", "revision": 1, "reason": "version_base_distinta"}
        version = (ficha["version"] if ficha else 0) + 1
        self.fichas[clave] = {
            "valor": captura.valor,
            "version": version,
            "origen": "CONVERSACION",
            "at": captura.subject_ref.occurred_at,
        }
        return resultado | {"estado": "APLICADO", "revision": version}


def cliente(cuenta, crm):
    return ClienteCRM(
        "https://crm.invalid",
        SecretStr("credencial-ficticia"),
        frozenset({cuenta["id"]}),
        transport=httpx.MockTransport(crm),
    )


async def captar(almacen, texto="Me llamo Rosa", provider="m1", telefono="51999999001"):
    almacen.ingresar([entrada(provider, texto, remitente=telefono)])
    assert await Turnos(almacen, Coordinador(almacen.settings)).una_vez()


def trabajos(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM trabajo_integracion ORDER BY secuencia,created_at").fetchall()


def sobre_de(almacen, observacion_id, version=1, **cambios):
    """Construye el sobre igual que el turno: datos del mensaje acreditado, nunca del modelo."""
    with almacen.conexion() as conn:
        o = conn.execute(
            """SELECT o.*,m.cuenta_id,m.provider_message_id,m.occurred_at,m.payload_hash,i.interlocutor
            FROM observacion o JOIN mensaje m ON m.id=o.mensaje_id
            JOIN conversacion c ON c.id=o.conversacion_id
            JOIN identidad_canal i ON i.id=c.identidad_id WHERE o.id=%s""",
            (observacion_id,),
        ).fetchone()
    payload = CapturaCRM(
        subject_ref=SujetoCanal(
            account_id=o["cuenta_id"],
            conversation_id=o["conversacion_id"],
            interlocutor=o["interlocutor"],
            message_id=o["mensaje_id"],
            provider_message_id=o["provider_message_id"],
            occurred_at=o["occurred_at"],
            evidence_hash=o["payload_hash"],
        ),
        observacion_id=o["id"],
        sujeto="interlocutor",
        campo=o["campo"],
        valor=o["valor"],
        evidencia=o["evidencia"],
        confianza=float(o["confianza"]),
        version_base_crm=o["version_base_crm"],
    ).model_dump(mode="json", exclude_none=True)
    datos = {
        "schema_version": 1,
        "event_id": nuevo_id(),
        "type": "observacion.captada",
        "origin": "conversation-service",
        "occurred_at": ahora(),
        "ambito": o["ambito"],
        "entity_type": "observacion",
        "entity_id": o["id"],
        "entity_version": version,
        "correlation_id": nuevo_id(),
        "payload": payload,
        "payload_hash": digest(payload),
    } | cambios
    return SobreIntegracion(**datos)


def observacion_manual(almacen, texto, campo, valor, provider="t1"):
    """Simula un extractor defectuoso: la fila existe, pero la evidencia no acredita al interlocutor."""
    almacen.ingresar([entrada(provider, texto)])
    with almacen.conexion() as conn:
        m = conn.execute("SELECT * FROM mensaje WHERE provider_message_id=%s", (provider,)).fetchone()
        oid = nuevo_id()
        conn.execute(
            """INSERT INTO observacion(id,ambito,conversacion_id,mensaje_id,sujeto,campo,valor,
            evidencia,confianza)
            VALUES(%s,%s,%s,%s,'interlocutor',%s,%s,%s,0.9)""",
            (oid, m["ambito"], m["conversacion_id"], m["id"], campo, valor, texto),
        )
    ColaIntegracion(almacen).encolar(sobre_de(almacen, oid))
    return oid


async def drenar(sync, maximo=20):
    n = 0
    while n < maximo and await sync.una_vez():
        n += 1
    return n


@pytest.mark.asyncio
async def test_sin_crm_la_captura_queda_pendiente_y_luego_se_aplica_una_vez(almacen, cuenta, faq):
    await captar(almacen)
    assert not await Sincronizacion(almacen, None).una_vez()
    [t] = trabajos(almacen)
    assert t["estado"] == "PENDIENTE" and t["intentos"] == 0
    crm = CRMFalso()
    async with cliente(cuenta, crm) as http:
        sync = Sincronizacion(almacen, http)
        assert await sync.una_vez()
        assert not await sync.una_vez()
    [t] = trabajos(almacen)
    assert t["estado"] == "APLICADO" and t["resultado"]["revision"] == 1
    assert len(crm.posts) == 1
    assert crm.fichas[("51999999001", "nombre")]["valor"] == "Rosa"
    enviado = crm.posts[0]
    assert enviado["payload"]["evidencia"] == "Me llamo Rosa"
    assert enviado["payload"]["subject_ref"]["interlocutor"] == "51999999001"


@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("texto", "campo", "valor"),
    [
        ("Mi hermana vive en Cusco", "ciudad", "Cusco"),
        ("Vivo en Cusco con mi hermana", "ciudad", "Cusco con mi hermana"),
        ("Me llamo Ana y Rosa", "nombre", "Ana y Rosa"),
    ],
)
async def test_dato_de_tercero_o_ambiguo_no_llega_al_crm(almacen, cuenta, texto, campo, valor):
    observacion_manual(almacen, texto, campo, valor)
    crm = CRMFalso()
    async with cliente(cuenta, crm) as http:
        assert await Sincronizacion(almacen, http).una_vez()
    [t] = trabajos(almacen)
    assert t["estado"] == "INTERVENCION" and t["resultado"] == {"reason": "observacion_ambigua"}
    assert crm.posts == [] and crm.gets == 0 and crm.fichas == {}


@pytest.mark.asyncio
async def test_observacion_alterada_o_de_otro_mensaje_no_se_acredita(almacen, cuenta, faq):
    await captar(almacen)
    with almacen.conexion() as conn:
        # Una edición directa en SQL no puede cambiar la evidencia sin una nueva versión.
        conn.execute("ALTER TABLE observacion DISABLE TRIGGER revision_creciente")
        conn.execute("UPDATE observacion SET valor='Ana'")
        conn.execute("ALTER TABLE observacion ENABLE TRIGGER revision_creciente")
    crm = CRMFalso()
    async with cliente(cuenta, crm) as http:
        assert await Sincronizacion(almacen, http).una_vez()
    [t] = trabajos(almacen)
    assert t["estado"] == "INTERVENCION" and t["resultado"]["reason"] == "observacion_no_acreditada"
    assert crm.posts == []


@pytest.mark.asyncio
async def test_correccion_crm_posterior_queda_en_conflicto_sin_pisar_ni_reintentar(almacen, cuenta, faq):
    await captar(almacen)
    crm = CRMFalso()
    crm.corregir("51999999001", "nombre", "Rosa María")
    async with cliente(cuenta, crm) as http:
        sync = Sincronizacion(almacen, http)
        assert await sync.una_vez()
        with almacen.conexion() as conn:
            conn.execute("UPDATE trabajo_integracion SET next_at=now()-interval '1 hour',revision=revision+1")
        assert await drenar(sync) == 0
    [t] = trabajos(almacen)
    assert t["estado"] == "CONFLICTO"
    assert t["resultado"]["reason"] == "correccion_crm_posterior" and t["intentos"] == 1
    assert crm.fichas[("51999999001", "nombre")]["valor"] == "Rosa María"
    assert len(crm.posts) == 1


@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("status", "estado"), [(409, "CONFLICTO"), (422, "INTERVENCION"), (403, "INTERVENCION")]
)
async def test_rechazo_http_es_terminal_y_operable(almacen, cuenta, faq, status, estado):
    await captar(almacen)
    crm = CRMFalso()
    crm.estado_http = status
    async with cliente(cuenta, crm) as http:
        sync = Sincronizacion(almacen, http)
        assert await sync.una_vez()
        assert await drenar(sync) == 0
    [t] = trabajos(almacen)
    assert t["estado"] == estado and t["resultado"] == {"reason": "crm_rechazo"}
    assert len(crm.posts) == 1
    assert "detalle-interno" not in json.dumps(t["resultado"])


@pytest.mark.asyncio
async def test_ack_perdido_recupera_resultado_por_event_id_sin_segundo_post(almacen, cuenta, faq):
    await captar(almacen)
    crm = CRMFalso()
    crm.perder_ack = 1
    async with cliente(cuenta, crm) as http:
        assert await Sincronizacion(almacen, http).una_vez()
    [t] = trabajos(almacen)
    assert t["estado"] == "APLICADO" and t["intentos"] == 1
    assert len(crm.posts) == 1 and crm.fichas[("51999999001", "nombre")]["version"] == 1


@pytest.mark.asyncio
async def test_ack_perdido_y_crm_caido_reintenta_con_mismo_evento_y_reconcilia(almacen, cuenta, faq):
    await captar(almacen)
    crm = CRMFalso()
    # El POST aplica y su ACK se pierde; la consulta posterior también falla.
    crm.perder_ack, crm.get_caido_tras_post = 1, True
    async with cliente(cuenta, crm) as http:
        sync = Sincronizacion(almacen, http)
        assert await sync.una_vez()
        [t] = trabajos(almacen)
        assert t["estado"] == "PENDIENTE" and t["next_at"] > ahora() + timedelta(seconds=1)
        event_id = t["event_id"]
        assert not await sync.una_vez()  # El backoff se respeta.
        crm.get_caido_tras_post = False
        with almacen.conexion() as conn:
            conn.execute("UPDATE trabajo_integracion SET next_at=now(),revision=revision+1")
        assert await sync.una_vez()
    [t] = trabajos(almacen)
    assert t["estado"] == "APLICADO" and t["event_id"] == event_id and t["intentos"] == 2
    assert len(crm.posts) == 1


@pytest.mark.asyncio
async def test_cien_reintentos_tras_caida_aplican_una_sola_vez(almacen, cuenta, faq):
    await captar(almacen)
    crm = CRMFalso()
    crm.caido = True
    async with cliente(cuenta, crm) as http:
        sync = Sincronizacion(almacen, http)
        for _ in range(100):
            assert await sync.una_vez()
            with almacen.conexion() as conn:
                conn.execute(
                    """UPDATE trabajo_integracion SET next_at=now(),revision=revision+1
                    WHERE estado='PENDIENTE'"""
                )
        crm.caido = False
        crm.perder_ack = 3
        for _ in range(5):
            await sync.una_vez()
            with almacen.conexion() as conn:
                conn.execute(
                    """UPDATE trabajo_integracion SET next_at=now(),revision=revision+1
                    WHERE estado='PENDIENTE'"""
                )
    [t] = trabajos(almacen)
    assert t["estado"] == "APLICADO" and t["intentos"] == 101
    assert len(crm.posts) == 1


def test_backoff_exponencial_con_jitter_y_tope():
    for intentos, base in ((1, 2), (2, 4), (5, 32), (8, 256), (9, 300), (40, 300)):
        demoras = {Sincronizacion._demora(intentos) for _ in range(50)}
        assert all(0.75 * base <= d <= 1.25 * base for d in demoras)
        assert len(demoras) > 1  # El jitter evita reintentos sincronizados de muchos workers.


@pytest.mark.asyncio
async def test_crm_caido_programa_reintento_con_backoff(almacen, cuenta, faq):
    await captar(almacen)
    crm = CRMFalso()
    crm.caido = True
    async with cliente(cuenta, crm) as http:
        sync = Sincronizacion(almacen, http)
        antes = ahora()
        assert await sync.una_vez()
        [t] = trabajos(almacen)
        assert t["estado"] == "PENDIENTE" and t["worker_token"] is None
        assert antes + timedelta(seconds=1.4) <= t["next_at"] <= ahora() + timedelta(seconds=2.6)
        assert not await sync.una_vez()
    assert crm.posts == []


@pytest.mark.asyncio
async def test_evento_viejo_se_descarta_y_la_version_vigente_se_aplica_en_orden(almacen, cuenta, faq):
    await captar(almacen, "Me llamo Rosa")
    [v1] = trabajos(almacen)
    with almacen.conexion() as conn:
        # La conversación corrigió la observación: nueva revisión con su propia evidencia.
        conn.execute("UPDATE observacion SET revision=2")
    v2 = sobre_de(almacen, v1["entidad_id"], version=2)
    ColaIntegracion(almacen).encolar(v2)
    crm = CRMFalso()
    async with cliente(cuenta, crm) as http:
        assert await drenar(Sincronizacion(almacen, http)) == 2
    viejo, vigente = trabajos(almacen)
    assert viejo["secuencia"] == 1 and viejo["estado"] == "RECHAZADO"
    assert viejo["resultado"] == {"reason": "evento_obsoleto"}
    assert vigente["secuencia"] == 2 and vigente["estado"] == "APLICADO"
    assert [p["entity_version"] for p in crm.posts] == [2]


@pytest.mark.asyncio
async def test_version_siguiente_espera_a_la_anterior_aunque_sea_conflicto(almacen, cuenta, faq):
    await captar(almacen)
    [v1] = trabajos(almacen)
    with almacen.conexion() as conn:
        conn.execute("UPDATE observacion SET revision=2")
    cola = ColaIntegracion(almacen)
    crm = CRMFalso()
    async with cliente(cuenta, crm) as http:
        sync = Sincronizacion(almacen, http)
        tomado = cola.tomar()
        assert tomado["event_id"] == v1["event_id"]
        cola.encolar(sobre_de(almacen, v1["entidad_id"], version=2))
        assert not await sync.una_vez()  # v1 sigue en proceso: v2 no se adelanta.
        assert cola.completar(tomado, "CONFLICTO", {"reason": "correccion_crm_posterior"})
        assert await sync.una_vez()  # Un terminal libera el orden; no bloquea la entidad para siempre.
    estados = [(t["secuencia"], t["estado"]) for t in trabajos(almacen)]
    assert estados == [(1, "CONFLICTO"), (2, "APLICADO")]


@pytest.mark.asyncio
async def test_orden_por_entidad_no_bloquea_otras_observaciones(almacen, cuenta, faq):
    await captar(almacen, "Me llamo Rosa", "m1", "51999999001")
    await captar(almacen, "Vivo en Lima", "m2", "51999999002")
    crm = CRMFalso()
    crm.caido = True
    async with cliente(cuenta, crm) as http:
        sync = Sincronizacion(almacen, http)
        assert await sync.una_vez()
        crm.caido = False
        assert await sync.una_vez()  # La otra entidad avanza aunque la primera espere backoff.
    estados = sorted(t["estado"] for t in trabajos(almacen))
    assert estados == ["APLICADO", "PENDIENTE"]


@pytest.mark.asyncio
async def test_sin_eco_eventos_de_otro_origen_no_se_reenvian(almacen, cuenta, faq):
    await captar(almacen)
    [propio] = trabajos(almacen)
    eco = sobre_de(almacen, propio["entidad_id"], origin="crm", type="observacion.captada")
    ColaIntegracion(almacen).encolar(eco)
    crm = CRMFalso()
    async with cliente(cuenta, crm) as http:
        sync = Sincronizacion(almacen, http)
        assert await drenar(sync) == 1
        assert not await sync.una_vez()
    filas = {t["origen"]: t for t in trabajos(almacen)}
    assert filas["conversation-service"]["estado"] == "APLICADO"
    assert filas["crm"]["estado"] == "PENDIENTE" and filas["crm"]["intentos"] == 0
    assert [p["origin"] for p in crm.posts] == ["conversation-service"]
    # Aplicar el resultado no genera otro evento hacia el CRM.
    assert len(trabajos(almacen)) == 2


@pytest.mark.asyncio
async def test_resultado_de_otro_evento_no_confirma(almacen, cuenta, faq):
    await captar(almacen)

    def handler(request):
        if request.method == "GET":
            return httpx.Response(404)
        return httpx.Response(200, json={"event_id": str(nuevo_id()), "estado": "APLICADO", "revision": 1})

    async with ClienteCRM(
        "https://crm.invalid",
        SecretStr("credencial-ficticia"),
        frozenset({cuenta["id"]}),
        transport=httpx.MockTransport(handler),
    ) as http:
        assert await Sincronizacion(almacen, http).una_vez()
    [t] = trabajos(almacen)
    assert t["estado"] == "INTERVENCION" and t["resultado"] == {"reason": "crm_protocolo_invalido"}


@pytest.mark.asyncio
async def test_worker_con_lease_vencido_no_confirma_resultado(almacen, cuenta, faq):
    await captar(almacen)
    crm = CRMFalso()
    async with cliente(cuenta, crm) as http:
        sync = Sincronizacion(almacen, http)
        original = sync.crm.registrar_observacion

        async def lento(sobre):
            resultado = await original(sobre)
            with almacen.conexion() as conn:
                conn.execute("UPDATE trabajo_integracion SET lease_until=now()-interval '1 second'")
            return resultado

        sync.crm.registrar_observacion = lento
        assert await sync.una_vez()
        [t] = trabajos(almacen)
        assert t["estado"] == "PROCESANDO"  # El worker antiguo no escribe tras perder su lease.
        sync.crm.registrar_observacion = original
        assert await sync.una_vez()  # Otro intento recupera el resultado ya aplicado.
    [t] = trabajos(almacen)
    assert t["estado"] == "APLICADO" and t["intentos"] == 2
    assert len(crm.posts) == 1


@pytest.mark.asyncio
async def test_cuenta_no_autorizada_no_llama_a_la_red(almacen, cuenta, faq):
    await captar(almacen)
    async with ClienteCRM(
        "https://crm.invalid",
        SecretStr("credencial-ficticia"),
        frozenset({nuevo_id()}),
        transport=httpx.MockTransport(lambda _: pytest.fail("No debe llamar al CRM")),
    ) as http:
        assert await Sincronizacion(almacen, http).una_vez()
    [t] = trabajos(almacen)
    assert t["estado"] == "INTERVENCION" and t["resultado"] == {"reason": "fuera_de_ambito"}
