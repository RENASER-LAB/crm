"""Dobles de prueba: el grafo corre sin red, sin clave y sin disco."""
from __future__ import annotations

from datetime import date

import re
from collections.abc import Sequence
from typing import Any

import pytest
from langchain_core.messages import BaseMessage

from event_agent.agents.chatbot import ChatbotDeps, build_chatbot_graph
from event_agent.agents.chatbot.classifier import Clasificacion
from event_agent.agents.chatbot.nodes import ChatbotConfig
from event_agent.knowledge import Nota
from event_agent.schemas import Contexto, Intencion

HOY = date(2026, 9, 15)

CONTEXTO_DEMO: dict[str, Any] = {
    "asistente": {"id": "A1", "nombre": "María"},
    "evento": {"id": "E1", "slug": "demo", "nombre": "Evento Demo", "sede": "Sala de reuniones"},
    "dias": [
        {"id": "D1", "fecha": "2026-09-16", "inicio": "10:00", "fin": "12:00"},
        {"id": "D2", "fecha": "2026-09-17", "inicio": "10:00", "fin": "12:00"},
    ],
    "inscripcion": {"estado": "CONFIRMADO", "dias": ["D1"]},
}


class ClasificadorFalso:
    """Reglas por palabra clave. Registra las llamadas para inspeccionarlas."""

    REGLAS = [
        (r"restaurante|hotel|clima|chiste", Intencion.FUERA_DE_ALCANCE),
        (r"^\s*(hola|buenas( tardes| noches)?|gracias)\W*$", Intencion.SALUDO),
        (r"no (voy a )?pod(r|e)|cancel", Intencion.CANCELAR_ASISTENCIA),
        (r"confirmo|s[ií] voy|ah[ií] estar", Intencion.CONFIRMAR_ASISTENCIA),
        (r"d[oó]nde|direcci[oó]n|sede", Intencion.CONSULTAR_UBICACION),
        (r"hora|cu[aá]ndo|horario", Intencion.CONSULTAR_HORARIO),
        (r"\bqr\b|entrada|c[oó]digo", Intencion.REENVIAR_QR),
        (r"\bbaja\b|\bstop\b", Intencion.SOLICITAR_BAJA),
        (r"genial|malo|estuvo", Intencion.DAR_FEEDBACK),
        (r"jueves|d[ií]as", Intencion.ELEGIR_DIAS),
    ]

    def __init__(self, confianza: float = 0.95, falla: Exception | None = None, forzar: Clasificacion | None = None):
        self.confianza, self.falla, self.forzar = confianza, falla, forzar
        self.llamadas: list[tuple[str, int]] = []

    async def clasificar(self, mensaje: str, contexto: Contexto, historial: Sequence[BaseMessage]) -> Clasificacion:
        self.llamadas.append((mensaje, len(historial)))
        if self.falla:
            raise self.falla
        if self.forzar:
            return self.forzar
        for patron, intencion in self.REGLAS:
            if re.search(patron, mensaje, re.IGNORECASE):
                dias = ["D2"] if intencion is Intencion.ELEGIR_DIAS and "jueves" in mensaje.lower() else []
                return Clasificacion(intencion=intencion, confianza=self.confianza, dias_elegidos=dias, motivo="regla")
        return Clasificacion(intencion=Intencion.FUERA_DE_ALCANCE, confianza=0.9, motivo="sin regla")


class VaultEnMemoria:
    def __init__(self, notas: dict[tuple[str, Intencion], list[str]] | None = None):
        self._notas = notas or {}
        self.escritos: dict[str, str] = {}

    def notas(self, slug: str, intencion: Intencion) -> list[Nota]:
        return [Nota("t", intencion.value, t, "mem") for t in self._notas.get((slug, intencion), [])]

    def evento(self, slug: str) -> dict | None:
        return None

    def escribir_resumen(self, slug: str, nombre_archivo: str, contenido: str) -> str:
        ruta = f"vault/resumenes/{slug}/{nombre_archivo}"
        self.escritos[ruta] = contenido
        return ruta


@pytest.fixture
def vault() -> VaultEnMemoria:
    return VaultEnMemoria({
        ("demo", Intencion.CONSULTAR_HORARIO): ["Las puertas abren 30 minutos antes."],
        ("demo", Intencion.CONSULTAR_UBICACION): ["Entrada por la puerta principal; el escáner está a la derecha."],
    })


@pytest.fixture
def clasificador() -> ClasificadorFalso:
    return ClasificadorFalso()


def grafo_con(clasificador, vault, **config):
    from langgraph.checkpoint.memory import InMemorySaver

    # «Hoy» fijo antes de los días de CONTEXTO_DEMO: si no, las pruebas caducan con el calendario.
    deps = ChatbotDeps(clasificador=clasificador, conocimiento=vault, config=ChatbotConfig(**config),
                       hoy=lambda: HOY)
    return build_chatbot_graph(deps, checkpointer=InMemorySaver())


@pytest.fixture
def grafo(clasificador, vault):
    return grafo_con(clasificador, vault)


async def invocar(grafo, mensaje: str, thread_id: str = "evento-E1-asistente-A1", contexto: dict | None = None) -> dict:
    salida = await grafo.ainvoke(
        {"mensaje": mensaje, "contexto": contexto or CONTEXTO_DEMO},
        config={"configurable": {"thread_id": thread_id}},
    )
    return salida["resultado"]
