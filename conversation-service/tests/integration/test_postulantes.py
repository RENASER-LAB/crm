"""Paso de postulantes del turno (specs 007 y 014): vincular, novedades, errores de EX, circuito, turno
descartado y cuándo cede el paso. EX al otro lado de `httpx.MockTransport`; números ficticios."""

from datetime import timedelta

import httpx
import pytest
from postulantes_util import (
    INTERLOCUTOR,
    TELEFONO,
    EXHttp,
    anunciar,
    mensaje,
    novedad,
    revocacion,
    vinculo_ok,
)

from renaser_conversacion.dominio import postulantes
from renaser_conversacion.dominio import postulantes_chat as chat
from renaser_conversacion.dominio.contrato_ex import NovedadEX, RevocacionEX
from renaser_conversacion.dominio.modelos import Propuesta, ahora
from renaser_conversacion.dominio.postulantes import PostulantesEX
from renaser_conversacion.dominio.presupuesto import SIN_PROVEEDOR
from renaser_conversacion.workers.cola import Cola
from renaser_conversacion.workers.postulantes import PasoPostulantes
from renaser_conversacion.workers.turnos import Turnos

IA = "Respuesta de la IA de prueba."


class IAEspia:
    nombre = "ia-espia"

    def __init__(self):
        self.llamadas = 0

    async def responder(self, contexto):
        self.llamadas += 1
        return Propuesta(respuesta=IA, motivo="modelo")


class HerramientasEspia:
    """Inscripción a eventos: el paso de postulantes no debe dejarla correr."""

    def __init__(self):
        self.llamadas = 0

    async def atender_turno(self, turno):
        self.llamadas += 1
        return None


async def turno(almacen, ex, paso=None, ia=None, herramientas=None) -> bool:
    paso = paso or PasoPostulantes(almacen, ex.cliente())
    return await Turnos(almacen, ia or IAEspia(), herramientas, paso).una_vez()


def uno(almacen, sql, params=()):
    with almacen.conexion() as conn:
        return conn.execute(sql, params).fetchone()


def todos(almacen, sql, params=()):
    with almacen.conexion() as conn:
        return conn.execute(sql, params).fetchall()


def respuestas(almacen) -> list[str]:
    return [
        r["texto"]
        for r in todos(
            almacen,
            """SELECT m.texto FROM envio e JOIN mensaje m ON m.id=e.mensaje_id
            WHERE e.origen='RESPUESTA' ORDER BY m.secuencia""",
        )
    ]


async def vinculado(almacen, ref="post-A", mid="v1"):
    anunciar(almacen, ref=ref)
    almacen.ingresar([mensaje(mid)])
    ex = EXHttp().responder("/vinculos", vinculo_ok(ref))
    assert await turno(almacen, ex)
    assert uno(almacen, "SELECT count(*) AS n FROM vinculo_postulante WHERE estado='ACTIVO'")["n"] >= 1


