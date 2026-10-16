"""T025: lector del catálogo del CRM. Copia local, credencial cifrada, interruptor por cuenta y CRM caído."""

import base64
import json

import httpx
from portero_util import CLAVE, crear_cuenta

from renaser_conversacion.portero import cifrado
from renaser_conversacion.portero.catalogo import Catalogo, id_regla

IG = "17841400000000001"
PAGINA = "104000000000001"
TOKEN_CRM = "token-del-crm"


def cuenta_json(
    red="instagram", id_externo=IG, *, revision=1, activa=True, estado="ACTIVA", token="token-ig", **kw
):
    return {
        "source_id": f"cuenta:{red}:{id_externo}",
        "revision": revision,
        "red": red,
        "usuario": "renaser_pe",
        "estado": estado,
        "activa": activa,
        "limites": {"privada_h": 600, "dm_h": 2400, "publica_h": 240},
        "capacidades": {"respuesta_privada": True},
        "kid": "k1",
        "credencial_cifrada": base64.b64encode(cifrado.cifrar(CLAVE, token)).decode() if token else None,
        "vence_en": "2026-12-01T00:00:00Z",
        "sondeo": True,
    } | kw


def regla_json(rid="regla:1", cuenta=f"cuenta:instagram:{IG}", *, revision=1, **kw):
    return {
        "source_id": rid,
        "revision": revision,
        "cuenta": cuenta,
        "alcance": "PUBLICACION",
        "publicacion": "reel1",
        "disparador": "PALABRA_EN_COMENTARIO",
        "parametros": {"palabras": ["catalogo"], "modo": "PALABRA_EXACTA", "excluir": ["no quiero"]},
        "acciones": [{"accion": "RESPONDER_PUBLICO"}, {"accion": "ENVIAR_DM", "texto": "Hola"}],
        "prioridad": 10,
        "campana": {"id": "5f0a5b4e-0000-7000-8000-000000000001", "codigo": "cat-oct"},
        "etiqueta": "catalogo",
        "variaciones": ["¡Gracias!", "Listo"],
        "vigencia": {"desde": None, "hasta": None},
    } | kw


class CRM:
    def __init__(self):
        self.catalogo = {"revision": 1, "cuentas": [], "reglas": []}
        self.caido = False
        self.peticiones = []

    def __call__(self, req: httpx.Request):
        self.peticiones.append(req)
        if self.caido:
            raise httpx.ConnectError("sin red")
        assert req.headers["authorization"] == f"Bearer {TOKEN_CRM}"
        etag = f'"{self.catalogo["revision"]}"'
        if req.headers.get("if-none-match") == etag:
            return httpx.Response(304)
        return httpx.Response(200, json=self.catalogo, headers={"ETag": etag})


def lector(almacen, crm, **kw):
    cliente = httpx.Client(transport=httpx.MockTransport(crm))
    return Catalogo(
        almacen, "https://crm.invalido", TOKEN_CRM, CLAVE, cliente=cliente, ambito="renaser-demo", **kw
    )


def filas(almacen, tabla):
    with almacen.conexion() as conn:
        return conn.execute(f"SELECT * FROM {tabla}").fetchall()  # noqa: S608


def test_aplica_cuentas_y_reglas_y_crea_la_cuenta_canal(almacen):
    crm = CRM()
    crm.catalogo |= {"cuentas": [cuenta_json(), cuenta_json("messenger", PAGINA)], "reglas": [regla_json()]}
    r = lector(almacen, crm).sincronizar()
    assert r["estado"] == "aplicado" and r["cuentas"] == 2 and r["reglas"] == 1
    cuentas = {c["red"]: c for c in filas(almacen, "portero_cuenta")}
    assert cuentas["instagram"]["estado"] == "ACTIVA" and cuentas["messenger"]["id_externo"] == PAGINA
    assert cuentas["instagram"]["limites"] == {"privada_h": 600, "dm_h": 2400, "publica_h": 240}
    canal = {c["proveedor"]: c for c in filas(almacen, "cuenta_canal")}
    assert canal["instagram"]["fase"] == "NUEVO" and canal["instagram"]["ambito"] == "renaser-demo"
    assert cuentas["instagram"]["cuenta_canal_id"] == canal["instagram"]["id"]
    (regla,) = filas(almacen, "portero_regla")
    assert regla["id"] == id_regla("regla:1") and regla["cuenta_id"] == cuentas["instagram"]["id"]
    assert regla["campana_codigo"] == "cat-oct" and regla["variaciones"] == ["¡Gracias!", "Listo"]


