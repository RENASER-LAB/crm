"""Spec 052: la lista se comporta como la de WhatsApp: último mensaje, no leídos, archivar, fijar y buscar."""

from datetime import timedelta

import pytest
from test_api_conversaciones import cargar, cliente, operador, solicitud, tomar  # noqa: F401

from renaser_conversacion.dominio.modelos import ahora, nuevo_id


@pytest.fixture
def lista(cliente, cuenta):  # noqa: F811
    def pedir(**params):
        r = cliente.get("/v1/conversaciones", params={"account_id": str(cuenta["id"])} | params)
        assert r.status_code == 200, r.text
        return r.json()

    return pedir


@pytest.fixture
def marcar(cliente):  # noqa: F811
    def cambiar(c, **cambio):
        r = cliente.patch(f"/v1/conversaciones/{c['id']}/marcas", json=cambio)
        assert r.status_code == 200, r.text
        return r.json()

    return cambiar


def saliente(almacen, c, texto="Respuesta", contenido=None):
    with almacen.conexion() as conn:
        conn.execute(
            """WITH s AS (UPDATE conversacion SET secuencia=secuencia+1,revision=revision+1 WHERE id=%s
            RETURNING *) INSERT INTO mensaje(id,ambito,cuenta_id,conversacion_id,secuencia,direccion,tipo,
            texto,contenido,payload_hash,occurred_at)
            SELECT %s,ambito,cuenta_id,id,secuencia,'SALIENTE','text',%s,
            jsonb_build_object('type','text','body',%s::text)||%s::jsonb,repeat('0',64),now() FROM s""",
            (c["id"], nuevo_id(), texto, texto, contenido or "{}"),
        )


def estado(almacen, c, atencion):
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE conversacion SET atencion=%s,revision=revision+1 WHERE id=%s", (atencion, c["id"])
        )


def telefonos(pagina):
    return [c["interlocutor"] for c in pagina["items"]]


def test_un_chat_antiguo_que_vuelve_a_escribir_sube_con_su_vista_previa(almacen, cuenta, lista):
    t = ahora()
    cargar(almacen, "a1", "51999000001", t - timedelta(minutes=30))
    cargar(almacen, "b1", "51999000002", t - timedelta(minutes=20))
    assert telefonos(lista()) == ["51999000002", "51999000001"]
    cargar(almacen, "a2", "51999000001", t - timedelta(minutes=1))
    pagina = lista()
    assert telefonos(pagina) == ["51999000001", "51999000002"]
    primero = pagina["items"][0]
    assert primero["no_leidos"] == 2 and primero["ultimo_mensaje"]["direction"] == "ENTRANTE"
    assert primero["ultimo_mensaje"]["occurred_at"] == primero["last_activity"]
    assert pagina["no_leidas_por_cuenta"] == [{"account_id": str(cuenta["id"]), "no_leidas": 2, "esperan": 0}]


def test_paginar_por_ultimo_mensaje_no_repite_ni_salta(almacen, lista, marcar):
    t = ahora()
    chats = [cargar(almacen, f"m{n}", f"5199900000{n}", t - timedelta(minutes=n)) for n in range(5)]
    marcar(chats[4], fijada=True)
    vistos, cursor = [], None
    while True:
        pagina = lista(limit=2, **({"cursor": cursor} if cursor else {}))
        vistos += telefonos(pagina)
        cursor = pagina["next_cursor"]
        if not cursor:
            break
    assert vistos == [f"5199900000{n}" for n in (4, 0, 1, 2, 3)]


def test_contestar_da_por_leido_y_pasarlo_a_una_persona_no(almacen, lista):
    c = cargar(almacen)
    saliente(almacen, c)
    assert lista()["items"][0]["no_leidos"] == 0
    # El bot dice «te paso con alguien» y deriva: sigue pendiente de leer.
    cargar(almacen, "m2")
    saliente(almacen, c, "Te paso con una persona")
    estado(almacen, c, "PENDIENTE_HUMANO")
    assert lista(no_leidas=True)["items"][0]["no_leidos"] == 1
    cargar(almacen, "m3")
    saliente(almacen, c, "Un aviso del bot")
    assert lista()["items"][0]["no_leidos"] == 2
    # El dueño contestó desde su celular: eso sí es una respuesta.
    saliente(almacen, c, "Hola", '{"eco":true}')
    pagina = lista()
    assert pagina["items"][0]["no_leidos"] == 0
    # Nada sin leer, pero sigue esperando a una persona.
    assert [(g["no_leidas"], g["esperan"]) for g in pagina["no_leidas_por_cuenta"]] == [(0, 1)]


