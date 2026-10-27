"""«¿Cuánto cuesta?» en el turno (spec 021): el precio publicado o «es gratis», sin pasar por el modelo."""

from datetime import timedelta

import pytest
from psycopg.types.json import Jsonb
from test_inscripcion_automatica import CRMFicticio, publicar, salientes, texto

from renaser_conversacion.dominio.modelos import ahora, nuevo_id
from renaser_conversacion.dominio.operaciones import HerramientasNegocio
from renaser_conversacion.workers.turnos import Turnos


class ModeloProhibido:
    nombre = "no-se-debe-ejecutar"

    async def responder(self, contexto):
        pytest.fail("El precio sale del dato publicado, no del modelo")


def oferta(almacen, cuenta, evento_id, **hechos):
    facts = {
        "campana_id": str(nuevo_id()),
        "evento_id": str(evento_id),
        "codigo": "c1",
        "nombre": "Oferta",
    } | hechos
    with almacen.conexion() as con:
        con.execute(
            """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,contenido,published_at,
            valid_until,approved_by) VALUES(%s,%s,'crm',%s,1,%s,%s,%s,'demo')""",
            (
                nuevo_id(),
                cuenta["ambito"],
                f"campana:{facts['campana_id']}",
                Jsonb({"type": "CAMPANA", "respuesta": "Oferta", "facts": facts}),
                ahora(),
                ahora() + timedelta(days=1),
            ),
        )


@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("hechos", "esperado"),
    [
        ({"acceso": "PAGO", "precio": "30.00", "moneda": "PEN"}, "S/ 30.00"),
        ({"acceso": "GRATIS"}, "es gratis"),
    ],
    ids=["de pago", "gratuito"],
)
async def test_cuanto_cuesta_responde_el_precio_publicado_o_que_es_gratis(almacen, cuenta, hechos, esperado):
    _, evento_id, _ = publicar(almacen, cuenta, dias=3)
    oferta(almacen, cuenta, evento_id, **hechos)
    turnos = Turnos(almacen, ModeloProhibido(), HerramientasNegocio(almacen, CRMFicticio(cuenta["id"])))

    almacen.ingresar([texto("q1", "¿Cuánto cuesta?")])
    assert await turnos.una_vez()

    respuesta = salientes(almacen)[-1]
    assert esperado in respuesta["texto"] and "Encuentro ficticio" in respuesta["texto"]
    with almacen.conexion() as con:
        assert con.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "AUTOMATICA"
        assert con.execute("SELECT modelo FROM ejecucion_ia").fetchone()["modelo"] == "precio-v1"


@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("hechos", "esperado"),
    [
        ({"acceso": "PAGO", "precio": "30.00", "moneda": "PEN"}, "S/ 30.00"),
        ({"acceso": "GRATIS"}, "es gratis"),
    ],
    ids=["de pago", "gratuito"],
)
async def test_precio_y_hora_en_el_mismo_mensaje_llegan_las_dos_cosas(almacen, cuenta, hechos, esperado):
    _, evento_id, _ = publicar(almacen, cuenta, dias=3)
    oferta(almacen, cuenta, evento_id, **hechos)
    turnos = Turnos(almacen, ModeloProhibido(), HerramientasNegocio(almacen, CRMFicticio(cuenta["id"])))

    almacen.ingresar([texto("q1", "¿Cuánto cuesta y a qué hora es?")])
    assert await turnos.una_vez()

    respuesta = salientes(almacen)[-1]["texto"]
    assert esperado in respuesta and "6:00 p. m." in respuesta