def test_la_credencial_se_guarda_cifrada_y_se_descifra_en_memoria(almacen):
    crm = CRM()
    crm.catalogo |= {"cuentas": [cuenta_json(token="IGAA-secreto")], "reglas": []}
    lector(almacen, crm).sincronizar()
    (c,) = filas(almacen, "portero_cuenta")
    assert b"IGAA-secreto" not in bytes(c["credencial_cifrada"])
    assert cifrado.descifrar(CLAVE, bytes(c["credencial_cifrada"])) == "IGAA-secreto"
    from renaser_conversacion.portero.datos import a_cuenta_red

    assert a_cuenta_red(c, CLAVE).credencial == "IGAA-secreto"
    assert a_cuenta_red(c, "").credencial == ""  # sin la clave de tránsito no hay credencial utilizable


def test_cuenta_nueva_apagada_nace_pausada(almacen):
    crm = CRM()
    crm.catalogo |= {"cuentas": [cuenta_json(activa=False)], "reglas": []}
    lector(almacen, crm).sincronizar()
    assert filas(almacen, "portero_cuenta")[0]["estado"] == "PAUSADA"
    crm.catalogo |= {"revision": 2, "cuentas": [cuenta_json(revision=2, activa=True)]}
    lector(almacen, crm).sincronizar()
    assert filas(almacen, "portero_cuenta")[0]["estado"] == "ACTIVA"


def test_revision_vieja_no_pisa_y_nueva_si(almacen):
    crm = CRM()
    crm.catalogo |= {"cuentas": [cuenta_json(revision=5)], "reglas": [regla_json(revision=3)]}
    lector(almacen, crm).sincronizar()
    crm.catalogo |= {
        "revision": 6,
        "cuentas": [cuenta_json(revision=4, activa=False)],
        "reglas": [regla_json(revision=2, prioridad=99)],
    }
    lector(almacen, crm).sincronizar()
    assert filas(almacen, "portero_cuenta")[0]["estado"] == "ACTIVA"
    assert filas(almacen, "portero_regla")[0]["prioridad"] == 10
    crm.catalogo |= {"revision": 7, "reglas": [regla_json(revision=4, prioridad=99)]}
    lector(almacen, crm).sincronizar()
    assert filas(almacen, "portero_regla")[0]["prioridad"] == 99


def test_tombstone_pausa_la_cuenta_y_apaga_la_regla(almacen):
    crm = CRM()
    crm.catalogo |= {"cuentas": [cuenta_json()], "reglas": [regla_json()]}
    lector(almacen, crm).sincronizar()
    crm.catalogo = {
        "revision": 2,
        "cuentas": [cuenta_json(revision=2, tombstone=True)],
        "reglas": [regla_json(revision=2, tombstone=True)],
    }
    lector(almacen, crm).sincronizar()
    c = filas(almacen, "portero_cuenta")[0]
    assert c["estado"] == "PAUSADA" and c["credencial_cifrada"] is None
    assert filas(almacen, "portero_regla")[0]["activa"] is False


def test_con_el_crm_caido_se_usa_la_copia_local(almacen):
    crm = CRM()
    crm.catalogo |= {"cuentas": [cuenta_json()], "reglas": [regla_json()]}
    cat = lector(almacen, crm)
    cat.sincronizar()
    crm.caido = True
    r = cat.sincronizar()
    assert r["estado"] == "crm_caido" and "copia local" in cat.ultimo_error
    assert len(filas(almacen, "portero_cuenta")) == 1 and len(filas(almacen, "portero_regla")) == 1
    crm.caido = False
    assert cat.sincronizar()["estado"] in ("aplicado", "sin_cambios") and cat.ultimo_error is None


def test_etag_evita_trabajo_si_no_hay_cambios(almacen):
    crm = CRM()
    crm.catalogo |= {"cuentas": [cuenta_json()], "reglas": []}
    cat = lector(almacen, crm)
    assert cat.sincronizar()["estado"] == "aplicado"
    assert cat.sincronizar()["estado"] == "sin_cambios"
    assert crm.peticiones[1].headers["if-none-match"] == '"1"'
    assert crm.peticiones[1].url.params["desde"] == "1"


