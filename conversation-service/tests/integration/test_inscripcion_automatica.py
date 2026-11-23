"""Recorrido comercial completo con dobles: oferta automática, consentimiento, inscripción y QR."""

import base64
import hashlib
from datetime import timedelta
from uuid import uuid4

import pytest
from conftest import entrada
from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.contratos import (
    EntradaQR,
    EntradasQR,
    IdentidadResuelta,
    RegistroCRM,
    ResultadoOperacion,
    SolicitudOperacion,
)
from renaser_conversacion.dominio.modelos import ErrorDominio, Propuesta, ahora, digest, nuevo_id
from renaser_conversacion.dominio.operaciones import PEDIR_NOMBRE, HerramientasNegocio
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.envios import Despachador
from renaser_conversacion.workers.turnos import Turnos

CONSENTIMIENTO = (
    "Autorizo a RENASER a enviarme por WhatsApp mi entrada y recordatorios de esta sesión ficticia. "
    "Puedo pedir la baja respondiendo BAJA."
)


def png(semilla: str) -> bytes:
    return b"\x89PNG\r\n\x1a\n" + b"qr-ficticio-" + semilla.encode()


def publicar(
    almacen,
    cuenta,
    entidad="evento:1",
    nombre="Encuentro ficticio",
    dias=1,
    revision=1,
    retirada=False,
    consentimiento=True,
    slug="encuentro-ficticio-26",
    vencida=False,
    evento_id=None,
    dias_ids=None,
    version="2026-09-v1",
):
    """Forma de `PublicacionesConversacion.java`: días como objetos con dia_id/fecha/inicio_utc."""
    pub, evento = nuevo_id(), evento_id or uuid4()
    dias_ids = dias_ids or [uuid4() for _ in range(dias)]
    facts = {
        "evento_id": str(evento),
        "slug": slug,
        "nombre": nombre,
        "inscripcion_whatsapp": True,
        "cierre_registro_min": 60,
        "dias": [
            {
                "dia_id": str(d),
                "fecha": (ahora() + timedelta(days=30 + i)).date().isoformat(),
                "inicio": "18:00",
                "inicio_utc": (ahora() + timedelta(days=30 + i)).isoformat(),
            }
            for i, d in enumerate(dias_ids)
        ],
    }
    if consentimiento:
        facts["consentimiento"] = {"texto": CONSENTIMIENTO, "version": version}
    contenido = {
        "type": "EVENTO",
        "palabras": [slug],
        "respuesta": nombre,
        "facts": facts if not retirada else {},
    }
    publicado = ahora() - timedelta(hours=2) if vencida else ahora()
    valido = ahora() - timedelta(hours=1) if vencida else ahora() + timedelta(days=1)
    with almacen.conexion() as con:
        con.execute(
            """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,contenido,
            published_at,valid_until,retirada,approved_by) VALUES(%s,%s,'crm',%s,%s,%s,%s,%s,%s,'demo')""",
            (pub, cuenta["ambito"], entidad, revision, Jsonb(contenido), publicado, valido, retirada),
        )
    return pub, evento, dias_ids


def texto(mid, cuerpo):
    return entrada(mid, cuerpo)


def boton(mid, identificador, titulo):
    msg = entrada(mid, titulo)
    msg.tipo = "interactive"
    msg.contenido = {"interactive": {"button_reply": {"id": identificador, "title": titulo}}}
    return msg


class SinModelo:
    nombre = "no-se-debe-ejecutar"

    def __init__(self):
        self.llamadas = 0

    async def responder(self, contexto):
        self.llamadas += 1
        # Como el modelo real, entiende que pedir la propia inscripción es INSCRIBIR (no de un tercero).
        texto = " ".join(e["texto"] for e in contexto["entradas"] if e.get("tipo") == "text").lower()
        if "inscribirme" in texto and not any(p in texto for p in ("hermana", "ella")):
            return Propuesta(respuesta="-", accion="INSCRIBIR", motivo="modelo")
        return Propuesta(respuesta="Respuesta del modelo de ensayo.", motivo="modelo")


