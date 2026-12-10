"""Ramas del paso de postulantes sin base (specs 007 y 014): el estado del número se inyecta, EX está al
otro lado de httpx.MockTransport y la IA es un doble que devuelve la acción elegida."""

from datetime import timedelta

import httpx
import pytest
from postulantes_util import TELEFONO, EXHttp, contexto_json, listado_json, novedad, resumen_json, vinculo_ok

from renaser_conversacion.agentes.coordinador import INSTRUCCIONES_POSTULANTES_VERSION
from renaser_conversacion.dominio import menu, postulantes
from renaser_conversacion.dominio import postulantes_chat as chat
from renaser_conversacion.dominio.modelos import SalidaPostulante, ahora
from renaser_conversacion.dominio.presupuesto import SIN_PROVEEDOR
from renaser_conversacion.workers.postulantes import PasoPostulantes

REF = "pw_" + "a" * 32
OTRA = "pw_" + "b" * 32


class IA:
    """La IA de postulantes: devuelve la salida dada (None = no disponible) y guarda lo que recibió."""

    nombre = "ia-postulantes-prueba"

    def __init__(self, salida: SalidaPostulante | None = None):
        self.salida, self.contextos = salida, []

    async def responder_medido(self, contexto, *, ambito=None, referencia=None, postulantes=False):
        assert postulantes
        self.contextos.append(contexto)
        return self.salida, SIN_PROVEEDOR


class Paso(PasoPostulantes):
    def __init__(self, ex, ia=None, version=1, **estado):
        super().__init__(None, ex, ia, version)
        self.estado = {
            "telefono": TELEFONO,
            "campana": False,
            "esperas": [],
            "activos": [],
            "terminado": False,
            "resultados": [],
        } | estado
        self.lecturas = 0
        self.cuenta_ex = True
        self.guardadas = []

    def _estado(self, turno):
        self.lecturas += 1
        return self.estado

    def _es_cuenta_ex(self, turno):
        return self.cuenta_ex

    def _guardar_esperas(self, esperas):
        self.guardadas.extend(esperas)
        self.estado = self.estado | {
            "esperas": [*self.estado["esperas"], *(e.postulacionRef for e in esperas)]
        }


def entrada(n: int, tipo="text", texto=None, opcion=None) -> dict:
    contenido = {"text": {"body": texto}} if tipo == "text" else {}
    if opcion:
        contenido = {"interactive": {"type": "list_reply", "list_reply": {"id": opcion, "title": "x"}}}
    return {
        "id": n,
        "tipo": tipo,
        "texto": texto if texto is not None else f"texto {n}",
        "contenido": contenido,
        "provider_message_id": f"wamid.{n}",
        "occurred_at": ahora(),
    }


def turno(*entradas, modo=False, contexto=None, faqs=()) -> dict:
    return {
        "id": "conv",
        "ambito": "renaser-demo",
        "ultima_entrada_secuencia": 1,
        "worker_token": "t",
        "entradas": list(entradas) or [entrada(0)],
        "historial": [],
        "publicaciones": [],
        "faqs_postulantes": list(faqs),
        "flujo_normal_desde": ahora() - timedelta(minutes=5) if modo else None,
        "contexto_postulante": contexto,
    }


def texto(t: str, **opciones) -> dict:
    return turno(entrada(0, texto=t), **opciones)


def lista(opcion: str, **opciones) -> dict:
    return turno(entrada(0, "interactive", opcion=f"postulante:{opcion}"), **opciones)


def boton(id_boton: str = "menu:inscribir", **opciones) -> dict:
    general = entrada(0, "interactive")
    general["contenido"] = {"interactive": {"type": "button_reply", "button_reply": {"id": id_boton}}}
    return turno(general, **opciones)


# ------------------------------------------------------------------ quién es postulante


@pytest.mark.asyncio
async def test_sin_espera_ni_vinculo_no_actua_y_solo_busca_un_anuncio_perdido():
    ex, ia = EXHttp(), IA()
    for t in (texto("hola"), lista("proceso"), boton(), texto("¿cómo va mi postulación?", modo=True)):
        assert await Paso(ex.cliente(), ia).atender(t) is None
    # Los dos textos preguntan a EX por un anuncio que no llegó; la lista y el botón, no.
    assert ex.peticiones == [] and len(ex.anuncios) == 2 and ia.contextos == []


def espera_json(ref: str) -> dict:
    return {
        "telefono": TELEFONO,
        "postulacionRef": ref,
        "caducaEn": (ahora() + timedelta(hours=20)).isoformat(),
        "consentimiento": {
            "tipo": "WHATSAPP",
            "version": "v1",
            "texto": "Acepto que me escriban por WhatsApp",
            "aceptadoEn": ahora().isoformat(),
        },
    }


@pytest.mark.asyncio
async def test_un_anuncio_que_no_llego_se_recoge_y_vincula_antes_de_contestar():
    ex = (
        EXHttp()
        .responder("/anuncios", httpx.Response(200, json={"esperas": [espera_json("post-A")]}))
        .responder("/vinculos", vinculo_ok("post-A", nombre="Luis"))
    )
    paso = Paso(ex.cliente(), IA())
    propuesta, efectos = await paso.atender(texto("Hola, quiero saber cómo va mi postulación"))
    assert len(ex.anuncios) == 1 and ex.rutas() == ["/vinculos"]
    assert [e.postulacionRef for e in paso.guardadas] == ["post-A"]
    assert propuesta.respuesta.startswith("¡Hola, Luis! 👋 Ya estamos conectados.")
    assert not propuesta.derivar
    assert efectos.vinculo.postulaciones == ("post-A",) and efectos.vinculo.marcar


@pytest.mark.asyncio
async def test_sin_anuncio_no_vuelve_a_preguntar_a_ex_por_un_rato():
    ex = EXHttp()
    paso = Paso(ex.cliente(), IA())
    assert await paso.atender(texto("Hola")) is None
    assert await paso.atender(texto("quiero inscribirme")) is None
    assert len(ex.anuncios) == 1 and ex.peticiones == []


@pytest.mark.asyncio
async def test_ex_caido_al_recoger_sigue_el_flujo_general_y_espera_antes_de_reintentar():
    ex = EXHttp().responder("/anuncios", httpx.ConnectError("caído"))
    paso = Paso(ex.cliente(), IA())
    assert await paso.atender(texto("Hola")) is None
    assert await paso.atender(texto("Hola")) is None
    assert len(ex.anuncios) == 1 and paso.guardadas == []


@pytest.mark.asyncio
async def test_un_vinculado_que_pulso_el_boton_para_otra_vacante_la_vincula_aunque_el_anuncio_no_llegara():
    ex = (
        EXHttp()
        .responder("/anuncios", httpx.Response(200, json={"esperas": [espera_json("post-B")]}))
        .responder("/vinculos", vinculo_ok("post-A", "post-B", nombre="Ana"))
    )
    paso = Paso(ex.cliente(), IA(), activos=["post-A"])
    propuesta, efectos = await paso.atender(texto("Hola"))
    assert len(ex.anuncios) == 1 and ex.rutas() == ["/vinculos"]
    assert efectos.vinculo.postulaciones == ("post-A", "post-B")


@pytest.mark.asyncio
async def test_un_ex_sin_la_ruta_de_anuncios_no_se_consulta_en_cada_mensaje():
    ex = EXHttp().responder("/anuncios", httpx.Response(404, json={"detail": "Not Found"}))
    paso = Paso(ex.cliente(), IA())
    assert await paso.atender(texto("Hola")) is None
    assert await paso.atender(texto("Hola otra vez")) is None
    assert len(ex.anuncios) == 1


@pytest.mark.asyncio
async def test_otra_cuenta_no_recoge_anuncios():
    ex = EXHttp()
    paso = Paso(ex.cliente(), IA())
    paso.cuenta_ex = False
    assert await paso.atender(texto("Hola")) is None
    assert ex.peticiones == [] and ex.anuncios == []


@pytest.mark.asyncio
async def test_una_respuesta_de_anuncios_fuera_de_contrato_no_guarda_nada():
    ex = EXHttp().responder("/anuncios", httpx.Response(200, json={"esperas": [{"telefono": "x"}]}))
    paso = Paso(ex.cliente(), IA())
    assert await paso.atender(texto("Hola")) is None
    assert paso.guardadas == []


@pytest.mark.asyncio
async def test_con_espera_vincula_con_bienvenida_y_lista():
    ex = EXHttp().responder("/vinculos", vinculo_ok("post-A", "post-B", "post-A", nombre="Ana"))
    propuesta, efectos = await Paso(ex.cliente(), esperas=["post-B"], activos=["post-A"]).atender(
        turno(entrada(0), entrada(1))
    )
    assert propuesta.respuesta.startswith("¡Hola, Ana! 👋 Ya estamos conectados.\n\n📌 *Vacante post-A*\n")
    assert propuesta.contenido.button_text == "Ver opciones" and len(propuesta.contenido.rows) == 7
    assert not propuesta.datos and not propuesta.derivar
    assert efectos.vinculo == postulantes.EfectosVinculo(
        telefono=TELEFONO, wamid="wamid.0", postulaciones=("post-A", "post-B"), marcar=True
    )
    [(_, cuerpo)] = ex.peticiones
    assert (cuerpo["wamid"], cuerpo["texto"]) == ("wamid.0", "texto 0")


@pytest.mark.asyncio
async def test_rechazo_de_ex_contesta_su_texto_sin_lista():
    ex = EXHttp().responder(
        "/vinculos", httpx.Response(409, json={"codigo": "BETA_APAGADA", "texto": "Pronto."})
    )
    propuesta, efectos = await Paso(ex.cliente(), esperas=["post-A"]).atender(turno())
    assert propuesta.respuesta == "Pronto." and not hasattr(propuesta, "contenido")
    assert efectos.vinculo == postulantes.EfectosVinculo(telefono=TELEFONO, wamid="wamid.0")


@pytest.mark.asyncio
async def test_ex_caido_al_vincular_conserva_la_espera_y_ofrece_la_lista():
    ex = EXHttp().responder("/vinculos", httpx.ConnectError("sin red"))
    propuesta, efectos = await Paso(ex.cliente(), esperas=["post-A"]).atender(turno())
    assert propuesta.respuesta == chat.cuerpo_sin_ex() and len(propuesta.contenido.rows) == 7
    assert efectos.vinculo is None


@pytest.mark.asyncio
async def test_peticion_fuera_de_contrato_no_tumba_el_turno():
    ex = EXHttp()
    largo = turno()
    largo["entradas"][0]["provider_message_id"] = "w" * 300
    propuesta, efectos = await Paso(ex.cliente(), esperas=["post-A"]).atender(largo)
    assert propuesta.respuesta == chat.cuerpo_sin_ex() and efectos.vinculo is None and ex.peticiones == []


# ------------------------------------------------------------------ novedades, saludo y sin procesos


@pytest.mark.asyncio
async def test_hola_recibe_novedades_con_formato_y_lista_sin_llamar_al_modelo():
    ex = EXHttp().responder(
        "/novedades",
        httpx.Response(200, json={"novedades": [novedad(), novedad("Analista", "Prueba lista.")]}),
    )
    ia = IA(SalidaPostulante(accion="PERSONA"))
    atencion = await Paso(ex.cliente(), ia, activos=[REF]).atender(texto("hola"))
    assert atencion.propuesta.respuesta == (
        "*Tu proceso en RENASER* 💼\n\n📌 *Asistente Contable*\nEstamos calificando tus respuestas. Suele "
        "tardar poco.\n\n📌 *Analista*\nPrueba lista.\n\nElige una opción en «Ver opciones» 👇"
    )
    assert len(atencion.propuesta.contenido.rows) == 7 and ia.contextos == []
    assert atencion.modelo == postulantes.MODELO and atencion.efectos.flujo_normal is None


@pytest.mark.asyncio
async def test_novedades_vacias_o_ex_caido():
    ex = EXHttp().responder("/novedades", httpx.Response(200, json={"novedades": []}), httpx.Response(503))
    paso = Paso(ex.cliente(), activos=[REF])
    vacio = await paso.atender(texto("hola"))
    assert vacio.propuesta.respuesta == postulantes.SIN_PROCESOS
    assert [b.id for b in vacio.propuesta.contenido.buttons] == [b.id for b in menu.BOTONES]
    assert vacio.efectos.flujo_normal is True and vacio.modelo == postulantes.MODELO
    caido = await paso.atender(texto("hola"))
    assert caido.propuesta.respuesta == chat.cuerpo_sin_ex() and caido.efectos.flujo_normal is None


@pytest.mark.asyncio
async def test_proceso_terminado_contesta_sin_procesos_con_el_menu_general_sin_llamar():
    ex = EXHttp()
    atencion = await Paso(ex.cliente(), terminado=True).atender(texto("hola"))
    assert atencion.propuesta.respuesta == postulantes.SIN_PROCESOS and ex.peticiones == []
    assert atencion.efectos.flujo_normal is True and atencion.efectos.contexto is None


@pytest.mark.asyncio
async def test_sin_procesos_explica_antes_el_resultado_consultable():
    resultado = {
        "ref": REF,
        "vacante": "Analista",
        "tipo": "NO_CONTINUA",
        "fecha": ahora(),
        "explicacion": None,
    }
    atencion = await Paso(EXHttp().cliente(), terminado=True, resultados=[resultado]).atender(texto("hola"))
    cuerpo = atencion.propuesta.respuesta
    assert cuerpo.index("Gracias por tu interés en *Analista*") < cuerpo.index(postulantes.SIN_PROCESOS)
    assert chat.fecha(resultado["fecha"]) in cuerpo


# ------------------------------------------------------------------ la lista


@pytest.mark.asyncio
async def test_cada_fila_de_la_lista_sin_ia():
    ex = EXHttp()
    ia = IA(SalidaPostulante(accion="OTRO"))

    async def fila(opcion, **estado):
        return await Paso(ex.cliente(), ia, activos=[REF], **estado).atender(lista(opcion))

    proceso = await fila("proceso")
    assert proceso.propuesta.respuesta.startswith("*Tu proceso en RENASER* 💼")
    persona = await fila("persona")
    assert persona.propuesta.derivar and persona.propuesta.motivo == "postulante_pide_persona"
    assert persona.propuesta.respuesta == menu.PERSONA and persona.efectos.flujo_normal is None
    eventos = await fila("eventos")
    assert eventos.propuesta.respuesta == menu._eventos_o_captacion(turno(), "x").respuesta
    assert eventos.efectos.flujo_normal is True
    dudas = await fila("dudas")
    assert dudas.propuesta.respuesta == chat.SIN_DUDAS
    for opcion in ("vacante", "etapas", "ingresar"):
        # Con el contrato v1 la información adicional no está: se dice y se ofrece el portal o una persona.
        sin_v2 = await fila(opcion)
        assert sin_v2.propuesta.respuesta == chat.SIN_V2
        assert [b.id for b in sin_v2.propuesta.contenido.buttons] == [
            "postulante:proceso",
            "postulante:persona",
        ]
    assert ia.contextos == [] and [r for r, _ in ex.peticiones] == ["/novedades"]


@pytest.mark.asyncio
async def test_una_fila_de_un_menu_anterior_saca_del_modo_y_eventos_vuelve_a_entrar():
    ex = EXHttp()
    proceso = await Paso(ex.cliente(), activos=[REF]).atender(lista("proceso", modo=True))
    assert (
        proceso.propuesta.respuesta.startswith("*Tu proceso en RENASER*")
        and proceso.efectos.flujo_normal is False
    )
    eventos = await Paso(ex.cliente(), activos=[REF]).atender(lista("eventos", modo=True))
    assert eventos.efectos.flujo_normal is True


# ------------------------------------------------------------------ salir al flujo normal y volver


@pytest.mark.asyncio
@pytest.mark.parametrize("t", [boton(), boton("paso:1"), boton("grupo:lima")])
async def test_un_boton_general_sigue_el_flujo_de_siempre_y_entra_en_el_modo(t):
    ex = EXHttp()
    atencion = await Paso(ex.cliente(), activos=[REF]).atender(t)
    assert atencion.propuesta is None and atencion.efectos.flujo_normal is True and ex.peticiones == []


@pytest.mark.asyncio
async def test_enlace_de_campana_no_contesta_y_entra_en_el_modo():
    ex = EXHttp()
    atencion = await Paso(ex.cliente(), campana=True, activos=[REF]).atender(texto("Hola (c:abc)"))
    assert atencion.propuesta is None and atencion.efectos.flujo_normal is True
    assert await Paso(ex.cliente(), campana=True, esperas=["post-A"]).atender(texto("Hola")) is None
    assert ex.peticiones == []


@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("t", "cuerpo"),
    [
        ("MENÚ", menu.BIENVENIDA),
        ("Hola, menú por favor", menu.BIENVENIDA),
        ("quiero ver los eventos", menu.SIN_EVENTOS),
    ],
)
async def test_texto_de_salida_sin_ia(t, cuerpo):
    ia = IA(SalidaPostulante(accion="OTRO"))
    atencion = await Paso(EXHttp().cliente(), ia, activos=[REF]).atender(texto(t))
    assert atencion.propuesta.respuesta == cuerpo and atencion.efectos.flujo_normal is True
    assert atencion.efectos.contexto is None and ia.contextos == []


@pytest.mark.asyncio
async def test_en_el_modo_el_paso_no_contesta_salvo_una_peticion_explicita():
    ex = EXHttp()
    ia = IA(SalidaPostulante(accion="PROCESO"))
    paso = Paso(ex.cliente(), ia, activos=[REF])
    for t in ("Rosa Pérez", "sí", "menú", "Taller postulación 2026", "1"):
        assert await paso.atender(texto(t, modo=True)) is None
    vuelta = await paso.atender(texto("¿Cómo va mi postulación?", modo=True))
    assert (
        vuelta.propuesta.respuesta.startswith("*Tu proceso en RENASER*")
        and vuelta.efectos.flujo_normal is False
    )
    assert len(ia.contextos) == 1


