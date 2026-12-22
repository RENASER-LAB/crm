"""Números de WhatsApp: alta por el registro integrado, edición y revisión (spec 025: T001 a T006)."""

import base64
import os

import pytest
from fastapi.testclient import TestClient
from pydantic import SecretStr

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.modelos import nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.cifrado import cifrar, descifrar
from renaser_conversacion.infraestructura.consola import aprovisionar
from renaser_conversacion.infraestructura.meta_registro import RegistroMetaFake

CLAVE_TOKENS = base64.b64encode(os.urandom(32)).decode()
WABA = "1895731004722615"
KELIN = {
    "id": "5551234567",
    "display_phone_number": "+51 969 485 100",
    "verified_name": "Kelin Merma",
    "is_on_biz_app": True,
    "platform_type": "CLOUD_API",
    "quality_rating": "GREEN",
    "status": "CONNECTED",
}


def cab(token, clave=None, revision=None):
    h = {"Authorization": f"Bearer {token}"}
    if clave:
        h["Idempotency-Key"] = clave
    if revision is not None:
        h["If-Match"] = str(revision)
    return h


@pytest.fixture
def principal(almacen, cuenta):
    with almacen.conexion() as conn:
        return conn.execute(
            "UPDATE cuenta_canal SET principal=true,nombre='Renaser',revision=revision+1 "
            "WHERE id=%s RETURNING *",
            (cuenta["id"],),
        ).fetchone()


@pytest.fixture
def registro():
    return RegistroMetaFake(numeros={WABA: [KELIN]})


@pytest.fixture
def token(almacen, principal):
    return Autenticacion(almacen).alta_servicio(
        principal["ambito"], ["numeros:admin", "chat:read"], [principal["id"]]
    )


@pytest.fixture
def cliente(almacen, principal, registro, token):
    ajustes = almacen.settings.model_copy(update={"clave_tokens": SecretStr(CLAVE_TOKENS)})
    app = crear_app(ajustes, almacen)
    with TestClient(app) as c:
        app.state.registro = registro
        yield c


def conectar(cliente, token, clave="k1", **extra):
    cuerpo = {"code": "codigo-del-registro", "waba_id": WABA} | extra
    return cliente.post("/v1/numeros/conectar", json=cuerpo, headers=cab(token, clave))


def test_el_numero_de_hoy_queda_principal_y_activo(almacen, cliente, token, principal):
    r = cliente.get("/v1/numeros", headers=cab(token))
    assert r.status_code == 200, r.text
    [uno] = r.json()["items"]
    assert (uno["principal"], uno["estado"], uno["proposito"]) == (True, "ACTIVO", "EVENTOS")
    assert uno["phone_number_id"] == "111" and "token" not in str(uno)


def test_la_migracion_deja_principal_a_la_unica_cuenta_nueva(almacen):
    # El relleno corre al migrar; aquí se comprueba la regla con una cuenta creada antes de 028.
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM cuenta_canal WHERE principal").fetchone()["n"] == 0
        a = nuevo_id()
        conn.execute(
            "INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase) VALUES(%s,'x','1','NUEVO')", (a,)
        )
        conn.execute("UPDATE cuenta_canal SET principal=true,revision=revision+1 WHERE id=%s", (a,))
        with pytest.raises(Exception, match="cuenta_canal_principal"):
            conn.execute(
                "INSERT INTO cuenta_canal(id,ambito,cuenta_externa,principal) VALUES(%s,'x','2',true)",
                (nuevo_id(),),
            )


def test_conectar_da_de_alta_el_numero_cifra_el_token_y_suscribe_la_app(
    almacen, cliente, token, registro, principal
):
    r = conectar(cliente, token)
    assert r.status_code == 201, r.text
    numero = r.json()
    assert (numero["estado"], numero["principal"], numero["coexistencia"]) == ("POR_CONECTAR", False, True)
    assert (numero["nombre"], numero["numero_visible"]) == ("Kelin Merma", "51969485100")
    assert numero["phone_number_id"] == KELIN["id"]
    assert registro.suscritas == [WABA]
    with almacen.conexion() as conn:
        fila = conn.execute("SELECT * FROM cuenta_canal WHERE cuenta_externa=%s", (KELIN["id"],)).fetchone()
        assert (fila["fase"], fila["ambito"], fila["waba_id"]) == ("NUEVO", principal["ambito"], WABA)
        assert descifrar(CLAVE_TOKENS, fila["token_cifrado"]).startswith("token-de-ensayo-")
        auditoria = conn.execute(
            "SELECT datos::text AS d FROM auditoria WHERE accion='numero:conectar'"
        ).fetchall()
    # El token no aparece en ninguna respuesta, ni en la auditoría.
    secreto = descifrar(CLAVE_TOKENS, fila["token_cifrado"])
    assert secreto not in r.text and secreto not in cliente.get("/v1/numeros", headers=cab(token)).text
    assert auditoria and all(secreto not in a["d"] for a in auditoria)


