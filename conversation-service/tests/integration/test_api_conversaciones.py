from datetime import datetime, timedelta

import pytest
from conftest import entrada
from fastapi.testclient import TestClient

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.modelos import Propuesta, ahora, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.workers.cola import Cola
from renaser_conversacion.workers.envios import Despachador


@pytest.fixture
def operador(almacen, cuenta):
    return Autenticacion(almacen).alta_operador(
        cuenta["ambito"],
        "rosa-bandeja",
        "solo-pruebas-12345678",
        ["chat:read", "chat:assign", "chat:send"],
        [cuenta["id"]],
    )


@pytest.fixture
def cliente(almacen, operador):
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        result = client.post(
            "/v1/sesion", json={"login": "rosa-bandeja", "password": "solo-pruebas-12345678"}
        )
        assert result.status_code == 200
        client.headers["X-CSRF-Token"] = result.json()["csrf_token"]
        yield client


def cargar(almacen, provider="m1", telefono="51999999001", fecha=None):
    m = entrada(provider, remitente=telefono)
    if fecha:
        m = m.model_copy(update={"timestamp": fecha})
    almacen.ingresar([m])
    with almacen.conexion() as conn:
        return conn.execute(
            """SELECT c.* FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
            WHERE i.interlocutor=%s""",
            (telefono,),
        ).fetchone()


def tomar(cliente, c):
    r = cliente.post(
        f"/v1/conversaciones/{c['id']}/atencion",
        json={
            "action": "TOMAR",
            "expected_revision": c["revision"],
        },
        headers={"Idempotency-Key": str(nuevo_id())},
    )
    assert r.status_code == 200, r.text
    return r.json()


def solicitud(c, t, texto="Respuesta humana de prueba"):
    return {
        "request_id": str(nuevo_id()),
        "account_id": str(c["cuenta_id"]),
        "origin": "MANUAL",
        "conversation_id": str(c["id"]),
        "subject_ref": t["subject_ref"],
        "authorization_ref": t["authorization_ref"],
        "content": {"type": "text", "body": texto},
        "valid_until": (ahora() + timedelta(minutes=5)).isoformat(),
        "correlation_id": str(nuevo_id()),
        "expected_revision": t["revision"],
    }


def test_sesion_restaurada_rota_csrf_y_revocacion(almacen, cuenta, cliente, operador):
    viejo = cliente.headers["X-CSRF-Token"]
    r = cliente.get("/v1/sesion")
    assert r.status_code == 200 and r.json()["csrf_token"] != viejo
    assert r.json()["cuentas"] == [str(cuenta["id"])]
    c = cargar(almacen)
    assert (
        cliente.post(
            f"/v1/conversaciones/{c['id']}/atencion",
            json={
                "action": "TOMAR",
                "expected_revision": c["revision"],
            },
            headers={"Idempotency-Key": str(nuevo_id())},
        ).status_code
        == 403
    )
    cliente.headers["X-CSRF-Token"] = r.json()["csrf_token"]
    tomar(cliente, c)
    Autenticacion(almacen).revocar_operador(operador["id"])
    assert cliente.get("/v1/sesion").status_code == 401
    assert cliente.get("/v1/cuentas").status_code == 401


def test_cuentas_lista_paginacion_y_cursores_ajenos(almacen, cuenta, cliente):
    ajena = almacen.crear_cuenta("otro-ambito", "222", "NUEVO")
    for n in range(3):
        cargar(almacen, f"m{n}", f"5199999900{n}")
    r = cliente.get("/v1/cuentas")
    assert r.status_code == 200 and [x["account_id"] for x in r.json()["items"]] == [str(cuenta["id"])]
    url = f"/v1/conversaciones?account_id={cuenta['id']}&limit=2"
    primera = cliente.get(url).json()
    segunda = cliente.get(
        url, params={"account_id": str(cuenta["id"]), "limit": 2, "cursor": primera["next_cursor"]}
    ).json()
    assert len(primera["items"]) == 2 and len(segunda["items"]) == 1
    assert not set(x["conversation_id"] for x in primera["items"]) & set(
        x["conversation_id"] for x in segunda["items"]
    )
    assert cliente.get("/v1/conversaciones", params={"account_id": str(ajena["id"])}).status_code == 403
    assert (
        cliente.get(
            "/v1/conversaciones",
            params={"account_id": str(cuenta["id"]), "cursor": primera["next_cursor"], "search": "001"},
        ).status_code
        == 422
    )
    assert (
        cliente.get("/v1/conversaciones", params={"account_id": str(cuenta["id"]), "limit": 101}).status_code
        == 422
    )