@pytest.mark.asyncio
async def test_una_espera_nueva_en_el_modo_no_se_consume_con_el_tramite_de_eventos():
    ex = EXHttp().responder("/vinculos", vinculo_ok(REF, OTRA, nombre="Ana"))
    paso = Paso(ex.cliente(), activos=[REF], esperas=[OTRA])
    assert await paso.atender(texto("Rosa Pérez", modo=True)) is None and ex.peticiones == []
    vuelta = await paso.atender(texto("mi postulación", modo=True))
    assert vuelta.propuesta.respuesta.startswith("¡Hola, Ana! 👋") and vuelta.efectos.vinculo.marcar
    assert vuelta.efectos.flujo_normal is False


# ------------------------------------------------------------------ la IA de postulantes


@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("salida", "esperado"),
    [
        (SalidaPostulante(accion="PERSONA"), menu.PERSONA),
        (SalidaPostulante(accion="CORTESIA"), chat.CORTESIA),
        (SalidaPostulante(accion="BAJA"), chat.BAJA),
        (SalidaPostulante(accion="OTRO"), chat.NO_TE_ENTENDI),
        (SalidaPostulante(accion="EVENTOS"), menu.SIN_EVENTOS),
        (SalidaPostulante(accion="VACANTE", temas=["horario"]), chat.SIN_V2),
        (SalidaPostulante(accion="RESULTADO"), chat.SIN_V2_RESULTADO),
    ],
)
async def test_cada_accion_de_la_ia_con_su_texto_y_registrada_con_su_version(salida, esperado):
    ia = IA(salida)
    atencion = await Paso(EXHttp().cliente(), ia, activos=[REF]).atender(
        texto("algo que solo la IA entiende")
    )
    assert atencion.propuesta.respuesta == esperado and not atencion.propuesta.datos
    assert atencion.modelo == ia.nombre and atencion.config_version == INSTRUCCIONES_POSTULANTES_VERSION
    assert atencion.propuesta.derivar is (salida.accion == "PERSONA")
    assert atencion.efectos.flujo_normal is (True if salida.accion == "EVENTOS" else None)


@pytest.mark.asyncio
async def test_la_ia_recibe_solo_las_faq_para_postulantes_y_duda_responde_la_aprobada():
    faq = {
        "id": "faq-1",
        "contenido": {"publico": "POSTULANTES", "palabras": ["tarda"], "respuesta": "Unas dos semanas."},
    }
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=["faq-1"]))
    atencion = await Paso(EXHttp().cliente(), ia, activos=[REF]).atender(
        texto("en cuánto tiempo me responden", faqs=[faq])
    )
    assert atencion.propuesta.respuesta == "Unas dos semanas.\n\nElige una opción en «Ver opciones» 👇"
    assert atencion.propuesta.fuentes == ["faq-1"] and ia.contextos[0]["faqs"] == [faq]


@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("t", "respuesta"),
    [("hablar con alguien", menu.PERSONA), ("me pasas con un asesor", menu.PERSONA)],
)
async def test_sin_ia_el_respaldo_por_palabras_queda_con_su_motivo(t, respuesta):
    atencion = await Paso(EXHttp().cliente(), IA(None), activos=[REF]).atender(texto(t))
    assert atencion.propuesta.respuesta == respuesta and atencion.propuesta.motivo == "ia_no_disponible"
    assert atencion.propuesta.derivar


@pytest.mark.asyncio
async def test_sin_ia_como_voy_recibe_sus_novedades():
    ex = EXHttp()
    atencion = await Paso(ex.cliente(), IA(None), activos=[REF]).atender(texto("¿cómo voy?"))
    assert atencion.propuesta.respuesta.startswith("*Tu proceso en RENASER*")
    assert atencion.propuesta.motivo == "ia_no_disponible" and [r for r, _ in ex.peticiones] == ["/novedades"]
    sin_coordinador = await Paso(ex.cliente(), None, activos=[REF]).atender(texto("¿cómo voy?"))
    assert sin_coordinador.propuesta.motivo == "ia_no_disponible"


# ------------------------------------------------------------------ contrato v2


def ex_v2(*detalles, listado=None) -> EXHttp:
    ex = EXHttp()
    ex.responder("/contexto", *([httpx.Response(200, json=listado)] if listado else []))
    ex.responder(
        "/contexto", *[d if isinstance(d, httpx.Response) else httpx.Response(200, json=d) for d in detalles]
    )
    return ex


@pytest.mark.asyncio
async def test_v1_no_llama_nunca_al_contrato_v2():
    ex = EXHttp()
    for t in (lista("vacante"), lista("etapas"), lista("ingresar"), texto("¿qué horario tiene?")):
        await Paso(
            ex.cliente(), IA(SalidaPostulante(accion="VACANTE", temas=["horario"])), activos=[REF]
        ).atender(t)
    assert "/contexto" not in [r for r, _ in ex.peticiones]


@pytest.mark.asyncio
async def test_v2_horario_de_su_vacante_sin_la_lista_de_novedades():
    listado = listado_json(resumen_json(REF, "Asistente Contable"))
    ex = ex_v2(contexto_json(REF, "fx-mismo-titulo-1"), listado=listado)
    ia = IA(SalidaPostulante(accion="VACANTE", temas=["horario"]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿qué horario tiene?")
    )
    assert (
        atencion.propuesta.respuesta
        == "*Asistente Contable* 💼\n\n🕘 *Horario*\nLunes a viernes, de 9:00 a 18:00."
    )
    assert "Tu proceso en RENASER" not in atencion.propuesta.respuesta
    assert ia.contextos[0]["postulaciones"] == [
        {
            "ref": REF,
            "vacante": "Asistente Contable",
            "distintivo": None,
            "situacion": "ACTIVA",
            "resultado": None,
        }
    ]
    assert atencion.efectos.contexto["seleccion"] == REF and atencion.propuesta.fuentes[0].startswith(
        f"ex:{REF}:r"
    )
    assert [cuerpo.get("postulacionRef") for r, cuerpo in ex.peticiones] == [None, REF]


@pytest.mark.asyncio
async def test_v2_varias_postulaciones_pide_elegir_y_responde_lo_pendiente():
    listado = listado_json(
        resumen_json(REF, "Asistente Contable", "San Isidro · Turno mañana"),
        resumen_json(OTRA, "Asistente Contable", "Miraflores · Turno tarde"),
    )
    ia = IA(SalidaPostulante(accion="ETAPA", temas=["etapa", "accion"]))
    paso = Paso(ex_v2(listado=listado).cliente(version=2), ia, version=2, activos=[REF, OTRA])
    pregunta = await paso.atender(texto("¿en qué etapa voy?"))
    assert pregunta.propuesta.respuesta == chat.ACLARAR
    assert [f.id for f in pregunta.propuesta.contenido.rows] == [
        f"postulante:sel:{REF}",
        f"postulante:sel:{OTRA}",
    ]
    contexto = pregunta.efectos.contexto
    assert (
        contexto["pendiente"] == {"accion": "ETAPA", "temas": ["etapa", "accion"]}
        and "seleccion" not in contexto
    )
    # Elige la segunda: se responde lo que había preguntado, con los datos de esa postulación.
    ex = ex_v2(contexto_json(OTRA, "fx-mismo-titulo-2"))
    elegida = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF, OTRA]).atender(
        lista(f"sel:{OTRA}", contexto=contexto)
    )
    assert "Estás en *Evaluación inicial*." in elegida.propuesta.respuesta
    assert elegida.efectos.contexto["seleccion"] == OTRA and "pendiente" not in elegida.efectos.contexto
    # «¿Y el horario?» mantiene esa postulación como contexto, sin preguntar otra vez.
    ex = ex_v2(contexto_json(OTRA, "fx-mismo-titulo-2"), listado=listado)
    horario = await Paso(
        ex.cliente(version=2),
        IA(SalidaPostulante(accion="VACANTE", temas=["horario"])),
        version=2,
        activos=[REF, OTRA],
    ).atender(texto("¿y el horario?", contexto=elegida.efectos.contexto))
    assert "Lunes a sábado, de 14:00 a 22:00." in horario.propuesta.respuesta
    assert [cuerpo.get("postulacionRef") for _, cuerpo in ex.peticiones] == [None, OTRA]
    # Salir al menú general borra la selección.
    salida = await Paso(EXHttp().cliente(version=2), version=2, activos=[REF, OTRA]).atender(
        texto("menú", contexto=horario.efectos.contexto)
    )
    assert salida.efectos.flujo_normal is True


@pytest.mark.asyncio
async def test_v2_una_opcion_ajena_o_sin_acceso_no_muestra_nada():
    ex = ex_v2(httpx.Response(404, json={"codigo": "SIN_ACCESO", "texto": "No."}))
    atencion = await Paso(ex.cliente(version=2), version=2, activos=[REF]).atender(
        lista(
            "sel:pw_ajena",
            contexto={"seleccion": REF, "pendiente": {"accion": "VACANTE", "temas": ["horario"]}},
        )
    )
    assert atencion.propuesta.respuesta == chat.SIN_ACCESO and len(atencion.propuesta.contenido.rows) == 7
    assert atencion.efectos.contexto == {}


@pytest.mark.asyncio
async def test_v2_respuesta_fuera_de_contrato_no_muestra_ninguno_de_sus_datos():
    malo = contexto_json(
        REF, "fx-mismo-titulo-1", vacante__ficha__remuneracion={"estado": "NO_PUBLICADO", "texto": "S/ 9 999"}
    )
    ex = ex_v2(malo)
    atencion = await Paso(ex.cliente(version=2), version=2, activos=[REF]).atender(
        lista("vacante", contexto={"seleccion": REF})
    )
    assert atencion.propuesta.respuesta == chat.EX_NO_CONFIRMA and "9 999" not in atencion.propuesta.respuesta
    assert atencion.propuesta.motivo == "postulantes:ex_protocolo_invalido"


@pytest.mark.asyncio
async def test_v2_ex_caido_mantiene_las_opciones_y_no_inventa_un_descarte():
    ex = EXHttp().responder("/contexto", httpx.Response(503), httpx.Response(503))
    paso = Paso(ex.cliente(version=2), IA(SalidaPostulante(accion="RESULTADO")), version=2, activos=[REF])
    atencion = await paso.atender(texto("¿me descartaron?"))
    assert atencion.propuesta.respuesta == chat.EX_NO_CONFIRMA
    assert [b.id for b in atencion.propuesta.contenido.buttons] == [
        "postulante:proceso",
        "postulante:persona",
    ]
    proceso = await Paso(
        EXHttp().responder("/contexto", httpx.Response(503)).cliente(version=2), version=2, activos=[REF]
    ).atender(lista("proceso"))
    assert proceso.propuesta.respuesta == chat.cuerpo_sin_ex()


@pytest.mark.asyncio
async def test_v2_ver_mas_continua_la_ficha_de_la_misma_postulacion():
    ex = ex_v2(contexto_json(REF, "fx-ficha-larga"))
    primera = await Paso(ex.cliente(version=2), version=2, activos=[REF]).atender(
        lista("vacante", contexto={"seleccion": REF})
    )
    assert primera.propuesta.contenido.buttons[0].id == "postulante:mas"
    continuacion = primera.efectos.contexto["continuacion"]
    assert continuacion["ref"] == REF and continuacion["desde"] > 0
    ex = ex_v2(contexto_json(REF, "fx-ficha-larga"))
    segunda = await Paso(ex.cliente(version=2), version=2, activos=[REF]).atender(
        lista("mas", contexto=primera.efectos.contexto)
    )
    assert (
        "más información" in segunda.propuesta.respuesta
        and segunda.propuesta.respuesta != primera.propuesta.respuesta
    )
    assert [cuerpo.get("postulacionRef") for _, cuerpo in ex.peticiones] == [REF]
    sin_pendiente = await Paso(EXHttp().cliente(), version=1, activos=[REF]).atender(lista("mas"))
    assert sin_pendiente.propuesta.respuesta.startswith("*Tu proceso en RENASER*")


@pytest.mark.asyncio
async def test_v2_ver_como_ingresar_con_la_prueba_habilitada_solo_consulta():
    ex = ex_v2(contexto_json(REF, "fx-mismo-titulo-1"))
    atencion = await Paso(ex.cliente(version=2), version=2, activos=[REF]).atender(
        lista("ingresar", contexto={"seleccion": REF})
    )
    assert atencion.propuesta.respuesta.startswith("*Cómo ingresar a tu prueba* 🔐\n\n👉 https://")
    assert [r for r, _ in ex.peticiones] == ["/contexto"]


@pytest.mark.asyncio
async def test_v2_mi_proceso_sin_activas_explica_el_resultado_y_ofrece_el_menu_general():
    listado = listado_json(resumen_json(REF, "Analista", situacion="FINAL", resultado="NO_CONTINUA"))
    atencion = await Paso(ex_v2(listado=listado).cliente(version=2), version=2, terminado=True).atender(
        lista("proceso")
    )
    cuerpo = atencion.propuesta.respuesta
    assert "📌 *Analista*\nEn esta ocasión tu postulación no continuará" in cuerpo
    assert cuerpo.endswith(postulantes.SIN_PROCESOS) and atencion.efectos.flujo_normal is True
    assert [b.id for b in atencion.propuesta.contenido.buttons] == [b.id for b in menu.BOTONES]


# ---------------------------------------------- hallazgo QA-014-01: la selección en otra página

DIEZ = [f"pw_{i:02d}" + "c" * 30 for i in range(1, 11)]
PRIMERA_PAGINA = listado_json(
    *[resumen_json(ref, f"Vacante {i}") for i, ref in enumerate(DIEZ[:9], 1)], cursor="pagina-2"
)
SIN_ACCESO_EX = {"codigo": "SIN_ACCESO", "texto": "No."}


def paso_diez(ex: EXHttp, ia=None) -> Paso:
    return Paso(ex.cliente(version=2), ia, version=2, activos=DIEZ)


@pytest.mark.asyncio
async def test_v2_la_elegida_en_la_segunda_pagina_se_conserva_para_la_siguiente_pregunta():
    etapa = IA(SalidaPostulante(accion="ETAPA", temas=["etapa", "accion"]))
    pregunta = await paso_diez(ex_v2(listado=PRIMERA_PAGINA), etapa).atender(texto("¿en qué etapa voy?"))
    filas = pregunta.propuesta.contenido.rows
    assert pregunta.propuesta.respuesta == chat.ACLARAR and len(filas) == 10
    assert filas[-1].id == "postulante:mas" and f"postulante:sel:{DIEZ[9]}" not in [f.id for f in filas]
    # «Ver más»: la segunda página, con la décima postulación.
    ex = ex_v2(listado=listado_json(resumen_json(DIEZ[9], "Vacante 10")))
    mas = await paso_diez(ex).atender(lista("mas", contexto=pregunta.efectos.contexto))
    assert [f.id for f in mas.propuesta.contenido.rows] == [f"postulante:sel:{DIEZ[9]}"]
    assert ex.peticiones[0][1]["cursor"] == "pagina-2"
    # Elegirla responde lo pendiente.
    elegida = await paso_diez(ex_v2(contexto_json(DIEZ[9]))).atender(
        lista(f"sel:{DIEZ[9]}", contexto=mas.efectos.contexto)
    )
    assert "Estás en *Prueba del puesto*." in elegida.propuesta.respuesta
    assert elegida.efectos.contexto["seleccion"] == DIEZ[9]
    # «¿Y el horario?»: el listado (primera página) no la incluye, pero sigue siendo la elegida y EX la
    # valida otra vez por su referencia.
    ex = ex_v2(contexto_json(DIEZ[9]), listado=PRIMERA_PAGINA)
    horario = await paso_diez(ex, IA(SalidaPostulante(accion="VACANTE", temas=["horario"]))).atender(
        texto("¿y el horario?", contexto=elegida.efectos.contexto)
    )
    assert (
        horario.propuesta.respuesta
        == "*Vacante de prueba* 💼\n\n🕘 *Horario*\nLunes a viernes, de 9:00 a 18:00."
    )
    assert [cuerpo.get("postulacionRef") for _, cuerpo in ex.peticiones] == [None, DIEZ[9]]
    assert horario.efectos.contexto["seleccion"] == DIEZ[9]
    # «📋 Mi proceso» muestra primero la elegida de otra página, con su etapa.
    ex = ex_v2(contexto_json(DIEZ[9], "fx-mismo-titulo-2"), listado=PRIMERA_PAGINA)
    proceso = await paso_diez(ex).atender(lista("proceso", contexto=horario.efectos.contexto))
    assert proceso.propuesta.respuesta.startswith(
        "*Tu proceso en RENASER* 💼\n\n📌 *Asistente Contable*\nEstás en *Evaluación inicial*."
    )
    assert chat.OTRAS_POSTULACIONES in proceso.propuesta.respuesta
    assert [cuerpo.get("postulacionRef") for _, cuerpo in ex.peticiones] == [None, DIEZ[9]]
    assert proceso.propuesta.fuentes[0].startswith(f"ex:{DIEZ[9]}:r") and proceso.efectos.contexto is None


@pytest.mark.asyncio
async def test_v2_la_elegida_en_otra_pagina_sin_acceso_caduca_sin_mostrar_nada():
    ex = ex_v2(httpx.Response(404, json=SIN_ACCESO_EX), listado=PRIMERA_PAGINA)
    atencion = await paso_diez(ex, IA(SalidaPostulante(accion="VACANTE", temas=["horario"]))).atender(
        texto("¿y el horario?", contexto={"seleccion": DIEZ[9]})
    )
    assert atencion.propuesta.respuesta == chat.SIN_ACCESO and atencion.efectos.contexto == {}
    ex = ex_v2(httpx.Response(404, json=SIN_ACCESO_EX), listado=PRIMERA_PAGINA)
    proceso = await paso_diez(ex).atender(lista("proceso", contexto={"seleccion": DIEZ[9]}))
    assert DIEZ[9] not in proceso.propuesta.respuesta and proceso.efectos.contexto == {}
    assert proceso.propuesta.respuesta.startswith("*Tu proceso en RENASER* 💼\n\n📌 *Vacante 1*")