async def test_numero_anunciado_vincula_con_bienvenida_sin_ia_crm_ni_persona(almacen, cuenta):
    anunciar(almacen)
    # El mensaje ya escrito del portal podría parecer una inscripción a un evento: no importa.
    almacen.ingresar([mensaje("w1", "Hola, quiero inscribirme (asistente-contable)")])
    ex = EXHttp().responder("/vinculos", vinculo_ok("post-A", nombre="Ana", novedades=[novedad()]))
    ia, herramientas = IAEspia(), HerramientasEspia()
    assert await turno(almacen, ex, ia=ia, herramientas=herramientas)

    assert ia.llamadas == 0 and herramientas.llamadas == 0
    [(ruta, cuerpo)] = ex.peticiones
    assert ruta == "/vinculos" and cuerpo["telefono"] == TELEFONO and cuerpo["wamid"] == "w1"
    assert cuerpo["texto"] == "Hola, quiero inscribirme (asistente-contable)" and cuerpo["recibidoEn"]
    assert respuestas(almacen) == [
        "¡Hola, Ana! 👋 Ya estamos conectados.\n\n"
        "📌 *Asistente Contable*\nEstamos calificando tus respuestas. Suele tardar poco.\n\n"
        "Te avisaremos por aquí cuando te toque hacer algo.\n\n"
        "Elige una opción en «Ver opciones» 👇"
    ]
    lista = uno(almacen, "SELECT contenido FROM mensaje WHERE direccion='SALIENTE'")["contenido"]
    assert lista["button_text"] == "Ver opciones" and len(lista["rows"]) == 7
    c = uno(almacen, "SELECT * FROM conversacion")
    assert (
        c["postulante"]
        and c["atencion"] == "AUTOMATICA"
        and c["procesada_hasta"] == c["ultima_entrada_secuencia"]
    )
    envio = uno(almacen, "SELECT * FROM envio WHERE origen='RESPUESTA'")
    assert not envio["derivacion"] and envio["estado"] == "PENDIENTE"
    servicio = uno(almacen, "SELECT * FROM autorizacion_envio WHERE id=%s", (envio["autorizacion"]["id"],))
    assert servicio["finalidad"] == "SERVICIO"
    [v] = todos(almacen, "SELECT * FROM vinculo_postulante")
    assert (v["estado"], v["postulacion_ref"], v["wamid"], v["telefono"]) == (
        "ACTIVO",
        "post-A",
        "w1",
        TELEFONO,
    )
    assert v["conversacion_id"] == c["id"]
    aut = uno(almacen, "SELECT * FROM autorizacion_envio WHERE id=%s", (v["autorizacion_id"],))
    assert (
        aut["finalidad"] == "POSTULACION"
        and aut["estado"] == "VIGENTE"
        and aut["interlocutor"] == INTERLOCUTOR
    )
    assert aut["evidencia"]["origen"] == "EX" and aut["evidencia"]["postulacionRef"] == "post-A"
    assert (
        aut["evidencia"]["version"] == "1.0" and aut["evidencia"]["texto"] and aut["evidencia"]["aceptadoEn"]
    )
    assert aut["valid_until"] - aut["created_at"] >= timedelta(days=364)
    assert not todos(almacen, "SELECT 1 FROM espera_postulante")
    # Nada para el CRM de Java ni observaciones.
    assert not todos(almacen, "SELECT 1 FROM trabajo_integracion")
    assert not todos(almacen, "SELECT 1 FROM observacion")
    ejecucion = uno(almacen, "SELECT * FROM ejecucion_ia")
    assert ejecucion["modelo"] == "postulantes-v1" and ejecucion["costo"] == 0 and ejecucion["tokens"] == 0
    assert uno(almacen, "SELECT count(*) AS n FROM auditoria WHERE accion='ex:vinculo_creado'")["n"] == 1


async def test_numero_ni_anunciado_ni_vinculado_sigue_como_hoy(almacen, cuenta):
    almacen.ingresar([mensaje("w1", "¿Cuál es el horario?")])
    ex, ia = EXHttp(), IAEspia()
    assert await turno(almacen, ex, ia=ia)
    # Solo pregunta a EX si tiene un anuncio que no llegó; sin anuncio, sigue como hoy.
    assert len(ex.anuncios) == 1 and ex.peticiones == [] and ia.llamadas == 1
    assert respuestas(almacen) == [IA]
    assert not uno(almacen, "SELECT postulante FROM conversacion")["postulante"]


