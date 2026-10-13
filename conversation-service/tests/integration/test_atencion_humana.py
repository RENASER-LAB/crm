from concurrent.futures import ThreadPoolExecutor

import pytest
from conftest import entrada

from renaser_conversacion.dominio.atencion import Atencion
from renaser_conversacion.dominio.contratos import ComandoAtencion
from renaser_conversacion.dominio.modelos import ErrorDominio, Propuesta, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.workers.cola import Cola
from renaser_conversacion.workers.envios import Despachador


@pytest.fixture
def operadores(almacen, cuenta):
    auth = Autenticacion(almacen)
    return [
        auth.alta_operador(
            cuenta["ambito"],
            login,
            "solo-prueba-12345678",
            ["chat:read", "chat:assign", "chat:send"],
            [cuenta["id"]],
        )
        for login in ("rosa-operadora", "ana-operadora")
    ]


def conversacion(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM conversacion ORDER BY created_at DESC LIMIT 1").fetchone()


def tomar(almacen, operador, c, clave=None):
    return Atencion(almacen).comando(
        operador,
        c["id"],
        ComandoAtencion(action="TOMAR", expected_revision=c["revision"]),
        clave or str(nuevo_id()),
    )


def test_toma_idempotente_y_conflicto_entre_operadores(almacen, cuenta, operadores):
    almacen.ingresar([entrada()])
    c = conversacion(almacen)
    clave = str(nuevo_id())
    r = tomar(almacen, operadores[0], c, clave)
    assert r.state == "TOMADA" and r.operador_id == operadores[0]["id"]
    assert tomar(almacen, operadores[0], c, clave) == r
    with pytest.raises(ErrorDominio):
        tomar(almacen, operadores[1], c)
    assert conversacion(almacen)["operador_id"] == operadores[0]["id"]


def test_respuesta_preparada_se_descarta_y_devolver_no_revive_borradores(almacen, cuenta, operadores):
    almacen.ingresar([entrada()])
    cola = Cola(almacen)
    turno = cola.tomar()
    r = tomar(almacen, operadores[0], conversacion(almacen))
    assert not cola.completar(turno, Propuesta(respuesta="Respuesta obsoleta"), "fake")
    Atencion(almacen).comando(
        operadores[0],
        turno["id"],
        ComandoAtencion(action="DEVOLVER", expected_revision=r.revision),
        str(nuevo_id()),
    )
    assert cola.tomar() is None


def test_envio_incierto_mantiene_toma_pendiente(almacen, cuenta, operadores):
    almacen.ingresar([entrada()])
    cola = Cola(almacen)
    turno = cola.tomar()
    cola.completar(turno, Propuesta(respuesta="Respuesta anterior"), "fake")
    with almacen.conexion() as con:
        con.execute("UPDATE envio SET estado='INCIERTO',revision=revision+1")
    r = tomar(almacen, operadores[0], conversacion(almacen))
    assert r.state == "PENDIENTE_HUMANO"
    with pytest.raises(ErrorDominio):
        tomar(almacen, operadores[1], conversacion(almacen))


def test_cien_carreras_no_despachan_despues_de_toma_aceptada(almacen, cuenta, operadores):
    cola = Cola(almacen)

    class Canal:
        def enviar(self, envio):
            with almacen.conexion() as con:
                c = con.execute(
                    "SELECT atencion FROM conversacion WHERE id=%s", (envio["conversacion_id"],)
                ).fetchone()
                assert c["atencion"] != "TOMADA"
            return "fake-carrera-" + str(nuevo_id())

    despachador = Despachador(almacen, Canal())
    with ThreadPoolExecutor(max_workers=2) as pool:
        for i in range(100):
            almacen.ingresar([entrada(f"carrera-{i}", "Hola", remitente=f"5199900{i:04d}")])
            turno = cola.tomar()
            assert cola.completar(turno, Propuesta(respuesta="Respuesta aprobada"), "fake")
            c = conversacion(almacen)
            humano = pool.submit(tomar, almacen, operadores[0], c)
            envio = pool.submit(despachador.una_vez)
            r = humano.result()
            envio.result()
            if r.state == "PENDIENTE_HUMANO":
                r = tomar(almacen, operadores[0], conversacion(almacen))
            assert r.state == "TOMADA"
            assert cola.tomar() is None


def test_sesion_revocada_entre_autenticacion_y_toma_no_aplica(almacen, cuenta, operadores):
    auth = Autenticacion(almacen)
    login = auth.login("rosa-operadora", "solo-prueba-12345678", "127.0.0.1")
    principal = auth.sesion(login["token"], login["csrf_token"])
    almacen.ingresar([entrada()])
    auth.logout(login["token"], login["csrf_token"])
    with pytest.raises(ErrorDominio) as error:
        tomar(almacen, principal, conversacion(almacen))
    assert error.value.status == 401
    assert conversacion(almacen)["atencion"] == "AUTOMATICA"


def test_permiso_retirado_o_cuenta_ajena_no_toman(almacen, cuenta, operadores):
    almacen.ingresar([entrada()])
    c = conversacion(almacen)
    auth = Autenticacion(almacen)
    auth.roles(operadores[0]["id"], ["chat:read"], [cuenta["id"]])
    with pytest.raises(ErrorDominio) as error:
        tomar(almacen, operadores[0], c)
    assert error.value.status == 403
    otra = almacen.crear_cuenta("ambito-ajeno", "222", "NUEVO")
    ajeno = auth.alta_operador(
        "ambito-ajeno", "operador-ajeno", "solo-prueba-12345678", ["chat:assign"], [otra["id"]]
    )
    with pytest.raises(ErrorDominio) as error:
        tomar(almacen, ajeno, c)
    assert error.value.status == 403
    assert conversacion(almacen)["operador_id"] is None


@pytest.mark.parametrize("revocado", [False, True])
def test_cierre_reabre_con_entrada_nueva_y_no_reenvia_historial(almacen, cuenta, operadores, revocado):
    almacen.ingresar([entrada()])
    r = tomar(almacen, operadores[0], conversacion(almacen))
    cerrado = Atencion(almacen).comando(
        operadores[0],
        r.conversation_id,
        ComandoAtencion(action="CERRAR", expected_revision=r.revision),
        str(nuevo_id()),
    )
    assert cerrado.state == "CERRADA"
    assert Cola(almacen).tomar() is None
    if revocado:
        Autenticacion(almacen).revocar_operador(operadores[0]["id"])
    almacen.ingresar([entrada("reabrir", "Tengo una pregunta nueva")])
    c = conversacion(almacen)
    assert c["atencion"] == ("AUTOMATICA" if revocado else "PENDIENTE_HUMANO")
    if revocado:
        turno = Cola(almacen).tomar()
        assert [m["provider_message_id"] for m in turno["entradas"]] == ["reabrir"]
    else:
        assert c["operador_id"] == operadores[0]["id"]
        assert Cola(almacen).tomar() is None
    with almacen.conexion() as conn:
        acciones = [a["accion"] for a in conn.execute("SELECT accion FROM auditoria ORDER BY created_at")]
    assert acciones == ["atencion:tomar", "atencion:cerrar", "atencion:reabrir"]


def test_clave_original_no_permite_otra_accion_y_toma_pendiente_no_se_devuelve(almacen, cuenta, operadores):
    almacen.ingresar([entrada()])
    cola = Cola(almacen)
    turno = cola.tomar()
    cola.completar(turno, Propuesta(respuesta="Respuesta anterior"), "fake")
    with almacen.conexion() as con:
        con.execute("UPDATE envio SET estado='INCIERTO',revision=revision+1")
    clave = str(nuevo_id())
    c = conversacion(almacen)
    r = tomar(almacen, operadores[0], c, clave)
    with pytest.raises(ErrorDominio) as error:
        Atencion(almacen).comando(
            operadores[0], c["id"], ComandoAtencion(action="DEVOLVER", expected_revision=r.revision), clave
        )
    assert error.value.code == "idempotencia_conflicto"
    with pytest.raises(ErrorDominio) as error:
        Atencion(almacen).comando(
            operadores[0],
            c["id"],
            ComandoAtencion(action="DEVOLVER", expected_revision=r.revision),
            str(nuevo_id()),
        )
    assert error.value.code == "despacho_pendiente"