@pytest.mark.asyncio
async def test_v2_una_seleccion_que_el_listado_completo_ya_no_incluye_caduca_y_pregunta_cual():
    dos = listado_json(resumen_json(REF, "Analista"), resumen_json(OTRA, "Contador"))
    ex = ex_v2(listado=dos)
    atencion = await Paso(
        ex.cliente(version=2),
        IA(SalidaPostulante(accion="VACANTE", temas=["horario"])),
        version=2,
        activos=[REF, OTRA],
    ).atender(texto("¿y el horario?", contexto={"seleccion": "pw_vieja"}))
    assert atencion.propuesta.respuesta == chat.ACLARAR
    assert "seleccion" not in atencion.efectos.contexto
    assert atencion.efectos.contexto["pendiente"] == {"accion": "VACANTE", "temas": ["horario"]}
    assert [cuerpo.get("postulacionRef") for _, cuerpo in ex.peticiones] == [None]


# ---------------------------------------------- hallazgo QA-014-02: FAQ frente a un hecho de EX


def faq_postulantes(id_faq: str, pregunta: str, palabras: list[str], respuesta: str) -> dict:
    return {
        "id": id_faq,
        "contenido": {
            "publico": "POSTULANTES",
            "palabras": palabras,
            "respuesta": respuesta,
            "facts": {"pregunta": pregunta},
        },
    }


FAQ_HORARIO = faq_postulantes(
    "faq-h", "¿Qué horario tiene la vacante?", ["horario"], "Todas las vacantes trabajan de 8:00 a 17:00."
)
FAQ_OTRA_VACANTE = faq_postulantes(
    "faq-s", "¿Cuánto pagan?", ["pagan"], "En Analista de Datos el sueldo es S/ 3 000 al mes."
)
FAQ_TARDA = faq_postulantes(
    "faq-t", "¿Cuánto tarda el proceso?", ["me responden", "tarda"], "Unas dos semanas."
)
FAQ_ATENCION = faq_postulantes(
    "faq-a",
    "¿Cuál es el horario de atención?",
    ["atencion"],
    "Atendemos de lunes a viernes, de 9:00 a 13:00.",
)


@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("pregunta", "faq", "temas", "esperado", "ajeno"),
    [
        # La IA (o el doble del modelo) elige la FAQ sin temas: la salvaguarda no depende de ella.
        (
            "¿qué horario tiene mi vacante?",
            FAQ_HORARIO,
            [],
            "*Vacante de prueba* 💼\n\n🕘 *Horario*\nLunes a viernes, de 9:00 a 18:00.",
            "8:00 a 17:00",
        ),
        (
            "¿A qué hora se entra?",
            faq_postulantes("faq-e", "¿A qué hora se entra?", ["hora"], "A las 8:00 en todas las vacantes."),
            [],
            "*Vacante de prueba* 💼\n\n🕘 *Horario*\nLunes a viernes, de 9:00 a 18:00.",
            "A las 8:00",
        ),
        # Una FAQ con información de otra vacante no reemplaza el «no publicado» de la suya (punto 36).
        (
            "¿cuánto pagan en mi vacante?",
            FAQ_OTRA_VACANTE,
            [],
            "El sueldo de *Vacante de prueba* aún no está publicado. "
            "Si quieres, puedes consultarlo con el equipo.",
            "3 000",
        ),
        # La IA marcó el hecho y la FAQ elegida lo trata.
        (
            "¿cuál es mi horario?",
            FAQ_HORARIO,
            ["horario"],
            "*Vacante de prueba* 💼\n\n🕘 *Horario*\nLunes a viernes, de 9:00 a 18:00.",
            "8:00 a 17:00",
        ),
    ],
)
async def test_v2_una_faq_que_contradice_un_hecho_de_ex_no_lo_reemplaza(
    pregunta, faq, temas, esperado, ajeno
):
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=temas))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[faq])
    )
    assert atencion.propuesta.respuesta == esperado and ajeno not in atencion.propuesta.respuesta
    # La contradicción queda registrada para revisión (motivo y fuentes de ejecucion_ia), sin notas internas
    # en el mensaje.
    assert atencion.propuesta.motivo == "postulantes:faq_contradice_ex"
    assert atencion.propuesta.fuentes[0].startswith(f"ex:{REF}:r")
    assert f"faq_contradicha:{faq['id']}" in atencion.propuesta.fuentes
    assert "faq" not in atencion.propuesta.respuesta.lower()
    assert [cuerpo.get("postulacionRef") for _, cuerpo in ex.peticiones] == [None, REF]


@pytest.mark.asyncio
async def test_v2_una_faq_que_no_trata_el_hecho_preguntado_no_se_registra_como_contradiccion():
    # La IA eligió la FAQ de cuánto tarda y marca el horario: el horario lo da EX, la FAQ del proceso va tal
    # cual en su propio bloque (decisión del usuario: confiar en las FAQ que cumplen la norma) y no queda una
    # contradicción falsa contra esa FAQ (QA-014-03).
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_TARDA["id"]], temas=["horario"]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿cuál es mi horario?", faqs=[FAQ_TARDA])
    )
    assert atencion.propuesta.respuesta == (
        "*Vacante de prueba* 💼\n\n🕘 *Horario*\nLunes a viernes, de 9:00 a 18:00.\n\nUnas dos semanas."
    )
    assert FAQ_TARDA["id"] in atencion.propuesta.fuentes
    assert atencion.propuesta.motivo == "postulantes:vacante"
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)


@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("pregunta", "faq", "temas"),
    [
        # Aunque la IA marque el dato de la ficha, la pregunta es de otro asunto del proceso.
        (
            "¿La entrevista es presencial?",
            faq_postulantes(
                "faq-ent",
                "¿La entrevista es presencial o virtual?",
                ["entrevista"],
                "Las entrevistas son virtuales, por videollamada.",
            ),
            ["modalidad"],
        ),
        (
            "¿Dónde es la entrevista?",
            faq_postulantes(
                "faq-lugar",
                "¿Dónde es la entrevista?",
                ["entrevista"],
                "Es por videollamada; te enviamos el enlace.",
            ),
            ["ubicacion"],
        ),
        (
            "¿A qué hora empieza la inducción?",
            faq_postulantes(
                "faq-ind",
                "¿A qué hora empieza la inducción?",
                ["induccion"],
                "La inducción empieza a las 9:00.",
            ),
            ["horario"],
        ),
        (
            "¿La prueba es presencial?",
            faq_postulantes(
                "faq-pp", "¿La prueba es presencial?", ["prueba"], "La prueba se rinde en el portal."
            ),
            ["modalidad"],
        ),
        (
            "¿Hasta cuándo puedo postular?",
            faq_postulantes(
                "faq-post",
                "¿Hasta cuándo puedo postular?",
                ["postular"],
                "El plazo vence al cerrar la convocatoria.",
            ),
            ["plazos"],
        ),
        # AC-07: la IA acompaña la FAQ de cuánto tarda con un tema que el texto no nombra.
        ("en cuánto tiempo me responden", FAQ_TARDA, ["plazos"]),
    ],
)
async def test_v2_la_faq_de_otro_asunto_se_responde_aunque_la_ia_marque_un_dato(pregunta, faq, temas):
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=temas))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[faq])
    )
    assert atencion.propuesta.respuesta == faq["contenido"]["respuesta"] + "\n\n" + chat.ELEGIR
    assert atencion.propuesta.fuentes == [faq["id"]] and atencion.propuesta.motivo == "postulantes:duda"
    assert [cuerpo.get("postulacionRef") for _, cuerpo in ex.peticiones] == [None]


@pytest.mark.asyncio
async def test_v2_una_faq_sobre_el_plazo_de_la_prueba_no_reemplaza_el_de_ex():
    # Los plazos de la prueba sí son un hecho de la postulación (punto 37): la FAQ general no los sustituye.
    faq = faq_postulantes(
        "faq-pz", "¿Hasta cuándo tengo para hacer la prueba?", ["prueba"], "Tienes 3 días desde que te llega."
    )
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿Hasta cuándo tengo para hacer la prueba?", faqs=[faq])
    )
    assert "3 días" not in atencion.propuesta.respuesta
    assert atencion.propuesta.motivo == "postulantes:faq_contradice_ex"
    assert f"faq_contradicha:{faq['id']}" in atencion.propuesta.fuentes
    assert [cuerpo.get("postulacionRef") for _, cuerpo in ex.peticiones] == [None, REF]


# QA-014-13: con varias postulaciones sin elegir, la FAQ que afirma un dato no se entrega y queda con la
# pregunta pendiente; se registra al elegir, solo si EX publica otro valor para la elegida (una sola vez).
@pytest.mark.asyncio
async def test_v2_la_faq_contradicha_con_varias_postulaciones_pregunta_cual_y_se_registra_al_elegir():
    dos = listado_json(resumen_json(REF, "Analista"), resumen_json(OTRA, "Contador"))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=["faq-h"]))
    atencion = await Paso(ex_v2(listado=dos).cliente(version=2), ia, version=2, activos=[REF, OTRA]).atender(
        texto("¿qué horario tiene mi vacante?", faqs=[FAQ_HORARIO])
    )
    assert atencion.propuesta.respuesta == chat.ACLARAR
    assert atencion.efectos.contexto["pendiente"] == {
        "accion": "VACANTE",
        "temas": ["horario"],
        "comparar": [
            {
                "id": "faq-h",
                "pregunta": "¿Qué horario tiene la vacante?",
                "respuesta": "Todas las vacantes trabajan de 8:00 a 17:00.",
            }
        ],
    }
    assert atencion.propuesta.fuentes == []
    elegida = await Paso(
        ex_v2(contexto_json(OTRA)).cliente(version=2), ia, version=2, activos=[REF, OTRA]
    ).atender(lista(f"sel:{OTRA}", contexto=atencion.efectos.contexto))
    assert HORARIO_EX in elegida.propuesta.respuesta and "8:00 a 17:00" not in elegida.propuesta.respuesta
    assert elegida.propuesta.motivo == "postulantes:faq_contradice_ex"
    assert [f for f in elegida.propuesta.fuentes if f.startswith("faq_contradicha:")] == [
        "faq_contradicha:faq-h"
    ]
    assert "pendiente" not in elegida.efectos.contexto


@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("pregunta", "faq", "temas"),
    [
        # AC-07: cuánto tarda el proceso lo responde la FAQ aprobada, aunque la IA lo acompañe de un tema.
        ("en cuánto tiempo me responden", FAQ_TARDA, []),
        ("en cuánto tiempo me responden", FAQ_TARDA, ["duracion"]),
        # El horario de atención no es el de la vacante.
        ("¿cuál es el horario de atención?", FAQ_ATENCION, []),
    ],
)
async def test_v2_una_faq_que_no_trata_un_hecho_de_ex_se_responde_tal_cual(pregunta, faq, temas):
    ex = ex_v2(listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=temas))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[faq])
    )
    assert atencion.propuesta.respuesta == faq["contenido"]["respuesta"] + "\n\n" + chat.ELEGIR
    assert atencion.propuesta.fuentes == [faq["id"]] and atencion.propuesta.motivo == "postulantes:duda"
    assert [cuerpo.get("postulacionRef") for _, cuerpo in ex.peticiones] == [None]


# Regresión de QA (hallazgo QA-014-03): una FAQ aprobada sobre otro asunto del proceso (la entrevista, la
# firma del contrato) que usa una palabra de la ficha no contradice ningún hecho de la postulación: se
# responde tal cual (punto 12, AC-07) y no se registra como contradicción.
@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("pregunta", "faq"),
    [
        (
            "¿La entrevista es presencial?",
            faq_postulantes(
                "faq-ent",
                "¿La entrevista es presencial o virtual?",
                ["entrevista"],
                "Las entrevistas son virtuales, por videollamada.",
            ),
        ),
        (
            "¿Qué documentos necesito para firmar el contrato?",
            faq_postulantes(
                "faq-doc",
                "¿Qué documentos necesito para el contrato?",
                ["documentos"],
                "Para firmar el contrato trae tu DNI y un recibo de luz.",
            ),
        ),
    ],
)
async def test_v2_una_faq_de_otro_asunto_con_una_palabra_de_la_ficha_se_responde_tal_cual(pregunta, faq):
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[faq])
    )
    assert atencion.propuesta.respuesta == faq["contenido"]["respuesta"] + "\n\n" + chat.ELEGIR
    assert atencion.propuesta.motivo == "postulantes:duda"
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)


FAQ_TIPO_CONTRATO = faq_postulantes(
    "faq-tc",
    "¿Qué tipo de contrato ofrecen?",
    ["contrato"],
    "Todos nuestros puestos son con contrato indefinido, en planilla.",
)
FAQ_REQUISITOS = faq_postulantes(
    "faq-rq",
    "¿Qué requisitos piden?",
    ["requisitos"],
    "En todas las vacantes piden secundaria completa y ser mayor de edad.",
)


# Regresión de QA (hallazgo QA-014-05): un dato de la vacante sigue siéndolo aunque la misma frase nombre
# la entrevista, la firma o los documentos («¿qué tipo de contrato voy a firmar?», «¿qué horario tendré si
# paso la entrevista?», «¿qué requisitos y documentos piden?», «¿cuánto pagan después de firmar el
# contrato?»). Si la FAQ contradice ese dato de EX o es de otra vacante, se responde con EX y se registra la
# contradicción (punto 33, AC-33; punto 36), con o sin temas de la IA.
@pytest.mark.asyncio
@pytest.mark.parametrize("temas_ia", [False, True])
@pytest.mark.parametrize(
    ("pregunta", "faq", "tema", "esperado", "ajeno"),
    [
        (
            "¿Qué tipo de contrato voy a firmar?",
            FAQ_TIPO_CONTRATO,
            "tipoContrato",
            "El tipo de contrato de *Vacante de prueba* aún no está publicado.",
            "indefinido",
        ),
        (
            "¿Qué horario tendré si paso la entrevista?",
            FAQ_HORARIO,
            "horario",
            "Lunes a viernes, de 9:00 a 18:00.",
            "8:00 a 17:00",
        ),
        (
            "¿Qué requisitos y documentos piden?",
            FAQ_REQUISITOS,
            "requisitos",
            "Manejo básico de Excel",
            "mayor de edad",
        ),
        # Una FAQ con el sueldo de otra vacante no reemplaza el «no publicado» de la suya (AC-21, punto 36).
        (
            "¿Cuánto pagan después de firmar el contrato?",
            FAQ_OTRA_VACANTE,
            "remuneracion",
            "El sueldo de *Vacante de prueba* aún no está publicado.",
            "3 000",
        ),
    ],
)
async def test_v2_una_faq_que_contradice_un_dato_de_la_vacante_nombrado_junto_a_otro_asunto_no_lo_reemplaza(
    pregunta, faq, tema, esperado, ajeno, temas_ia
):
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=[tema] if temas_ia else []))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[faq])
    )
    assert esperado in atencion.propuesta.respuesta and ajeno not in atencion.propuesta.respuesta
    assert atencion.propuesta.motivo == "postulantes:faq_contradice_ex"
    assert f"faq_contradicha:{faq['id']}" in atencion.propuesta.fuentes


# Vecinos de QA-014-05: la subordinada antes de la pregunta y sin coma, y un dato (los beneficios) que una
# firma no tiene aunque se nombre en la misma frase: manda EX y se registra la contradicción.
@pytest.mark.asyncio
@pytest.mark.parametrize("temas_ia", [False, True])
@pytest.mark.parametrize(
    ("pregunta", "faq", "tema", "esperado", "ajeno"),
    [
        (
            "si paso la entrevista qué horario tendré",
            FAQ_HORARIO,
            "horario",
            "Lunes a viernes, de 9:00 a 18:00.",
            "8:00 a 17:00",
        ),
        (
            "¿Qué beneficios tiene el contrato que voy a firmar?",
            faq_postulantes(
                "faq-bn", "¿Qué beneficios tienen?", ["beneficios"], "Todos los puestos tienen seguro EPS."
            ),
            "beneficios",
            "Los beneficios de *Vacante de prueba* aún no están publicados.",
            "EPS",
        ),
    ],
)
async def test_v2_otro_asunto_fuera_del_dato_no_deja_pasar_una_faq_que_contradice_ex(
    pregunta, faq, tema, esperado, ajeno, temas_ia
):
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=[tema] if temas_ia else []))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[faq])
    )
    assert esperado in atencion.propuesta.respuesta and ajeno not in atencion.propuesta.respuesta
    assert atencion.propuesta.motivo == "postulantes:faq_contradice_ex"
    assert f"faq_contradicha:{faq['id']}" in atencion.propuesta.fuentes


# Y al revés: los datos ligados a la entrevista en la misma cláusula siguen siendo de la entrevista, aunque la
# frase nombre el puesto o la IA marque los temas; la FAQ aprobada se responde tal cual (punto 12, QA-014-03).
@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("pregunta", "temas"),
    [
        ("¿Qué horario y modalidad tiene la entrevista?", ["horario", "modalidad"]),
        ("¿La entrevista para el puesto es presencial?", ["modalidad"]),
    ],
)
async def test_v2_la_faq_de_la_entrevista_se_responde_aunque_nombre_el_puesto(pregunta, temas):
    faq = faq_postulantes(
        "faq-ent",
        "¿La entrevista es presencial o virtual?",
        ["entrevista"],
        "Las entrevistas son virtuales, de 9:00 a 12:00.",
    )
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=temas))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[faq])
    )
    assert atencion.propuesta.respuesta == faq["contenido"]["respuesta"] + "\n\n" + chat.ELEGIR
    assert atencion.propuesta.fuentes == [faq["id"]] and atencion.propuesta.motivo == "postulantes:duda"


