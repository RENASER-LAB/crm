"""T027: entrega al CRM de contactos y vínculos, en orden y con Idempotency-Key."""

import httpx
from portero_util import SERVICIO  # noqa: F401
from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.modelos import nuevo_id
from renaser_conversacion.portero.workers import sobre
from renaser_conversacion.portero.workers.sobre import ClienteSobreHttp, CrmFalso, EntregaSobre


def encolar(almacen, tipo="interacciones", **cuerpo):
    with almacen.conexion() as conn:
        return sobre.encolar(conn, tipo, cuerpo or {"contactos": []})


def estados(almacen):
    with almacen.conexion() as conn:
        return [
            (f["tipo"], f["estado"], f["reintentos"])
            for f in conn.execute("SELECT * FROM portero_sobre ORDER BY created_at, id")
        ]


def test_entrega_en_orden_con_la_clave_de_idempotencia(almacen):
    crm = CrmFalso()
    ids = [encolar(almacen, n=i) for i in range(3)]
    assert EntregaSobre(almacen, crm).pasar() == 3
    assert [r[1] for r in crm.recibidos] == ids  # la clave es el id del sobre
    assert [r[2]["n"] for r in crm.recibidos] == [0, 1, 2]
    assert all(e[1] == "ENVIADO" for e in estados(almacen))
    assert EntregaSobre(almacen, crm).pasar() == 0  # no se repite lo ya entregado


def test_crm_caido_espera_y_conserva_el_orden_sin_duplicar(almacen):
    crm = CrmFalso()
    for i in range(3):
        encolar(almacen, n=i)
    crm.caido = True
    entrega = EntregaSobre(almacen, crm)
    assert entrega.pasar() == 0 and entrega.pasar() == 0
    assert [e[1] for e in estados(almacen)] == ["PENDIENTE"] * 3 and estados(almacen)[0][2] == 2
    crm.caido = False
    assert entrega.pasar() == 3
    assert [r[2]["n"] for r in crm.recibidos] == [0, 1, 2] and len(crm.recibidos) == 3


def test_un_5xx_detiene_la_pasada_para_no_adelantar_ninguno(almacen):
    crm = CrmFalso()
    for i in range(3):
        encolar(almacen, n=i)
    crm.respuestas = [200, 503]
    entrega = EntregaSobre(almacen, crm)
    assert entrega.pasar() == 1
    assert [e[1] for e in estados(almacen)] == ["ENVIADO", "PENDIENTE", "PENDIENTE"]
    assert entrega.pasar() == 2 and [r[2]["n"] for r in crm.recibidos] == [0, 1, 2]


def test_un_4xx_definitivo_marca_fallido_y_sigue(almacen):
    crm = CrmFalso()
    for i in range(3):
        encolar(almacen, n=i)
    crm.respuestas = [200, 409, 200]
    assert EntregaSobre(almacen, crm).pasar() == 2
    assert [e[1] for e in estados(almacen)] == ["ENVIADO", "FALLIDO", "ENVIADO"]


def test_el_vinculo_del_bot_va_a_vinculos_con_la_cuenta_como_la_conoce_el_crm(almacen):
    crm = CrmFalso()
    with almacen.conexion() as conn:
        conn.execute(
            "INSERT INTO portero_sobre(id, tipo, cuerpo) VALUES (%s, 'vinculo', %s)",
            (
                nuevo_id(),
                Jsonb(
                    {
                        "red": "instagram",
                        "cuenta": "1784",
                        "id_externo": "9001",
                        "telefono": "51999999001",
                        "metodo": "WHATSAPP_TOKEN",
                        "evidence_hash": "h",
                        "verificado_en": "2026-10-15T10:00:00+00:00",
                    }
                ),
            ),
        )
    EntregaSobre(almacen, crm).pasar()
    tipo, _, cuerpo = crm.recibidos[0]
    assert tipo == "vinculos" and cuerpo["cuenta"] == "cuenta:instagram:1784" and "red" not in cuerpo


def test_cliente_http_usa_las_rutas_del_contrato_y_la_credencial():
    vistos = []

    def transporte(req: httpx.Request):
        vistos.append(req)
        return httpx.Response(200, json={"aplicados": 1})

    c = ClienteSobreHttp(
        "https://crm.invalido/", "tok", httpx.Client(transport=httpx.MockTransport(transporte))
    )
    assert c.enviar("interacciones", "clave-123456", {"a": 1}) == 200
    assert c.enviar("vinculos", "clave-654321", {}) == 200
    assert vistos[0].url.path == "/api/integraciones/redes/v1/interacciones"
    assert vistos[1].url.path == "/api/integraciones/redes/v1/vinculos"
    assert (
        vistos[0].headers["idempotency-key"] == "clave-123456"
        and vistos[0].headers["authorization"] == "Bearer tok"
    )
    assert ClienteSobreHttp("", "").enviar("interacciones", "x", {}) is None

    def roto(req):
        raise httpx.ConnectError("x")

    assert (
        ClienteSobreHttp(
            "https://crm.invalido", "t", httpx.Client(transport=httpx.MockTransport(roto))
        ).enviar("interacciones", "k", {})
        is None
    )
