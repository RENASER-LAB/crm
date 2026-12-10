"""El bot escribe primero (spec 045): `POST /v1/ex/vinculaciones` acepta un número que nunca escribió al
bot, crea su identidad y su conversación (de postulante, iniciada por el bot) y lo primero que le llega es
`avisos_activados`; ningún aviso de EX sale antes que ella."""

from concurrent.futures import ThreadPoolExecutor
from datetime import timedelta

import httpx
import pytest
from fastapi.testclient import TestClient
from postulantes_util import (
    EXHttp,
    app_ex,
    aviso,
    llamar,
    mensaje,
    novedad,
    revocacion,
    vinculacion,
)

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio import postulantes_chat as chat
from renaser_conversacion.dominio.contrato_ex import NovedadEX, VinculacionEX
from renaser_conversacion.dominio.modelos import Propuesta, ahora, nuevo_id
from renaser_conversacion.dominio.postulantes import PostulantesEX
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.envios import Despachador
from renaser_conversacion.workers.postulantes import PasoPostulantes
from renaser_conversacion.workers.turnos import Turnos

RUTA = "/v1/ex/vinculaciones"
NUEVO = "+51955444333"
INTERLOCUTOR_NUEVO = NUEVO[1:]


class IAEspia:
    nombre = "ia-espia"

    def __init__(self):
        self.llamadas = 0

    async def responder(self, contexto):
        self.llamadas += 1
        return Propuesta(respuesta="Respuesta de la IA de prueba.")


@pytest.fixture
def api(almacen, cuenta):
    with app_ex(almacen) as client:
        yield client


def aprobar(almacen, cuenta, *nombres):
    variables = {"avisos_activados": ["1"], "prueba_disponible_postulante": ["1", "2"]}
    with almacen.conexion() as conn:
        for nombre in nombres:
            conn.execute(
                """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
                variables,fuente,valid_until) VALUES(%s,%s,%s,%s,'es','APROBADA','POSTULACION',%s,
                'fixture',%s)""",
                (
                    nuevo_id(),
                    cuenta["ambito"],
                    cuenta["id"],
                    nombre,
                    variables[nombre],
                    ahora() + timedelta(days=30),
                ),
            )


@pytest.fixture
def plantillas(almacen, cuenta):
    aprobar(almacen, cuenta, "avisos_activados", "prueba_disponible_postulante")


def uno(almacen, sql, params=()):
    with almacen.conexion() as conn:
        return conn.execute(sql, params).fetchone()


def todos(almacen, sql, params=()):
    with almacen.conexion() as conn:
        return conn.execute(sql, params).fetchall()


def confirmaciones(almacen):
    return todos(almacen, "SELECT * FROM envio WHERE idempotency_key LIKE 'exa:%%' ORDER BY created_at")


def conversacion(almacen, interlocutor=INTERLOCUTOR_NUEVO):
    return uno(
        almacen,
        """SELECT c.* FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
        WHERE i.interlocutor=%s""",
        (interlocutor,),
    )


def vinculos(almacen, estado="ACTIVO"):
    return todos(
        almacen,
        "SELECT * FROM vinculo_postulante WHERE estado=%s ORDER BY postulacion_ref",
        (estado,),
    )


def despachar_todo(almacen) -> MetaFake:
    canal = MetaFake()
    despachador = Despachador(almacen, canal)
    for _ in range(10):
        if not despachador.una_vez():
            break
    return canal


