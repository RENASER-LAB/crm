"""Postulantes hacia eventos (spec 014) con base: el modo flujo normal y su transacción, la lista, pedir
una persona, la baja por la lista, las FAQ para postulantes, avisos y esperas a mitad de un trámite de
eventos, la selección guardada y los eventos finales de EX v2 (C-4 a C-8). EX simulado o al otro lado
de `httpx.MockTransport`; modelo doble; números ficticios."""

from datetime import timedelta

import httpx
import pytest
from postulantes_util import (
    INTERLOCUTOR,
    TELEFONO,
    EXHttp,
    anunciar,
    app_ex,
    aviso,
    evento,
    llamar,
    mensaje,
    novedad,
    revocacion,
    vinculo_ok,
)
from psycopg.types.json import Jsonb

from renaser_conversacion.agentes.coordinador import INSTRUCCIONES_POSTULANTES_VERSION
from renaser_conversacion.dominio import captacion, menu, postulantes
from renaser_conversacion.dominio import postulantes_chat as chat
from renaser_conversacion.dominio.contrato_ex import AvisoEX, RevocacionEX, SinAccesoEX
from renaser_conversacion.dominio.modelos import Propuesta, SalidaPostulante, ahora, nuevo_id
from renaser_conversacion.dominio.postulantes import PostulantesEX
from renaser_conversacion.dominio.presupuesto import SIN_PROVEEDOR
from renaser_conversacion.infraestructura.ex import ExFake
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers import envios
from renaser_conversacion.workers.cola import Cola
from renaser_conversacion.workers.envios import Despachador
from renaser_conversacion.workers.postulantes import PasoPostulantes
from renaser_conversacion.workers.retencion import Retencion
from renaser_conversacion.workers.turnos import Turnos

GENERAL = "Respuesta de la IA general de prueba."


class IA:
    """Coordinador doble: la IA general contesta un texto; la de postulantes, la salida dada."""

    nombre = "ia-doble"

    def __init__(self, salida: SalidaPostulante | None = None):
        self.salida = salida
        self.postulantes: list[dict] = []
        self.generales: list[dict] = []

    async def responder_medido(self, contexto, *, ambito=None, referencia=None, postulantes=False):
        if postulantes:
            self.postulantes.append(contexto)
            return self.salida, SIN_PROVEEDOR
        self.generales.append(contexto)
        return Propuesta(respuesta=GENERAL, motivo="modelo"), SIN_PROVEEDOR


def uno(almacen, sql, params=()):
    with almacen.conexion() as conn:
        return conn.execute(sql, params).fetchone()


def todos(almacen, sql, params=()):
    with almacen.conexion() as conn:
        return conn.execute(sql, params).fetchall()


def ejecutar(almacen, sql, params=()):
    with almacen.conexion() as conn:
        conn.execute(sql, params)


def opcion(mid: str, id_opcion: str, remitente=INTERLOCUTOR, tipo="list_reply"):
    return mensaje(
        mid,
        "Opción",
        remitente=remitente,
        tipo="interactive",
        contenido={
            "type": "interactive",
            "interactive": {"type": tipo, tipo: {"id": id_opcion, "title": "x"}},
        },
    )


async def turno(almacen, ex=None, ia=None, herramientas=None, version=1) -> bool:
    cliente = ex if isinstance(ex, ExFake) else (ex or EXHttp()).cliente(version=version)
    paso = PasoPostulantes(almacen, cliente, version=version)
    return await Turnos(almacen, ia or IA(), herramientas, paso).una_vez()


async def vinculado(almacen, *refs, mid="v1", telefono=TELEFONO):
    refs = refs or ("post-A",)
    for ref in refs:
        anunciar(almacen, telefono=telefono, ref=ref)
    almacen.ingresar([mensaje(mid, remitente=telefono[1:])])
    assert await turno(almacen, EXHttp().responder("/vinculos", vinculo_ok(*refs)))


def ultima(almacen) -> dict:
    return uno(
        almacen,
        """SELECT m.* FROM mensaje m WHERE m.direccion='SALIENTE'
        AND NOT EXISTS(SELECT 1 FROM envio e WHERE e.mensaje_id=m.id AND e.origen='POSTULACION')
        ORDER BY m.secuencia DESC LIMIT 1""",
    )


def modo(almacen, interlocutor=INTERLOCUTOR):
    return uno(
        almacen,
        """SELECT c.flujo_normal_desde, c.contexto_postulante, c.atencion FROM conversacion c
        JOIN identidad_canal i ON i.id=c.identidad_id WHERE i.interlocutor=%s""",
        (interlocutor,),
    )


# ------------------------------------------------------------------ el modo flujo normal


