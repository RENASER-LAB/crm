"""El modelo del coach (spec 043, R24): el servicio de modelos por HTTP y un falso en proceso.

Mismo contrato de motivos cerrados que `agente_modelo`: pase lo que pase, la respuesta es `disponible=false`
con un motivo y el ciclo queda calificado solo con reglas. Aquí no hay clave de pago ni se lee ninguna: el
servicio piensa con su sesión de suscripción, y sin ella responde `sin_sesion`. Sin texto de mensajes en los
registros.
"""

import logging
from dataclasses import dataclass, field

import httpx

from renaser_conversacion.dominio.conversacion_limpia import ConversacionLimpia
from renaser_conversacion.dominio.rubrica import CRITERIOS_JUEZ, Evidencia, JuezFalso, Turno

logger = logging.getLogger("renaser.coach")
RUTA = "/agent/coach/calificar"
PROVEEDORES = frozenset({"SUSCRIPCION", "CLAVE_API", "FALSO"})  # los del contrato del agent-service


@dataclass(frozen=True)
class RespuestaCoach:
    disponible: bool = True
    motivo: str | None = None
    proveedor: str = "FALSO"
    criterios: dict[str, int] = field(default_factory=dict)
    momento_clave: str | None = None
    mejoras: tuple[str, ...] = ()


def no_disponible(motivo: str) -> RespuestaCoach:
    return RespuestaCoach(disponible=False, motivo=motivo, proveedor="REGLAS")


def _desde_json(datos: dict) -> RespuestaCoach:
    if datos.get("disponible") is not True:
        return no_disponible(str(datos.get("motivo") or "no_disponible")[:60])
    criterios = datos.get("criterios")
    proveedor = datos.get("proveedor")
    if not isinstance(criterios, dict) or proveedor not in PROVEEDORES:
        return no_disponible("salida_invalida")
    return RespuestaCoach(
        proveedor=proveedor,
        criterios={k: v for k, v in criterios.items() if k in CRITERIOS_JUEZ and v in (0, 1, 2)},
        momento_clave=datos.get("momento_clave") if isinstance(datos.get("momento_clave"), str) else None,
        mejoras=tuple(m for m in datos.get("mejoras") or [] if isinstance(m, str)),
    )


class ClienteCoach:
    def __init__(self, url: str, token: str, timeout_s: float, http: httpx.Client | None = None):
        self.url, self.token, self.timeout_s = url.rstrip("/"), token, timeout_s
        self.http = http or httpx.Client()

    def calificar(self, limpia: ConversacionLimpia) -> RespuestaCoach:
        cuerpo = {"turnos": [{"rol": t.rol, "texto": t.texto} for t in limpia.turnos]}
        try:
            r = self.http.post(
                self.url + RUTA, json=cuerpo, headers={"X-Agente-Token": self.token}, timeout=self.timeout_s
            )
        except httpx.TimeoutException:
            return no_disponible("timeout")
        except httpx.HTTPError:
            return no_disponible("error")
        if r.status_code != 200:
            logger.warning("coach: el servicio respondió %s", r.status_code)
            return no_disponible("error")
        try:
            return _desde_json(r.json())
        except ValueError:
            return no_disponible("salida_invalida")


class CoachFalso:
    """Modelo en proceso (`CONVERSATION_COACH_MODO=falso`): sin red ni costo. Reutiliza el juez falso de la
    rúbrica; `respuesta` fija lo que contesta (por ejemplo, un modelo no disponible)."""

    CRITERIOS = CRITERIOS_JUEZ

    def __init__(self, puntajes: dict[str, int] | None = None, respuesta: RespuestaCoach | None = None):
        self.juez, self.respuesta, self.llamadas = JuezFalso(puntajes), respuesta, 0
        self.recibidas: list[ConversacionLimpia] = []

    def calificar(self, limpia: ConversacionLimpia) -> RespuestaCoach:
        self.llamadas += 1
        self.recibidas.append(limpia)
        if self.respuesta is not None:
            return self.respuesta
        evidencia = Evidencia(turnos=[Turno(mensaje=t.texto) for t in limpia.turnos])
        criterios = {
            k: c.puntaje for k, c in self.juez.calificar({}, evidencia).items() if c.puntaje is not None
        }
        return RespuestaCoach(criterios=criterios, mejoras=("Ofrece el siguiente paso con un botón.",))


def modelo_coach(settings):
    """El modelo según el modo; `None` si está apagado."""
    if settings.coach_modo == "real":
        return ClienteCoach(
            settings.agente_url, settings.agente_token.get_secret_value(), settings.agente_timeout_s
        )
    if settings.coach_modo == "falso":
        return CoachFalso({k: 2 for k in CRITERIOS_JUEZ})
    return None