def test_conectar_es_idempotente_por_phone_number_id(almacen, cliente, token, registro):
    primero = conectar(cliente, token, "a").json()
    segundo = conectar(cliente, token, "b")
    assert segundo.status_code == 201
    assert segundo.json()["id"] == primero["id"]
    with almacen.conexion() as conn:
        assert (
            conn.execute(
                "SELECT count(*) AS n FROM cuenta_canal WHERE cuenta_externa=%s", (KELIN["id"],)
            ).fetchone()["n"]
            == 1
        )


def test_conectar_suma_el_numero_a_la_credencial_y_a_la_consola(almacen, cliente, token, principal):
    Autenticacion(almacen).alta_operador(
        principal["ambito"], "consola", "clave-ficticia-1234", ["chat:read"], [principal["id"]]
    )
    numero = conectar(cliente, token).json()
    with almacen.conexion() as conn:
        cred = conn.execute("SELECT cuentas FROM credencial_servicio WHERE NOT revocada").fetchall()
        consola = conn.execute("SELECT cuentas FROM operador WHERE login='consola'").fetchone()
    assert any(str(numero["id"]) in map(str, c["cuentas"]) for c in cred)
    assert str(numero["id"]) in map(str, consola["cuentas"])
    # Y ya puede editarlo sin esperar al aprovisionamiento.
    assert cliente.get("/v1/numeros", headers=cab(token)).json()["items"][1]["id"] == numero["id"]


@pytest.mark.parametrize(
    ("cuerpo", "estado", "codigo"),
    [
        ({"code": "malo-no-sirve"}, 422, "code_invalido"),
        ({"phone_number_id": "99999"}, 422, "sin_numeros"),
    ],
)
def test_errores_de_meta_al_conectar(cliente, token, cuerpo, estado, codigo):
    r = conectar(cliente, token, **cuerpo)
    assert r.status_code == estado
    assert r.json()["code"] == codigo


def test_la_cuenta_con_varios_numeros_exige_elegir(cliente, token, registro):
    otro = KELIN | {"id": "5559999999", "display_phone_number": "+51 900 000 111"}
    registro.numeros[WABA] = [KELIN, otro]
    r = conectar(cliente, token)
    assert (r.status_code, r.json()["code"]) == (409, "varios_numeros_en_la_cuenta")
    ok = conectar(cliente, token, "k2", phone_number_id="5559999999")
    assert ok.status_code == 201 and ok.json()["numero_visible"] == "51900000111"


def test_conectar_exige_scope_clave_y_clave_de_tokens(almacen, principal, token, cliente):
    sin_scope = Autenticacion(almacen).alta_servicio(principal["ambito"], ["chat:read"], [principal["id"]])
    assert conectar(cliente, sin_scope).status_code == 403
    assert (
        cliente.post(
            "/v1/numeros/conectar", json={"code": "codigo-del-registro", "waba_id": WABA}, headers=cab(token)
        ).status_code
        == 422
    )
    ajustes = almacen.settings
    with TestClient(crear_app(ajustes, almacen)) as sin_clave:
        r = conectar(sin_clave, token)
        assert (r.status_code, r.json()["code"]) == (503, "clave_tokens_no_configurada")


def test_un_numero_de_otro_ambito_no_se_toma(almacen, cliente, token):
    with almacen.conexion() as conn:
        conn.execute(
            "INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase) VALUES(%s,'otro',%s,'NUEVO')",
            (nuevo_id(), KELIN["id"]),
        )
    r = conectar(cliente, token)
    assert (r.status_code, r.json()["code"]) == (409, "numero_de_otro_ambito")