# Regresión de QA (hallazgos QA-014-06 y QA-014-07): el tipo de contrato nombrado con una relativa o en
# otro orden («¿el contrato que voy a firmar es indefinido?», «¿es indefinido el contrato que voy a
# firmar?», «¿el contrato que firmaré es temporal?») y la pregunta por el horario escrita sin signos tras
# otra oración («ya pasé la entrevista cuál es el horario») siguen siendo datos de la vacante: si la FAQ los
# contradice, manda EX y se registra la contradicción (punto 33, AC-33), con o sin temas de la IA.
@pytest.mark.asyncio
@pytest.mark.parametrize("temas_ia", [False, True])
@pytest.mark.parametrize(
    ("pregunta", "faq", "tema", "esperado", "ajeno"),
    [
        (
            "¿El contrato que voy a firmar es indefinido?",
            FAQ_TIPO_CONTRATO,
            "tipoContrato",
            "El tipo de contrato de *Vacante de prueba* aún no está publicado.",
            "planilla",
        ),
        (
            "¿Es indefinido el contrato que voy a firmar?",
            FAQ_TIPO_CONTRATO,
            "tipoContrato",
            "El tipo de contrato de *Vacante de prueba* aún no está publicado.",
            "planilla",
        ),
        (
            "¿El contrato que firmaré es temporal?",
            FAQ_TIPO_CONTRATO,
            "tipoContrato",
            "El tipo de contrato de *Vacante de prueba* aún no está publicado.",
            "planilla",
        ),
        (
            "ya pasé la entrevista cuál es el horario",
            FAQ_HORARIO,
            "horario",
            "Lunes a viernes, de 9:00 a 18:00.",
            "8:00 a 17:00",
        ),
    ],
)
async def test_v2_qa_un_dato_de_la_vacante_dicho_de_otra_forma_no_lo_reemplaza_la_faq(
    pregunta, faq, tema, esperado, ajeno, temas_ia
):
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=[tema] if temas_ia else []))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[faq])
    )
    assert esperado in atencion.propuesta.respuesta and ajeno not in atencion.propuesta.respuesta
    assert atencion.propuesta.motivo == "postulantes:faq_contradice_ex"
    assert f"faq_contradicha:{faq['id']}" in atencion.propuesta.fuentes


# Regresión de QA (hallazgo QA-014-08): las formas comunes de preguntar el sueldo («¿cuánto voy a
# ganar?», «¿cuánto ganaré?», «¿cuánto me pagarían?») son el sueldo de la vacante aunque la IA no marque el
# tema: una FAQ con el sueldo de otra vacante no reemplaza el «no publicado» (AC-21, punto 36, AC-33).
@pytest.mark.asyncio
@pytest.mark.parametrize("pregunta", ["¿Cuánto voy a ganar?", "¿Cuánto ganaré?", "¿Cuánto me pagarían?"])
async def test_v2_qa_el_sueldo_preguntado_de_otra_forma_no_toma_la_cifra_de_otra_vacante(pregunta):
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_OTRA_VACANTE["id"]], temas=[]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[FAQ_OTRA_VACANTE])
    )
    assert "El sueldo de *Vacante de prueba* aún no está publicado." in atencion.propuesta.respuesta
    assert "3 000" not in atencion.propuesta.respuesta
    assert atencion.propuesta.motivo == "postulantes:faq_contradice_ex"


# Punto 33 (AC-33, AC-21): lo decide el contenido aprobado de la FAQ elegida. Si afirma un dato de una
# vacante, no se entrega a un postulante aunque su pregunta no se reconozca: se responde con EX y se registra
# la contradicción, con o sin temas de la IA. Vecinos de QA-014-06/07/08 escritos sin signos y preguntas
# que no nombran ningún dato.
NO_PUBLICADO_SUELDO = "El sueldo de *Vacante de prueba* aún no está publicado."
NO_PUBLICADO_CONTRATO = "El tipo de contrato de *Vacante de prueba* aún no está publicado."
HORARIO_EX = "Lunes a viernes, de 9:00 a 18:00."
FAQ_SABADOS = faq_postulantes("faq-sab", "¿Trabajan los sábados?", ["sabados"], "Sí, de 8:00 a 13:00.")


@pytest.mark.asyncio
@pytest.mark.parametrize("temas_ia", [[], ["tema"]])
@pytest.mark.parametrize(
    ("pregunta", "faq", "esperado", "ajeno"),
    [
        ("cuanto me van a pagar", FAQ_OTRA_VACANTE, NO_PUBLICADO_SUELDO, "3 000"),
        ("cuanto se gana en mi vacante", FAQ_OTRA_VACANTE, NO_PUBLICADO_SUELDO, "3 000"),
        ("el contrato que me van a dar es temporal", FAQ_TIPO_CONTRATO, NO_PUBLICADO_CONTRATO, "planilla"),
        ("me van a contratar por planilla", FAQ_TIPO_CONTRATO, NO_PUBLICADO_CONTRATO, "indefinido"),
        ("me llamaron para la entrevista que horario tendre", FAQ_HORARIO, HORARIO_EX, "8:00 a 17:00"),
        ("pase la entrevista que horario voy a tener", FAQ_HORARIO, HORARIO_EX, "8:00 a 17:00"),
        # La pregunta no nombra ningún dato: manda lo que la FAQ afirmaba, con el hecho de EX.
        ("y en mi caso?", FAQ_HORARIO, HORARIO_EX, "8:00 a 17:00"),
        ("me interesa saber eso", FAQ_OTRA_VACANTE, NO_PUBLICADO_SUELDO, "3 000"),
        ("lo de la planilla", FAQ_TIPO_CONTRATO, NO_PUBLICADO_CONTRATO, "indefinido"),
        # La FAQ da una hora de trabajo sin nombrar el horario.
        ("trabajo los sabados", FAQ_SABADOS, HORARIO_EX, "8:00 a 13:00"),
    ],
)
async def test_v2_una_faq_que_afirma_un_dato_de_la_vacante_no_se_entrega_sea_cual_sea_la_pregunta(
    pregunta, faq, esperado, ajeno, temas_ia
):
    tema = chat.hechos_de_la_faq(faq)[0]
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=[tema] if temas_ia else []))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[faq])
    )
    assert esperado in atencion.propuesta.respuesta and ajeno not in atencion.propuesta.respuesta
    assert atencion.propuesta.motivo == "postulantes:faq_contradice_ex"
    assert f"faq_contradicha:{faq['id']}" in atencion.propuesta.fuentes
    assert "faq" not in atencion.propuesta.respuesta.lower()


@pytest.mark.asyncio
async def test_v2_se_responde_lo_preguntado_aunque_la_faq_afirme_otro_dato():
    # Pregunta horario y sueldo; la FAQ elegida solo afirmaba el horario: ambos salen de EX, en bloques
    # separados de la misma postulación (AC-36), y la FAQ queda registrada.
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_HORARIO["id"]]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("cual es el horario y cuanto voy a ganar", faqs=[FAQ_HORARIO])
    )
    cuerpo = atencion.propuesta.respuesta
    assert HORARIO_EX in cuerpo and "💰 *Sueldo*" not in cuerpo and "8:00 a 17:00" not in cuerpo
    assert "El sueldo de *Vacante de prueba* aún no está publicado" in cuerpo
    assert atencion.propuesta.motivo == "postulantes:faq_contradice_ex"
    assert f"faq_contradicha:{FAQ_HORARIO['id']}" in atencion.propuesta.fuentes


# Y una FAQ que no afirma ningún dato de la vacante se entrega tal cual, sin registro (punto 12, AC-07),
# aunque use una palabra de la ficha o la IA marque un tema.
@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("pregunta", "faq", "temas"),
    [
        (
            "como es la entrevista",
            faq_postulantes(
                "faq-ce", "¿Cómo es la entrevista?", ["entrevista"], "Es presencial, en nuestra sede."
            ),
            ["modalidad"],
        ),
        (
            "cuanto cuesta el examen medico",
            faq_postulantes(
                "faq-em",
                "¿Cuánto cuesta el examen médico?",
                ["examen"],
                "Cuesta S/ 50 y lo pagas en la clínica.",
            ),
            [],
        ),
        (
            "cuando firmo el contrato",
            faq_postulantes(
                "faq-cf",
                "¿Cuándo firmo el contrato?",
                ["contrato", "horario"],
                "Te citamos para firmar a las 10:00 en la oficina.",
            ),
            ["tipoContrato"],
        ),
    ],
)
async def test_v2_una_faq_que_no_afirma_nada_de_la_vacante_se_entrega_tal_cual(pregunta, faq, temas):
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=temas))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[faq])
    )
    assert atencion.propuesta.respuesta == faq["contenido"]["respuesta"] + "\n\n" + chat.ELEGIR
    assert atencion.propuesta.fuentes == [faq["id"]] and atencion.propuesta.motivo == "postulantes:duda"
    assert [cuerpo.get("postulacionRef") for _, cuerpo in ex.peticiones] == [None]


# Una FAQ que afirma el mismo valor que EX publica para la postulación elegida no la contradice: no se
# registra nada (QA-014-03) y el dato, el mismo, sale de EX (punto 33).
SUELDO_EX = {"vacante__ficha__remuneracion": {"estado": "PUBLICADO", "texto": "S/ 3 000 al mes"}}


@pytest.mark.asyncio
@pytest.mark.parametrize("temas_ia", [False, True])
@pytest.mark.parametrize(
    ("pregunta", "faq", "cambios", "esperado", "ajeno"),
    [
        (
            "¿qué horario tiene mi vacante?",
            faq_postulantes(
                "faq-hi",
                "¿Qué horario tiene la vacante?",
                ["horario"],
                "Todas las vacantes trabajan de lunes a viernes, de 9:00 a 18:00.",
            ),
            {},
            "🕘 *Horario*\nLunes a viernes, de 9:00 a 18:00.",
            "Todas las vacantes",
        ),
        (
            "cuanto voy a ganar",
            FAQ_OTRA_VACANTE,
            SUELDO_EX,
            "💰 *Sueldo*\nS/ 3 000 al mes",
            "Analista de Datos",
        ),
        (
            "el trabajo es presencial?",
            faq_postulantes(
                "faq-mp",
                "¿El trabajo es presencial?",
                ["presencial"],
                "Sí, todos los puestos son presenciales.",
            ),
            {},
            "🏢 *Modalidad*\nPresencial",
            "todos los puestos",
        ),
    ],
)
async def test_v2_una_faq_con_el_mismo_valor_que_ex_no_se_registra_como_contradiccion(
    pregunta, faq, cambios, esperado, ajeno, temas_ia
):
    tema = chat.hechos_de_la_faq(faq)[0]
    ex = ex_v2(contexto_json(REF, **cambios), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=[tema] if temas_ia else []))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[faq])
    )
    assert esperado in atencion.propuesta.respuesta and ajeno not in atencion.propuesta.respuesta
    assert atencion.propuesta.motivo == "postulantes:vacante"
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)
    assert atencion.propuesta.fuentes[0].startswith(f"ex:{REF}:r")


@pytest.mark.asyncio
@pytest.mark.parametrize("pregunta", ["cuanto voy a ganar", "¿el sueldo es de S/ 3 000?", "dime"])
async def test_v2_un_sueldo_oculto_nunca_se_revela_ni_coincide_con_la_faq(pregunta):
    # EX no publica el sueldo (NO_PUBLICADO, sin texto): la cifra de la FAQ no llega al postulante, ni
    # aunque él mismo la escriba, y la FAQ queda registrada como contradicción.
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_OTRA_VACANTE["id"]]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[FAQ_OTRA_VACANTE])
    )
    assert atencion.propuesta.respuesta == (
        NO_PUBLICADO_SUELDO + " Si quieres, puedes consultarlo con el equipo."
    )
    assert atencion.propuesta.motivo == "postulantes:faq_contradice_ex"
    assert f"faq_contradicha:{FAQ_OTRA_VACANTE['id']}" in atencion.propuesta.fuentes
    assert not any("3 000" in f for f in atencion.propuesta.fuentes)


@pytest.mark.asyncio
async def test_v1_una_duda_responde_la_faq_sin_consultar_el_contrato_v2():
    ex = EXHttp()
    atencion = await Paso(
        ex.cliente(), IA(SalidaPostulante(accion="DUDA", fuentes=["faq-h"])), activos=[REF]
    ).atender(texto("¿qué horario tiene mi vacante?", faqs=[FAQ_HORARIO]))
    assert atencion.propuesta.respuesta.startswith("Todas las vacantes trabajan de 8:00 a 17:00.")
    assert "/contexto" not in ex.rutas()


@pytest.mark.asyncio
async def test_v2_mi_proceso_con_la_primera_pagina_finalizada_no_afirma_que_no_hay_procesos_activos():
    finalizadas = listado_json(
        *[
            resumen_json(ref, f"Vacante {i}", situacion="FINAL", resultado="NO_CONTINUA")
            for i, ref in enumerate(DIEZ[:9], 1)
        ],
        cursor="pagina-2",
    )
    atencion = await paso_diez(ex_v2(listado=finalizadas)).atender(lista("proceso"))
    cuerpo = atencion.propuesta.respuesta
    assert postulantes.SIN_PROCESOS not in cuerpo and chat.OTRAS_POSTULACIONES in cuerpo
    # Una sola remisión al portal aunque los bloques no quepan (QA-014-04).
    assert cuerpo.count("en el portal, en «Mis procesos»") == 1
    assert atencion.efectos.flujo_normal is None


# Regresión de QA (hallazgo QA-014-09): una FAQ que afirma un dato de la vacante con otras palabras
# («también se trabaja los sábados», «puedes trabajar desde casa», «son en San Isidro») no se entrega a un
# postulante: responde EX y se registra la contradicción, con o sin el tema marcado por la IA (punto 33,
# AC-33). Con el EX de prueba: «Lunes a viernes, de 9:00 a 18:00.», «Presencial», «Lima».
@pytest.mark.asyncio
@pytest.mark.parametrize("temas_ia", [False, True])
@pytest.mark.parametrize(
    ("pregunta", "faq", "tema", "esperado"),
    [
        (
            "¿se trabaja los sábados?",
            faq_postulantes(
                "faq-qs", "¿Trabajan los sábados?", ["sabados"], "Sí, también se trabaja los sábados."
            ),
            "horario",
            "Lunes a viernes, de 9:00 a 18:00.",
        ),
        (
            "¿puedo trabajar desde casa?",
            faq_postulantes(
                "faq-qc", "¿Puedo trabajar desde casa?", ["casa"], "Sí, puedes trabajar desde casa."
            ),
            "modalidad",
            "🏢 *Modalidad*\nPresencial",
        ),
        (
            "¿en qué distrito es el trabajo?",
            faq_postulantes(
                "faq-qd",
                "¿En qué distrito es el trabajo?",
                ["distrito"],
                "Todos los puestos son en San Isidro.",
            ),
            "ubicacion",
            "📍 *Ubicación*\nLima",
        ),
    ],
)
async def test_v2_qa_una_faq_que_afirma_un_dato_de_la_vacante_con_otras_palabras_no_se_entrega(
    pregunta, faq, tema, esperado, temas_ia
):
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=[tema] if temas_ia else []))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[faq])
    )
    assert esperado in atencion.propuesta.respuesta
    assert faq["contenido"]["respuesta"] not in atencion.propuesta.respuesta
    assert atencion.propuesta.motivo == "postulantes:faq_contradice_ex"
    assert f"faq_contradicha:{faq['id']}" in atencion.propuesta.fuentes


# Regresión de QA (hallazgo QA-014-10): «la entrevista qué modalidad tiene» pregunta por la entrevista. Aunque
# la IA marque el tema, la FAQ aprobada de la entrevista se entrega tal cual y no se sustituye por la
# modalidad de la vacante (punto 12, AC-07; QA-014-03).
@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("pregunta", "tema"),
    [("la entrevista que modalidad tiene", "modalidad"), ("¿la entrevista dónde es?", "ubicacion")],
)
async def test_v2_qa_el_asunto_dicho_primero_conserva_la_faq_de_la_entrevista(pregunta, tema):
    faq = faq_postulantes(
        "faq-qe", "¿La entrevista es presencial o virtual?", ["entrevista"], "Las entrevistas son virtuales."
    )
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=[tema]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[faq])
    )
    assert atencion.propuesta.respuesta == faq["contenido"]["respuesta"] + "\n\n" + chat.ELEGIR
    assert atencion.propuesta.motivo == "postulantes:duda" and atencion.propuesta.fuentes == [faq["id"]]


# Regresión de QA (hallazgo QA-014-11): con dos FAQ elegidas en una DUDA, solo se registra como contradicha
# la que afirma un dato de la vacante. «¿Cuánto tarda el proceso?» no contradice nada de EX (AC-07): no queda
# como faq_contradicha para revisión (punto 33).
@pytest.mark.asyncio
async def test_v2_qa_solo_se_registra_la_faq_que_contradice_a_ex():
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_TARDA["id"], FAQ_HORARIO["id"]]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿cuánto tarda el proceso y qué horario tiene?", faqs=[FAQ_TARDA, FAQ_HORARIO])
    )
    assert "8:00 a 17:00" not in atencion.propuesta.respuesta
    assert atencion.propuesta.motivo == "postulantes:faq_contradice_ex"
    assert f"faq_contradicha:{FAQ_HORARIO['id']}" in atencion.propuesta.fuentes
    assert f"faq_contradicha:{FAQ_TARDA['id']}" not in atencion.propuesta.fuentes


# Regresión de QA (hallazgo QA-014-11): sin procesos no hay un hecho vigente de EX que la FAQ contradiga. La
# DUDA recibe «sin procesos activos» con el menú general (punto 25, AC-14) y no se registra ninguna FAQ como
# contradicha (punto 33).
@pytest.mark.asyncio
async def test_v2_qa_sin_procesos_no_registra_una_faq_como_contradicha():
    ex = ex_v2(listado=listado_json())
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_HORARIO["id"]]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, terminado=True).atender(
        texto("¿qué horario tiene mi vacante?", faqs=[FAQ_HORARIO])
    )
    assert postulantes.SIN_PROCESOS in atencion.propuesta.respuesta
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)


# Decisión de producto para AC-33: la IA es la puerta principal. Si marca un dato de la vacante en una DUDA,
# EX responde ese dato (o «aún no publicado»). La FAQ del proceso que eligió se entrega igual, tal cual, en su
# propio bloque (decisión del usuario: confiar en las FAQ que cumplen la norma). Sin un dato afirmado que
# comparar no se registra una contradicción.
FAQ_OFICINA = faq_postulantes(
    "faq-of", "¿Hay que ir a la oficina?", ["oficina"], "Sí, se asiste todos los días."
)
FAQ_EN_MI_CASO = faq_postulantes("faq-mc", "¿Me conviene?", ["conviene"], "Depende de lo que busques.")


