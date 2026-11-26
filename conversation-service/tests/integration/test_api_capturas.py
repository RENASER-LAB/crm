"""B-09 (spec 042, FR-27, FR-29): la API con la que el CRM lista, baja y resuelve las capturas de pago."""

from uuid import uuid4

import pytest
from conftest import entrada
from fastapi.testclient import TestClient

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.captura_pago import CAPTURA_RECHAZADA
from renaser_conversacion.dominio.modelos import DatoCaptado, Propuesta, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.medios import AlmacenMediosPrivado
from renaser_conversacion.workers.cola import Cola

JPEG = b"\xff\xd8\xff\xe0" + b"7" * 120


@pytest.fixture
def privado(almacen, tmp_path):
    almacen.settings.media_dir = str(tmp_path / "privado")
    return AlmacenMediosPrivado(almacen.settings.media_dir)


def servicio(almacen, cuenta, scopes):
    return {
        "Authorization": "Bearer "
        + Autenticacion(almacen).alta_servicio(cuenta["ambito"], scopes, [cuenta["id"]])
    }


@pytest.fixture
def crm(almacen, cuenta):
    return servicio(almacen, cuenta, ["crm:capturas"])


@pytest.fixture
def cliente(almacen):
    with TestClient(crear_app(almacen.settings, almacen)) as c:
        yield c


@pytest.fixture
def captura(almacen, cuenta, privado):
    """Una persona con un pago pendiente mandó su captura: pase abierto, conversación con una persona."""
    almacen.ingresar([entrada(remitente="51999999001", texto="Me llamo Rosa Pérez")])
    cola = Cola(almacen)
    cola.completar(
        cola.tomar(),
        Propuesta(
            respuesta="Hola",
            motivo="x",
            datos=[DatoCaptado(campo="nombre", valor="Rosa Pérez", evidencia="Me llamo Rosa Pérez")],
        ),
        "fake",
    )
    foto = entrada("m2", remitente="51999999001", texto="").model_copy(
        update={
            "tipo": "image",
            "contenido": {"type": "image", "image": {"id": "1001", "mime_type": "image/jpeg"}},
        }
    )
    almacen.ingresar([foto])
    with almacen.conexion() as conn:
        c = conn.execute("SELECT * FROM conversacion").fetchone()
        mensaje = conn.execute(
            "SELECT id FROM mensaje WHERE direccion='ENTRANTE' ORDER BY secuencia DESC"
        ).fetchone()
        medio = conn.execute("SELECT id FROM medio WHERE mensaje_id=%s", (mensaje["id"],)).fetchone()
        clave = privado.guardar(JPEG)
        conn.execute(
            "UPDATE medio SET clave_privada=%s,bytes=%s,mime='image/jpeg',revision=revision+1 WHERE id=%s",
            (clave, len(JPEG), medio["id"]),
        )
        cid = nuevo_id()
        conn.execute(
            """INSERT INTO pago_captura_revision(id,ambito,cuenta_id,conversacion_id,mensaje_id,registro_id,
            campana_id,medio_id) VALUES(%s,%s,%s,%s,%s,%s,%s,%s)""",
            (cid, c["ambito"], c["cuenta_id"], c["id"], mensaje["id"], uuid4(), uuid4(), medio["id"]),
        )
        conn.execute(
            """UPDATE conversacion SET atencion='PENDIENTE_HUMANO',revision=revision+1 WHERE id=%s""",
            (c["id"],),
        )
    from renaser_conversacion.infraestructura.pases import pases

    with almacen.conexion() as conn:
        pases().abrir(conn, c, motivo="captura_pago", ultimo="", marca=None)
    return {"id": cid, "conversacion": c["id"], "clave": clave, "medio": medio["id"]}


def estado_de(almacen, cid):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM pago_captura_revision WHERE id=%s", (cid,)).fetchone()


def resolver(cliente, crm, captura, estado="VALIDADA", llave=None, **extra):
    return cliente.post(
        f"/v1/capturas/{captura['id']}/resolver",
        json={"estado": estado, "por": "rosa@renaser.pe"} | extra,
        headers=crm | {"Idempotency-Key": llave or str(nuevo_id())},
    )


def test_el_crm_lista_las_pendientes_sin_telefono(almacen, cliente, crm, captura):
    r = cliente.get("/v1/capturas", params={"estado": "PENDIENTE"}, headers=crm)
    assert r.status_code == 200, r.text
    [item] = r.json()["items"]
    assert item["id"] == str(captura["id"]) and item["registro_id"]
    assert item["con_imagen"] is True and item["estado"] == "PENDIENTE"
    assert "51999999001" not in r.text


def test_el_crm_consulta_una_captura_y_sin_cupo_avisa_y_deja_el_pase_abierto(almacen, cliente, crm, captura):
    assert cliente.get(f"/v1/capturas/{captura['id']}", headers=crm).json()["estado"] == "PENDIENTE"
    assert resolver(cliente, crm, captura, "SIN_CUPO").status_code == 200
    from renaser_conversacion.dominio.captura_pago import CAPTURA_SIN_CUPO

    with almacen.conexion() as conn:
        texto = conn.execute(
            "SELECT texto FROM mensaje WHERE direccion='SALIENTE' ORDER BY secuencia DESC LIMIT 1"
        ).fetchone()["texto"]
        assert texto == CAPTURA_SIN_CUPO and texto != CAPTURA_RECHAZADA
        assert [p["estado"] for p in conn.execute("SELECT estado FROM pase_humano").fetchall()] == ["ABIERTO"]
    assert cliente.get(f"/v1/capturas/{uuid4()}", headers=crm).status_code in (404, 422)


