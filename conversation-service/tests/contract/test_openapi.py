import subprocess
from pathlib import Path

import yaml
from openapi_spec_validator import validate

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.settings import Settings


def test_contrato_publicado_corresponde_a_rutas_implementadas():
    schema = crear_app(Settings(environment="test")).openapi()
    contract = yaml.safe_load(
        (Path(__file__).resolve().parents[3] / "contracts/openapi-conversation.yaml").read_text()
    )
    implemented = {p for p, item in contract["paths"].items() if "$ref" not in item}
    assert implemented == set(schema["paths"])
    for path, methods in schema["paths"].items():
        for method, operation in methods.items():
            actual = contract["paths"][path][method]
            assert actual["x-implementation-status"] == "implemented"
            assert actual["responses"] == operation["responses"]
    assert contract["components"]["schemas"] == schema["components"]["schemas"]


def test_openapi_completo_resuelve_referencias_y_conserva_contrato_crm_anterior():
    root = Path(__file__).resolve().parents[3]
    for nombre in ("openapi-conversation.yaml", "openapi-chatbot-integration.yaml", "openapi-crm.yaml"):
        path = root / "contracts" / nombre
        document = yaml.safe_load(path.read_text())
        validate(document, base_uri=path.as_uri())
    original = subprocess.check_output(["git", "show", "HEAD:contracts/openapi-crm.yaml"], cwd=root).decode()
    # Descripciones antiguas con comas que se interpretaban como propiedades YAML nulas.
    correcciones = [
        "Slug repetido, o publicado sin ningún día (ProblemDetail con detail en español)",
        "Un día sin fecha u horario, o con fin antes del inicio",
        "Nombre repetido en el evento, o el evento ya tiene otro día en esa fecha (otro horario o sede)",
        "Quitar un día con inscritos, cambiar la fecha de un día con inscritos "
        "o campaña archivada (ProblemDetail, detail en español)",
        "si hay mapsUrl, salen de él",
        "Uno por variable, en orden",
        "si es false, «Inscribirme» del bot manda el enlace en vez del mini formulario",
        "Campaña archivada, o ya se está generando otro fondo para ella",
        # Las de TikTok que trajo main, con el mismo defecto.
        "Falta staffUsuario, está vacío o pasa de 120 caracteres",
        "dias fuera de 7, 14 o 30",
        "Sin conexión (SIN_CONEXION) o hay que reconectar (RECONECTAR), y no hay ninguna foto",
        "TikTok no respondió y no hay foto (TIKTOK_NO_DISPONIBLE, LIMITE_DE_LLAMADAS)",
        "SIN_CONEXION o RECONECTAR, sin ninguna foto",
        "TIKTOK_NO_DISPONIBLE o LIMITE_DE_LLAMADAS, sin foto",
        "Los permisos concedidos, separados por comas",
        "Por qué hay que reconectar, para la persona. Solo con RECONECTAR",
        "Los concedidos, por su nombre (nunca un permiso de acceso)",
        "username, sin @",
        "La primera foto que existe, para decir desde cuándo hay evolución",
        "Cuándo se leyó de TikTok o, en la copia, cuándo se tomó la foto",
        "Para la persona. Nunca un secreto, un permiso ni el texto de error de TikTok",
        # Spec 040.
        "La pieza no existe, es un enlace o no tiene archivo",
        # Spec 042: la coma partía la descripción en dos propiedades.
        "Las pendientes, la más antigua primero",
        "La captura no existe, ya se resolvió o se guardó sin imagen",
        # Spec 044: la coma partía la descripción en dos propiedades.
        "Sin archivo, sin permiso o revocado",
        # Spec 050: la coma partía la descripción en dos propiedades.
        "La última, sea cual sea su estado",
    ]
    for texto in correcciones:
        original = original.replace("description: " + texto, "description: '" + texto + "'")
    anterior = yaml.safe_load(original)
    actual = yaml.safe_load((root / "contracts/openapi-crm.yaml").read_text())
    # Lo publicado se conserva: nada se quita ni cambia; solo caben propiedades, esquemas y rutas nuevas
    # (p. ej. `publico` opcional de la FAQ, spec 014). Una lista (`required`, `enum`) debe seguir igual.
    assert _conserva(anterior["components"], actual["components"])
    assert all(_conserva(datos, actual["paths"].get(p)) for p, datos in anterior["paths"].items())


