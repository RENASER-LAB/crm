"""Cliente hacia EX (spec 007): firma, respuestas del contrato, errores y circuito, sin red."""

import asyncio

import httpx
import pytest
from postulantes_util import SALIDA, TELEFONO, EXHttp, novedad, vinculo_ok
from pydantic import SecretStr

from renaser_conversacion.dominio.contrato_ex import RechazoVinculo, VinculoEX
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora
from renaser_conversacion.infraestructura.ex import PREFIJO, Circuito, ClienteEX, firma_valida, firmar


async def vincular(cliente: ClienteEX):
    return await cliente.vincular(TELEFONO, "wamid.HBgL", "", ahora())


def error(status: int, codigo: str, texto="Texto de EX para la persona.") -> httpx.Response:
    return httpx.Response(status, json={"codigo": codigo, "texto": texto})


def test_firma_cubre_marca_ruta_y_cuerpo_exactos():
    cuerpo, ruta, marca = b'{"telefono":"+51987654321"}', PREFIJO + "/bajas", "1791900000"
    firma = firmar(b"secreto", marca, ruta, cuerpo)
    assert firma_valida(b"secreto", marca, firma, ruta, cuerpo, ahora_s=1791900000)
    assert firma_valida(b"secreto", marca, firma.upper(), ruta, cuerpo, ahora_s=1791900000 + 300)
    assert not firma_valida(b"secreto", marca, firma, PREFIJO + "/novedades", cuerpo, ahora_s=1791900000)
    assert not firma_valida(b"secreto", marca, firma, ruta, cuerpo + b" ", ahora_s=1791900000)
    assert not firma_valida(b"otro", marca, firma, ruta, cuerpo, ahora_s=1791900000)
    assert not firma_valida(b"secreto", marca, firma, ruta, cuerpo, ahora_s=1791900000 + 301)
    assert not firma_valida(b"secreto", marca, firma, ruta, cuerpo, ahora_s=1791900000 - 301)
    for marca_mala, firma_mala in (("", firma), ("17919e5", firma), (marca, ""), (marca, "ñ" * 64)):
        assert not firma_valida(b"secreto", marca_mala, firma_mala, ruta, cuerpo, ahora_s=1791900000)


@pytest.mark.asyncio
async def test_vincula_con_peticion_firmada_y_contrato():
    ex = EXHttp().responder("/vinculos", vinculo_ok("post-A", "post-B", nombre="Ana"))
    cliente = ex.cliente()
    momento = ahora()
    resultado = await cliente.vincular(TELEFONO, "wamid.HBgL", "Hola", momento)
    assert isinstance(resultado, VinculoEX)
    assert [p.postulacionRef for p in resultado.postulaciones] == ["post-A", "post-B"]
    [(ruta, cuerpo)] = ex.peticiones
    assert ruta == "/vinculos"
    assert cuerpo == {
        "telefono": TELEFONO,
        "wamid": "wamid.HBgL",
        "texto": "Hola",
        "recibidoEn": cuerpo["recibidoEn"],
    }
    assert cuerpo["recibidoEn"].startswith(momento.strftime("%Y-%m-%dT%H:%M:%S"))
    await cliente.aclose()


@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("status", "codigo"), [(404, "SIN_ANUNCIO"), (409, "PROCESO_TERMINADO"), (409, "BETA_APAGADA")]
)
async def test_respuestas_esperadas_de_vinculos_no_son_error(status, codigo):
    cliente = EXHttp().responder("/vinculos", error(status, codigo)).cliente()
    assert await vincular(cliente) == RechazoVinculo(codigo=codigo, texto="Texto de EX para la persona.")
    assert cliente.circuito.fallos == 0
    await cliente.aclose()


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "respuesta",
    [
        # Un 404 que no es del contrato (ruta equivocada) no borra la espera.
        httpx.Response(404, json={"detail": "Not Found"}),
        error(404, "PROCESO_TERMINADO"),
        error(409, "SIN_ANUNCIO"),
        error(404, "SIN_ANUNCIO", texto="x" * 1001),
        httpx.Response(200, json={"postulaciones": [], "nombre": "Ana", "novedades": []}),
        httpx.Response(
            200, json={"postulaciones": [{"postulacionRef": "p"}], "nombre": "A" * 61, "novedades": []}
        ),
        httpx.Response(
            200,
            json={
                "postulaciones": [{"postulacionRef": "p"}],
                "nombre": "Ana",
                "novedades": [novedad()] * 9,
            },
        ),
        httpx.Response(
            200,
            json={
                "postulaciones": [{"postulacionRef": "p"}],
                "nombre": "Ana",
                "novedades": [novedad(texto="x" * 301)],
            },
        ),
        httpx.Response(200, content=b"no es json"),
        httpx.Response(204),
        httpx.Response(302, headers={"Location": "https://otro.invalid"}),
        httpx.Response(200, content=b"{" + b" " * (64 * 1024) + b"}"),
    ],
)
async def test_respuesta_fuera_de_contrato_es_protocolo_invalido(respuesta):
    cliente = EXHttp().responder("/vinculos", respuesta).cliente()
    with pytest.raises(ErrorDominio) as e:
        await vincular(cliente)
    assert e.value.code == "ex_protocolo_invalido" and not e.value.retryable
    await cliente.aclose()