def test_ac01_numero_nuevo_con_activacion_crea_la_conversacion_vincula_y_encola_la_plantilla(
    almacen, api, plantillas
):
    r = llamar(api, RUTA, vinculacion(telefono=NUEVO, refs=("post-A", "post-B")))
    assert r.status_code == 200, r.text
    assert r.json() == {
        "postulaciones": [{"postulacionRef": "post-A"}, {"postulacionRef": "post-B"}],
        "confirmacionEnviada": True,
    }
    c = conversacion(almacen)
    assert c is not None
    assert (c["iniciada_por"], c["postulante"], c["ultima_entrada"]) == ("EX", True, None)
    activos = vinculos(almacen)
    assert [v["postulacion_ref"] for v in activos] == ["post-A", "post-B"]
    assert {v["conversacion_id"] for v in activos} == {c["id"]}
    for v in activos:
        aut = uno(almacen, "SELECT * FROM autorizacion_envio WHERE id=%s", (v["autorizacion_id"],))
        assert (aut["finalidad"], aut["estado"], aut["interlocutor"]) == (
            "POSTULACION",
            "VIGENTE",
            INTERLOCUTOR_NUEVO,
        )
        assert aut["evidencia"]["via"] == "PORTAL" and aut["evidencia"]["origen"] == "EX"
    [envio] = confirmaciones(almacen)
    assert envio["estado"] == "PENDIENTE", envio["motivo"]
    assert envio["contenido"] == {
        "type": "template",
        "name": "avisos_activados",
        "language": "es",
        "variables": {"1": "Ana"},
    }
    datos = uno(almacen, "SELECT datos FROM auditoria WHERE accion='ex:vinculacion'")["datos"]
    assert datos["iniciada_por"] == "EX" and datos["nunca_escribio"] is True
    assert datos["confirmacion"]["estado"] == "PENDIENTE"
    assert NUEVO not in str(datos) and INTERLOCUTOR_NUEVO not in str(datos)


def test_ac01_la_plantilla_sale_por_el_canal(almacen, api, plantillas):
    assert llamar(api, RUTA, vinculacion(telefono=NUEVO)).status_code == 200
    canal = despachar_todo(almacen)
    assert [c.get("name") for c in canal.enviados.values()] == ["avisos_activados"]
    [envio] = confirmaciones(almacen)
    assert envio["estado"] == "ACEPTADO", envio["motivo"]


def test_ac03_numero_nuevo_con_nueva_postulacion_vincula_y_confirma(almacen, api, plantillas):
    r = llamar(api, RUTA, vinculacion(telefono=NUEVO, motivo="NUEVA_POSTULACION"))
    assert r.status_code == 200
    assert r.json() == {"postulaciones": [{"postulacionRef": "post-A"}], "confirmacionEnviada": True}
    assert [v["postulacion_ref"] for v in vinculos(almacen)] == ["post-A"]
    [envio] = confirmaciones(almacen)
    assert envio["estado"] == "PENDIENTE" and envio["contenido"]["name"] == "avisos_activados"
    # Otra postulación después: ya tuvo su confirmación, no hay otra.
    r = llamar(api, RUTA, vinculacion(telefono=NUEVO, refs=("post-B",), motivo="NUEVA_POSTULACION"))
    assert r.status_code == 200 and r.json()["confirmacionEnviada"] is False
    assert len(confirmaciones(almacen)) == 1
    assert len(vinculos(almacen)) == 2


def test_ac05_el_aviso_sale_despues_de_la_confirmacion(almacen, api, plantillas):
    assert llamar(api, RUTA, vinculacion(telefono=NUEVO)).status_code == 200
    cuerpo = aviso(telefono=NUEVO)
    assert llamar(api, "/v1/ex/avisos", cuerpo).status_code == 202
    registro = uno(almacen, "SELECT * FROM aviso_ex WHERE aviso_id=%s", (cuerpo["avisoId"],))
    assert (registro["estado"], registro["motivo"]) == ("ENCOLADO", None)
    canal = despachar_todo(almacen)
    assert [c.get("name") for c in canal.enviados.values()] == [
        "avisos_activados",
        "prueba_disponible_postulante",
    ]


