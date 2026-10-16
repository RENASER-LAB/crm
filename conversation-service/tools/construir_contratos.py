"""Genera el diseño OpenAPI v1 a partir de los tipos; conserva el CRM anterior byte por byte."""

import copy
from pathlib import Path

import yaml

from renaser_conversacion.api.esquemas import ErrorEstandar
from renaser_conversacion.dominio import contratos as c

RAIZ = Path(__file__).resolve().parents[2] / "contracts"
# Rutas y esquemas escritos a mano de la integración de redes (spec 014): se fusionan al final.
FRAGMENTO_REDES = Path(__file__).with_name("contratos_redes.yaml")
IMPLEMENTADAS = {
    ("post", "/api/integraciones/conversacion/v1/identidades/resolver"),
    ("get", "/api/integraciones/conversacion/v1/registros"),
    ("get", "/api/integraciones/conversacion/v1/asistencias"),
    ("post", "/api/integraciones/conversacion/v1/operaciones"),
    ("get", "/api/integraciones/conversacion/v1/operaciones/{operation_id}"),
    ("get", "/v1/conversaciones"),
    ("get", "/v1/conversaciones/{id}/mensajes"),
    ("post", "/v1/conversaciones/{id}/mensajes"),
    ("post", "/v1/conversaciones/{id}/atencion"),
    ("post", "/v1/publicaciones"),
    ("post", "/v1/seguimientos"),
    ("get", "/v1/seguimientos"),
    ("patch", "/v1/seguimientos/{id}"),
    ("get", "/v1/metricas"),
    ("post", "/v1/envios"),
    ("post", "/api/integraciones/conversacion/v1/atribuciones"),
    ("get", "/api/integraciones/conversacion/v1/atribuciones/{event_id}"),
    ("post", "/api/integraciones/conversacion/v1/flujos"),
    ("post", "/api/integraciones/conversacion/v1/recorridos"),
    ("get", "/api/integraciones/conversacion/v1/flujos/{event_id}"),
    ("get", "/api/integraciones/conversacion/v1/recorridos/{event_id}"),
}
MODELOS = [
    c.SolicitudEnvio,
    c.ResultadoEnvio,
    c.SobreIntegracion,
    c.CapturaCRM,
    c.AtribucionCRM,
    c.FlujoCRM,
    c.RecorridoCRM,
    c.ResolverIdentidad,
    c.IdentidadResuelta,
    c.SolicitudOperacion,
    c.ResultadoOperacion,
    c.ResultadoAplicacion,
    c.Publicacion,
    c.CambioPolitica,
    c.ComandoAtencion,
    c.EstadoAtencion,
    c.SeguimientoNuevo,
    c.SeguimientoCambio,
    c.Seguimiento,
    c.RegistroCRM,
    c.AsistenciaCRM,
    c.ResumenConversacion,
    c.MensajeListado,
    c.Metricas,
    ErrorEstandar,
]


def compatible_30(obj):
    """Los tipos emitidos utilizan el subconjunto Schema Object compartido por OAS 3.0/3.1."""
    if isinstance(obj, list):
        return [compatible_30(v) for v in obj]
    if not isinstance(obj, dict):
        return obj
    data = {k: compatible_30(v) for k, v in obj.items() if k not in ("$defs", "$schema")}
    if "const" in data:
        data["enum"] = [data.pop("const")]
    if "anyOf" in data:
        choices = data["anyOf"]
        nonnull = [v for v in choices if v.get("type") != "null"]
        if len(nonnull) == 1 and len(nonnull) != len(choices):
            data.pop("anyOf")
            data.update(nonnull[0])
            data["nullable"] = True
        elif len(nonnull) != len(choices):
            # Varias formas opcionales: el campo ausente se omite al serializar, nunca viaja null.
            data["anyOf"] = nonnull
            data.pop("default", None)
    # JsonValue es el único punto que admite un objeto JSON libre; no crea herramientas arbitrarias.
    if data.get("$ref") == "#/components/schemas/JsonValue":
        return {}
    return data


def schemas():
    definitions = {}
    for modelo in MODELOS:
        schema = modelo.model_json_schema(ref_template="#/components/schemas/{model}")
        for nombre, definition in schema.pop("$defs", {}).items():
            if nombre != "JsonValue":
                definitions[nombre] = compatible_30(definition)
        definitions[modelo.__name__] = compatible_30(schema)
    return definitions


def ref(nombre):
    return {"$ref": f"#/components/schemas/{nombre}"}


def pagina(nombre):
    return {
        "type": "object",
        "required": ["items", "next_cursor"],
        "additionalProperties": False,
        "properties": {
            "items": {"type": "array", "items": ref(nombre)},
            "next_cursor": {"type": "string", "nullable": True, "maxLength": 2048},
        },
    }


