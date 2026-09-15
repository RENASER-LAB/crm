from datetime import date

import pytest

from event_agent.agents.feedback import FeedbackDeps, build_feedback_graph
from event_agent.agents.feedback.analyst import AnalisisFeedback, TemaDetectado
from event_agent.schemas import FeedbackResult, Sentimiento
from tests.conftest import VaultEnMemoria

pytestmark = pytest.mark.anyio


@pytest.fixture
def anyio_backend():
    return "asyncio"


class FechaFija(date):
    @classmethod
    def today(cls):
        return cls(2026, 9, 16)


class AnalizadorFalso:
    def __init__(self, falla=False):
        self.falla = falla

    async def analizar(self, estadisticas, respuestas):
        if self.falla:
            raise TimeoutError()
        return AnalisisFeedback(
            temas=[TemaDetectado(nombre="sonido", menciones=2, sentimiento=Sentimiento.NEGATIVO)],
            resumen="En general gustó, pero el sonido falló.",
        )


RESPUESTAS = [
    {"asistente_id": "A1", "calificacion": 5, "bien": "todo", "mejorar": "el sonido"},
    {"asistente_id": "A2", "calificacion": 4, "bien": "la charla", "mejorar": "sonido bajo"},
]


async def test_escribe_nota_con_frontmatter_y_tabla():
    vault = VaultEnMemoria()
    grafo = build_feedback_graph(FeedbackDeps(AnalizadorFalso(), vault, hoy=FechaFija))
    salida = await grafo.ainvoke({"evento_slug": "demo", "respuestas": RESPUESTAS})
    FeedbackResult.model_validate(salida)
    assert salida["escrito_en"] == "vault/resumenes/demo/2026-09-16.md"
    md = vault.escritos[salida["escrito_en"]]
    assert md.startswith("---\nevento: demo\nfecha: 2026-09-16\nrespuestas: 2\npromedio: 4.5\n---")
    assert "| sonido | 2 | NEGATIVO |" in md and "gustó" in md
    assert salida["temas"] == [{"nombre": "sonido", "menciones": 2, "sentimiento": "NEGATIVO"}]


async def test_si_el_modelo_falla_la_nota_se_escribe_igual():
    vault = VaultEnMemoria()
    grafo = build_feedback_graph(FeedbackDeps(AnalizadorFalso(falla=True), vault, hoy=FechaFija))
    salida = await grafo.ainvoke({"evento_slug": "demo", "respuestas": RESPUESTAS})
    assert salida["temas"] == [] and "Sin análisis automático" in salida["resumen_md"]
    assert salida["escrito_en"] in vault.escritos


async def test_sin_respuestas_no_llama_al_modelo():
    grafo = build_feedback_graph(FeedbackDeps(AnalizadorFalso(falla=True), VaultEnMemoria(), hoy=FechaFija))
    salida = await grafo.ainvoke({"evento_slug": "demo", "respuestas": []})
    assert "respuestas: 0\npromedio: null" in salida["resumen_md"]
