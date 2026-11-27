"""G6 y G7 (spec 044, B-12): el diálogo del testimonio en el turno, todo con dobles (sin red ni gasto)."""

# ruff: noqa: F811  (las fixtures de otros módulos de prueba se importan y se reciben por nombre)

import json
from datetime import timedelta

from conftest import entrada
from test_api_envios import api, enviar, solicitud, token  # noqa: F401
from test_audio import nota, ogg_opus, privado  # noqa: F401

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.dominio import testimonio as t
from renaser_conversacion.dominio.agente_salida import AccionPropuesta, SalidaAgente
from renaser_conversacion.dominio.dialogo_testimonio import DialogoDeTestimonio, PropuestaTestimonio
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora
from renaser_conversacion.infraestructura.agente_modelo import ModeloFalso
from renaser_conversacion.infraestructura.medios import CanalMediosFake, MedioDescargado, ProcesadorMedios
from renaser_conversacion.infraestructura.transcripcion import TranscriptorFake
from renaser_conversacion.workers.testimonios import EntregaTestimonios
from renaser_conversacion.workers.turnos import Turnos

RESUMEN = "La clase me ayudó a ordenar mis ventas y por primera vez entiendo cuánto gano."
TELEFONO = "51999999001"


def cita_del_resumen(peticion, palabras=7):
    texto = peticion["resumen"]["texto"]
    return " ".join(texto.split()[:palabras])


def guion_bueno(peticion):
    return SalidaAgente(
        tipo="conversacional",
        burbujas=[f"¡Qué bonito! Me quedo con «{cita_del_resumen(peticion)}»."],
        acciones=[AccionPropuesta(herramienta="proponer_testimonio")],
    )


def guion_inventado(peticion):
    return SalidaAgente(
        tipo="conversacional",
        burbujas=["¡Qué bonito! Dijiste «esto cambió mi vida por completo»."],
        acciones=[AccionPropuesta(herramienta="proponer_testimonio")],
    )


class CrmFalso:
    """El CRM de mentira para el banco de testimonios: anota lo que recibe y puede caerse."""

    cuentas = frozenset()

    def __init__(self):
        self.recibidos, self.caido, self.videos = [], False, []

    def exigir_cuenta(self, cuenta_id):
        return None

    async def registrar(self, cuerpo, clave):
        if self.caido:
            raise ErrorDominio("crm_temporal", "CRM caído", 503, True)
        if clave not in [c for _, c in self.recibidos]:
            self.recibidos.append((cuerpo, clave))
        return "0192f000-0000-7000-8000-000000000001" if cuerpo["tipo"] == "RESUMEN" else None

    async def subir_video(self, testimonio_id, datos, mime, clave, cuenta_id):
        self.videos.append((testimonio_id, len(datos), mime, clave))


def preparar(almacen, cuenta, guion=guion_bueno, con_modelo=True, pide=True, modo="falso"):
    almacen.settings = almacen.settings.model_copy(
        update={"testimonios_modo": modo, "lease_seconds": 60, "agente_timeout_s": 5}
    )
    modelo = ModeloFalso(guion) if con_modelo else None
    crm, canal = CrmFalso(), CanalMediosFake()
    turnos = Turnos(almacen, Coordinador(almacen.settings))
    turnos.testimonios = DialogoDeTestimonio(
        almacen, modelo, canal, crm
    )  # el falso habla como CrmTestimonios
    original = turnos.cola.tomar

    def con_marca(modo="general"):
        turno = original(modo)
        if turno:
            turno["marca"] = {"nombre": "MarcaEj", "testimonios": {"pedir": pide}}
        return turno

    turnos.cola.tomar = con_marca
    return turnos, modelo, crm, canal


async def con_pedido_de_resumen(almacen, cuenta, turnos, api_, token_):
    """La persona ya escribió una vez y el CRM le pidió el resumen (envío con propósito PEDIDO_RESUMEN)."""
    almacen.ingresar([entrada("m0", "hola")])
    assert await turnos.una_vez() is True
    cuerpo = solicitud(cuenta) | {"purpose": "PEDIDO_RESUMEN", "purpose_ref": "evento:2026-11-27"}
    assert enviar(api_, token_, cuerpo).status_code == 202


