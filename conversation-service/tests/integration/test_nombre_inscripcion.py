"""Spec 047 (B1-B4): la inscripción por chat tras una difusión. Si el bot ya conoce el nombre lo confirma
con botones; si no, lo pregunta sin pedir formato; acepta un solo nombre; no habla del CRM; y en una campaña
virtual no ofrece entrada con QR."""

import pytest
from test_inscripcion_automatica import (
    CONSENTIMIENTO,
    CRMFicticio,
    SinModelo,
    boton,
    despachar,
    drenar,
    publicar,
    salientes,
    texto,
)

from renaser_conversacion.dominio.modelos import nuevo_id
from renaser_conversacion.dominio.operaciones import PEDIR_NOMBRE, HerramientasNegocio
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.turnos import Turnos

pytestmark = pytest.mark.asyncio
SALUDO = "Quiero inscribirme"


def con_perfil(mid, cuerpo, perfil):
    msg = texto(mid, cuerpo)
    msg.nombre_perfil = perfil
    return msg


@pytest.fixture
def mundo(almacen, cuenta):
    pub, evento, dias = publicar(almacen, cuenta)
    crm, canal = CRMFicticio(cuenta["id"]), MetaFake()
    turnos = Turnos(almacen, SinModelo(), HerramientasNegocio(almacen, crm))
    return almacen, pub, crm, canal, turnos


def nombre_observado(almacen):
    with almacen.conexion() as con:
        fila = con.execute(
            "SELECT valor FROM observacion WHERE campo='nombre' ORDER BY created_at"
        ).fetchone()
    return fila["valor"] if fila else None


async def test_con_nombre_de_perfil_confirma_con_botones_y_si_sigue_sin_pedir_el_nombre(mundo):
    almacen, pub, crm, canal, turnos = mundo
    almacen.ingresar([con_perfil("m1", SALUDO, "Ana Pérez")])
    await turnos.una_vez()
    pregunta = salientes(almacen)[-1]
    assert pregunta["texto"] == "¿Te inscribo como Ana Pérez? 🙌"
    assert [(b["id"], b["title"]) for b in pregunta["contenido"]["buttons"]] == [
        ("nombre:si", "Sí"),
        ("nombre:otro", "Otro nombre"),
    ]
    despachar(almacen, canal)
    almacen.ingresar([boton("m2", "nombre:si", "Sí")])
    await turnos.una_vez()
    oferta = salientes(almacen)[-1]
    assert CONSENTIMIENTO in oferta["contenido"]["body"]
    assert nombre_observado(almacen) == "Ana Pérez"
    despachar(almacen, canal)
    almacen.ingresar([boton("m3", f"inscribir:{pub}", "Acepto e inscribo")])
    await turnos.una_vez()
    await drenar(HerramientasNegocio(almacen, crm), almacen, canal)
    assert crm.aplicadas[0].operation.nombre == "Ana Pérez"


async def test_con_nombre_de_la_difusion_lo_prefiere_al_del_perfil(mundo, cuenta):
    almacen, pub, crm, canal, turnos = mundo
    almacen.ingresar([con_perfil("m1", "Hola", "xX_Gamer_Xx")])
    with almacen.conexion() as con:
        con.execute(
            """INSERT INTO difusion_envio(id,ambito,cuenta_id,interlocutor,payload_hash,nombre)
            VALUES(%s,%s,%s,'51999999001','h','Ana Lista')""",
            (nuevo_id(), cuenta["ambito"], cuenta["id"]),
        )
    almacen.ingresar([texto("m2", SALUDO)])
    await turnos.una_vez()
    assert salientes(almacen)[-1]["texto"] == "¿Te inscribo como Ana Lista? 🙌"


async def test_otro_nombre_pregunta_sin_formato_y_un_solo_nombre_se_acepta(mundo):
    almacen, pub, crm, canal, turnos = mundo
    almacen.ingresar([con_perfil("m1", SALUDO, "Ana Pérez")])
    await turnos.una_vez()
    despachar(almacen, canal)
    almacen.ingresar([boton("m2", "nombre:otro", "Otro nombre")])
    await turnos.una_vez()
    assert salientes(almacen)[-1]["texto"] == PEDIR_NOMBRE == "¿Cómo te llamas? 🙌"
    despachar(almacen, canal)
    almacen.ingresar([texto("m3", "Lali")])
    await turnos.una_vez()
    assert CONSENTIMIENTO in salientes(almacen)[-1]["contenido"]["body"]
    assert nombre_observado(almacen) == "Lali"


