import pytest
from conftest import entrada

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.dominio import captacion
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.envios import Despachador
from renaser_conversacion.workers.turnos import Turnos

ENLACE = "https://chat.whatsapp.com/AbCdEfGhIjKlMnOp"


@pytest.mark.asyncio
async def test_de_instagram_al_grupo_con_nombre_y_ciudad_registrados(almacen, cuenta, faq):
    almacen.settings.grupo_whatsapp_url = ENLACE
    canal = MetaFake()
    textos = ["Hola, soy Natalia y vengo de Instagram", "Natalia Pérez", "Soy de Arequipa"]
    for i, texto in enumerate(textos):
        almacen.ingresar([entrada(f"m{i}", texto)])
        assert await Turnos(almacen, Coordinador(almacen.settings)).una_vez()
        assert Despachador(almacen, canal).una_vez()
    with almacen.conexion() as conn:
        observado = conn.execute("SELECT campo,valor FROM observacion ORDER BY created_at").fetchall()
        integracion = conn.execute(
            "SELECT count(*) AS n FROM trabajo_integracion WHERE tipo='observacion.captada'"
        ).fetchone()["n"]
        modelos = conn.execute("SELECT DISTINCT modelo FROM ejecucion_ia").fetchall()
        atencion = conn.execute("SELECT atencion FROM conversacion").fetchone()["atencion"]
        salientes = conn.execute(
            "SELECT texto FROM mensaje WHERE direccion='SALIENTE' ORDER BY secuencia"
        ).fetchall()
    assert [(o["campo"], o["valor"]) for o in observado] == [
        ("interes", "Instagram"),
        ("nombre", "Natalia Pérez"),
        ("ciudad", "Arequipa"),
    ]
    assert integracion == 3
    assert [m["modelo"] for m in modelos] == [captacion.MODELO]
    assert atencion == "AUTOMATICA"
    assert ENLACE in salientes[-1]["texto"]
    assert len(canal.enviados) == 3