async def test_anuncio_que_no_llego_se_recoge_de_ex_y_vincula_en_el_mismo_turno(almacen, cuenta):
    # El CRM estaba apagado cuando EX anunció el número: no hay espera, pero EX la tiene vigente.
    espera = {
        "telefono": "+51987654321",
        "postulacionRef": "post-A",
        "caducaEn": (ahora() + timedelta(hours=20)).isoformat(),
        "consentimiento": {
            "tipo": "WHATSAPP",
            "version": "v1",
            "texto": "Acepto que me escriban por WhatsApp",
            "aceptadoEn": ahora().isoformat(),
        },
    }
    almacen.ingresar([mensaje("w1", "Hola, quiero saber cómo va mi postulación")])
    ex = (
        EXHttp()
        .responder("/anuncios", httpx.Response(200, json={"esperas": [espera]}))
        .responder("/vinculos", vinculo_ok("post-A", nombre="Luis"))
    )
    ia = IAEspia()
    assert await turno(almacen, ex, ia=ia)
    assert len(ex.anuncios) == 1 and ex.rutas() == ["/vinculos"] and ia.llamadas == 0
    assert respuestas(almacen)[-1].startswith("¡Hola, Luis! 👋 Ya estamos conectados.")
    assert uno(almacen, "SELECT count(*) AS n FROM vinculo_postulante WHERE estado='ACTIVO'")["n"] == 1
    assert not todos(almacen, "SELECT 1 FROM espera_postulante")


async def test_vinculado_recibe_novedades_y_sin_procesos_activos(almacen, cuenta):
    await vinculado(almacen)
    almacen.ingresar([mensaje("w2", "¿Cómo voy?")])
    ex = EXHttp().responder(
        "/novedades",
        httpx.Response(200, json={"novedades": [novedad(), novedad("Analista", "Tu prueba ya está lista.")]}),
        httpx.Response(200, json={"novedades": []}),
    )
    ia = IAEspia()
    assert await turno(almacen, ex, ia=ia)
    almacen.ingresar([mensaje("w3", "¿Y ahora?")])
    assert await turno(almacen, ex, ia=ia)
    assert ia.llamadas == 0 and ex.rutas() == ["/novedades", "/novedades"]
    assert ex.peticiones[0][1] == {"telefono": TELEFONO}
    assert respuestas(almacen)[-2:] == [
        chat.cuerpo_novedades(
            [
                NovedadEX.model_validate(novedad()),
                NovedadEX.model_validate(novedad("Analista", "Tu prueba ya está lista.")),
            ]
        ),
        postulantes.SIN_PROCESOS,
    ]
    # Sin procesos activos: el menú general y la conversación queda en el modo flujo normal (AC-14).
    c = uno(almacen, "SELECT flujo_normal_desde FROM conversacion")
    assert c["flujo_normal_desde"] is not None
    ultimo = uno(
        almacen, "SELECT contenido FROM mensaje WHERE direccion='SALIENTE' ORDER BY secuencia DESC LIMIT 1"
    )["contenido"]
    assert [b["id"] for b in ultimo["buttons"]] == ["menu:eventos", "menu:inscribir", "menu:persona"]


async def test_vinculado_a_una_y_anunciado_para_otra_queda_con_las_dos(almacen, cuenta):
    await vinculado(almacen, "post-A")
    anunciar(almacen, ref="post-B")
    almacen.ingresar([mensaje("w2")])
    ex = EXHttp().responder("/vinculos", vinculo_ok("post-A", "post-B", nombre="Ana"))
    assert await turno(almacen, ex)
    assert ex.rutas() == ["/vinculos"]
    activos = todos(
        almacen, "SELECT postulacion_ref FROM vinculo_postulante WHERE estado='ACTIVO' ORDER BY 1"
    )
    assert [v["postulacion_ref"] for v in activos] == ["post-A", "post-B"]
    bienvenida = respuestas(almacen)[-1]
    assert "📌 *Vacante post-A*" in bienvenida and "📌 *Vacante post-B*" in bienvenida
    assert (
        uno(almacen, "SELECT count(*) AS n FROM autorizacion_envio WHERE finalidad='POSTULACION'")["n"] == 2
    )


async def test_anuncio_caducado_no_consulta_a_ex(almacen, cuenta):
    anunciar(almacen, horas=-1)
    almacen.ingresar([mensaje("w1")])
    ex, ia = EXHttp(), IAEspia()
    assert await turno(almacen, ex, ia=ia)
    # No vincula con la espera caducada; EX confirma que no hay un anuncio vigente.
    assert len(ex.anuncios) == 1 and ex.peticiones == [] and ia.llamadas == 1
    assert PostulantesEX(almacen).purgar_esperas() == 1
    assert not todos(almacen, "SELECT 1 FROM espera_postulante")