@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("pregunta", "faq", "temas", "esperado"),
    [
        ("¿hay que ir a la oficina?", FAQ_OFICINA, ["modalidad"], "🏢 *Modalidad*\nPresencial"),
        ("¿me conviene?", FAQ_EN_MI_CASO, ["horario"], "🕘 *Horario*\nLunes a viernes, de 9:00 a 18:00."),
        ("¿me conviene?", FAQ_EN_MI_CASO, ["remuneracion"], NO_PUBLICADO_SUELDO),
        ("¿me conviene?", FAQ_EN_MI_CASO, ["beneficios"], "Los beneficios de *Vacante de prueba* aún no"),
    ],
)
async def test_v2_un_dato_de_la_vacante_que_marca_la_ia_lo_responde_ex(pregunta, faq, temas, esperado):
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=temas))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[faq])
    )
    assert esperado in atencion.propuesta.respuesta
    assert atencion.propuesta.respuesta.endswith("\n\n" + faq["contenido"]["respuesta"])
    assert faq["id"] in atencion.propuesta.fuentes
    assert atencion.propuesta.motivo == "postulantes:vacante"
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)
    assert [cuerpo.get("postulacionRef") for _, cuerpo in ex.peticiones] == [None, REF]


@pytest.mark.asyncio
async def test_v2_sin_un_dato_marcado_por_la_ia_ni_afirmado_la_faq_se_entrega():
    # La misma FAQ sin temas de la IA: ninguna regla ve un dato de la vacante, y se entrega tal cual (AC-07).
    ex = ex_v2(listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_OFICINA["id"]]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿hay que ir a la oficina?", faqs=[FAQ_OFICINA])
    )
    assert atencion.propuesta.respuesta == FAQ_OFICINA["contenido"]["respuesta"] + "\n\n" + chat.ELEGIR
    assert atencion.propuesta.motivo == "postulantes:duda"


# Pero si el propio texto liga el dato marcado a otro asunto del proceso (la entrevista, la capacitación, la
# firma, la prueba), la FAQ aprobada de ese asunto se entrega tal cual (punto 12, AC-07; QA-014-03/10).
@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("pregunta", "faq", "temas"),
    [
        (
            "la capacitación, ¿cuál es el horario?",
            faq_postulantes(
                "faq-cap", "¿Cuál es el horario de la capacitación?", ["capacitacion"], "Es de 9:00 a 13:00."
            ),
            ["horario"],
        ),
        (
            "la entrevista, ¿es presencial?",
            faq_postulantes(
                "faq-ent",
                "¿La entrevista es presencial o virtual?",
                ["entrevista"],
                "Las entrevistas son virtuales.",
            ),
            ["modalidad"],
        ),
        (
            "¿cómo llego a la entrevista?",
            faq_postulantes(
                "faq-lle", "¿Cómo llego a la entrevista?", ["llego"], "Te enviamos la dirección por correo."
            ),
            ["ubicacion"],
        ),
        (
            "para la entrevista cuáles son los requisitos",
            faq_postulantes(
                "faq-req", "¿Qué necesito para la entrevista?", ["entrevista"], "Trae tu DNI y tu CV impreso."
            ),
            ["requisitos"],
        ),
        (
            "¿la prueba se puede hacer desde casa?",
            faq_postulantes(
                "faq-pc", "¿Dónde hago la prueba?", ["prueba"], "La prueba se rinde en el portal."
            ),
            ["modalidad"],
        ),
    ],
)
async def test_v2_un_dato_que_el_texto_liga_a_otro_asunto_deja_la_faq_tal_cual(pregunta, faq, temas):
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=temas))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[faq])
    )
    assert atencion.propuesta.respuesta == faq["contenido"]["respuesta"] + "\n\n" + chat.ELEGIR
    assert atencion.propuesta.fuentes == [faq["id"]] and atencion.propuesta.motivo == "postulantes:duda"


# Red de seguridad sin temas de la IA (QA-014-09): las variantes habituales de días, jornada, trabajo remoto
# y lugar en una FAQ no reemplazan el hecho de EX y se registran si EX publica otro valor; con el mismo
# valor, no.
@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("pregunta", "faq", "cambios", "esperado", "registra"),
    [
        (
            "¿es part time?",
            faq_postulantes("faq-pt", "¿Es part time?", ["part"], "Todos los puestos son part time."),
            {},
            "Lunes a viernes, de 9:00 a 18:00.",
            True,
        ),
        (
            "¿trabajan fines de semana?",
            faq_postulantes(
                "faq-fs", "¿Y los fines de semana?", ["fines"], "Sí, se trabaja los fines de semana."
            ),
            {},
            "Lunes a viernes, de 9:00 a 18:00.",
            True,
        ),
        (
            "¿es home office?",
            faq_postulantes("faq-ho", "¿Es home office?", ["home"], "Sí, todos los puestos son home office."),
            {},
            "🏢 *Modalidad*\nPresencial",
            True,
        ),
        (
            "¿dónde voy a trabajar?",
            faq_postulantes("faq-mi", "¿Me queda cerca?", ["cerca"], "Trabajarás en la sede de Miraflores."),
            {},
            "📍 *Ubicación*\nLima",
            True,
        ),
        (
            "¿dónde voy a trabajar?",
            faq_postulantes("faq-li", "¿Me queda cerca?", ["cerca"], "Todos los puestos son en Lima."),
            {},
            "📍 *Ubicación*\nLima",
            False,
        ),
        (
            "¿qué días se trabaja?",
            faq_postulantes("faq-dl", "¿Qué días se trabaja?", ["dias"], "Se trabaja de lunes a viernes."),
            {},
            "Lunes a viernes, de 9:00 a 18:00.",
            False,
        ),
    ],
)
async def test_v2_las_variantes_habituales_en_la_faq_no_reemplazan_a_ex(
    pregunta, faq, cambios, esperado, registra
):
    ex = ex_v2(contexto_json(REF, **cambios), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[faq])
    )
    assert esperado in atencion.propuesta.respuesta
    assert faq["contenido"]["respuesta"] not in atencion.propuesta.respuesta
    assert (f"faq_contradicha:{faq['id']}" in atencion.propuesta.fuentes) is registra
    assert atencion.propuesta.motivo == (
        "postulantes:faq_contradice_ex" if registra else "postulantes:vacante"
    )


# Vecinos de QA-014-11: sin un hecho vigente de EX con el que comparar (EX caído, sin acceso) no se registra
# una contradicción; y de dos FAQ que afirman un dato, solo la que dice otro valor que EX.
@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("detalle", "esperado"),
    [
        (httpx.Response(503), chat.EX_NO_CONFIRMA),
        (httpx.Response(404, json={"codigo": "SIN_ACCESO", "texto": "No."}), chat.SIN_ACCESO),
    ],
)
async def test_v2_sin_un_hecho_vigente_de_ex_no_se_registra_la_faq(detalle, esperado):
    ex = ex_v2(detalle, listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_HORARIO["id"]]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿qué horario tiene mi vacante?", faqs=[FAQ_HORARIO])
    )
    assert (
        atencion.propuesta.respuesta.startswith(esperado)
        and "8:00 a 17:00" not in atencion.propuesta.respuesta
    )
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)


@pytest.mark.asyncio
async def test_v2_de_dos_faq_que_afirman_solo_se_registra_la_que_dice_otro_valor():
    igual = faq_postulantes(
        "faq-ig",
        "¿Qué horario tiene?",
        ["horario"],
        "Todas las vacantes trabajan de lunes a viernes, de 9:00 a 18:00.",
    )
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[igual["id"], FAQ_OTRA_VACANTE["id"]]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿qué horario tiene y cuánto pagan?", faqs=[igual, FAQ_OTRA_VACANTE])
    )
    cuerpo = atencion.propuesta.respuesta
    assert HORARIO_EX in cuerpo and NO_PUBLICADO_SUELDO in cuerpo and "3 000" not in cuerpo
    assert atencion.propuesta.motivo == "postulantes:faq_contradice_ex"
    assert f"faq_contradicha:{FAQ_OTRA_VACANTE['id']}" in atencion.propuesta.fuentes
    assert f"faq_contradicha:{igual['id']}" not in atencion.propuesta.fuentes


# Punto 10 y AC-07: una DUDA que combina temas. La FAQ que contradice a EX no se entrega y se registra; la
# que no afirma nada de la vacante («¿Cuánto tarda el proceso?») se responde tal cual, en su propio bloque,
# sin registro. Con varias postulaciones va antes de la pregunta de cuál.
@pytest.mark.asyncio
async def test_v2_la_faq_que_no_afirma_nada_se_responde_en_su_bloque_junto_al_hecho_de_ex():
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_TARDA["id"], FAQ_HORARIO["id"]]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿cuánto tarda el proceso y qué horario tiene?", faqs=[FAQ_TARDA, FAQ_HORARIO])
    )
    assert atencion.propuesta.respuesta == (
        "*Vacante de prueba* 💼\n\n🕘 *Horario*\nLunes a viernes, de 9:00 a 18:00.\n\nUnas dos semanas."
    )
    assert atencion.propuesta.motivo == "postulantes:faq_contradice_ex"
    assert FAQ_TARDA["id"] in atencion.propuesta.fuentes
    assert [f for f in atencion.propuesta.fuentes if f.startswith("faq_contradicha:")] == [
        "faq_contradicha:faq-h"
    ]


@pytest.mark.asyncio
async def test_v2_con_varias_postulaciones_la_faq_que_no_afirma_nada_va_antes_de_preguntar_cual():
    dos = listado_json(resumen_json(REF, "Analista"), resumen_json(OTRA, "Contador"))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_TARDA["id"], FAQ_HORARIO["id"]]))
    atencion = await Paso(ex_v2(listado=dos).cliente(version=2), ia, version=2, activos=[REF, OTRA]).atender(
        texto("¿cuánto tarda el proceso y qué horario tiene?", faqs=[FAQ_TARDA, FAQ_HORARIO])
    )
    assert atencion.propuesta.respuesta == "Unas dos semanas.\n\n" + chat.ACLARAR
    pendiente = atencion.efectos.contexto["pendiente"]
    assert (pendiente["accion"], pendiente["temas"]) == ("VACANTE", ["horario"])
    assert [f["id"] for f in pendiente["comparar"]] == ["faq-h"]
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)
    # Al elegir, la FAQ que dice otro horario queda registrada una sola vez (QA-014-13).
    elegida = await Paso(
        ex_v2(contexto_json(REF)).cliente(version=2), ia, version=2, activos=[REF, OTRA]
    ).atender(lista(f"sel:{REF}", contexto=atencion.efectos.contexto))
    assert HORARIO_EX in elegida.propuesta.respuesta
    assert [f for f in elegida.propuesta.fuentes if f.startswith("faq_contradicha:")] == [
        "faq_contradicha:faq-h"
    ]


@pytest.mark.asyncio
async def test_v2_las_faq_del_proceso_se_entregan_junto_al_dato_que_marca_la_ia():
    # La IA marca la modalidad: la da EX (decisión de producto para AC-33). Las dos FAQ elegidas son del
    # proceso y se entregan tal cual en su propio bloque (punto 10, AC-07; QA-014-12; decisión del usuario:
    # confiar en las FAQ que cumplen la norma), sin registro.
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(
        SalidaPostulante(accion="DUDA", fuentes=[FAQ_OFICINA["id"], FAQ_TARDA["id"]], temas=["modalidad"])
    )
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿hay que ir a la oficina y cuánto tarda?", faqs=[FAQ_OFICINA, FAQ_TARDA])
    )
    assert atencion.propuesta.respuesta == (
        "*Vacante de prueba* 💼\n\n🏢 *Modalidad*\nPresencial\n\n"
        "Sí, se asiste todos los días.\nUnas dos semanas."
    )
    assert FAQ_TARDA["id"] in atencion.propuesta.fuentes
    assert FAQ_OFICINA["id"] in atencion.propuesta.fuentes
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)


# Regresión de QA (hallazgo QA-014-12): una DUDA que combina un dato de la vacante con otra duda que
# una FAQ aprobada responde sin afirmar ni tratar nada de la vacante («¿Cuánto tarda el proceso?»). La
# IA elige esa FAQ y marca el dato («pon ese campo en `temas`»): el dato lo da EX (decisión de
# producto para AC-33) y la FAQ se responde tal cual en su propio bloque (punto 10, AC-07), aunque
# ninguna FAQ elegida trate ese dato. Sin registro: esa FAQ no contradice ningún hecho de EX.
@pytest.mark.asyncio
@pytest.mark.parametrize(
    "pregunta",
    [
        "¿cuál es el horario y cuánto tarda el proceso?",
        "¿cuál es el horario y en cuánto tiempo me responden?",
    ],
)
async def test_v2_qa_la_faq_de_cuanto_tarda_se_responde_junto_al_dato_que_marca_la_ia(pregunta):
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_TARDA["id"]], temas=["horario"]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[FAQ_TARDA])
    )
    assert HORARIO_EX in atencion.propuesta.respuesta
    assert FAQ_TARDA["contenido"]["respuesta"] in atencion.propuesta.respuesta
    assert FAQ_TARDA["id"] in atencion.propuesta.fuentes
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)


# Regresión de QA (hallazgo QA-014-13): con varias postulaciones sin elegir, solo se registra la FAQ
# que afirma un dato distinto del que EX publica para la postulación que se elige (punto 33;
# QA-014-11). Una FAQ igual a EX («Se trabaja de lunes a viernes.») no queda como faq_contradicha ni
# al preguntar cuál ni al responder lo pendiente; una distinta (8:00 a 17:00) queda registrada una
# sola vez.
@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("faq", "pregunta", "registradas"),
    [
        (
            faq_postulantes("faq-dl", "¿Qué días se trabaja?", ["dias"], "Se trabaja de lunes a viernes."),
            "¿qué días se trabaja?",
            [],
        ),
        (FAQ_HORARIO, "¿qué horario tiene mi vacante?", ["faq_contradicha:faq-h"]),
    ],
)
async def test_v2_qa_con_varias_postulaciones_solo_se_registra_la_faq_distinta_de_la_elegida(
    faq, pregunta, registradas
):
    dos = listado_json(resumen_json(REF, "Analista"), resumen_json(OTRA, "Contador"))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]]))
    aclarar = await Paso(ex_v2(listado=dos).cliente(version=2), ia, version=2, activos=[REF, OTRA]).atender(
        texto(pregunta, faqs=[faq])
    )
    assert aclarar.propuesta.respuesta == chat.ACLARAR
    elegida = await Paso(
        ex_v2(contexto_json(OTRA)).cliente(version=2), ia, version=2, activos=[REF, OTRA]
    ).atender(lista(f"sel:{OTRA}", contexto=aclarar.efectos.contexto))
    assert HORARIO_EX in elegida.propuesta.respuesta
    assert faq["contenido"]["respuesta"] not in elegida.propuesta.respuesta
    fuentes = [*aclarar.propuesta.fuentes, *elegida.propuesta.fuentes]
    assert [f for f in fuentes if f.startswith("faq_contradicha:")] == registradas


# Regresión de QA (hallazgo QA-014-14): la FAQ «¿Cómo son los puestos?» → «Los puestos son de lunes a
# sábado.» afirma días de trabajo que contradicen el horario de EX («Lunes a viernes, de 9:00 a 18:00.»).
# Aunque la pregunta no nombre un dato y la IA no marque temas, no se entrega: responde EX y se registra
# (punto 33, AC-33).
@pytest.mark.asyncio
async def test_v2_qa_una_faq_con_los_dias_sin_verbo_no_reemplaza_el_horario_de_ex():
    faq = faq_postulantes(
        "faq-pu", "¿Cómo son los puestos?", ["puestos"], "Los puestos son de lunes a sábado."
    )
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿cómo son los puestos?", faqs=[faq])
    )
    assert HORARIO_EX in atencion.propuesta.respuesta
    assert faq["contenido"]["respuesta"] not in atencion.propuesta.respuesta
    assert atencion.propuesta.motivo == "postulantes:faq_contradice_ex"
    assert "faq_contradicha:faq-pu" in atencion.propuesta.fuentes


# Vecinos de QA-014-12. La FAQ del proceso que eligió la IA va aparte, junto al dato que marca, aunque la red
# no reconozca qué parte del texto responde («¿me puedes decir…?», «hola, …»): decisión del usuario, confiar
# en las FAQ que cumplen la norma.
FAQ_ENTREVISTA = faq_postulantes(
    "faq-en", "¿La entrevista es presencial o virtual?", ["entrevista"], "Las entrevistas son virtuales."
)


@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("pregunta", "faq", "temas", "bloque"),
    [
        (
            "¿qué requisitos piden y en cuánto tiempo me responden?",
            FAQ_TARDA,
            ["requisitos"],
            "✅ *Requisitos*",
        ),
        ("¿cuál es el horario y cuánto demoran en responder?", FAQ_TARDA, ["horario"], HORARIO_EX),
        (
            "¿la entrevista es presencial y cuál es el horario?",
            FAQ_ENTREVISTA,
            ["modalidad", "horario"],
            HORARIO_EX,
        ),
        ("¿me puedes decir cuál es el horario?", FAQ_TARDA, ["horario"], HORARIO_EX),
        ("hola, ¿cuál es el horario?", FAQ_OFICINA, ["horario"], HORARIO_EX),
        ("¿hay que ir a la oficina? ¿es presencial?", FAQ_OFICINA, ["modalidad"], "🏢 *Modalidad*"),
    ],
)
async def test_v2_la_faq_del_proceso_va_aparte_aunque_no_se_reconozca_la_otra_parte(
    pregunta, faq, temas, bloque
):
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=temas))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[faq])
    )
    assert bloque in atencion.propuesta.respuesta
    assert faq["contenido"]["respuesta"] in atencion.propuesta.respuesta
    assert faq["id"] in atencion.propuesta.fuentes
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)
    assert atencion.propuesta.motivo == "postulantes:vacante"