async def test_eventos_de_la_lista_entra_en_el_modo_y_solo_la_vuelta_explicita_sale(almacen, cuenta):
    await vinculado(almacen)
    almacen.ingresar([opcion("w2", "postulante:eventos")])
    ex, ia = EXHttp(), IA(SalidaPostulante(accion="PROCESO"))
    assert await turno(almacen, ex, ia)
    assert ultima(almacen)["texto"] == menu.SIN_EVENTOS and modo(almacen)["flujo_normal_desde"]
    # La captación pidió el nombre: el siguiente texto sigue ese recorrido (pide la ciudad), no recibe
    # novedades.
    almacen.ingresar([mensaje("w3", "Rosa Pérez")])
    assert await turno(almacen, ex, ia)
    assert ex.peticiones == [] and ia.postulantes == []
    assert ultima(almacen)["texto"] == f"¡Gracias, Rosa! {captacion.PIDE_CIUDAD}"
    desde = modo(almacen)["flujo_normal_desde"]
    assert desde is not None
    # Su ciudad cierra la captación como a cualquiera (punto 23: el flujo normal contesta).
    almacen.ingresar([mensaje("w4", "Lima")])
    assert await turno(almacen, ex, ia)
    assert captacion.YA_REGISTRADO in ultima(almacen)["texto"] and ex.peticiones == []
    # «MENÚ» otra vez: sigue en el modo y contesta el flujo normal.
    almacen.ingresar([mensaje("w5", "MENÚ")])
    assert await turno(almacen, ex, ia)
    # Ya dio su nombre en la captación: se le saluda por su nombre (no como a una desconocida).
    saludo = menu.SALUDO_CON_NOMBRE.format(nombre="Rosa")
    assert ultima(almacen)["texto"] == saludo and modo(almacen)["flujo_normal_desde"] == desde
    assert ex.peticiones == [] and ia.postulantes == []
    # Pedir su postulación explícitamente la devuelve: novedades y fuera del modo.
    almacen.ingresar([mensaje("w6", "¿Cómo va mi postulación?")])
    assert await turno(
        almacen, ex.responder("/novedades", httpx.Response(200, json={"novedades": [novedad()]})), ia
    )
    assert ultima(almacen)["texto"].startswith("*Tu proceso en RENASER* 💼")
    assert modo(almacen)["flujo_normal_desde"] is None
    ejecucion = uno(almacen, "SELECT * FROM ejecucion_ia ORDER BY created_at DESC LIMIT 1")
    assert (
        ejecucion["modelo"] == "ia-doble" and ejecucion["config_version"] == INSTRUCCIONES_POSTULANTES_VERSION
    )


async def test_una_fila_de_un_menu_anterior_saca_del_modo(almacen, cuenta):
    await vinculado(almacen)
    almacen.ingresar([mensaje("w2", "eventos")])
    assert await turno(almacen)
    assert modo(almacen)["flujo_normal_desde"] is not None
    almacen.ingresar([opcion("w3", "postulante:proceso")])
    assert await turno(almacen, EXHttp())
    assert ultima(almacen)["texto"].startswith("*Tu proceso en RENASER*")
    assert modo(almacen)["flujo_normal_desde"] is None


async def test_un_boton_general_entra_en_el_modo_y_sigue_el_flujo_de_siempre(almacen, cuenta):
    await vinculado(almacen)
    almacen.ingresar([opcion("w2", "menu:inscribir", tipo="button_reply")])
    ex = EXHttp()
    assert await turno(almacen, ex)
    assert ex.peticiones == [] and modo(almacen)["flujo_normal_desde"] is not None
    assert "Tu proceso en RENASER" not in ultima(almacen)["texto"]


async def test_el_turno_descartado_no_deja_el_modo(almacen, cuenta):
    await vinculado(almacen)
    almacen.ingresar([opcion("w2", "postulante:eventos")])
    cola = Cola(almacen)
    tomado = cola.tomar()
    propuesta, efectos = await PasoPostulantes(almacen, EXHttp().cliente()).atender(tomado)
    assert efectos.flujo_normal is True
    almacen.ingresar([mensaje("w3", "¿Sigues ahí?")])
    assert not cola.completar(tomado, propuesta, postulantes.MODELO, SIN_PROVEEDOR, efectos)
    assert modo(almacen)["flujo_normal_desde"] is None


async def test_un_numero_que_no_es_postulante_no_lee_ni_escribe_el_modo(almacen, cuenta):
    otro = "51999999201"
    almacen.ingresar([mensaje("o1", "MENÚ", remitente=otro)])
    ex = EXHttp()
    assert await turno(almacen, ex)
    almacen.ingresar([opcion("o2", "menu:eventos", remitente=otro, tipo="button_reply")])
    assert await turno(almacen, ex)
    almacen.ingresar([mensaje("o3", "Taller: tu postulación exitosa", remitente=otro)])
    assert await turno(almacen, ex)
    fila = modo(almacen, otro)
    # A EX solo se le pregunta por un anuncio que no llegó (no hay ninguno): ni vincula ni consulta nada más.
    assert fila["flujo_normal_desde"] is None and fila["contexto_postulante"] is None
    assert ex.anuncios and ex.peticiones == []


