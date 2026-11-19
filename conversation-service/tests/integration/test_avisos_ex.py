"""Lo que EX pide al bot (spec 007): esperas, avisos «te toca» y revocaciones, con la política de
`POSTULACION` (ventana, plantilla, pausa, tope diario, revisión y atención humana)."""

from datetime import timedelta

import pytest
from postulantes_util import (
    INTERLOCUTOR,
    TELEFONO,
    EXHttp,
    anunciar,
    app_ex,
    aviso,
    espera,
    llamar,
    mensaje,
    revocacion,
    vinculo_ok,
)

from renaser_conversacion.dominio.modelos import Propuesta, ahora, nuevo_id
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.cola import Cola
from renaser_conversacion.workers.envios import Despachador
from renaser_conversacion.workers.postulantes import PasoPostulantes
from renaser_conversacion.workers.turnos import Turnos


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
        for nombre in ("prueba_disponible_postulante", "avance_postulacion"):
            conn.execute(
                """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
                variables,fuente,valid_until) VALUES(%s,%s,%s,%s,'es','APROBADA','POSTULACION',%s,
                'fixture',%s)""",
                (
                    nuevo_id(),
                    cuenta["ambito"],
                    cuenta["id"],
                    nombre,
                    ["1", "2"],
                    ahora() + timedelta(days=30),
                ),
            )


def uno(almacen, sql, params=()):
    with almacen.conexion() as conn:
        return conn.execute(sql, params).fetchone()


def todos(almacen, sql, params=()):
    with almacen.conexion() as conn:
        return conn.execute(sql, params).fetchall()


def ejecutar(almacen, sql, params=()):
    with almacen.conexion() as conn:
        conn.execute(sql, params)


async def vincular(almacen, ref="post-A", mid="v1"):
    anunciar(almacen, ref=ref)
    almacen.ingresar([mensaje(mid)])
    ex = EXHttp().responder("/vinculos", vinculo_ok(ref))
    assert await Turnos(almacen, SinIA(), None, PasoPostulantes(almacen, ex.cliente())).una_vez()


def despachar(almacen) -> MetaFake:
    canal = MetaFake()
    while Despachador(almacen, canal).una_vez():
        pass
    return canal


def envio_de(almacen, aviso_id):
    return uno(almacen, "SELECT * FROM envio WHERE idempotency_key=%s", (f"ex:{aviso_id}",))


def estado_aviso(almacen, aviso_id):
    return uno(almacen, "SELECT * FROM aviso_ex WHERE aviso_id=%s", (aviso_id,))


def test_espera_se_guarda_y_repetida_renueva_caducidad_y_consentimiento(almacen, api):
    primera = espera(horas=1)
    assert llamar(api, "/v1/ex/esperas", primera).status_code == 204
    segunda = espera(horas=24)
    segunda["consentimiento"]["version"] = "1.1"
    r = llamar(api, "/v1/ex/esperas", segunda)
    assert r.status_code == 204 and r.content == b""
    assert llamar(api, "/v1/ex/esperas", espera(ref="post-B")).status_code == 204
    filas = todos(almacen, "SELECT * FROM espera_postulante ORDER BY postulacion_ref")
    assert [(f["postulacion_ref"], f["telefono"]) for f in filas] == [
        ("post-A", TELEFONO),
        ("post-B", TELEFONO),
    ]
    assert filas[0]["consentimiento_version"] == "1.1" and filas[0]["revision"] == 2
    assert filas[0]["caduca_en"] > ahora() + timedelta(hours=23)
    auditadas = todos(almacen, "SELECT datos FROM auditoria WHERE accion='ex:espera' ORDER BY created_at")
    assert [a["datos"]["renovada"] for a in auditadas] == [False, True, False]
    assert all(TELEFONO not in str(a["datos"]) for a in auditadas)


def test_sin_un_unico_numero_en_nuevo_responde_503_reintentable(almacen, api, cuenta):
    almacen.crear_cuenta(cuenta["ambito"], "222", "NUEVO")
    r = llamar(api, "/v1/ex/esperas", espera())
    assert r.status_code == 503 and r.json()["code"] == "ex_cuenta_no_disponible" and r.json()["retryable"]
    assert not todos(almacen, "SELECT 1 FROM espera_postulante")


def test_con_varios_numeros_en_nuevo_atribuye_al_principal(almacen, api, cuenta):
    # Un número añadido después (p. ej. por YCloud) no deja a EX sin número: manda el principal.
    almacen.crear_cuenta(cuenta["ambito"], "000", "NUEVO")
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE cuenta_canal SET principal=true, revision=revision+1 WHERE id=%s", (cuenta["id"],)
        )
    assert llamar(api, "/v1/ex/esperas", espera()).status_code == 204
    filas = todos(almacen, "SELECT cuenta_id FROM espera_postulante")
    assert [f["cuenta_id"] for f in filas] == [cuenta["id"]]