def responder(almacen, texto, id_="m1"):
    almacen.ingresar([entrada(id_, texto)])


def tocar(almacen, boton, titulo, id_="b1"):
    contenido = {"interactive": {"button_reply": {"id": boton, "title": titulo}}, "type": "interactive"}
    almacen.ingresar(
        [entrada(id_, titulo).model_copy(update={"tipo": "interactive", "contenido": contenido})]
    )


def enviados(almacen):
    with almacen.conexion() as conn:
        return [
            e["contenido"]
            for e in conn.execute(
                """SELECT e.contenido FROM envio e JOIN mensaje m ON m.id=e.mensaje_id
                WHERE e.origen='RESPUESTA' ORDER BY m.secuencia"""
            ).fetchall()
        ]


def pedido(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM testimonio_pedido").fetchone()


def entregas(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM testimonio_entrega ORDER BY creada_en").fetchall()


async def turno(turnos):
    assert await turnos.una_vez() is True


async def test_el_resumen_por_audio_se_guarda_y_el_agente_responde_con_cita_verificada(
    almacen,
    cuenta,
    api,
    token,
    privado,
):
    turnos, modelo, crm, _ = preparar(almacen, cuenta)
    await con_pedido_de_resumen(almacen, cuenta, turnos, api, token)
    almacen.ingresar([nota("a1", "1001")])
    canal = CanalMediosFake({"1001": MedioDescargado(ogg_opus(8), "audio/ogg; codecs=opus")})
    stt = TranscriptorFake(por_defecto=(RESUMEN, 0.95))  # el transcriptor falso: cero gasto
    assert await ProcesadorMedios(almacen, canal, stt, privado).una_vez()
    await turno(turnos)
    fila = pedido(almacen)
    assert (fila["resumen"], fila["resumen_via"], fila["estado"]) == (RESUMEN, "AUDIO", t.PERMISO_PEDIDO)
    *_, respuesta, pregunta = enviados(almacen)
    assert "«La clase me ayudó a ordenar mis»" in respuesta["body"]
    assert [b["id"] for b in pregunta["buttons"]] == [
        "permiso:con_nombre",
        "permiso:anonimo",
        "permiso:no",
    ]
    assert [e["tipo"] for e in entregas(almacen)] == ["RESUMEN"]


async def test_una_cita_inventada_se_reemplaza_por_la_respuesta_fija(almacen, cuenta, api, token):
    turnos, *_ = preparar(almacen, cuenta, guion=guion_inventado)
    await con_pedido_de_resumen(almacen, cuenta, turnos, api, token)
    responder(almacen, RESUMEN)
    await turno(turnos)
    *_, respuesta = enviados(almacen)
    assert respuesta["body"] in {g for g in t.TEXTOS["GRACIAS_RESUMEN"]}
    assert pedido(almacen)["estado"] == t.RESUMEN_RECIBIDO  # sin propuesta fiable no se pide el permiso


async def test_con_el_modelo_apagado_el_resumen_se_guarda_y_sale_la_respuesta_fija(
    almacen,
    cuenta,
    api,
    token,
):
    turnos, *_ = preparar(almacen, cuenta, con_modelo=False)
    await con_pedido_de_resumen(almacen, cuenta, turnos, api, token)
    responder(almacen, RESUMEN)
    await turno(turnos)
    assert enviados(almacen)[-1]["body"] in set(t.TEXTOS["GRACIAS_RESUMEN"])
    assert pedido(almacen)["resumen"] == RESUMEN


async def test_el_texto_que_llega_al_modelo_no_lleva_telefono_ni_dato_delicado(almacen, cuenta, api, token):
    turnos, modelo, *_ = preparar(almacen, cuenta)
    await con_pedido_de_resumen(almacen, cuenta, turnos, api, token)
    responder(almacen, "Gané confianza. Mi celular es 987 654 321 y mi correo ana@ejemplo.com, escríbanme.")
    await turno(turnos)
    enviado = json.dumps(modelo.peticiones[0], ensure_ascii=False)
    assert "987" not in enviado and "ana@ejemplo" not in enviado and TELEFONO not in enviado


async def test_un_tema_delicado_no_sale_hacia_el_modelo(almacen, cuenta, api, token):
    turnos, modelo, *_ = preparar(almacen, cuenta)
    await con_pedido_de_resumen(almacen, cuenta, turnos, api, token)
    responder(almacen, "Me ayudó mucho porque tenía depresión y ya no me siento tan mal.")
    await turno(turnos)
    assert modelo.peticiones == []
    assert enviados(almacen)[-1]["body"] in set(t.TEXTOS["GRACIAS_RESUMEN"])


async def test_si_con_mi_nombre_otorga_el_permiso_con_evidencia_y_pide_las_tres_preguntas(
    almacen,
    cuenta,
    api,
    token,
):
    turnos, *_ = preparar(almacen, cuenta)
    await con_pedido_de_resumen(almacen, cuenta, turnos, api, token)
    responder(almacen, RESUMEN)
    await turno(turnos)
    responder(almacen, "sí, con mi nombre", "m2")
    await turno(turnos)
    fila = pedido(almacen)
    assert (fila["estado"], fila["permiso"]) == (t.VIDEO_PEDIDO, "CON_NOMBRE")
    evidencia = fila["permiso_evidencia"]
    assert evidencia["texto"] == "sí, con mi nombre" and evidencia["version_pregunta"] == "permiso-v1"
    assert evidencia["forma"] == "texto" and evidencia["hora"]
    ultimo = enviados(almacen)[-1]["body"]
    assert all(pregunta in ultimo for pregunta in t.PREGUNTAS_VIDEO)
    assert [e["tipo"] for e in entregas(almacen)] == ["RESUMEN", "PERMISO"]


async def test_un_si_a_secas_repregunta_con_botones_y_no_otorga(almacen, cuenta, api, token):
    turnos, *_ = preparar(almacen, cuenta)
    await con_pedido_de_resumen(almacen, cuenta, turnos, api, token)
    responder(almacen, RESUMEN)
    await turno(turnos)
    responder(almacen, "sí", "m2")
    await turno(turnos)
    assert pedido(almacen)["permiso"] is None and pedido(almacen)["estado"] == t.PERMISO_PEDIDO
    assert [b["id"] for b in enviados(almacen)[-1]["buttons"]][0] == "permiso:con_nombre"


async def test_el_boton_anonimo_otorga_sin_nombre_y_no_se_vuelve_a_pedir_el_permiso(
    almacen,
    cuenta,
    api,
    token,
):
    turnos, *_ = preparar(almacen, cuenta)
    await con_pedido_de_resumen(almacen, cuenta, turnos, api, token)
    responder(almacen, RESUMEN)
    await turno(turnos)
    tocar(almacen, "permiso:anonimo", "Sí, anónimo")
    await turno(turnos)
    assert (pedido(almacen)["permiso"], pedido(almacen)["estado"]) == ("ANONIMO", t.VIDEO_PEDIDO)
    assert entregas(almacen)[-1]["carga"]["nombre_publico"] is None


async def test_sin_permiso_se_agradece_y_nada_mas_y_revocar_lo_cierra(almacen, cuenta, api, token):
    turnos, *_ = preparar(almacen, cuenta)
    await con_pedido_de_resumen(almacen, cuenta, turnos, api, token)
    responder(almacen, RESUMEN)
    await turno(turnos)
    responder(almacen, "no, gracias", "m2")
    await turno(turnos)
    assert pedido(almacen)["estado"] == t.SIN_PERMISO
    responder(almacen, "quiero que borren mi testimonio", "m3")
    await turno(turnos)
    assert pedido(almacen)["estado"] == t.REVOCADO
    assert [e["tipo"] for e in entregas(almacen)] == ["RESUMEN", "PERMISO", "REVOCACION"]


async def test_sin_pedir_de_la_marca_el_turno_es_el_de_siempre(almacen, cuenta, api, token):
    turnos, modelo, *_ = preparar(almacen, cuenta, pide=False)
    await con_pedido_de_resumen(almacen, cuenta, turnos, api, token)
    responder(almacen, RESUMEN)
    await turno(turnos)
    assert pedido(almacen) is None and modelo.peticiones == []


async def test_con_el_modo_apagado_no_se_abre_nada(almacen, cuenta, api, token):
    turnos, modelo, *_ = preparar(almacen, cuenta, modo="apagado")
    await con_pedido_de_resumen(almacen, cuenta, turnos, api, token)
    responder(almacen, RESUMEN)
    await turno(turnos)
    assert pedido(almacen) is None and entregas(almacen) == []


async def test_un_mensaje_cualquiera_sin_pedido_abierto_no_toca_el_dialogo(almacen, cuenta):
    turnos, modelo, *_ = preparar(almacen, cuenta)
    responder(almacen, "hola, ¿a qué hora es el taller?")
    await turno(turnos)
    assert pedido(almacen) is None and modelo.peticiones == []


async def test_la_entrega_al_crm_se_reintenta_en_orden_y_sin_duplicar(almacen, cuenta, api, token):
    turnos, _, crm, _ = preparar(almacen, cuenta)
    await con_pedido_de_resumen(almacen, cuenta, turnos, api, token)
    responder(almacen, RESUMEN)
    await turno(turnos)
    responder(almacen, "sí, con mi nombre", "m2")
    await turno(turnos)
    reloj = ahora
    worker = EntregaTestimonios(almacen, crm, reloj=lambda: reloj() + timedelta(seconds=1))
    crm.caido = True
    assert await worker.una_vez() is True  # el CRM cae: queda pendiente, con un intento
    assert crm.recibidos == [] and [e["entrega"] for e in entregas(almacen)] == ["PENDIENTE", "PENDIENTE"]
    with almacen.conexion() as conn:
        conn.execute("UPDATE testimonio_entrega SET siguiente_en=now()-interval '1 hour'")
    crm.caido = False
    while await worker.una_vez():
        with almacen.conexion() as conn:
            conn.execute(
                "UPDATE testimonio_entrega SET siguiente_en=now()-interval '1 hour' WHERE entrega='PENDIENTE'"
            )
    assert [c["tipo"] for c, _ in crm.recibidos] == ["RESUMEN", "PERMISO"]  # en orden, una vez cada una
    assert {e["entrega"] for e in entregas(almacen)} == {"ENVIADA"}
    assert pedido(almacen)["crm_id"] is not None
    assert await worker.una_vez() is False


def test_la_propuesta_del_dialogo_es_una_propuesta_normal_del_turno():
    p = PropuestaTestimonio(respuesta="hola", burbujas=["hola"])
    assert p.derivar is False and p.burbujas == ["hola"]


async def test_con_mi_nombre_usa_el_nombre_del_perfil_si_la_persona_no_dio_otro(almacen, cuenta, api, token):
    """Sin un nombre dicho al bot, «con mi nombre» no puede perderse: el CRM rechaza el permiso sin nombre."""
    turnos, *_ = preparar(almacen, cuenta)
    almacen.ingresar([entrada("m0", "hola").model_copy(update={"nombre_perfil": "Ana Perfil"})])
    assert await turnos.una_vez() is True
    cuerpo = solicitud(cuenta) | {"purpose": "PEDIDO_RESUMEN", "purpose_ref": "evento:2026-11-27"}
    assert enviar(api, token, cuerpo).status_code == 202
    responder(almacen, RESUMEN)
    await turno(turnos)
    tocar(almacen, "permiso:con_nombre", "Sí, con mi nombre")
    await turno(turnos)
    assert entregas(almacen)[-1]["carga"]["nombre_publico"] == "Ana Perfil"