def test_editar_con_revision_ventas_y_guia(cliente, token):
    numero = conectar(cliente, token).json()
    url = f"/v1/numeros/{numero['id']}"
    r = cliente.patch(url, json={"proposito": "MARCA"}, headers=cab(token, revision=numero["revision"]))
    assert (r.status_code, r.json()["code"]) == (422, "proposito_sin_guia")
    r = cliente.patch(
        url,
        json={"proposito": "MARCA", "guia": "Kelin Merma ofrece acompañamiento.", "nombre": "Kelin"},
        headers=cab(token, revision=numero["revision"]),
    )
    assert r.status_code == 200, r.text
    editado = r.json()
    # `MARCA` es el nombre anterior de VENTAS: entra y se guarda VENTAS.
    assert (editado["proposito"], editado["nombre"], editado["revision"]) == (
        "VENTAS",
        "Kelin",
        numero["revision"] + 1,
    )
    # Una revisión vieja se rechaza; borrar la guía de una marca también.
    viejo = cliente.patch(url, json={"nombre": "Otra"}, headers=cab(token, revision=numero["revision"]))
    assert (viejo.status_code, viejo.json()["code"]) == (409, "revision_desactualizada")
    sin_guia = cliente.patch(url, json={"guia": None}, headers=cab(token, revision=editado["revision"]))
    assert (sin_guia.status_code, sin_guia.json()["code"]) == (422, "proposito_sin_guia")
    assert cliente.patch(url, json={"nombre": "x"}, headers=cab(token)).status_code == 422


def test_pausar_y_reanudar_exigen_la_revision_en_verde(almacen, cliente, token, registro, principal):
    [uno] = cliente.get("/v1/numeros", headers=cab(token)).json()["items"]
    url = f"/v1/numeros/{uno['id']}"
    pausado = cliente.patch(url, json={"estado": "PAUSADO"}, headers=cab(token, revision=uno["revision"]))
    assert pausado.status_code == 200 and pausado.json()["estado"] == "PAUSADO"
    # Con «conectado» en rojo no se reanuda.
    registro.rojo = {"conectado"}
    rojo = cliente.patch(
        url, json={"estado": "ACTIVO"}, headers=cab(token, revision=pausado.json()["revision"])
    )
    assert (rojo.status_code, rojo.json()["code"]) == (422, "no_se_puede_activar")
    registro.rojo = set()
    # El principal usa el token global; en ensayo no hay ninguno, así que se le pone uno propio.
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE cuenta_canal SET token_cifrado=%s,revision=revision+1 WHERE id=%s",
            (cifrar(CLAVE_TOKENS, "token-del-principal"), principal["id"]),
        )
    revision = pausado.json()["revision"] + 1
    ok = cliente.patch(url, json={"estado": "ACTIVO"}, headers=cab(token, revision=revision))
    assert ok.status_code == 200 and ok.json()["estado"] == "ACTIVO", ok.text


def test_los_estados_del_sistema_no_se_fijan_a_mano(cliente, token):
    numero = conectar(cliente, token).json()
    url = f"/v1/numeros/{numero['id']}"
    r = cliente.patch(url, json={"estado": "DESCONECTADO"}, headers=cab(token, revision=numero["revision"]))
    assert r.status_code == 422
    r = cliente.patch(url, json={"estado": "PAUSADO"}, headers=cab(token, revision=numero["revision"]))
    assert (r.status_code, r.json()["code"]) == (422, "estado_no_editable")


def test_comprobar_y_la_activacion_con_el_primer_aviso(almacen, cliente, token, registro):
    numero = conectar(cliente, token).json()
    url = f"/v1/numeros/{numero['id']}/comprobar"
    r = cliente.post(url, headers=cab(token))
    assert r.status_code == 200, r.text
    cuerpo = r.json()
    assert cuerpo["listo"] is True
    assert [p["clave"] for p in cuerpo["puntos"]][0] == "token"
    assert {p["clave"]: p["ok"] for p in cuerpo["puntos"]}["ultimo_aviso"] is False
    # Sin aviso de Meta todavía, sigue POR_CONECTAR aunque la revisión esté en verde.
    assert cliente.get("/v1/numeros", headers=cab(token)).json()["items"][1]["estado"] == "POR_CONECTAR"
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE cuenta_canal SET ultimo_aviso=now(),revision=revision+1 WHERE id=%s", (numero["id"],)
        )
    assert cliente.post(url, headers=cab(token)).json()["listo"] is True
    assert cliente.get("/v1/numeros", headers=cab(token)).json()["items"][1]["estado"] == "ACTIVO"