def test_ac05_confirmacion_pendiente_se_encola_con_el_aviso_y_sale_primero(almacen, api, cuenta):
    """La confirmación no pudo salir al vincular (plantilla sin aprobar); con la plantilla ya aprobada, el
    aviso la encola en la misma transacción y el despachador saca primero la confirmación."""
    assert llamar(api, RUTA, vinculacion(telefono=NUEVO, motivo="NUEVA_POSTULACION")).status_code == 200
    assert confirmaciones(almacen) == []
    aprobar(almacen, cuenta, "avisos_activados", "prueba_disponible_postulante")
    cuerpo = aviso(telefono=NUEVO)
    assert llamar(api, "/v1/ex/avisos", cuerpo).status_code == 202
    registro = uno(almacen, "SELECT * FROM aviso_ex WHERE aviso_id=%s", (cuerpo["avisoId"],))
    assert registro["estado"] == "ENCOLADO"
    [confirmacion] = confirmaciones(almacen)
    aviso_envio = uno(almacen, "SELECT * FROM envio WHERE id=%s", (registro["envio_id"],))
    # La misma transacción: el mismo instante. El orden lo pone el despachador, no la hora.
    assert confirmacion["created_at"] == aviso_envio["created_at"]
    canal = despachar_todo(almacen)
    assert [c.get("name") for c in canal.enviados.values()] == [
        "avisos_activados",
        "prueba_disponible_postulante",
    ]


def test_ac05_sin_plantilla_de_confirmacion_el_aviso_no_sale(almacen, api, cuenta):
    aprobar(almacen, cuenta, "prueba_disponible_postulante")
    assert llamar(api, RUTA, vinculacion(telefono=NUEVO)).status_code == 200
    assert len(vinculos(almacen)) == 1 and confirmaciones(almacen) == []
    datos = uno(almacen, "SELECT datos FROM auditoria WHERE accion='ex:vinculacion'")["datos"]
    assert datos["confirmacion"] == {"estado": "OMITIDA", "motivo": "plantilla_no_aprobada"}
    cuerpo = aviso(telefono=NUEVO)
    assert llamar(api, "/v1/ex/avisos", cuerpo).status_code == 202
    registro = uno(almacen, "SELECT * FROM aviso_ex WHERE aviso_id=%s", (cuerpo["avisoId"],))
    assert (registro["estado"], registro["motivo"]) == ("OMITIDO", "sin_confirmacion")
    assert registro["envio_id"] is None
    assert despachar_todo(almacen).enviados == {}


def test_ac05_si_la_confirmacion_se_rechaza_al_despachar_el_aviso_tampoco_sale(almacen, api, plantillas):
    assert llamar(api, RUTA, vinculacion(telefono=NUEVO)).status_code == 200
    cuerpo = aviso(telefono=NUEVO)
    assert llamar(api, "/v1/ex/avisos", cuerpo).status_code == 202
    # La plantilla caduca antes de salir: el despachador rechaza la confirmación.
    with almacen.conexion() as conn:
        conn.execute(
            """UPDATE plantilla_autorizada SET valid_until=now()-interval '1 minute',revision=revision+1
            WHERE nombre='avisos_activados'"""
        )
    assert despachar_todo(almacen).enviados == {}
    [confirmacion] = confirmaciones(almacen)
    assert confirmacion["estado"] == "RECHAZADO"
    registro = uno(almacen, "SELECT * FROM aviso_ex WHERE aviso_id=%s", (cuerpo["avisoId"],))
    envio = uno(almacen, "SELECT * FROM envio WHERE id=%s", (registro["envio_id"],))
    assert (envio["estado"], envio["motivo"]) == ("RECHAZADO", "sin_confirmacion")


