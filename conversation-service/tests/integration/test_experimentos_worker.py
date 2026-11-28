"""B-10 (spec 043, FR-12): el worker entrega cada envío A/B al CRM una vez, con reintento y sin duplicar."""

import logging
from datetime import timedelta
from uuid import uuid4

import pytest
from psycopg.types.json import Jsonb
from test_coach_pg import CHARLA, T0, conversacion

from renaser_conversacion.dominio.modelos import ErrorDominio, nuevo_id
from renaser_conversacion.workers.experimentos import Experimentos

TELEFONO = "51999999001"


class CRMFalso:
    """Un CRM que contesta según un guion: None acepta; una excepción la lanza."""

    def __init__(self, guion=()):
        self.guion, self.llamadas = list(guion), []

    async def registrar_experimento_envio(self, cuerpo: dict, clave: str):
        self.llamadas.append((cuerpo, clave))
        if self.guion and (accion := self.guion.pop(0)):
            raise accion


def envio(almacen, cuenta, *, telefono=TELEFONO, experimento="exp1"):
    cid = conversacion(almacen, cuenta, CHARLA, telefono=telefono)
    with almacen.conexion() as conn:
        fila = conn.execute(
            """INSERT INTO experimento_envio(id,ambito,cuenta_id,conversacion_id,experimento,variante,
            interlocutor,enviado_en,campana_id,flujo,paso,textos) VALUES(%s,%s,%s,%s,%s,1,%s,%s,%s,'f','0',%s)
            RETURNING id""",
            (
                nuevo_id(),
                cuenta["ambito"],
                cuenta["id"],
                cid,
                experimento,
                telefono,
                T0,
                uuid4(),
                Jsonb(["A", "B"]),
            ),
        ).fetchone()
    return fila["id"]


def estado(almacen, fila_id):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM experimento_envio WHERE id=%s", (fila_id,)).fetchone()


def worker(almacen, crm, ahora=T0):
    return Experimentos(almacen, crm, reloj=lambda: ahora)


async def test_entrega_cada_envio_una_vez(almacen, cuenta):
    a, b = envio(almacen, cuenta), envio(almacen, cuenta, telefono="51999999002", experimento="exp2")
    crm = CRMFalso()
    w = worker(almacen, crm)
    assert await w.una_vez() is True and await w.una_vez() is True
    assert await w.una_vez() is False  # ya no queda nada
    assert len(crm.llamadas) == 2
    cuerpo, clave = next(c for c in crm.llamadas if c[0]["experimento"] == "exp1")
    assert clave == f"experimento-envio:{a}" and cuerpo["variante"] == 1 and cuerpo["telefono"] == TELEFONO
    assert (
        cuerpo["textos"] == ["A", "B"]
        and cuerpo["flujo"] == "f"
        and cuerpo["account_id"] == str(cuenta["id"])
    )
    assert estado(almacen, a)["entregado_en"] is not None and estado(almacen, b)["entregado_en"] is not None


async def test_el_reintento_tras_una_caida_no_duplica(almacen, cuenta):
    fila = envio(almacen, cuenta)
    crm = CRMFalso([ErrorDominio("crm_temporal", "caído", 503, True)])
    assert await worker(almacen, crm).una_vez() is True
    e = estado(almacen, fila)
    assert e["entregado_en"] is None and e["intentos"] == 1 and e["reintentar_en"] > T0
    assert await worker(almacen, crm, T0 + timedelta(seconds=1)).una_vez() is False  # aún no toca
    assert len(crm.llamadas) == 1
    assert await worker(almacen, crm, e["reintentar_en"] + timedelta(seconds=1)).una_vez() is True
    assert estado(almacen, fila)["entregado_en"] is not None
    assert [c[1] for c in crm.llamadas] == [f"experimento-envio:{fila}"] * 2  # la misma clave de idempotencia


async def test_un_rechazo_terminal_no_se_reintenta(almacen, cuenta):
    fila = envio(almacen, cuenta)
    crm = CRMFalso([ErrorDominio("crm_rechazo", "422", 422)])
    assert await worker(almacen, crm).una_vez() is True
    e = estado(almacen, fila)
    assert e["rechazo"] == "crm_rechazo" and e["entregado_en"] is None
    assert await worker(almacen, crm, T0 + timedelta(days=2)).una_vez() is False
    assert len(crm.llamadas) == 1


async def test_el_telefono_viaja_solo_al_crm_y_no_a_los_registros(almacen, cuenta, caplog):
    envio(almacen, cuenta)
    crm = CRMFalso([ErrorDominio("crm_temporal", "caído", 503, True)])
    with caplog.at_level(logging.DEBUG):
        await worker(almacen, crm).una_vez()
    assert TELEFONO in str(crm.llamadas) and TELEFONO not in caplog.text


async def test_sin_crm_no_hace_nada(almacen, cuenta):
    fila = envio(almacen, cuenta)
    assert await worker(almacen, None).una_vez() is False
    assert estado(almacen, fila)["intentos"] == 0


@pytest.mark.parametrize("columna", ["entregado_en", "rechazo"])
async def test_lo_resuelto_no_vuelve_a_salir(almacen, cuenta, columna):
    fila = envio(almacen, cuenta)
    valor = T0 if columna == "entregado_en" else "x"
    with almacen.conexion() as conn:
        conn.execute(f"UPDATE experimento_envio SET {columna}=%s WHERE id=%s", (valor, fila))  # noqa: S608
    crm = CRMFalso()
    assert await worker(almacen, crm).una_vez() is False and crm.llamadas == []
