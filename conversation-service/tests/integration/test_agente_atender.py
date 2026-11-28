"""B-07 (spec 041): el agente aplica solo donde debe; cada fallo cae al respaldo con pase."""

import asyncio

import pytest
from conftest import entrada
from pydantic import SecretStr

from renaser_conversacion.dominio.agente import Agente, PropuestaAgente
from renaser_conversacion.dominio.agente_salida import AccionPropuesta, RespuestaModelo, SalidaAgente
from renaser_conversacion.dominio.modelos import Propuesta
from renaser_conversacion.infraestructura.agente_modelo import ModeloFalso
from renaser_conversacion.infraestructura.agente_registro import RegistroAgente
from renaser_conversacion.settings import Settings
from renaser_conversacion.workers.cola import Cola

TEXTOS = {
    "es_asistente": "Soy el asistente de {marca}.",
    "sin_dato": "Eso lo confirma una persona.",
    "pase_humano": "Te paso con una persona.",
    "respaldo": "Ahora mismo no puedo, pero aquí tienes opciones.",
}


class Crm:
    def __init__(self, perfil=None):
        self.perfil_datos = (
            perfil if perfil is not None else {"negocio": "Tienda de ropa", "nombre": "Ana Pérez"}
        )
        self.calificaciones = []

    async def perfil(self, turno):
        return self.perfil_datos

    async def entrada(self, turno, evento):
        return None


class Puertos:
    def __init__(self):
        self.vip = set()

    async def oferta_de_entrada(self, turno, evento):
        return Propuesta(respuesta="¿Te inscribo?", motivo="x")

    async def grupo(self, turno):
        return None

    async def cita(self, turno, agenda_id):
        return None

    async def calificar(self, turno, parametros, clave):
        return True

    async def etapa(self, turno, evento, etapa, clave):
        return True, None

    def vip_ofrecido(self, turno, evento_ref):
        return False


def salida(*burbujas, **kw):
    return SalidaAgente(tipo=kw.pop("tipo", "conversacional"), burbujas=list(burbujas), **kw)


def montar(almacen, guion=None, modo="falso", timeout=5, texto="hola", cuenta_extra=None, **cambios):
    almacen.ingresar([entrada("m1", texto)])
    turno = Cola(almacen).tomar()
    turno |= {
        "cuenta_agente_ia": True,
        "cuenta_agente_tope_dia": 20,
        "cuenta_agente_instrucciones": "",
        "cuenta_proposito": "VENTAS",
        "marca": {
            "nombre": "MarcaEj",
            "voz": "cercana",
            "agente": {"version": 3, "instrucciones": "Sé breve.", "textos": TEXTOS},
        },
    }
    turno |= cambios
    settings = Settings(
        environment="test",
        agente_modo=modo,
        agente_token=SecretStr(""),
        agente_timeout_s=timeout,
        lease_seconds=60,
        crm_timeout_s=2,
    )
    modelo = ModeloFalso(guion)
    agente = Agente(settings, modelo, RegistroAgente(almacen), Crm(), Puertos())
    return agente, modelo, turno


async def test_no_aplica_con_el_modo_apagado_el_numero_apagado_sin_instrucciones_redes_y_postulantes(
    almacen, cuenta
):
    agente, modelo, turno = montar(almacen)
    agente.settings = agente.settings.model_copy(update={"agente_modo": "apagado"})
    assert await agente.atender(turno) is None
    agente.settings = agente.settings.model_copy(update={"agente_modo": "falso"})
    for cambios in (
        {"cuenta_agente_ia": False},
        {"marca": {"nombre": "M", "agente": {"version": 1, "instrucciones": "  "}}},
        {"marca": {"nombre": "M"}},
        {"proveedor": "instagram"},
        {"postulante": True},
        {"cuenta_proposito": "GENERICO"},
    ):
        assert await agente.atender(turno | cambios) is None, cambios
    assert modelo.peticiones == []