def test_mensajes_paginados_y_aislamiento(almacen, cuenta, cliente):
    c = cargar(almacen)
    cargar(almacen, "m2")
    cargar(almacen, "m3")
    url = f"/v1/conversaciones/{c['id']}/mensajes"
    r = cliente.get(url, params={"limit": 2})
    assert r.status_code == 200 and [m["sequence"] for m in r.json()["items"]] == [2, 3]
    s = cliente.get(url, params={"limit": 2, "cursor": r.json()["next_cursor"]})
    assert [m["sequence"] for m in s.json()["items"]] == [1]
    assert all(m["source"] == "WHATSAPP" and m["execution"] is None for m in r.json()["items"])
    ajena = almacen.crear_cuenta("otro-ambito", "222", "NUEVO")
    almacen.ingresar([entrada("ajena", cuenta_externa=ajena["cuenta_externa"], remitente="51988888001")])
    with almacen.conexion() as conn:
        otro = conn.execute("SELECT id FROM conversacion WHERE cuenta_id=%s", (ajena["id"],)).fetchone()["id"]
    assert cliente.get(f"/v1/conversaciones/{otro}/mensajes").status_code == 403
    assert cliente.get(url, params={"cursor": r.json()["next_cursor"] + "alterado"}).status_code == 422


def test_manual_cien_reintentos_un_mensaje_y_resultado_canal(almacen, cuenta, cliente):
    c = cargar(almacen)
    t = tomar(cliente, c)
    body = solicitud(c, t)
    headers = {"Idempotency-Key": body["request_id"]}
    url = f"/v1/conversaciones/{c['id']}/mensajes"
    for _ in range(100):
        r = cliente.post(url, json=body, headers=headers)
        assert r.status_code == 202 and r.json()["execution"] == "PENDIENTE", r.text
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM envio").fetchone()["n"] == 1
        assert (
            conn.execute("SELECT count(*) AS n FROM mensaje WHERE direccion='SALIENTE'").fetchone()["n"] == 1
        )
        assert conn.execute("SELECT count(*) AS n FROM solicitud_negocio").fetchone()["n"] == 0
    body["content"]["body"] = "Otra petición con igual clave"
    assert cliente.post(url, json=body, headers=headers).status_code == 409

    class Canal:
        def enviar(self, envio):
            assert envio["origen"] == "MANUAL"
            return "proveedor-falso"

    assert Despachador(almacen, Canal()).una_vez()
    mensajes = cliente.get(url).json()["items"]
    assert mensajes[-1]["execution"] == "ACEPTADO" and mensajes[-1]["delivery"] is None
    assert mensajes[-1]["source"] == "MANUAL"


def test_manual_exige_csrf_responsable_revision_y_evidencia(almacen, cuenta, cliente):
    c = cargar(almacen)
    t = tomar(cliente, c)
    body = solicitud(c, t)
    url = f"/v1/conversaciones/{c['id']}/mensajes"
    csrf = cliente.headers.pop("X-CSRF-Token")
    assert cliente.post(url, json=body, headers={"Idempotency-Key": str(nuevo_id())}).status_code == 403
    cliente.headers["X-CSRF-Token"] = csrf
    body["expected_revision"] -= 1
    assert (
        cliente.post(url, json=body, headers={"Idempotency-Key": str(nuevo_id())}).json()["code"]
        == "revision_obsoleta"
    )
    body["expected_revision"] += 1
    body["subject_ref"]["evidence_hash"] = "0" * 64
    assert cliente.post(url, json=body, headers={"Idempotency-Key": str(nuevo_id())}).status_code == 422
    auth = Autenticacion(almacen)
    auth.alta_operador(
        cuenta["ambito"],
        "ana",
        "solo-pruebas-12345678",
        ["chat:read", "chat:assign", "chat:send"],
        [cuenta["id"]],
    )
    with TestClient(crear_app(almacen.settings, almacen)) as otro:
        login = otro.post("/v1/sesion", json={"login": "ana", "password": "solo-pruebas-12345678"}).json()
        body = solicitud(c, t)
        assert (
            otro.post(
                url,
                json=body,
                headers={"X-CSRF-Token": login["csrf_token"], "Idempotency-Key": str(nuevo_id())},
            ).status_code
            == 403
        )