@pytest.mark.asyncio
async def test_v2_con_varias_postulaciones_la_faq_de_la_otra_duda_va_antes_de_preguntar_cual():
    dos = listado_json(resumen_json(REF, "Analista"), resumen_json(OTRA, "Contador"))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_TARDA["id"]], temas=["horario"]))
    atencion = await Paso(ex_v2(listado=dos).cliente(version=2), ia, version=2, activos=[REF, OTRA]).atender(
        texto("¿cuál es el horario y en cuánto tiempo me responden?", faqs=[FAQ_TARDA])
    )
    assert atencion.propuesta.respuesta == "Unas dos semanas.\n\n" + chat.ACLARAR
    assert atencion.efectos.contexto["pendiente"] == {"accion": "VACANTE", "temas": ["horario"]}
    assert FAQ_TARDA["id"] in atencion.propuesta.fuentes
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)


# Vecinos de QA-014-13: al elegir, la FAQ pendiente se compara con la elegida. Si EX publica lo mismo no se
# registra (y el turno queda como selección); si la otra postulación publica otro valor, sí. Lo guardado que
# no tiene forma de FAQ se ignora.
SABADOS_EX = {"vacante__ficha__horario": {"estado": "PUBLICADO", "texto": "Lunes a sábado, de 8:00 a 14:00."}}
FAQ_DIAS = faq_postulantes("faq-dl", "¿Qué días se trabaja?", ["dias"], "Se trabaja de lunes a viernes.")


@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("cambios", "registradas", "motivo"),
    [
        ({}, [], "postulantes:seleccion"),
        (SABADOS_EX, ["faq_contradicha:faq-dl"], "postulantes:faq_contradice_ex"),
    ],
)
async def test_v2_la_faq_pendiente_se_compara_con_la_postulacion_elegida(cambios, registradas, motivo):
    dos = listado_json(resumen_json(REF, "Analista"), resumen_json(OTRA, "Contador"))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_DIAS["id"]]))
    aclarar = await Paso(ex_v2(listado=dos).cliente(version=2), ia, version=2, activos=[REF, OTRA]).atender(
        texto("¿qué días se trabaja?", faqs=[FAQ_DIAS])
    )
    assert aclarar.propuesta.fuentes == []
    elegida = await Paso(
        ex_v2(contexto_json(OTRA, **cambios)).cliente(version=2), ia, version=2, activos=[REF, OTRA]
    ).atender(lista(f"sel:{OTRA}", contexto=aclarar.efectos.contexto))
    assert FAQ_DIAS["contenido"]["respuesta"] not in elegida.propuesta.respuesta
    assert [f for f in elegida.propuesta.fuentes if f.startswith("faq_contradicha:")] == registradas
    assert elegida.propuesta.motivo == motivo


@pytest.mark.asyncio
async def test_v2_una_pendiente_guardada_sin_forma_de_faq_se_ignora_al_elegir():
    contexto = {
        "pendiente": {"accion": "VACANTE", "temas": ["horario"], "comparar": ["x", {"pregunta": "¿?"}, None]}
    }
    ia = IA(SalidaPostulante(accion="DUDA"))
    elegida = await Paso(
        ex_v2(contexto_json(OTRA)).cliente(version=2), ia, version=2, activos=[REF, OTRA]
    ).atender(lista(f"sel:{OTRA}", contexto=contexto))
    assert HORARIO_EX in elegida.propuesta.respuesta
    assert elegida.propuesta.motivo == "postulantes:seleccion"
    assert not any(f.startswith("faq_contradicha:") for f in elegida.propuesta.fuentes)


# Vecinos de QA-014-14: con los días sin el verbo, la FAQ igual a EX no se registra; la que además afirma la
# modalidad se compara por partes (los días de EX son otros).
@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("faq", "pregunta", "registra"),
    [
        (
            faq_postulantes("faq-lv", "¿Cómo son los puestos?", ["puestos"], "Los puestos son de L a V."),
            "¿cómo son los puestos?",
            False,
        ),
        (
            faq_postulantes(
                "faq-ct", "¿Cómo es el trabajo?", ["trabajo"], "Es presencial, de lunes a sábado."
            ),
            "¿cómo es el trabajo?",
            True,
        ),
    ],
)
async def test_v2_los_dias_sin_verbo_en_la_faq_se_comparan_con_ex(faq, pregunta, registra):
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[faq])
    )
    assert HORARIO_EX in atencion.propuesta.respuesta
    assert faq["contenido"]["respuesta"] not in atencion.propuesta.respuesta
    assert (f"faq_contradicha:{faq['id']}" in atencion.propuesta.fuentes) is registra


# Selección escrita (punto 34, AC-22) con la FAQ pendiente (QA-014-13): escribir el título, el dato distintivo
# o la referencia elige como la lista, responde lo pendiente sin llamar a la IA y compara la FAQ con la
# elegida (una sola vez si EX publica otro valor; nada si coincide). Salir al menú, otra pregunta u otra
# opción dejan la aclaración: la comparación se descarta sin registrar.
DOS = listado_json(resumen_json(REF, "Analista"), resumen_json(OTRA, "Contador"))


async def _aclarar_con(faq, pregunta):
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]]))
    aclarar = await Paso(ex_v2(listado=DOS).cliente(version=2), ia, version=2, activos=[REF, OTRA]).atender(
        texto(pregunta, faqs=[faq])
    )
    assert aclarar.propuesta.respuesta == chat.ACLARAR and aclarar.propuesta.fuentes == []
    return aclarar.efectos.contexto


@pytest.mark.asyncio
@pytest.mark.parametrize("escrito", ["Contador", "la de contador, por favor", OTRA])
@pytest.mark.parametrize(
    ("faq", "pregunta", "registradas", "motivo"),
    [
        (FAQ_DIAS, "¿qué días se trabaja?", [], "postulantes:seleccion"),
        (
            FAQ_HORARIO,
            "¿qué horario tiene mi vacante?",
            ["faq_contradicha:faq-h"],
            "postulantes:faq_contradice_ex",
        ),
    ],
)
async def test_v2_la_seleccion_escrita_compara_la_faq_pendiente(escrito, faq, pregunta, registradas, motivo):
    contexto = await _aclarar_con(faq, pregunta)
    ia = IA(SalidaPostulante(accion="PROCESO"))
    ex = ex_v2(contexto_json(OTRA), listado=DOS)
    elegida = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF, OTRA]).atender(
        texto(escrito, contexto=contexto)
    )
    assert HORARIO_EX in elegida.propuesta.respuesta
    assert faq["contenido"]["respuesta"] not in elegida.propuesta.respuesta
    assert [f for f in elegida.propuesta.fuentes if f.startswith("faq_contradicha:")] == registradas
    assert elegida.propuesta.motivo == motivo
    assert elegida.efectos.contexto["seleccion"] == OTRA and "pendiente" not in elegida.efectos.contexto
    assert ia.contextos == []
    assert [cuerpo.get("postulacionRef") for _, cuerpo in ex.peticiones] == [None, OTRA]


@pytest.mark.asyncio
async def test_v2_la_seleccion_escrita_responde_lo_pendiente_sin_faq():
    ia = IA(SalidaPostulante(accion="ETAPA", temas=["etapa", "accion"]))
    aclarar = await Paso(ex_v2(listado=DOS).cliente(version=2), ia, version=2, activos=[REF, OTRA]).atender(
        texto("¿en qué etapa voy?")
    )
    ex = ex_v2(contexto_json(REF), listado=DOS)
    elegida = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF, OTRA]).atender(
        texto("la de Analista", contexto=aclarar.efectos.contexto)
    )
    assert "Estás en" in elegida.propuesta.respuesta
    assert elegida.propuesta.motivo == "postulantes:seleccion"
    assert elegida.efectos.contexto["seleccion"] == REF and "pendiente" not in elegida.efectos.contexto
    assert [cuerpo.get("postulacionRef") for _, cuerpo in ex.peticiones] == [None, REF]


@pytest.mark.asyncio
async def test_v2_salir_al_menu_descarta_la_comparacion_pendiente():
    contexto = await _aclarar_con(FAQ_HORARIO, "¿qué horario tiene mi vacante?")
    salida = await Paso(EXHttp().cliente(version=2), version=2, activos=[REF, OTRA]).atender(
        texto("menú", contexto=contexto)
    )
    assert salida.efectos.flujo_normal is True
    assert not any(f.startswith("faq_contradicha:") for f in salida.propuesta.fuentes)
    # Entrar en el flujo normal borra el contexto: lo pendiente y su comparación (punto 34).
    guardado = postulantes.aplicar_efectos(None, texto("menú"), salida.efectos)[2]
    assert guardado == {}
    # Una opción vieja de la lista ya no compara ni registra nada.
    elegida = await Paso(
        ex_v2(contexto_json(OTRA)).cliente(version=2), IA(), version=2, activos=[REF, OTRA]
    ).atender(lista(f"sel:{OTRA}", contexto=guardado))
    assert not any(f.startswith("faq_contradicha:") for f in elegida.propuesta.fuentes)
    assert elegida.propuesta.motivo == "postulantes:seleccion"


@pytest.mark.asyncio
async def test_v2_otra_pregunta_descarta_la_comparacion_pendiente():
    contexto = await _aclarar_con(FAQ_HORARIO, "¿qué horario tiene mi vacante?")
    ia = IA(SalidaPostulante(accion="VACANTE", temas=["remuneracion"], postulacion=OTRA))
    otra = await Paso(
        ex_v2(contexto_json(OTRA), listado=DOS).cliente(version=2), ia, version=2, activos=[REF, OTRA]
    ).atender(texto("¿y cuánto pagan en Contador?", contexto=contexto))
    assert len(ia.contextos) == 1
    assert "8:00 a 17:00" not in otra.propuesta.respuesta
    assert not any(f.startswith("faq_contradicha:") for f in otra.propuesta.fuentes)
    assert "pendiente" not in otra.efectos.contexto


@pytest.mark.asyncio
async def test_v2_otra_opcion_de_la_lista_descarta_la_comparacion_pendiente():
    contexto = await _aclarar_con(FAQ_HORARIO, "¿qué horario tiene mi vacante?")
    dudas = await Paso(EXHttp().cliente(version=2), version=2, activos=[REF, OTRA]).atender(
        lista("dudas", contexto=contexto)
    )
    assert "comparar" not in dudas.efectos.contexto["pendiente"]
    assert not any(f.startswith("faq_contradicha:") for f in dudas.propuesta.fuentes)


# Regresión de QA (hallazgo QA-014-15, variante de QA-014-12): «cuándo me responden» es una forma habitual
# de preguntar cuánto tarda el proceso (DURACION la nombra). Junto a un dato de la vacante que marca la IA,
# el dato lo da EX y la FAQ aprobada se responde tal cual en su propio bloque (punto 10, AC-07), sin
# registro.
@pytest.mark.asyncio
@pytest.mark.parametrize(
    "pregunta",
    [
        "¿cuál es el horario y cuándo me responden?",
        "¿cuándo me responden y cuál es el horario?",
        "¿cuál es el horario? ¿cuándo me responden?",
    ],
)
async def test_v2_qa_cuando_me_responden_junto_al_dato_tambien_entrega_la_faq(pregunta):
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_TARDA["id"]], temas=["horario"]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[FAQ_TARDA])
    )
    assert HORARIO_EX in atencion.propuesta.respuesta
    assert FAQ_TARDA["contenido"]["respuesta"] in atencion.propuesta.respuesta
    assert FAQ_TARDA["id"] in atencion.propuesta.fuentes
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)


# Regresión de QA (hallazgo QA-014-16): una FAQ de otro asunto del proceso que responde con un rango de
# días («¿Qué días hay entrevistas?» → «De lunes a viernes.») no afirma el horario de la vacante aunque la
# pregunta no lleve determinante: se entrega tal cual (punto 12, AC-07) y no queda como faq_contradicha
# (punto 33), sea cual sea el horario que EX publica.
@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("pregunta", "respuesta"),
    [
        ("¿Qué días hay entrevistas?", "De lunes a viernes."),
        ("¿Qué días hay capacitación?", "De lunes a sábado."),
    ],
)
@pytest.mark.parametrize("horario", [None, "Lunes a sábado, de 14:00 a 22:00."])
async def test_v2_qa_los_dias_de_otro_asunto_no_reemplazan_la_faq(pregunta, respuesta, horario):
    faq = faq_postulantes("faq-od", pregunta, ["dias"], respuesta)
    cambios = {"vacante__ficha__horario": {"estado": "PUBLICADO", "texto": horario}} if horario else {}
    ex = ex_v2(contexto_json(REF, **cambios), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta.lower(), faqs=[faq])
    )
    assert respuesta in atencion.propuesta.respuesta
    assert "*Horario*" not in atencion.propuesta.respuesta
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)


# Vecinos de QA-014-15: otras formas de «cuándo me responden» junto a un dato que marca la IA. El dato lo da
# EX y la FAQ de cuánto tarda que eligió la IA va tal cual en su propio bloque, sin registro.
@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("pregunta", "temas", "bloque"),
    [
        ("¿qué requisitos piden y cuándo me avisan?", ["requisitos"], "✅ *Requisitos*"),
        ("¿qué requisitos piden y cuándo me contactan?", ["requisitos"], "✅ *Requisitos*"),
        ("¿cuál es el horario y cuándo sabré si quedé?", ["horario"], HORARIO_EX),
    ],
)
async def test_v2_cuando_me_avisan_junto_al_dato_tambien_entrega_la_faq(pregunta, temas, bloque):
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_TARDA["id"]], temas=temas))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[FAQ_TARDA])
    )
    assert bloque in atencion.propuesta.respuesta
    assert FAQ_TARDA["contenido"]["respuesta"] in atencion.propuesta.respuesta
    assert FAQ_TARDA["id"] in atencion.propuesta.fuentes
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)


# Vecinos de QA-014-16: la FAQ de otro asunto, nombrado sin determinante en su pregunta, se entrega tal cual
# aunque EX publique otro horario; junto al horario de la vacante que marca la IA, va en su propio bloque.
@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("pregunta", "respuesta"),
    [
        ("¿Qué horario hay para entrevistas?", "De 9:00 a 13:00."),
        ("¿Qué días son las clases?", "De lunes a viernes."),
        ("¿Qué días abren?", "De lunes a viernes."),
    ],
)
async def test_v2_el_horario_de_otro_asunto_no_reemplaza_la_faq(pregunta, respuesta):
    faq = faq_postulantes("faq-oa", pregunta, ["dias", "horario"], respuesta)
    cambios = {
        "vacante__ficha__horario": {"estado": "PUBLICADO", "texto": "Lunes a sábado, de 14:00 a 22:00."}
    }
    ex = ex_v2(contexto_json(REF, **cambios), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta.lower(), faqs=[faq])
    )
    assert atencion.propuesta.respuesta == respuesta + "\n\n" + chat.ELEGIR
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)


@pytest.mark.asyncio
async def test_v2_los_dias_de_las_entrevistas_van_aparte_del_horario_de_la_vacante():
    faq = faq_postulantes("faq-od", "¿Qué días hay entrevistas?", ["entrevistas"], "De martes a jueves.")
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=["horario"]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿cuál es el horario y qué días hay entrevistas?", faqs=[faq])
    )
    assert HORARIO_EX in atencion.propuesta.respuesta
    assert "De martes a jueves." in atencion.propuesta.respuesta
    assert faq["id"] in atencion.propuesta.fuentes
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)


# Observación de QA sobre la selección escrita: con la aclaración pendiente, pedir una persona es PERSONA
# (punto 11) aunque una vacante se llame «Asesor de Ventas»; lo decide la IA o, sin ella, el respaldo.
# Escribir el título sí la elige.
ASESORES = listado_json(resumen_json(REF, "Asesor de Ventas"), resumen_json(OTRA, "Contador"))


async def _aclarar_entre_asesores():
    ia = IA(SalidaPostulante(accion="ETAPA", temas=["etapa", "accion"]))
    aclarar = await Paso(
        ex_v2(listado=ASESORES).cliente(version=2), ia, version=2, activos=[REF, OTRA]
    ).atender(texto("¿en qué etapa voy?"))
    assert chat.ACLARAR in aclarar.propuesta.respuesta
    return aclarar.efectos.contexto


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "escrito",
    ["quiero un asesor", "un asesor por favor", "quiero hablar con un asesor", "alguien del equipo"],
)
@pytest.mark.parametrize("salida", [SalidaPostulante(accion="PERSONA"), None])
async def test_v2_pedir_un_asesor_con_la_aclaracion_pendiente_es_persona(escrito, salida):
    contexto = await _aclarar_entre_asesores()
    ia = IA(salida)
    ex = ex_v2(listado=ASESORES)
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF, OTRA]).atender(
        texto(escrito, contexto=contexto)
    )
    assert atencion.propuesta.derivar and atencion.propuesta.respuesta == menu.PERSONA
    assert len(ia.contextos) == 1
    assert "seleccion" not in (atencion.efectos.contexto or {})
    assert all(cuerpo.get("postulacionRef") is None for _, cuerpo in ex.peticiones)


@pytest.mark.asyncio
@pytest.mark.parametrize("salida", [SalidaPostulante(accion="PERSONA"), None])
async def test_v2_pedir_un_asesor_sin_aclaracion_es_persona(salida):
    ia = IA(salida)
    atencion = await Paso(
        ex_v2(listado=ASESORES).cliente(version=2), ia, version=2, activos=[REF, OTRA]
    ).atender(texto("quiero hablar con un asesor"))
    assert atencion.propuesta.derivar and atencion.propuesta.respuesta == menu.PERSONA


@pytest.mark.asyncio
async def test_v2_escribir_el_titulo_del_asesor_elige_esa_postulacion():
    contexto = await _aclarar_entre_asesores()
    ia = IA(SalidaPostulante(accion="PERSONA"))
    ex = ex_v2(contexto_json(REF), listado=ASESORES)
    elegida = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF, OTRA]).atender(
        texto("la de Asesor de Ventas", contexto=contexto)
    )
    assert "Estás en" in elegida.propuesta.respuesta
    assert elegida.efectos.contexto["seleccion"] == REF and ia.contextos == []