async def test_responde_con_el_perfil_y_antepone_es_asistente_si_pregunta_si_es_bot(almacen, cuenta):
    agente, modelo, turno = montar(almacen, texto="¿eres un bot?")
    p = await agente.atender(turno)
    assert isinstance(p, PropuestaAgente) and not p.derivar
    assert p.burbujas[0] == "Soy el asistente de MarcaEj."
    assert modelo.peticiones[0]["perfil"]["nombre"] == "Ana"
    assert modelo.peticiones[0]["marcas_de_control"]["pregunta_si_es_bot"] is True
    assert "51999999001" not in str(modelo.peticiones[0])


async def test_un_modelo_que_niega_ser_bot_se_reemplaza_por_el_texto_del_asistente(almacen, cuenta):
    agente, _, turno = montar(
        almacen, lambda p: salida("No, soy una persona de verdad"), texto="¿eres un bot?"
    )
    p = await agente.atender(turno)
    assert p.burbujas == ["Soy el asistente de MarcaEj."] and not p.derivar


@pytest.mark.parametrize(
    "motivo",
    [
        "saturado",
        "sin_sesion",
        "sesion_vencida",
        "limite_plan",
        "salida_invalida",
        "error",
        "modelo_no_disponible",
    ],
)
async def test_cada_motivo_de_fallo_cae_al_menu_de_botones_con_pase_y_mide(almacen, cuenta, motivo):
    agente, _, turno = montar(almacen, lambda p: RespuestaModelo(disponible=False, motivo=motivo))
    p = await agente.atender(turno)
    assert p.derivar and p.motivo == f"agente_respaldo:{motivo}"
    assert p.contenido_final.buttons and p.contenido_final.body.startswith(TEXTOS["respaldo"])
    await agente.cerrar(turno, p, True)
    with almacen.conexion() as conn:
        m = conn.execute("SELECT resultado,motivo FROM agente_medicion").fetchone()
    assert m == {"resultado": "RESPALDO", "motivo": motivo}


async def test_el_modelo_que_tarda_mas_del_tope_cae_al_respaldo(almacen, cuenta):
    async def lento(p):
        await asyncio.sleep(2)

    agente, _, turno = montar(almacen, lento, timeout=0.1)
    p = await agente.atender(turno)
    assert p.derivar and p.motivo == "agente_respaldo:timeout"


async def test_una_excepcion_del_modelo_nunca_deja_a_la_persona_sin_respuesta(almacen, cuenta):
    def roto(p):
        raise RuntimeError("boom")

    agente, _, turno = montar(almacen, roto)
    p = await agente.atender(turno)
    assert p.derivar and p.contenido_final is not None


async def test_sin_textos_propios_el_respaldo_usa_el_menu_neutro(almacen, cuenta):
    agente, _, turno = montar(almacen, lambda p: RespuestaModelo(disponible=False, motivo="error"))
    turno["marca"]["agente"]["textos"] = {}
    p = await agente.atender(turno)
    assert p.contenido_final.buttons and "Una persona" in p.contenido_final.body


@pytest.mark.parametrize(
    ("burbuja", "esperado"),
    [
        ("Hay estacionamiento gratis", "Eso lo confirma una persona."),
        ("El programa cuesta S/ 1,500", "Te paso con una persona."),
        ("Te garantizo resultados", "Te paso con una persona."),
        ("Recibimos tu pago", "Te paso con una persona."),
    ],
)
async def test_las_guardas_descartan_lo_inventado_y_pasan_a_una_persona(almacen, cuenta, burbuja, esperado):
    tipo = "informativa" if "estacionamiento" in burbuja else "conversacional"
    agente, _, turno = montar(almacen, lambda p: salida(burbuja, tipo=tipo))
    p = await agente.atender(turno)
    assert p.burbujas == [esperado] and p.derivar and burbuja not in p.respuesta


async def test_lo_que_el_servicio_ya_freno_cae_al_respaldo_con_pase(almacen, cuenta):
    agente, _, turno = montar(
        almacen, lambda p: RespuestaModelo(disponible=False, motivo="guarda:fuga_de_prompt")
    )
    p = await agente.atender(turno)
    assert p.derivar and p.motivo == "agente_respaldo:guarda:fuga_de_prompt" and p.contenido_final


