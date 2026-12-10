"""Recordatorios de EX a los invitados de Drive que no postularon (V97 de EX): `POST /v1/ex/recordatorios`
envía `continuar_postulacion` una sola vez, con su autorización y la evidencia del origen, y el bot le
cuenta a EX cómo terminó en Meta (`/recordatorios/resultado`). Números y nombres ficticios."""

from datetime import UTC, datetime, timedelta

import httpx
import pytest
from postulantes_util import INTERLOCUTOR, TELEFONO, EXHttp, app_ex, llamar, mensaje, recordatorio

from renaser_conversacion.dominio.modelos import ahora, nuevo_id
from renaser_conversacion.infraestructura.meta import MetaFake, RechazoCanal, cuerpo_mensaje
from renaser_conversacion.workers.envios import Despachador
from renaser_conversacion.workers.postulantes import BajasEX, ResultadosRecordatoriosEX

RUTA = "/v1/ex/recordatorios"


@pytest.fixture
def api(almacen, cuenta):
    with app_ex(almacen) as client:
        yield client


def plantilla(almacen, cuenta, finalidad="POSTULACION", estado="APROBADA"):
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
            variables,fuente,valid_until) VALUES(%s,%s,%s,'continuar_postulacion','es',%s,%s,%s,'meta',%s)""",
            (
                nuevo_id(),
                cuenta["ambito"],
                cuenta["id"],
                estado,
                finalidad,
                ["1", "2", "3"],
                ahora() + timedelta(days=3),
            ),
        )


@pytest.fixture
def aprobada(almacen, cuenta):
    plantilla(almacen, cuenta)


def uno(almacen, sql, params=()):
    with almacen.conexion() as conn:
        return conn.execute(sql, params).fetchone()


def todos(almacen, sql, params=()):
    with almacen.conexion() as conn:
        return conn.execute(sql, params).fetchall()


def ejecutar(almacen, sql, params=()):
    with almacen.conexion() as conn:
        conn.execute(sql, params)


def despachar(almacen, canal=None):
    canal = canal or MetaFake()
    while Despachador(almacen, canal).una_vez():
        pass
    return canal


def fila(almacen, recordatorio_id):
    return uno(almacen, "SELECT * FROM recordatorio_ex WHERE recordatorio_id=%s", (recordatorio_id,))


def acuse(almacen, provider_id, estado, payload=None, minutos=0):
    momento = datetime.now(UTC).replace(microsecond=0) + timedelta(minutes=minutos)
    almacen.ingresar(
        [],
        [
            {
                "cuenta_externa": "111",
                "provider_id": provider_id,
                "estado": estado,
                "timestamp": momento,
                "payload": {"id": provider_id, "status": estado} | (payload or {}),
            }
        ],
    )
    return momento


def resultados(almacen, ex):
    """Corre el worker hasta que no queda nada que contar (sin la pausa entre vueltas vacías)."""
    worker = ResultadosRecordatoriosEX(almacen, ex.cliente(), reloj=lambda: 0)

    async def correr():
        while await worker.una_vez():
            pass

    return correr()


# ------------------------------------------------------------------ el envío


def test_encola_la_plantilla_con_su_autorizacion_y_el_boton_de_la_vacante(almacen, api, aprobada):
    cuerpo = recordatorio()
    r = llamar(api, RUTA, cuerpo)
    assert r.status_code == 202 and r.json() == {"recordatorioId": cuerpo["recordatorioId"]}
    f = fila(almacen, cuerpo["recordatorioId"])
    assert (f["estado"], f["motivo"], f["vacante_id"], f["telefono"]) == ("ENCOLADO", None, 29, TELEFONO)
    envio = uno(almacen, "SELECT * FROM envio WHERE id=%s", (f["envio_id"],))
    assert (envio["estado"], envio["origen"], envio["idempotency_key"]) == (
        "PENDIENTE",
        "POSTULACION",
        f"exn:{cuerpo['recordatorioId']}",
    )
    assert envio["contenido"] == {
        "type": "template",
        "name": "continuar_postulacion",
        "language": "es",
        "variables": {"1": "Ana", "2": "Asistente contable", "3": "Indeed"},
        "url_button": "29",
    }
    # La autorización es solo de este envío y guarda el origen como evidencia.
    aut = uno(almacen, "SELECT * FROM autorizacion_envio WHERE id=%s", (f["autorizacion_id"],))
    assert (aut["finalidad"], aut["estado"], aut["interlocutor"]) == ("POSTULACION", "VIGENTE", INTERLOCUTOR)
    assert aut["valid_until"] <= ahora() + timedelta(hours=24)
    evidencia = aut["evidencia"]
    assert evidencia["origen"] == "EX" and evidencia["tipo"] == "PLATAFORMA_EMPLEO"
    assert evidencia["plataforma"] == "Indeed" and evidencia["vacanteId"] == 29
    assert evidencia["recordatorioId"] == cuerpo["recordatorioId"] and evidencia["version"]
    assert "postuló por Indeed" in evidencia["texto"] and "BAJA" in evidencia["texto"]
    # La conversación no se marca como de postulante: no hay vínculo con EX.
    assert not todos(almacen, "SELECT 1 FROM vinculo_postulante")
    auditado = uno(almacen, "SELECT datos FROM auditoria WHERE accion='ex:recordatorio'")["datos"]
    assert auditado["estado"] == "ENCOLADO" and TELEFONO not in str(auditado)

    canal = despachar(almacen)
    [(provider_id, contenido)] = canal.enviados.items()
    assert contenido["name"] == "continuar_postulacion"
    salida = cuerpo_mensaje({"id": envio["id"], "interlocutor": INTERLOCUTOR, "contenido": contenido})
    componentes = salida["template"]["components"]
    assert componentes[0]["parameters"] == [
        {"type": "text", "text": "Ana"},
        {"type": "text", "text": "Asistente contable"},
        {"type": "text", "text": "Indeed"},
    ]
    assert componentes[1] == {
        "type": "button",
        "sub_type": "url",
        "index": "0",
        "parameters": [{"type": "text", "text": "29"}],
    }
    assert uno(almacen, "SELECT estado FROM envio WHERE id=%s", (f["envio_id"],))["estado"] == "ACEPTADO"


def test_sin_plataforma_conocida_la_frase_dice_una_plataforma_de_empleo(almacen, api, aprobada):
    cuerpo = recordatorio(plataforma="una plataforma de empleo", vacante_id=7)
    assert llamar(api, RUTA, cuerpo).status_code == 202
    f = fila(almacen, cuerpo["recordatorioId"])
    contenido = uno(almacen, "SELECT contenido FROM envio WHERE id=%s", (f["envio_id"],))["contenido"]
    assert contenido["variables"]["3"] == "una plataforma de empleo" and contenido["url_button"] == "7"
    evidencia = uno(almacen, "SELECT evidencia FROM autorizacion_envio WHERE id=%s", (f["autorizacion_id"],))
    assert "postuló por una plataforma de empleo" in evidencia["evidencia"]["texto"]


def test_repetido_igual_no_envia_otra_vez_y_distinto_es_409(almacen, api, aprobada):
    cuerpo = recordatorio()
    assert llamar(api, RUTA, cuerpo).status_code == 202
    despachar(almacen)
    r = llamar(api, RUTA, cuerpo)
    assert r.status_code == 202 and r.json() == {"recordatorioId": cuerpo["recordatorioId"]}
    for cambio in ({"vacante": "Otra vacante"}, {"plataforma": "Bumeran"}, {"telefono": "+51911111111"}):
        r = llamar(api, RUTA, cuerpo | cambio)
        assert r.status_code == 409 and r.json()["code"] == "RECORDATORIO_DISTINTO", cambio
        assert not r.json()["retryable"]
    assert uno(almacen, "SELECT count(*) AS n FROM envio")["n"] == 1
    assert uno(almacen, "SELECT count(*) AS n FROM recordatorio_ex")["n"] == 1
    assert uno(almacen, "SELECT count(*) AS n FROM autorizacion_envio")["n"] == 1
    # Otro recordatorio de otra invitación al mismo número sí sale (el tope y los duplicados son de EX).
    assert llamar(api, RUTA, recordatorio(vacante_id=30)).status_code == 202


def test_numero_de_baja_es_409_suprimido_sin_crear_nada_y_repetido_igual(almacen, api, aprobada):
    almacen.ingresar([mensaje("b1", "BAJA")])
    conversaciones = uno(almacen, "SELECT count(*) AS n FROM conversacion")["n"]
    cuerpo = recordatorio()
    for _ in range(2):
        r = llamar(api, RUTA, cuerpo)
        assert r.status_code == 409 and r.json()["code"] == "SUPRIMIDO" and not r.json()["retryable"]
    f = fila(almacen, cuerpo["recordatorioId"])
    assert (f["estado"], f["motivo"], f["envio_id"], f["autorizacion_id"]) == ("OMITIDO", "baja", None, None)
    # La confirmación de la baja (spec 046, origen BAJA) es el único envío: el recordatorio no creó ninguno.
    assert not todos(almacen, "SELECT 1 FROM envio WHERE origen<>'BAJA'")
    assert not todos(almacen, "SELECT 1 FROM autorizacion_envio WHERE finalidad='POSTULACION'")
    assert uno(almacen, "SELECT count(*) AS n FROM conversacion")["n"] == conversaciones


@pytest.mark.parametrize(
    ("preparar", "motivo"),
    [
        (lambda almacen, cuenta: None, "plantilla_no_aprobada"),
        # La sincronización con Meta la crea como TRAMITE: sin el UPDATE a POSTULACION no sale.
        (
            lambda almacen, cuenta: plantilla(almacen, cuenta, finalidad="TRAMITE"),
            "finalidad_plantilla_invalida",
        ),
        (lambda almacen, cuenta: plantilla(almacen, cuenta, estado="EN_REVISION"), "plantilla_no_aprobada"),
    ],
)
def test_configuracion_de_la_plantilla_es_503_sin_consumir_y_arreglada_sale_una_vez(
    almacen, api, cuenta, preparar, motivo
):
    preparar(almacen, cuenta)
    cuerpo = recordatorio()
    for _ in range(2):
        r = llamar(api, RUTA, cuerpo)
        assert r.status_code == 503 and r.json()["code"] == motivo and r.json()["retryable"]
    # No queda nada: ni el recordatorio, ni el envío, ni la autorización.
    assert fila(almacen, cuerpo["recordatorioId"]) is None
    assert not todos(almacen, "SELECT 1 FROM envio")
    assert not todos(almacen, "SELECT 1 FROM autorizacion_envio")
    # Se arregla la configuración (el UPDATE de finalidad, la sincronización o la aprobación) y el
    # reintento de EX con el mismo recordatorioId sale normalmente, una sola vez.
    ejecutar(almacen, "DELETE FROM plantilla_autorizada")
    plantilla(almacen, cuenta)
    r = llamar(api, RUTA, cuerpo)
    assert r.status_code == 202 and r.json() == {"recordatorioId": cuerpo["recordatorioId"]}
    assert llamar(api, RUTA, cuerpo).status_code == 202
    assert fila(almacen, cuerpo["recordatorioId"])["estado"] == "ENCOLADO"
    assert len(despachar(almacen).enviados) == 1
    assert uno(almacen, "SELECT count(*) AS n FROM envio")["n"] == 1


def test_con_ex_apagado_es_503_y_al_encender_sale(almacen, cuenta, aprobada):
    cuerpo = recordatorio()
    with app_ex(almacen, modo="disabled") as apagado:
        r = llamar(apagado, RUTA, cuerpo)
    assert r.status_code == 503 and r.json()["code"] == "ruta_no_disponible" and r.json()["retryable"]
    assert fila(almacen, cuerpo["recordatorioId"]) is None
    with app_ex(almacen) as encendido:
        assert llamar(encendido, RUTA, cuerpo).status_code == 202


def test_numero_pausado_es_503_reintentable_y_no_deja_rastro(almacen, api, cuenta, aprobada):
    ejecutar(
        almacen, "UPDATE cuenta_canal SET estado='PAUSADO',revision=revision+1 WHERE id=%s", (cuenta["id"],)
    )
    cuerpo = recordatorio()
    r = llamar(api, RUTA, cuerpo)
    assert r.status_code == 503 and r.json()["code"] == "numero_no_activo" and r.json()["retryable"]
    assert fila(almacen, cuerpo["recordatorioId"]) is None
    assert not todos(almacen, "SELECT 1 FROM envio")
    ejecutar(
        almacen, "UPDATE cuenta_canal SET estado='ACTIVO',revision=revision+1 WHERE id=%s", (cuenta["id"],)
    )
    assert llamar(api, RUTA, cuerpo).status_code == 202


def test_baja_tras_el_recordatorio_avisa_a_ex_y_el_pendiente_ya_no_sale(almacen, api, aprobada):
    cuerpo = recordatorio()
    assert llamar(api, RUTA, cuerpo).status_code == 202
    almacen.ingresar([mensaje("b1", "No me escriban más")])
    f = fila(almacen, cuerpo["recordatorioId"])
    aut = uno(almacen, "SELECT estado FROM autorizacion_envio WHERE id=%s", (f["autorizacion_id"],))
    assert aut["estado"] == "REVOCADA"
    despachar(almacen)
    envio = uno(almacen, "SELECT estado,motivo FROM envio WHERE id=%s", (f["envio_id"],))
    assert envio["estado"] == "RECHAZADO"
    # EX se entera de la BAJA (`/bajas`), aunque el número nunca se vinculó.
    import asyncio

    ex = EXHttp()
    assert asyncio.run(BajasEX(almacen, ex.cliente()).una_vez())
    assert ex.peticiones == [("/bajas", {"telefono": TELEFONO})]


# ------------------------------------------------------------------ el resultado hacia EX


async def test_cuenta_a_ex_entregado_y_leido_una_vez_cada_uno_firmado(almacen, api, aprobada):
    cuerpo = recordatorio()
    llamar(api, RUTA, cuerpo)
    [provider_id] = despachar(almacen).enviados
    ex = EXHttp()
    await resultados(almacen, ex)
    # Aceptado por Meta pero sin acuse aún: no hay nada que contar.
    assert ex.peticiones == []
    entregado = acuse(almacen, provider_id, "delivered")
    await resultados(almacen, ex)
    leido = acuse(almacen, provider_id, "read", minutos=1)
    await resultados(almacen, ex)
    await resultados(almacen, ex)
    # EXHttp comprueba la firma de salida de cada llamada (secreto, marca y ruta completa).
    assert ex.rutas() == ["/recordatorios/resultado"] * 2
    primero, segundo = (c for _, c in ex.peticiones)
    assert primero == {
        "recordatorioId": cuerpo["recordatorioId"],
        "resultado": "ENTREGADO",
        "codigo": None,
        "en": entregado.isoformat().replace("+00:00", "Z"),
    }
    assert (segundo["resultado"], segundo["en"]) == ("LEIDO", leido.isoformat().replace("+00:00", "Z"))
    f = fila(almacen, cuerpo["recordatorioId"])
    assert (f["resultado"], f["intentos"], f["ultimo_error"]) == ("LEIDO", 0, None)
    assert TELEFONO not in str(ex.peticiones)


async def test_rechazo_de_meta_al_enviar_se_cuenta_como_rechazado_con_su_codigo(almacen, api, aprobada):
    class Rechaza(MetaFake):
        def enviar(self, envio):
            raise RechazoCanal("numero_no_whatsapp")

    cuerpo = recordatorio()
    llamar(api, RUTA, cuerpo)
    despachar(almacen, Rechaza())
    ex = EXHttp()
    await resultados(almacen, ex)
    [(_, peticion)] = ex.peticiones
    assert (peticion["resultado"], peticion["codigo"]) == ("RECHAZADO", "numero_no_whatsapp")
    assert fila(almacen, cuerpo["recordatorioId"])["resultado"] == "RECHAZADO"


async def test_acuse_failed_de_meta_lleva_el_codigo_de_error_y_es_el_ultimo(almacen, api, aprobada):
    cuerpo = recordatorio()
    llamar(api, RUTA, cuerpo)
    [provider_id] = despachar(almacen).enviados
    acuse(almacen, provider_id, "failed", {"errors": [{"code": 131026, "title": "Message undeliverable"}]})
    ex = EXHttp()
    await resultados(almacen, ex)
    [(_, peticion)] = ex.peticiones
    assert (peticion["resultado"], peticion["codigo"]) == ("RECHAZADO", "131026")
    # Un acuse posterior no cambia nada: RECHAZADO es el último.
    acuse(almacen, provider_id, "read", minutos=1)
    await resultados(almacen, ex)
    assert len(ex.peticiones) == 1


async def test_ex_caido_reintenta_con_espera_y_un_400_no_se_repite(almacen, api, aprobada):
    cuerpo = recordatorio()
    llamar(api, RUTA, cuerpo)
    [provider_id] = despachar(almacen).enviados
    acuse(almacen, provider_id, "delivered")
    ex = EXHttp().responder("/recordatorios/resultado", httpx.Response(503), httpx.ConnectTimeout("caído"))
    await resultados(almacen, ex)
    f = fila(almacen, cuerpo["recordatorioId"])
    assert (f["resultado"], f["intentos"], f["ultimo_error"]) == (None, 1, "ex_temporal")
    assert f["informar_desde"] > ahora()
    for _ in range(2):
        ejecutar(almacen, "UPDATE recordatorio_ex SET informar_desde=now(),revision=revision+1")
        await resultados(almacen, ex)
    assert fila(almacen, cuerpo["recordatorioId"])["resultado"] == "ENTREGADO"
    assert len(ex.peticiones) == 3

    # Un 4xx de EX es definitivo: queda anotado y no se repite.
    otro = recordatorio(vacante_id=31)
    llamar(api, RUTA, otro)
    [nuevo] = [p for p in despachar(almacen).enviados]
    acuse(almacen, nuevo, "delivered")
    ex = EXHttp().responder("/recordatorios/resultado", httpx.Response(400, json={"codigo": "VALIDACION"}))
    await resultados(almacen, ex)
    await resultados(almacen, ex)
    f = fila(almacen, otro["recordatorioId"])
    assert (f["resultado"], f["ultimo_error"]) == ("ENTREGADO", "ex_rechazo") and len(ex.peticiones) == 1
    assert (
        uno(
            almacen, "SELECT count(*) AS n FROM auditoria WHERE accion='ex:recordatorio_resultado_rechazado'"
        )["n"]
        == 1
    )


def test_borrar_los_datos_del_numero_se_lleva_sus_recordatorios(almacen, api, aprobada):
    from renaser_conversacion.workers.retencion import Retencion

    llamar(api, RUTA, recordatorio())
    despachar(almacen)
    conteos = Retencion(almacen).eliminar_sujeto("renaser-demo", INTERLOCUTOR, "prueba")["conteos"]
    assert conteos["recordatorio_ex"] == 1
    assert not todos(almacen, "SELECT 1 FROM recordatorio_ex")
