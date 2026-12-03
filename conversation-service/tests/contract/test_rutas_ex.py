"""Rutas que llama EX (spec 007, AC-01, AC-03 y AC-25): apagadas responden 404, la firma se comprueba
antes que el cuerpo y un cuerpo que no vale es `400 validacion`. Sin base: nada de esto la toca."""

import time

import pytest
import yaml
from fastapi.testclient import TestClient
from postulantes_util import (
    aviso,
    cabeceras,
    cuerpo_json,
    espera,
    evento,
    llamar,
    recordatorio,
    revocacion,
    vinculacion,
)

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.settings import Settings

RUTAS = {
    "/v1/ex/esperas": espera(),
    "/v1/ex/avisos": aviso(),
    "/v1/ex/revocaciones": revocacion(),
    # Spec 034 (AC-10): la misma firma y el mismo orden de rechazos que el resto de `/v1/ex/*`.
    "/v1/ex/vinculaciones": vinculacion(),
    # V97 de EX: el recordatorio a un invitado de Drive, con la misma firma y el mismo orden de rechazos.
    "/v1/ex/recordatorios": recordatorio(),
}


def app(modo: str, version: int = 1) -> TestClient:
    return TestClient(
        crear_app(
            Settings(_env_file=None, environment="test", database_url="", ex_mode=modo, ex_version=version)
        )
    )


@pytest.mark.parametrize("ruta", [r for r in RUTAS if r != "/v1/ex/recordatorios"])
def test_apagado_responde_404_aunque_la_firma_valga(ruta):
    with app("disabled") as client:
        r = llamar(client, ruta, RUTAS[ruta])
    assert r.status_code == 404 and r.json()["code"] == "ruta_no_disponible"


def test_recordatorios_con_ex_apagado_responde_503_reintentable():
    # EX toma un 404 como definitivo y quemaría la invitación: apagado, el recordatorio se reintenta.
    with app("disabled") as client:
        r = llamar(client, "/v1/ex/recordatorios", RUTAS["/v1/ex/recordatorios"])
    assert r.status_code == 503 and r.json()["code"] == "ruta_no_disponible" and r.json()["retryable"]


@pytest.mark.parametrize("ruta", RUTAS)
def test_sin_firma_valida_responde_401_antes_de_validar(ruta):
    cuerpo = cuerpo_json(RUTAS[ruta])
    otra = next(r for r in RUTAS if r != ruta)
    with app("fake") as client:
        intentos = [
            client.post(ruta, content=cuerpo),
            client.post(ruta, content=b"{no es json", headers={"Content-Type": "application/json"}),
            # Firma de otra ruta, de otro cuerpo, con otro secreto o con una marca vieja o futura.
            client.post(ruta, content=cuerpo, headers=cabeceras(otra, cuerpo)),
            client.post(ruta, content=cuerpo, headers=cabeceras(ruta, cuerpo + b" ")),
            client.post(ruta, content=b"{}", headers=cabeceras(ruta, cuerpo)),
            client.post(
                ruta, content=cuerpo, headers=cabeceras(ruta, cuerpo, secreto="solo-desarrollo-ex-salida")
            ),
            client.post(ruta, content=cuerpo, headers=cabeceras(ruta, cuerpo, marca=int(time.time()) - 301)),
            client.post(ruta, content=cuerpo, headers=cabeceras(ruta, cuerpo, marca=int(time.time()) + 301)),
            client.post(ruta, content=b"{}", headers={"X-Renaser-Marca": "x", "X-Renaser-Firma": "y"}),
        ]
    for r in intentos:
        assert r.status_code == 401, r.text
        assert r.json()["code"] == "firma_invalida" and not r.json()["retryable"]


@pytest.mark.parametrize(
    ("ruta", "cuerpo"),
    [
        ("/v1/ex/esperas", b"{no es json"),
        ("/v1/ex/esperas", espera() | {"telefono": "51987654321"}),
        ("/v1/ex/esperas", espera() | {"caducaEn": "2026-10-14T10:00:00"}),
        ("/v1/ex/esperas", espera() | {"postulacionRef": "x" * 65}),
        ("/v1/ex/esperas", espera() | {"extra": True}),
        ("/v1/ex/avisos", aviso(tipo="RECORDATORIO")),
        ("/v1/ex/avisos", aviso() | {"avisoId": "3f1c7a4e-8a0b-4d6e-9b1a-2c3d4e5f6a7b"}),
        ("/v1/ex/avisos", aviso() | {"nombre": "Ana\nMaría"}),
        ("/v1/ex/avisos", aviso() | {"vacante": "x" * 61}),
        ("/v1/ex/avisos", aviso(texto="x" * 1001)),
        ("/v1/ex/revocaciones", revocacion(motivo="OTRO")),
        # Spec 034: sin postulaciones, motivo desconocido, teléfono mal formado o consentimiento sin texto.
        ("/v1/ex/vinculaciones", vinculacion(refs=())),
        ("/v1/ex/vinculaciones", vinculacion(motivo="OTRO")),
        ("/v1/ex/vinculaciones", vinculacion(telefono="51987654321")),
        (
            "/v1/ex/vinculaciones",
            vinculacion() | {"consentimiento": vinculacion()["consentimiento"] | {"texto": ""}},
        ),
        ("/v1/ex/vinculaciones", vinculacion() | {"extra": True}),
        # V97: sin celular, con un id que no es UUID, vacanteId como texto o un campo de más.
        ("/v1/ex/recordatorios", {k: v for k, v in recordatorio().items() if k != "telefono"}),
        ("/v1/ex/recordatorios", recordatorio(telefono="")),
        ("/v1/ex/recordatorios", recordatorio(recordatorio_id="no-es-uuid")),
        ("/v1/ex/recordatorios", recordatorio(vacante_id="29")),
        ("/v1/ex/recordatorios", recordatorio(plataforma="")),
        ("/v1/ex/recordatorios", recordatorio(vacante="x" * 61)),
        ("/v1/ex/recordatorios", recordatorio() | {"extra": True}),
    ],
)
def test_cuerpo_firmado_que_no_vale_es_400_validacion(ruta, cuerpo):
    with app("fake") as client:
        r = llamar(client, ruta, cuerpo)
    assert r.status_code == 400 and r.json()["code"] == "validacion"


