"""Avisos de EX activados desde el portal (spec 034): `POST /v1/ex/vinculaciones` vincula sin mensaje,
levanta la baja con `PORTAL_EX` y confirma con `avisos_activados`; una espera vigente de EX da de alta a
quien escribe."""

from datetime import timedelta

import httpx
import pytest
from postulantes_util import (
    CONSENTIMIENTO,
    INTERLOCUTOR,
    TELEFONO,
    EXHttp,
    anunciar,
    app_ex,
    aviso,
    espera,
    evento,
    llamar,
    mensaje,
    revocacion,
    vinculacion,
    vinculo_ok,
)

from renaser_conversacion.dominio.modelos import Propuesta, ahora, nuevo_id
from renaser_conversacion.workers.postulantes import PasoPostulantes
from renaser_conversacion.workers.turnos import Turnos

RUTA = "/v1/ex/vinculaciones"
OTRO = "+51911222333"


class SinIA:
    nombre = "sin-ia"

    async def responder(self, contexto):
        return Propuesta(respuesta="Respuesta de la IA de prueba.")


@pytest.fixture
def api(almacen, cuenta):
    with app_ex(almacen) as client:
        yield client


@pytest.fixture
def plantillas(almacen, cuenta):
    with almacen.conexion() as conn:
        for nombre, variables in (("avisos_activados", ["1"]), ("prueba_disponible_postulante", ["1", "2"])):
            conn.execute(
                """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
                variables,fuente,valid_until) VALUES(%s,%s,%s,%s,'es','APROBADA','POSTULACION',%s,
                'fixture',%s)""",
                (nuevo_id(), cuenta["ambito"], cuenta["id"], nombre, variables, ahora() + timedelta(days=30)),
            )


def uno(almacen, sql, params=()):
    with almacen.conexion() as conn:
        return conn.execute(sql, params).fetchone()


def todos(almacen, sql, params=()):
    with almacen.conexion() as conn:
        return conn.execute(sql, params).fetchall()


def suprimido(almacen, interlocutor=INTERLOCUTOR) -> bool:
    return bool(uno(almacen, "SELECT 1 FROM supresion WHERE interlocutor=%s", (interlocutor,)))


def cerrar_ventana(almacen):
    with almacen.conexion() as conn:
        conn.execute("UPDATE conversacion SET ultima_entrada=now()-interval '25 hours',revision=revision+1")


def confirmaciones(almacen):
    return todos(almacen, "SELECT * FROM envio WHERE idempotency_key LIKE 'exa:%%' ORDER BY created_at")


def vinculos(almacen, estado="ACTIVO"):
    return todos(
        almacen,
        "SELECT * FROM vinculo_postulante WHERE estado=%s ORDER BY postulacion_ref",
        (estado,),
    )


def dado_de_baja(almacen):
    """Un número que habló con el bot y escribió BAJA hace un momento."""
    almacen.ingresar([mensaje("h1", "Hola")])
    almacen.ingresar([mensaje("b1", "BAJA")])
    assert suprimido(almacen)


async def vincular_por_mensaje(almacen, ref="post-A", mid="v1"):
    anunciar(almacen, ref=ref)
    almacen.ingresar([mensaje(mid)])
    ex = EXHttp().responder("/vinculos", vinculo_ok(ref))
    assert await Turnos(almacen, SinIA(), None, PasoPostulantes(almacen, ex.cliente())).una_vez()