def test_el_crm_baja_el_archivo_y_sin_imagen_es_404(almacen, cliente, crm, captura):
    r = cliente.get(f"/v1/capturas/{captura['id']}/archivo", headers=crm)
    assert r.status_code == 200 and r.content == JPEG and r.headers["content-type"] == "image/jpeg"
    with almacen.conexion() as conn:
        conn.execute("UPDATE medio SET clave_privada=NULL,revision=revision+1")
    assert cliente.get(f"/v1/capturas/{captura['id']}/archivo", headers=crm).status_code == 404


def test_validar_borra_la_imagen_cierra_el_pase_y_deja_la_conversacion_al_bot(
    almacen, cliente, crm, captura, privado
):
    r = resolver(cliente, crm, captura, "VALIDADA")
    assert r.status_code == 200, r.text
    assert r.json()["estado"] == "VALIDADA" and r.json()["resuelta_por"] == "rosa@renaser.pe"
    fila = estado_de(almacen, captura["id"])
    assert (fila["estado"], fila["resuelta_por"]) == ("VALIDADA", "rosa@renaser.pe")
    with pytest.raises(FileNotFoundError):
        privado.leer(captura["clave"])
    with almacen.conexion() as conn:
        assert conn.execute("SELECT clave_privada FROM medio").fetchone()["clave_privada"] is None
        assert conn.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "AUTOMATICA"
        assert [p["estado"] for p in conn.execute("SELECT estado FROM pase_humano").fetchall()] == ["CERRADO"]


def test_resolver_dos_veces_no_duplica_y_cambiar_de_idea_es_conflicto(almacen, cliente, crm, captura):
    primera = resolver(cliente, crm, captura, "VALIDADA", llave="k1")
    repetida = resolver(cliente, crm, captura, "VALIDADA", llave="k2")
    assert repetida.status_code == 200 and repetida.json() == primera.json()
    assert resolver(cliente, crm, captura, "RECHAZADA").status_code == 409


def test_rechazar_contesta_con_el_texto_pide_otra_y_deja_el_pase_abierto(almacen, cliente, crm, captura):
    r = resolver(cliente, crm, captura, "RECHAZADA", nota="el monto no coincide")
    assert r.status_code == 200, r.text
    with almacen.conexion() as conn:
        salientes = conn.execute(
            "SELECT texto FROM mensaje WHERE direccion='SALIENTE' ORDER BY secuencia DESC LIMIT 1"
        ).fetchone()
        assert salientes["texto"] == CAPTURA_RECHAZADA
        assert [p["estado"] for p in conn.execute("SELECT estado FROM pase_humano").fetchall()] == ["ABIERTO"]
        assert conn.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "PENDIENTE_HUMANO"
    assert estado_de(almacen, captura["id"])["nota"] == "el monto no coincide"
    resolver(cliente, crm, captura, "RECHAZADA")
    with almacen.conexion() as conn:
        assert (
            conn.execute("SELECT count(*) AS n FROM mensaje WHERE texto=%s", (CAPTURA_RECHAZADA,)).fetchone()[
                "n"
            ]
            == 1
        )


def test_el_token_del_bot_o_del_agente_recibe_403_en_todo(almacen, cuenta, cliente, captura):
    sin = servicio(almacen, cuenta, ["chat:read", "channel:send", "chat:assign"])
    assert cliente.get("/v1/capturas", headers=sin).status_code == 403
    assert cliente.get(f"/v1/capturas/{captura['id']}/archivo", headers=sin).status_code == 403
    assert resolver(cliente, sin, captura).status_code == 403
    assert estado_de(almacen, captura["id"])["estado"] == "PENDIENTE"


def test_sin_credencial_o_con_sesion_de_operador_no_se_resuelve(almacen, cuenta, cliente, captura):
    assert cliente.get("/v1/capturas").status_code == 401
    r = cliente.post(
        f"/v1/capturas/{captura['id']}/resolver",
        json={"estado": "VALIDADA", "por": "x"},
        headers={"Idempotency-Key": "k"},
    )
    assert r.status_code == 401


def test_la_resolucion_exige_clave_de_idempotencia_y_un_estado_valido(almacen, cliente, crm, captura):
    r = cliente.post(
        f"/v1/capturas/{captura['id']}/resolver", json={"estado": "VALIDADA", "por": "x"}, headers=crm
    )
    assert r.status_code == 422
    assert resolver(cliente, crm, captura, "PENDIENTE").status_code == 422
    assert resolver(cliente, crm, captura, "VALIDADA", por="").status_code == 422


def test_un_token_de_otra_cuenta_no_ve_ni_resuelve(almacen, cuenta, cliente, captura):
    otra = almacen.crear_cuenta("renaser-demo", "222", "NUEVO")
    ajeno = servicio(almacen, otra, ["crm:capturas"])
    assert cliente.get("/v1/capturas", headers=ajeno).json()["items"] == []
    assert resolver(cliente, ajeno, captura).status_code == 403