class CRMFicticio:
    """Doble del CRM: aplica, lista el registro creado y entrega el QR vigente de cada día."""

    def __init__(self, cuenta_id):
        self.cuentas = frozenset({cuenta_id})
        self.aplicadas, self.consultas, self.pedidos_qr = [], [], []
        self.registro_id, self.evento_id, self.dias = uuid4(), None, []
        self.version, self.tickets = 1, {}
        self.fallo_qr = None

    def _resultado(self, s, **extra):
        return ResultadoOperacion(
            operation_id=s.operation_id,
            request_hash=digest(s.model_dump(mode="json", exclude_none=True)),
            as_of=ahora(),
            **extra,
        )

    async def aplicar(self, s):
        self.aplicadas.append(s)
        self.version += 1
        op = s.operation
        if op.type == "INSCRIBIR":
            self.evento_id, self.dias = op.evento_id, list(op.dias)
            self.tickets = {d: uuid4() for d in op.dias}
            ids = {"registro_id": self.registro_id, "evento_id": op.evento_id}
        elif op.type == "REENVIAR_QR":
            self.tickets[op.dia_id] = uuid4()
            ids = {"registro_id": op.registro_id, "ticket_id": self.tickets[op.dia_id]}
        else:
            ids = {"registro_id": op.registro_id}
        return self._resultado(s, estado="APLICADA", crm_ids=ids, business_version=self.version)

    async def consultar_operacion(self, s):
        self.consultas.append(s)
        return None

    async def resolver_identidad(self, solicitud):
        return IdentidadResuelta(
            estado="VINCULADA",
            subject_ref=solicitud.subject_ref,
            crm_contact_id=uuid4(),
            vinculo_id=nuevo_id(),
            revision=1,
        )

    async def registros(self, identidad, limit=100, cursor=None):
        return {
            "items": [
                RegistroCRM(
                    registro_id=self.registro_id,
                    evento_id=self.evento_id or uuid4(),
                    estado="REGISTRADO",
                    dias=self.dias or [uuid4()],
                    business_version=self.version,
                    as_of=ahora(),
                )
            ],
            "next_cursor": None,
        }

    async def entradas_qr(self, s):
        self.pedidos_qr.append(s)
        if self.fallo_qr:
            raise self.fallo_qr
        dias = [s.operation.dia_id] if s.operation.type == "REENVIAR_QR" else self.dias
        items = []
        for d in dias:
            datos = png(str(self.tickets.get(d)))
            items.append(
                EntradaQR(
                    ticket_id=self.tickets.setdefault(d, uuid4()),
                    dia_id=d,
                    media_type="image/png",
                    sha256=hashlib.sha256(datos).hexdigest(),
                    contenido_base64=base64.b64encode(datos).decode(),
                )
            )
        return EntradasQR(
            operation_id=s.operation_id,
            registro_id=s.operation.registro_id,
            business_version=self.version,
            items=items,
        )


def salientes(almacen):
    with almacen.conexion() as con:
        return con.execute(
            "SELECT tipo,texto,contenido FROM mensaje WHERE direccion='SALIENTE' ORDER BY secuencia"
        ).fetchall()


def despachar(almacen, canal):
    envios = Despachador(almacen, canal)
    while envios.una_vez():
        pass


def estados_envio(almacen):
    with almacen.conexion() as con:
        return [r["estado"] for r in con.execute("SELECT estado FROM envio ORDER BY created_at")]


async def drenar(herramientas, almacen, canal):
    """Ejecuta negocio, entrega y acuses hasta quedar sin trabajo, como el worker."""
    for _ in range(20):
        ocupado = await herramientas.una_vez()
        despachar(almacen, canal)
        ocupado = herramientas.notificar_una_vez() or ocupado
        despachar(almacen, canal)
        if not ocupado:
            return


