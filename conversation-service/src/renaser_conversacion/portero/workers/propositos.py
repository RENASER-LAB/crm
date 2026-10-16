"""Estrategias del propósito de una cuenta (spec 016): qué hace el portero con un mensaje directo que
ninguna regla atendió.

El `ResolutorDeFlujo` (`portero/dominio/proposito.py`) decide el TIPO; aquí vive la acción de cada tipo. Es
el mismo patrón de registro que los disparadores y acciones de la 014: agregar un tipo es agregar una clase
y registrarla; el procesador no cambia. **Falla seguro**: un tipo sin estrategia registrada se atiende como
`NINGUNO` (el bot no se llama).

- `NINGUNO`: no llama al bot. El mensaje ya está guardado en `portero_evento`; aquí queda además en el
Registro con el porqué.
- `EVENTO`: lo entrega al bot con la campaña de la cuenta; el bot usa los recorridos de la spec 012 de esa
campaña.
- `SOLO_ENLACE`: un texto fijo con el botón a WhatsApp, a lo más una vez cada 24 h por persona. Sin IA.
- `GENERICO`: lo entrega al bot con la guía y las preguntas de la cuenta; el bot elige, no redacta.
- `HUMANO`: lo entrega al bot solo para dejarlo en la Bandeja y pasar la conversación a una persona.
"""

from __future__ import annotations

import logging
from datetime import timedelta
from typing import TYPE_CHECKING, Any, Protocol
from uuid import NAMESPACE_URL, uuid5

from renaser_conversacion.portero.canales.puerto import EventoEntrante
from renaser_conversacion.portero.dominio import proposito
from renaser_conversacion.portero.dominio.proposito import Flujo
from renaser_conversacion.portero.dominio.tipos import Efecto

if TYPE_CHECKING:
    from renaser_conversacion.portero.workers.eventos import Procesador

log = logging.getLogger(__name__)

TEXTO_SOLO_ENLACE = (
    "¡Hola! 👋 Gracias por escribirnos. Para atenderte mejor, sigue la conversación por WhatsApp."
)
BOTON_SOLO_ENLACE = "Seguir por WhatsApp"
MOTIVO_SOLO_ENLACE = "Se le mandó el enlace a WhatsApp: esta cuenta solo pasa a las personas a WhatsApp."
MOTIVO_SOLO_ENLACE_REPETIDO = "Ya se le mandó el enlace a WhatsApp hace menos de 24 horas: no se repite."
MOTIVO_SIN_ENLACE = "No se pudo armar el enlace a WhatsApp (falta el número o el código): no se contestó."
MOTIVO_HUMANO = "Esta cuenta pasa los mensajes a una persona del equipo."
ESPERA_SOLO_ENLACE = timedelta(hours=24)


def regla_id_de_cuenta(cuenta_id: Any) -> str:
    """Un `regla_id` estable por cuenta para el enlace fijo: el contrato del bot lo exige y no es una
    regla."""
    return str(uuid5(NAMESPACE_URL, f"proposito:{cuenta_id}"))


class Estrategia(Protocol):
    tipo: str

    def ejecutar(
        self,
        p: Procesador,
        conn,
        cuenta: dict,
        ev: EventoEntrante,
        payload: dict,
        flujo: Flujo,
        tipo_evento: str,
    ) -> None: ...


class RegistroEstrategias:
    def __init__(self) -> None:
        self._por_tipo: dict[str, Estrategia] = {}

    def registrar(self, estrategia: Estrategia) -> Estrategia:
        self._por_tipo[estrategia.tipo] = estrategia
        return estrategia

    def obtener(self, tipo: str) -> Estrategia:
        """La del tipo; si no hay (un tipo nuevo que esta versión no conoce), la de `NINGUNO`."""
        return self._por_tipo.get(tipo) or self._por_tipo[proposito.NINGUNO]

    def tipos(self) -> frozenset[str]:
        return frozenset(self._por_tipo)


ESTRATEGIAS = RegistroEstrategias()