def parameter(nombre, donde="query", requerido=False, schema=None):
    return {"name": nombre, "in": donde, "required": requerido, "schema": schema or {"type": "string"}}


def operation(method, ruta, scope, request=None, response=None, status="200", listado=False):
    parameters = []
    for part in ruta.split("/"):
        if part.startswith("{"):
            parameters.append(parameter(part[1:-1], "path", True, {"type": "string", "format": "uuid"}))
    if method in ("post", "patch"):
        parameters.append(
            parameter("Idempotency-Key", "header", True, {"type": "string", "minLength": 1, "maxLength": 256})
        )
    if method == "get" and ("{" not in ruta or ruta.startswith("/api/")):
        parameters.append(
            parameter("account_id", requerido=True, schema={"type": "string", "format": "uuid"})
        )
    if listado:
        parameters.extend(
            [
                parameter("limit", schema={"type": "integer", "minimum": 1, "maximum": 100, "default": 50}),
                parameter("cursor", schema={"type": "string", "maxLength": 2048}),
            ]
        )
    responses = {status: {"description": "Estado declarado; un pendiente no confirma negocio ni entrega"}}
    if response:
        responses[status]["content"] = {
            "application/json": {"schema": pagina(response) if listado else ref(response)}
        }
    for code in (401, 403, 404, 409, 422, 429, 503):
        responses[str(code)] = {
            "description": f"Error {code}",
            "content": {"application/json": {"schema": ref("ErrorEstandar")}},
        }
    result = {
        "operationId": method + "_" + ruta.replace("/", "_").replace("{", "").replace("}", ""),
        "x-implementation-status": "implemented" if (method, ruta) in IMPLEMENTADAS else "planned",
        "x-required-scope": scope,
        "security": [{"ServiceBearer": []}],
        "responses": responses,
    }
    if parameters:
        result["parameters"] = parameters
    if request:
        result["requestBody"] = {"required": True, "content": {"application/json": {"schema": ref(request)}}}
    if scope.startswith(("chat:", "followup:", "metrics:", "knowledge:")):
        result["security"].append({"OperatorSession": []})
        if method in ("post", "patch"):
            result.setdefault("parameters", []).append(parameter("X-CSRF-Token", "header", False))
            result["x-cookie-write-requires-csrf"] = True
    return result


CONVERSACION = [
    ("get", "/v1/conversaciones", "chat:read", None, "ResumenConversacion", "200", True),
    ("get", "/v1/conversaciones/{id}/mensajes", "chat:read", None, "MensajeListado", "200", True),
    (
        "post",
        "/v1/conversaciones/{id}/atencion",
        "chat:assign",
        "ComandoAtencion",
        "EstadoAtencion",
        "200",
        False,
    ),
    (
        "post",
        "/v1/conversaciones/{id}/mensajes",
        "chat:send",
        "SolicitudEnvio",
        "ResultadoEnvio",
        "202",
        False,
    ),
    ("post", "/v1/envios", "channel:send", "SolicitudEnvio", "ResultadoEnvio", "202", False),
    ("get", "/v1/envios/{id}", "channel:read", None, "ResultadoEnvio", "200", False),
    (
        "post",
        "/v1/publicaciones",
        "knowledge:publish",
        "SobrePublicacion",
        "ResultadoAplicacion",
        "200",
        False,
    ),
    ("post", "/v1/politicas", "policy:write", "SobrePolitica", "ResultadoAplicacion", "200", False),
    ("get", "/v1/cambios", "integration:read", None, "SobreIntegracion", "200", True),
    ("post", "/v1/seguimientos", "followup:write", "SeguimientoNuevo", "Seguimiento", "202", False),
    ("patch", "/v1/seguimientos/{id}", "followup:write", "SeguimientoCambio", "Seguimiento", "200", False),
    ("get", "/v1/seguimientos", "followup:read", None, "Seguimiento", "200", True),
    ("get", "/v1/metricas", "metrics:read", None, "Metricas", "200", False),
]
CRM = [
    ("post", "/observaciones", "crm:capture", "SobreObservacion", "ResultadoAplicacion", "200", False),
    ("get", "/observaciones/{event_id}", "crm:capture:read", None, "ResultadoAplicacion", "200", False),
    ("post", "/atribuciones", "crm:capture", "SobreAtribucion", "ResultadoAplicacion", "200", False),
    ("get", "/atribuciones/{event_id}", "crm:capture:read", None, "ResultadoAplicacion", "200", False),
    ("post", "/flujos", "crm:capture", "SobreFlujo", "ResultadoAplicacion", "200", False),
    ("get", "/flujos/{event_id}", "crm:capture:read", None, "ResultadoAplicacion", "200", False),
    ("post", "/recorridos", "crm:capture", "SobreRecorrido", "ResultadoAplicacion", "200", False),
    ("get", "/recorridos/{event_id}", "crm:capture:read", None, "ResultadoAplicacion", "200", False),
    ("post", "/identidades/resolver", "crm:identity", "ResolverIdentidad", "IdentidadResuelta", "200", False),
    ("get", "/registros", "crm:records:read", None, "RegistroCRM", "200", True),
    ("get", "/asistencias", "crm:attendance:read", None, "AsistenciaCRM", "200", True),
    ("post", "/operaciones", "crm:operations", "SolicitudOperacion", "ResultadoOperacion", "200", False),
    ("get", "/operaciones/{operation_id}", "crm:operations:read", None, "ResultadoOperacion", "200", False),
    ("get", "/publicaciones", "crm:knowledge:read", None, "Publicacion", "200", True),
    ("post", "/proyecciones", "crm:projection", "SobreIntegracion", "ResultadoAplicacion", "200", False),
]


