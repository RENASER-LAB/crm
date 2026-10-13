from datetime import timedelta
from uuid import uuid4

import pytest
from conftest import entrada

from renaser_conversacion.dominio.contratos import (
    EntradaQR,
    EntradasQR,
    IdentidadResuelta,
    RegistroCRM,
    ResultadoOperacion,
    SolicitudOperacion,
    SujetoCanal,
)
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, digest, nuevo_id
from renaser_conversacion.dominio.operaciones import HerramientasNegocio
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.envios import Despachador
from renaser_conversacion.workers.turnos import Turnos


def peticion(almacen, cuenta):
    registro = uuid4()
    msg = entrada(texto="Confirmo")
    msg.tipo = "interactive"
    msg.contenido = {"interactive": {"button_reply": {"id": f"confirmar:{registro}", "title": "Confirmo"}}}
    almacen.ingresar([msg])
    with almacen.conexion() as con:
        m = con.execute("SELECT * FROM mensaje WHERE direccion='ENTRANTE'").fetchone()
    sujeto = SujetoCanal(
        account_id=cuenta["id"],
        conversation_id=m["conversacion_id"],
        message_id=m["id"],
        interlocutor=msg.remitente,
        provider_message_id=m["provider_message_id"],
        occurred_at=m["occurred_at"],
        evidence_hash=m["payload_hash"],
    )
    return SolicitudOperacion.model_validate(
        {
            "operation_id": nuevo_id(),
            "subject_ref": sujeto,
            "vinculo_id": nuevo_id(),
            "expected_version": 1,
            "operation": {"type": "CONFIRMAR_PARTICIPACION", "registro_id": registro},
            "request_evidence": "Confirmo",
            "expires_at": ahora() + timedelta(minutes=5),
            "correlation_id": nuevo_id(),
        }
    )


class CRMPrueba:
    def __init__(self):
        self.solicitudes = []
        self.pendiente = False

    async def aplicar(self, s):
        self.solicitudes.append(s)
        return ResultadoOperacion(
            operation_id=s.operation_id,
            request_hash=digest(s.model_dump(mode="json", exclude_none=True)),
            estado="PENDIENTE" if self.pendiente else "APLICADA",
            crm_ids={} if self.pendiente else {"registro_id": s.operation.registro_id},
            business_version=None if self.pendiente else 2,
            as_of=ahora(),
        )


class CRMBotones(CRMPrueba):
    def __init__(self, s):
        super().__init__()
        self.cuentas = frozenset({s.subject_ref.account_id})
        self.registro_id = s.operation.registro_id
        self.identidades = []
        self.entradas = []

    async def entradas_qr(self, solicitud):
        import base64
        import hashlib

        self.entradas.append(solicitud)
        datos = b"\x89PNG\r\n\x1a\nqr-ficticio"
        return EntradasQR(
            operation_id=solicitud.operation_id,
            registro_id=solicitud.operation.registro_id,
            business_version=2,
            items=[
                EntradaQR(
                    ticket_id=uuid4(),
                    dia_id=uuid4(),
                    media_type="image/png",
                    sha256=hashlib.sha256(datos).hexdigest(),
                    contenido_base64=base64.b64encode(datos).decode(),
                )
            ],
        )

    async def resolver_identidad(self, solicitud):
        self.identidades.append(solicitud)
        return IdentidadResuelta(
            estado="VINCULADA",
            subject_ref=solicitud.subject_ref,
            crm_contact_id=uuid4(),
            vinculo_id=nuevo_id(),
            revision=1,
        )

    async def registros(self, identidad, limit=100, cursor=None):
        assert identidad.estado == "VINCULADA"
        assert self.identidades[-1].proposito == "CONSULTAR_REGISTRO"
        return {
            "items": [
                RegistroCRM(
                    registro_id=self.registro_id,
                    evento_id=uuid4(),
                    estado="REGISTRADO",
                    dias=[uuid4()],
                    business_version=1,
                    as_of=ahora(),
                )
            ],
            "next_cursor": None,
        }


class SinModelo:
    nombre = "no-se-debe-ejecutar"

    async def responder(self, contexto):
        pytest.fail("Una operación explícita no necesita decisión de IA")


