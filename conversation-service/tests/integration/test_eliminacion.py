"""T051: eliminación por sujeto con tombstone, sin resurrección, y retención configurada."""

import json
from datetime import timedelta

import pytest
from conftest import entrada

from renaser_conversacion.dominio.modelos import ErrorDominio, Propuesta, ahora
from renaser_conversacion.infraestructura import historial
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.cola import Cola
from renaser_conversacion.workers.envios import Despachador
from renaser_conversacion.workers.retencion import Retencion, hash_sujeto

ROSA, ANA = "51999999001", "51999999002"


def conversar(almacen, remitente, n):
    """Entrada, turno con respuesta y envío aceptado por el canal falso."""
    almacen.ingresar([entrada(f"{remitente}-{n}", remitente=remitente)])
    cola = Cola(almacen)
    turno = cola.tomar()
    assert cola.completar(turno, Propuesta(respuesta=f"Respuesta {n}"), "fake")
    assert Despachador(almacen, MetaFake()).una_vez()


def contar(almacen, interlocutor):
    with almacen.conexion() as conn:
        return conn.execute(
            """SELECT (SELECT count(*) FROM identidad_canal WHERE interlocutor=%(i)s) identidades,
            (SELECT count(*) FROM mensaje m JOIN conversacion c ON c.id=m.conversacion_id
             JOIN identidad_canal x ON x.id=c.identidad_id WHERE x.interlocutor=%(i)s) mensajes,
            (SELECT count(*) FROM envio e JOIN conversacion c ON c.id=e.conversacion_id
             JOIN identidad_canal x ON x.id=c.identidad_id WHERE x.interlocutor=%(i)s) envios""",
            {"i": interlocutor},
        ).fetchone()


def test_elimina_al_sujeto_sin_tocar_a_otros_y_conserva_la_baja(almacen, cuenta):
    conversar(almacen, ROSA, 1)
    conversar(almacen, ANA, 1)
    with almacen.conexion() as conn:
        conn.execute(
            "INSERT INTO supresion(id,ambito,interlocutor,motivo,procedencia) VALUES(%s,%s,%s,'BAJA','chat')",
            (historial.nuevo_id(), cuenta["ambito"], ROSA),
        )
    resultado = Retencion(almacen).eliminar_sujeto(cuenta["ambito"], ROSA, "administrador-prueba")
    assert resultado["conteos"]["mensaje"] == 2 and resultado["conteos"]["envio"] == 1
    assert dict(contar(almacen, ROSA)) == {"identidades": 0, "mensajes": 0, "envios": 0}
    assert dict(contar(almacen, ANA)) == {"identidades": 1, "mensajes": 2, "envios": 1}
    with almacen.conexion() as conn:
        lapida = conn.execute("SELECT * FROM tombstone").fetchone()
        baja = conn.execute("SELECT 1 FROM supresion WHERE interlocutor=%s", (ROSA,)).fetchone()
        auditoria = conn.execute("SELECT datos FROM auditoria WHERE accion='ELIMINAR_SUJETO'").fetchone()
    # El tombstone no guarda el teléfono; la baja sigue impidiendo escribirle.
    assert lapida["sujeto"] == hash_sujeto(cuenta["ambito"], ROSA) and ROSA not in json.dumps(
        dict(lapida), default=str
    )
    assert lapida["sistemas_pendientes"] == ["crm"]
    assert baja
    assert ROSA not in json.dumps(auditoria["datos"])


def test_reintento_del_webhook_anterior_no_resucita_y_un_mensaje_nuevo_si_entra(almacen, cuenta):
    conversar(almacen, ROSA, 1)
    viejo = entrada("rosa-viejo", remitente=ROSA)
    viejo = viejo.model_copy(update={"timestamp": ahora() - timedelta(minutes=5)})
    Retencion(almacen).eliminar_sujeto(cuenta["ambito"], ROSA, "administrador-prueba")
    # Meta reintenta un mensaje de antes de la eliminación: se descarta.
    assert almacen.ingresar([viejo])["descartados"] == 1
    assert contar(almacen, ROSA)["mensajes"] == 0
    # La persona vuelve a escribir después: es una conversación nueva, sin el historial borrado.
    nuevo = entrada("rosa-nuevo", texto="Hola otra vez", remitente=ROSA)
    nuevo = nuevo.model_copy(update={"timestamp": ahora() + timedelta(seconds=1)})
    assert almacen.ingresar([nuevo])["aceptados"] == 1
    assert contar(almacen, ROSA)["mensajes"] == 1


def test_importacion_de_historial_no_resucita(almacen, cuenta, tmp_path):
    convo = {
        "id": str(historial.nuevo_id()),
        "telefono_normalizado": "+" + ROSA,
        "estado": None,
        "ventana_expira_en": None,
        "ultimo_entrante_en": None,
        "creado_en": (ahora() - timedelta(days=2)).isoformat(),
        "actualizado_en": (ahora() - timedelta(days=2)).isoformat(),
    }
    mensajes = [
        {
            "id": str(historial.nuevo_id()), "direccion": "ENTRANTE", "tipo": "TEXTO", "texto": "Hola",
            "boton_id": None, "flow_id": None, "flow_datos": None, "plantilla": None,
            "provider_message_id": "wamid.viejo", "estado": None, "motivo": None, "params": None,
            "creado_en": (ahora() - timedelta(days=2)).isoformat(),
        }
    ]  # fmt: skip
    origen = tmp_path / "h.jsonl"
    origen.write_text(
        json.dumps(
            {
                "conversacion": convo,
                "mensajes": mensajes,
                "hash": historial.hash_conversacion(convo, mensajes),
            }
        )
        + "\n"
    )
    Retencion(almacen).eliminar_sujeto(cuenta["ambito"], ROSA, "administrador-prueba")
    resultado = historial.importar(almacen, cuenta["id"], origen)
    assert resultado.conflictos == [{"legado": convo["id"], "motivo": "sujeto_eliminado"}]
    assert contar(almacen, ROSA)["identidades"] == 0


