"""Spec 046 (B-01): la migración de `difusion_envio` es idempotente y respeta su UNIQUE."""

from pathlib import Path

import psycopg
import pytest

from renaser_conversacion.dominio.modelos import ahora, nuevo_id
from renaser_conversacion.infraestructura import difusiones

MIGRACION = Path(__file__).resolve().parents[2] / "migrations/045_difusion_envio.sql"


def test_la_migracion_corre_dos_veces_sin_error(almacen):
    with almacen.conexion() as conn:
        conn.execute(MIGRACION.read_text())
        conn.execute(MIGRACION.read_text())


def test_el_mismo_id_no_se_guarda_dos_veces(almacen, cuenta):
    clave = nuevo_id()
    with almacen.conexion() as conn:
        difusiones.crear(conn, cuenta, "51999999001", clave, "a" * 64)
    with pytest.raises(psycopg.errors.UniqueViolation), almacen.conexion() as conn:
        difusiones.crear(conn, cuenta, "51999999002", clave, "b" * 64)


def test_cerrar_guarda_el_resultado_y_preparar_lo_limpia(almacen, cuenta):
    clave, vuelve = nuevo_id(), ahora()
    with almacen.conexion() as conn:
        difusiones.crear(conn, cuenta, "51999999001", clave, "a" * 64)
        difusiones.cerrar(conn, clave, "RECHAZADO", "calendario_fuera_de_horario", None, vuelve)
        fila = difusiones.por_clave(conn, cuenta["ambito"], clave)
        assert (fila["resultado"], fila["reintentar_desde"]) == ("RECHAZADO", vuelve)
        difusiones.preparar_envio(conn, clave, nuevo_id())
        fila = difusiones.por_clave(conn, cuenta["ambito"], clave)
        assert (fila["resultado"], fila["motivo"], fila["reintentar_desde"]) == (None, None, None)