def _conserva(anterior, actual, en_parametros=False) -> bool:
    if isinstance(anterior, dict):
        return isinstance(actual, dict) and all(
            k in actual and _conserva(v, actual[k], en_parametros or k == "parameters")
            for k, v in anterior.items()
        )
    if en_parametros and isinstance(anterior, list) and isinstance(actual, list):
        if not all(isinstance(x, dict) and "name" in x for x in [*anterior, *actual]):
            # El `enum` de un parámetro es lo que se puede pedir: aceptar un valor más no rompe a nadie.
            return set(map(str, anterior)) <= set(map(str, actual))
        # Los parámetros publicados siguen igual; los nuevos caben si son opcionales (spec 052).
        previos = {(x["in"], x["name"]) for x in anterior}
        nuevos = {(x["in"], x["name"]): x for x in actual}
        return all(
            (x["in"], x["name"]) in nuevos and _conserva(x, nuevos[x["in"], x["name"]], True)
            for x in anterior
        ) and not any(x.get("required") for k, x in nuevos.items() if k not in previos)
    return anterior == actual


def test_conserva_acepta_parametros_opcionales_y_nada_mas():
    antes = {"parameters": [{"name": "a", "in": "query", "schema": {"enum": ["x", "y"]}}]}
    a = antes["parameters"][0]
    mas = {"name": "b", "in": "query", "required": False}
    assert _conserva(antes, {"parameters": [a, mas]})
    assert _conserva(antes, {"parameters": [{**a, "schema": {"enum": ["x", "y", "z"]}}]})
    assert not _conserva(antes, {"parameters": [a, {**mas, "required": True}]})
    assert not _conserva(antes, {"parameters": [mas]})
    assert not _conserva(antes, {"parameters": [{**a, "schema": {"enum": ["x"]}}]})
    assert not _conserva({"enum": ["x"]}, {"enum": ["x", "z"]})


def test_rutas_previstas_tienen_scope_idempotencia_y_contenido_discriminado():
    root = Path(__file__).resolve().parents[3]
    design = yaml.safe_load((root / "contracts/openapi-chatbot-integration.yaml").read_text())
    implementados = {
        "/api/integraciones/conversacion/v1/identidades/resolver",
        "/api/integraciones/conversacion/v1/registros",
        "/api/integraciones/conversacion/v1/asistencias",
        "/api/integraciones/conversacion/v1/operaciones",
        "/api/integraciones/conversacion/v1/operaciones/{operation_id}",
        "/api/integraciones/conversacion/v1/atribuciones",
        "/api/integraciones/conversacion/v1/atribuciones/{event_id}",
        "/api/integraciones/conversacion/v1/flujos",
        "/api/integraciones/conversacion/v1/flujos/{event_id}",
        "/api/integraciones/conversacion/v1/recorridos",
        "/api/integraciones/conversacion/v1/recorridos/{event_id}",
        "/v1/conversaciones",
        "/v1/conversaciones/{id}/mensajes",
        "/v1/conversaciones/{id}/atencion",
        "/v1/publicaciones",
        "/v1/envios",
        "/v1/seguimientos",
        "/v1/seguimientos/{id}",
        "/v1/metricas",
        # Spec 040: material, horarios y citas que el bot pide al CRM.
        "/api/integraciones/conversacion/v1/material/{id}/enlace",
        "/api/integraciones/conversacion/v1/agendas/{id}/horarios",
        "/api/integraciones/conversacion/v1/citas/{id}/horarios",
        "/api/integraciones/conversacion/v1/agendas/{id}/citas",
        "/api/integraciones/conversacion/v1/citas/{id}/reagendar",
        # Spec 041: lo que el agente con IA lee y escribe en el CRM.
        "/api/integraciones/conversacion/v1/personas/perfil",
        "/api/integraciones/conversacion/v1/personas/calificacion",
        "/api/integraciones/conversacion/v1/personas/etapa",
        "/api/integraciones/conversacion/v1/personas/entrada",
        # Spec 043: cada envío de un paso A/B que el bot entrega al CRM.
        "/api/integraciones/conversacion/v1/experimentos/envios",
    }
    for path, item in design["paths"].items():
        for method, operation in item.items():
            assert operation["x-implementation-status"] == (
                "implemented" if path in implementados else "planned"
            )
            assert operation["x-required-scope"]
            assert operation["security"]
            # `perfil` y `entrada` (spec 041) son POST de consulta sin efecto: no escriben nada, así que
            # no llevan Idempotency-Key. Todo otro POST/PATCH sí.
            consultas_sin_efecto = (
                "/api/integraciones/conversacion/v1/personas/perfil",
                "/api/integraciones/conversacion/v1/personas/entrada",
            )
            if method in ("post", "patch") and path not in consultas_sin_efecto:
                assert any(p["name"] == "Idempotency-Key" and p["required"] for p in operation["parameters"])
    contenido = design["components"]["schemas"]["SolicitudEnvio"]["properties"]["content"]
    assert contenido["discriminator"]["propertyName"] == "type"
    assert len(contenido["oneOf"]) == 6
