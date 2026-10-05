from concurrent.futures import ThreadPoolExecutor

import pytest
from conftest import entrada

from renaser_conversacion.dominio.modelos import ErrorDominio


def test_duplicado_y_conflicto_no_cambian_historial(almacen, cuenta):
    message = entrada()
    assert almacen.ingresar([message]) == {"aceptados": 1, "duplicados": 0}
    assert almacen.ingresar([message]) == {"aceptados": 0, "duplicados": 1}
    with pytest.raises(ErrorDominio, match="contenido distinto"):
        almacen.ingresar([message.model_copy(update={"texto": "otro"})])
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM mensaje").fetchone()["n"] == 1
        assert conn.execute("SELECT secuencia FROM conversacion").fetchone()["secuencia"] == 1


def test_lote_se_revierte_completo(almacen, cuenta):
    with pytest.raises(ErrorDominio):
        almacen.ingresar([entrada(), entrada("m2", cuenta_externa="ajena")])
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM inbox").fetchone()["n"] == 0
        assert conn.execute("SELECT count(*) AS n FROM identidad_canal").fetchone()["n"] == 0


def test_reintentos_concurrentes_un_solo_efecto(almacen, cuenta):
    message = entrada()
    with ThreadPoolExecutor(max_workers=8) as executor:
        results = list(executor.map(lambda _: almacen.ingresar([message]), range(24)))
    assert sum(r["aceptados"] for r in results) == 1
    assert sum(r["duplicados"] for r in results) == 23