# Regresión de QA (hallazgo QA-014-17): una FAQ de otro asunto («¿Hay capacitación?») cuya respuesta da el
# horario del puesto no se entrega tal cual a un postulante cuya vacante publica otro horario: manda EX y la
# contradicción se registra (punto 33, AC-33).
@pytest.mark.asyncio
async def test_v2_qa_el_horario_del_puesto_en_una_faq_de_capacitacion_no_se_entrega():
    faq = faq_postulantes(
        "faq-cap", "¿Hay capacitación?", ["capacitacion"], "Sí. El puesto es de lunes a viernes."
    )
    cambios = {
        "vacante__ficha__horario": {"estado": "PUBLICADO", "texto": "Lunes a sábado, de 14:00 a 22:00."}
    }
    ex = ex_v2(contexto_json(REF, **cambios), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿hay capacitación?", faqs=[faq])
    )
    assert "El puesto es de lunes a viernes." not in atencion.propuesta.respuesta
    assert f"faq_contradicha:{faq['id']}" in atencion.propuesta.fuentes


# Regresión de QA (hallazgo QA-014-18): la FAQ de las tallas del uniforme («S-M-L») se entrega tal cual: no
# afirma un horario, no se cambia por el horario de EX ni se registra como contradicha.
@pytest.mark.asyncio
async def test_v2_qa_la_faq_de_tallas_se_entrega_tal_cual():
    faq = faq_postulantes("faq-u", "¿Dan uniforme para trabajar?", ["uniforme"], "Sí, en tallas S-M-L.")
    cambios = {
        "vacante__ficha__horario": {"estado": "PUBLICADO", "texto": "Lunes a sábado, de 14:00 a 22:00."}
    }
    ex = ex_v2(contexto_json(REF, **cambios), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿dan uniforme?", faqs=[faq])
    )
    assert atencion.propuesta.respuesta == "Sí, en tallas S-M-L.\n\n" + chat.ELEGIR
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)


# Regresión de QA (hallazgo QA-014-19, variante de QA-014-15): «y para cuándo me responden» junto a un dato
# que marca la IA: el dato lo da EX y la FAQ de cuánto tarda va tal cual en su propio bloque, sin registro.
@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("pregunta", "temas", "bloque"),
    [
        ("¿cuál es el horario y para cuándo me responden?", ["horario"], HORARIO_EX),
        ("¿qué requisitos piden y para cuándo me avisan?", ["requisitos"], "✅ *Requisitos*"),
    ],
)
async def test_v2_qa_para_cuando_me_responden_junto_al_dato_tambien_entrega_la_faq(pregunta, temas, bloque):
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_TARDA["id"]], temas=temas))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[FAQ_TARDA])
    )
    assert bloque in atencion.propuesta.respuesta
    assert FAQ_TARDA["contenido"]["respuesta"] in atencion.propuesta.respuesta
    assert FAQ_TARDA["id"] in atencion.propuesta.fuentes
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)


# Regresión de QA (hallazgo QA-014-20): la FAQ de la inducción con su propia hora («El primer día que
# empiezas a trabajar, de 9:00 a 11:00.») se entrega tal cual a un postulante cuya vacante publica otro
# horario: no se cambia por el horario de EX ni se registra como contradicha (punto 12, AC-07).
@pytest.mark.asyncio
async def test_v2_qa_la_faq_de_la_induccion_con_su_hora_se_entrega_tal_cual():
    respuesta = "El primer día que empiezas a trabajar, de 9:00 a 11:00."
    faq = faq_postulantes("faq-ind", "¿Cuándo es la inducción?", ["induccion"], respuesta)
    cambios = {
        "vacante__ficha__horario": {"estado": "PUBLICADO", "texto": "Lunes a sábado, de 14:00 a 22:00."}
    }
    ex = ex_v2(contexto_json(REF, **cambios), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿cuándo es la inducción?", faqs=[faq])
    )
    assert atencion.propuesta.respuesta == respuesta + "\n\n" + chat.ELEGIR
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)


# Regresión de QA (hallazgo QA-014-21): «y hasta cuándo me responden» junto a un dato que marca la IA: el
# dato lo da EX y la FAQ de cuánto tarda va tal cual en su propio bloque, sin registro (punto 10, AC-07).
@pytest.mark.asyncio
async def test_v2_qa_hasta_cuando_me_responden_junto_al_dato_tambien_entrega_la_faq():
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_TARDA["id"]], temas=["horario"]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿cuál es el horario y hasta cuándo me responden?", faqs=[FAQ_TARDA])
    )
    assert HORARIO_EX in atencion.propuesta.respuesta
    assert FAQ_TARDA["contenido"]["respuesta"] in atencion.propuesta.respuesta
    assert FAQ_TARDA["id"] in atencion.propuesta.fuentes
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)


# Regresión de QA (hallazgo QA-014-22): la FAQ de la capacitación que también dice el horario de trabajo
# («Cuando trabajes con nosotros, tu horario será de lunes a viernes de 9:00 a 18:00.») no se entrega a un
# postulante cuya vacante publica otro horario: responde EX y la contradicción queda registrada; junto al
# horario que marca la IA, el mensaje no lleva los dos horarios (punto 33, AC-33).
@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("pregunta", "temas"),
    [
        ("¿cuánto dura la capacitación?", []),
        ("¿cuánto dura la capacitación y cuál es el horario?", ["horario"]),
    ],
)
async def test_v2_qa_la_faq_con_el_horario_de_trabajo_tras_cuando_trabajes_no_se_entrega(pregunta, temas):
    respuesta = (
        "Una semana. Cuando trabajes con nosotros, tu horario será de lunes a viernes de 9:00 a 18:00."
    )
    faq = faq_postulantes("faq-capd", "¿Cuánto dura la capacitación?", ["capacitacion"], respuesta)
    cambios = {
        "vacante__ficha__horario": {"estado": "PUBLICADO", "texto": "Lunes a sábado, de 14:00 a 22:00."}
    }
    ex = ex_v2(contexto_json(REF, **cambios), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=temas))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[faq])
    )
    assert "Lunes a sábado, de 14:00 a 22:00." in atencion.propuesta.respuesta
    assert "de lunes a viernes de 9:00 a 18:00" not in atencion.propuesta.respuesta
    assert f"faq_contradicha:{faq['id']}" in atencion.propuesta.fuentes


# Regresión de QA (hallazgo QA-014-24): «y hasta cuándo tendré respuesta» junto al dato que marca la IA: el
# dato lo da EX y la FAQ de cuánto tarda va tal cual en su propio bloque, como con «y cuándo tendré respuesta»
# (punto 10, AC-07).
@pytest.mark.asyncio
async def test_v2_qa_hasta_cuando_tendre_respuesta_junto_al_dato_tambien_entrega_la_faq():
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_TARDA["id"]], temas=["horario"]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿cuál es el horario y hasta cuándo tendré respuesta?", faqs=[FAQ_TARDA])
    )
    assert HORARIO_EX in atencion.propuesta.respuesta
    assert FAQ_TARDA["contenido"]["respuesta"] in atencion.propuesta.respuesta
    assert FAQ_TARDA["id"] in atencion.propuesta.fuentes


# Regresión de QA (hallazgo QA-014-25): la FAQ de la entrevista que cumple la norma («Sí. Si trabajas, puedes
# elegir una entrevista de 18:00 a 20:00.») se entrega tal cual a un postulante cuya vacante publica otro
# horario: no responde EX con el horario de la vacante ni queda registrada como contradicción (punto 12,
# AC-07; punto 33, AC-33).
@pytest.mark.asyncio
async def test_v2_qa_la_faq_de_la_entrevista_con_si_trabajas_se_entrega_tal_cual():
    respuesta = "Sí. Si trabajas, puedes elegir una entrevista de 18:00 a 20:00."
    faq = faq_postulantes(
        "faq-entr", "¿Puedo dar la entrevista si estoy trabajando?", ["estoy trabajando"], respuesta
    )
    cambios = {
        "vacante__ficha__horario": {"estado": "PUBLICADO", "texto": "Lunes a sábado, de 14:00 a 22:00."}
    }
    ex = ex_v2(contexto_json(REF, **cambios), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=[]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿puedo dar la entrevista si estoy trabajando?", faqs=[faq])
    )
    assert respuesta in atencion.propuesta.respuesta
    assert "Lunes a sábado, de 14:00 a 22:00." not in atencion.propuesta.respuesta
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)


# Regresión de QA (hallazgo QA-014-24, forma no cubierta): «y hasta cuándo tengo que esperar» junto al dato
# que marca la IA: el dato lo da EX y la FAQ de cuánto tarda va tal cual en su propio bloque (punto 10,
# AC-07).
@pytest.mark.asyncio
async def test_v2_qa_hasta_cuando_tengo_que_esperar_junto_al_dato_tambien_entrega_la_faq():
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_TARDA["id"]], temas=["horario"]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿cuál es el horario y hasta cuándo tengo que esperar?", faqs=[FAQ_TARDA])
    )
    assert HORARIO_EX in atencion.propuesta.respuesta
    assert FAQ_TARDA["contenido"]["respuesta"] in atencion.propuesta.respuesta
    assert FAQ_TARDA["id"] in atencion.propuesta.fuentes


# Regresión de QA (hallazgo QA-014-25, corrección parcial): la FAQ de la entrevista que cumple la norma y
# omite el asunto de su pregunta («Sí. Si trabajas, puede ser virtual.») se entrega tal cual a un postulante
# cuya vacante es presencial: no responde EX con la modalidad de la vacante ni queda registrada como
# contradicción (punto 12, AC-07; punto 33, AC-33).
@pytest.mark.asyncio
async def test_v2_qa_la_faq_de_la_entrevista_con_si_trabajas_y_sujeto_omitido_se_entrega_tal_cual():
    respuesta = "Sí. Si trabajas, puede ser virtual."
    faq = faq_postulantes(
        "faq-entr2", "¿Puedo dar la entrevista si estoy trabajando?", ["estoy trabajando"], respuesta
    )
    cambios = {"vacante__ficha__modalidad": {"estado": "PUBLICADO", "texto": "Presencial"}}
    ex = ex_v2(contexto_json(REF, **cambios), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=[]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿puedo dar la entrevista si estoy trabajando?", faqs=[faq])
    )
    assert respuesta in atencion.propuesta.respuesta
    assert "Presencial" not in atencion.propuesta.respuesta
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)


# Regresión de QA (hallazgo QA-014-26): «y cuánto tengo que esperar» junto al dato que marca la IA: el dato lo
# da EX y la FAQ de cuánto tarda va tal cual en su propio bloque, como con «cuánto tiempo» (punto 10, AC-07).
@pytest.mark.asyncio
async def test_v2_qa_cuanto_tengo_que_esperar_junto_al_dato_tambien_entrega_la_faq():
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_TARDA["id"]], temas=["horario"]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿cuál es el horario y cuánto tengo que esperar?", faqs=[FAQ_TARDA])
    )
    assert HORARIO_EX in atencion.propuesta.respuesta
    assert FAQ_TARDA["contenido"]["respuesta"] in atencion.propuesta.respuesta
    assert FAQ_TARDA["id"] in atencion.propuesta.fuentes


# Regresión de QA (hallazgo QA-014-27): la IA marca el plazo en una DUDA con la FAQ de cuánto tarda y la
# persona nombra la prueba con una relativa («la prueba que me enviaron»): el plazo de la prueba lo da EX y la
# FAQ va aparte, como sin la relativa (punto 37, AC-41; punto 10, AC-07).
@pytest.mark.asyncio
async def test_v2_qa_el_plazo_de_la_prueba_que_me_enviaron_lo_da_ex_junto_a_la_faq():
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_TARDA["id"]], temas=["plazos"]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(
            "¿hasta cuándo puedo dar la prueba que me enviaron y cuánto tarda el proceso?",
            faqs=[FAQ_TARDA],
        )
    )
    assert [cuerpo.get("postulacionRef") for _, cuerpo in ex.peticiones] == [None, REF]
    assert "90 minutos" in atencion.propuesta.respuesta
    assert FAQ_TARDA["contenido"]["respuesta"] in atencion.propuesta.respuesta


# Vecinos de QA-014-27 (puerta de la IA): el plazo que marca la IA en una DUDA lo da EX si el texto nombra la
# tarea, aunque la red lea un aviso de la empresa («hasta cuándo salen los resultados de la prueba»), y la
# FAQ de cuánto tarda va en su bloque; sin la tarea («hasta cuándo me responden»), el plazo de la IA no
# cuenta: EX da el dato y la FAQ responde lo demás (AC-07).
@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("pregunta", "con_plazo"),
    [
        ("¿cuál es el horario y hasta cuándo salen los resultados de la prueba?", True),
        ("¿cuál es el horario y hasta cuándo me responden?", False),
    ],
)
async def test_v2_el_plazo_que_marca_la_ia_no_se_descarta_por_un_aviso(pregunta, con_plazo):
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_TARDA["id"]], temas=["horario", "plazos"]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[FAQ_TARDA])
    )
    assert HORARIO_EX in atencion.propuesta.respuesta
    assert ("90 minutos" in atencion.propuesta.respuesta) is con_plazo
    assert FAQ_TARDA["contenido"]["respuesta"] in atencion.propuesta.respuesta
    assert FAQ_TARDA["id"] in atencion.propuesta.fuentes


# Regresión de QA (hallazgo QA-014-25, segunda corrección parcial): la FAQ de la entrevista que cumple la
# norma y nombra el horario actual de la persona («Si trabajas, dinos tu horario y la programamos fuera de
# él.») o la hora de la entrevista («coordinamos un horario después de las 18:00») se entrega tal cual: no
# responde EX con el horario de la vacante ni queda registrada como contradicción (punto 12, AC-07; punto 33,
# AC-33).
@pytest.mark.asyncio
@pytest.mark.parametrize(
    "respuesta",
    [
        "Sí. Si trabajas, dinos tu horario y la programamos fuera de él.",
        "Sí. Si trabajas, coordinamos un horario después de las 18:00.",
    ],
)
async def test_v2_qa_la_faq_de_la_entrevista_con_el_horario_de_la_persona_se_entrega_tal_cual(respuesta):
    faq = faq_postulantes(
        "faq-entr3", "¿Puedo dar la entrevista si estoy trabajando?", ["estoy trabajando"], respuesta
    )
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=[]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿puedo dar la entrevista si estoy trabajando?", faqs=[faq])
    )
    assert respuesta in atencion.propuesta.respuesta
    assert HORARIO_EX not in atencion.propuesta.respuesta
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)


# Regresión de QA (hallazgo QA-014-26, corrección parcial): «y cuánto más tengo que esperar» junto al dato que
# marca la IA: el dato lo da EX y la FAQ de cuánto tarda va tal cual en su propio bloque (punto 10, AC-07).
@pytest.mark.asyncio
async def test_v2_qa_cuanto_mas_tengo_que_esperar_junto_al_dato_tambien_entrega_la_faq():
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_TARDA["id"]], temas=["horario"]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿cuál es el horario y cuánto más tengo que esperar?", faqs=[FAQ_TARDA])
    )
    assert HORARIO_EX in atencion.propuesta.respuesta
    assert FAQ_TARDA["contenido"]["respuesta"] in atencion.propuesta.respuesta
    assert FAQ_TARDA["id"] in atencion.propuesta.fuentes


# Regresión de QA (hallazgo QA-014-27, puerta de la IA, corrección parcial): la IA marca el plazo en una DUDA
# con la FAQ de cuánto tarda y la persona nombra el plazo de la prueba como «hasta qué fecha» o «para cuándo
# tengo que entregar»: el plazo lo da EX y la FAQ va aparte, como con «hasta cuándo» o «hasta qué día» (punto
# 37, AC-41; punto 10, AC-07).
@pytest.mark.asyncio
@pytest.mark.parametrize(
    "pregunta",
    [
        "¿hasta qué fecha puedo dar la prueba y cuánto tarda el proceso?",
        "¿para cuándo tengo que entregar la prueba y cuánto tarda el proceso?",
    ],
)
async def test_v2_qa_el_plazo_que_marca_la_ia_con_hasta_que_fecha_lo_da_ex_junto_a_la_faq(pregunta):
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_TARDA["id"]], temas=["plazos"]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[FAQ_TARDA])
    )
    assert [cuerpo.get("postulacionRef") for _, cuerpo in ex.peticiones] == [None, REF]
    assert "90 minutos" in atencion.propuesta.respuesta
    assert FAQ_TARDA["contenido"]["respuesta"] in atencion.propuesta.respuesta


# Regla simple de la DUDA (decisión del usuario: confiar en las FAQ que cumplen la norma). Una FAQ de la
# entrevista con «si trabajas» y una hora o una modalidad, sin marcador explícito de la vacante, es del
# proceso: se entrega tal cual y no se registra, sea cual sea lo que publica EX (QA-014-25). Con el posesivo y
# su valor («tu sede es…») es de vacante: responde EX y, si dice otro valor, se registra.
@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("respuesta", "entrega"),
    [
        ("Sí. Si trabajas, te damos otra hora: de 19:00 a 21:00.", True),
        ("Sí. Si trabajas, es virtual.", True),
        ("Sí. Si trabajas, tu sede es la de San Isidro.", False),
    ],
)
async def test_v2_la_faq_con_si_trabajas_solo_es_de_vacante_con_un_marcador_explicito(respuesta, entrega):
    faq = faq_postulantes(
        "faq-entr4", "¿Puedo dar la entrevista si estoy trabajando?", ["estoy trabajando"], respuesta
    )
    cambios = {
        "vacante__ficha__modalidad": {"estado": "PUBLICADO", "texto": "Presencial"},
        "vacante__ficha__ubicacion": {"estado": "PUBLICADO", "texto": "Av. Larco 100, Miraflores"},
    }
    ex = ex_v2(contexto_json(REF, **cambios), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=[]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿puedo dar la entrevista si estoy trabajando?", faqs=[faq])
    )
    assert (respuesta in atencion.propuesta.respuesta) is entrega
    assert any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes) is not entrega
    if not entrega:
        assert (
            "Miraflores" in atencion.propuesta.respuesta and "San Isidro" not in atencion.propuesta.respuesta
        )