def test_envio_en_vuelo_bloquea_y_nada_se_borra(almacen, cuenta):
    almacen.ingresar([entrada(remitente=ROSA)])
    cola = Cola(almacen)
    assert cola.completar(cola.tomar(), Propuesta(respuesta="En vuelo"), "fake")
    with almacen.conexion() as conn:
        conn.execute("UPDATE envio SET estado='DESPACHANDO',revision=revision+1")
    with pytest.raises(ErrorDominio) as error:
        Retencion(almacen).eliminar_sujeto(cuenta["ambito"], ROSA, "administrador-prueba")
    assert error.value.code == "envio_en_vuelo"
    assert dict(contar(almacen, ROSA)) == {"identidades": 1, "mensajes": 2, "envios": 1}
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM tombstone").fetchone()["n"] == 0


def test_propagacion_se_confirma_por_revision(almacen, cuenta):
    retencion = Retencion(almacen)
    conversar(almacen, ROSA, 1)
    retencion.eliminar_sujeto(cuenta["ambito"], ROSA, "administrador-prueba")
    pendiente = retencion.pendientes_propagacion(cuenta["ambito"])[0]
    # Se repite la eliminación: la confirmación de la revisión anterior ya no la da por cumplida.
    retencion.eliminar_sujeto(cuenta["ambito"], ROSA, "administrador-prueba")
    assert not retencion.confirmar_propagacion(
        cuenta["ambito"], pendiente["sujeto"], "crm", pendiente["revision"]
    )
    actual = retencion.pendientes_propagacion(cuenta["ambito"])[0]
    assert retencion.confirmar_propagacion(cuenta["ambito"], actual["sujeto"], "crm", actual["revision"])
    assert retencion.pendientes_propagacion(cuenta["ambito"]) == []


def test_retencion_apagada_por_defecto_y_purga_solo_lo_inactivo(almacen, cuenta):
    conversar(almacen, ROSA, 1)
    conversar(almacen, ANA, 1)
    assert Retencion(almacen).purgar_retencion() == 0  # sin configuración no se borra nada
    with almacen.conexion() as conn:
        # Rosa no escribe hace 120 días; Ana sigue activa.
        conn.execute(
            """UPDATE mensaje SET occurred_at=now()-interval '120 days', revision=revision+1
            WHERE conversacion_id IN (SELECT c.id FROM conversacion c JOIN identidad_canal i
            ON i.id=c.identidad_id WHERE i.interlocutor=%s)""",
            (ROSA,),
        )
        # created_at es inmutable por trigger; se apaga solo en esta transacción (dueño del esquema).
        conn.execute("ALTER TABLE conversacion DISABLE TRIGGER revision_creciente")
        conn.execute(
            """UPDATE conversacion SET created_at=now()-interval '120 days' WHERE identidad_id IN
            (SELECT id FROM identidad_canal WHERE interlocutor=%s)""",
            (ROSA,),
        )
        conn.execute("ALTER TABLE conversacion ENABLE TRIGGER revision_creciente")
    almacen.settings.retencion_historial_dias = 90
    try:
        assert Retencion(almacen).purgar_retencion() == 1
    finally:
        almacen.settings.retencion_historial_dias = None
    assert contar(almacen, ROSA)["mensajes"] == 0
    assert contar(almacen, ANA)["mensajes"] == 2
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM tombstone").fetchone()["n"] == 0


def test_qr_saliente_vencido_pierde_los_bytes(almacen, cuenta):
    conversar(almacen, ROSA, 1)
    with almacen.conexion() as conn:
        c = conn.execute("SELECT id FROM conversacion").fetchone()
        s = conn.execute(
            """INSERT INTO solicitud_negocio(id,ambito,operation_id,conversacion_id,tipo,datos,autorizacion,
            expires_at,payload_hash) VALUES(%s,%s,%s,%s,'REENVIAR_QR','{}','{}',now()+interval '1 day','x')
            RETURNING id""",
            (historial.nuevo_id(), cuenta["ambito"], historial.nuevo_id(), c["id"]),
        ).fetchone()
        conn.execute(
            """INSERT INTO medio_saliente(id,ambito,conversacion_id,solicitud_id,tipo,mime,ticket_id,dia_id,
            contenido,sha256,expires_at,created_at) VALUES(%s,%s,%s,%s,'qr_entrada','image/png',
            gen_random_uuid(),gen_random_uuid(),'\\x89504e47',repeat('a',64),now()-interval '1 hour',
            now()-interval '2 days')""",
            (historial.nuevo_id(), cuenta["ambito"], c["id"], s["id"]),
        )
    assert Retencion(almacen).purgar_qr_vencidos() == 1
    with almacen.conexion() as conn:
        fila = conn.execute("SELECT contenido,eliminado_at FROM medio_saliente").fetchone()
    assert fila["contenido"] is None and fila["eliminado_at"] is not None
    # Y una eliminación del sujeto también borra la fila.
    assert (
        Retencion(almacen).eliminar_sujeto(cuenta["ambito"], ROSA, "admin")["conteos"]["medio_saliente"] == 1
    )
