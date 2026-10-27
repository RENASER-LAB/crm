"""Inscribirse sin recibir mensajes y ACEPTO (spec 021, D2), con base y dobles del CRM."""

import base64
import hashlib
from uuid import uuid4

import pytest
from test_entradas_por_dia import CRMConEvento, ultimo
from test_inscripcion_automatica import (
    SinModelo,
    boton,
    despachar,
    drenar,
    png,
    publicar,
    salientes,
    texto,
)

from renaser_conversacion.dominio.contratos import EntradaQR, EntradasQR, RegistroCRM
from renaser_conversacion.dominio.modelos import ahora
from renaser_conversacion.dominio.operaciones import (
    MENSAJES_ACEPTADOS,
    SIN_MENSAJES_AVISO,
    HerramientasNegocio,
)
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.turnos import Turnos


class CRMSinMensajes(CRMConEvento):
    """Entrega las entradas de una inscripción y marca el registro `sin_mensajes` hasta que acepta."""

    def __init__(self, cuenta_id, pago_pendiente=False, ya_acepto=False):
        super().__init__(cuenta_id)
        self.pago = pago_pendiente
        self.ya_acepto = ya_acepto
        self.sin_mensajes = False

    async def aplicar(self, s):
        resultado = await super().aplicar(s)
        if s.operation.type == "INSCRIBIR" and s.operation.sin_mensajes:
            self.sin_mensajes = not self.ya_acepto
            resultado.mensajes_aceptados = self.ya_acepto
            if self.pago:
                resultado.reason = "pago_pendiente"
        if s.operation.type == "ACEPTAR_MENSAJES":
            self.sin_mensajes = False
        return resultado

    async def registros(self, identidad, limit=100, cursor=None):
        return {
            "items": [
                RegistroCRM(
                    registro_id=self.registro_id,
                    evento_id=self.evento_id,
                    estado="REGISTRADO",
                    dias=self.dias,
                    business_version=self.version,
                    as_of=ahora(),
                    sin_mensajes=True if self.sin_mensajes else None,
                )
            ],
            "next_cursor": None,
        }

    async def entradas_qr(self, s):
        self.pedidos_qr.append(s)
        items = []
        for d in self.dias:
            datos = png(str(d))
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
            registro_id=self.registro_id,
            business_version=self.version,
            items=items,
        )


async def oferta(almacen, cuenta, dias, **crm_opciones):
    pub, _, ids = publicar(almacen, cuenta, dias=dias)
    crm, canal = CRMSinMensajes(cuenta["id"], **crm_opciones), MetaFake()
    herramientas = HerramientasNegocio(almacen, crm)
    turnos = Turnos(almacen, SinModelo(), herramientas)
    almacen.ingresar([texto("p1", "Me llamo Rosa Pérez"), texto("p2", "Hola, quiero inscribirme")])
    await turnos.una_vez()
    despachar(almacen, canal)
    return pub, ids, crm, canal, turnos, herramientas


@pytest.mark.asyncio
@pytest.mark.parametrize("dias", [1, 3, 7])
async def test_la_oferta_trae_sin_recibir_mensajes(almacen, cuenta, dias):
    pub, _, _, _, _, _ = await oferta(almacen, cuenta, dias)

    contenido = ultimo(almacen)["contenido"]
    opciones = contenido.get("buttons") or contenido["rows"]
    assert f"inscribir-sin:{pub}" in [o["id"] for o in opciones]


@pytest.mark.asyncio
async def test_sin_mensajes_inscribe_y_entrega_todas_las_entradas_en_el_momento(almacen, cuenta):
    pub, ids, crm, canal, turnos, herramientas = await oferta(almacen, cuenta, 3)

    almacen.ingresar([boton("p3", f"inscribir-sin:{pub}", "Sin recibir mensajes")])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)

    inscripcion = crm.aplicadas[0].operation
    assert inscripcion.type == "INSCRIBIR" and inscripcion.sin_mensajes is True
    assert inscripcion.dias == ids
    salida = salientes(almacen)
    assert salida[-4]["texto"] == SIN_MENSAJES_AVISO
    assert [m["tipo"] for m in salida[-3:]] == ["image", "image", "image"]
    assert len(canal.imagenes) == 3
    with almacen.conexion() as con:
        assert con.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "AUTOMATICA"