@pytest.mark.asyncio
async def test_recorrido_completo_oferta_consentimiento_inscripcion_y_qr_privado(almacen, cuenta):
    pub, evento, (dia1, dia2) = publicar(almacen, cuenta, dias=2)
    crm, canal, modelo = CRMFicticio(cuenta["id"]), MetaFake(), SinModelo()
    herramientas = HerramientasNegocio(almacen, crm)
    turnos = Turnos(almacen, modelo, herramientas)

    almacen.ingresar([texto("i1", "Hola, quiero inscribirme")])
    assert await turnos.una_vez()
    assert salientes(almacen)[-1]["texto"] == PEDIR_NOMBRE
    despachar(almacen, canal)

    almacen.ingresar([texto("i2", "Rosa Pérez")])
    assert await turnos.una_vez()
    oferta = salientes(almacen)[-1]
    assert oferta["tipo"] == "interactive" and CONSENTIMIENTO in oferta["contenido"]["body"]
    # Con dos días la oferta es una lista (caben «Todos los días» y «Sin recibir mensajes», spec 021).
    ids = [f["id"] for f in oferta["contenido"]["rows"]]
    assert ids == [
        f"inscribir:{pub}:{dia1}",
        f"inscribir:{pub}:{dia2}",
        f"inscribir:{pub}",
        f"inscribir-sin:{pub}",
    ]
    despachar(almacen, canal)
    assert any(c.get("type") == "interactive" for c in canal.enviados.values())
    # El modelo se consulta una vez, para entender «quiero inscribirme»; el resto es determinista.
    assert not crm.aplicadas and modelo.llamadas == 1

    titulo = oferta["contenido"]["rows"][0]["title"]
    almacen.ingresar([boton("i3", f"inscribir:{pub}:{dia1}", titulo)])
    assert await turnos.una_vez()
    await drenar(herramientas, almacen, canal)
    inscripcion = crm.aplicadas[0]
    assert inscripcion.operation.type == "INSCRIBIR"
    assert inscripcion.operation.nombre == "Rosa Pérez"
    assert inscripcion.operation.dias == [dia1] and inscripcion.operation.evento_id == evento
    assert inscripcion.operation.consentimiento.texto == CONSENTIMIENTO
    assert inscripcion.operation.consentimiento.message_id == inscripcion.subject_ref.message_id
    acuse = salientes(almacen)[-1]
    assert acuse["tipo"] == "interactive"
    assert acuse["contenido"]["buttons"][0]["id"] == f"qr:{crm.registro_id}:{dia1}"
    assert not crm.pedidos_qr  # Inscribir no entrega QR sin una petición explícita.

    almacen.ingresar([boton("i4", f"qr:{crm.registro_id}:{dia1}", acuse["contenido"]["buttons"][0]["title"])])
    assert await turnos.una_vez()
    await drenar(herramientas, almacen, canal)
    assert [s.operation.type for s in crm.aplicadas] == ["INSCRIBIR", "REENVIAR_QR"]
    assert len(crm.pedidos_qr) == 1
    ultimos = salientes(almacen)[-2:]
    assert ultimos[0]["texto"] == "Tu entrada fue reemitida; la anterior ya no es válida."
    imagen = ultimos[1]["contenido"]
    assert imagen["type"] == "image" and set(imagen) == {"type", "private_media_id", "caption"}
    assert len(canal.imagenes) == 1
    medio = next(iter(canal.imagenes.values()))
    assert medio["contenido"] == png(str(crm.tickets[dia1])) and medio["mime"] == "image/png"
    assert str(medio["id"]) == imagen["private_media_id"]
    assert set(estados_envio(almacen)) == {"ACEPTADO"}
    with almacen.conexion() as con:
        assert con.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "AUTOMATICA"
        fila = con.execute("SELECT * FROM medio_saliente").fetchone()
        assert fila["ticket_id"] == crm.tickets[dia1] and fila["expires_at"] > ahora()
    assert modelo.llamadas == 1


@pytest.mark.asyncio
async def test_varios_eventos_muestran_menu_y_la_eleccion_ofrece_solo_ese_consentimiento(almacen, cuenta):
    pub1, _, _ = publicar(almacen, cuenta, entidad="evento:a", nombre="Taller A", slug="taller-a-26")
    pub2, _, _ = publicar(almacen, cuenta, entidad="evento:b", nombre="Taller B", slug="taller-b-26")
    crm, canal = CRMFicticio(cuenta["id"]), MetaFake()
    turnos = Turnos(almacen, SinModelo(), HerramientasNegocio(almacen, crm))
    almacen.ingresar([texto("m2", "Quiero inscribirme")])
    await turnos.una_vez()
    assert salientes(almacen)[-1]["texto"] == PEDIR_NOMBRE
    despachar(almacen, canal)
    almacen.ingresar([texto("m3", "Me llamo Rosa")])
    await turnos.una_vez()
    menu = salientes(almacen)[-1]["contenido"]
    assert [b["id"] for b in menu["buttons"]] == [f"evento:{pub1}", f"evento:{pub2}"]
    despachar(almacen, canal)
    almacen.ingresar([boton("m4", f"evento:{pub2}", "Taller B")])
    await turnos.una_vez()
    oferta = salientes(almacen)[-1]["contenido"]
    assert [b["id"] for b in oferta["buttons"]] == [f"inscribir:{pub2}", f"inscribir-sin:{pub2}"]
    assert "Taller B" in oferta["body"] and CONSENTIMIENTO in oferta["body"]
    with almacen.conexion() as con:
        assert con.execute("SELECT valor FROM observacion WHERE campo='nombre'").fetchone()["valor"] == "Rosa"
    assert not crm.aplicadas