def test_ac01_activacion_levanta_la_baja_vincula_y_encola_la_plantilla(almacen, api, plantillas):
    dado_de_baja(almacen)
    cerrar_ventana(almacen)
    r = llamar(api, RUTA, vinculacion(refs=("post-A", "post-B")))
    assert r.status_code == 200, r.text
    assert r.json() == {
        "postulaciones": [{"postulacionRef": "post-A"}, {"postulacionRef": "post-B"}],
        "confirmacionEnviada": True,
    }
    assert not suprimido(almacen)
    [alta] = todos(almacen, "SELECT * FROM supresion_alta")
    assert (alta["motivo_baja"], alta["motivo_alta"], alta["mensaje_id"]) == ("BAJA", "PORTAL_EX", None)
    assert uno(almacen, "SELECT actor FROM auditoria WHERE accion='supresion:alta'")["actor"] == "ex"
    activos = vinculos(almacen)
    assert [v["postulacion_ref"] for v in activos] == ["post-A", "post-B"]
    for v in activos:
        aut = uno(almacen, "SELECT * FROM autorizacion_envio WHERE id=%s", (v["autorizacion_id"],))
        assert (aut["finalidad"], aut["estado"]) == ("POSTULACION", "VIGENTE")
        assert aut["evidencia"]["texto"] == CONSENTIMIENTO and aut["evidencia"]["version"] == "2.0"
        assert aut["evidencia"]["origen"] == "EX" and aut["evidencia"]["aceptadoEn"]
    [envio] = confirmaciones(almacen)
    assert envio["estado"] == "PENDIENTE", envio["motivo"]
    assert envio["contenido"] == {
        "type": "template",
        "name": "avisos_activados",
        "language": "es",
        "variables": {"1": "Ana"},
    }
    auditoria = uno(almacen, "SELECT datos FROM auditoria WHERE accion='ex:vinculacion'")["datos"]
    assert auditoria["motivo"] == "ACTIVACION" and auditoria["alta"] is True
    assert auditoria["confirmacion"]["estado"] == "PENDIENTE"
    assert TELEFONO not in str(auditoria)


def test_activacion_con_la_ventana_abierta_confirma_con_texto(almacen, api, plantillas):
    dado_de_baja(almacen)
    assert llamar(api, RUTA, vinculacion()).status_code == 200
    [envio] = confirmaciones(almacen)
    assert envio["contenido"]["type"] == "text"
    assert envio["contenido"]["body"].startswith("Hola Ana, listo: te avisaremos por aquí")
    assert "Responde BAJA" in envio["contenido"]["body"]


def test_ac02_tras_la_activacion_el_aviso_sale(almacen, api, plantillas):
    dado_de_baja(almacen)
    cerrar_ventana(almacen)
    assert llamar(api, RUTA, vinculacion(refs=("post-A", "post-B"))).status_code == 200
    cuerpo = aviso(ref="post-B")
    assert llamar(api, "/v1/ex/avisos", cuerpo).status_code == 202
    registro = uno(almacen, "SELECT * FROM aviso_ex WHERE aviso_id=%s", (cuerpo["avisoId"],))
    assert (registro["estado"], registro["motivo"]) == ("ENCOLADO", None)
    envio = uno(almacen, "SELECT * FROM envio WHERE id=%s", (registro["envio_id"],))
    assert envio["estado"] == "PENDIENTE", envio["motivo"]


async def test_ac03_nueva_postulacion_vincula_sin_mandar_nada(almacen, api, plantillas):
    await vincular_por_mensaje(almacen)
    envios = len(todos(almacen, "SELECT 1 FROM envio"))
    salientes = len(todos(almacen, "SELECT 1 FROM mensaje WHERE direccion='SALIENTE'"))
    r = llamar(api, RUTA, vinculacion(refs=("post-B",), motivo="NUEVA_POSTULACION"))
    assert r.status_code == 200 and r.json() == {
        "postulaciones": [{"postulacionRef": "post-B"}],
        "confirmacionEnviada": False,
    }
    assert [v["postulacion_ref"] for v in vinculos(almacen)] == ["post-A", "post-B"]
    assert len(todos(almacen, "SELECT 1 FROM envio")) == envios
    assert len(todos(almacen, "SELECT 1 FROM mensaje WHERE direccion='SALIENTE'")) == salientes
    assert confirmaciones(almacen) == []


SIN_CONFIRMACION_DE_BAJA = (
    "SELECT 1 FROM autorizacion_envio WHERE evidencia->>'proposito' IS DISTINCT FROM 'confirmacion_baja'"
)


