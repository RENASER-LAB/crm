"""El catálogo del CRM y el historial importado: la red de Facebook y la reconexión (spec 014, R17)."""

from portero_util import crear_cuenta
from test_portero_catalogo import CRM, IG, cuenta_json, lector


def test_una_pagina_de_facebook_del_crm_se_guarda_como_messenger(almacen):
    """El CRM publica `cuenta:facebook:<Página>`; el portero la llama messenger (restricción de la tabla)."""
    almacen.crear_cuenta("renaser-demo", "111", "NUEVO")
    crm = CRM()
    crm.catalogo |= {"cuentas": [cuenta_json("facebook", "1055550000000002", token="tk-pagina")]}
    assert lector(almacen, crm).sincronizar()["estado"] == "aplicado"
    with almacen.conexion() as conn:
        [c] = conn.execute("SELECT red, id_externo FROM portero_cuenta").fetchall()
    assert (c["red"], c["id_externo"]) == ("messenger", "1055550000000002")


def test_una_cuenta_nueva_nace_con_la_importacion_pendiente(almacen):
    almacen.crear_cuenta("renaser-demo", "111", "NUEVO")
    crm = CRM()
    crm.catalogo |= {"cuentas": [cuenta_json()]}
    lector(almacen, crm).sincronizar()
    with almacen.conexion() as conn:
        [c] = conn.execute("SELECT historial_estado, historial_intentos FROM portero_cuenta").fetchall()
    assert c["historial_estado"] is None and c["historial_intentos"] == 0


def test_reconectar_con_otra_credencial_vuelve_a_dejar_pendiente_la_importacion(almacen):
    almacen.crear_cuenta("renaser-demo", "111", "NUEVO")
    crear_cuenta(almacen, "instagram", IG, canal=True, token="credencial-vieja")
    with almacen.conexion() as conn:
        conn.execute("UPDATE portero_cuenta SET historial_estado='OK', historial_intentos=1, revision=1")
    crm = CRM()
    crm.catalogo |= {
        "revision": 2,
        "cuentas": [cuenta_json("instagram", IG, revision=2, token="credencial-nueva")],
    }
    lector(almacen, crm).sincronizar()
    with almacen.conexion() as conn:
        [c] = conn.execute("SELECT historial_estado, historial_intentos FROM portero_cuenta").fetchall()
    assert c["historial_estado"] is None and c["historial_intentos"] == 0


def test_el_mismo_catalogo_con_la_misma_credencial_no_repite_la_importacion(almacen):
    almacen.crear_cuenta("renaser-demo", "111", "NUEVO")
    crear_cuenta(almacen, "instagram", IG, canal=True, token="token-ig")
    with almacen.conexion() as conn:
        conn.execute("UPDATE portero_cuenta SET historial_estado='OK', historial_intentos=1, revision=1")
    crm = CRM()
    # El CRM vuelve a cifrar con un nonce nuevo cada vez: es la misma credencial.
    crm.catalogo |= {"revision": 2, "cuentas": [cuenta_json("instagram", IG, revision=2, token="token-ig")]}
    lector(almacen, crm).sincronizar()
    with almacen.conexion() as conn:
        [c] = conn.execute("SELECT historial_estado FROM portero_cuenta").fetchall()
    assert c["historial_estado"] == "OK"
