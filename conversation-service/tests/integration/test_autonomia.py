import pytest
from conftest import entrada

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.dominio.modelos import Propuesta
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.workers.cola import Cola
from renaser_conversacion.workers.envios import Despachador
from renaser_conversacion.workers.turnos import Turnos


@pytest.mark.asyncio
async def test_20_turnos_y_reinicio_sin_cliente_crm(almacen, cuenta, faq):
    canal = MetaFake()
    for i in range(20):
        if i == 10:
            settings = almacen.settings
            almacen.cerrar()
            almacen = Almacen(settings)
            almacen.abrir()
        almacen.ingresar([entrada(f"m{i}")])
        assert await Turnos(almacen, Coordinador(almacen.settings)).una_vez()
        assert Despachador(almacen, canal).una_vez()
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM mensaje").fetchone()["n"] == 40
        assert conn.execute("SELECT count(*) AS n FROM envio WHERE estado='ACEPTADO'").fetchone()["n"] == 20
        assert conn.execute("SELECT count(*) AS n FROM ejecucion_ia").fetchone()["n"] == 20
    assert len(canal.enviados) == 20
    almacen.cerrar()


@pytest.mark.asyncio
async def test_respuesta_obsoleta_no_se_guarda_ni_envia(almacen, cuenta, faq):
    almacen.ingresar([entrada()])
    cola = Cola(almacen)
    turno = cola.tomar()
    almacen.ingresar([entrada("m2", "Me llamo Ana")])
    assert not cola.completar(turno, Propuesta(respuesta="vieja"), "fake")
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM envio").fetchone()["n"] == 0
    assert await Turnos(almacen, Coordinador(almacen.settings)).una_vez()


@pytest.mark.asyncio
async def test_no_captura_dato_de_tercero_y_si_del_interlocutor(almacen, cuenta, faq):
    motor = Coordinador(almacen.settings)
    for i, text in enumerate(["Mi hermana se llama Ana. ¿Cuál es el horario?", "Me llamo Rosa"]):
        almacen.ingresar([entrada(f"m{i}", text)])
        await Turnos(almacen, motor).una_vez()
    with almacen.conexion() as conn:
        rows = conn.execute("SELECT campo,valor,evidencia FROM observacion").fetchall()
    assert [(r["campo"], r["valor"]) for r in rows] == [("nombre", "Rosa")]
    assert rows[0]["evidencia"] == "Me llamo Rosa"


def test_baja_bloquea_respuesta_ya_preparada(almacen, cuenta, faq):
    almacen.ingresar([entrada()])
    cola = Cola(almacen)
    assert cola.completar(cola.tomar(), Propuesta(respuesta="demo"), "fake")
    almacen.ingresar([entrada("m2", "BAJA")])
    canal = MetaFake()
    while Despachador(almacen, canal).una_vez():
        pass
    # Spec 046: lo único que sale tras la baja es su confirmación; la respuesta ya preparada se bloquea.
    assert [e["body"] for e in canal.enviados.values()] == ["Listo ✅ No te volveremos a escribir."]


def test_lease_vencido_no_permite_worker_antiguo(almacen, cuenta, faq):
    almacen.ingresar([entrada()])
    cola = Cola(almacen)
    anterior = cola.tomar()
    with almacen.conexion() as conn:
        conn.execute("UPDATE conversacion SET lease_until=now()-interval '1 second'")
    nuevo = cola.tomar()
    assert nuevo["worker_token"] != anterior["worker_token"]
    assert not cola.completar(anterior, Propuesta(respuesta="antigua"), "fake")
    assert cola.completar(nuevo, Propuesta(respuesta="vigente"), "fake")


def test_despacho_incierto_no_se_reintenta(almacen, cuenta, faq):
    almacen.ingresar([entrada()])
    cola = Cola(almacen)
    cola.completar(cola.tomar(), Propuesta(respuesta="demo"), "fake")
    canal = MetaFake(fallar=True)
    worker = Despachador(almacen, canal)
    assert worker.una_vez()
    assert not worker.una_vez()
    with almacen.conexion() as conn:
        assert conn.execute("SELECT estado,delivery FROM envio").fetchone() == {
            "estado": "INCIERTO",
            "delivery": None,
        }


@pytest.mark.asyncio
async def test_fallo_modelo_deriva_sin_inventar(almacen, cuenta, faq):
    class MotorCaido:
        nombre = "caido"

        async def proponer(self, contexto):
            raise TimeoutError()

    almacen.ingresar([entrada()])
    assert await Turnos(almacen, Coordinador(almacen.settings, MotorCaido())).una_vez()
    with almacen.conexion() as conn:
        # Sin inventar y sin callarse: dice que no tiene el dato y ofrece el menú (y «Una persona»).
        assert conn.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "AUTOMATICA"
        saliente = conn.execute("SELECT texto, contenido FROM mensaje WHERE direccion='SALIENTE'").fetchone()
        assert "no lo puedo resolver por aquí" in saliente["texto"]
        assert [b["id"] for b in saliente["contenido"]["buttons"]][-1] == "menu:persona"
