"""B-11 (spec 043): el cliente del coach, apagado por defecto, y ninguna línea nueva toca la clave de pago."""

import json
from pathlib import Path

import httpx
import pytest
from pydantic import SecretStr, ValidationError

from renaser_conversacion.dominio.conversacion_limpia import ConversacionLimpia, TurnoLimpio
from renaser_conversacion.infraestructura.coach_modelo import ClienteCoach, CoachFalso, modelo_coach
from renaser_conversacion.settings import Settings

LIMPIA = ConversacionLimpia((TurnoLimpio("persona", "Hola"), TurnoLimpio("bot", "¡Hola!")), False)
BUENA = {
    "disponible": True,
    "proveedor": "SUSCRIPCION",
    "modelo": "gpt-x",
    "motivo": None,
    "criterios": {"intencion": 2, "voz": 1, "memoria": 7, "otro": 2},
    "momento_clave": "Ofreció el siguiente paso",
    "mejoras": ["Ofrece un botón", 5],
}


def cliente(respuesta=None, estado=200, error=None, vistas=None):
    def manejador(peticion: httpx.Request) -> httpx.Response:
        if vistas is not None:
            vistas.append(peticion)
        if error:
            raise error
        return httpx.Response(estado, json=respuesta if respuesta is not None else BUENA)

    return ClienteCoach(
        "http://agente.interno/", "tok", 5, httpx.Client(transport=httpx.MockTransport(manejador))
    )


def test_manda_solo_los_turnos_limpios_con_el_token_del_agente():
    vistas = []
    r = cliente(vistas=vistas).calificar(LIMPIA)
    [p] = vistas
    assert (
        str(p.url) == "http://agente.interno/agent/coach/calificar" and p.headers["X-Agente-Token"] == "tok"
    )
    assert json.loads(p.content) == {
        "turnos": [{"rol": "persona", "texto": "Hola"}, {"rol": "bot", "texto": "¡Hola!"}]
    }
    assert r.disponible and r.proveedor == "SUSCRIPCION"
    assert r.criterios == {"intencion": 2, "voz": 1}  # lo fuera de rango o desconocido no entra
    assert r.mejoras == ("Ofrece un botón",) and r.momento_clave == "Ofreció el siguiente paso"


@pytest.mark.parametrize(
    ("kwargs", "motivo"),
    [
        ({"error": httpx.ReadTimeout("t")}, "timeout"),
        ({"error": httpx.ConnectError("c")}, "error"),
        ({"estado": 500}, "error"),
        ({"respuesta": {"disponible": False, "motivo": "sin_sesion"}}, "sin_sesion"),
        ({"respuesta": {"disponible": True, "proveedor": "OTRO", "criterios": {}}}, "salida_invalida"),
    ],
)
def test_cualquier_fallo_es_no_disponible_con_motivo_cerrado(kwargs, motivo):
    r = cliente(**kwargs).calificar(LIMPIA)
    assert not r.disponible and r.motivo == motivo and r.proveedor == "REGLAS"


def test_una_respuesta_que_no_es_json_es_salida_invalida():
    c = ClienteCoach(
        "http://a",
        "t",
        5,
        httpx.Client(transport=httpx.MockTransport(lambda _: httpx.Response(200, text="x"))),
    )
    assert c.calificar(LIMPIA).motivo == "salida_invalida"


def test_nace_apagado_y_sin_modelo():
    s = Settings(_env_file=None, environment="test")
    assert s.coach_modo == "apagado" and modelo_coach(s) is None


def test_el_modo_real_exige_el_servicio_de_modelos_y_en_produccion_no_hay_falso():
    with pytest.raises(ValidationError):
        Settings(_env_file=None, environment="test", coach_modo="real")
    real = Settings(
        _env_file=None,
        environment="test",
        coach_modo="real",
        agente_url="https://agente.interno",
        agente_token=SecretStr("t"),
    )
    assert isinstance(modelo_coach(real), ClienteCoach)
    assert isinstance(
        modelo_coach(Settings(_env_file=None, environment="test", coach_modo="falso")), CoachFalso
    )
    with pytest.raises(ValidationError):
        Settings(_env_file=None, environment="production", coach_modo="falso")


def test_ninguna_pieza_nueva_del_bot_lee_la_clave_de_pago_ni_las_banderas_del_agente():
    raiz = Path(__file__).resolve().parents[2] / "src/renaser_conversacion"
    nuevas = [
        "dominio/coach_calificacion.py",
        "dominio/coach_cierre.py",
        "dominio/coach_evidencia.py",
        "dominio/conversacion_limpia.py",
        "dominio/scorecard.py",
        "dominio/ganadora.py",
        "dominio/experimento.py",
        "infraestructura/coach_modelo.py",
        "infraestructura/scorecards.py",
        "infraestructura/scorecards_lectura.py",
        "infraestructura/experimentos.py",
        "workers/coach.py",
        "workers/experimentos.py",
        "api/scorecards.py",
    ]
    for nombre in nuevas:
        texto = (raiz / nombre).read_text().lower()
        for prohibido in ("agente_chat_respaldo_clave", "agentes_auth", "api_key", "openai"):
            assert prohibido not in texto, (nombre, prohibido)