def construir():
    definitions = schemas()
    for nombre, payload in (
        ("SobreObservacion", "CapturaCRM"),
        ("SobreAtribucion", "AtribucionCRM"),
        ("SobreFlujo", "FlujoCRM"),
        ("SobreRecorrido", "RecorridoCRM"),
        ("SobrePublicacion", "Publicacion"),
        ("SobrePolitica", "CambioPolitica"),
    ):
        definition = copy.deepcopy(definitions["SobreIntegracion"])
        definition["properties"]["payload"] = ref(payload)
        definition["title"] = nombre
        definitions[nombre] = definition
    paths = {}
    for row in CONVERSACION:
        method, ruta, *_ = row
        paths.setdefault(ruta, {})[method] = operation(*row)
    for row in CRM:
        method, suffix, *rest = row
        ruta = "/api/integraciones/conversacion/v1" + suffix
        paths.setdefault(ruta, {})[method] = operation(method, ruta, *rest)
    paths["/api/integraciones/conversacion/v1/atribuciones"]["post"]["description"] = (
        "Enlace (c:<código>) de campaña con el que escribió el interlocutor (PAR-06). El CRM resuelve "
        "campaña o variante y anota al interesado como lo hace el bot heredado; un código desconocido "
        "devuelve RECHAZADO (codigo_desconocido) y no se reintenta."
    )
    paths["/api/integraciones/conversacion/v1/flujos"]["post"]["description"] = (
        "Respuesta de un WhatsApp Flow (encuesta feedback_evento, seleccion_dias) con flow_token "
        "<nombreFlow>:<asistenteId> (PAR-04). El CRM solo la aplica si ese asistente es del teléfono "
        "del subject_ref; si no, RECHAZADO sin efecto y no se reintenta."
    )
    paths["/api/integraciones/conversacion/v1/recorridos"]["post"]["description"] = (
        "Sobre recorrido.cambio (spec 012). El bot informa en qué paso y estado va la conversación de "
        "una persona en una campaña; el CRM solo la proyecta (sin autoridad), deduplica por event_id y "
        "no cambia ningún dato de negocio. entity_version ordena los cambios de un mismo recorrido. "
        "RECHAZADO con campana_desconocida o evento_no_autorizado no se reintenta."
    )
    # Las lecturas de negocio requieren sujeto acreditado, no un contacto elegido libremente.
    for suffix in ("/registros", "/asistencias"):
        op = paths["/api/integraciones/conversacion/v1" + suffix]["get"]
        op["parameters"].extend(
            [
                parameter("vinculo_id", requerido=True, schema={"type": "string", "format": "uuid"}),
                parameter("conversation_id", requerido=True, schema={"type": "string", "format": "uuid"}),
                parameter("evento_id", schema={"type": "string", "format": "uuid"}),
            ]
        )
    # Periodo opcional; por defecto los últimos 30 días y máximo 366.
    paths["/v1/metricas"]["get"]["parameters"].extend(
        [
            parameter("desde", schema={"type": "string", "format": "date-time"}),
            parameter("hasta", schema={"type": "string", "format": "date-time"}),
        ]
    )
    paths["/v1/conversaciones/{id}/atencion"]["post"]["responses"]["202"] = {
        "description": "Toma pendiente hasta conciliar despacho en vuelo",
        "content": {"application/json": {"schema": ref("EstadoAtencion")}},
    }
    envios = paths["/v1/envios"]["post"]
    envios["parameters"].append(
        parameter("X-Modo-Envio", "header", False, {"type": "string", "enum": ["SOMBRA"]})
    )
    envios["responses"]["200"] = {
        "description": "Reintento con la misma Idempotency-Key y el mismo cuerpo: resultado guardado",
        "content": {"application/json": {"schema": ref("ResultadoEnvio")}},
    }
    envios["description"] = (
        "Cliente: CRM Java (credencial de servicio con channel:send y la cuenta en sus cuentas). "
        "Idempotency-Key debe ser request_id; misma clave y mismo cuerpo/modo devuelven 200 con el "
        "resultado guardado, otro cuerpo devuelve 409. subject_ref, authorization_ref, conversation_id "
        "y expected_revision son referencias estables derivadas por Java, no evidencia del canal: el "
        "servicio resuelve identidad y conversación por (account_id, interlocutor), usa su propia "
        "revisión y aplica la política común (fase NUEVO, baja, ventana 24 h para no plantillas, "
        "plantilla APROBADA, tope, pausa, valid_until). SERVICIO/TRAMITE (RESPUESTA, AGENDA, "
        "INSCRIPCION) se acreditan con una autorización local emitida para la credencial; CAMPANA "
        "exige autorización local CAMPANA vigente (si no: RECHAZADO sin_consentimiento_campana); "
        "MANUAL se rechaza con operador_no_responsable porque exige operador de la bandeja. Un rechazo "
        "de política se guarda como execution=RECHAZADO con reason. Con X-Modo-Envio: SOMBRA el envío "
        "se persiste con execution=RECHAZADO y reason=modo_sombra, jamás se despacha, y la auditoría "
        "registra la decisión que habría tomado la política. 202 no confirma entrega."
    )
    paths["/api/integraciones/conversacion/v1/operaciones"]["post"]["responses"]["202"] = {
        "description": "Petición guardada; negocio todavía pendiente",
        "content": {"application/json": {"schema": ref("ResultadoOperacion")}},
    }
    redes = yaml.safe_load(FRAGMENTO_REDES.read_text())
    paths.update(redes["paths"])
    definitions = {**redes["schemas"], **definitions}
    return {
        "openapi": "3.0.3",
        "info": {
            "title": "Diseño de integración RENASER v1",
            "version": "1.0.0",
            "description": (
                "Contrato tipado v1. Solo las rutas implemented están disponibles; "
                "las rutas planned todavía requieren implementación."
            ),
        },
        "paths": paths,
        "components": {
            "schemas": definitions,
            "securitySchemes": {
                "ServiceBearer": {"type": "http", "scheme": "bearer", "bearerFormat": "opaque"},
                "OperatorSession": {"type": "apiKey", "in": "cookie", "name": "renaser_session"},
            },
        },
    }


