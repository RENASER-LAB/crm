import psycopg
import pytest
from conftest import entrada
from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.modelos import Propuesta, digest, nuevo_id
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.cola import Cola
from renaser_conversacion.workers.envios import Despachador


def preparar(almacen):
    almacen.ingresar([entrada()])
    cola = Cola(almacen)
    cola.completar(cola.tomar(), Propuesta(respuesta="demo"), "fake")


@pytest.mark.parametrize("caso", ["revocada", "version_cambiada", "ref_inventada"])
def test_despacho_revalida_autorizacion_local(almacen, cuenta, caso):
    preparar(almacen)
    with almacen.conexion() as conn:
        if caso == "revocada":
            conn.execute("UPDATE autorizacion_envio SET estado='REVOCADA',revision=revision+1")
        elif caso == "version_cambiada":
            conn.execute("UPDATE autorizacion_envio SET revision=revision+1")
        else:
            conn.execute(
                "UPDATE envio SET autorizacion=%s,revision=revision+1",
                (Jsonb({"id": str(nuevo_id()), "revision": 1}),),
            )
    canal = MetaFake()
    assert Despachador(almacen, canal).una_vez()
    assert not canal.enviados
    with almacen.conexion() as conn:
        assert conn.execute("SELECT estado FROM envio").fetchone()["estado"] == "RECHAZADO"


def test_baja_irreversible_cancela_pendientes_antes_del_despacho(almacen, cuenta):
    preparar(almacen)
    almacen.ingresar([entrada("m2", "BAJA")])
    with almacen.conexion() as conn:
        assert conn.execute("SELECT estado,motivo FROM envio").fetchone() == {
            "estado": "RECHAZADO",
            "motivo": "baja",
        }
    with pytest.raises(psycopg.errors.RaiseException), almacen.conexion() as conn:
        conn.execute("DELETE FROM supresion")


def test_agenda_consentida_con_plantilla_aprobada_envia_fuera_ventana(almacen, cuenta):
    preparar(almacen)
    with almacen.conexion() as conn:
        conn.execute(
            """UPDATE autorizacion_envio SET finalidad='TRAMITE',evidencia=%s,revision=revision+1""",
            (Jsonb({"texto": "Acepto recordatorios", "version": "v1", "origen": "WHATSAPP"}),),
        )
        grant = conn.execute("SELECT * FROM autorizacion_envio").fetchone()
        contenido = {"type": "template", "name": "recordatorio_demo", "language": "es", "variables": {}}
        conn.execute("UPDATE conversacion SET ultima_entrada=now()-interval '2 days',revision=revision+1")
        revision = conn.execute("SELECT revision FROM conversacion").fetchone()["revision"]
        conn.execute(
            """UPDATE envio SET origen='AGENDA',contenido=%s,payload_hash=%s,autorizacion=%s,
            expected_revision=%s,revision=revision+1""",
            (
                Jsonb(contenido),
                digest(contenido),
                Jsonb({"id": str(grant["id"]), "revision": grant["revision"]}),
                revision,
            ),
        )
        conn.execute(
            """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
            variables,fuente,valid_until) VALUES(%s,%s,%s,'recordatorio_demo','es','APROBADA','TRAMITE',
            '{}','fixture',now()+interval '1 day')""",
            (nuevo_id(), cuenta["ambito"], cuenta["id"]),
        )
    canal = MetaFake()
    assert Despachador(almacen, canal).una_vez() and len(canal.enviados) == 1


def test_baja_de_una_cuenta_cancela_tambien_las_otras_del_mismo_ambito(almacen, cuenta):
    almacen.crear_cuenta(cuenta["ambito"], "222", "NUEVO")
    almacen.ingresar([entrada("otro-canal", cuenta_externa="222")])
    cola = Cola(almacen)
    cola.completar(cola.tomar(), Propuesta(respuesta="demo"), "fake")
    almacen.ingresar([entrada("baja-principal", "BAJA")])
    with almacen.conexion() as conn:
        assert conn.execute("SELECT estado FROM envio").fetchone()["estado"] == "RECHAZADO"


def test_resultado_automatico_en_otro_canal_se_descarta_si_llega_baja(almacen, cuenta):
    almacen.crear_cuenta(cuenta["ambito"], "222", "NUEVO")
    almacen.ingresar([entrada("otro-canal", cuenta_externa="222")])
    cola = Cola(almacen)
    turno = cola.tomar()
    almacen.ingresar([entrada("baja-principal", "BAJA")])
    assert not cola.completar(turno, Propuesta(respuesta="demo"), "fake")
    with almacen.conexion() as conn:
        # Sin contar la confirmación de la baja (spec 046, origen BAJA): el resultado descartado no creó envío.
        assert conn.execute("SELECT count(*) AS n FROM envio WHERE origen<>'BAJA'").fetchone()["n"] == 0
