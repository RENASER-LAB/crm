"""Rutas que llama EX (spec 007, `contracts/integracion-ex-v1.md`; spec 014, `integracion-ex-v2.md`; los
recordatorios a invitados de la V97 de EX, en `integracion-ex-v1.md`).

No usan `principal()`: leen el cuerpo crudo, comprueban la firma HMAC (`X-Renaser-Marca` y
`X-Renaser-Firma`, secreto de entrada) y solo después lo validan. Una petición sin firma válida nunca
llega a la validación. Se registran siempre, para que estén en el contrato; con
`CONVERSATION_EX_MODE=disabled` responden `404`. `/v1/ex/resultados` (v2) responde además `404
ruta_no_disponible` mientras `CONVERSATION_EX_VERSION` no sea 2.
"""

from fastapi import APIRouter, Request, Response
from pydantic import BaseModel, ValidationError
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.esquemas import ErrorEstandar
from renaser_conversacion.dominio.contrato_ex import (
    AvisoAceptado,
    AvisoEX,
    EsperaEX,
    EventoAceptado,
    EventoResultadoEX,
    RecordatorioAceptado,
    RecordatorioEX,
    RevocacionEX,
    VinculacionAceptada,
    VinculacionEX,
)
from renaser_conversacion.dominio.modelos import ErrorDominio
from renaser_conversacion.dominio.postulantes import PostulantesEX
from renaser_conversacion.dominio.recordatorios_ex import RecordatoriosEX
from renaser_conversacion.infraestructura.ex import firma_valida

router = APIRouter(prefix="/v1/ex", tags=["ex"])
MAX_CUERPO = 64 * 1024
ERRORES = {
    400: {"model": ErrorEstandar, "description": "Cuerpo fuera del contrato (`validacion`)"},
    401: {"model": ErrorEstandar, "description": "Firma ausente, de otra ruta o cuerpo, o marca vieja"},
    404: {"model": ErrorEstandar, "description": "Integración con EX apagada"},
    503: {
        "model": ErrorEstandar,
        "description": "Sin base o sin número de WhatsApp en NUEVO al que atribuirla (reintentable)",
    },
}
CABECERAS = [
    {
        "name": "X-Renaser-Marca",
        "in": "header",
        "required": True,
        "description": "Hora de la firma en segundos Unix; se rechaza a más de 5 minutos.",
        "schema": {"type": "string", "pattern": "^[0-9]{1,12}$"},
    },
    {
        "name": "X-Renaser-Firma",
        "in": "header",
        "required": True,
        "description": "HMAC-SHA256 hexadecimal de marca + '.' + ruta + '.' + cuerpo exacto.",
        "schema": {"type": "string", "pattern": "^[0-9a-fA-F]{64}$"},
    },
]


def _sin_defs(modelo: type[BaseModel]) -> dict:
    """El esquema del cuerpo, con sus submodelos en línea: así sus referencias resuelven en el contrato."""
    esquema = modelo.model_json_schema()
    defs = esquema.pop("$defs", {})

    def resolver(nodo):
        if isinstance(nodo, dict):
            ref = nodo.get("$ref", "")
            if ref.startswith("#/$defs/"):
                return resolver(dict(defs[ref.removeprefix("#/$defs/")]))
            return {k: resolver(v) for k, v in nodo.items()}
        if isinstance(nodo, list):
            return [resolver(v) for v in nodo]
        return nodo

    return resolver(esquema)


def _openapi(modelo: type[BaseModel]) -> dict:
    return {
        "parameters": CABECERAS,
        "requestBody": {"required": True, "content": {"application/json": {"schema": _sin_defs(modelo)}}},
    }


async def _firmado(request: Request, ruta: str, version: int = 1, apagado: int = 404) -> bytes:
    settings = request.app.state.settings
    if settings.ex_mode == "disabled":
        if apagado == 503:
            # Los recordatorios (V97): EX toma un 404 como definitivo y quemaría la invitación.
            raise ErrorDominio("ruta_no_disponible", "La integración con EX está apagada", 503, True)
        raise ErrorDominio("ruta_no_disponible", "La integración con EX está apagada", 404)
    if settings.ex_version < version:
        raise ErrorDominio("ruta_no_disponible", "El contrato v2 con EX no está activo", 404)
    partes, largo = [], 0
    async for parte in request.stream():
        largo += len(parte)
        if largo > MAX_CUERPO:
            raise ErrorDominio("cuerpo_excesivo", "El cuerpo supera 64 KiB", 413)
        partes.append(parte)
    cuerpo = b"".join(partes)
    if not firma_valida(
        settings.ex_secreto_entrada.get_secret_value().encode(),
        request.headers.get("X-Renaser-Marca", ""),
        request.headers.get("X-Renaser-Firma", ""),
        ruta,
        cuerpo,
    ):
        raise ErrorDominio("firma_invalida", "Firma de EX inválida", 401)
    return cuerpo


def _validar(modelo: type[BaseModel], cuerpo: bytes):
    try:
        return modelo.model_validate_json(cuerpo)
    except ValidationError:
        raise ErrorDominio("validacion", "El cuerpo no cumple el contrato con EX", 400) from None


