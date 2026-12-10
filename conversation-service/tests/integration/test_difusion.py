"""Spec 046: `Difusion.recibir` y `POST /v1/difusion`: plantilla aprobada a quien tiene permiso, nada a quien
no, y siempre idempotente por `difusion_envio_id`."""

from datetime import timedelta

import pytest
from fastapi.testclient import TestClient
from postulantes_util import anunciar

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.contratos import SolicitudDifusion
from renaser_conversacion.dominio.difusion import Difusion
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.envios import Despachador

TELEFONO = "51999999001"


@pytest.fixture
def api(almacen, cuenta):
    with almacen.conexion() as conn:
        # El horario de contacto no es lo que se prueba aquí (salvo el caso que lo cambia).
        conn.execute(
            "INSERT INTO calendario_contacto(cuenta_id,hora_inicio,hora_fin) VALUES(%s,'00:00','23:59:59')",
            (cuenta["id"],),
        )
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        yield client


@pytest.fixture
def token(almacen, cuenta):
    return Autenticacion(almacen).alta_servicio(cuenta["ambito"], ["channel:send"], [cuenta["id"]])


@pytest.fixture
def principal(almacen, token):
    return Autenticacion(almacen).servicio(token)


def aprobar(almacen, cuenta, nombre="promo_taller", finalidad="CAMPANA", estado="APROBADA"):
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,variables,
            fuente,valid_until) VALUES(%s,%s,%s,%s,'es',%s,%s,%s,'fixture',%s)""",
            (
                nuevo_id(),
                cuenta["ambito"],
                cuenta["id"],
                nombre,
                estado,
                finalidad,
                ["1", "2"],
                ahora() + timedelta(days=30),
            ),
        )


def pedido(cuenta, interlocutor=TELEFONO, nombre="Ana", **cambios):
    cuerpo = {
        "account_id": str(cuenta["id"]),
        "interlocutor": interlocutor,
        "nombre": nombre,
        "difusion_envio_id": str(nuevo_id()),
        "plantilla": {"name": "promo_taller", "language": "es", "variables": {"1": nombre, "2": "el sábado"}},
        "consentimiento": {
            "origen": "IMPORTADO_ACEPTO",
            "texto": "Aceptó recibir mensajes de RENASER",
            "version": "excel-v1",
            "aceptado_en": "2026-12-01T15:00:00Z",
            "evidencia": {"archivo": "lista-diciembre.xlsx", "fila": "7", "importado_por": "equipo"},
        },
    }
    return cuerpo | cambios


def difundir(almacen, principal, cuerpo, clave=None):
    body = SolicitudDifusion.model_validate(cuerpo)
    return Difusion(almacen).recibir(principal, body, clave or cuerpo["difusion_envio_id"])


def envios(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM envio ORDER BY created_at").fetchall()


def autorizaciones(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM autorizacion_envio ORDER BY created_at").fetchall()


def despachar(almacen):
    canal = MetaFake()
    while Despachador(almacen, canal).una_vez():
        pass
    return canal


def dar_de_baja(almacen, cuenta):
    with almacen.conexion() as conn:
        conn.execute(
            "INSERT INTO supresion(id,ambito,interlocutor,motivo,procedencia) "
            "VALUES(%s,%s,%s,'BAJA','canal')",
            (nuevo_id(), cuenta["ambito"], TELEFONO),
        )


def test_una_plantilla_de_marketing_sale_con_autorizacion_de_campana_y_la_evidencia(
    almacen, cuenta, api, principal
):
    aprobar(almacen, cuenta)
    cuerpo = pedido(cuenta)
    r = difundir(almacen, principal, cuerpo)
    assert r.resultado == "PLANTILLA" and r.envio_id and r.motivo is None
    [envio] = envios(almacen)
    assert (envio["estado"], str(envio["id"])) == ("PENDIENTE", str(r.envio_id))
    contenido = envio["contenido"]
    assert (contenido["type"], contenido["name"], contenido["language"]) == ("template", "promo_taller", "es")
    assert contenido["variables"] == {"1": "Ana", "2": "el sábado"}
    # Sin botones propios: si la plantilla trae los de Meta, la respuesta entra como mensaje normal.
    assert not contenido.get("quick_replies")
    [aut] = autorizaciones(almacen)
    assert aut["finalidad"] == "CAMPANA" and aut["estado"] == "VIGENTE"
    evidencia = aut["evidencia"]
    assert (evidencia["origen"], evidencia["version"]) == ("IMPORTADO_ACEPTO", "excel-v1")
    assert evidencia["texto"] == cuerpo["consentimiento"]["texto"]
    assert evidencia["aceptado_en"].startswith("2026-12-01T15:00:00")
    assert evidencia["evidencia"] == cuerpo["consentimiento"]["evidencia"]
    assert evidencia["difusion_envio_id"] == cuerpo["difusion_envio_id"]
    assert len(despachar(almacen).enviados) == 1


def test_una_plantilla_de_trámite_sale_sin_autorizacion_de_campana(almacen, cuenta, api, principal):
    aprobar(almacen, cuenta, finalidad="TRAMITE")
    r = difundir(almacen, principal, pedido(cuenta))
    assert r.resultado == "PLANTILLA", r
    assert {a["finalidad"] for a in autorizaciones(almacen)} == {"TRAMITE"}


def test_sin_evidencia_se_rechaza_sin_enviar_ni_autorizar(almacen, cuenta, api, principal):
    aprobar(almacen, cuenta)
    cuerpo = pedido(cuenta)
    cuerpo["consentimiento"]["evidencia"] = {"archivo": "lista.xlsx", "fila": "  "}
    r = difundir(almacen, principal, cuerpo)
    assert (r.resultado, r.motivo) == ("RECHAZADO", "sin_permiso")
    assert envios(almacen) == [] and autorizaciones(almacen) == []


def test_una_evidencia_vacia_tampoco_se_envia_aunque_se_salte_el_contrato(almacen, cuenta, api, principal):
    aprobar(almacen, cuenta)
    body = SolicitudDifusion.model_validate(pedido(cuenta))
    body.consentimiento.evidencia = {}
    r = Difusion(almacen).recibir(principal, body, str(body.difusion_envio_id))
    assert (r.resultado, r.motivo) == ("RECHAZADO", "sin_permiso")
    assert envios(almacen) == [] and autorizaciones(almacen) == []


def test_con_la_baja_responde_suprimido_sin_enviar(almacen, cuenta, api, principal):
    aprobar(almacen, cuenta)
    dar_de_baja(almacen, cuenta)
    r = difundir(almacen, principal, pedido(cuenta))
    assert r.resultado == "SUPRIMIDO" and envios(almacen) == [] and autorizaciones(almacen) == []


def test_la_misma_clave_dos_veces_envia_uno_solo(almacen, cuenta, api, principal):
    aprobar(almacen, cuenta)
    cuerpo = pedido(cuenta)
    primera = difundir(almacen, principal, cuerpo)
    segunda = difundir(almacen, principal, cuerpo)
    assert primera == segunda and primera.resultado == "PLANTILLA"
    assert len(envios(almacen)) == 1 and len(autorizaciones(almacen)) == 1


def test_un_cuerpo_distinto_con_la_misma_clave_es_conflicto(almacen, cuenta, api, principal):
    aprobar(almacen, cuenta)
    cuerpo = pedido(cuenta)
    difundir(almacen, principal, cuerpo)
    otro = cuerpo | {"nombre": "Beto"}
    with pytest.raises(ErrorDominio) as error:
        difundir(almacen, principal, otro)
    assert (error.value.code, error.value.status) == ("idempotencia_conflicto", 409)
    assert len(envios(almacen)) == 1


def test_sin_la_plantilla_aprobada_en_la_cuenta_se_rechaza_con_el_nombre_del_numero(
    almacen, cuenta, api, principal
):
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE cuenta_canal SET nombre='Kelin Merma',revision=revision+1 WHERE id=%s", (cuenta["id"],)
        )
    aprobar(almacen, cuenta, estado="EN_REVISION")
    r = difundir(almacen, principal, pedido(cuenta))
    assert (r.resultado, r.motivo) == ("RECHAZADO", "Falta la plantilla en la cuenta de Kelin Merma")
    # La puerta común deja constancia del rechazo, pero nada sale.
    assert {e["estado"] for e in envios(almacen)} == {"RECHAZADO"}
    assert not despachar(almacen).enviados


def test_fuera_de_horario_devuelve_retry_after_y_al_repetir_se_reevalua(almacen, cuenta, api, principal):
    aprobar(almacen, cuenta)
    with almacen.conexion() as conn:
        conn.execute("UPDATE calendario_contacto SET hora_inicio='00:00',hora_fin='00:01'")
    cuerpo = pedido(cuenta)
    primera = difundir(almacen, principal, cuerpo)
    assert primera.resultado == "RECHAZADO" and primera.motivo == "calendario_fuera_de_horario"
    assert primera.retry_after is not None
    with almacen.conexion() as conn:
        conn.execute("UPDATE calendario_contacto SET hora_inicio='00:00',hora_fin='23:59:59'")
    segunda = difundir(almacen, principal, cuerpo)
    assert segunda.resultado == "PLANTILLA", segunda
    assert len([a for a in autorizaciones(almacen) if a["finalidad"] == "CAMPANA"]) == 1


def test_solo_la_credencial_de_servicio_puede_difundir(almacen, cuenta, api, principal):
    with pytest.raises(ErrorDominio) as error:
        difundir(almacen, {"id": nuevo_id(), "scopes": [], "cuentas": []}, pedido(cuenta))
    assert error.value.status == 403


def test_la_clave_debe_ser_el_difusion_envio_id(almacen, cuenta, api, principal):
    with pytest.raises(ErrorDominio) as error:
        difundir(almacen, principal, pedido(cuenta), clave=str(nuevo_id()))
    assert (error.value.code, error.value.status) == ("clave_invalida", 422)


def enviar(api, token, cuerpo, clave=None):
    cabeceras = {"Authorization": "Bearer " + token, "Idempotency-Key": clave or cuerpo["difusion_envio_id"]}
    return api.post("/v1/difusion", json=cuerpo, headers=cabeceras)


def test_la_ruta_devuelve_la_plantilla_y_repetirla_no_envia_otra(almacen, cuenta, api, token):
    aprobar(almacen, cuenta)
    cuerpo = pedido(cuenta)
    r = enviar(api, token, cuerpo)
    assert r.status_code == 200 and r.json()["resultado"] == "PLANTILLA", r.json()
    assert enviar(api, token, cuerpo).json() == r.json()
    assert len(envios(almacen)) == 1


def test_la_ruta_responde_409_si_la_clave_se_repite_con_otro_cuerpo(almacen, cuenta, api, token):
    aprobar(almacen, cuenta)
    cuerpo = pedido(cuenta)
    assert enviar(api, token, cuerpo).status_code == 200
    r = enviar(api, token, cuerpo | {"nombre": "Beto"})
    assert r.status_code == 409 and r.json()["code"] == "idempotencia_conflicto", r.json()


def test_la_ruta_responde_422_si_la_clave_no_es_el_difusion_envio_id(almacen, cuenta, api, token):
    r = enviar(api, token, pedido(cuenta), clave=str(nuevo_id()))
    assert r.status_code == 422, r.json()


def test_la_ruta_responde_422_con_un_origen_desconocido_o_una_variable_vacia(almacen, cuenta, api, token):
    cuerpo = pedido(cuenta)
    cuerpo["consentimiento"]["origen"] = "LANDING"
    assert enviar(api, token, cuerpo).status_code == 422
    vacia = pedido(cuenta)
    vacia["plantilla"]["variables"]["2"] = ""
    assert enviar(api, token, vacia).status_code == 422


def test_la_ruta_responde_403_sin_credencial_de_servicio_y_401_sin_credencial(almacen, cuenta, api, token):
    cuerpo = pedido(cuenta)
    Autenticacion(almacen).alta_operador(
        cuenta["ambito"], "operadora", "solo-pruebas-12345678", ["channel:send"], [cuenta["id"]]
    )
    csrf = api.post("/v1/sesion", json={"login": "operadora", "password": "solo-pruebas-12345678"}).json()
    r = api.post(
        "/v1/difusion",
        json=cuerpo,
        headers={"Idempotency-Key": cuerpo["difusion_envio_id"], "X-CSRF-Token": csrf["csrf_token"]},
    )
    assert r.status_code == 403 and r.json()["code"] == "credencial_servicio_requerida"
    assert envios(almacen) == []


def test_la_ruta_responde_401_sin_credencial(almacen, cuenta):
    with TestClient(crear_app(almacen.settings, almacen)) as limpio:
        cuerpo = pedido(cuenta)
        r = limpio.post("/v1/difusion", json=cuerpo, headers={"Idempotency-Key": cuerpo["difusion_envio_id"]})
    assert r.status_code == 401


def test_un_postulante_conocido_por_el_bot_se_rechaza_sin_enviar_ni_autorizar(
    almacen, cuenta, api, principal
):
    aprobar(almacen, cuenta)
    anunciar(almacen, telefono="+" + TELEFONO)
    r = difundir(almacen, principal, pedido(cuenta))
    assert (r.resultado, r.motivo) == ("RECHAZADO", "postulante")
    assert envios(almacen) == [] and autorizaciones(almacen) == []
    # Otra persona de la misma lista sí recibe su plantilla.
    otra = difundir(almacen, principal, pedido(cuenta, interlocutor="51999999002"))
    assert otra.resultado == "PLANTILLA"


def evidencia_guardada(almacen, clave):
    with almacen.conexion() as conn:
        return conn.execute("SELECT evidencia FROM difusion_envio WHERE id=%s", (clave,)).fetchone()[
            "evidencia"
        ]


@pytest.mark.parametrize("categoria", ["MARKETING", "UTILITY", None])
def test_una_plantilla_con_fila_de_tramite_sale_y_deja_guardada_la_evidencia(
    almacen, cuenta, api, principal, categoria
):
    # En producción todas las filas son TRAMITE, también las de MARKETING: la política exige que la plantilla
    # y la autorización tengan la misma finalidad: sale como trámite y la evidencia queda en difusion_envio.
    aprobar(almacen, cuenta, finalidad="TRAMITE")
    cuerpo = pedido(cuenta)
    if categoria:
        cuerpo["categoria"] = categoria
    r = difundir(almacen, principal, cuerpo)
    assert r.resultado == "PLANTILLA" and r.envio_id, r
    assert {a["finalidad"] for a in autorizaciones(almacen)} == {"TRAMITE"}
    evidencia = evidencia_guardada(almacen, cuerpo["difusion_envio_id"])
    assert (evidencia["origen"], evidencia["version"]) == ("IMPORTADO_ACEPTO", "excel-v1")
    assert evidencia["evidencia"] == cuerpo["consentimiento"]["evidencia"]
    assert evidencia["difusion_envio_id"] == cuerpo["difusion_envio_id"]
    assert evidencia["categoria"] == categoria
    assert len(despachar(almacen).enviados) == 1


def test_con_fila_de_campana_la_evidencia_queda_en_la_autorizacion_y_tambien_en_el_envio(
    almacen, cuenta, api, principal
):
    aprobar(almacen, cuenta, finalidad="CAMPANA")
    cuerpo = pedido(cuenta, categoria="MARKETING")
    assert difundir(almacen, principal, cuerpo).resultado == "PLANTILLA"
    [aut] = autorizaciones(almacen)
    assert (
        aut["finalidad"] == "CAMPANA"
        and aut["evidencia"]["evidencia"] == cuerpo["consentimiento"]["evidencia"]
    )
    assert evidencia_guardada(almacen, cuerpo["difusion_envio_id"])["origen"] == "IMPORTADO_ACEPTO"


def test_sin_evidencia_o_con_baja_no_se_guarda_evidencia(almacen, cuenta, api, principal):
    aprobar(almacen, cuenta)
    dar_de_baja(almacen, cuenta)
    cuerpo = pedido(cuenta)
    assert difundir(almacen, principal, cuerpo).resultado == "SUPRIMIDO"
    assert evidencia_guardada(almacen, cuerpo["difusion_envio_id"]) is None


def test_la_difusion_guarda_el_nombre_de_la_persona_para_la_conversacion_posterior(
    almacen, cuenta, api, principal
):
    aprobar(almacen, cuenta)
    cuerpo = pedido(cuenta, nombre="Ana Lista")
    difundir(almacen, principal, cuerpo)
    with almacen.conexion() as conn:
        fila = conn.execute("SELECT nombre FROM difusion_envio").fetchone()
    assert fila["nombre"] == "Ana Lista"