def main():
    design = construir()
    (RAIZ / "openapi-chatbot-integration.yaml").write_text(
        yaml.safe_dump(design, sort_keys=False, allow_unicode=True)
    )
    path = RAIZ / "openapi-crm.yaml"
    source = path.read_text()
    before, after = source.split("\ncomponents:", 1)
    inicio = "\n  # Integración del chatbot independiente v1 (contrato previsto)."
    fin = "  # Fin integración del chatbot independiente v1.\n"
    additions = inicio[1:] + "\n"
    for route in design["paths"]:
        if route.startswith("/api/"):
            pointer = route.replace("~", "~0").replace("/", "~1")
            additions += f"  {route}:\n    $ref: './openapi-chatbot-integration.yaml#/paths/{pointer}'\n"
    additions += fin
    if inicio in before and fin in before:
        # Reemplazo en el mismo sitio: regenerar no mueve el bloque ni toca lo de alrededor.
        antes, resto = before.split(inicio, 1)
        _, despues = resto.split(fin, 1)
        path.write_text(antes + "\n" + additions + despues + "\ncomponents:" + after)
    elif inicio in before:
        # Compatibilidad con la primera generación, que terminaba justo antes de components.
        original, resto = before.split(inicio, 1)
        bloque = yaml.safe_load(resto)
        esperadas = {ruta for ruta in design["paths"] if ruta.startswith("/api/")}
        if set(bloque or {}) != esperadas:
            raise RuntimeError("Bloque generado sin marcador final; revisar antes de reemplazarlo")
        path.write_text(original.rstrip() + "\n" + additions + "\ncomponents:" + after)
    else:
        path.write_text(before.rstrip() + "\n" + additions + "\ncomponents:" + after)
    print("Contrato de diseño generado; CRM anterior conservado y rutas nuevas previstas referenciadas")


if __name__ == "__main__":
    main()
