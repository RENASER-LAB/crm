"""Contrato EX v2 del lado del bot (spec 014, C-3, C-4 y C-9; AC-38 y AC-40): la consulta firmada de
`/contexto`, su lectura estricta, `SIN_ACCESO` y los fixtures del EX simulado. Sin red ni base."""

import json
from datetime import UTC, datetime

import httpx
import pytest
from postulantes_util import (
    FIXTURES,
    SALIDA,
    TELEFONO,
    EXHttp,
    contexto_json,
    evento,
    listado_json,
    resumen_json,
)

from renaser_conversacion.dominio.contrato_ex import (
    ContextoEX,
    EventoResultadoEX,
    ListadoEX,
    PeticionContexto,
    SinAccesoEX,
)
from renaser_conversacion.dominio.modelos import ErrorDominio
from renaser_conversacion.infraestructura import ex_simulado
from renaser_conversacion.infraestructura.ex import PREFIJO_V2, ExFake, firma_valida

REF = "pw_" + "c" * 32


@pytest.mark.asyncio
async def test_v1_no_llama_a_la_ruta_v2():
    ex = EXHttp()
    with pytest.raises(ErrorDominio) as error:
        await ex.cliente().contexto(TELEFONO)
    assert error.value.code == "ex_version_1" and ex.peticiones == []
    with pytest.raises(ErrorDominio):
        await ExFake(None, version=1).contexto(TELEFONO)


@pytest.mark.asyncio
async def test_listado_y_detalle_firmados_con_la_ruta_completa():
    vistas = []

    def ex(request: httpx.Request) -> httpx.Response:
        vistas.append(request)
        cuerpo = json.loads(request.content)
        if cuerpo.get("postulacionRef"):
            return httpx.Response(200, json=contexto_json(REF, "fx-mismo-titulo-1"))
        return httpx.Response(200, json=listado_json(resumen_json(REF, "Asistente Contable"), cursor="c-2"))

    cliente = EXHttp().cliente(version=2)
    cliente.http._transport = httpx.MockTransport(ex)
    listado = await cliente.contexto(TELEFONO)
    detalle = await cliente.contexto(TELEFONO, postulacion_ref=REF)
    assert isinstance(listado, ListadoEX) and listado.cursor == "c-2"
    assert isinstance(detalle, ContextoEX) and detalle.vacante.titulo == "Asistente Contable"
    for request in vistas:
        assert request.url.path == PREFIJO_V2 + "/contexto"
        assert firma_valida(
            SALIDA.encode(),
            request.headers["X-Renaser-Marca"],
            request.headers["X-Renaser-Firma"],
            request.url.path,
            request.content,
        )
    assert json.loads(vistas[0].content) == {"telefono": TELEFONO, "postulacionRef": None, "cursor": None}


def test_referencia_y_cursor_no_se_combinan():
    with pytest.raises(ValueError):
        PeticionContexto(telefono=TELEFONO, postulacionRef=REF, cursor="c")


@pytest.mark.asyncio
async def test_sin_acceso_se_interpreta_y_otro_404_es_fuera_de_contrato():
    ex = EXHttp().responder(
        "/contexto",
        httpx.Response(404, json={"codigo": "SIN_ACCESO", "texto": "Sin acceso."}),
        httpx.Response(404, json={"codigo": "OTRA_COSA", "texto": "Ruta equivocada."}),
        httpx.Response(400, json={"codigo": "VALIDACION", "texto": "No."}),
    )
    cliente = ex.cliente(version=2)
    assert isinstance(await cliente.contexto(TELEFONO, postulacion_ref=REF), SinAccesoEX)
    with pytest.raises(ErrorDominio) as fuera:
        await cliente.contexto(TELEFONO, postulacion_ref=REF)
    assert fuera.value.code == "ex_protocolo_invalido"
    with pytest.raises(ErrorDominio) as rechazo:
        await cliente.contexto(TELEFONO)
    assert rechazo.value.code == "ex_rechazo"


@pytest.mark.asyncio
@pytest.mark.parametrize("estado", [500, 503, 429, 401])
async def test_errores_reintentables_son_ex_temporal(estado):
    ex = EXHttp().responder("/contexto", httpx.Response(estado))
    with pytest.raises(ErrorDominio) as error:
        await ex.cliente(version=2).contexto(TELEFONO)
    assert error.value.code == "ex_temporal" and error.value.retryable


FUERA_DE_CONTRATO = {
    "campo de más": {"notasInternas": "No mostrar"},
    "campo de más en la ficha": {"vacante__ficha__puntaje": {"estado": "PUBLICADO", "texto": "9"}},
    "importe en remuneración no publicada": {
        "vacante__ficha__remuneracion": {"estado": "NO_PUBLICADO", "texto": "S/ 3 000"}
    },
    "texto de más de 600": {"vacante__ficha__horario": {"estado": "PUBLICADO", "texto": "x" * 601}},
    "título de más de 60": {"vacante__titulo": "x" * 61},
    "enlace con parámetros": {"accion__enlace": "https://portal.example/mis-procesos?token=abc"},
    "enlace con fragmento": {"accion__enlace": "https://portal.example/mis-procesos#p"},
    "enlace con credenciales": {"accion__enlace": "https://ana:clave@portal.example/mis-procesos"},
    "enlace sin https": {"accion__enlace": "http://portal.example/mis-procesos"},
    "enlace con la referencia": {"accion__enlace": f"https://portal.example/{REF}"},
    "habilitada sin enlace": {"accion__enlace": None},
    "más de 8 etapas": {"procedimiento": [contexto_json()["procedimiento"][0]] * 9},
    "final sin resultado": {"situacion__estado": "FINAL"},
    "zona horaria distinta": {"accion__zonaHoraria": "UTC"},
}