@pytest.mark.asyncio
async def test_enlace_con_slug_elige_el_evento_sin_menu(almacen, cuenta):
    publicar(almacen, cuenta, entidad="evento:a", nombre="Taller A", slug="taller-a-26")
    pub2, _, _ = publicar(almacen, cuenta, entidad="evento:b", nombre="Taller B", slug="taller-b-26")
    turnos = Turnos(almacen, SinModelo(), HerramientasNegocio(almacen, CRMFicticio(cuenta["id"])))
    almacen.ingresar([texto("s1", "Me llamo Rosa"), texto("s2", "Hola, vengo por (taller-b-26)")])
    await turnos.una_vez()
    contenido = salientes(almacen)[-1]["contenido"]
    assert [b["id"] for b in contenido["buttons"]] == [f"inscribir:{pub2}", f"inscribir-sin:{pub2}"]


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "mensaje", ["Quiero inscribir a mi hermana", "¿Ella puede registrarme?", "¿Cuál es el horario?"]
)
async def test_tercero_o_pregunta_no_activan_la_oferta(almacen, cuenta, mensaje):
    publicar(almacen, cuenta)
    modelo = SinModelo()
    turnos = Turnos(almacen, modelo, HerramientasNegocio(almacen, CRMFicticio(cuenta["id"])))
    almacen.ingresar([texto("t1", mensaje)])
    await turnos.una_vez()
    # Ninguno abre la inscripción: decide el modelo (que entiende a quién se refiere), no una regla.
    ids = [b["id"] for m in salientes(almacen) for b in (m["contenido"] or {}).get("buttons") or []]
    assert not any(i.startswith(("inscribir:", "evento:")) for i in ids)
    assert modelo.llamadas == 1


@pytest.mark.asyncio
async def test_sin_consentimiento_publicado_no_hay_oferta_y_se_deriva(almacen, cuenta):
    publicar(almacen, cuenta, consentimiento=False)
    turnos = Turnos(almacen, SinModelo(), HerramientasNegocio(almacen, CRMFicticio(cuenta["id"])))
    almacen.ingresar([texto("c1", "Quiero inscribirme")])
    await turnos.una_vez()
    with almacen.conexion() as con:
        # Sin consentimiento publicado no hay inscripción por WhatsApp: se toman los datos para avisarle,
        # sin pasar a una persona ni dejarla sin respuesta.
        assert con.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "AUTOMATICA"
        assert con.execute("SELECT motivo FROM ejecucion_ia").fetchone()["motivo"] == "accion_inscribir"
    assert salientes(almacen)[-1]["texto"].endswith("¿me compartes tu nombre completo?")


async def inscripcion_encolada(almacen, cuenta, crm):
    pub, evento, dias = publicar(almacen, cuenta)
    canal = MetaFake()
    turnos = Turnos(almacen, SinModelo(), HerramientasNegocio(almacen, crm))
    almacen.ingresar([texto("d1", "Me llamo Rosa Pérez")])
    almacen.ingresar([texto("d2", "Quiero inscribirme")])
    await turnos.una_vez()
    oferta = salientes(almacen)[-1]["contenido"]
    assert oferta["type"] == "interactive"
    despachar(almacen, canal)
    almacen.ingresar([boton("d3", f"inscribir:{pub}", oferta["buttons"][0]["title"])])
    await turnos.una_vez()
    despachar(almacen, canal)
    with almacen.conexion() as con:
        fila = con.execute("SELECT * FROM solicitud_negocio").fetchone()
    assert fila["estado"] == "PENDIENTE"
    return pub, evento, dias, SolicitudOperacion.model_validate(fila["datos"])


