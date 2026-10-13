"""T046: exportar el historial heredado, importarlo de forma reanudable y verificarlo."""

import json
import os
from datetime import timedelta
from uuid import uuid4

import psycopg
import pytest
from psycopg import sql

from renaser_conversacion.dominio.modelos import ahora
from renaser_conversacion.infraestructura import historial

LEGADO_DDL = """
CREATE TABLE {s}.conversacion (id uuid PRIMARY KEY, telefono_normalizado text NOT NULL UNIQUE,
 asistente_id uuid, estado text, ventana_expira_en timestamptz, ultimo_entrante_en timestamptz,
 creado_en timestamptz NOT NULL, actualizado_en timestamptz NOT NULL);
CREATE TABLE {s}.mensaje (id uuid PRIMARY KEY, conversacion_id uuid NOT NULL REFERENCES {s}.conversacion,
 direccion text NOT NULL, tipo text, texto text, boton_id text, flow_id text, flow_datos text,
 plantilla text, provider_message_id text, estado text, motivo text, params text,
 creado_en timestamptz NOT NULL);
"""


@pytest.fixture
def legado():
    """CRM heredado ficticio en un schema propio de la base de ensayo; nunca la base del CRM."""
    url = os.environ["TEST_DATABASE_URL"]
    esquema = "legado_" + uuid4().hex
    base = ahora() - timedelta(days=3)
    with psycopg.connect(url) as conn:
        conn.execute(sql.SQL("CREATE SCHEMA {}").format(sql.Identifier(esquema)))
        conn.execute(LEGADO_DDL.format(s=esquema))
        for n, telefono in enumerate(("+51999999101", "+51999999102", "+51999999103")):
            cid = uuid4()
            conn.execute(
                f"INSERT INTO {esquema}.conversacion VALUES(%s,%s,NULL,'ABIERTA',NULL,%s,%s,%s)",
                (cid, telefono, base + timedelta(hours=n, minutes=5), base, base),
            )
            for k, (direccion, tipo, texto) in enumerate(
                [("ENTRANTE", "TEXTO", f"Hola soy {n}"), ("SALIENTE", "BOTON", "¿Te inscribo?"),
                 ("ENTRANTE", "BOTON", "Sí")][: n + 1]
            ):  # fmt: skip
                conn.execute(
                    f"""INSERT INTO {esquema}.mensaje(id,conversacion_id,direccion,tipo,texto,boton_id,
                    provider_message_id,estado,flow_datos,creado_en) VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s)""",
                    (
                        uuid4(), cid, direccion, tipo, texto, "inscribir" if tipo == "BOTON" else None,
                        f"wamid.{n}.{k}", "ENTREGADO", '{"ciudad":"Lima"}' if k == 2 else None,
                        base + timedelta(hours=n, minutes=k),
                    ),
                )  # fmt: skip
    try:
        yield url, esquema
    finally:
        with psycopg.connect(url) as conn:
            conn.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(esquema)))


def test_exporta_importa_y_verifica_sin_duplicar(almacen, cuenta, legado, tmp_path):
    url, esquema = legado
    destino = tmp_path / "historial.jsonl"
    manifiesto = historial.exportar(url, destino, esquema, lote=2)
    assert (manifiesto.conversaciones, manifiesto.mensajes) == (3, 6)
    assert "postgresql://" not in destino.read_text()
    assert "solo-desarrollo" not in destino.with_suffix(".manifiesto.json").read_text()

    primero = historial.importar(almacen, cuenta["id"], destino)
    assert (primero.importadas, primero.mensajes, primero.conflictos) == (3, 6, [])
    # Reanudar o repetir tras un corte no duplica nada.
    segundo = historial.importar(almacen, cuenta["id"], destino)
    assert (segundo.importadas, segundo.ya_importadas, segundo.conflictos) == (0, 3, [])

    informe = historial.verificar(almacen, cuenta["id"], destino)
    assert informe["ok"], informe
    assert informe["mensajes_verificados"] == 6

    with almacen.conexion() as conn:
        filas = conn.execute(
            """SELECT i.interlocutor,c.secuencia,c.procesada_hasta,c.ultima_entrada_secuencia,c.atencion
            FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id ORDER BY i.interlocutor"""
        ).fetchall()
        mensaje = conn.execute("SELECT contenido,occurred_at FROM mensaje WHERE texto='Sí'").fetchone()
        auditorias = conn.execute(
            "SELECT count(*) AS n FROM auditoria WHERE accion='IMPORTAR_HISTORIAL'"
        ).fetchone()["n"]
    assert [f["interlocutor"] for f in filas] == ["51999999101", "51999999102", "51999999103"]
    # El bot no contestará mensajes viejos: todo lo importado queda procesado.
    assert all(f["procesada_hasta"] == f["ultima_entrada_secuencia"] for f in filas)
    assert [f["secuencia"] for f in filas] == [1, 2, 3]
    assert mensaje["contenido"]["legado"]["flow_datos"] == '{"ciudad":"Lima"}'
    assert mensaje["contenido"]["boton_id"] == "inscribir"
    assert auditorias == 3


def test_exportacion_reanuda_tras_el_ultimo_id(almacen, legado, tmp_path):
    url, esquema = legado
    destino = tmp_path / "historial.jsonl"
    completo = historial.exportar(url, destino, esquema)
    # Repetir sobre el mismo destino continúa después del último ID: no agrega líneas.
    repetido = historial.exportar(url, destino, esquema)
    assert repetido.hash_total == completo.hash_total
    assert len(destino.read_text().splitlines()) == 3


def test_linea_alterada_o_conversacion_con_trafico_propio_son_conflictos(almacen, cuenta, legado, tmp_path):
    url, esquema = legado
    destino = tmp_path / "historial.jsonl"
    historial.exportar(url, destino, esquema)
    lineas = [json.loads(t) for t in destino.read_text().splitlines()]
    # Se altera la de +51999999101; la de +51999999102 es la que ya tiene tráfico propio.
    alterada = next(x for x in lineas if x["conversacion"]["telefono_normalizado"] == "+51999999101")
    alterada["mensajes"][0]["texto"] = "texto cambiado a mano"
    alterado = tmp_path / "alterado.jsonl"
    alterado.write_text("".join(json.dumps(linea) + "\n" for linea in lineas))
    with almacen.conexion() as conn:
        conn.execute(
            "INSERT INTO identidad_canal(id,ambito,cuenta_id,interlocutor) VALUES(%s,%s,%s,'51999999102')",
            (historial.nuevo_id(), cuenta["ambito"], cuenta["id"]),
        )
    with almacen.conexion() as conn:
        identidad = conn.execute("SELECT id FROM identidad_canal WHERE interlocutor='51999999102'").fetchone()
        conn.execute(
            """INSERT INTO conversacion(id,ambito,cuenta_id,identidad_id,secuencia,ultima_entrada_secuencia,
            procesada_hasta) VALUES(%s,%s,%s,%s,1,1,1)""",
            (historial.nuevo_id(), cuenta["ambito"], cuenta["id"], identidad["id"]),
        )
    resultado = historial.importar(almacen, cuenta["id"], alterado)
    motivos = sorted(c["motivo"] for c in resultado.conflictos)
    assert motivos == ["conversacion_con_historial", "hash_alterado"]
    assert resultado.importadas == 1
    assert not historial.verificar(almacen, cuenta["id"], destino)["ok"]