async def test_sin_nombre_conocido_pregunta_sin_pedir_formato(mundo):
    almacen, pub, crm, canal, turnos = mundo
    almacen.ingresar([texto("m1", SALUDO)])
    await turnos.una_vez()
    respuesta = salientes(almacen)[-1]["texto"]
    assert respuesta == "¿Cómo te llamas? 🙌"
    assert "Escríbelo así" not in respuesta and "Apellido" not in respuesta


@pytest.mark.parametrize(
    ("dicho", "nombre"),
    [
        ("Lali", "Lali"),
        ("soy Lali", "Lali"),
        ("Me llamo Rosa", "Rosa"),
        ("mi nombre es Rosa Pérez", "Rosa Pérez"),
    ],
)
async def test_acepta_el_nombre_con_o_sin_prefijo(mundo, dicho, nombre):
    almacen, pub, crm, canal, turnos = mundo
    almacen.ingresar([texto("m1", SALUDO)])
    await turnos.una_vez()
    despachar(almacen, canal)
    almacen.ingresar([texto("m2", dicho)])
    await turnos.una_vez()
    assert nombre_observado(almacen) == nombre
    assert CONSENTIMIENTO in salientes(almacen)[-1]["contenido"]["body"]


async def test_nunca_repite_la_misma_pregunta_la_reformula_una_vez_y_luego_pasa_a_una_persona(mundo):
    almacen, pub, crm, canal, turnos = mundo
    almacen.ingresar([texto("m1", SALUDO)])
    await turnos.una_vez()
    despachar(almacen, canal)
    almacen.ingresar([texto("m2", "no sé")])
    await turnos.una_vez()
    segunda = salientes(almacen)[-1]["texto"]
    assert segunda != PEDIR_NOMBRE and nombre_observado(almacen) is None
    despachar(almacen, canal)
    almacen.ingresar([texto("m3", "ok")])
    await turnos.una_vez()
    tercera = salientes(almacen)[-1]["texto"]
    assert tercera == "Un momento 🙌 alguien del equipo te ayuda a inscribirte."
    with almacen.conexion() as con:
        assert con.execute("SELECT derivacion FROM envio ORDER BY created_at DESC").fetchone()["derivacion"]


async def test_ningun_texto_del_flujo_menciona_el_crm(mundo):
    almacen, pub, crm, canal, turnos = mundo
    herramientas = HerramientasNegocio(almacen, crm)
    turnos = Turnos(almacen, SinModelo(), herramientas)
    almacen.ingresar([con_perfil("m1", SALUDO, "Ana Pérez")])
    await turnos.una_vez()
    almacen.ingresar([boton("m2", "nombre:si", "Sí")])
    await turnos.una_vez()
    despachar(almacen, canal)
    almacen.ingresar([boton("m3", f"inscribir:{pub}", "Acepto e inscribo")])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)
    assert all("CRM" not in (s["texto"] or "") for s in salientes(almacen))
    assert any((s["texto"] or "") == "Un momento ⏳ estoy reservando tu lugar" for s in salientes(almacen))


@pytest.mark.parametrize(
    "dicho",
    [
        "Precio",
        "Cuándo",
        "Cancelar",
        "Quiero",
        "Info",
        "Grupo",
        "Link",
        "Zoom",
        "Yape",
        "Gratis",
        "¿Cuánto cuesta",
        "Horario",
    ],
)
async def test_una_palabra_de_consulta_no_se_toma_por_nombre(mundo, dicho):
    almacen, pub, crm, canal, turnos = mundo
    almacen.ingresar([texto("m1", SALUDO)])
    await turnos.una_vez()
    despachar(almacen, canal)
    almacen.ingresar([texto("m2", dicho)])
    await turnos.una_vez()
    assert nombre_observado(almacen) is None
    assert salientes(almacen)[-1]["texto"] != PEDIR_NOMBRE


@pytest.mark.parametrize("nombre", ["Lali", "Rosa", "Ana", "Luz", "Mía", "José", "Álex", "Ximena"])
async def test_los_nombres_reales_cortos_siguen_valiendo(mundo, nombre):
    almacen, pub, crm, canal, turnos = mundo
    almacen.ingresar([texto("m1", SALUDO)])
    await turnos.una_vez()
    despachar(almacen, canal)
    almacen.ingresar([texto("m2", nombre)])
    await turnos.una_vez()
    assert nombre_observado(almacen) == nombre