async def test_aviso_con_ventana_abierta_sale_como_texto(almacen, api, plantillas):
    await vincular(almacen)
    cuerpo = aviso()
    r = llamar(api, "/v1/ex/avisos", cuerpo)
    assert r.status_code == 202 and r.json() == {"avisoId": cuerpo["avisoId"]}
    envio = envio_de(almacen, cuerpo["avisoId"])
    assert envio["origen"] == "POSTULACION" and envio["estado"] == "PENDIENTE", envio["motivo"]
    assert envio["contenido"] == {"type": "text", "body": cuerpo["texto"]}
    c = uno(almacen, "SELECT * FROM conversacion")
    assert abs(envio["valid_until"] - (c["ultima_entrada"] + timedelta(hours=24))) < timedelta(seconds=1)
    aut = uno(almacen, "SELECT * FROM autorizacion_envio WHERE id=%s", (envio["autorizacion"]["id"],))
    assert aut["finalidad"] == "POSTULACION"
    fila = estado_aviso(almacen, cuerpo["avisoId"])
    assert (
        fila["estado"] == "ENCOLADO"
        and fila["envio_id"] == envio["id"]
        and fila["conversacion_id"] == c["id"]
    )
    canal = despachar(almacen)
    assert cuerpo["texto"] in [e.get("body") for e in canal.enviados.values()]
    assert envio_de(almacen, cuerpo["avisoId"])["estado"] == "ACEPTADO"
    assert uno(almacen, "SELECT count(*) AS n FROM auditoria WHERE accion='ex:aviso'")["n"] == 1


@pytest.mark.parametrize("horas", [23.5, 30])
async def test_aviso_con_poco_margen_o_ventana_cerrada_sale_como_plantilla(almacen, api, plantillas, horas):
    await vincular(almacen)
    ejecutar(
        almacen,
        "UPDATE conversacion SET ultima_entrada=now()-%s,revision=revision+1",
        (timedelta(hours=horas),),
    )
    cuerpo = aviso(tipo="POSTULACION_AVANZA")
    assert llamar(api, "/v1/ex/avisos", cuerpo).status_code == 202
    envio = envio_de(almacen, cuerpo["avisoId"])
    assert envio["estado"] == "PENDIENTE", envio["motivo"]
    assert envio["contenido"] == {
        "type": "template",
        "name": "avance_postulacion",
        "language": "es",
        "variables": {"1": "Ana", "2": "Asistente Contable"},
    }
    assert envio["valid_until"] > ahora() + timedelta(hours=23)
    canal = despachar(almacen)
    assert envio["contenido"] in canal.enviados.values()


async def test_mas_tiempo_para_la_prueba_sale_como_texto_o_con_la_plantilla_de_prueba_disponible(
    almacen, api, plantillas
):
    """EX V89: PRUEBA_MAS_TIEMPO se acepta; con la ventana abierta va su texto y, cerrada, la plantilla de
    PRUEBA_DISPONIBLE hasta que Meta apruebe una propia."""
    await vincular(almacen)
    abierto = aviso(tipo="PRUEBA_MAS_TIEMPO", texto="Tienes *más tiempo* para tu prueba del puesto.")
    assert llamar(api, "/v1/ex/avisos", abierto).status_code == 202
    assert envio_de(almacen, abierto["avisoId"])["contenido"] == {"type": "text", "body": abierto["texto"]}
    assert uno(almacen, "SELECT tipo FROM aviso_ex WHERE aviso_id=%s", (abierto["avisoId"],))["tipo"] == (
        "PRUEBA_MAS_TIEMPO"
    )
    ejecutar(
        almacen,
        "UPDATE conversacion SET ultima_entrada=now()-%s,revision=revision+1",
        (timedelta(hours=30),),
    )
    cerrado = aviso(tipo="PRUEBA_MAS_TIEMPO")
    assert llamar(api, "/v1/ex/avisos", cerrado).status_code == 202
    envio = envio_de(almacen, cerrado["avisoId"])
    assert envio["estado"] == "PENDIENTE", envio["motivo"]
    assert envio["contenido"] == {
        "type": "template",
        "name": "prueba_disponible_postulante",
        "language": "es",
        "variables": {"1": "Ana", "2": "Asistente Contable"},
    }


async def test_aviso_sin_plantilla_cargada_queda_rechazado_por_la_politica(almacen, api):
    await vincular(almacen)
    ejecutar(almacen, "UPDATE conversacion SET ultima_entrada=now()-interval '30 hours',revision=revision+1")
    cuerpo = aviso()
    assert llamar(api, "/v1/ex/avisos", cuerpo).status_code == 202
    envio = envio_de(almacen, cuerpo["avisoId"])
    assert (envio["estado"], envio["motivo"]) == ("RECHAZADO", "plantilla_no_aprobada")
    assert estado_aviso(almacen, cuerpo["avisoId"])["estado"] == "ENCOLADO"