# ------------------------------------------------------------------ persona, baja y FAQ


async def test_pedir_una_persona_por_la_lista_o_escrito_pasa_al_equipo(almacen, cuenta):
    await vinculado(almacen)
    almacen.ingresar([opcion("w2", "postulante:persona")])
    assert await turno(almacen)
    assert ultima(almacen)["texto"] == menu.PERSONA and modo(almacen)["atencion"] == "PENDIENTE_HUMANO"
    assert modo(almacen)["flujo_normal_desde"] is None
    envio = uno(almacen, "SELECT * FROM envio WHERE origen='RESPUESTA' ORDER BY created_at DESC LIMIT 1")
    assert envio["derivacion"]
    ejecucion = uno(almacen, "SELECT * FROM ejecucion_ia ORDER BY created_at DESC LIMIT 1")
    assert ejecucion["motivo"] == "postulante_pide_persona"


async def test_pedir_una_persona_sin_ia_por_palabras(almacen, cuenta):
    await vinculado(almacen)
    almacen.ingresar([mensaje("w2", "me pasas con un asesor")])
    assert await turno(almacen, ia=IA(None))
    assert modo(almacen)["atencion"] == "PENDIENTE_HUMANO"
    assert uno(almacen, "SELECT motivo FROM ejecucion_ia ORDER BY created_at DESC LIMIT 1")["motivo"] == (
        "ia_no_disponible"
    )


async def test_dejar_de_recibir_por_la_lista_es_la_misma_baja_que_escribirla(almacen, cuenta):
    await vinculado(almacen)
    almacen.ingresar([opcion("w2", "postulante:baja")])
    assert (
        uno(almacen, "SELECT motivo FROM supresion WHERE interlocutor=%s", (INTERLOCUTOR,))["motivo"]
        == "BAJA"
    )
    vinculo = uno(almacen, "SELECT * FROM vinculo_postulante")
    assert vinculo["estado"] == "CERRADO" and vinculo["motivo_cierre"] == "BAJA"
    assert uno(almacen, "SELECT count(*) AS n FROM trabajo_integracion WHERE tipo='baja.ex'")["n"] == 1
    assert not await turno(almacen)  # el turno no corre para un número suprimido


async def test_las_faq_para_postulantes_solo_las_ve_la_ia_de_postulantes(almacen, cuenta):
    with almacen.conexion() as conn:
        for entidad, publico in (("faq:postulantes", "POSTULANTES"), ("faq:general", None)):
            contenido = {"type": "FAQ", "palabras": ["tarda"], "respuesta": f"Respuesta {entidad}."}
            if publico:
                contenido["publico"] = publico
            conn.execute(
                """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,contenido,published_at,
                approved_by) VALUES(%s,%s,'crm',%s,1,%s,%s,'consola')""",
                (nuevo_id(), cuenta["ambito"], entidad, Jsonb(contenido), ahora()),
            )
    await vinculado(almacen)
    faq = uno(almacen, "SELECT id FROM publicacion WHERE entidad_externa='faq:postulantes'")["id"]
    ia = IA(SalidaPostulante(accion="DUDA", fuentes=[str(faq)]))
    almacen.ingresar([mensaje("w2", "en cuánto tiempo me responden")])
    assert await turno(almacen, ia=ia)
    assert ultima(almacen)["texto"] == "Respuesta faq:postulantes.\n\nElige una opción en «Ver opciones» 👇"
    assert [f["entidad_externa"] for f in ia.postulantes[0]["faqs"]] == ["faq:postulantes"]
    # Alguien que no es postulante: la IA general no recibe esa FAQ.
    almacen.ingresar([mensaje("o1", "en cuánto tiempo me responden", remitente="51999999301")])
    assert await turno(almacen, ia=ia)
    publicaciones = [p["entidad_externa"] for p in ia.generales[-1]["publicaciones"]]
    assert "faq:postulantes" not in publicaciones and "faq:general" in publicaciones


# ------------------------------------------------------------------ avisos y esperas a mitad de un trámite


async def test_un_aviso_de_ex_a_mitad_del_tramite_no_cambia_el_modo_ni_el_ultimo_mensaje(almacen, cuenta):
    await vinculado(almacen)
    almacen.ingresar([mensaje("w2", "eventos")])
    assert await turno(almacen)
    desde = modo(almacen)["flujo_normal_desde"]
    pedido = ultima(almacen)["texto"]
    PostulantesEX(almacen).avisar(AvisoEX.model_validate(aviso()))
    assert uno(almacen, "SELECT count(*) AS n FROM envio WHERE origen='POSTULACION'")["n"] == 1
    almacen.ingresar([mensaje("w3", "Rosa Pérez")])
    tomado = Cola(almacen).tomar()
    salientes = [m["texto"] for m in tomado["historial"] if m["direccion"] == "SALIENTE"]
    assert salientes[-1] == pedido and aviso()["texto"] not in salientes
    assert modo(almacen)["flujo_normal_desde"] == desde