@pytest.mark.parametrize("motivo", ["baja", "ventana_cerrada"])
def test_politica_antes_de_aceptar_manual(almacen, cuenta, cliente, motivo):
    c = cargar(almacen)
    t = tomar(cliente, c)
    body = solicitud(c, t)
    with almacen.conexion() as conn:
        if motivo == "baja":
            conn.execute(
                """INSERT INTO supresion(id,ambito,interlocutor,motivo,procedencia)
                VALUES(%s,%s,'51999999001','prueba','prueba')""",
                (nuevo_id(), cuenta["ambito"]),
            )
        else:
            conn.execute(
                "UPDATE conversacion SET ultima_entrada=%s,revision=revision+1 WHERE id=%s",
                (ahora() - timedelta(hours=25), c["id"]),
            )
            body["expected_revision"] += 1
    r = cliente.post(
        f"/v1/conversaciones/{c['id']}/mensajes", json=body, headers={"Idempotency-Key": str(nuevo_id())}
    )
    assert r.status_code == 409 and r.json()["code"] == motivo
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM envio").fetchone()["n"] == 0


def test_servicio_scope_y_revocacion_y_toma_explicitamente_delegada(almacen, cuenta, operador):
    auth = Autenticacion(almacen)
    token = auth.alta_servicio(cuenta["ambito"], ["chat:read", "chat:assign"], [cuenta["id"]])
    c = cargar(almacen)
    with TestClient(crear_app(almacen.settings, almacen)) as client:
        client.headers["Authorization"] = "Bearer " + token
        assert client.get("/v1/cuentas").status_code == 200
        body = {"action": "TOMAR", "expected_revision": c["revision"]}
        url = f"/v1/conversaciones/{c['id']}/atencion"
        assert client.post(url, json=body, headers={"Idempotency-Key": str(nuevo_id())}).status_code == 422
        body["operador_id"] = str(operador["id"])
        t = client.post(url, json=body, headers={"Idempotency-Key": str(nuevo_id())})
        assert t.status_code == 200
        envio = solicitud(c, t.json())
        assert (
            client.post(
                f"/v1/conversaciones/{c['id']}/mensajes",
                json=envio,
                headers={"Idempotency-Key": str(nuevo_id())},
            ).status_code
            == 403
        )
        auth.revocar_servicio(token)
        assert client.get("/v1/cuentas").status_code == 401


def test_solo_lectura_no_toma_y_envio_sin_toma_no_se_acepta(almacen, cuenta, cliente):
    auth = Autenticacion(almacen)
    token = auth.alta_servicio(cuenta["ambito"], ["chat:read"], [cuenta["id"]])
    c = cargar(almacen)
    with TestClient(crear_app(almacen.settings, almacen)) as solo_lectura:
        solo_lectura.headers["Authorization"] = "Bearer " + token
        assert solo_lectura.get("/v1/cuentas").status_code == 200
        assert (
            solo_lectura.post(
                f"/v1/conversaciones/{c['id']}/atencion",
                json={
                    "action": "TOMAR",
                    "expected_revision": c["revision"],
                },
                headers={"Idempotency-Key": str(nuevo_id())},
            ).status_code
            == 403
        )
    t = tomar(cliente, c)
    cerrar = cliente.post(
        f"/v1/conversaciones/{c['id']}/atencion",
        json={
            "action": "CERRAR",
            "expected_revision": t["revision"],
        },
        headers={"Idempotency-Key": str(nuevo_id())},
    )
    assert cerrar.status_code == 200
    envio = solicitud(c, t)
    envio["expected_revision"] = cerrar.json()["revision"]
    r = cliente.post(
        f"/v1/conversaciones/{c['id']}/mensajes", json=envio, headers={"Idempotency-Key": str(nuevo_id())}
    )
    assert r.status_code == 409 and r.json()["code"] == "operador_no_responsable"