async def test_sin_dato_usa_el_texto_del_codigo_y_pasa(almacen, cuenta):
    agente, _, turno = montar(almacen, lambda p: salida("Eso no lo sé", tipo="pase", sin_dato=True))
    p = await agente.atender(turno)
    assert p.burbujas == ["Eso lo confirma una persona."] and p.derivar


async def test_un_tema_delicado_ni_siquiera_sale_hacia_el_modelo(almacen, cuenta):
    agente, modelo, turno = montar(almacen, texto="tengo cáncer y no sé qué hacer")
    p = await agente.atender(turno)
    assert p.derivar and p.motivo == "agente_pase:delicado" and modelo.peticiones == []


async def test_una_imagen_o_un_pdf_nunca_llegan_al_modelo(almacen, cuenta):
    agente, modelo, turno = montar(almacen)
    turno["entradas"][0]["tipo"] = "image"
    assert await agente.atender(turno) is None
    turno["entradas"][0]["tipo"] = "text"
    turno["entradas"][0]["medio"] = {"tipo": "document"}
    assert await agente.atender(turno) is None
    assert modelo.peticiones == []


async def test_el_tope_diario_la_vigesima_primera_pasa_a_una_persona(almacen, cuenta):
    agente, modelo, turno = montar(almacen)
    registro = RegistroAgente(almacen)
    for _ in range(20):
        registro.medir(turno, "MODELO")
    p = await agente.atender(turno)
    assert p.derivar and p.motivo == "agente_pase:tope_diario" and modelo.peticiones == []


async def test_el_cuarto_descarte_seguido_deriva(almacen, cuenta):
    agente, modelo, turno = montar(almacen)
    for _ in range(3):
        RegistroAgente(almacen).medir(turno, "DESCARTADO")
    p = await agente.atender(turno)
    assert p.derivar and p.motivo == "agente_respaldo:descartes_seguidos" and modelo.peticiones == []


async def test_detener_mensajes_es_silencio_y_baja(almacen, cuenta):
    acciones = [AccionPropuesta(herramienta="detener_mensajes")]
    agente, _, turno = montar(
        almacen, lambda p: salida("Claro, listo", acciones=acciones), texto="ya no me escriban, gracias"
    )
    p = await agente.atender(turno)
    assert p.silencio and p.baja and p.burbujas == []


async def test_las_acciones_se_registran_al_confirmar_y_el_reintento_no_duplica(almacen, cuenta):
    acciones = [
        AccionPropuesta(
            herramienta="calificar", parametros={"negocio": "Tienda de ropa", "temperatura": "TIBIO"}
        )
    ]
    agente, _, turno = montar(almacen, lambda p: salida("Gracias por contarme", acciones=acciones))
    p = await agente.atender(turno)
    for _ in range(2):
        await agente.cerrar(turno, p, True)
    with almacen.conexion() as conn:
        filas = conn.execute("SELECT herramienta,estado,config_version FROM agente_accion").fetchall()
    assert filas == [{"herramienta": "calificar", "estado": "EJECUTADA", "config_version": "agente-v3"}]


async def test_un_turno_descartado_se_mide_como_descartado(almacen, cuenta):
    agente, _, turno = montar(almacen)
    p = await agente.atender(turno)
    await agente.cerrar(turno, p, False)
    with almacen.conexion() as conn:
        assert conn.execute("SELECT resultado FROM agente_medicion").fetchone()["resultado"] == "DESCARTADO"


async def test_las_burbujas_largas_se_parten_y_no_pasan_de_cinco(almacen, cuenta):
    largo = " ".join(["palabra"] * 300)
    agente, _, turno = montar(almacen, lambda p: salida(largo))
    p = await agente.atender(turno)
    assert 1 <= len(p.burbujas) <= 5 and all(len(b) <= 300 and len(b.split("\n")) <= 3 for b in p.burbujas)


async def test_si_la_medicion_falla_al_cerrar_no_sube_la_excepcion(almacen, cuenta):
    agente, _, turno = montar(almacen)
    p = await agente.atender(turno)

    def falla(*a, **k):
        raise RuntimeError("base caída")

    agente.registro.medir = falla
    await agente.cerrar(turno, p, True)  # no lanza: la medición es solo observación
    await agente.cerrar(turno, p, False)