# QA-014-26 de raíz: la FAQ de cuánto tarda que eligió la IA va aparte junto al dato que marca, aunque la red
# no reconozca cómo se preguntó esa parte («cuánto más», «en cuántos días sale el resultado»).
@pytest.mark.asyncio
@pytest.mark.parametrize(
    "pregunta",
    [
        "¿cuál es el horario y en cuántos días sale el resultado?",
        "¿cuál es el horario y cuánto tiempo más tengo que esperar?",
        "¿cuál es el horario y cuánto falta?",
    ],
)
async def test_v2_la_faq_de_cuanto_tarda_va_aparte_aunque_no_se_reconozca_la_otra_parte(pregunta):
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_TARDA["id"]], temas=["horario"]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[FAQ_TARDA])
    )
    assert atencion.propuesta.respuesta == (
        "*Vacante de prueba* 💼\n\n🕘 *Horario*\nLunes a viernes, de 9:00 a 18:00.\n\nUnas dos semanas."
    )
    assert FAQ_TARDA["id"] in atencion.propuesta.fuentes
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)


# QA-014-27 de raíz (puerta de la IA): el plazo que marca la IA en una DUDA lo da EX con cualquier forma de
# nombrarlo; solo se descarta si su cláusula nombra otro asunto, como cuánto tarda el proceso (AC-07).
@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("pregunta", "con_plazo"),
    [
        ("¿hasta qué fecha tengo para la evaluación y cuánto tarda el proceso?", True),
        ("¿hasta cuándo es la prueba que me confirmaron?", True),
        ("¿cuánto tarda el proceso?", False),
    ],
)
async def test_v2_el_plazo_que_marca_la_ia_solo_se_descarta_con_otro_asunto(pregunta, con_plazo):
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_TARDA["id"]], temas=["plazos"]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[FAQ_TARDA])
    )
    assert ("90 minutos" in atencion.propuesta.respuesta) is con_plazo
    assert FAQ_TARDA["contenido"]["respuesta"] in atencion.propuesta.respuesta
    assert ([REF] if con_plazo else []) == [c.get("postulacionRef") for _, c in ex.peticiones][1:]


# Regresión de QA (hallazgo QA-014-28): una FAQ con el posesivo y «laboral» («Tu horario laboral será de
# 8:00 a 17:00.») afirma el horario de la vacante: no se entrega, responde EX y, como dice otro valor, queda
# registrada (punto 33, AC-33).
@pytest.mark.asyncio
async def test_v2_qa_la_faq_con_tu_horario_laboral_no_reemplaza_el_horario_de_ex():
    faq = faq_postulantes(
        "faq-lab", "¿Hay capacitación?", ["capacitacion"], "Sí. Tu horario laboral será de 8:00 a 17:00."
    )
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=[]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿hay capacitación?", faqs=[faq])
    )
    assert HORARIO_EX in atencion.propuesta.respuesta
    assert "8:00 a 17:00" not in atencion.propuesta.respuesta
    assert "faq_contradicha:faq-lab" in atencion.propuesta.fuentes


# Regresión de QA (hallazgo QA-014-29): la FAQ del proceso «Cada vacante tiene sus propios requisitos;
# revísalos en el portal.» se entrega tal cual y no queda registrada como contradicción (punto 12, AC-07;
# punto 33, AC-33).
@pytest.mark.asyncio
async def test_v2_qa_la_faq_que_remite_a_cada_vacante_se_entrega_sin_registro():
    respuesta = "Cada vacante tiene sus propios requisitos; revísalos en el portal."
    faq = faq_postulantes("faq-exp", "¿Necesito experiencia para postular?", ["experiencia"], respuesta)
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=[]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿necesito experiencia para postular?", faqs=[faq])
    )
    assert respuesta in atencion.propuesta.respuesta
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)


# Regresión de QA (hallazgo QA-014-30, puerta de la IA): la IA elige la FAQ de cuánto tarda y marca el plazo
# ante «¿cuánto tiempo tengo para hacer la prueba?»: el plazo lo da EX (no «Unas dos semanas.» como si fuera
# el plazo) y la FAQ del proceso va aparte (punto 37, AC-41; punto 10, AC-07).
@pytest.mark.asyncio
@pytest.mark.parametrize(
    "pregunta",
    [
        "¿cuánto tiempo tengo para hacer la prueba?",
        "¿cuánto tiempo tengo para dar la prueba y cuánto tarda el proceso?",
    ],
)
async def test_v2_qa_cuanto_tiempo_tengo_para_la_prueba_lo_da_ex(pregunta):
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_TARDA["id"]], temas=["plazos"]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta, faqs=[FAQ_TARDA])
    )
    assert [cuerpo.get("postulacionRef") for _, cuerpo in ex.peticiones] == [None, REF]
    assert "90 minutos" in atencion.propuesta.respuesta
    assert FAQ_TARDA["contenido"]["respuesta"] in atencion.propuesta.respuesta


# Regresión de QA (hallazgo QA-014-30, puerta de la IA): «¿La capacitación es presencial? ¿Y el puesto?» con
# la FAQ de la capacitación y la modalidad marcada por la IA: la modalidad de la vacante la da EX y la FAQ
# del proceso va en su propio bloque (punto 10, AC-36; punto 33).
@pytest.mark.asyncio
async def test_v2_qa_y_el_puesto_tras_otro_asunto_conserva_el_tema_de_la_ia():
    faq = faq_postulantes(
        "faq-cap", "¿Cómo es la capacitación?", ["capacitacion"], "Es presencial, dura una semana."
    )
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=["modalidad"]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿la capacitación es presencial? ¿y el puesto?", faqs=[faq])
    )
    assert "🏢 *Modalidad*" in atencion.propuesta.respuesta
    assert faq["contenido"]["respuesta"] in atencion.propuesta.respuesta


# Regresión de QA (hallazgo QA-014-31): la FAQ del proceso que eligió la IA junto al dato que marca se entrega
# siempre (decisión del usuario). Si el bloque de EX y la FAQ no caben juntos en 1024 caracteres, la FAQ no se
# pierde en silencio: llega en la misma respuesta o al pulsar «Ver más» (punto 10, AC-07; punto 35, AC-35).
REQUISITOS_LARGOS = (
    "Secundaria completa, experiencia mínima de seis meses en atención al cliente o ventas, manejo de "
    "Excel a nivel intermedio, disponibilidad para trabajar en turnos rotativos, buena comunicación "
    "oral y escrita, vivir cerca de la sede o tener facilidad de transporte, contar con DNI vigente, "
    "certificado de antecedentes policiales, conocimientos básicos de sistemas de gestión de clientes, "
    "capacidad para trabajar en equipo y bajo presión, orientación al detalle y a resultados, "
    "disponibilidad inmediata para iniciar la capacitación presencial obligatoria de una semana."
)
FAQ_PROCESO_LARGA = faq_postulantes(
    "faq-pr",
    "¿Cómo es el proceso?",
    ["proceso"],
    "Primero revisamos tu CV. Si cumples el perfil, te enviamos una prueba en línea por el portal. "
    "Luego te invitamos a una entrevista virtual con el equipo de selección. Si pasas la entrevista, "
    "te pedimos tus documentos y coordinamos tu ingreso. En cada paso te avisamos por aquí; no tienes "
    "que escribirnos para saber si avanzaste. Si tienes una duda puntual sobre tu caso, elige «Hablar "
    "con alguien» en «Ver opciones» y una persona del equipo te escribe.",
)


@pytest.mark.asyncio
async def test_v2_qa_la_faq_del_proceso_que_no_cabe_junto_al_dato_no_se_pierde():
    def contexto_ex():
        return contexto_json(
            REF, vacante__ficha__requisitos={"estado": "PUBLICADO", "texto": REQUISITOS_LARGOS}
        )

    faq = FAQ_PROCESO_LARGA
    ex = ex_v2(contexto_ex(), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=["requisitos"]))
    primera = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿cuáles son los requisitos y cómo es el proceso?", faqs=[faq])
    )
    assert "✅ *Requisitos*" in primera.propuesta.respuesta
    entregada = faq["contenido"]["respuesta"] in primera.propuesta.respuesta
    if not entregada:
        botones = [b.id for b in primera.propuesta.contenido.buttons]
        assert "postulante:mas" in botones
        ex = ex_v2(contexto_ex())
        segunda = await Paso(ex.cliente(version=2), version=2, activos=[REF]).atender(
            lista("mas", contexto=primera.efectos.contexto, faqs=[faq])
        )
        entregada = faq["contenido"]["respuesta"] in segunda.propuesta.respuesta
    assert entregada


# Vecinos de QA-014-31: la FAQ del proceso que no cabe con «¿Sobre cuál…?» va con la respuesta de la
# postulación elegida (o tras «Ver más»), y la que acompaña «cómo ingresar» va en su propio bloque.
@pytest.mark.asyncio
async def test_v2_la_faq_del_proceso_que_no_cabe_con_la_pregunta_va_con_la_elegida():
    # 987 caracteres: no cabe con «¿Sobre cuál…?» en 1024.
    respuesta = "Te avisamos por aquí en cada paso del proceso. " * 21
    faq = faq_postulantes("faq-pr", "¿Cómo es el proceso?", ["proceso"], respuesta.strip())
    listado = listado_json(resumen_json(REF, "Asistente Contable"), resumen_json(OTRA, "Analista"))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=["horario"]))
    pregunta = await Paso(
        ex_v2(listado=listado).cliente(version=2), ia, version=2, activos=[REF, OTRA]
    ).atender(texto("¿cuál es el horario y cómo es el proceso?", faqs=[faq]))
    assert pregunta.propuesta.respuesta == chat.ACLARAR
    elegida = await Paso(
        ex_v2(contexto_json(REF)).cliente(version=2), version=2, activos=[REF, OTRA]
    ).atender(lista(f"sel:{REF}", contexto=pregunta.efectos.contexto, faqs=[faq]))
    assert HORARIO_EX in elegida.propuesta.respuesta
    assert "postulante:mas" in [b.id for b in elegida.propuesta.contenido.buttons]
    mas = await Paso(ex_v2().cliente(version=2), version=2, activos=[REF, OTRA]).atender(
        lista("mas", contexto=elegida.efectos.contexto, faqs=[faq])
    )
    assert faq["contenido"]["respuesta"] in mas.propuesta.respuesta and faq["id"] in mas.propuesta.fuentes


@pytest.mark.asyncio
async def test_v2_la_faq_del_proceso_va_aparte_de_como_ingresar():
    ex = ex_v2(contexto_json(REF, "fx-mismo-titulo-1"), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[FAQ_TARDA["id"]], temas=["ingreso"]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿cómo ingreso a la prueba y cuánto tarda el proceso?", faqs=[FAQ_TARDA])
    )
    assert atencion.propuesta.respuesta.startswith("*Cómo ingresar a tu prueba* 🔐\n\n👉 https://")
    assert atencion.propuesta.respuesta.endswith(f"\n\n{FAQ_TARDA['contenido']['respuesta']}")


# Regresión de QA (hallazgo QA-014-32): la FAQ del proceso que la IA elige y que nombra el dato con el
# posesivo sin darle ningún valor («¿Cómo firmo el contrato?» → «Tu contrato será enviado a tu correo para que
# lo firmes en línea.») se entrega tal cual: no se sustituye por un dato de EX ajeno a la pregunta (el tipo de
# contrato, el sueldo) ni queda registrada como contradicción (punto 12, AC-07; punto 33, AC-33).
@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("pregunta", "respuesta", "palabra"),
    [
        (
            "¿Cómo firmo el contrato?",
            "Tu contrato será enviado a tu correo para que lo firmes en línea.",
            "firmo",
        ),
        ("¿Necesito una cuenta bancaria?", "Sí. Tu sueldo será depositado en esa cuenta.", "cuenta"),
    ],
)
async def test_v2_qa_la_faq_del_proceso_con_el_posesivo_sin_valor_se_entrega(pregunta, respuesta, palabra):
    faq = faq_postulantes("faq-pos", pregunta, [palabra], respuesta)
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=[]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta.lower(), faqs=[faq])
    )
    assert respuesta in atencion.propuesta.respuesta
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)


# Regresión de QA (hallazgo QA-014-33): la FAQ del proceso que la IA elige y que nombra el dato con el
# posesivo y un predicado sin ningún valor que no es un participio («Tu contrato es digital…», «tu pago es por
# depósito en cuenta») se entrega tal cual: no se sustituye por un dato de EX ajeno a la pregunta ni queda
# registrada como contradicción (punto 12, AC-07; punto 33, AC-33).
@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("pregunta", "respuesta", "palabra"),
    [
        (
            "¿Cómo firmo el contrato?",
            "Tu contrato es digital: te llega un enlace a tu correo para firmarlo.",
            "firmo",
        ),
        ("¿Necesito una cuenta bancaria?", "Sí, tu pago es por depósito en cuenta.", "cuenta"),
    ],
)
async def test_v2_qa_la_faq_del_proceso_con_el_predicado_sin_valor_se_entrega(pregunta, respuesta, palabra):
    faq = faq_postulantes("faq-pre", pregunta, [palabra], respuesta)
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=[]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta.lower(), faqs=[faq])
    )
    assert respuesta in atencion.propuesta.respuesta
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)


# Regresión de QA (hallazgo QA-014-34): la FAQ que afirma con el posesivo un beneficio concreto («Tus
# beneficios incluyen seguro.») es de vacante: manda EX (aquí, beneficios no publicados), la FAQ no se entrega
# y la contradicción queda registrada (punto 33, AC-33).
@pytest.mark.asyncio
async def test_v2_qa_la_faq_con_un_beneficio_concreto_no_reemplaza_a_ex():
    faq = faq_postulantes("faq-seg", "¿Dan uniforme?", ["uniforme"], "Sí. Tus beneficios incluyen seguro.")
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=[]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto("¿dan uniforme?", faqs=[faq])
    )
    assert "incluyen seguro" not in atencion.propuesta.respuesta
    assert atencion.propuesta.motivo == "postulantes:faq_contradice_ex"
    assert f"faq_contradicha:{faq['id']}" in atencion.propuesta.fuentes


# Regresión de QA (hallazgo QA-014-35): la FAQ que trae un valor de la lista cerrada para un dato de la
# vacante es de vacante aunque no use el posesivo ni un marcador del trabajo, o aunque un adverbio separe
# el dato de su valor: «Sí, el contrato es indefinido.», «Sí, es 100 % remoto.», «No, tu horario será
# siempre rotativo.». Frente a EX por defecto (Presencial, Lima, lunes a viernes de 9:00 a 18:00; contrato
# y beneficios no publicados) la contradice: manda EX, la FAQ no se entrega y la contradicción queda
# registrada (punto 33, AC-33).
# Limitación conocida (decisión del usuario, ciclo 18): una FAQ sin marcador explícito que da un valor de la
# lista se entrega tal cual; la norma del equipo es no poner datos de vacante en las FAQ de postulantes.
@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("pregunta", "respuesta", "palabra"),
    [
        ("¿Puedo elegir mi turno?", "No, tu horario será siempre rotativo.", "elegir"),
        ("¿Me renuevan?", "Tu contrato será inicialmente por 3 meses y luego se evalúa.", "renuevan"),
    ],
)
async def test_v2_qa_la_faq_con_un_valor_de_la_lista_sin_marcador_no_reemplaza_a_ex(
    pregunta, respuesta, palabra
):
    faq = faq_postulantes("faq-lis", pregunta, [palabra], respuesta)
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=[]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta.lower(), faqs=[faq])
    )
    assert respuesta not in atencion.propuesta.respuesta
    assert atencion.propuesta.motivo == "postulantes:faq_contradice_ex"
    assert f"faq_contradicha:{faq['id']}" in atencion.propuesta.fuentes


# Regresión de QA (hallazgo QA-014-36): la FAQ cuya pregunta nombra un dato de la ficha pero cuya
# respuesta no trae ningún valor de la lista cerrada (remite al portal o a cada vacante) cumple la norma y
# es del proceso: la FAQ que elige la IA se entrega tal cual y no se registra ninguna contradicción (punto
# 12, AC-07; punto 33, AC-33).
@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("pregunta", "respuesta", "palabra"),
    [
        ("¿Dónde veo el horario?", "El horario de cada vacante está en el portal, en «Mis procesos».", "veo"),
        ("¿Cuál es el sueldo?", "Cada vacante tiene su propio sueldo; míralo en el portal.", "sueldo"),
        (
            "¿Qué beneficios hay?",
            "Los beneficios dependen de cada vacante; revísalos en el portal.",
            "beneficios",
        ),
        ("¿Qué tipo de contrato tendré?", "Te lo explicamos cuando te elijan.", "tipo"),
        ("¿Dónde queda la oficina?", "Te enviamos la dirección por correo antes de tu ingreso.", "queda"),
        ("¿Cómo son los puestos?", "Cada puesto tiene su propio horario y sueldo.", "puestos"),
        ("¿Cuándo empiezo?", "Te avisamos por aquí. Tu horario será el que figura en tu vacante.", "empiezo"),
    ],
)
async def test_v2_qa_la_faq_que_pregunta_por_el_dato_sin_valor_de_la_lista_se_entrega(
    pregunta, respuesta, palabra
):
    faq = faq_postulantes("faq-rem", pregunta, [palabra], respuesta)
    ex = ex_v2(contexto_json(REF), listado=listado_json(resumen_json(REF)))
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[faq["id"]], temas=[]))
    atencion = await Paso(ex.cliente(version=2), ia, version=2, activos=[REF]).atender(
        texto(pregunta.lower(), faqs=[faq])
    )
    assert respuesta in atencion.propuesta.respuesta
    assert not any(f.startswith("faq_contradicha:") for f in atencion.propuesta.fuentes)