def test_sin_configurar_o_con_respuesta_mala_no_rompe(almacen):
    crm = CRM()
    cat = Catalogo(almacen, "", "", CLAVE)
    assert cat.sincronizar()["estado"] == "sin_configurar"
    cliente = httpx.Client(transport=httpx.MockTransport(lambda r: httpx.Response(500)))
    assert (
        Catalogo(almacen, "https://crm.invalido", TOKEN_CRM, CLAVE, cliente=cliente).sincronizar()["estado"]
        == "error"
    )
    cliente = httpx.Client(transport=httpx.MockTransport(lambda r: httpx.Response(200, content=b"no json")))
    assert (
        Catalogo(almacen, "https://crm.invalido", TOKEN_CRM, CLAVE, cliente=cliente).sincronizar()["estado"]
        == "ilegible"
    )
    malo = {"revision": 1, "cuentas": [{"source_id": "basura", "revision": 1}], "reglas": []}
    cliente = httpx.Client(transport=httpx.MockTransport(lambda r: httpx.Response(200, json=malo)))
    assert (
        Catalogo(almacen, "https://crm.invalido", TOKEN_CRM, CLAVE, cliente=cliente).sincronizar()["estado"]
        == "ilegible"
    )
    assert filas(almacen, "portero_cuenta") == []
    _ = crm


def test_una_cuenta_limitada_o_por_reconectar_no_la_reabre_el_catalogo(almacen):
    crm = CRM()
    crm.catalogo |= {"cuentas": [cuenta_json()], "reglas": []}
    cat = lector(almacen, crm)
    cat.sincronizar()
    with almacen.conexion() as conn:
        conn.execute("UPDATE portero_cuenta SET estado='REQUIERE_RECONEXION'")
    crm.catalogo |= {"revision": 2, "cuentas": [cuenta_json(revision=2, usuario="otro")]}
    lector(almacen, crm).sincronizar()
    assert filas(almacen, "portero_cuenta")[0]["estado"] == "REQUIERE_RECONEXION"
    # reconectar = credencial nueva: ahí sí se reabre
    crm.catalogo |= {"revision": 3, "cuentas": [cuenta_json(revision=3, token="token-nuevo")]}
    lector(almacen, crm).sincronizar()
    assert filas(almacen, "portero_cuenta")[0]["estado"] == "ACTIVA"


def test_regla_de_una_cuenta_que_no_existe_se_cuenta_y_se_salta(almacen):
    crm = CRM()
    crm.catalogo |= {"cuentas": [], "reglas": [regla_json(cuenta="cuenta:instagram:999")]}
    r = lector(almacen, crm).sincronizar()
    assert r["reglas"] == 0 and r["reglas_sin_cuenta"] == 1 and filas(almacen, "portero_regla") == []


def test_regla_para_todas_las_cuentas_y_id_estable(almacen):
    crm = CRM()
    crm.catalogo |= {"cuentas": [cuenta_json()], "reglas": [regla_json(cuenta=None)]}
    lector(almacen, crm).sincronizar()
    assert filas(almacen, "portero_regla")[0]["cuenta_id"] is None
    assert str(id_regla("regla:1"))[14] == "7" and id_regla("regla:1") == id_regla("regla:1") != id_regla(
        "regla:2"
    )


def test_reutiliza_la_cuenta_canal_existente(almacen):
    from renaser_conversacion.dominio.modelos import nuevo_id

    with almacen.conexion() as conn:
        previa = conn.execute(
            """INSERT INTO cuenta_canal(id, ambito, proveedor, cuenta_externa, fase)
            VALUES (%s, 'renaser-demo', 'instagram', %s, 'NUEVO') RETURNING *""",
            (nuevo_id(), IG),
        ).fetchone()
    crm = CRM()
    crm.catalogo |= {"cuentas": [cuenta_json()], "reglas": []}
    lector(almacen, crm).sincronizar()
    assert len(filas(almacen, "cuenta_canal")) == 1
    assert filas(almacen, "portero_cuenta")[0]["cuenta_canal_id"] == previa["id"]


def test_sin_ambito_conocido_no_inventa_cuenta_canal(almacen):
    crm = CRM()
    crm.catalogo |= {"cuentas": [cuenta_json()], "reglas": []}
    cliente = httpx.Client(transport=httpx.MockTransport(crm))
    Catalogo(almacen, "https://crm.invalido", TOKEN_CRM, CLAVE, cliente=cliente).sincronizar()
    assert (
        filas(almacen, "cuenta_canal") == []
        and filas(almacen, "portero_cuenta")[0]["cuenta_canal_id"] is None
    )


def test_json_no_filtra_credenciales_en_el_catalogo_guardado(almacen):
    crm = CRM()
    crm.catalogo |= {"cuentas": [cuenta_json(token="IGAA-nunca-en-claro")], "reglas": []}
    lector(almacen, crm).sincronizar()
    todo = json.dumps([{k: str(v) for k, v in f.items()} for f in filas(almacen, "portero_cuenta")])
    assert "IGAA-nunca-en-claro" not in todo
    _ = crear_cuenta