@pytest.mark.parametrize(
    ("status", "codigo"), [(404, "SIN_ANUNCIO"), (409, "PROCESO_TERMINADO"), (409, "BETA_APAGADA")]
)
async def test_respuestas_de_ex_sin_vinculo_contestan_su_texto(almacen, cuenta, status, codigo):
    anunciar(almacen)
    almacen.ingresar([mensaje("w1")])
    texto = f"Texto de EX para {codigo}."
    ex = EXHttp().responder("/vinculos", httpx.Response(status, json={"codigo": codigo, "texto": texto}))
    assert await turno(almacen, ex)
    assert respuestas(almacen) == [texto]
    assert not todos(almacen, "SELECT 1 FROM vinculo_postulante")
    assert not todos(almacen, "SELECT 1 FROM espera_postulante")
    assert not uno(almacen, "SELECT postulante FROM conversacion")["postulante"]


async def test_ex_caido_conserva_la_espera_reintenta_y_abre_el_circuito(almacen, cuenta):
    anunciar(almacen)
    ex = EXHttp().responder("/vinculos", *[httpx.ConnectTimeout("sin respuesta") for _ in range(2)])
    paso = PasoPostulantes(almacen, ex.cliente(circuito_fallos=2, circuito_abierto_s=60))
    for n in range(3):
        almacen.ingresar([mensaje(f"w{n}")])
        assert await turno(almacen, ex, paso=paso)
    # Dos intentos fallidos y, con el circuito abierto, el tercero ya no llama.
    assert ex.rutas() == ["/vinculos", "/vinculos"]
    assert respuestas(almacen) == [chat.cuerpo_sin_ex()] * 3
    assert uno(almacen, "SELECT count(*) AS n FROM espera_postulante")["n"] == 1
    assert not todos(almacen, "SELECT 1 FROM vinculo_postulante")
    # Otro error de protocolo (un 404 que no es del contrato) tampoco borra la espera.
    otro = EXHttp().responder("/vinculos", httpx.Response(404, json={"detail": "Not Found"}))
    almacen.ingresar([mensaje("w9")])
    assert await turno(almacen, otro)
    assert respuestas(almacen)[-1] == chat.cuerpo_sin_ex()
    assert uno(almacen, "SELECT count(*) AS n FROM espera_postulante")["n"] == 1


async def test_turno_descartado_a_mitad_de_vincular_no_deja_nada_y_luego_saluda_una_vez(almacen, cuenta):
    anunciar(almacen)
    almacen.ingresar([mensaje("w1")])
    ex = EXHttp()
    paso = PasoPostulantes(almacen, ex.cliente())
    cola = Cola(almacen)
    tomado = cola.tomar()
    propuesta, efectos = await paso.atender(tomado)
    almacen.ingresar([mensaje("w2", "¿Sigues ahí?")])  # Entra otro mensaje mientras se esperaba a EX.
    assert not cola.completar(tomado, propuesta, paso.MODELO, SIN_PROVEEDOR, efectos)
    assert not todos(almacen, "SELECT 1 FROM vinculo_postulante")
    assert not todos(almacen, "SELECT 1 FROM autorizacion_envio WHERE finalidad='POSTULACION'")
    assert uno(almacen, "SELECT count(*) AS n FROM espera_postulante")["n"] == 1
    assert not uno(almacen, "SELECT postulante FROM conversacion")["postulante"]
    assert await turno(almacen, ex, paso=paso)
    assert ex.rutas() == ["/vinculos", "/vinculos"]
    assert len(respuestas(almacen)) == 1 and respuestas(almacen)[0].startswith("¡Hola, Ana! 👋")
    assert uno(almacen, "SELECT count(*) AS n FROM vinculo_postulante")["n"] == 1


def _interactivo():
    return mensaje(
        "w2",
        "Sí",
        tipo="interactive",
        contenido={
            "type": "interactive",
            "interactive": {"type": "button_reply", "button_reply": {"id": "x", "title": "Sí"}},
        },
    )


