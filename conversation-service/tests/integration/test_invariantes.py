from uuid import uuid4

import psycopg
import pytest

from renaser_conversacion.dominio.modelos import nuevo_id
from renaser_conversacion.infraestructura.migraciones import aplicar


def test_uuid_v7_ambito_y_revision_se_exigen_en_bd(almacen, cuenta):
    with pytest.raises(psycopg.errors.CheckViolation), almacen.conexion() as conn:
        conn.execute("INSERT INTO cuenta_canal(id,ambito,cuenta_externa) VALUES(%s,'demo','2')", (uuid4(),))
    with pytest.raises(psycopg.errors.ForeignKeyViolation), almacen.conexion() as conn:
        conn.execute(
            "INSERT INTO identidad_canal(id,ambito,cuenta_id,interlocutor) VALUES(%s,'ajeno',%s,'51999')",
            (nuevo_id(), cuenta["id"]),
        )
    with pytest.raises(psycopg.errors.RaiseException), almacen.conexion() as conn:
        conn.execute("UPDATE cuenta_canal SET bot_pausado=true WHERE id=%s", (cuenta["id"],))
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE cuenta_canal SET bot_pausado=true,revision=revision+1 WHERE id=%s", (cuenta["id"],)
        )
    aplicar(almacen.settings)
    assert almacen.listo()
