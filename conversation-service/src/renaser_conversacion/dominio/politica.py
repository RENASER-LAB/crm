import re
import unicodedata
from datetime import datetime, timedelta

from pydantic import TypeAdapter, ValidationError

from renaser_conversacion.dominio import calendario
from renaser_conversacion.dominio.contratos import Contenido

ADAPTADOR_CONTENIDO = TypeAdapter(Contenido)


# Pedidos de baja escritos con naturalidad. Se compara el mensaje entero (sin tildes, signos ni
# emojis): «no me escribieron mi QR» o «quiero cancelar mi inscripción» no son una baja.
FRASES_BAJA = frozenset(
    """baja|stop|alto|unsubscribe|darme de baja|dame de baja|denme de baja|quiero darme de baja|
    no me escriban|no me escriban mas|no me escribas|no me escribas mas|no me vuelvan a escribir|
    dejen de escribirme|deja de escribirme|dejen de enviarme mensajes|no quiero recibir mensajes|
    no quiero mas mensajes|no me envien mas mensajes|no me manden mas mensajes|no molestar|
    no me molesten|borren mi numero|borrar mi numero|eliminen mi numero|eliminar mi numero""".replace(
        "\n", ""
    ).split("|")
)


# La confirmación de la baja (spec 046): el único mensaje que sale a quien está suprimido. Va con su propio
# origen para que la política lo distinga de cualquier otra respuesta, y solo con este texto exacto.
ORIGEN_BAJA = "BAJA"
CONFIRMACION_BAJA = "Listo ✅ No te volveremos a escribir."


def es_confirmacion_de_baja(contexto: dict) -> bool:
    contenido = contexto.get("contenido") or {}
    return (
        contexto["origen"] == ORIGEN_BAJA
        and contenido.get("type") == "text"
        and contenido.get("body") == CONFIRMACION_BAJA
    )


def es_baja(texto: str) -> bool:
    plano = unicodedata.normalize("NFKD", texto or "").encode("ascii", "ignore").decode().lower()
    plano = " ".join(re.sub(r"[^a-z ]", " ", plano).split())
    plano = re.sub(r"^(?:hola |buenas |por favor |porfa )+|(?: por favor| porfa| gracias)+$", "", plano)
    return " ".join(plano.split()) in {" ".join(f.split()) for f in FRASES_BAJA}


def es_baja_de_lista(tipo: str, contenido: dict | None) -> bool:
    """«🔕 Dejar de recibir» de la lista de postulantes (spec 014): la misma baja que escribir BAJA."""
    if tipo != "interactive":
        return False
    interactivo = (contenido or {}).get("interactive") or {}
    respuesta = interactivo.get("list_reply") or interactivo.get("button_reply") or {}
    return respuesta.get("id") == "postulante:baja"


def decision_calendario(contexto: dict, ahora: datetime) -> calendario.Decision | None:
    """Decisión del calendario de contacto para un envío proactivo, o None si no aplica (no es proactivo
    o el contexto no trae `calendario`). El contexto aporta `calendario` (Configuracion), `conteos`
    (Conteos de la persona) y, opcional, `transaccional_pendiente`."""
    clase = calendario.clase(contexto["origen"])
    if clase is None or contexto.get("calendario") is None:
        return None
    return calendario.decidir(
        contexto["calendario"],
        contexto.get("conteos") or calendario.Conteos(),
        ahora,
        clase,
        bool(contexto.get("transaccional_pendiente")),
    )


def ventana_privada_abierta(contexto_envio: dict | None, ahora: datetime) -> bool:
    """Redes (spec 014): la respuesta privada a un comentario vale 7 días desde el comentario, una sola vez.
    Pasada esa ventana, solo se escribe si la persona contesta (se abren 24 h como en cualquier canal)."""
    if not contexto_envio or contexto_envio.get("ventana") != "PRIVADA_7D":
        return False
    try:
        comentario_en = datetime.fromisoformat(contexto_envio["comentario_en"])
    except (KeyError, TypeError, ValueError):
        return False
    return comentario_en.tzinfo is not None and comentario_en + timedelta(days=7) > ahora


