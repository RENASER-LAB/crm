import os
from uuid import uuid4

import psycopg
import pytest
from psycopg import sql
from pydantic import SecretStr

from renaser_conversacion.dominio.modelos import ahora, nuevo_id
from renaser_conversacion.infraestructura.migraciones import aplicar
from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.settings import Settings


@pytest.fixture
def catalogo_ficticio():
    from datetime import timedelta

    evento_id, campana_id = str(uuid4()), str(uuid4())
    return {
        "evento": {
            "id": evento_id,
            "nombre": "Encuentro ficticio de prueba",
            "fecha": (ahora() + timedelta(days=90)).date().isoformat(),
            "registro_abierto": True,
        },
        "campana": {
            "id": campana_id,
            "evento_id": evento_id,
            "nombre": "Campaña ficticia",
            "sede": "Sede de ensayo",
            "revision": 1,
        },
        "persona": {"nombre": "Rosa de prueba", "telefono": "51999999001", "ciudad": "Lima"},
        "canal": {"cuenta_externa": "111", "ambito": "renaser-demo", "modo": "fake"},
    }


@pytest.fixture
def almacen():
    url = os.environ.get("TEST_DATABASE_URL")
    if not url:
        pytest.skip("Requiere TEST_DATABASE_URL de la base aislada")
    nombre = psycopg.conninfo.conninfo_to_dict(url).get("dbname", "")
    # El harness restaura un clon desechable (h_<id>) y declara su nombre exacto aparte.
    desechable = os.environ.get("TEST_DATABASE_DESECHABLE", "")
    if not (nombre.startswith("renaser_conversation") or (desechable and nombre == desechable)):
        pytest.fail("Las pruebas solo pueden usar una base renaser_conversation* o la desechable declarada")
    settings = Settings(
        environment="test",
        database_url=SecretStr(url),
        database_schema="test_" + uuid4().hex,
        burst_seconds=0,
    )
    aplicar(settings)
    store = Almacen(settings)
    store.abrir()
    try:
        yield store
    finally:
        store.cerrar()
        with psycopg.connect(url) as conn:
            conn.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(settings.database_schema)))


@pytest.fixture
def cuenta(almacen):
    return almacen.crear_cuenta("renaser-demo", "111", "NUEVO")


@pytest.fixture
def faq(almacen, cuenta):
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,
                     contenido,published_at,approved_by) VALUES(%s,%s,'fixture','faq',1,
                     '{"palabras":["horario"],
                       "respuesta":"El horario ficticio de prueba es de 09:00 a 17:00."}',
                     %s,'administrador-demo')""",
            (nuevo_id(), cuenta["ambito"], ahora()),
        )


def entrada(message_id="m1", texto="¿Cuál es el horario?", cuenta_externa="111", remitente="51999999001"):
    from renaser_conversacion.dominio.modelos import Entrada

    return Entrada(
        cuenta_externa=cuenta_externa,
        provider_message_id=message_id,
        remitente=remitente,
        tipo="text",
        texto=texto,
        timestamp=ahora().replace(microsecond=0),
        contenido={"text": {"body": texto}},
    )