async def test_mismo_aviso_no_sale_dos_veces_y_otro_contenido_es_409(almacen, api, plantillas):
    await vincular(almacen)
    cuerpo = aviso()
    for _ in range(3):
        r = llamar(api, "/v1/ex/avisos", cuerpo)
        assert r.status_code == 202 and r.json() == {"avisoId": cuerpo["avisoId"]}
    assert uno(almacen, "SELECT count(*) AS n FROM envio WHERE origen='POSTULACION'")["n"] == 1
    r = llamar(api, "/v1/ex/avisos", cuerpo | {"texto": "Otro texto para el mismo aviso."})
    assert r.status_code == 409 and r.json()["code"] == "aviso_distinto"
    r = llamar(api, "/v1/ex/avisos", cuerpo | {"telefono": "+51911111111"})
    assert r.status_code == 409 and r.json()["code"] == "aviso_distinto"
    assert uno(almacen, "SELECT count(*) AS n FROM aviso_ex")["n"] == 1


async def test_aviso_sin_vinculo_o_dado_de_baja_queda_omitido(almacen, api, plantillas):
    sin = aviso()
    assert llamar(api, "/v1/ex/avisos", sin).status_code == 202
    assert (
        estado_aviso(almacen, sin["avisoId"])["estado"],
        estado_aviso(almacen, sin["avisoId"])["motivo"],
    ) == (
        "OMITIDO",
        "sin_vinculo",
    )
    await vincular(almacen)
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO supresion(id,ambito,interlocutor,motivo,procedencia)
            VALUES(%s,'renaser-demo',%s,'BAJA','crm')""",
            (nuevo_id(), INTERLOCUTOR),
        )
    baja = aviso()
    assert llamar(api, "/v1/ex/avisos", baja).status_code == 202
    fila = estado_aviso(almacen, baja["avisoId"])
    assert (fila["estado"], fila["motivo"], fila["envio_id"]) == ("OMITIDO", "baja", None)
    assert not todos(almacen, "SELECT 1 FROM envio WHERE origen='POSTULACION'")
    omitidos = todos(almacen, "SELECT datos FROM auditoria WHERE accion='ex:aviso' ORDER BY created_at")
    assert [a["datos"]["motivo"] for a in omitidos] == ["sin_vinculo", "baja"]


async def test_sexto_aviso_del_dia_queda_omitido(almacen, api, plantillas):
    await vincular(almacen)
    for _ in range(5):
        assert llamar(api, "/v1/ex/avisos", aviso()).status_code == 202
    sexto = aviso()
    assert llamar(api, "/v1/ex/avisos", sexto).status_code == 202
    assert estado_aviso(almacen, sexto["avisoId"])["motivo"] == "tope_diario"
    assert uno(almacen, "SELECT count(*) AS n FROM aviso_ex WHERE estado='ENCOLADO'")["n"] == 5
    # Los de días anteriores (hora de Lima) no cuentan. created_at es inmutable fuera de la prueba.
    with almacen.conexion() as conn:
        conn.execute("ALTER TABLE aviso_ex DISABLE TRIGGER revision_creciente")
        conn.execute("UPDATE aviso_ex SET created_at=created_at-interval '2 days'")
        conn.execute("ALTER TABLE aviso_ex ENABLE TRIGGER revision_creciente")
    otro = aviso()
    assert llamar(api, "/v1/ex/avisos", otro).status_code == 202
    assert estado_aviso(almacen, otro["avisoId"])["estado"] == "ENCOLADO"


async def test_el_aviso_sale_aunque_escriba_antes_y_no_deja_obsoletas_las_respuestas(
    almacen, api, plantillas
):
    await vincular(almacen)
    respuesta = uno(almacen, "SELECT * FROM envio WHERE origen='RESPUESTA' AND estado='PENDIENTE'")
    cuerpo = aviso()
    assert llamar(api, "/v1/ex/avisos", cuerpo).status_code == 202
    adelantada = uno(almacen, "SELECT * FROM envio WHERE id=%s", (respuesta["id"],))
    c = uno(almacen, "SELECT * FROM conversacion")
    assert adelantada["expected_revision"] == c["revision"]
    almacen.ingresar([mensaje("w2", "Escribo antes de que salga el aviso")])
    canal = despachar(almacen)
    assert envio_de(almacen, cuerpo["avisoId"])["estado"] == "ACEPTADO"
    assert cuerpo["texto"] in [e.get("body") for e in canal.enviados.values()]
    # La bienvenida pendiente la anula el mensaje nuevo de la persona, no el aviso.
    assert (
        uno(almacen, "SELECT motivo FROM envio WHERE id=%s", (respuesta["id"],))["motivo"]
        == "revision_obsoleta"
    )


async def test_respuesta_pendiente_no_queda_obsoleta_por_el_aviso(almacen, api, plantillas):
    await vincular(almacen)
    cuerpo = aviso()
    assert llamar(api, "/v1/ex/avisos", cuerpo).status_code == 202
    canal = despachar(almacen)
    estados = {e["origen"]: e["estado"] for e in todos(almacen, "SELECT origen,estado FROM envio")}
    assert estados == {"RESPUESTA": "ACEPTADO", "POSTULACION": "ACEPTADO"}
    assert len(canal.enviados) == 2


async def test_con_el_bot_en_pausa_el_aviso_sale_y_las_respuestas_esperan(almacen, api, cuenta, plantillas):
    await vincular(almacen)
    despachar(almacen)
    ejecutar(
        almacen, "UPDATE cuenta_canal SET bot_pausado=true,revision=revision+1 WHERE id=%s", (cuenta["id"],)
    )
    almacen.ingresar([mensaje("w2", "¿Cómo voy?")])
    assert Cola(almacen).tomar() is None  # El paso de postulantes no corre en pausa.
    cuerpo = aviso()
    assert llamar(api, "/v1/ex/avisos", cuerpo).status_code == 202
    despachar(almacen)
    assert envio_de(almacen, cuerpo["avisoId"])["estado"] == "ACEPTADO"


async def test_en_atencion_humana_el_aviso_se_rechaza(almacen, api, plantillas):
    await vincular(almacen)
    ejecutar(almacen, "UPDATE conversacion SET atencion='PENDIENTE_HUMANO',revision=revision+1")
    cuerpo = aviso()
    assert llamar(api, "/v1/ex/avisos", cuerpo).status_code == 202
    envio = envio_de(almacen, cuerpo["avisoId"])
    assert (envio["estado"], envio["motivo"]) == ("RECHAZADO", "atencion_humana")


async def test_revocacion_cierra_revoca_y_omite_los_avisos_posteriores(almacen, api, plantillas):
    await vincular(almacen)
    anunciar(almacen, ref="post-A")
    pendiente = aviso()
    assert llamar(api, "/v1/ex/avisos", pendiente).status_code == 202
    assert llamar(api, "/v1/ex/revocaciones", revocacion(motivo="DEJAR_DE_RECIBIR")).status_code == 204
    v = uno(almacen, "SELECT * FROM vinculo_postulante")
    assert (v["estado"], v["motivo_cierre"], v["telefono"]) == ("CERRADO", "DEJAR_DE_RECIBIR", TELEFONO)
    assert v["cerrado_at"] is not None
    assert uno(almacen, "SELECT estado FROM autorizacion_envio WHERE id=%s", (v["autorizacion_id"],))[
        "estado"
    ] == ("REVOCADA")
    assert not todos(almacen, "SELECT 1 FROM espera_postulante")
    # El aviso encolado antes ya no tiene la autorización con la que se pidió.
    despachar(almacen)
    rechazado = envio_de(almacen, pendiente["avisoId"])
    assert (rechazado["estado"], rechazado["motivo"]) == ("RECHAZADO", "autorizacion_obsoleta")
    despues = aviso()
    assert llamar(api, "/v1/ex/avisos", despues).status_code == 202
    assert estado_aviso(almacen, despues["avisoId"])["motivo"] == "sin_vinculo"
    # Sin nada que cerrar también es 204.
    assert (
        llamar(api, "/v1/ex/revocaciones", revocacion(ref="no-existe", motivo="CAMBIO_CELULAR")).status_code
        == 204
    )
    assert uno(almacen, "SELECT count(*) AS n FROM auditoria WHERE accion='ex:revocacion'")["n"] == 2


async def test_borrado_de_datos_quita_el_telefono_del_vinculo_y_los_avisos(almacen, api, plantillas):
    await vincular(almacen)
    cuerpo = aviso()
    assert llamar(api, "/v1/ex/avisos", cuerpo).status_code == 202
    assert llamar(api, "/v1/ex/revocaciones", revocacion(motivo="BORRADO_DATOS")).status_code == 204
    assert uno(almacen, "SELECT * FROM vinculo_postulante")["telefono"] is None
    assert estado_aviso(almacen, cuerpo["avisoId"])["telefono"] is None
    # El mismo aviso repetido sigue siendo el mismo (la huella no cambia).
    assert llamar(api, "/v1/ex/avisos", cuerpo).status_code == 202
    assert uno(almacen, "SELECT count(*) AS n FROM aviso_ex")["n"] == 1