def rechazar(contexto: dict, ahora: datetime) -> str | None:
    if contexto["fase"] != "NUEVO":
        return "otro_dueno"
    # Varios números (spec 025): solo un número ACTIVO envía; pausado, por conectar o desconectado no.
    if contexto.get("estado_cuenta", "ACTIVO") != "ACTIVO":
        return "numero_no_activo"
    if contexto["bot_pausado"] and contexto["origen"] in ("RESPUESTA", "SEGUIMIENTO", "FLUJO", ORIGEN_BAJA):
        return "cuenta_pausada"
    if contexto["suprimido"] and not es_confirmacion_de_baja(contexto):
        return "baja"
    # Calendario de contacto (spec 012): tras la baja y antes de las reglas por envío.
    decision = decision_calendario(contexto, ahora)
    if decision is not None and not decision.permitido:
        return decision.motivo
    # Un aviso de EX no depende del contexto de la conversación: que el postulante escriba antes de
    # que salga no lo anula.
    if (
        contexto["origen"] not in ("POSTULACION", ORIGEN_BAJA)
        and contexto["revision"] != contexto["expected_revision"]
    ):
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
    elif (
        atencion != "AUTOMATICA"
        and contexto["origen"] != ORIGEN_BAJA
        and not (
            atencion == "PENDIENTE_HUMANO" and contexto["derivacion"] and contexto["origen"] == "RESPUESTA"
        )
    ):
        return "atencion_humana"
    if contexto["envios_hora"] >= contexto["limite"]:
        return "tope"
    finalidades = {
        "RESPUESTA": "SERVICIO",
        ORIGEN_BAJA: "SERVICIO",
        "MANUAL": "SERVICIO",
        "AGENDA": "TRAMITE",
        "INSCRIPCION": "TRAMITE",
        "CAMPANA": "CAMPANA",
        # Avisos «te toca» de EX (spec 007). No es un origen de POST /v1/envios.
        "POSTULACION": "POSTULACION",
        # Spec 042: la alerta al equipo es un aviso interno, no marketing: sin horario de contacto.
        "EQUIPO": "TRAMITE",
    }
    if contexto["origen"] in ("SEGUIMIENTO", "FLUJO"):
        # Spec 036 y 039: dentro de las 24 h el texto es un servicio a quien ya escribió; la plantilla
        # (fuera de la ventana) es de campaña y necesita el permiso de campaña.
        tipo = (contexto.get("contenido") or {}).get("type")
        finalidades[contexto["origen"]] = "CAMPANA" if tipo == "template" else "SERVICIO"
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
    if not ventana_abierta:
        ventana_abierta = ventana_privada_abierta(contexto.get("contexto"), ahora)
    if contenido["type"] == "template":
        plantilla = contexto.get("plantilla_local")
        if not plantilla or plantilla["estado"] != "APROBADA" or plantilla["valid_until"] <= ahora:
            return "plantilla_no_aprobada"
        # Desde el chat (MANUAL, autorización de servicio) vale también una plantilla de utilidad (TRAMITE):
        # es lo que WhatsApp permite para retomar una conversación. Una de campaña (marketing), nunca.
        de_utilidad_en_el_chat = (
            contexto["origen"] == "MANUAL"
            and aut["finalidad"] == "SERVICIO"
            and plantilla["finalidad"] == "TRAMITE"
        )
        if plantilla["finalidad"] != aut["finalidad"] and not de_utilidad_en_el_chat:
            return "finalidad_plantilla_invalida"
        if set(contenido.get("variables", {})) != set(plantilla["variables"]):
            return "variables_plantilla_invalidas"
    elif not ventana_abierta:
        return "ventana_cerrada"
    # Una campaña necesita plantilla y consentimiento de campaña incluso dentro de la ventana.
    if contexto["origen"] == "CAMPANA" and contenido["type"] != "template":
        return "campana_requiere_plantilla"
    return None