def test_ac06_activacion_repetida_en_24_horas_no_encola_otra(almacen, api, plantillas):
    primera = llamar(api, RUTA, vinculacion(telefono=NUEVO))
    segunda = llamar(api, RUTA, vinculacion(telefono=NUEVO))
    assert primera.status_code == segunda.status_code == 200
    # EX muestra «Te mandamos un WhatsApp» solo si el bot dice que la envió en ESA llamada.
    assert primera.json()["confirmacionEnviada"] is True
    assert segunda.json()["confirmacionEnviada"] is False
    assert len(confirmaciones(almacen)) == 1
    ultima = todos(almacen, "SELECT datos FROM auditoria WHERE accion='ex:vinculacion' ORDER BY created_at")[
        -1
    ]
    assert ultima["datos"]["confirmacion"] == {"estado": "OMITIDA", "motivo": "ya_confirmada"}
    assert len(todos(almacen, "SELECT 1 FROM conversacion")) == 1


def suprimir(almacen, cuenta, interlocutor=INTERLOCUTOR_NUEVO):
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO supresion(id,ambito,interlocutor,motivo,procedencia)
            VALUES(%s,%s,%s,'BAJA','prueba')""",
            (nuevo_id(), cuenta["ambito"], interlocutor),
        )


def test_ac07_numero_nuevo_de_baja_con_activacion_levanta_la_baja_y_confirma(
    almacen, api, cuenta, plantillas
):
    suprimir(almacen, cuenta)
    assert llamar(api, RUTA, vinculacion(telefono=NUEVO)).status_code == 200
    assert not uno(almacen, "SELECT 1 FROM supresion WHERE interlocutor=%s", (INTERLOCUTOR_NUEVO,))
    [alta] = todos(almacen, "SELECT * FROM supresion_alta")
    assert alta["motivo_alta"] == "PORTAL_EX"
    [envio] = confirmaciones(almacen)
    assert envio["estado"] == "PENDIENTE", envio["motivo"]


def test_ac07_numero_nuevo_de_baja_con_nueva_postulacion_es_409_sin_cambios(almacen, api, cuenta, plantillas):
    suprimir(almacen, cuenta)
    r = llamar(api, RUTA, vinculacion(telefono=NUEVO, motivo="NUEVA_POSTULACION"))
    assert r.status_code == 409 and r.json()["code"] == "SUPRIMIDO"
    assert todos(almacen, "SELECT 1 FROM identidad_canal") == []
    assert todos(almacen, "SELECT 1 FROM conversacion") == []
    assert vinculos(almacen) == [] and confirmaciones(almacen) == []


def test_ac08_dos_vinculaciones_a_la_vez_dejan_una_identidad_una_conversacion_y_una_confirmacion(
    almacen, cuenta, plantillas
):
    ajustes = almacen.settings.model_copy(update={"ex_mode": "fake"})
    almacen.settings = ajustes
    postulantes = PostulantesEX(almacen)
    cuerpos = [
        VinculacionEX.model_validate(vinculacion(telefono=NUEVO, refs=("post-A",))),
        VinculacionEX.model_validate(
            vinculacion(telefono=NUEVO, refs=("post-A", "post-B"), motivo="NUEVA_POSTULACION")
        ),
    ] * 3
    with ThreadPoolExecutor(max_workers=6) as pool:
        list(pool.map(postulantes.vincular, cuerpos))
    assert len(todos(almacen, "SELECT 1 FROM identidad_canal")) == 1
    assert len(todos(almacen, "SELECT 1 FROM conversacion")) == 1
    assert len(confirmaciones(almacen)) == 1
    assert [v["postulacion_ref"] for v in vinculos(almacen)] == ["post-A", "post-B"]


def test_ac09_la_bandeja_la_muestra_como_postulante_iniciada_por_el_bot(almacen, api, cuenta, plantillas):
    assert llamar(api, RUTA, vinculacion(telefono=NUEVO)).status_code == 200
    almacen.ingresar([mensaje("l1", "¿Cuál es el horario?", remitente="51999999101")])
    Autenticacion(almacen).alta_operador(
        cuenta["ambito"], "rosa-045", "solo-pruebas-12345678", ["chat:read"], [cuenta["id"]]
    )
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        r = client.post("/v1/sesion", json={"login": "rosa-045", "password": "solo-pruebas-12345678"})
        assert r.status_code == 200, r.text
        por_defecto = client.get("/v1/conversaciones", params={"account_id": str(cuenta["id"])}).json()
        solo = client.get(
            "/v1/conversaciones", params={"account_id": str(cuenta["id"]), "postulantes": "solo"}
        ).json()
    assert [i["interlocutor"] for i in por_defecto["items"]] == ["51999999101"]
    assert por_defecto["items"][0]["iniciada_por_bot"] is False
    assert por_defecto["items"][0]["postulante"] is False
    [item] = solo["items"]
    assert item["interlocutor"] == INTERLOCUTOR_NUEVO
    assert item["postulante"] is True and item["iniciada_por_bot"] is True
    # Ni contacto ni lead: fuera de la exportación de contactos y de las métricas.
    assert not uno(
        almacen,
        """SELECT 1 FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
        WHERE i.interlocutor=%s AND NOT c.postulante""",
        (INTERLOCUTOR_NUEVO,),
    )


async def test_ac10_cuando_responde_la_atiende_en_modo_postulante(almacen, api, plantillas):
    assert llamar(api, RUTA, vinculacion(telefono=NUEVO)).status_code == 200
    almacen.ingresar([mensaje("r1", "¿Cómo voy?", remitente=INTERLOCUTOR_NUEVO)])
    ex = EXHttp().responder("/novedades", httpx.Response(200, json={"novedades": [novedad()]}))
    ia = IAEspia()
    assert await Turnos(almacen, ia, None, PasoPostulantes(almacen, ex.cliente())).una_vez()
    assert ia.llamadas == 0 and ex.rutas() == ["/novedades"]
    assert ex.peticiones[0][1] == {"telefono": NUEVO}
    respuesta = uno(
        almacen,
        """SELECT m.texto FROM envio e JOIN mensaje m ON m.id=e.mensaje_id
        WHERE e.origen='RESPUESTA' ORDER BY m.secuencia DESC LIMIT 1""",
    )
    assert respuesta["texto"] == chat.cuerpo_novedades([NovedadEX.model_validate(novedad())])
    c = conversacion(almacen)
    assert c["ultima_entrada"] is not None and c["iniciada_por"] == "EX" and c["postulante"]


def test_ac11_postulacion_terminada_no_se_reabre_en_un_numero_nuevo(almacen, api, plantillas):
    assert llamar(api, RUTA, vinculacion(telefono=NUEVO)).status_code == 200
    assert (
        llamar(api, "/v1/ex/revocaciones", revocacion(telefono=NUEVO, motivo="PROCESO_TERMINADO")).status_code
        == 204
    )
    r = llamar(api, RUTA, vinculacion(telefono=NUEVO, refs=("post-A", "post-B"), motivo="NUEVA_POSTULACION"))
    assert r.status_code == 200 and r.json() == {
        "postulaciones": [{"postulacionRef": "post-B"}],
        "confirmacionEnviada": False,
    }
    assert [v["postulacion_ref"] for v in vinculos(almacen)] == ["post-B"]


def test_sin_postulaciones_vinculables_no_crea_una_conversacion_vacia(almacen, api, plantillas):
    assert llamar(api, RUTA, vinculacion(telefono="+51900111222")).status_code == 200
    assert (
        llamar(
            api, "/v1/ex/revocaciones", revocacion(telefono="+51900111222", motivo="PROCESO_TERMINADO")
        ).status_code
        == 204
    )
    r = llamar(api, RUTA, vinculacion(telefono=NUEVO, motivo="NUEVA_POSTULACION"))
    assert r.status_code == 200 and r.json() == {"postulaciones": [], "confirmacionEnviada": False}
    assert conversacion(almacen) is None
    assert not uno(almacen, "SELECT 1 FROM identidad_canal WHERE interlocutor=%s", (INTERLOCUTOR_NUEVO,))