def test_comprobar_en_rojo_no_activa_y_nombra_el_punto(almacen, cliente, token, registro):
    numero = conectar(cliente, token).json()
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE cuenta_canal SET ultimo_aviso=now(),revision=revision+1 WHERE id=%s", (numero["id"],)
        )
    registro.rojo = {"app_suscrita"}
    cuerpo = cliente.post(f"/v1/numeros/{numero['id']}/comprobar", headers=cab(token)).json()
    assert cuerpo["listo"] is False
    assert "app_suscrita" in [p["clave"] for p in cuerpo["puntos"] if not p["ok"]]
    assert cliente.get("/v1/numeros", headers=cab(token)).json()["items"][1]["estado"] == "POR_CONECTAR"


def test_comprobar_un_numero_ajeno_o_inexistente(cliente, token):
    assert cliente.post(f"/v1/numeros/{nuevo_id()}/comprobar", headers=cab(token)).status_code == 404


def test_la_consola_recibe_el_scope_y_los_demas_numeros_del_ambito(almacen, cliente, token, principal):
    """`aprovisionar` agrega numeros:admin a la credencial y los números nuevos al operador «consola»."""
    numero = conectar(cliente, token).json()
    ajustes = almacen.settings.model_copy(
        update={"crm_cuentas": frozenset({principal["id"]}), "consola_token": SecretStr("t" * 40)}
    )
    resultado = aprovisionar(almacen, ajustes)
    assert resultado is not None
    assert str(numero["id"]) in map(str, resultado["cuentas"])
    with almacen.conexion() as conn:
        cred = conn.execute(
            "SELECT scopes FROM credencial_servicio WHERE id=%s", (resultado["credencial_id"],)
        ).fetchone()
    assert "numeros:admin" in cred["scopes"]
    assert "crm:capturas" in cred["scopes"]  # spec 042, R22: el CRM lee y resuelve las capturas de pago


def test_plantillas_del_numero_usan_la_waba_y_el_token_de_ese_numero(
    almacen, cliente, token, registro, principal
):
    numero = conectar(cliente, token).json()
    plantilla = {
        "name": "interes_evento",
        "language": "es",
        "category": "UTILITY",
        "components": [{"type": "BODY", "text": "Hola {{1}}, ¿te interesa {{2}}?"}],
    }
    r = cliente.post(f"/v1/numeros/{numero['id']}/plantillas", json=plantilla, headers=cab(token))
    assert r.status_code == 201, r.text
    assert r.json()["status"] == "PENDING"
    with almacen.conexion() as conn:
        fila = conn.execute("SELECT token_cifrado FROM cuenta_canal WHERE id=%s", (numero["id"],)).fetchone()
    secreto = descifrar(CLAVE_TOKENS, fila["token_cifrado"])
    # La llamada a Meta salió por la WABA de Kelin y con SU token; el token no vuelve por la API.
    assert [(w, t) for w, t, _ in registro.plantillas_creadas] == [(WABA, secreto)]
    assert secreto not in r.text
    leidas = cliente.get(f"/v1/numeros/{numero['id']}/plantillas", headers=cab(token))
    assert leidas.status_code == 200, leidas.text
    assert [p["name"] for p in leidas.json()["items"]] == ["interes_evento"]
    assert registro.plantillas_leidas == [(WABA, secreto)] and secreto not in leidas.text


def test_el_principal_sin_waba_propia_no_crea_plantillas_por_aqui(cliente, token, principal):
    r = cliente.post(
        f"/v1/numeros/{principal['id']}/plantillas",
        json={
            "name": "x",
            "language": "es",
            "category": "UTILITY",
            "components": [{"type": "BODY", "text": "Hola"}],
        },
        headers=cab(token),
    )
    assert r.status_code == 422 and r.json()["code"] == "numero_sin_waba"


@pytest.mark.parametrize("proposito", ["VENTAS", "EVENTOS", "SEGUIMIENTO", "SOPORTE"])
def test_los_cuatro_propositos(cliente, token, proposito):
    numero = conectar(cliente, token).json()
    r = cliente.patch(
        f"/v1/numeros/{numero['id']}",
        json={"proposito": proposito, "guia": "Una guía."},
        headers=cab(token, revision=numero["revision"]),
    )
    assert r.status_code == 200, r.text
    assert r.json()["proposito"] == proposito


