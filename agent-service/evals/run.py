"""Evaluación del clasificador con el grafo REAL (modelo de verdad).

    uv run python evals/run.py              # local: imprime aciertos y confusiones
    uv run python evals/run.py --langsmith  # además sube el dataset y registra el experimento

Necesita DEEPSEEK_API_KEY (o la del proveedor configurado). Con --langsmith,
también LANGSMITH_API_KEY y LANGSMITH_TRACING=true.
"""
from __future__ import annotations

import argparse
import asyncio
import json
import sys
from collections import Counter
from pathlib import Path

from langgraph.checkpoint.memory import InMemorySaver

from event_agent.agents.registry import armar_chatbot, modelo_disponible
from event_agent.settings import get_settings

CASOS = Path(__file__).with_name("intenciones.jsonl")
DATASET = "renaser-chatbot-intenciones"

CONTEXTO = {
    "asistente": {"id": "A1", "nombre": "María"},
    "evento": {"id": "E1", "slug": "demo", "nombre": "Evento Demo", "sede": "Sala de reuniones"},
    "dias": [
        {"id": "D1", "fecha": "2026-09-16", "inicio": "10:00", "fin": "12:00"},
        {"id": "D2", "fecha": "2026-09-17", "inicio": "10:00", "fin": "12:00"},
    ],
    "inscripcion": {"estado": "CONFIRMADO", "dias": ["D1"]},
}


def cargar_casos() -> list[dict]:
    return [json.loads(l) for l in CASOS.read_text().splitlines() if l.strip()]


async def correr_local(grafo, casos: list[dict]) -> None:
    aciertos, confusiones = 0, Counter()
    for i, caso in enumerate(casos):
        salida = await grafo.ainvoke(
            {"mensaje": caso["mensaje"], "contexto": CONTEXTO},
            config={"configurable": {"thread_id": f"eval-{i}"}, "run_name": "eval-chatbot", "tags": ["eval"]},
        )
        r = salida["resultado"]
        ok = r["intencion"] == caso["intencion"]
        aciertos += ok
        if not ok:
            confusiones[(caso["intencion"], r["intencion"])] += 1
        print(f"{'✓' if ok else '✗'} {caso['mensaje']!r:55} → {r['intencion']:22} (esperado {caso['intencion']}, conf {r['confianza']:.2f})")
    print(f"\nAciertos: {aciertos}/{len(casos)} = {aciertos / len(casos):.0%}")
    for (esperado, obtenido), n in confusiones.most_common():
        print(f"  {esperado} → {obtenido}: {n}")


async def correr_langsmith(grafo, casos: list[dict]) -> None:
    from langsmith import Client, aevaluate

    client = Client()
    if not client.has_dataset(dataset_name=DATASET):
        client.create_dataset(dataset_name=DATASET, description="Mensajes de WhatsApp → intención esperada")
        client.create_examples(
            dataset_name=DATASET,
            examples=[{"inputs": {"mensaje": c["mensaje"]}, "outputs": {"intencion": c["intencion"]}} for c in casos],
        )

    async def objetivo(inputs: dict) -> dict:
        salida = await grafo.ainvoke(
            {"mensaje": inputs["mensaje"], "contexto": CONTEXTO},
            config={"configurable": {"thread_id": f"eval-{hash(inputs['mensaje'])}"}},
        )
        return salida["resultado"]

    def intencion_correcta(outputs: dict, reference_outputs: dict) -> bool:
        return outputs["intencion"] == reference_outputs["intencion"]

    def handoff_coherente(outputs: dict) -> bool:
        return outputs["handoff"] == (outputs["intencion"] == "FUERA_DE_ALCANCE")

    resultados = await aevaluate(
        objetivo,
        data=DATASET,
        evaluators=[intencion_correcta, handoff_coherente],
        experiment_prefix=get_settings().agent_llm_model.replace(":", "-"),
        max_concurrency=2,
    )
    print("Experimento registrado en LangSmith:", getattr(resultados, "experiment_name", resultados))


async def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--langsmith", action="store_true")
    args = parser.parse_args()

    settings = get_settings()
    motivo = modelo_disponible(settings)
    if motivo:
        print(f"No se puede evaluar: {motivo}", file=sys.stderr)
        return 1
    grafo = armar_chatbot(settings, checkpointer=InMemorySaver())
    casos = cargar_casos()
    await correr_local(grafo, casos)
    if args.langsmith:
        await correr_langsmith(grafo, casos)
    return 0


if __name__ == "__main__":
    raise SystemExit(asyncio.run(main()))