def test_envio_con_autorizacion_inventada_no_crea_outbox(almacen, cuenta, cliente):
    c = cargar(almacen)
    t = tomar(cliente, c)
    envio = solicitud(c, t)
    envio["authorization_ref"]["id"] = str(nuevo_id())
    r = cliente.post(
        f"/v1/conversaciones/{c['id']}/mensajes", json=envio, headers={"Idempotency-Key": str(nuevo_id())}
    )
    assert r.status_code == 403 and r.json()["code"] == "sin_autorizacion"
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM envio").fetchone()["n"] == 0


def test_envio_incierto_da_toma_pendiente_202(almacen, cuenta, cliente):
    c = cargar(almacen)
    cola = Cola(almacen)
    turno = cola.tomar()
    assert cola.completar(turno, Propuesta(respuesta="Respuesta anterior de prueba"), "fake")
    with almacen.conexion() as conn:
        conn.execute("UPDATE envio SET estado='INCIERTO',revision=revision+1")
        revision = conn.execute("SELECT revision FROM conversacion WHERE id=%s", (c["id"],)).fetchone()[
            "revision"
        ]
    toma = cliente.post(
        f"/v1/conversaciones/{c['id']}/atencion",
        json={
            "action": "TOMAR",
            "expected_revision": revision,
        },
        headers={"Idempotency-Key": str(nuevo_id())},
    )
    assert toma.status_code == 202 and toma.json()["state"] == "PENDIENTE_HUMANO"
    assert toma.json()["authorization_ref"] is None


def test_dos_manuales_secuenciales_conservan_orden_y_contexto(almacen, cuenta, cliente):
    c = cargar(almacen)
    t = tomar(cliente, c)
    url = f"/v1/conversaciones/{c['id']}/mensajes"
    primero = solicitud(c, t, "Primer texto")
    assert cliente.post(url, json=primero, headers={"Idempotency-Key": str(nuevo_id())}).status_code == 202
    with almacen.conexion() as conn:
        c = conn.execute("SELECT * FROM conversacion WHERE id=%s", (c["id"],)).fetchone()
    t = tomar(cliente, c)
    assert t["revision"] == c["revision"]
    segundo = solicitud(c, t, "Segundo texto")
    assert cliente.post(url, json=segundo, headers={"Idempotency-Key": str(nuevo_id())}).status_code == 202
    enviados = []

    class Canal:
        def enviar(self, envio):
            enviados.append(envio["contenido"]["body"])
            return "fake-" + str(len(enviados))

    d = Despachador(almacen, Canal())
    assert d.una_vez() and d.una_vez() and not d.una_vez()
    assert enviados == ["Primer texto", "Segundo texto"]
    assert [m["execution"] for m in cliente.get(url).json()["items"][1:]] == ["ACEPTADO", "ACEPTADO"]


@pytest.mark.parametrize("cambio", ["revocar", "quitar_permiso"])
def test_revalidar_operador_antes_de_despachar(almacen, cuenta, cliente, operador, cambio):
    c = cargar(almacen)
    t = tomar(cliente, c)
    body = solicitud(c, t)
    r = cliente.post(
        f"/v1/conversaciones/{c['id']}/mensajes", json=body, headers={"Idempotency-Key": str(nuevo_id())}
    )
    assert r.status_code == 202
    auth = Autenticacion(almacen)
    if cambio == "revocar":
        auth.revocar_operador(operador["id"])
    else:
        auth.roles(operador["id"], ["chat:read", "chat:assign"], [cuenta["id"]])

    class Canal:
        def enviar(self, envio):
            pytest.fail("Un operador sin permiso vigente no puede despachar")

    assert Despachador(almacen, Canal()).una_vez()
    with almacen.conexion() as conn:
        envio = conn.execute(
            "SELECT estado,motivo FROM envio WHERE id=%s", (r.json()["envio_id"],)
        ).fetchone()
        assert envio == {"estado": "RECHAZADO", "motivo": "operador_no_autorizado"}