@pytest.mark.parametrize("proposito", ["VENTAS", "SEGUIMIENTO", "SOPORTE"])
def test_los_propositos_con_guia_la_exigen_y_eventos_no(cliente, token, proposito):
    numero = conectar(cliente, token).json()
    r = cliente.patch(
        f"/v1/numeros/{numero['id']}",
        json={"proposito": proposito},
        headers=cab(token, revision=numero["revision"]),
    )
    assert (r.status_code, r.json()["code"]) == (422, "proposito_sin_guia")
    ok = cliente.patch(
        f"/v1/numeros/{numero['id']}",
        json={"proposito": "EVENTOS"},
        headers=cab(token, revision=numero["revision"]),
    )
    assert ok.status_code == 200 and ok.json()["proposito"] == "EVENTOS"


def test_un_proposito_desconocido_se_rechaza(cliente, token):
    numero = conectar(cliente, token).json()
    r = cliente.patch(
        f"/v1/numeros/{numero['id']}",
        json={"proposito": "OTRO"},
        headers=cab(token, revision=numero["revision"]),
    )
    assert r.status_code == 422


def test_el_asistente_de_un_numero(almacen, cliente, token):
    numero = conectar(cliente, token).json()
    assert numero["asistente_nombre"] is None and numero["asistente_notas_voz"] == []
    url = f"/v1/numeros/{numero['id']}"
    foto = {"clave": "asistente/1/foto.png", "nombre": "foto.png", "mime": "image/png", "bytes": 1200}
    nota = {
        "id": "n1",
        "etiqueta": "Saludo",
        "clave": "asistente/1/n1.ogg",
        "nombre": "saludo.ogg",
        "mime": "audio/ogg",
        "bytes": 5000,
    }
    r = cliente.patch(
        url,
        json={
            "asistente_nombre": "  Mía ",
            "asistente_tono": "cercano y breve",
            "asistente_foto": foto,
            "asistente_notas_voz": [nota],
        },
        headers=cab(token, revision=numero["revision"]),
    )
    assert r.status_code == 200, r.text
    cuerpo = r.json()
    assert cuerpo["asistente_nombre"] == "Mía" and cuerpo["asistente_tono"] == "cercano y breve"
    assert cuerpo["asistente_foto"] == foto and cuerpo["asistente_notas_voz"] == [nota]
    assert cuerpo["revision"] == numero["revision"] + 1 and "token" not in str(cuerpo)
    with almacen.conexion() as conn:
        auditoria = conn.execute(
            "SELECT datos FROM auditoria WHERE accion='numero:editar' ORDER BY created_at DESC LIMIT 1"
        ).fetchone()["datos"]
    assert "asistente_nombre" in auditoria["campos"] and "Mía" not in str(auditoria)
    # Quitar la foto y las notas deja NULL y [].
    r = cliente.patch(
        url,
        json={"asistente_foto": None, "asistente_notas_voz": None},
        headers=cab(token, revision=cuerpo["revision"]),
    )
    assert r.status_code == 200, r.text
    assert r.json()["asistente_foto"] is None and r.json()["asistente_notas_voz"] == []


def test_el_asistente_respeta_sus_limites(cliente, token):
    numero = conectar(cliente, token).json()
    url = f"/v1/numeros/{numero['id']}"
    cab_ = cab(token, revision=numero["revision"])
    assert cliente.patch(url, json={"asistente_nombre": "x" * 41}, headers=cab_).status_code == 422
    assert cliente.patch(url, json={"asistente_tono": "x" * 61}, headers=cab_).status_code == 422
    nota = {"id": "n", "etiqueta": "e", "clave": "c", "nombre": "n.ogg", "mime": "audio/ogg", "bytes": 1}
    seis = [nota | {"id": f"n{i}"} for i in range(6)]
    assert cliente.patch(url, json={"asistente_notas_voz": seis}, headers=cab_).status_code == 422
    # Una revisión vieja sigue siendo 409 también con los campos nuevos.
    ok = cliente.patch(url, json={"asistente_nombre": "Mía"}, headers=cab_)
    assert ok.status_code == 200
    viejo = cliente.patch(url, json={"asistente_nombre": "Luz"}, headers=cab_)
    assert (viejo.status_code, viejo.json()["code"]) == (409, "revision_desactualizada")