@pytest.mark.asyncio
@pytest.mark.parametrize("status", [400, 403, 422])
async def test_otro_4xx_es_rechazo_definitivo(status):
    ex = EXHttp().responder("/vinculos", httpx.Response(status)).responder("/bajas", httpx.Response(status))
    cliente = ex.cliente()
    for llamada in (vincular(cliente), cliente.baja(TELEFONO)):
        with pytest.raises(ErrorDominio) as e:
            await llamada
        assert e.value.code == "ex_rechazo" and not e.value.retryable and e.value.status == status
    await cliente.aclose()


@pytest.mark.asyncio
@pytest.mark.parametrize("status", [401, 429, 500, 502, 503, 504])
async def test_401_429_y_5xx_son_temporales(status):
    cliente = EXHttp().responder("/novedades", httpx.Response(status)).cliente()
    with pytest.raises(ErrorDominio) as e:
        await cliente.novedades(TELEFONO)
    assert e.value.code == "ex_temporal" and e.value.retryable
    await cliente.aclose()


@pytest.mark.asyncio
async def test_novedades_y_bajas():
    ex = EXHttp().responder("/novedades", httpx.Response(200, json={"novedades": [], "extra": 1}))
    cliente = ex.cliente()
    assert await cliente.novedades(TELEFONO) == []
    assert [n.vacante for n in await cliente.novedades(TELEFONO)] == ["Asistente Contable"]
    ex.responder("/bajas", httpx.Response(200))
    assert await cliente.baja(TELEFONO) is None
    assert await cliente.baja(TELEFONO) is None
    assert ex.rutas() == ["/novedades", "/novedades", "/bajas", "/bajas"]
    assert all(cuerpo == {"telefono": TELEFONO} for _, cuerpo in ex.peticiones)
    await cliente.aclose()


@pytest.mark.asyncio
async def test_tiempo_agotado_y_error_de_red_son_temporales():
    async def lento(request):
        await asyncio.sleep(0.5)
        return httpx.Response(200, json={"novedades": []})

    cliente = ClienteEX(
        "https://ex.invalid", SecretStr(SALIDA), timeout_s=0.05, transport=httpx.MockTransport(lento)
    )
    with pytest.raises(ErrorDominio) as e:
        await cliente.novedades(TELEFONO)
    assert e.value.code == "ex_temporal" and e.value.retryable
    await cliente.aclose()
    caido = EXHttp().responder("/vinculos", httpx.ConnectError("sin red")).cliente()
    with pytest.raises(ErrorDominio) as e:
        await vincular(caido)
    assert e.value.code == "ex_temporal"
    await caido.aclose()


@pytest.mark.asyncio
async def test_circuito_deja_de_llamar_y_prueba_de_nuevo_al_vencer():
    reloj = [1000.0]
    ex = EXHttp()
    ex.responder("/novedades", *[httpx.Response(503) for _ in range(3)])
    cliente = ClienteEX(
        "https://ex.invalid",
        SecretStr(SALIDA),
        circuito_fallos=2,
        circuito_abierto_s=60,
        transport=httpx.MockTransport(ex),
        reloj=lambda: reloj[0],
    )
    for _ in range(2):
        with pytest.raises(ErrorDominio):
            await cliente.novedades(TELEFONO)
    assert cliente.circuito.abierto()
    with pytest.raises(ErrorDominio) as e:
        await cliente.novedades(TELEFONO)
    assert e.value.code == "ex_temporal" and e.value.retryable
    assert len(ex.peticiones) == 2  # Con el circuito abierto no se llamó.
    reloj[0] += 61
    with pytest.raises(ErrorDominio):
        await cliente.novedades(TELEFONO)  # Intento de prueba: vuelve a fallar y se abre otra vez.
    assert cliente.circuito.abierto() and len(ex.peticiones) == 3
    reloj[0] += 61
    assert len(await cliente.novedades(TELEFONO)) == 1
    assert not cliente.circuito.abierto() and cliente.circuito.fallos == 0
    await cliente.aclose()


def test_circuito_cuenta_solo_fallos_seguidos():
    circuito = Circuito(3, 60, reloj=lambda: 0)
    circuito.fallo()
    circuito.fallo()
    circuito.exito()
    circuito.fallo()
    assert not circuito.abierto()


def test_cliente_solo_con_origen_https():
    for url in ("http://ex.invalid", "https://ex.invalid/ruta", "https://u:p@ex.invalid"):
        with pytest.raises(ValueError):
            ClienteEX(url, SecretStr(SALIDA))
    with pytest.raises(ValueError):
        ClienteEX("https://ex.invalid", SecretStr(""))