@pytest.mark.asyncio
async def test_boton_real_encola_pendiente_y_solo_confirma_despues_del_ack(almacen, cuenta):
    original = peticion(almacen, cuenta)
    crm = CRMBotones(original)
    herramientas = HerramientasNegocio(almacen, crm)
    assert await Turnos(almacen, SinModelo(), herramientas).una_vez()
    assert not crm.solicitudes
    with almacen.conexion() as con:
        row = con.execute("SELECT * FROM solicitud_negocio").fetchone()
        textos = [m["texto"] for m in con.execute("SELECT texto FROM mensaje WHERE direccion='SALIENTE'")]
    s = SolicitudOperacion.model_validate(row["datos"])
    assert s.operation_id.version == 7 and s.subject_ref == original.subject_ref
    assert textos == ["Recibí tu solicitud. Está pendiente de la confirmación del CRM."]
    assert await herramientas.una_vez()
    assert herramientas.consultar(s).estado == "APLICADA"
    assert not herramientas.notificar_una_vez()  # El acuse pendiente conserva su orden de envío.
    envios = Despachador(almacen, MetaFake())
    assert envios.una_vez()
    assert not herramientas.notificar_una_vez()  # Confirmar entrega QR: espera la imagen privada.
    assert await herramientas.una_vez()
    assert herramientas.notificar_una_vez()
    assert envios.una_vez() and envios.una_vez()
    assert not herramientas.notificar_una_vez()
    with almacen.conexion() as con:
        salidas = con.execute(
            "SELECT texto FROM mensaje WHERE direccion='SALIENTE' ORDER BY secuencia"
        ).fetchall()
        assert con.execute("SELECT count(*) n FROM envio WHERE estado='ACEPTADO'").fetchone()["n"] == 3
        assert (
            con.execute("SELECT modelo FROM ejecucion_ia").fetchone()["modelo"] == "determinista-comercial-v1"
        )
    assert [m["texto"] for m in salidas] == textos + [
        "Tu participación quedó confirmada.",
        "Tu entrada personal. Muéstrala en la puerta y no la compartas.",
    ]
    assert len(crm.solicitudes) == 1 and len(crm.entradas) == 1
    assert [i.proposito for i in crm.identidades] == ["CONSULTAR_REGISTRO", "OPERACION"]


@pytest.mark.asyncio
async def test_toma_humana_antes_del_claim_impide_post_y_acuse_automatico(almacen, cuenta):
    s = peticion(almacen, cuenta)
    crm = CRMPrueba()
    herramientas = HerramientasNegocio(almacen, crm)
    herramientas.solicitar(s)
    with almacen.conexion() as con:
        con.execute("UPDATE conversacion SET atencion='PENDIENTE_HUMANO',revision=revision+1")
    assert await herramientas.una_vez()
    assert not crm.solicitudes and herramientas.consultar(s).estado == "RECHAZADA"
    assert herramientas.notificar_una_vez()
    with almacen.conexion() as con:
        assert con.execute("SELECT count(*) n FROM envio").fetchone()["n"] == 0
        assert (
            con.execute("SELECT autorizacion FROM solicitud_negocio").fetchone()["autorizacion"][
                "notificacion"
            ]["motivo"]
            == "atencion_humana"
        )


@pytest.mark.asyncio
async def test_toma_durante_http_conserva_resultado_sin_respuesta_automatica(almacen, cuenta):
    s = peticion(almacen, cuenta)

    class CRMEnVuelo(CRMPrueba):
        async def aplicar(self, solicitud):
            with almacen.conexion() as con:
                con.execute("UPDATE conversacion SET atencion='PENDIENTE_HUMANO',revision=revision+1")
            return await super().aplicar(solicitud)

    crm = CRMEnVuelo()
    herramientas = HerramientasNegocio(almacen, crm)
    herramientas.solicitar(s)
    await herramientas.una_vez()
    assert herramientas.consultar(s).estado == "APLICADA"
    assert herramientas.notificar_una_vez()
    with almacen.conexion() as con:
        assert con.execute("SELECT count(*) n FROM envio").fetchone()["n"] == 0
        assert con.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "PENDIENTE_HUMANO"


@pytest.mark.asyncio
async def test_mensaje_no_puede_autorizar_dos_operaciones_distintas(almacen, cuenta):
    s = peticion(almacen, cuenta)
    herramientas = HerramientasNegocio(almacen, CRMPrueba())
    herramientas.solicitar(s)
    with pytest.raises(ErrorDominio) as error:
        herramientas.solicitar(s.model_copy(update={"operation_id": nuevo_id()}))
    assert error.value.code == "mensaje_ya_utilizado"