@pytest.mark.asyncio
@pytest.mark.parametrize("cambio", ["retirada", "vencida", "otro_consentimiento", "nueva_revision_igual"])
async def test_solicitud_diferida_revalida_publicacion_al_ejecutar(almacen, cuenta, cambio):
    crm = CRMFicticio(cuenta["id"])
    pub, evento, dias, s = await inscripcion_encolada(almacen, cuenta, crm)
    if cambio == "retirada":
        publicar(almacen, cuenta, revision=2, retirada=True)
    elif cambio == "vencida":
        publicar(almacen, cuenta, revision=2, vencida=True, evento_id=evento, dias_ids=dias)
    elif cambio == "otro_consentimiento":
        publicar(almacen, cuenta, revision=2, evento_id=evento, dias_ids=dias, version="2026-10-v2")
    else:
        publicar(almacen, cuenta, revision=2, evento_id=evento, dias_ids=dias)
    h = HerramientasNegocio(almacen, crm)
    assert await h.una_vez()
    resultado = h.consultar(s)
    if cambio == "nueva_revision_igual":
        # Republicar sin cambios en evento, días ni consentimiento no invalida lo aceptado.
        assert resultado.estado == "APLICADA" and len(crm.aplicadas) == 1
        return
    esperado = {
        "retirada": "publicacion_retirada",
        "vencida": "publicacion_vencida",
        "otro_consentimiento": "catalogo_cambiado",
    }[cambio]
    assert not crm.aplicadas and resultado.estado == "RECHAZADA" and resultado.reason == esperado
    assert h.notificar_una_vez()
    assert salientes(almacen)[-1]["texto"].startswith("Esa inscripción ya no está disponible")


@pytest.mark.asyncio
async def test_retirada_tras_intento_previo_solo_consulta_sin_repetir_post(almacen, cuenta):
    crm = CRMFicticio(cuenta["id"])
    _, _, _, s = await inscripcion_encolada(almacen, cuenta, crm)
    with almacen.conexion() as con:
        con.execute("UPDATE solicitud_negocio SET intentos=1,revision=revision+1")
    publicar(almacen, cuenta, revision=2, retirada=True)
    h = HerramientasNegocio(almacen, crm)
    await h.una_vez()
    assert not crm.aplicadas and len(crm.consultas) == 1
    assert h.consultar(s).estado == "PENDIENTE"


@pytest.mark.asyncio
async def test_boton_de_dia_ajeno_o_de_otra_publicacion_no_inscribe(almacen, cuenta):
    crm = CRMFicticio(cuenta["id"])
    pub, _, _ = publicar(almacen, cuenta)
    otra, _, _ = publicar(almacen, cuenta, entidad="evento:otro", slug="otro-26")
    turnos = Turnos(almacen, SinModelo(), HerramientasNegocio(almacen, crm))
    almacen.ingresar([texto("b1", "Me llamo Rosa Pérez")])
    almacen.ingresar([texto("b2", "Quiero inscribirme")])
    await turnos.una_vez()
    despachar(almacen, MetaFake())
    # El menú ofrecido contiene evento:..., nunca inscribir:... con un día inventado.
    almacen.ingresar([boton("b3", f"inscribir:{pub}:{uuid4()}", "Acepto")])
    await turnos.una_vez()
    with almacen.conexion() as con:
        assert con.execute("SELECT count(*) n FROM solicitud_negocio").fetchone()["n"] == 0
        assert con.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "PENDIENTE_HUMANO"
    assert otra and not crm.aplicadas


async def qr_aplicado(almacen, cuenta, crm, tipo="REENVIAR_QR"):
    """Operación QR solicitada por botón real y aplicada por el CRM ficticio."""
    dia = uuid4()
    crm.dias, crm.tickets = [dia], {dia: uuid4()}
    ident = f"qr:{crm.registro_id}:{dia}" if tipo == "REENVIAR_QR" else f"confirmar:{crm.registro_id}"
    almacen.ingresar([boton("q1", ident, "Mi entrada")])
    h = HerramientasNegocio(almacen, crm)
    await Turnos(almacen, SinModelo(), h).una_vez()
    await h.una_vez()
    with almacen.conexion() as con:
        fila = con.execute("SELECT * FROM solicitud_negocio").fetchone()
    assert fila["estado"] == "APLICADA"
    return h, dia


