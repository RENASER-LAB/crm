"""Recordatorios a invitados (V97 de EX), sin base: la firma con los vectores del contrato de EX, el cuerpo
de `/v1/ex/recordatorios`, el botón de URL de la plantilla y lo que se le cuenta a EX del resultado."""

from datetime import UTC, datetime
from uuid import uuid4

import pytest
from pydantic import ValidationError

from renaser_conversacion.dominio.contrato_ex import RecordatorioEX, ResultadoRecordatorio
from renaser_conversacion.dominio.contratos import ContenidoPlantilla
from renaser_conversacion.dominio.recordatorios_ex import DEFINITIVOS, REINTENTABLES, rechazo
from renaser_conversacion.infraestructura.ex import firma_valida, firmar
from renaser_conversacion.infraestructura.meta import cuerpo_mensaje
from renaser_conversacion.workers.postulantes import ResultadosRecordatoriosEX

SECRETO = b"un-secreto-de-pruebas-de-32-bytes!!"
MARCA = "1760000000"
CUERPO = b'{"telefono":"+51987654321"}'


@pytest.mark.parametrize(
    ("ruta", "firma"),
    [
        ("/v1/ex/recordatorios", "c9437fcf7a78e640a23d4396175bf2e0221bc1e1f0788fa247a5b2150e6eda9a"),
        (
            "/api/v1/integraciones/whatsapp/recordatorios/resultado",
            "19f8b4028fb15733564beec3d6729dc6cb8e4cdd6bd9c8a50f2eb3ff07473618",
        ),
    ],
)
def test_vectores_de_firma_del_contrato_de_ex(ruta, firma):
    assert firmar(SECRETO, MARCA, ruta, CUERPO) == firma
    assert firma_valida(SECRETO, MARCA, firma, ruta, CUERPO, ahora_s=int(MARCA) + 299)
    # Vencida, de otra ruta o con otro secreto: no vale.
    assert not firma_valida(SECRETO, MARCA, firma, ruta, CUERPO, ahora_s=int(MARCA) + 301)
    assert not firma_valida(SECRETO, MARCA, firma, "/v1/ex/avisos", CUERPO, ahora_s=int(MARCA))
    assert not firma_valida(b"otro", MARCA, firma, ruta, CUERPO, ahora_s=int(MARCA))


def cuerpo(**cambios) -> dict:
    return {
        "recordatorioId": "0199d5a2-0000-7000-8000-000000000097",
        "telefono": "+51987654321",
        "nombre": "Ana",
        "vacante": "Asistente contable",
        "vacanteId": 29,
        "plataforma": "Indeed",
    } | cambios


def test_el_ejemplo_del_contrato_vale():
    r = RecordatorioEX.model_validate_json(
        '{"recordatorioId":"0199d5a2-0000-7000-8000-000000000097","telefono":"+51987654321",'
        '"nombre":"Ana","vacante":"Asistente contable","vacanteId":29,"plataforma":"Indeed"}'
    )
    assert r.vacanteId == 29 and r.plataforma == "Indeed"
    assert RecordatorioEX.model_validate(cuerpo(plataforma="una plataforma de empleo"))


@pytest.mark.parametrize(
    "cambios",
    [
        {"telefono": None},
        {"telefono": "987654321"},
        {"nombre": ""},
        {"nombre": "Ana\nMaría"},
        {"vacante": "x" * 61},
        {"plataforma": ""},
        {"plataforma": "x" * 61},
        {"vacanteId": "29"},
        {"vacanteId": 0},
        {"recordatorioId": "no-es-uuid"},
        {"extra": True},
    ],
)
def test_cuerpo_fuera_del_contrato_no_vale(cambios):
    with pytest.raises(ValidationError):
        RecordatorioEX.model_validate_json(__import__("json").dumps(cuerpo(**cambios)))


def test_sin_campo_obligatorio_no_vale():
    datos = cuerpo()
    for campo in list(datos):
        with pytest.raises(ValidationError):
            RecordatorioEX.model_validate({k: v for k, v in datos.items() if k != campo})