# --- Spec 011 (R3): TOMAR con la ventana de 24 h cerrada -----------------------------------------


def fuera_de_ventana(almacen, c, atencion="PENDIENTE_HUMANO"):
    """La persona escribió hace más de 24 h; `atencion` es el estado en que quedó la conversación."""
    with almacen.conexion() as conn:
        return conn.execute(
            """UPDATE conversacion SET ultima_entrada=%s,atencion=%s,revision=revision+1
            WHERE id=%s RETURNING *""",
            (ahora() - timedelta(hours=30), atencion, c["id"]),
        ).fetchone()


def plantilla_servicio(almacen, cuenta, nombre="retomar_atencion", finalidad="SERVICIO"):
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
            variables,fuente,valid_until) VALUES(%s,%s,%s,%s,'es','APROBADA',%s,%s,'fixture',%s)""",
            (
                nuevo_id(),
                cuenta["ambito"],
                cuenta["id"],
                nombre,
                finalidad,
                ["1"],
                ahora() + timedelta(days=30),
            ),
        )
    return {"type": "template", "name": nombre, "language": "es", "variables": {"1": "Rosa"}}


def autorizacion(almacen, t):
    with almacen.conexion() as conn:
        return conn.execute(
            "SELECT * FROM autorizacion_envio WHERE id=%s", (t["authorization_ref"]["id"],)
        ).fetchone()


def releer(almacen, c):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM conversacion WHERE id=%s", (c["id"],)).fetchone()


def test_tomar_fuera_de_ventana_si_pidio_persona_autoriza_solo_plantilla(almacen, cuenta, cliente):
    c = fuera_de_ventana(almacen, cargar(almacen))
    t = tomar(cliente, c)
    assert t["state"] == "TOMADA" and datetime.fromisoformat(t["window_until"]) < ahora()
    assert t["subject_ref"] and t["authorization_ref"]
    aut = autorizacion(almacen, t)
    assert aut["finalidad"] == "SERVICIO"
    assert aut["evidencia"] == {
        "message_id": t["subject_ref"]["message_id"],
        "origen": "WHATSAPP",
        "proposito": "atencion_humana_solicitada",
        "solo_plantilla": True,
    }
    assert timedelta(hours=23) < aut["valid_until"] - ahora() <= timedelta(hours=24)
    url = f"/v1/conversaciones/{c['id']}/mensajes"
    # La política responde los rechazos con 409 y su código (como `baja` o `revision_obsoleta`).
    texto = cliente.post(url, json=solicitud(c, t), headers={"Idempotency-Key": str(nuevo_id())})
    assert texto.status_code == 409 and texto.json()["code"] == "ventana_cerrada"
    campana = solicitud(c, t) | {"content": plantilla_servicio(almacen, cuenta, "promo", "CAMPANA")}
    r = cliente.post(url, json=campana, headers={"Idempotency-Key": str(nuevo_id())})
    assert r.status_code == 409 and r.json()["code"] == "finalidad_plantilla_invalida"
    servicio = solicitud(c, t) | {"content": plantilla_servicio(almacen, cuenta)}
    r = cliente.post(url, json=servicio, headers={"Idempotency-Key": str(nuevo_id())})
    assert r.status_code == 202 and r.json()["execution"] == "PENDIENTE", r.text
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM envio").fetchone()["n"] == 1


def test_tomar_fuera_de_ventana_por_iniciativa_del_equipo_autoriza_solo_plantilla(almacen, cuenta, cliente):
    # Spec 052: quien ya escribió puede recibir una plantilla de servicio aunque no pidiera una persona.
    c = fuera_de_ventana(almacen, cargar(almacen), "AUTOMATICA")
    t = tomar(cliente, c)
    assert t["state"] == "TOMADA"
    evidencia = autorizacion(almacen, t)["evidencia"]
    # La evidencia no dice que la persona lo pidió.
    assert evidencia["proposito"] == "continuacion_de_consulta" and evidencia["solo_plantilla"] is True
    url = f"/v1/conversaciones/{c['id']}/mensajes"

    def mandar(**cambios):
        cuerpo = solicitud(c, t) | cambios
        return cliente.post(url, json=cuerpo, headers={"Idempotency-Key": str(nuevo_id())})

    assert mandar().json()["code"] == "ventana_cerrada"
    campana = plantilla_servicio(almacen, cuenta, "promo", "CAMPANA")
    assert mandar(content=campana).json()["code"] == "finalidad_plantilla_invalida"
    servicio = plantilla_servicio(almacen, cuenta)
    assert mandar(content=servicio).status_code == 202
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO supresion(id,ambito,interlocutor,motivo,procedencia)
            VALUES(%s,%s,'51999999001','baja','WHATSAPP')""",
            (nuevo_id(), cuenta["ambito"]),
        )
    assert mandar(content=servicio).json()["code"] == "baja"


