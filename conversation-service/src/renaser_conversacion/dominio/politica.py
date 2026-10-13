from datetime import datetime, timedelta

from pydantic import TypeAdapter, ValidationError

from renaser_conversacion.dominio.contratos import Contenido

ADAPTADOR_CONTENIDO = TypeAdapter(Contenido)


def rechazar(contexto: dict, ahora: datetime) -> str | None:
    if contexto["fase"] != "NUEVO":
        return "otro_dueno"
    if contexto["bot_pausado"] and contexto["origen"] == "RESPUESTA":
        return "cuenta_pausada"
    if contexto["suprimido"]:
        return "baja"
    if contexto["revision"] != contexto["expected_revision"]:
        return "revision_obsoleta"
    if contexto["valid_until"] <= ahora:
        return "solicitud_caducada"
    atencion = contexto["atencion"]
    if contexto["origen"] == "MANUAL":
        if (
            atencion != "TOMADA"
            or not contexto.get("operador_envio")
            or contexto.get("operador_envio") != contexto.get("operador_id")
        ):
            return "operador_no_responsable"
    elif atencion != "AUTOMATICA" and not (
        atencion == "PENDIENTE_HUMANO" and contexto["derivacion"] and contexto["origen"] == "RESPUESTA"
    ):
        return "atencion_humana"
    if contexto["envios_hora"] >= contexto["limite"]:
        return "tope"
    finalidades = {
        "RESPUESTA": "SERVICIO",
        "MANUAL": "SERVICIO",
        "AGENDA": "TRAMITE",
        "INSCRIPCION": "TRAMITE",
        "CAMPANA": "CAMPANA",
    }
    if contexto["origen"] not in finalidades:
        return "proposito_no_habilitado"
    aut, referencia = contexto.get("autorizacion_local"), contexto.get("autorizacion_ref")
    if not aut or not referencia:
        return "sin_autorizacion"
    if str(aut["id"]) != str(referencia.get("id")) or aut["revision"] != referencia.get("revision"):
        return "autorizacion_obsoleta"
    if any(str(aut[k]) != str(contexto[k]) for k in ("ambito", "cuenta_id", "interlocutor")):
        return "autorizacion_ajena"
    if aut["estado"] != "VIGENTE":
        return "autorizacion_revocada"
    if aut["valid_until"] <= ahora:
        return "autorizacion_caducada"
    if aut["finalidad"] != finalidades[contexto["origen"]]:
        return "finalidad_no_autorizada"
    if not aut["evidencia"]:
        return "sin_evidencia"
    if aut["finalidad"] != "SERVICIO" and not all(
        aut["evidencia"].get(k) for k in ("texto", "version", "origen")
    ):
        return "sin_evidencia"
    contenido = contexto["contenido"]
    try:
        ADAPTADOR_CONTENIDO.validate_python(contenido)
    except ValidationError:
        return "contenido_invalido"
    ventana_abierta = (
        contexto["ultima_entrada"] is not None and contexto["ultima_entrada"] + timedelta(hours=24) > ahora
    )
    if contenido["type"] == "template":
        plantilla = contexto.get("plantilla_local")
        if not plantilla or plantilla["estado"] != "APROBADA" or plantilla["valid_until"] <= ahora:
            return "plantilla_no_aprobada"
        if plantilla["finalidad"] != aut["finalidad"]:
            return "finalidad_plantilla_invalida"
        if set(contenido.get("variables", {})) != set(plantilla["variables"]):
            return "variables_plantilla_invalidas"
    elif not ventana_abierta:
        return "ventana_cerrada"
    # Una campaña necesita plantilla y consentimiento de campaña incluso dentro de la ventana.
    if contexto["origen"] == "CAMPANA" and contenido["type"] != "template":
        return "campana_requiere_plantilla"
    return None