async def test_tras_la_confirmacion_un_nombre_de_dos_palabras_vale_como_otro_nombre(mundo):
    almacen, pub, crm, canal, turnos = mundo
    almacen.ingresar([con_perfil("m1", SALUDO, "Ana Pérez")])
    await turnos.una_vez()
    despachar(almacen, canal)
    almacen.ingresar([texto("m2", "Rosa Quispe")])
    await turnos.una_vez()
    assert nombre_observado(almacen) == "Rosa Quispe"
    assert CONSENTIMIENTO in salientes(almacen)[-1]["contenido"]["body"]


async def test_tras_la_confirmacion_una_sola_palabra_que_no_es_si_no_cambia_el_nombre(mundo):
    almacen, pub, crm, canal, turnos = mundo
    almacen.ingresar([con_perfil("m1", SALUDO, "Ana Pérez")])
    await turnos.una_vez()
    despachar(almacen, canal)
    almacen.ingresar([texto("m2", "Precio")])
    await turnos.una_vez()
    assert nombre_observado(almacen) is None


async def test_el_nombre_de_una_difusion_de_otra_cuenta_no_se_usa(almacen, cuenta):
    pub, evento, dias = publicar(almacen, cuenta)
    otra = almacen.crear_cuenta(cuenta["ambito"], "222", "NUEVO")
    with almacen.conexion() as con:
        # Con dos números, los eventos sin números propios son del principal.
        con.execute("UPDATE cuenta_canal SET principal=true,revision=revision+1 WHERE id=%s", (cuenta["id"],))
        con.execute(
            """INSERT INTO difusion_envio(id,ambito,cuenta_id,interlocutor,payload_hash,nombre)
            VALUES(%s,%s,%s,'51999999001','h','Nombre De Otra Cuenta')""",
            (nuevo_id(), cuenta["ambito"], otra["id"]),
        )
    crm = CRMFicticio(cuenta["id"])
    turnos = Turnos(almacen, SinModelo(), HerramientasNegocio(almacen, crm))
    almacen.ingresar([texto("m1", SALUDO)])
    await turnos.una_vez()
    assert salientes(almacen)[-1]["texto"] == PEDIR_NOMBRE


# --- B4: campaña virtual (el CRM lo dice con `campana_virtual` en el resultado de INSCRIBIR) ---------


class CRMVirtual(CRMFicticio):
    def __init__(self, cuenta_id, virtual):
        super().__init__(cuenta_id)
        self.virtual = virtual

    def _resultado(self, s, **extra):
        if self.virtual is not None and s.operation.type == "INSCRIBIR":
            extra["campana_virtual"] = self.virtual
        return super()._resultado(s, **extra)


async def inscribir(almacen, cuenta, virtual):
    pub, evento, dias = publicar(almacen, cuenta)
    crm, canal = CRMVirtual(cuenta["id"], virtual), MetaFake()
    herramientas = HerramientasNegocio(almacen, crm)
    turnos = Turnos(almacen, SinModelo(), herramientas)
    almacen.ingresar([texto("m1", SALUDO)])
    await turnos.una_vez()
    despachar(almacen, canal)
    almacen.ingresar([texto("m2", "Me llamo Rosa Pérez")])
    await turnos.una_vez()
    despachar(almacen, canal)
    almacen.ingresar([boton("m3", f"inscribir:{pub}", "Acepto e inscribo")])
    await turnos.una_vez()
    await drenar(herramientas, almacen, canal)
    return crm


def botones_de_entrada(almacen):
    return [
        b
        for s in salientes(almacen)
        for b in (s["contenido"] or {}).get("buttons", [])
        if str(b["id"]).startswith("qr:")
    ]


async def test_campana_virtual_avisa_que_el_lugar_quedo_reservado_y_no_ofrece_entrada(almacen, cuenta):
    await inscribir(almacen, cuenta, True)
    avisos = [s["texto"] for s in salientes(almacen) if "lugar quedó reservado" in (s["texto"] or "")]
    assert avisos == [
        "¡Listo, Rosa! ✅ Tu lugar quedó reservado. El enlace para entrar lo compartimos en el grupo 👇"
    ]
    assert botones_de_entrada(almacen) == []
    desde = next(i for i, s in enumerate(salientes(almacen)) if "lugar quedó reservado" in (s["texto"] or ""))
    assert all("entrada" not in (s["texto"] or "").lower() for s in salientes(almacen)[desde:])


@pytest.mark.parametrize("virtual", [False, None])
async def test_campana_presencial_o_crm_anterior_sigue_ofreciendo_la_entrada(almacen, cuenta, virtual):
    await inscribir(almacen, cuenta, virtual)
    assert len(botones_de_entrada(almacen)) == 1
    assert any("Te llega la entrada de cada día la víspera" in (s["texto"] or "") for s in salientes(almacen))