@pytest.mark.asyncio
async def test_reinicio_despues_de_ack_perdido_recupera_mismo_id_y_hash(almacen, cuenta):
    import httpx
    from pydantic import SecretStr

    from renaser_conversacion.infraestructura.crm import ClienteCRM

    s, posts, aplicado, disponible = peticion(almacen, cuenta), [], None, False

    def handler(request):
        nonlocal aplicado
        if request.method == "GET":
            if not aplicado:
                return httpx.Response(404)
            return httpx.Response(200, json=aplicado) if disponible else httpx.Response(503)
        posts.append(request.content)
        aplicado = ResultadoOperacion(
            operation_id=s.operation_id,
            request_hash=digest(s.model_dump(mode="json", exclude_none=True)),
            estado="APLICADA",
            crm_ids={"registro_id": s.operation.registro_id},
            business_version=2,
            as_of=ahora(),
        ).model_dump(mode="json")
        raise httpx.ReadTimeout("ACK perdido", request=request)

    def cliente():
        return ClienteCRM(
            "https://crm.invalid",
            SecretStr("credencial-ficticia"),
            frozenset({cuenta["id"]}),
            transport=httpx.MockTransport(handler),
        )

    async with cliente() as crm:
        h = HerramientasNegocio(almacen, crm)
        h.solicitar(s)
        await h.una_vez()
        assert h.consultar(s).estado == "PENDIENTE"
    disponible = True
    with almacen.conexion() as con:
        con.execute("UPDATE solicitud_negocio SET next_at=now(),revision=revision+1")
    async with cliente() as crm:
        h = HerramientasNegocio(almacen, crm)
        await h.una_vez()
        assert h.consultar(s).estado == "APLICADA"
    assert len(posts) == 1


@pytest.mark.asyncio
async def test_baja_tras_resultado_desconocido_solo_consulta_y_no_inventa_rechazo(almacen, cuenta):
    s = peticion(almacen, cuenta)

    class CRMDesconocido(CRMPrueba):
        def __init__(self):
            super().__init__()
            self.pendiente, self.consultas = True, 0

        async def consultar_operacion(self, solicitud):
            self.consultas += 1
            return None

    crm = CRMDesconocido()
    h = HerramientasNegocio(almacen, crm)
    h.solicitar(s)
    await h.una_vez()
    almacen.ingresar([entrada("baja-resultado-desconocido", "BAJA")])
    with almacen.conexion() as con:
        con.execute("UPDATE solicitud_negocio SET next_at=now(),revision=revision+1")
    await h.una_vez()
    assert h.consultar(s).estado == "PENDIENTE"
    assert len(crm.solicitudes) == 1 and crm.consultas == 1
    assert not h.notificar_una_vez()


def inscripcion(almacen, cuenta, presentar=True):
    from psycopg.types.json import Jsonb

    from renaser_conversacion.dominio.modelos import DatoCaptado, Propuesta
    from renaser_conversacion.workers.cola import Cola

    pub, evento, dia = nuevo_id(), uuid4(), uuid4()
    consent = "Acepto el tratamiento de mis datos para esta inscripción ficticia."
    almacen.ingresar([entrada("nombre-inscripcion", "Me llamo Rosa")])
    cola = Cola(almacen)
    turno = cola.tomar()
    cola.completar(
        turno,
        Propuesta(
            respuesta="Gracias, Rosa.",
            datos=[
                DatoCaptado(
                    campo="nombre",
                    valor="Rosa",
                    evidencia="Me llamo Rosa",
                )
            ],
        ),
        "fake",
    )
    Despachador(almacen, MetaFake()).una_vez()
    content = {
        "type": "EVENTO",
        "palabras": ["evento"],
        "respuesta": "Evento ficticio",
        "facts": {
            "evento_id": str(evento),
            "dias": [str(dia)],
            "consentimiento": {"texto": consent, "version": "consent-v1"},
        },
    }
    with almacen.conexion() as con:
        con.execute(
            """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,contenido,
            published_at,valid_until,approved_by) VALUES(%s,%s,'fixture','evento',1,%s,%s,%s,'demo')""",
            (pub, cuenta["ambito"], Jsonb(content), ahora(), ahora() + timedelta(hours=1)),
        )
        if presentar:
            c = con.execute("SELECT * FROM conversacion").fetchone()
            ofrecido = {
                "type": "interactive",
                "body": consent,
                "buttons": [
                    {
                        "id": f"inscribir:{pub}",
                        "title": "Acepto y me inscribo",
                    }
                ],
            }
            con.execute(
                """INSERT INTO mensaje(id,ambito,cuenta_id,conversacion_id,secuencia,direccion,
                tipo,texto,contenido,payload_hash,occurred_at)
                VALUES(%s,%s,%s,%s,%s,'SALIENTE','interactive',%s,%s,%s,%s)""",
                (
                    nuevo_id(),
                    cuenta["ambito"],
                    cuenta["id"],
                    c["id"],
                    c["secuencia"] + 1,
                    consent,
                    Jsonb(ofrecido),
                    digest(ofrecido),
                    ahora(),
                ),
            )
            con.execute("UPDATE conversacion SET secuencia=secuencia+1,revision=revision+1")
    msg = entrada("consent-inscripcion", "Acepto y me inscribo")
    msg.tipo = "interactive"
    msg.contenido = {"interactive": {"button_reply": {"id": f"inscribir:{pub}", "title": msg.texto}}}
    almacen.ingresar([msg])
    turno = cola.tomar()
    return pub, turno