def test_ac04_nueva_postulacion_con_el_numero_de_baja_es_409(almacen, api, plantillas):
    dado_de_baja(almacen)
    r = llamar(api, RUTA, vinculacion(motivo="NUEVA_POSTULACION"))
    assert r.status_code == 409 and r.json()["code"] == "SUPRIMIDO"
    assert suprimido(almacen)
    assert vinculos(almacen) == [] and todos(almacen, "SELECT 1 FROM supresion_alta") == []
    # Sin contar la autorización de la confirmación de la baja (spec 046): la vinculación no creó ninguna.
    assert todos(almacen, SIN_CONFIRMACION_DE_BAJA) == []
    assert not uno(almacen, "SELECT 1 FROM auditoria WHERE accion='ex:vinculacion'")


def test_ac05_activacion_repetida_es_idempotente(almacen, api, plantillas):
    dado_de_baja(almacen)
    cerrar_ventana(almacen)
    cuerpo = vinculacion(refs=("post-A", "post-B"))
    primera = llamar(api, RUTA, cuerpo)
    segunda = llamar(api, RUTA, cuerpo)
    assert primera.status_code == segunda.status_code == 200
    assert primera.json()["postulaciones"] == segunda.json()["postulaciones"]
    assert (primera.json()["confirmacionEnviada"], segunda.json()["confirmacionEnviada"]) == (True, False)
    assert len(vinculos(almacen)) == 2
    # Dos vinculaciones: la autorización de la confirmación de la baja (spec 046) no es de ellas.
    assert len(todos(almacen, SIN_CONFIRMACION_DE_BAJA)) == 2
    assert len(todos(almacen, "SELECT 1 FROM supresion_alta")) == 1
    assert len(confirmaciones(almacen)) == 1
    ultima = todos(almacen, "SELECT datos FROM auditoria WHERE accion='ex:vinculacion' ORDER BY created_at")[
        -1
    ]
    assert ultima["datos"]["confirmacion"] == {"estado": "OMITIDA", "motivo": "ya_confirmada"}


def test_ac06_numero_que_nunca_escribio_ya_no_es_404(almacen, api, plantillas):
    """Spec 045 reemplaza el 404 SIN_CONVERSACION: el bot crea la conversación (test_bot_escribe_primero)."""
    almacen.ingresar([mensaje("h1", "Hola")])
    r = llamar(api, RUTA, vinculacion(telefono=OTRO))
    assert r.status_code == 200, r.text
    assert [v["postulacion_ref"] for v in vinculos(almacen)] == ["post-A"]
    assert len(confirmaciones(almacen)) == 1


async def test_ac07_de_baja_con_espera_vigente_escribe_y_se_vincula(almacen, api):
    dado_de_baja(almacen)
    # Punto 8: la espera se acepta con el número de baja.
    assert llamar(api, "/v1/ex/esperas", espera(ref="post-A")).status_code == 204
    almacen.ingresar([mensaje("p1", "Hola, vengo del portal")])
    assert not suprimido(almacen)
    [alta] = todos(almacen, "SELECT * FROM supresion_alta")
    assert alta["motivo_alta"] == "PORTAL_EX" and alta["mensaje_id"] is not None
    ex = EXHttp().responder("/vinculos", vinculo_ok("post-A"))
    assert await Turnos(almacen, SinIA(), None, PasoPostulantes(almacen, ex.cliente())).una_vez()
    assert ex.rutas() == ["/vinculos"]
    assert [v["postulacion_ref"] for v in vinculos(almacen)] == ["post-A"]


async def test_de_baja_con_espera_si_ex_rechaza_el_alta_queda_y_contesta_su_texto(almacen, api):
    dado_de_baja(almacen)
    assert llamar(api, "/v1/ex/esperas", espera(ref="post-A")).status_code == 204
    almacen.ingresar([mensaje("p1", "Hola, vengo del portal")])
    texto = "Los avisos por WhatsApp aún no están disponibles."
    ex = EXHttp().responder("/vinculos", httpx.Response(409, json={"codigo": "BETA_APAGADA", "texto": texto}))
    assert await Turnos(almacen, SinIA(), None, PasoPostulantes(almacen, ex.cliente())).una_vez()
    assert not suprimido(almacen)
    assert uno(almacen, "SELECT 1 FROM mensaje WHERE direccion='SALIENTE' AND texto=%s", (texto,))