async def test_un_aviso_con_formato_sale_tal_cual_dentro_de_la_ventana(almacen, cuenta):
    await vinculado(almacen)
    texto = (
        "Hola, Ana 👋\n\n📌 *Asistente Contable*\nTe toca: *Prueba del puesto*\n\n"
        "👉 https://portal.renaser.example/mis-procesos\nInicia sesión y abre «Mis procesos»."
    )
    PostulantesEX(almacen).avisar(AvisoEX.model_validate(aviso(texto=texto)))
    envio = uno(almacen, "SELECT contenido FROM envio WHERE origen='POSTULACION'")
    assert envio["contenido"] == {"type": "text", "body": texto}


async def test_una_espera_nueva_en_el_modo_no_vincula_con_la_respuesta_del_tramite(almacen, cuenta):
    await vinculado(almacen, "post-A")
    almacen.ingresar([mensaje("w2", "eventos")])
    assert await turno(almacen)
    anunciar(almacen, ref="post-B")
    almacen.ingresar([mensaje("w3", "Rosa Pérez")])
    ex = EXHttp().responder("/vinculos", vinculo_ok("post-A", "post-B"))
    assert await turno(almacen, ex)
    assert ex.peticiones == [] and uno(almacen, "SELECT count(*) AS n FROM espera_postulante")["n"] == 1
    assert "Ya estamos conectados" not in ultima(almacen)["texto"]
    almacen.ingresar([mensaje("w4", "¿cómo va mi postulación?")])
    assert await turno(almacen, ex)
    assert ex.rutas() == ["/vinculos"] and "Ya estamos conectados" in ultima(almacen)["texto"]
    assert modo(almacen)["flujo_normal_desde"] is None


# ------------------------------------------------------------------ v2: selección y resultado consultable


async def test_la_seleccion_y_la_pregunta_pendiente_sobreviven_a_un_reinicio(almacen, cuenta):
    refs = ("fx-mismo-titulo-1-sel", "fx-mismo-titulo-2-sel")
    await vinculado(almacen, *refs)
    fake = ExFake(almacen, version=2)
    almacen.ingresar([mensaje("w2", "¿en qué etapa voy?")])
    assert await turno(
        almacen, fake, IA(SalidaPostulante(accion="ETAPA", temas=["etapa", "accion"])), version=2
    )
    assert ultima(almacen)["texto"] == chat.ACLARAR
    guardado = modo(almacen)["contexto_postulante"]
    assert guardado["pendiente"] == {"accion": "ETAPA", "temas": ["etapa", "accion"]}
    # Otro proceso del worker (reinicio): elige la segunda y recibe la respuesta sin repetir la pregunta.
    almacen.ingresar([opcion("w3", f"postulante:sel:{refs[1]}")])
    assert await turno(almacen, ExFake(almacen, version=2), IA(), version=2)
    assert "Estás en *Evaluación inicial*." in ultima(almacen)["texto"]
    contexto = modo(almacen)["contexto_postulante"]
    assert contexto["seleccion"] == refs[1] and "pendiente" not in contexto
    assert contexto["fuente"]["ref"] == refs[1] and contexto["fuente"]["revision"] >= 1
    # Salir al menú general borra la selección.
    almacen.ingresar([mensaje("w4", "menú")])
    assert await turno(almacen, ExFake(almacen, version=2), IA(), version=2)
    assert modo(almacen)["contexto_postulante"] is None


