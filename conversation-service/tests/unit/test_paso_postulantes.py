"""Ramas del paso de postulantes (spec 007, puntos 8, 9, 11 y 14) sin base: el estado del número se
inyecta y EX está al otro lado de httpx.MockTransport."""

import httpx
import pytest
from postulantes_util import TELEFONO, EXHttp, novedad, vinculo_ok

from renaser_conversacion.dominio import postulantes
from renaser_conversacion.dominio.modelos import ahora
from renaser_conversacion.workers.postulantes import PasoPostulantes


class Paso(PasoPostulantes):
    def __init__(self, ex, **estado):
        super().__init__(None, ex)
        self.estado = {
            "telefono": TELEFONO,
            "campana": False,
            "esperas": [],
            "activos": [],
            "terminado": False,
        }
        self.estado |= estado
        self.lecturas = 0

    def _estado(self, turno):
        self.lecturas += 1
        return self.estado


def turno(*tipos):
    tipos = tipos or ("text",)
    return {
        "entradas": [
            {"tipo": t, "texto": f"texto {n}", "provider_message_id": f"wamid.{n}", "occurred_at": ahora()}
            for n, t in enumerate(tipos)
        ]
    }


@pytest.mark.asyncio
async def test_sin_espera_ni_vinculo_no_actua_ni_llama():
    ex = EXHttp()
    paso = Paso(ex.cliente())
    assert await paso.atender(turno()) is None
    assert ex.peticiones == []


@pytest.mark.asyncio
async def test_con_espera_vincula_con_el_primer_mensaje_y_devuelve_los_efectos():
    ex = EXHttp().responder("/vinculos", vinculo_ok("post-A", "post-B", "post-A", nombre="Ana"))
    propuesta, efectos = await Paso(ex.cliente(), esperas=["post-B"], activos=["post-A"]).atender(
        turno("text", "text")
    )
    assert propuesta.respuesta.startswith(
        "¡Hola, Ana! Ya estamos conectados.\nTu postulación a Vacante post-A:"
    )
    assert not propuesta.datos and not propuesta.derivar
    assert efectos == postulantes.EfectosVinculo(
        telefono=TELEFONO, wamid="wamid.0", postulaciones=("post-A", "post-B"), marcar=True
    )
    [(_, cuerpo)] = ex.peticiones
    assert (cuerpo["wamid"], cuerpo["texto"]) == ("wamid.0", "texto 0")


@pytest.mark.asyncio
async def test_rechazo_de_ex_contesta_su_texto_y_borra_esperas_sin_marcar():
    ex = EXHttp().responder(
        "/vinculos", httpx.Response(409, json={"codigo": "BETA_APAGADA", "texto": "Pronto."})
    )
    propuesta, efectos = await Paso(ex.cliente(), esperas=["post-A"]).atender(turno())
    assert propuesta.respuesta == "Pronto."
    assert efectos == postulantes.EfectosVinculo(telefono=TELEFONO, wamid="wamid.0")


@pytest.mark.asyncio
async def test_ex_caido_contesta_sin_efectos_para_conservar_la_espera():
    ex = EXHttp().responder("/vinculos", httpx.ConnectError("sin red"))
    propuesta, efectos = await Paso(ex.cliente(), esperas=["post-A"]).atender(turno())
    assert propuesta.respuesta == postulantes.SIN_EX and efectos is None


@pytest.mark.asyncio
async def test_peticion_fuera_de_contrato_no_tumba_el_turno():
    ex = EXHttp()
    largo = turno()
    largo["entradas"][0]["provider_message_id"] = "w" * 300
    propuesta, efectos = await Paso(ex.cliente(), esperas=["post-A"]).atender(largo)
    assert propuesta.respuesta == postulantes.SIN_EX and efectos is None and ex.peticiones == []


@pytest.mark.asyncio
async def test_vinculado_recibe_novedades_o_sin_procesos_y_ex_caido():
    ex = EXHttp().responder(
        "/novedades",
        httpx.Response(200, json={"novedades": [novedad()]}),
        httpx.Response(200, json={"novedades": []}),
        httpx.Response(503),
    )
    paso = Paso(ex.cliente(), activos=["post-A"])
    respuestas = [(await paso.atender(turno()))[0].respuesta for _ in range(3)]
    assert respuestas == [
        "Tu postulación a Asistente Contable: Estamos calificando tus respuestas. Suele tardar poco.\n"
        + postulantes.OTRAS_DUDAS,
        postulantes.SIN_PROCESOS,
        postulantes.SIN_EX,
    ]


@pytest.mark.asyncio
async def test_proceso_terminado_contesta_sin_llamar():
    ex = EXHttp()
    propuesta, efectos = await Paso(ex.cliente(), terminado=True).atender(turno())
    assert propuesta.respuesta == postulantes.SIN_PROCESOS and efectos is None and ex.peticiones == []


@pytest.mark.asyncio
@pytest.mark.parametrize("tipos", [("interactive",), ("text", "button"), ("text", "interactive")])
async def test_botones_plantillas_y_flows_ceden_sin_leer_ni_llamar(tipos):
    ex = EXHttp()
    paso = Paso(ex.cliente(), esperas=["post-A"], activos=["post-A"])
    assert await paso.atender(turno(*tipos)) is None
    assert ex.peticiones == [] and paso.lecturas == 0


@pytest.mark.asyncio
async def test_enlace_de_campana_cede():
    ex = EXHttp()
    assert await Paso(ex.cliente(), campana=True, activos=["post-A"]).atender(turno()) is None
    assert ex.peticiones == []
