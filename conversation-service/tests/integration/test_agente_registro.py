"""B-06 (spec 041): el registro de acciones es idempotente y el historial junta los números de la marca."""

from conftest import entrada

from renaser_conversacion.infraestructura.agente_registro import RegistroAgente
from renaser_conversacion.workers.cola import Cola


def turno_tomado(almacen):
    almacen.ingresar([entrada("m1", "hola")])
    turno = Cola(almacen).tomar()
    assert turno
    return turno


def test_la_misma_accion_no_se_duplica_y_se_puede_consultar(almacen, cuenta):
    turno = turno_tomado(almacen)
    registro, clave = RegistroAgente(almacen), "k:1:1"
    assert registro.accion_previa(turno, clave) is None
    for _ in range(2):
        registro.anotar_accion(
            turno, 1, "calificar", {"negocio": "x"}, "EJECUTADA", None, {"ok": 1}, clave, "v1"
        )
    previa = registro.accion_previa(turno, clave)
    assert previa["estado"] == "EJECUTADA" and previa["parametros"] == {"negocio": "x"}
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM agente_accion").fetchone()["n"] == 1


def test_la_medicion_cuenta_respuestas_del_dia_y_descartes_seguidos(almacen, cuenta):
    turno = turno_tomado(almacen)
    registro = RegistroAgente(almacen)
    assert registro.respuestas_de_hoy(turno) == 0
    registro.medir(turno, "MODELO", proveedor="FALSO", ms_total=10)
    registro.medir(turno, "DESCARTADO")
    registro.medir(turno, "DESCARTADO")
    assert registro.respuestas_de_hoy(turno) == 1
    assert registro.descartes_seguidos(turno) == 2
    registro.medir(turno, "RESPALDO", motivo="timeout")
    assert registro.descartes_seguidos(turno) == 0


def test_historial_de_todos_los_numeros_de_la_marca_y_no_de_otra(almacen, cuenta):
    otra_de_la_marca = almacen.crear_cuenta("renaser-demo", "222", "NUEVO")
    otra_marca = almacen.crear_cuenta("renaser-demo", "333", "NUEVO")
    almacen.ingresar([entrada("a1", "en el primero")])
    almacen.ingresar([entrada("b1", "en el segundo", cuenta_externa="222")])
    almacen.ingresar([entrada("c1", "de otra marca", cuenta_externa="333")])
    turno = Cola(almacen).tomar()
    registro = RegistroAgente(almacen)
    textos = {
        f["texto"] for f in registro.mensajes_de_persona(turno, [turno["cuenta_id"], otra_de_la_marca["id"]])
    }
    assert textos == {"en el segundo"} | ({"en el primero"} - {m["texto"] for m in turno["entradas"]})
    assert "de otra marca" not in textos and otra_marca["id"] not in {turno["cuenta_id"]}


def test_la_oferta_de_vip_se_consulta(almacen, cuenta):
    turno = turno_tomado(almacen)
    registro = RegistroAgente(almacen)
    assert not registro.vip_ofrecido(turno, "taller")
    with almacen.conexion() as conn:
        conn.execute(
            "INSERT INTO agente_vip_ofrecido(ambito,interlocutor,evento_ref) VALUES(%s,%s,'taller')",
            (turno["ambito"], turno["interlocutor"]),
        )
    assert registro.vip_ofrecido(turno, "taller")


def test_las_cuentas_de_la_marca_pueden_llegar_como_texto(almacen, cuenta):
    """Bug del E2E: el feed trae `marca.cuentas` como texto y el turno trae UUID; la lista mezclada no se enviaba."""
    otra = almacen.crear_cuenta("renaser-demo", "222", "NUEVO")
    almacen.ingresar([entrada("a1", "en el primero")])
    almacen.ingresar([entrada("b1", "en el segundo", cuenta_externa="222")])
    turno = Cola(almacen).tomar()
    textos = {
        f["texto"]
        for f in RegistroAgente(almacen).mensajes_de_persona(
            turno, [str(otra["id"]), str(turno["cuenta_id"])]
        )
    }
    assert "en el segundo" in textos