def test_leer_hasta_donde_se_vio_y_marcar_no_leida(almacen, lista, marcar):
    c = cargar(almacen)
    visto = lista()["items"][0]["ultimo_mensaje"]["sequence"]
    cargar(almacen, "m2")
    assert marcar(c, leida=True, hasta=visto)["no_leidos"] == 1
    # Otro equipo, con una pantalla más vieja, no vuelve a subir los no leídos.
    assert marcar(c, leida=True)["no_leidos"] == 0
    assert marcar(c, leida=True, hasta=visto)["no_leidos"] == 0
    revision = lista()["items"][0]["revision"]
    assert marcar(c, leida=False) == {
        "conversation_id": str(c["id"]),
        "no_leidos": 0,
        "marcada_no_leida": True,
        "archivada": False,
        "fijada": False,
    }
    [item] = lista(no_leidas=True)["items"]
    assert item["marcada_no_leida"] and item["revision"] == revision
    marcar(c, leida=True)
    assert lista(no_leidas=True)["items"] == []


def test_archivar_quita_el_fijado_y_un_mensaje_nuevo_la_devuelve(almacen, lista, marcar):
    c = cargar(almacen)
    cargar(almacen, "x1", "51999000002")
    marcar(c, fijada=True)
    marca = marcar(c, archivada=True)
    assert marca["archivada"] and not marca["fijada"]
    pagina = lista(archivadas=False)
    assert telefonos(pagina) == ["51999000002"] and pagina["archivadas_total"] == 1
    assert telefonos(lista(archivadas=True)) == ["51999999001"]
    assert len(lista()["items"]) == 2
    saliente(almacen, c)
    assert len(lista(archivadas=True)["items"]) == 1
    cargar(almacen, "m2")
    assert lista(archivadas=True)["items"] == []
    assert sorted(telefonos(lista(archivadas=False))) == ["51999000002", "51999999001"]


def test_buscar_por_nombre_por_mensaje_y_por_los_telefonos_del_crm(almacen, lista):
    c = cargar(almacen)
    cargar(almacen, "x1", "51999000002")
    with almacen.conexion() as conn:
        conn.execute(
            """UPDATE identidad_canal SET evidencia='{"nombre":"José Núñez"}',revision=revision+1
            WHERE interlocutor='51999000002'"""
        )
    saliente(almacen, c, "La inscripción al TALLER del sábado cuesta cien")
    assert telefonos(lista(search="jose nunez")) == ["51999000002"]
    [item] = lista(search="Inscripcion al taller")["items"]
    assert item["interlocutor"] == "51999999001" and "inscripción al TALLER" in item["coincidencia"]
    assert lista(search="zz")["items"] == []
    assert telefonos(lista(search="rosa", telefonos="51999000002,51999999999")) == ["51999000002"]
    # Un teléfono, escrito como sea; nunca mira los mensajes.
    assert telefonos(lista(search="+51 999-000-002")) == ["51999000002"]
    # Los comodines de SQL son texto.
    assert lista(search="%tal%")["items"] == []


def test_buscar_encuentra_tambien_a_los_postulantes(almacen, lista):
    c = cargar(almacen)
    with almacen.conexion() as conn:
        conn.execute("UPDATE conversacion SET postulante=true,revision=revision+1 WHERE id=%s", (c["id"],))
    assert lista()["items"] == [] and len(lista(postulantes="todos")["items"]) == 1


def test_marcar_exige_permiso_y_una_conversacion_propia(cliente):  # noqa: F811
    assert cliente.patch(f"/v1/conversaciones/{nuevo_id()}/marcas", json={"leida": True}).status_code == 404
    r = cliente.patch(f"/v1/conversaciones/{nuevo_id()}/marcas", json={"silenciada": True})
    assert r.status_code == 422


def test_el_equipo_no_gasta_el_tope_del_bot_ni_al_reves(almacen, cliente):  # noqa: F811
    c = cargar(almacen)
    almacen.settings.response_limit = 1
    url = f"/v1/conversaciones/{c['id']}/mensajes"
    for n in range(3):
        with almacen.conexion() as conn:
            fila = conn.execute("SELECT * FROM conversacion WHERE id=%s", (c["id"],)).fetchone()
        t = tomar(cliente, fila)
        cuerpo = solicitud(c, t, f"Mensaje {n}")
        r = cliente.post(url, json=cuerpo, headers={"Idempotency-Key": cuerpo["request_id"]})
        assert r.status_code == 202, r.text
    almacen.settings.manual_limit = 3
    with almacen.conexion() as conn:
        fila = conn.execute("SELECT * FROM conversacion WHERE id=%s", (c["id"],)).fetchone()
    t = tomar(cliente, fila)
    r = cliente.post(url, json=solicitud(c, t), headers={"Idempotency-Key": str(nuevo_id())})
    assert r.status_code == 409 and r.json()["code"] == "tope"