def test_ac08_de_baja_sin_espera_un_hola_no_la_levanta(almacen, api):
    dado_de_baja(almacen)
    almacen.ingresar([mensaje("p1", "hola")])
    assert suprimido(almacen)
    assert todos(almacen, "SELECT 1 FROM supresion_alta") == []


async def test_ac09_reactivado_que_vuelve_a_escribir_baja_se_corta_otra_vez(almacen, api, plantillas):
    await vincular_por_mensaje(almacen)
    almacen.ingresar([mensaje("b1", "BAJA")])
    trabajos = "SELECT 1 FROM trabajo_integracion WHERE entity_type='baja_ex'"
    assert len(todos(almacen, trabajos)) == 1
    assert llamar(api, RUTA, vinculacion(refs=("post-A", "post-B"))).status_code == 200
    assert not suprimido(almacen) and len(vinculos(almacen)) == 2
    almacen.ingresar([mensaje("b2", "BAJA")])
    assert suprimido(almacen)
    assert vinculos(almacen) == []
    assert [v["motivo_cierre"] for v in vinculos(almacen, "CERRADO")] == ["BAJA", "BAJA", "BAJA"]
    # `al_suprimir` vuelve a dispararse: segundo aviso a EX.
    assert len(todos(almacen, trabajos)) == 2
    assert not todos(
        almacen, "SELECT 1 FROM autorizacion_envio WHERE finalidad='POSTULACION' AND estado='VIGENTE'"
    )


def test_ac10_sin_firma_valida_no_cambia_nada(almacen, api, plantillas):
    dado_de_baja(almacen)
    r = llamar(api, RUTA, vinculacion(), secreto="solo-desarrollo-ex-salida")
    assert r.status_code == 401 and r.json()["code"] == "firma_invalida"
    assert suprimido(almacen) and vinculos(almacen) == []


async def test_una_postulacion_terminada_no_se_reabre(almacen, api, plantillas):
    await vincular_por_mensaje(almacen)
    assert llamar(api, "/v1/ex/revocaciones", revocacion(motivo="PROCESO_TERMINADO")).status_code == 204
    r = llamar(api, RUTA, vinculacion(refs=("post-A", "post-B"), motivo="NUEVA_POSTULACION"))
    assert r.status_code == 200 and r.json() == {
        "postulaciones": [{"postulacionRef": "post-B"}],
        "confirmacionEnviada": False,
    }
    assert [v["postulacion_ref"] for v in vinculos(almacen)] == ["post-B"]


def test_sin_plantilla_aprobada_activa_igual_y_omite_la_confirmacion(almacen, api):
    dado_de_baja(almacen)
    cerrar_ventana(almacen)
    assert llamar(api, RUTA, vinculacion()).status_code == 200
    assert not suprimido(almacen) and len(vinculos(almacen)) == 1
    assert confirmaciones(almacen) == []
    datos = uno(almacen, "SELECT datos FROM auditoria WHERE accion='ex:vinculacion'")["datos"]
    assert datos["confirmacion"] == {"estado": "OMITIDA", "motivo": "plantilla_no_aprobada"}


@pytest.fixture
def v2(almacen, cuenta):
    """`/v1/ex/resultados` es del contrato v2."""
    almacen.settings = almacen.settings.model_copy(update={"ex_version": 2})
    with app_ex(almacen, version=2) as client:
        yield client


def evento_final(almacen, api, ref="post-A"):
    cuerpo = evento(ref=ref)
    assert llamar(api, "/v1/ex/resultados", cuerpo).status_code == 202, cuerpo
    return uno(almacen, "SELECT * FROM evento_resultado_ex WHERE evento_id=%s", (cuerpo["eventoId"],))


