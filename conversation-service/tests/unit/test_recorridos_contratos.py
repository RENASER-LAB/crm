"""T005: la definición de recorrido, el feed RECORRIDO y los campos nuevos de envío."""

import json
from copy import deepcopy
from pathlib import Path
from uuid import uuid4

import pytest
from pydantic import ValidationError
from recorridos_util import gratuita, pagada

from renaser_conversacion.dominio.contratos import (
    CalendarioContacto,
    Conocimiento,
    DefinicionRecorrido,
    HechosRecorrido,
    Publicacion,
    ResultadoEnvio,
)
from renaser_conversacion.dominio.modelos import ahora, digest, nuevo_id

ESQUEMA = Path(__file__).resolve().parents[3] / "specs/012-flujos-por-campana/contracts"


def test_las_definiciones_de_ejemplo_son_validas():
    assert DefinicionRecorrido.model_validate(gratuita()).paso("detalles").estado == "INTERES"
    assert DefinicionRecorrido.model_validate(pagada()).tipo == "PAGADO"


def test_el_ejemplo_del_modelo_de_datos_valida():
    ejemplo = {
        "tipo": "GRATUITO",
        "inicio": "bienvenida",
        "pasos": [
            {
                "id": "bienvenida",
                "titulo": "Bienvenida",
                "estado": "INTERES",
                "mensaje": {"texto": "¡Hola! Gracias por escribir sobre {{evento}}."},
                "opciones": [
                    {"id": "o1", "texto": "Quiero inscribirme", "accion": {"tipo": "INSCRIBIR"}},
                    {
                        "id": "o2",
                        "texto": "Más detalles",
                        "accion": {"tipo": "IR_A_PASO", "paso": "bienvenida"},
                    },
                ],
                "recordatorio": None,
            }
        ],
    }
    DefinicionRecorrido.model_validate(ejemplo)


@pytest.mark.parametrize(
    "cambio",
    [
        lambda d: d["pasos"][0].update(id="Mayuscula"),  # patrón del esquema
        lambda d: d.update(inicio="no_existe"),
        lambda d: d["pasos"][0]["opciones"][1]["accion"].update(paso="fantasma"),
        lambda d: d["pasos"][0]["opciones"][0]["accion"].update(paso="detalles"),  # INSCRIBIR con paso
        lambda d: d["pasos"][1]["opciones"][1]["accion"].pop("campo"),  # DATO_EVENTO sin campo
        lambda d: d["pasos"][0]["mensaje"].update(plantilla="p"),  # texto y plantilla a la vez
        lambda d: d["pasos"][0]["opciones"][0].update(texto="x" * 25),
        lambda d: d["pasos"][0].update(extra=1),  # additionalProperties false
        lambda d: d["pasos"].append(deepcopy(d["pasos"][0])),  # id repetido
        lambda d: d["pasos"][0].update(recordatorio={"tras_horas": 1, "plantilla": "p"}),
        lambda d: d.update(pasos=[]),
    ],
)
def test_definiciones_invalidas_se_rechazan(cambio):
    definicion = gratuita()
    cambio(definicion)
    with pytest.raises(ValidationError):
        DefinicionRecorrido.model_validate(definicion)


def test_esquema_y_modelo_coinciden_en_los_enums():
    esquema = json.loads((ESQUEMA / "recorrido-definicion.schema.json").read_text())
    paso = esquema["properties"]["pasos"]["items"]["properties"]
    acciones = paso["opciones"]["items"]["properties"]["accion"]["properties"]
    campos = DefinicionRecorrido.model_json_schema()["$defs"]
    assert set(acciones["tipo"]["enum"]) == set(campos["AccionRecorrido"]["properties"]["tipo"]["enum"])
    assert set(paso["estado"]["enum"]) == set(campos["PasoRecorrido"]["properties"]["estado"]["enum"])


def test_publicacion_recorrido_no_exige_caducidad_y_trae_sus_hechos():
    definicion = gratuita()
    hechos = {
        "campana_id": str(uuid4()),
        "codigo": "abcd2345",
        "tipo": "GRATUITO",
        "version": 2,
        "huella": digest(definicion),
        "definicion": definicion,
    }
    publicacion = Publicacion(
        source="crm:recorrido",
        external_entity="recorrido:" + hechos["campana_id"],
        revision=2,
        published_at=ahora(),
        retired=False,
        content=Conocimiento(type="RECORRIDO", palabras=[], respuesta="Recorrido", facts=hechos),
        approved_by="crm",
    )
    assert HechosRecorrido.model_validate(publicacion.content.facts).version == 2
    with pytest.raises(ValidationError):  # un EVENTO sí sigue exigiendo caducidad
        Publicacion(
            source="crm:evento",
            external_entity="e",
            revision=1,
            published_at=ahora(),
            retired=False,
            content=Conocimiento(type="EVENTO", palabras=[], respuesta="E"),
            approved_by="crm",
        )


def test_hechos_con_tipo_distinto_al_de_la_definicion_se_rechazan():
    definicion = gratuita()
    with pytest.raises(ValidationError):
        HechosRecorrido(
            campana_id=uuid4(),
            codigo="abcd2345",
            tipo="PAGADO",
            version=1,
            huella=digest(definicion),
            definicion=definicion,
        )


def test_resultado_de_envio_admite_retry_after_opcional():
    base = {
        "envio_id": nuevo_id(),
        "execution": "RECHAZADO",
        "reason": "calendario_fuera_de_horario",
        "revision": 1,
    }
    assert ResultadoEnvio(**base).retry_after is None
    assert ResultadoEnvio(**base, retry_after=ahora()).retry_after is not None


def test_calendario_exige_horario_coherente():
    base = {
        "account_id": nuevo_id(),
        "zona": "America/Lima",
        "hora_inicio": "08:00",
        "hora_fin": "20:00",
        "tope_comercial_dia": 1,
        "tope_comercial_semana": 3,
        "tope_transaccional_dia": 3,
        "revision": 1,
    }
    CalendarioContacto(**base)
    with pytest.raises(ValidationError):
        CalendarioContacto(**{**base, "hora_inicio": "21:00"})