def test_cuerpo_excesivo_se_corta_antes_de_leerlo_entero():
    with app("fake") as client:
        r = llamar(client, "/v1/ex/esperas", b"{" + b" " * (64 * 1024) + b"}")
    assert r.status_code == 413


def test_contrato_publica_las_rutas_aunque_esten_apagadas():
    from pathlib import Path

    schema = crear_app(Settings(_env_file=None, environment="test", ex_mode="disabled")).openapi()
    raiz = Path(__file__).resolve().parents[3] / "contracts"
    publicado = yaml.safe_load((raiz / "openapi-conversation.yaml").read_text())
    diseno = yaml.safe_load((raiz / "openapi-chatbot-integration.yaml").read_text())
    for ruta, codigo in (
        ("/v1/ex/esperas", "204"),
        ("/v1/ex/avisos", "202"),
        ("/v1/ex/revocaciones", "204"),
        ("/v1/ex/vinculaciones", "200"),
        ("/v1/ex/recordatorios", "202"),
    ):
        operacion = publicado["paths"][ruta]["post"]
        assert schema["paths"][ruta]["post"]["responses"] == operacion["responses"]
        apagado = "503" if ruta == "/v1/ex/recordatorios" else "404"
        assert {"400", "401", apagado, codigo} <= set(operacion["responses"])
        assert (
            operacion["requestBody"]["content"]["application/json"]["schema"]["additionalProperties"] is False
        )
        assert {p["name"] for p in operacion["parameters"]} == {"X-Renaser-Marca", "X-Renaser-Firma"}
        assert ruta not in diseno["paths"]


# ------------------------------------------------------------------ v2 (spec 014, C-4, AC-38)


@pytest.mark.parametrize(("modo", "version"), [("fake", 1), ("disabled", 2), ("disabled", 1)])
def test_resultados_responde_404_ruta_no_disponible_sin_v2(modo, version):
    with app(modo, version) as client:
        r = llamar(client, "/v1/ex/resultados", evento())
    assert r.status_code == 404 and r.json()["code"] == "ruta_no_disponible"


def test_resultados_con_v2_exige_firma_antes_de_validar():
    ruta, cuerpo = "/v1/ex/resultados", cuerpo_json(evento())
    with app("fake", 2) as client:
        intentos = [
            client.post(ruta, content=cuerpo),
            client.post(ruta, content=cuerpo, headers=cabeceras("/v1/ex/avisos", cuerpo)),
            client.post(
                ruta, content=cuerpo, headers=cabeceras(ruta, cuerpo, secreto="solo-desarrollo-ex-salida")
            ),
        ]
    for r in intentos:
        assert r.status_code == 401 and r.json()["code"] == "firma_invalida"


@pytest.mark.parametrize(
    "cuerpo",
    [
        evento() | {"cierraVinculo": False},
        evento(tipo="CONVOCATORIA_CERRADA") | {"cierraVinculo": True},
        evento(caduca_horas=30),
        evento(resultado="DESCARTADO"),
        evento() | {"eventoId": "3f1c7a4e-8a0b-4d6e-9b1a-2c3d4e5f6a7b"},
        evento() | {"extra": True},
        evento() | {"vacante": "x" * 61},
        evento(explicacion="x" * 301),
    ],
)
def test_resultados_cuerpo_firmado_que_no_vale_es_400(cuerpo):
    with app("fake", 2) as client:
        r = llamar(client, "/v1/ex/resultados", cuerpo)
    assert r.status_code == 400 and r.json()["code"] == "validacion"


def test_contrato_publica_la_ruta_de_resultados():
    from pathlib import Path

    schema = crear_app(Settings(_env_file=None, environment="test", ex_mode="disabled")).openapi()
    raiz = Path(__file__).resolve().parents[3] / "contracts"
    publicado = yaml.safe_load((raiz / "openapi-conversation.yaml").read_text())
    operacion = publicado["paths"]["/v1/ex/resultados"]["post"]
    assert schema["paths"]["/v1/ex/resultados"]["post"]["responses"] == operacion["responses"]
    assert {"202", "400", "401", "404", "409", "503"} <= set(operacion["responses"])
    assert operacion["requestBody"]["content"]["application/json"]["schema"]["additionalProperties"] is False
    assert {p["name"] for p in operacion["parameters"]} == {"X-Renaser-Marca", "X-Renaser-Firma"}
