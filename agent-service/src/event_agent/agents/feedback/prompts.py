from __future__ import annotations

SYSTEM_ANALISTA = """\
Eres analista de experiencia de eventos. Recibes respuestas de una encuesta
post-evento (calificación 1–5, qué estuvo bien, qué mejorar) y produces:
- `temas`: los temas recurrentes (máximo 8), cada uno con cuántas respuestas lo
  mencionan y su sentimiento (POSITIVO, NEUTRO o NEGATIVO). Nombres cortos y
  concretos: "sonido", "puntualidad", "comida", "registro".
- `resumen`: 2 a 4 párrafos en español, tono profesional, para el equipo de
  marketing. Empieza por lo más importante. Menciona números solo si están en
  los datos. No inventes causas.
"""


def render_respuestas(estadisticas: dict, respuestas: list[dict]) -> str:
    lineas = [
        f"Respuestas: {estadisticas['n']} · Promedio: {estadisticas['promedio']} · "
        f"Distribución: {estadisticas['distribucion']}",
        "",
    ]
    for i, r in enumerate(respuestas, 1):
        lineas.append(
            f"{i}. calificación={r.get('calificacion') or '-'} | bien: {r.get('bien') or '-'} | mejorar: {r.get('mejorar') or '-'}"
        )
    return "\n".join(lineas)