async def test_la_elegida_en_la_segunda_pagina_sigue_elegida_y_una_faq_no_reemplaza_su_horario(
    almacen, cuenta
):
    # Hallazgos QA-014-01 y QA-014-02 con base y el EX simulado: 10 postulaciones (9 por página).
    refs = tuple(f"pag-{i:02d}" for i in range(1, 11))
    for ref in refs:
        anunciar(almacen, ref=ref)
    almacen.ingresar([mensaje("v1")])
    # EX manda hasta 8 novedades al vincular.
    assert await turno(almacen, EXHttp().responder("/vinculos", vinculo_ok(*refs, novedades=[novedad()])))
    assert uno(almacen, "SELECT count(*) AS n FROM vinculo_postulante WHERE estado='ACTIVO'")["n"] == 10
    almacen.ingresar([mensaje("w2", "¿en qué etapa voy?")])
    etapa = IA(SalidaPostulante(accion="ETAPA", temas=["etapa", "accion"]))
    assert await turno(almacen, ExFake(almacen, version=2), etapa, version=2)
    primera = [f["id"] for f in ultima(almacen)["contenido"]["rows"]]
    assert len(primera) == 10 and primera[-1] == "postulante:mas"
    almacen.ingresar([opcion("w3", "postulante:mas")])
    assert await turno(almacen, ExFake(almacen, version=2), IA(), version=2)
    segunda = [f["id"] for f in ultima(almacen)["contenido"]["rows"]]
    [nueva] = [i for i in segunda if i not in primera]
    almacen.ingresar([opcion("w4", nueva)])
    assert await turno(almacen, ExFake(almacen, version=2), IA(), version=2)
    assert "Estás en *Prueba del puesto*." in ultima(almacen)["texto"]
    elegida = nueva.removeprefix("postulante:sel:")
    # Otro turno (y otro proceso del worker): «¿y el horario?» conserva la elegida de la segunda página.
    almacen.ingresar([mensaje("w5", "¿y el horario?")])
    horario = IA(SalidaPostulante(accion="VACANTE", temas=["horario"]))
    assert await turno(almacen, ExFake(almacen, version=2), horario, version=2)
    assert "🕘 *Horario*\nLunes a viernes, de 9:00 a 18:00." in ultima(almacen)["texto"]
    assert modo(almacen)["contexto_postulante"]["seleccion"] == elegida
    # Una FAQ para postulantes que contradice ese horario: manda el hecho de EX y la contradicción queda
    # registrada en ejecucion_ia para revisión.
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,contenido,published_at,
            approved_by) VALUES(%s,%s,'crm','faq:horario',1,%s,%s,'consola')""",
            (
                nuevo_id(),
                cuenta["ambito"],
                Jsonb(
                    {
                        "type": "FAQ",
                        "publico": "POSTULANTES",
                        "palabras": ["horario"],
                        "respuesta": "Todas las vacantes trabajan de 8:00 a 17:00.",
                        "facts": {"pregunta": "¿Qué horario tiene la vacante?"},
                    }
                ),
                ahora(),
            ),
        )
    faq = str(uno(almacen, "SELECT id FROM publicacion WHERE entidad_externa='faq:horario'")["id"])
    almacen.ingresar([mensaje("w6", "¿qué horario tiene mi vacante?")])
    duda = IA(SalidaPostulante(accion="DUDA", fuentes=[faq]))
    assert await turno(almacen, ExFake(almacen, version=2), duda, version=2)
    assert [str(f["id"]) for f in duda.postulantes[0]["faqs"]] == [faq]
    texto = ultima(almacen)["texto"]
    assert "Lunes a viernes, de 9:00 a 18:00." in texto and "8:00 a 17:00" not in texto
    ejecucion = uno(almacen, "SELECT motivo, fuentes FROM ejecucion_ia ORDER BY created_at DESC LIMIT 1")
    assert ejecucion["motivo"] == "postulantes:faq_contradice_ex"
    assert (
        ejecucion["fuentes"][0].startswith(f"ex:{elegida}:r")
        and f"faq_contradicha:{faq}" in ejecucion["fuentes"]
    )


async def test_una_opcion_ajena_no_muestra_nada(almacen, cuenta):
    await vinculado(almacen, "fx-mismo-titulo-1-propia")
    almacen.ingresar([opcion("w2", "postulante:sel:fx-mismo-titulo-2-ajena")])
    assert await turno(almacen, ExFake(almacen, version=2), IA(), version=2)
    assert ultima(almacen)["texto"] == chat.SIN_ACCESO


# ------------------------------------------------------------------ eventos finales de EX v2 (C-4 a C-8)


@pytest.fixture
def v2(almacen, cuenta):
    almacen.settings = almacen.settings.model_copy(update={"ex_version": 2})
    with app_ex(almacen, version=2) as client:
        yield client


def evento_de(almacen, evento_id):
    return uno(almacen, "SELECT * FROM evento_resultado_ex WHERE evento_id=%s", (evento_id,))


def despachar(almacen) -> MetaFake:
    canal = MetaFake()
    while Despachador(almacen, canal).una_vez():
        pass
    return canal


def estado_envio(almacen, registro) -> str:
    return uno(almacen, "SELECT estado FROM envio WHERE id=%s", (registro["envio_id"],))["estado"]


async def test_resultado_repetido_deja_un_solo_aviso_y_cierra_el_vinculo(almacen, v2):
    await vinculado(almacen)
    cuerpo = evento()
    for _ in range(2):
        r = llamar(v2, "/v1/ex/resultados", cuerpo)
        assert r.status_code == 202 and r.json() == {"eventoId": cuerpo["eventoId"]}
    distinto = llamar(v2, "/v1/ex/resultados", cuerpo | {"nombre": "Otra"})
    assert distinto.status_code == 409 and distinto.json()["code"] == "evento_distinto"
    registro = evento_de(almacen, cuerpo["eventoId"])
    assert registro["estado"] == "ENCOLADO" and registro["motivo"] is None
    envios = todos(almacen, "SELECT * FROM envio WHERE idempotency_key=%s", (f"exr:{cuerpo['eventoId']}",))
    assert len(envios) == 1 and envios[0]["estado"] == "PENDIENTE"
    assert envios[0]["contenido"] == {
        "type": "text",
        "body": "Gracias por tu interés en *Asistente Contable*. En esta ocasión tu postulación no "
        "continuará en el proceso.",
    }
    vinculo = uno(almacen, "SELECT * FROM vinculo_postulante")
    assert (vinculo["estado"], vinculo["motivo_cierre"]) == ("CERRADO", "PROCESO_TERMINADO")
    autorizacion = uno(
        almacen, "SELECT * FROM autorizacion_envio WHERE id=%s", (registro["autorizacion_id"],)
    )
    assert autorizacion["estado"] == "VIGENTE" and autorizacion["evidencia"]["alcance"] == "AVISO_FINAL"
    assert (
        uno(almacen, "SELECT estado FROM autorizacion_envio WHERE id=%s", (vinculo["autorizacion_id"],))[
            "estado"
        ]
        == "REVOCADA"
    )
    despachar(almacen)
    # Aceptado por el canal no es entregado: la entrega la dice el acuse.
    enviado = uno(almacen, "SELECT estado,delivery FROM envio WHERE id=%s", (envios[0]["id"],))
    assert enviado["estado"] == "ACEPTADO" and enviado["delivery"] is None
    assert evento_de(almacen, cuerpo["eventoId"])["estado"] == "ENCOLADO"
    # El resultado queda consultable: el número sigue siendo postulante vigente.
    guardado = uno(almacen, "SELECT * FROM postulacion_ex")
    assert guardado["resultado_tipo"] == "NO_CONTINUA" and guardado["consultable_hasta"] > ahora()


async def test_un_evento_antiguo_no_reemplaza_y_una_correccion_se_avisa_como_actualizacion(almacen, v2):
    await vinculado(almacen)
    nuevo = evento(resultado="CERRADA", revision=2)
    assert llamar(v2, "/v1/ex/resultados", nuevo).status_code == 202
    viejo = evento(resultado="NO_CONTINUA", revision=1)
    assert llamar(v2, "/v1/ex/resultados", viejo).status_code == 202
    assert evento_de(almacen, viejo["eventoId"])["motivo"] == "revision_anterior"
    assert uno(almacen, "SELECT resultado_tipo FROM postulacion_ex")["resultado_tipo"] == "CERRADA"
    correccion = evento(resultado="NO_CONTINUA", revision=3, correccion=True)
    assert llamar(v2, "/v1/ex/resultados", correccion).status_code == 202
    envio = uno(almacen, "SELECT * FROM envio WHERE idempotency_key=%s", (f"exr:{correccion['eventoId']}",))
    assert envio["contenido"]["body"].startswith("*Actualización:* Gracias por tu interés")
    assert (
        uno(almacen, "SELECT resultado_tipo,resultado_revision FROM postulacion_ex")["resultado_revision"]
        == 3
    )


async def test_convocatoria_cerrada_mantiene_el_vinculo_y_tras_contratado_no_avisa(almacen, v2):
    await vinculado(almacen)
    cierre = evento(tipo="CONVOCATORIA_CERRADA")
    assert llamar(v2, "/v1/ex/resultados", cierre).status_code == 202
    assert uno(almacen, "SELECT estado FROM vinculo_postulante")["estado"] == "ACTIVO"
    envio = uno(almacen, "SELECT * FROM envio WHERE idempotency_key=%s", (f"exr:{cierre['eventoId']}",))
    assert "Tu postulación sigue en curso" in envio["contenido"]["body"]
    assert llamar(v2, "/v1/ex/resultados", evento(resultado="CONTRATADO")).status_code == 202
    tarde = evento(tipo="CONVOCATORIA_CERRADA", revision=2)
    assert llamar(v2, "/v1/ex/resultados", tarde).status_code == 202
    assert evento_de(almacen, tarde["eventoId"])["motivo"] == "resultado_final_vigente"


async def test_fuera_de_la_ventana_queda_omitido_sin_plantilla(almacen, v2):
    await vinculado(almacen)
    ejecutar(
        almacen,
        "UPDATE conversacion SET ultima_entrada=now()-interval '23 hours 30 minutes',revision=revision+1",
    )
    cuerpo = evento()
    assert llamar(v2, "/v1/ex/resultados", cuerpo).status_code == 202
    registro = evento_de(almacen, cuerpo["eventoId"])
    assert (registro["estado"], registro["motivo"], registro["envio_id"]) == (
        "OMITIDO",
        "sin_plantilla",
        None,
    )
    assert not todos(almacen, "SELECT 1 FROM envio WHERE origen='POSTULACION'")


@pytest.mark.parametrize(
    ("cambios", "motivo"),
    [({"autorizado": False}, "no_autorizado"), ({"caduca_horas": -1}, "autorizacion_caducada")],
)
async def test_sin_autorizacion_vigente_no_hay_aviso(almacen, v2, cambios, motivo):
    await vinculado(almacen)
    cuerpo = evento(**cambios)
    assert llamar(v2, "/v1/ex/resultados", cuerpo).status_code == 202
    assert evento_de(almacen, cuerpo["eventoId"])["motivo"] == motivo


async def test_una_baja_antes_del_despacho_impide_el_envio(almacen, v2):
    await vinculado(almacen)
    cuerpo = evento()
    assert llamar(v2, "/v1/ex/resultados", cuerpo).status_code == 202
    almacen.ingresar([mensaje("w2", "BAJA")])
    registro = evento_de(almacen, cuerpo["eventoId"])
    assert (registro["estado"], registro["motivo"]) == ("OMITIDO", "baja")
    assert estado_envio(almacen, registro) == "RECHAZADO"
    despachar(almacen)
    assert estado_envio(almacen, registro) == "RECHAZADO"
    # Un evento posterior de esa postulación tampoco avisa: la BAJA prevalece.
    otro = evento(resultado="CERRADA", revision=2)
    assert llamar(v2, "/v1/ex/resultados", otro).status_code == 202
    assert evento_de(almacen, otro["eventoId"])["motivo"] == "baja"


async def test_revocaciones_c7(almacen, v2):
    await vinculado(almacen)
    cuerpo = evento()
    assert llamar(v2, "/v1/ex/resultados", cuerpo).status_code == 202
    # Un PROCESO_TERMINADO tardío no cancela el aviso final pendiente.
    PostulantesEX(almacen).revocar(RevocacionEX.model_validate(revocacion(motivo="PROCESO_TERMINADO")))
    assert evento_de(almacen, cuerpo["eventoId"])["estado"] == "ENCOLADO"
    # Dejar de recibir sí, aunque ya esté encolado y no haya salido.
    PostulantesEX(almacen).revocar(RevocacionEX.model_validate(revocacion(motivo="DEJAR_DE_RECIBIR")))
    registro = evento_de(almacen, cuerpo["eventoId"])
    assert (registro["estado"], registro["motivo"]) == ("OMITIDO", "revocacion")
    assert (
        uno(almacen, "SELECT estado FROM autorizacion_envio WHERE id=%s", (registro["autorizacion_id"],))[
            "estado"
        ]
        == "REVOCADA"
    )
    despachar(almacen)
    assert estado_envio(almacen, registro) == "RECHAZADO"
    assert (
        uno(almacen, "SELECT cancelado_motivo FROM postulacion_ex")["cancelado_motivo"] == "DEJAR_DE_RECIBIR"
    )


async def test_una_revocacion_que_llega_antes_que_el_evento_prevalece(almacen, v2):
    await vinculado(almacen)
    PostulantesEX(almacen).revocar(RevocacionEX.model_validate(revocacion(motivo="CAMBIO_CELULAR")))
    cuerpo = evento()
    assert llamar(v2, "/v1/ex/resultados", cuerpo).status_code == 202
    assert evento_de(almacen, cuerpo["eventoId"])["motivo"] == "revocado"


def despachar_dentro_de(almacen, monkeypatch, horas: float) -> None:
    """Despacha como si hubieran pasado `horas`: el tiempo corre igual para el envío y su autorización."""
    momento = ahora() + timedelta(hours=horas)
    monkeypatch.setattr(envios, "ahora", lambda: momento)
    despachar(almacen)


async def test_al_despachar_se_revalida_la_caducidad(almacen, v2, monkeypatch):
    await vinculado(almacen)
    cuerpo = evento(caduca_horas=20)
    assert llamar(v2, "/v1/ex/resultados", cuerpo).status_code == 202
    registro = evento_de(almacen, cuerpo["eventoId"])
    assert registro["estado"] == "ENCOLADO"
    # Pasado `caducaEn` (C-8), con la ventana aún abierta: no sale y queda con el motivo del contrato.
    despachar_dentro_de(almacen, monkeypatch, 21)
    registro = evento_de(almacen, cuerpo["eventoId"])
    assert (registro["estado"], registro["motivo"]) == ("OMITIDO", "autorizacion_caducada")
    assert estado_envio(almacen, registro) == "RECHAZADO"


async def test_al_despachar_fuera_de_la_ventana_queda_omitido_sin_plantilla(almacen, v2, monkeypatch):
    await vinculado(almacen)
    # La ventana cierra en 22 h, antes que `caducaEn` (≈ 24 h): el envío vence con ella.
    ejecutar(almacen, "UPDATE conversacion SET ultima_entrada=now()-interval '2 hours',revision=revision+1")
    cuerpo = evento(caduca_horas=24)
    assert llamar(v2, "/v1/ex/resultados", cuerpo).status_code == 202
    assert evento_de(almacen, cuerpo["eventoId"])["estado"] == "ENCOLADO"
    despachar_dentro_de(almacen, monkeypatch, 23)
    registro = evento_de(almacen, cuerpo["eventoId"])
    assert (registro["estado"], registro["motivo"]) == ("OMITIDO", "sin_plantilla")
    assert estado_envio(almacen, registro) == "RECHAZADO"


async def test_volver_a_v1_hace_caducar_los_avisos_pendientes(almacen, v2):
    await vinculado(almacen)
    cuerpo = evento()
    assert llamar(v2, "/v1/ex/resultados", cuerpo).status_code == 202
    almacen.settings = almacen.settings.model_copy(update={"ex_version": 1})
    despachar(almacen)
    registro = evento_de(almacen, cuerpo["eventoId"])
    assert registro["motivo"] == "autorizacion_caducada" and estado_envio(almacen, registro) == "RECHAZADO"


async def test_resultado_consultable_y_otra_postulacion_activa(almacen, v2):
    refs = ("fx-mismo-titulo-1-res", "fx-mismo-titulo-2-res")
    await vinculado(almacen, *refs)
    assert llamar(v2, "/v1/ex/resultados", evento(ref=refs[0])).status_code == 202
    fake = ExFake(almacen, version=2)
    almacen.ingresar([opcion("w2", "postulante:proceso")])
    assert await turno(almacen, fake, IA(), version=2)
    cuerpo = ultima(almacen)["texto"]
    assert "En esta ocasión tu postulación no continuará en el proceso." in cuerpo
    assert "Tu postulación sigue en curso." in cuerpo or "Estás en *" in cuerpo
    assert modo(almacen)["flujo_normal_desde"] is None
    almacen.ingresar([opcion("w3", f"postulante:sel:{refs[0]}")])
    assert await turno(almacen, ExFake(almacen, version=2), IA(), version=2)
    resultado = ultima(almacen)["texto"]
    assert (
        resultado.startswith("Gracias por tu interés en *Asistente Contable*")
        and "Lo registramos el" in resultado
    )


async def test_un_cierre_legado_sin_resultado_no_se_lista_como_activo_con_v2(almacen, cuenta):
    """C-2, C-9 y punto 25 (AC-14) con el contrato v2: tras un `PROCESO_TERMINADO` de `/v1/ex/revocaciones`
    sin resultado, el EX simulado no presenta esa postulación como en curso; una finalizada sí se lista."""
    refs = ("post-legado", "fx-no-continua-legado")
    await vinculado(almacen, *refs)
    for ref in refs:
        PostulantesEX(almacen).revocar(
            RevocacionEX.model_validate(revocacion(ref=ref, motivo="PROCESO_TERMINADO"))
        )
    fake = ExFake(almacen, version=2)
    listado = await fake.contexto(TELEFONO)
    assert [(r.postulacionRef, r.situacion, r.resultado) for r in listado.postulaciones] == [
        (refs[1], "FINAL", "NO_CONTINUA")
    ]
    assert isinstance(await fake.contexto(TELEFONO, postulacion_ref=refs[0]), SinAccesoEX)
    assert (await fake.contexto(TELEFONO, postulacion_ref=refs[1])).resultado.tipo == "NO_CONTINUA"


async def test_proceso_terminado_legado_con_v2_contesta_sin_procesos_y_el_menu(almacen, cuenta):
    await vinculado(almacen)
    PostulantesEX(almacen).revocar(RevocacionEX.model_validate(revocacion(motivo="PROCESO_TERMINADO")))
    almacen.ingresar([mensaje("w2", "¿Cómo va mi proceso?")])
    ia = IA(SalidaPostulante(accion="PROCESO"))
    assert await turno(almacen, ExFake(almacen, version=2), ia, version=2)
    salida = ultima(almacen)
    assert salida["texto"] == postulantes.SIN_PROCESOS
    botones = [b["id"] for b in salida["contenido"]["buttons"]]
    assert botones == ["menu:eventos", "menu:inscribir", "menu:persona"]
    assert modo(almacen)["flujo_normal_desde"] is not None


async def test_el_borrado_por_persona_elimina_resultados_y_eventos(almacen, v2):
    await vinculado(almacen)
    assert llamar(v2, "/v1/ex/resultados", evento()).status_code == 202
    Retencion(almacen).eliminar_sujeto(almacen_ambito(almacen), INTERLOCUTOR, "admin")
    assert not todos(almacen, "SELECT 1 FROM postulacion_ex")
    assert not todos(almacen, "SELECT 1 FROM evento_resultado_ex")


def almacen_ambito(almacen) -> str:
    return uno(almacen, "SELECT ambito FROM cuenta_canal LIMIT 1")["ambito"]


async def test_con_v1_la_ruta_de_resultados_no_existe(almacen, cuenta):
    with app_ex(almacen) as api:
        r = llamar(api, "/v1/ex/resultados", evento())
    assert r.status_code == 404 and r.json()["code"] == "ruta_no_disponible"
    assert not todos(almacen, "SELECT 1 FROM evento_resultado_ex")