class _Ninguno:
    tipo = proposito.NINGUNO

    def ejecutar(self, p, conn, cuenta, ev, payload, flujo, tipo_evento) -> None:
        p.interaccion_de_mensaje(
            conn, cuenta, ev, tipo_evento, flujo.motivo or proposito.SIN_PROPOSITO, resultado="IGNORADO"
        )


class _Evento:
    tipo = proposito.EVENTO

    def ejecutar(self, p, conn, cuenta, ev, payload, flujo, tipo_evento) -> None:
        p.al_bot(ev, payload, campana_codigo=flujo.campana)


class _Generico:
    """La cuenta responde solo con su guía y sus preguntas frecuentes: se las entrega al bot junto con el
    mensaje.

    El bot no redacta (`dominio/generico.py`): elige entre ellas o, si no hay respuesta, pasa a una
    persona."""

    tipo = proposito.GENERICO

    def ejecutar(self, p, conn, cuenta, ev, payload, flujo, tipo_evento) -> None:
        p.al_bot(
            ev,
            payload,
            proposito={
                "tipo": proposito.GENERICO,
                "guia": (flujo.guia or "")[:1000],
                "preguntas": [{"pregunta": q, "respuesta": r} for q, r in flujo.preguntas[:20]],
            },
        )


class _Humano:
    tipo = proposito.HUMANO

    def ejecutar(self, p, conn, cuenta, ev, payload, flujo, tipo_evento) -> None:
        p.interaccion_de_mensaje(conn, cuenta, ev, tipo_evento, MOTIVO_HUMANO, resultado="DERIVADO")
        p.al_bot(ev, payload, derivar=True, campana_codigo=flujo.campana)


class _SoloEnlace:
    tipo = proposito.SOLO_ENLACE

    def ejecutar(self, p, conn, cuenta, ev, payload, flujo, tipo_evento) -> None:
        ahora = p.reloj()
        ya = conn.execute(
            """SELECT 1 FROM portero_interaccion WHERE cuenta_id=%s AND persona_externa=%s
            AND regla_id IS NULL AND motivo=%s AND pierna_privada IN ('PENDIENTE','ENVIADA','INCIERTA')
            AND creado_en > %s LIMIT 1""",
            (cuenta["id"], ev.persona.id_externo, MOTIVO_SOLO_ENLACE, ahora - ESPERA_SOLO_ENLACE),
        ).fetchone()
        if ya:
            p.interaccion_de_mensaje(
                conn, cuenta, ev, tipo_evento, MOTIVO_SOLO_ENLACE_REPETIDO, resultado="IGNORADO"
            )
            return
        enlace = p.enlace_whatsapp(conn, cuenta, ev, flujo.campana)
        if not enlace:
            p.interaccion_de_mensaje(conn, cuenta, ev, tipo_evento, MOTIVO_SIN_ENLACE, resultado="IGNORADO")
            return
        cuenta_p = proposito.cuenta_de_fila(cuenta)
        efecto = Efecto(
            "DM",
            f"{ev.evento_id}:solo-enlace",
            {
                "texto": (cuenta_p.texto or TEXTO_SOLO_ENLACE).strip(),
                "vinculo": True,
                "boton": (cuenta_p.boton or BOTON_SOLO_ENLACE).strip()[:20],
            },
        )
        p.interaccion_de_mensaje(
            conn,
            cuenta,
            ev,
            tipo_evento,
            MOTIVO_SOLO_ENLACE,
            resultado="COINCIDIO",
            pierna_privada="PENDIENTE",
            campana=flujo.campana,
        )
        p.enviar_dm(
            conn,
            cuenta,
            ev,
            efecto,
            regla_id=regla_id_de_cuenta(cuenta["id"]),
            campana=flujo.campana,
            enlace=enlace,
        )


ESTRATEGIAS.registrar(_Ninguno())
ESTRATEGIAS.registrar(_Evento())
ESTRATEGIAS.registrar(_Generico())
ESTRATEGIAS.registrar(_Humano())
ESTRATEGIAS.registrar(_SoloEnlace())