@router.post("/esperas", status_code=204, responses=ERRORES, openapi_extra=_openapi(EsperaEX))
async def esperas(request: Request):
    """Ese número va a escribir para esa postulación. Repetida, renueva caducidad y consentimiento."""
    body = _validar(EsperaEX, await _firmado(request, "/v1/ex/esperas"))
    await run_in_threadpool(PostulantesEX(request.app.state.almacen).esperar, body)
    return Response(status_code=204)


@router.post(
    "/avisos",
    status_code=202,
    response_model=AvisoAceptado,
    responses=ERRORES | {409: {"model": ErrorEstandar, "description": "`aviso_distinto`"}},
    openapi_extra=_openapi(AvisoEX),
)
async def avisos(request: Request):
    """Un «te toca». Repetido igual, `202`; con otro contenido, `409 aviso_distinto`."""
    body = _validar(AvisoEX, await _firmado(request, "/v1/ex/avisos"))
    aviso_id = await run_in_threadpool(PostulantesEX(request.app.state.almacen).avisar, body)
    return AvisoAceptado(avisoId=aviso_id)


@router.post("/revocaciones", status_code=204, responses=ERRORES, openapi_extra=_openapi(RevocacionEX))
async def revocaciones(request: Request):
    """Cierra el vínculo de esa postulación. `204` aunque no hubiera nada que cerrar."""
    body = _validar(RevocacionEX, await _firmado(request, "/v1/ex/revocaciones"))
    await run_in_threadpool(PostulantesEX(request.app.state.almacen).revocar, body)
    return Response(status_code=204)


@router.post(
    "/vinculaciones",
    status_code=200,
    response_model=VinculacionAceptada,
    responses=ERRORES
    | {
        404: {
            "model": ErrorEstandar,
            "description": "Integración con EX apagada",
        },
        409: {
            "model": ErrorEstandar,
            "description": "`SUPRIMIDO`: `NUEVA_POSTULACION` con el número de baja",
        },
    },
    openapi_extra=_openapi(VinculacionEX),
)
async def vinculaciones(request: Request):
    """Vincula sin mensaje las postulaciones de un número (spec 034). Con `ACTIVACION` levanta la baja y
    confirma con `avisos_activados`; con `NUEVA_POSTULACION` solo vincula. Si el número nunca escribió, el
    bot crea su conversación y lo primero que le manda es `avisos_activados` (spec 045). Idempotente."""
    body = _validar(VinculacionEX, await _firmado(request, "/v1/ex/vinculaciones"))
    refs, enviada = await run_in_threadpool(PostulantesEX(request.app.state.almacen).vincular, body)
    return VinculacionAceptada(
        postulaciones=[{"postulacionRef": r} for r in refs], confirmacionEnviada=enviada
    )


@router.post(
    "/recordatorios",
    status_code=202,
    response_model=RecordatorioAceptado,
    responses={k: v for k, v in ERRORES.items() if k != 404}
    | {
        409: {
            "model": ErrorEstandar,
            "description": "`RECORDATORIO_DISTINTO` (mismo id, otro contenido) o `SUPRIMIDO` "
            "(el número escribió BAJA). Definitivo",
        },
        503: {
            "model": ErrorEstandar,
            "description": "Reintentable y sin consumir el recordatorio: integración con EX apagada, sin "
            "número en NUEVO o la configuración o el estado del bot no lo dejan salir; `code` es el motivo "
            "(p. ej. `finalidad_plantilla_invalida`)",
        },
    },
    openapi_extra=_openapi(RecordatorioEX),
)
async def recordatorios(request: Request):
    """V97 de EX: la plantilla `continuar_postulacion` a quien fue invitado por correo desde Drive y no
    postuló, una sola vez. Repetido igual, `202` sin enviar otra vez; con otro contenido, `409
    RECORDATORIO_DISTINTO`. El resultado de Meta se le cuenta a EX después."""
    body = _validar(RecordatorioEX, await _firmado(request, "/v1/ex/recordatorios", apagado=503))
    recordatorio_id = await run_in_threadpool(RecordatoriosEX(request.app.state.almacen).recordar, body)
    return RecordatorioAceptado(recordatorioId=recordatorio_id)


@router.post(
    "/resultados",
    status_code=202,
    response_model=EventoAceptado,
    responses=ERRORES
    | {
        404: {"model": ErrorEstandar, "description": "Integración con EX apagada o contrato v2 inactivo"},
        409: {"model": ErrorEstandar, "description": "`evento_distinto`"},
    },
    openapi_extra=_openapi(EventoResultadoEX),
)
async def resultados(request: Request):
    """Un resultado final o un cierre de convocatoria (contrato v2, C-4). Repetido igual, `202`; con
    otro contenido, `409 evento_distinto`. Se registra con el resultado consultable y, como mucho, un
    aviso, en una sola transacción (C-5)."""
    body = _validar(EventoResultadoEX, await _firmado(request, "/v1/ex/resultados", version=2))
    evento_id = await run_in_threadpool(PostulantesEX(request.app.state.almacen).resultado, body)
    return EventoAceptado(eventoId=evento_id)