@pytest.mark.asyncio
async def test_quien_ya_habia_aceptado_conserva_sus_mensajes_y_no_recibe_las_entradas_de_golpe(
    almacen, cuenta
):
    pub, ids, crm, canal, turnos, herramientas = await oferta(almacen, cuenta, 3, ya_acepto=True)

    almacen.ingresar([boton("p3", f"inscribir-sin:{pub}", "Sin recibir mensajes")])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)

    assert not crm.pedidos_qr and not canal.imagenes
    acuse = ultimo(almacen)["contenido"]
    assert "No te enviaremos" not in acuse["body"] and "víspera" in acuse["body"]


@pytest.mark.asyncio
async def test_sin_mensajes_con_pago_pendiente_le_dice_que_la_entrada_le_llega_al_pagar(almacen, cuenta):
    pub, ids, crm, canal, turnos, herramientas = await oferta(almacen, cuenta, 3, pago_pendiente=True)

    almacen.ingresar([boton("p3", f"inscribir-sin:{pub}", "Sin recibir mensajes")])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)

    assert "te llega tu entrada por aquí" in ultimo(almacen)["texto"]


@pytest.mark.asyncio
async def test_inscribirse_normal_no_manda_las_entradas_en_el_momento(almacen, cuenta):
    pub, _, crm, canal, turnos, herramientas = await oferta(almacen, cuenta, 3)

    almacen.ingresar([boton("p3", f"inscribir:{pub}", "Acepto: todos")])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)

    assert crm.aplicadas[0].operation.sin_mensajes is None
    assert not crm.pedidos_qr and not canal.imagenes


@pytest.mark.asyncio
async def test_sin_mensajes_en_un_evento_de_pago_no_entrega_entradas_sin_pago(almacen, cuenta):
    pub, _, crm, canal, turnos, herramientas = await oferta(almacen, cuenta, 3, pago_pendiente=True)

    almacen.ingresar([boton("p3", f"inscribir-sin:{pub}", "Sin recibir mensajes")])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)

    assert not crm.pedidos_qr and not canal.imagenes
    assert "pago" in ultimo(almacen)["texto"].lower()


@pytest.mark.asyncio
async def test_acepto_registra_el_consentimiento_con_el_texto_mostrado(almacen, cuenta):
    pub, _, crm, canal, turnos, herramientas = await oferta(almacen, cuenta, 3)
    almacen.ingresar([boton("p3", f"inscribir-sin:{pub}", "Sin recibir mensajes")])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)

    almacen.ingresar([texto("p4", "ACEPTO")])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)

    operacion = crm.aplicadas[-1].operation
    assert operacion.type == "ACEPTAR_MENSAJES" and operacion.registro_id == crm.registro_id
    assert operacion.consentimiento.texto.startswith("Autorizo a RENASER")
    assert ultimo(almacen)["texto"] == MENSAJES_ACEPTADOS


@pytest.mark.asyncio
async def test_acepto_de_quien_no_se_inscribio_sin_mensajes_sigue_el_flujo_de_siempre(almacen, cuenta):
    pub, _, crm, canal, turnos, herramientas = await oferta(almacen, cuenta, 3)
    almacen.ingresar([boton("p3", f"inscribir:{pub}", "Acepto: todos")])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)

    almacen.ingresar([texto("p4", "ACEPTO")])
    await turnos.una_vez()

    assert [s.operation.type for s in crm.aplicadas] == ["INSCRIBIR"]
    with almacen.conexion() as con:
        assert con.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "AUTOMATICA"