async def test_tras_baja_y_activacion_el_aviso_final_sale(almacen, v2, plantillas):
    await vincular_por_mensaje(almacen)
    almacen.ingresar([mensaje("b1", "BAJA")])
    assert suprimido(almacen)
    assert llamar(v2, RUTA, vinculacion()).status_code == 200
    registro = evento_final(almacen, v2)
    assert (registro["estado"], registro["motivo"]) == ("ENCOLADO", None)


async def test_tras_dejar_de_recibir_y_activacion_el_aviso_final_sale(almacen, v2, plantillas):
    await vincular_por_mensaje(almacen)
    assert llamar(v2, "/v1/ex/revocaciones", revocacion()).status_code == 204
    assert llamar(v2, RUTA, vinculacion()).status_code == 200
    registro = evento_final(almacen, v2)
    assert (registro["estado"], registro["motivo"]) == ("ENCOLADO", None)


async def test_dejar_de_recibir_despues_de_activar_sigue_cancelando(almacen, v2, plantillas):
    await vincular_por_mensaje(almacen)
    assert llamar(v2, RUTA, vinculacion(motivo="NUEVA_POSTULACION")).status_code == 200
    assert llamar(v2, "/v1/ex/revocaciones", revocacion()).status_code == 204
    registro = evento_final(almacen, v2)
    assert (registro["estado"], registro["motivo"]) == ("OMITIDO", "revocado")


async def test_activacion_da_por_visto_lo_escrito_en_la_baja(almacen, api, plantillas):
    """Lo escrito estando de baja no se contesta al activar desde el portal: un mensaje de días atrás no abre
    un turno, así que la IA no puede pasar el chat a una persona y callar la confirmación (02/12/2026)."""
    dado_de_baja(almacen)
    almacen.ingresar([mensaje("e1", "Hola, ya me registré, quiero mi entrada")])
    cerrar_ventana(almacen)
    r = llamar(api, RUTA, vinculacion(refs=("post-A",)))
    assert r.status_code == 200, r.text
    c = uno(almacen, "SELECT * FROM conversacion")
    assert c["procesada_hasta"] == c["ultima_entrada_secuencia"]
    assert c["atencion"] == "AUTOMATICA"
    assert not await Turnos(almacen, SinIA(), None, None).una_vez()
    [envio] = confirmaciones(almacen)
    assert envio["estado"] == "PENDIENTE", envio["motivo"]
    auditoria = uno(almacen, "SELECT datos FROM auditoria WHERE accion='ex:vinculacion'")["datos"]
    assert auditoria["sin_contestar_de_la_baja"] is True


def test_activacion_sin_baja_no_toca_lo_pendiente(almacen, api, plantillas):
    """Sin baja que levantar, la activación no se mete en los turnos del bot."""
    almacen.ingresar([mensaje("h1", "Hola")])
    antes = uno(almacen, "SELECT procesada_hasta,ultima_entrada_secuencia FROM conversacion")
    r = llamar(api, RUTA, vinculacion(refs=("post-A",)))
    assert r.status_code == 200, r.text
    despues = uno(almacen, "SELECT procesada_hasta,ultima_entrada_secuencia FROM conversacion")
    assert despues == antes
    auditoria = uno(almacen, "SELECT datos FROM auditoria WHERE accion='ex:vinculacion'")["datos"]
    assert auditoria["sin_contestar_de_la_baja"] is False


def test_confirmacion_enviada_es_false_sin_plantilla_aprobada(almacen, api):
    dado_de_baja(almacen)
    cerrar_ventana(almacen)
    r = llamar(api, RUTA, vinculacion())
    assert r.status_code == 200 and r.json()["confirmacionEnviada"] is False


def test_confirmacion_enviada_con_la_ventana_abierta_va_como_texto_y_es_true(almacen, api, plantillas):
    dado_de_baja(almacen)
    r = llamar(api, RUTA, vinculacion())
    assert r.status_code == 200 and r.json()["confirmacionEnviada"] is True
