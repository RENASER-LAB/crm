"""Ofrecimiento de la landing (spec 026): vocabulario de los botones y la decisión de qué sale.

El CRM le pide al bot ofrecer los eventos que una persona dejó a medias (`POST /v1/interes`). El mensaje
lleva dos botones cuyo id trae la oferta: `INTERES_SI:<oferta>` e `INTERES_NO:<oferta>`; con varios
eventos, «Sí» abre una lista cuyas filas son `INTERES_EV:<oferta>:<n>`.

Este módulo es puro: sin base, sin reloj y sin red. La decisión recibe el estado de la persona en ese número y
devuelve qué hacer; aplicarla es del caso de uso (`interes_envio.py`).
"""

from dataclasses import dataclass
from datetime import datetime, timedelta
from uuid import UUID

TIPO, ENTIDAD, ORIGEN = "interes.respuesta", "interes_mensaje", "conversation-service"
SI, NO, EVENTO = "INTERES_SI", "INTERES_NO", "INTERES_EV"
PREFIJOS = (f"{SI}:", f"{NO}:", f"{EVENTO}:")
VENTANA = timedelta(hours=24)

PLANTILLA, MENSAJE, OMITIDO, SUPRIMIDO, RECHAZADO = (
    "PLANTILLA",
    "MENSAJE",
    "OMITIDO_YA_CONVERSA",
    "SUPRIMIDO",
    "RECHAZADO",
)


def payload_de(tipo: str, contenido: dict | None) -> str:
    """El id del botón o de la fila, o el payload del botón de plantilla, que tocó la persona; vacío si
    no tocó nada. Solo cuentan los toques: un texto que se parezca no es una respuesta."""
    contenido = contenido or {}
    if tipo == "interactive":
        interactivo = contenido.get("interactive") or {}
        return str((interactivo.get("button_reply") or interactivo.get("list_reply") or {}).get("id") or "")
    if tipo == "button":
        return str((contenido.get("button") or {}).get("payload") or "")
    return ""


def leer(payload: str) -> tuple[str, str, int | None] | None:
    """`(acción, oferta_id, posición)`; la posición solo viene con una fila de lista. None si no es
    nuestro."""
    partes = payload.split(":")
    try:
        if partes[0] in (SI, NO) and len(partes) == 2:
            return partes[0], str(UUID(partes[1])), None
        if partes[0] == EVENTO and len(partes) == 3 and partes[2].isdigit():
            return partes[0], str(UUID(partes[1])), int(partes[2])
    except ValueError:
        return None
    return None


def primer_nombre(nombre: str) -> str:
    partes = (nombre or "").split()
    return partes[0] if partes else ""


@dataclass(frozen=True)
class Estado:
    """Lo que la decisión necesita saber de la persona en ese número."""

    suprimida: bool
    numero_activo: bool
    ultima_entrada: datetime | None
    atencion: str | None  # None: nunca hubo conversación
    recorrido_abierto: bool
    celular_hasta: datetime | None


@dataclass(frozen=True)
class Decision:
    resultado: str
    motivo: str | None = None


def decidir(estado: Estado, ahora: datetime) -> Decision:
    if estado.suprimida:
        return Decision(SUPRIMIDO, "baja")
    if not estado.numero_activo:
        return Decision(RECHAZADO, "numero_no_activo")
    if estado.ultima_entrada is None or estado.ultima_entrada + VENTANA <= ahora:
        return Decision(PLANTILLA)
    # Dentro de la ventana no hay plantilla. Si el bot la atiende, el mismo ofrecimiento va como mensaje
    # normal;
    # con un recorrido, una persona del equipo o la pausa por celular, ya está en contacto.
    pausada = estado.celular_hasta is not None and estado.celular_hasta > ahora
    if estado.atencion != "AUTOMATICA" or estado.recorrido_abierto or pausada:
        return Decision(OMITIDO)
    return Decision(MENSAJE)


def reintentable(resultado: str | None, motivo: str | None) -> bool:
    """Un rechazo del calendario de contacto no es definitivo: el CRM vuelve a pedirlo y se evalúa de
    nuevo."""
    return resultado == RECHAZADO and str(motivo or "").startswith("calendario_")