@pytest.mark.asyncio
async def test_confirmar_participacion_envia_qr_de_cada_dia(almacen, cuenta):
    crm, canal = CRMFicticio(cuenta["id"]), MetaFake()
    h, dia = await qr_aplicado(almacen, cuenta, crm, "CONFIRMAR_PARTICIPACION")
    await drenar(h, almacen, canal)
    tipos = [m["tipo"] for m in salientes(almacen)]
    assert tipos[-2:] == ["text", "image"]
    assert salientes(almacen)[-2]["texto"] == "Tu participación quedó confirmada."
    assert [m["contenido"] for m in canal.imagenes.values()] == [png(str(crm.tickets[dia]))]


@pytest.mark.asyncio
async def test_acuse_espera_al_qr_y_un_fallo_temporal_reintenta_hasta_derivar(almacen, cuenta):
    crm, canal = CRMFicticio(cuenta["id"]), MetaFake()
    crm.fallo_qr = ErrorDominio("crm_temporal", "caído", 503, True)
    h, _ = await qr_aplicado(almacen, cuenta, crm)
    despachar(almacen, canal)
    assert not h.notificar_una_vez()  # QR pendiente: todavía no se anuncia nada.
    for intento in range(1, 6):
        with almacen.conexion() as con:
            con.execute(
                """UPDATE solicitud_negocio SET autorizacion=jsonb_set(autorizacion,'{qr,next_at}','null'),
                revision=revision+1 WHERE autorizacion ? 'qr'"""
            )
        assert await h.una_vez()
        with almacen.conexion() as con:
            qr = con.execute("SELECT autorizacion FROM solicitud_negocio").fetchone()["autorizacion"]["qr"]
        assert qr["intentos"] == intento
        if intento < 5:
            assert qr["estado"] == "PENDIENTE" and not h.notificar_una_vez()
    assert qr["estado"] == "FALLIDO" and qr["motivo"] == "crm_temporal"
    assert not await h.una_vez()
    assert h.notificar_una_vez()
    assert salientes(almacen)[-1]["texto"].endswith("El equipo te ayudará a recibir el QR.")
    assert not canal.imagenes and len(crm.pedidos_qr) == 5
    with almacen.conexion() as con:
        assert con.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "PENDIENTE_HUMANO"


@pytest.mark.asyncio
async def test_qr_reemplazado_por_otro_ticket_no_se_envia(almacen, cuenta):
    crm, canal = CRMFicticio(cuenta["id"]), MetaFake()
    h, dia = await qr_aplicado(almacen, cuenta, crm)
    crm.tickets[dia] = uuid4()  # Otro reenvío posterior invalidó el ticket de esta operación.
    await drenar(h, almacen, canal)
    with almacen.conexion() as con:
        qr = con.execute("SELECT autorizacion FROM solicitud_negocio").fetchone()["autorizacion"]["qr"]
        assert con.execute("SELECT count(*) n FROM medio_saliente").fetchone()["n"] == 0
    assert qr["estado"] == "FALLIDO" and qr["motivo"] == "ticket_reemplazado"
    assert not canal.imagenes


@pytest.mark.asyncio
@pytest.mark.parametrize("bloqueo", ["baja", "atencion_humana"])
async def test_baja_o_toma_humana_impiden_pedir_y_enviar_el_qr(almacen, cuenta, bloqueo):
    crm, canal = CRMFicticio(cuenta["id"]), MetaFake()
    h, _ = await qr_aplicado(almacen, cuenta, crm)
    if bloqueo == "baja":
        almacen.ingresar([texto("q-baja", "BAJA")])
    else:
        with almacen.conexion() as con:
            con.execute("UPDATE conversacion SET atencion='PENDIENTE_HUMANO',revision=revision+1")
    await drenar(h, almacen, canal)
    assert not crm.pedidos_qr and not canal.imagenes
    with almacen.conexion() as con:
        aut = con.execute("SELECT autorizacion FROM solicitud_negocio").fetchone()["autorizacion"]
        assert (
            con.execute("SELECT count(*) n FROM envio WHERE contenido->>'type'='image'").fetchone()["n"] == 0
        )
    assert aut["notificacion"]["estado"] == "OMITIDA" and aut["notificacion"]["motivo"] == bloqueo