@pytest.mark.asyncio
@pytest.mark.parametrize("presentar", [True, False])
async def test_inscripcion_exige_nombre_literal_y_consentimiento_previamente_presentado(
    almacen, cuenta, presentar
):
    pub, turno = inscripcion(almacen, cuenta, presentar)

    class CRMAlta:
        cuentas = frozenset({cuenta["id"]})

        async def resolver_identidad(self, solicitud):
            pytest.fail("Inscribir no consulta ninguna identidad por nombre")

    h = HerramientasNegocio(almacen, CRMAlta())
    propuesta = await h.atender_turno(turno)
    with almacen.conexion() as con:
        row = con.execute("SELECT * FROM solicitud_negocio").fetchone()
    if not presentar:
        assert row is None and propuesta.derivar
        assert propuesta.motivo == "consentimiento_no_presentado"
        return
    assert not propuesta.derivar and row is not None
    s = SolicitudOperacion.model_validate(row["datos"])
    assert s.operation.nombre == "Rosa" and s.operation.type == "INSCRIBIR"
    assert s.operation.consentimiento.occurred_at == s.subject_ref.occurred_at
    with pytest.raises(ErrorDominio) as error:
        h.solicitar(
            s.model_copy(
                update={
                    "operation": s.operation.model_copy(update={"nombre": "Nombre inventado"}),
                }
            ),
            pub,
            turno,
        )
    assert error.value.code == "inscripcion_sin_evidencia"


@pytest.mark.asyncio
async def test_resultado_aplicado_sin_ids_de_la_operacion_se_conserva_como_desconocido(almacen, cuenta):
    s = peticion(almacen, cuenta)

    class CRMOtroRegistro(CRMPrueba):
        async def aplicar(self, solicitud):
            r = await super().aplicar(solicitud)
            return r.model_copy(update={"crm_ids": {"registro_id": uuid4()}})

    h = HerramientasNegocio(almacen, CRMOtroRegistro())
    h.solicitar(s)
    await h.una_vez()
    resultado = h.consultar(s)
    assert resultado.estado == "PENDIENTE" and resultado.reason == "crm_protocolo_invalido"
    assert not h.notificar_una_vez()


@pytest.mark.asyncio
async def test_solicitud_y_resultado_se_conservan_sin_duplicar(almacen, cuenta):
    s = peticion(almacen, cuenta)
    crm = CRMPrueba()
    herramientas = HerramientasNegocio(almacen, crm)
    assert herramientas.solicitar(s).estado == "PENDIENTE"
    assert herramientas.solicitar(s).estado == "PENDIENTE"
    assert await herramientas.una_vez()
    assert herramientas.solicitar(s).estado == "APLICADA"
    assert await herramientas.una_vez()  # Resuelve una sola vez la entrega del QR.
    assert not await herramientas.una_vez()
    assert len(crm.solicitudes) == 1
    assert HerramientasNegocio(almacen, crm).consultar(s).estado == "APLICADA"


def test_sujeto_evidencia_y_boton_no_se_pueden_inventar(almacen, cuenta):
    s = peticion(almacen, cuenta)
    herramientas = HerramientasNegocio(almacen, CRMPrueba())
    for variante in (
        s.model_copy(update={"request_evidence": "Otra instrucción"}),
        s.model_copy(
            update={"subject_ref": s.subject_ref.model_copy(update={"interlocutor": "51911111111"})}
        ),
        s.model_copy(update={"operation": s.operation.model_copy(update={"registro_id": uuid4()})}),
    ):
        with pytest.raises(ErrorDominio):
            herramientas.solicitar(variante)


@pytest.mark.asyncio
async def test_crm_caido_deja_pendiente_sin_confirmacion(almacen, cuenta):
    s = peticion(almacen, cuenta)
    crm = CRMPrueba()
    crm.pendiente = True
    herramientas = HerramientasNegocio(almacen, crm)
    herramientas.solicitar(s)
    await herramientas.una_vez()
    resultado = herramientas.consultar(s)
    assert resultado.estado == "PENDIENTE" and not resultado.crm_ids
    with almacen.conexion() as con:
        con.execute("UPDATE solicitud_negocio SET next_at=now(),revision=revision+1")
    crm.pendiente = False
    await herramientas.una_vez()
    assert herramientas.consultar(s).estado == "APLICADA"
    assert {str(v.operation_id) for v in crm.solicitudes} == {str(s.operation_id)}


@pytest.mark.asyncio
async def test_baja_gana_sobre_operacion_aun_no_despachada(almacen, cuenta):
    s = peticion(almacen, cuenta)
    crm = CRMPrueba()
    herramientas = HerramientasNegocio(almacen, crm)
    herramientas.solicitar(s)
    almacen.ingresar([entrada("baja-negocio", "BAJA")])
    await herramientas.una_vez()
    assert not crm.solicitudes
    assert herramientas.consultar(s).estado == "RECHAZADA"