def _boton():
    return mensaje(
        "w2", "Confirmo", tipo="button", contenido={"type": "button", "button": {"text": "Confirmo"}}
    )


def _flow():
    return mensaje(
        "w2",
        "",
        tipo="interactive",
        contenido={
            "type": "interactive",
            "interactive": {
                "type": "nfm_reply",
                "nfm_reply": {"response_json": '{"flow_token":"no-valido"}'},
            },
        },
    )


def _campana():
    return mensaje("w2", "Hola, vengo del anuncio (c:7k2m9qxa)")


@pytest.mark.parametrize("entrante", [_interactivo, _boton, _flow, _campana])
async def test_botones_plantillas_flows_y_campanas_siguen_el_flujo_de_siempre(almacen, cuenta, entrante):
    await vinculado(almacen)
    # Basta con que una entrada del turno lo sea, aunque otra sea texto.
    almacen.ingresar([mensaje("w2a", "Te cuento"), entrante()])
    ex, ia, herramientas = EXHttp(), IAEspia(), HerramientasEspia()
    await turno(almacen, ex, ia=ia, herramientas=herramientas)
    assert ex.peticiones == []
    assert herramientas.llamadas == 1
    # El postulante queda en el modo flujo normal: lo siguiente lo atiende el flujo de siempre (spec 014).
    assert uno(almacen, "SELECT flujo_normal_desde FROM conversacion")["flujo_normal_desde"] is not None


async def test_vinculado_con_el_slug_de_un_evento_en_el_texto_recibe_novedades(almacen, cuenta):
    await vinculado(almacen)
    almacen.ingresar([mensaje("w2", "Hola, quiero mi entrada (encuentro-lima)")])
    ex, herramientas = EXHttp(), HerramientasEspia()
    assert await turno(almacen, ex, herramientas=herramientas)
    assert ex.rutas() == ["/novedades"] and herramientas.llamadas == 0
    assert respuestas(almacen)[-1].endswith(chat.ELEGIR)
    assert all("último correo" not in r for r in respuestas(almacen))


async def test_proceso_terminado_hace_menos_de_30_dias_sin_consultar_a_ex(almacen, cuenta):
    await vinculado(almacen)
    PostulantesEX(almacen).revocar(RevocacionEX.model_validate(revocacion(motivo="PROCESO_TERMINADO")))
    almacen.ingresar([mensaje("w2")])
    ex, ia = EXHttp(), IAEspia()
    assert await turno(almacen, ex, ia=ia)
    assert ex.peticiones == [] and ia.llamadas == 0
    assert respuestas(almacen)[-1] == postulantes.SIN_PROCESOS
    with almacen.conexion() as conn:
        conn.execute(
            """UPDATE vinculo_postulante SET cerrado_at=now()-interval '31 days',revision=revision+1
            WHERE motivo_cierre='PROCESO_TERMINADO'"""
        )
    almacen.ingresar([mensaje("w3")])
    assert await turno(almacen, ex, ia=ia)
    # Cada turno busca antes un anuncio que no llegó (otra postulación); sin anuncio, nada más.
    assert len(ex.anuncios) == 2 and ex.peticiones == [] and ia.llamadas == 1
    assert respuestas(almacen)[-1] == IA


async def test_con_el_modo_apagado_el_turno_no_mira_a_postulantes(almacen, cuenta):
    anunciar(almacen)
    almacen.ingresar([mensaje("w1")])
    ia = IAEspia()
    assert await Turnos(almacen, ia).una_vez()
    assert ia.llamadas == 1 and not todos(almacen, "SELECT 1 FROM vinculo_postulante")


async def test_con_el_bot_en_pausa_no_se_consulta_a_ex(almacen, cuenta):
    anunciar(almacen)
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE cuenta_canal SET bot_pausado=true,revision=revision+1 WHERE id=%s", (cuenta["id"],)
        )
    almacen.ingresar([mensaje("w1")])
    ex = EXHttp()
    assert not await turno(almacen, ex)
    assert ex.peticiones == []