@pytest.mark.asyncio
async def test_medio_caducado_se_rechaza_en_el_despacho_sin_llamar_al_canal(almacen, cuenta):
    crm, canal = CRMFicticio(cuenta["id"]), MetaFake()
    h, _ = await qr_aplicado(almacen, cuenta, crm)
    await h.una_vez()  # Prepara el QR.
    despachar(almacen, canal)
    assert h.notificar_una_vez()
    with almacen.conexion() as con:
        con.execute("""UPDATE medio_saliente SET contenido=NULL,eliminado_at=now(),revision=revision+1""")
    despachar(almacen, canal)
    with almacen.conexion() as con:
        imagen = con.execute("SELECT * FROM envio WHERE contenido->>'type'='image'").fetchone()
    assert imagen["estado"] == "RECHAZADO" and imagen["motivo"] == "medio_no_disponible"
    assert not canal.imagenes


def test_canal_de_ensayo_rechaza_imagen_sin_medio_privado():
    canal = MetaFake()
    envio = {"id": nuevo_id(), "contenido": {"type": "image", "private_media_id": str(nuevo_id())}}
    with pytest.raises(ValueError):
        canal.enviar(envio)
    with pytest.raises(ValueError):
        canal.enviar(envio | {"contenido": envio["contenido"] | {"link": "https://example.invalid/qr.png"}})


def publicar_grupo_de_campana(almacen, cuenta, evento, enlace, *, grupo_id=None):
    """Como el CRM (specs/013): el catálogo `grupos:catalogo` y la campaña del evento con su grupo."""
    grupo_id = str(grupo_id or uuid4())
    catalogo = {
        "type": "GRUPOS",
        "palabras": [],
        "respuesta": "Grupos de WhatsApp (1).",
        "facts": {
            "grupos": [
                {
                    "id": grupo_id,
                    "nombre": "Encuentro · AQP",
                    "enlace": enlace,
                    "ciudades": [],
                    "fuera_del_peru": False,
                }
            ]
        },
    }
    campana = {
        "type": "CAMPANA",
        "palabras": ["arequipa"],
        "respuesta": "Arequipa · octubre (Encuentro ficticio).",
        "facts": {
            "campana_id": str(uuid4()),
            "evento_id": str(evento),
            "nombre": "Arequipa · octubre",
            "codigo": "c0d1g0aa",
            "ruta_activa": False,
            "grupo_whatsapp_id": grupo_id,
            "grupo_origen": "CAMPANA",
            "acceso": "GRATIS",
        },
    }
    with almacen.conexion() as con:
        for entidad, contenido in (("grupos:catalogo", catalogo), (f"campana:{uuid4()}", campana)):
            con.execute(
                """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,contenido,
                published_at,valid_until,retirada,approved_by)
                VALUES(%s,%s,'crm',%s,1,%s,%s,%s,false,'demo')""",
                (
                    nuevo_id(),
                    cuenta["ambito"],
                    entidad,
                    Jsonb(contenido),
                    ahora(),
                    ahora() + timedelta(days=1),
                ),
            )


@pytest.mark.asyncio
async def test_al_inscribirse_recibe_el_grupo_del_evento_una_sola_vez(almacen, cuenta):
    # Producción, 20 oct: el CRM tenía el grupo puesto en la campaña del evento, la persona se inscribió
    # por el menú y nunca recibió el enlace.
    enlace = "https://chat.whatsapp.com/GrupoFicticioDelEvento"
    pub, evento, (dia,) = publicar(almacen, cuenta)
    publicar_grupo_de_campana(almacen, cuenta, evento, enlace)
    crm, canal = CRMFicticio(cuenta["id"]), MetaFake()
    herramientas = HerramientasNegocio(almacen, crm)
    turnos = Turnos(almacen, SinModelo(), herramientas)
    almacen.ingresar([texto("g1", "Hola, quiero inscribirme")])
    await turnos.una_vez()
    despachar(almacen, canal)
    almacen.ingresar([texto("g2", "Mi nombre es, Luis Pérez 78")])
    await turnos.una_vez()
    oferta = salientes(almacen)[-1]
    assert oferta["contenido"]["buttons"][0]["id"] == f"inscribir:{pub}"
    despachar(almacen, canal)
    almacen.ingresar([boton("g3", f"inscribir:{pub}", oferta["contenido"]["buttons"][0]["title"])])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)
    assert crm.aplicadas[0].operation.nombre == "Luis Pérez"
    acuse, grupo = salientes(almacen)[-2:]
    assert acuse["tipo"] == "interactive" and acuse["contenido"]["buttons"][0]["id"].startswith("qr:")
    assert grupo["tipo"] == "text" and enlace in grupo["texto"]
    assert set(estados_envio(almacen)) == {"ACEPTADO"}
    with almacen.conexion() as con:
        envio = con.execute("SELECT motivo,enlace FROM grupo_whatsapp_envio").fetchall()
    assert [(e["motivo"], e["enlace"]) for e in envio] == [("CAMPANA", enlace)]
    # Pedir la entrada después no repite el enlace.
    almacen.ingresar(
        [boton("g4", acuse["contenido"]["buttons"][0]["id"], acuse["contenido"]["buttons"][0]["title"])]
    )
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)
    assert sum(enlace in (m["texto"] or "") for m in salientes(almacen)) == 1