@pytest.mark.asyncio
@pytest.mark.parametrize("caso", FUERA_DE_CONTRATO)
async def test_detalle_fuera_de_contrato_es_protocolo_invalido(caso):
    datos = contexto_json(REF, "fx-mismo-titulo-1", **FUERA_DE_CONTRATO[caso])
    ex = EXHttp().responder("/contexto", httpx.Response(200, json=datos))
    with pytest.raises(ErrorDominio) as error:
        await ex.cliente(version=2).contexto(TELEFONO, postulacion_ref=REF)
    assert error.value.code == "ex_protocolo_invalido"


@pytest.mark.asyncio
async def test_listado_fuera_de_contrato_es_protocolo_invalido():
    diez = listado_json(*[resumen_json(f"pw_{i}") for i in range(10)])
    repetida = listado_json(resumen_json(REF), resumen_json(REF))
    for datos in (diez, repetida, listado_json(resumen_json(REF, situacion="FINAL"))):
        ex = EXHttp().responder("/contexto", httpx.Response(200, json=datos))
        with pytest.raises(ErrorDominio) as error:
            await ex.cliente(version=2).contexto(TELEFONO)
        assert error.value.code == "ex_protocolo_invalido"


def test_los_fixtures_del_ex_simulado_cumplen_c3_y_cubren_los_casos_de_c9():
    momento = datetime.now(UTC)
    contextos = {k: ex_simulado.contexto(k + "-1", FIXTURES, None, momento) for k in FIXTURES}
    assert {
        "fx-mismo-titulo-1",
        "fx-mismo-titulo-2",
        "fx-vencida",
        "fx-en-curso",
        "fx-sin-fecha",
        "fx-no-continua",
        "fx-cerrada",
        "fx-contratado",
        "fx-convocatoria-cerrada",
    } <= set(contextos)
    assert contextos["fx-mismo-titulo-1"].vacante.titulo == contextos["fx-mismo-titulo-2"].vacante.titulo
    assert (
        contextos["fx-mismo-titulo-1"].vacante.distintivo != contextos["fx-mismo-titulo-2"].vacante.distintivo
    )
    assert (
        contextos["fx-vencida"].accion.estado == "VENCIDA" and contextos["fx-vencida"].accion.enlace is None
    )
    assert contextos["fx-en-curso"].accion.entregarAntesDe > momento
    assert contextos["fx-sin-fecha"].accion.empezarAntesDe is None
    assert [contextos[f].resultado.tipo for f in ("fx-no-continua", "fx-cerrada", "fx-contratado")] == [
        "NO_CONTINUA",
        "CERRADA",
        "CONTRATADO",
    ]
    convocatoria = contextos["fx-convocatoria-cerrada"]
    assert convocatoria.vacante.convocatoria.estado == "CERRADA" and convocatoria.situacion.estado == "ACTIVA"
    defecto = ex_simulado.contexto("cualquier-ref", FIXTURES, None, momento)
    ficha = defecto.vacante.ficha
    assert defecto.vacante.titulo == "Vacante de prueba" and len(defecto.procedimiento) == 3
    assert ficha.horario.estado == ficha.requisitos.estado == "PUBLICADO"
    assert ficha.remuneracion.estado == ficha.beneficios.estado == "NO_PUBLICADO"
    assert (
        defecto.accion.tipo,
        defecto.accion.estado,
        defecto.accion.modalidad,
        defecto.accion.duracionMinutos,
    ) == (
        "PRUEBA_PUESTO",
        "HABILITADA",
        "CRONOMETRADA",
        90,
    )
    assert momento < defecto.accion.empezarAntesDe <= momento + ex_simulado.timedelta(days=3)


def test_el_listado_simulado_pagina_de_nueve_en_nueve():
    momento = datetime.now(UTC)
    contextos = [ex_simulado.contexto(f"pw_{i}", {}, None, momento) for i in range(12)]
    primera = ex_simulado.listado(contextos, None, momento)
    assert len(primera.postulaciones) == 9 and primera.cursor
    segunda = ex_simulado.listado(contextos, primera.cursor, momento)
    assert len(segunda.postulaciones) == 3 and segunda.cursor is None
    assert ex_simulado.listado(contextos, "ajeno", momento) is None


def test_evento_final_c4_valida_tipo_cierre_y_caducidad():
    EventoResultadoEX.model_validate(evento())
    EventoResultadoEX.model_validate(evento(tipo="CONVOCATORIA_CERRADA"))
    malos = [
        evento() | {"cierraVinculo": False},
        evento(tipo="CONVOCATORIA_CERRADA") | {"cierraVinculo": True},
        evento(caduca_horas=25),
        {k: v for k, v in evento().items() if k != "resultado"},
        evento() | {"extra": 1},
        evento(resultado="DESCARTADO"),
    ]
    for cuerpo in malos:
        with pytest.raises(ValueError):
            EventoResultadoEX.model_validate(cuerpo)