def test_el_boton_de_url_lleva_el_sufijo_y_solo_acepta_un_segmento():
    base = {"type": "template", "name": "continuar_postulacion", "language": "es", "variables": {"1": "Ana"}}
    assert "url_button" not in ContenidoPlantilla.model_validate(base).model_dump()
    assert ContenidoPlantilla.model_validate(base | {"url_button": "29"}).model_dump()["url_button"] == "29"
    for malo in ("", "29/otra", "29?token=x", "29#a", "a b", "x" * 257):
        with pytest.raises(ValidationError):
            ContenidoPlantilla.model_validate(base | {"url_button": malo})
    salida = cuerpo_mensaje(
        {"id": uuid4(), "interlocutor": "51987654321", "contenido": base | {"url_button": "29"}}
    )
    assert salida["template"]["components"][-1] == {
        "type": "button",
        "sub_type": "url",
        "index": "0",
        "parameters": [{"type": "text", "text": "29"}],
    }
    # Detrás de las respuestas rápidas, el índice sigue su orden.
    salida = cuerpo_mensaje(
        {
            "id": uuid4(),
            "interlocutor": "51987654321",
            "contenido": base | {"quick_replies": ["A", "B"], "url_button": "7"},
        }
    )
    assert salida["template"]["components"][-1]["index"] == "2"
    sin_boton = cuerpo_mensaje({"id": uuid4(), "interlocutor": "51987654321", "contenido": base})
    assert all(c["type"] != "button" for c in sin_boton["template"]["components"])


def test_respuestas_a_ex_de_lo_que_no_sale():
    assert rechazo("ENCOLADO", None) is None
    baja = rechazo("OMITIDO", "baja")
    assert (baja.code, baja.status, baja.retryable) == ("SUPRIMIDO", 409, False)
    # Configuración o estado del bot: 503 reintentable, nunca un 4xx que queme la invitación.
    for motivo in sorted(REINTENTABLES) + ["un_motivo_nuevo"]:
        error = rechazo("OMITIDO", motivo)
        assert (error.code, error.status, error.retryable) == (motivo, 503, True)


def test_las_listas_de_motivos_son_disjuntas_y_cubren_la_politica():
    import inspect
    import re

    from renaser_conversacion.dominio import politica

    assert not set(DEFINITIVOS) & REINTENTABLES
    # Todo `return "<motivo>"` de la política está clasificado; «baja» es el único que depende de la persona.
    motivos = set(re.findall(r'return "([a-z_]+)"', inspect.getsource(politica.rechazar)))
    assert motivos - REINTENTABLES == {"baja"} and set(DEFINITIVOS) == {"baja"}


def fila(**cambios) -> dict:
    return {
        "recordatorio_id": uuid4(),
        "nuevo": "ENTREGADO",
        "envio_estado": "ACEPTADO",
        "envio_motivo": None,
        "acuse": {"occurred_at": datetime(2026, 12, 3, 15, 2, 11, tzinfo=UTC), "payload": {}},
    } | cambios


def test_lo_que_se_cuenta_a_ex_del_resultado():
    p = ResultadosRecordatoriosEX.peticion(fila())
    assert (p.resultado, p.codigo, p.en) == ("ENTREGADO", None, datetime(2026, 12, 3, 15, 2, 11, tzinfo=UTC))
    assert p.model_dump(mode="json")["en"] == "2026-12-03T15:02:11Z"
    p = ResultadosRecordatoriosEX.peticion(
        fila(
            nuevo="RECHAZADO",
            acuse={"occurred_at": datetime.now(UTC), "payload": {"errors": [{"code": 131049}]}},
        )
    )
    assert (p.resultado, p.codigo) == ("RECHAZADO", "131049")
    p = ResultadosRecordatoriosEX.peticion(
        fila(nuevo="RECHAZADO", acuse={"occurred_at": datetime.now(UTC), "payload": {}})
    )
    assert p.codigo == "failed"
    p = ResultadosRecordatoriosEX.peticion(
        fila(nuevo="RECHAZADO", envio_estado="RECHAZADO", envio_motivo="x" * 150, acuse=None)
    )
    assert p.codigo == "x" * 100 and p.en.tzinfo is not None
    assert ResultadoRecordatorio.model_fields.keys() == {"recordatorioId", "resultado", "codigo", "en"}