@pytest.mark.asyncio
async def test_sin_grupo_en_la_campana_la_inscripcion_no_inventa_un_enlace(almacen, cuenta):
    pub, _, _ = publicar(almacen, cuenta)
    crm, canal = CRMFicticio(cuenta["id"]), MetaFake()
    herramientas = HerramientasNegocio(almacen, crm)
    turnos = Turnos(almacen, SinModelo(), herramientas)
    almacen.ingresar([texto("n1", "Hola, quiero inscribirme"), texto("n2", "Me llamo Rosa Pérez")])
    await turnos.una_vez()
    despachar(almacen, canal)
    oferta = salientes(almacen)[-1]
    almacen.ingresar([boton("n3", f"inscribir:{pub}", oferta["contenido"]["buttons"][0]["title"])])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)
    assert crm.aplicadas and salientes(almacen)[-1]["tipo"] == "interactive"
    assert not any("chat.whatsapp.com" in (m["texto"] or "") for m in salientes(almacen))


@pytest.mark.asyncio
async def test_por_campana_sin_grupo_no_recibe_el_grupo_de_otra_campana_del_evento(almacen, cuenta):
    # Producción, 23 nov (Kelin): la campaña gratis no tiene grupo y las dos VIP comparten el grupo
    # privado VIP.
    # Quien entró por la gratis no debe recibir el VIP (antes caía al grupo «que comparten las campañas»).
    vip = "https://chat.whatsapp.com/GrupoPrivadoVipFicticio"
    pub, evento, _ = publicar(almacen, cuenta)
    publicar_grupo_de_campana(almacen, cuenta, evento, vip)
    gratis = {
        "type": "CAMPANA",
        "palabras": ["gratis"],
        "respuesta": "Arequipa · gratis (Encuentro ficticio).",
        "facts": {
            "campana_id": str(uuid4()),
            "evento_id": str(evento),
            "nombre": "Arequipa · gratis",
            "codigo": "fr33abcd",
            "ruta_activa": False,
            "acceso": "GRATIS",
        },
    }
    with almacen.conexion() as con:
        con.execute(
            """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,contenido,
            published_at,valid_until,retirada,approved_by)
            VALUES(%s,%s,'crm',%s,1,%s,%s,%s,false,'demo')""",
            (
                nuevo_id(),
                cuenta["ambito"],
                f"campana:{uuid4()}",
                Jsonb(gratis),
                ahora(),
                ahora() + timedelta(days=1),
            ),
        )
    crm, canal = CRMFicticio(cuenta["id"]), MetaFake()
    herramientas = HerramientasNegocio(almacen, crm)
    turnos = Turnos(almacen, SinModelo(), herramientas)
    almacen.ingresar([texto("v1", "Hola, quiero inscribirme"), texto("v2", "Me llamo Rosa Pérez")])
    await turnos.una_vez()
    with almacen.conexion() as con:
        m = con.execute(
            "SELECT id,conversacion_id,ambito FROM mensaje ORDER BY created_at LIMIT 1"
        ).fetchone()
        con.execute(
            """INSERT INTO atribucion_campana(id,ambito,conversacion_id,mensaje_id,codigo)
            VALUES(%s,%s,%s,%s,%s)""",
            (nuevo_id(), m["ambito"], m["conversacion_id"], m["id"], "fr33abcd"),
        )
    despachar(almacen, canal)
    oferta = salientes(almacen)[-1]
    almacen.ingresar([boton("v3", f"inscribir:{pub}", oferta["contenido"]["buttons"][0]["title"])])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)
    assert crm.aplicadas
    assert not any(vip in (m["texto"] or "") for m in salientes(almacen))
    with almacen.conexion() as con:
        assert con.execute("SELECT count(*) AS n FROM grupo_whatsapp_envio").fetchone()["n"] == 0