def test_fuera_de_ventana_el_chat_acepta_una_plantilla_de_utilidad(almacen, cuenta, cliente):
    """Una plantilla de utilidad (TRAMITE, como las de recordatorio) también sirve para retomar el chat."""
    c = fuera_de_ventana(almacen, cargar(almacen), "AUTOMATICA")
    t = tomar(cliente, c)
    url = f"/v1/conversaciones/{c['id']}/mensajes"
    utilidad = solicitud(c, t) | {
        "content": plantilla_servicio(almacen, cuenta, "retomar_conversacion", "TRAMITE")
    }
    r = cliente.post(url, json=utilidad, headers={"Idempotency-Key": str(nuevo_id())})
    assert r.status_code == 202, r.text


def test_refrescar_la_toma_fuera_de_ventana_no_alarga_la_autorizacion(almacen, cuenta, cliente):
    c = fuera_de_ventana(almacen, cargar(almacen))
    primera = autorizacion(almacen, tomar(cliente, c))
    # Recargar la consola: la misma persona vuelve a tomar y recibe otra referencia, con la misma vigencia.
    c = releer(almacen, c)
    t = tomar(cliente, c)
    segunda = autorizacion(almacen, t)
    assert segunda["id"] != primera["id"]
    assert abs(segunda["valid_until"] - primera["valid_until"]) < timedelta(seconds=5)
    r = cliente.post(
        f"/v1/conversaciones/{c['id']}/mensajes",
        json=solicitud(c, t) | {"content": plantilla_servicio(almacen, cuenta)},
        headers={"Idempotency-Key": str(nuevo_id())},
    )
    assert r.status_code == 202, r.text


def test_toma_propia_dentro_de_ventana_solo_autoriza_plantilla_al_cerrarse(almacen, cuenta, cliente):
    c = cargar(almacen)
    assert tomar(cliente, c)["authorization_ref"]
    with almacen.conexion() as conn:
        c = conn.execute(
            "UPDATE conversacion SET ultima_entrada=%s,revision=revision+1 WHERE id=%s RETURNING *",
            (ahora() - timedelta(hours=30), c["id"]),
        ).fetchone()
    t = tomar(cliente, c)
    assert t["state"] == "TOMADA" and autorizacion(almacen, t)["evidencia"]["solo_plantilla"] is True


def test_servicio_toma_fuera_de_ventana_en_nombre_de_la_consola(almacen, cuenta, operador):
    token = Autenticacion(almacen).alta_servicio(
        cuenta["ambito"], ["chat:read", "chat:assign"], [cuenta["id"]]
    )
    c = fuera_de_ventana(almacen, cargar(almacen))
    with TestClient(crear_app(almacen.settings, almacen)) as api:
        r = api.post(
            f"/v1/conversaciones/{c['id']}/atencion",
            json={"action": "TOMAR", "expected_revision": c["revision"], "operador_id": str(operador["id"])},
            headers={"Authorization": "Bearer " + token, "Idempotency-Key": str(nuevo_id())},
        )
    assert r.status_code == 200 and r.json()["operador_id"] == str(operador["id"])
    assert r.json()["authorization_ref"] and autorizacion(almacen, r.json())["evidencia"]["solo_plantilla"]