def test_una_nota_de_voz_sin_etiqueta_se_acepta(cliente, token):
    """El CRM guarda la nota sin etiqueta si viene en blanco: el bot no debe rechazarla (archivo huérfano)."""
    numero = conectar(cliente, token).json()
    nota = {"id": "n1", "etiqueta": None, "clave": "c", "nombre": "n.ogg", "mime": "audio/ogg", "bytes": 1}
    r = cliente.patch(
        f"/v1/numeros/{numero['id']}",
        json={"asistente_notas_voz": [nota]},
        headers=cab(token, revision=numero["revision"]),
    )
    assert r.status_code == 200
    assert r.json()["asistente_notas_voz"][0]["etiqueta"] is None


def test_el_agente_con_ia_nace_apagado_y_se_enciende_y_ajusta_por_numero(almacen, cliente, token):
    """Spec 041, FR-02, FR-18, FR-50: interruptor, espera (3 a 15), tope (1 a 100) y complemento (3 000)."""
    numero = conectar(cliente, token).json()
    assert (numero["agente_ia"], numero["agente_espera_s"], numero["agente_tope_dia"]) == (False, 8, 20)
    url, revision = f"/v1/numeros/{numero['id']}", numero["revision"]
    r = cliente.patch(
        url,
        json={
            "agente_ia": True,
            "agente_espera_s": 5,
            "agente_tope_dia": 30,
            "agente_instrucciones": " Sé breve ",
        },
        headers=cab(token, revision=revision),
    )
    assert r.status_code == 200, r.text
    e = r.json()
    assert (e["agente_ia"], e["agente_espera_s"], e["agente_tope_dia"], e["agente_instrucciones"]) == (
        True,
        5,
        30,
        "Sé breve",
    )
    for malo in (
        {"agente_espera_s": 2},
        {"agente_espera_s": 16},
        {"agente_tope_dia": 0},
        {"agente_tope_dia": 101},
        {"agente_instrucciones": "x" * 3001},
        {"agente_ia": None},
    ):
        r = cliente.patch(url, json=malo, headers=cab(token, revision=e["revision"]))
        assert r.status_code == 422, malo
    r = cliente.patch(url, json={"agente_ia": False}, headers=cab(token, revision=e["revision"]))
    assert r.json()["agente_ia"] is False
    with almacen.conexion() as conn:
        auditoria = conn.execute(
            "SELECT count(*) AS n FROM auditoria WHERE accion='numero:editar'"
        ).fetchone()
    assert auditoria["n"] >= 2


def test_la_espera_de_la_primera_respuesta_y_el_cierre_se_ajustan_por_numero(cliente, token):
    """Incidente I-008: espera de 0 a 600 s y cierre de hasta 300 caracteres; nacen apagados."""
    numero = conectar(cliente, token).json()
    assert (numero["primera_espera_s"], numero["cierre"]) == (0, None)
    url = f"/v1/numeros/{numero['id']}"
    r = cliente.patch(
        url,
        json={"primera_espera_s": 180, "cierre": " Estamos aquí para ayudarte 🤗 "},
        headers=cab(token, revision=numero["revision"]),
    )
    assert r.status_code == 200, r.text
    e = r.json()
    assert (e["primera_espera_s"], e["cierre"]) == (180, "Estamos aquí para ayudarte 🤗")
    for malo in (
        {"primera_espera_s": -1},
        {"primera_espera_s": 601},
        {"primera_espera_s": None},
        {"cierre": "x" * 301},
    ):
        assert cliente.patch(url, json=malo, headers=cab(token, revision=e["revision"])).status_code == 422, (
            malo
        )
    r = cliente.patch(
        url, json={"cierre": None, "primera_espera_s": 0}, headers=cab(token, revision=e["revision"])
    )
    assert (r.json()["primera_espera_s"], r.json()["cierre"]) == (0, None)


def test_las_palabras_de_activacion_se_guardan_limpias_y_vacias_responden_todo(cliente, token):
    numero = conectar(cliente, token).json()
    assert numero["palabras_activacion"] == []
    url = f"/v1/numeros/{numero['id']}"
    r = cliente.patch(
        url,
        json={"palabras_activacion": [" vip ", "vip", "riqueza con proposito"]},
        headers=cab(token, revision=numero["revision"]),
    )
    assert r.status_code == 200, r.text
    assert r.json()["palabras_activacion"] == ["vip", "riqueza con proposito"]
    malo = {"palabras_activacion": ["x"]}
    assert cliente.patch(url, json=malo, headers=cab(token, revision=r.json()["revision"])).status_code == 422
    r = cliente.patch(
        url, json={"palabras_activacion": None}, headers=cab(token, revision=r.json()["revision"])
    )
    assert r.json()["palabras_activacion"] == []
