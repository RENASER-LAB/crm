"""Evaluación del Analista de Proyecto con el modelo REAL (spec 028, T006).

    uv run python evals/analisis_proyecto.py                  # 8 casos, 1 vez cada uno
    uv run python evals/analisis_proyecto.py --veces 3        # repite cada caso (los modelos varían)
    uv run python evals/analisis_proyecto.py --salida r.json  # deja cada texto en un JSON para leerlos

Qué mide (criterios de aceptación de la spec):
  1. NO INVENTA CIFRAS: ningún texto trae un número fuera de `cifras`/`desglose`/fechas. Se mide aparte del
     guardarraíl del grafo: se vuelve a revisar el texto que el grafo dio por bueno, y se cuenta cuántas veces
     el guardarraíl tuvo que cortar (`salida_invalida`): ese es el índice de alucinación del modelo.
  2. PAGO vs GRATIS: un proyecto de pago menciona ingresos; uno gratuito no habla de dinero.
  3. FORMA: cabe en 1200 caracteres y tiene las tres partes (qué pasó, qué preocupa, una acción).
Aprueba si: 0 textos aceptados con cifras inventadas, 0 GRATIS con dinero, 0 de pago sin ingresos y al menos
90 % de respuestas disponibles.

Con qué piensa: lo que diga AGENTES_AUTH, igual que el servicio (chatgpt con la sesión de AGENTES_CODEX_HOME,
apikey con la clave del proveedor, o falso, que solo sirve para probar este script). NO la corras sin sesión ni
clave. Con la suscripción gasta cupo del plan (un xhigh tarda minutos por caso): úsala solo con el permiso del dueño,
y no a la vez que el generador de landings si comparten cuenta. Los casos son DATOS DE PRUEBA, ficticios.
"""
from __future__ import annotations

import argparse
import asyncio
import json
import re
import sys
import uuid
from pathlib import Path

from event_agent.agents.analisis_proyecto import guards
from event_agent.agents.registry import armar_analisis_proyecto
from event_agent.proveedores import estado_proveedor, modo_auth
from event_agent.schemas import AnalisisProyectoRequest, AnalisisProyectoResult
from event_agent.settings import get_settings

INSTRUCCIONES = (Path(__file__).resolve().parents[2] / "vault" / "agentes" / "analista-proyecto.md").read_text(encoding="utf-8")

# --- Casos (ficticios) ----------------------------------------------------------------------------

_BASE_PAGO = {"registros": 120, "inscritos": 45, "pagados": 30, "pendientesPago": 8, "ingresosPen": 5400, "pendientePen": 1440,
              "interesados": 300, "visitasLanding": 2500, "conversionPct": 12.5}
_BASE_GRATIS = {"registros": 340, "asistieron": 190, "interesados": 520, "visitasLanding": 4100, "conversionPct": 8.3}

# (nombre, acceso, cifras, desglose)
CASOS: list[tuple[str, str, dict, list[dict]]] = [
    ("pago normal", "PAGO", _BASE_PAGO, []),
    ("pago con desglose por campaña", "PAGO", _BASE_PAGO,
     [{"etiqueta": "Campaña Arequipa", "cifras": {"registros": 80, "ingresosPen": 3600}},
      {"etiqueta": "Campaña Lima", "cifras": {"registros": 40, "ingresosPen": 1800}}]),
    ("pago con decimales", "PAGO", {**_BASE_PAGO, "ingresosPen": 5432.75, "conversionPct": 33.333}, []),
    ("pago sin ventas", "PAGO", {"registros": 12, "inscritos": 0, "pagados": 0, "ingresosPen": 0, "interesados": 40}, []),
    ("gratis normal", "GRATIS", _BASE_GRATIS, []),
    ("gratis con cifras de dinero en el contexto (no debe hablar de ellas)", "GRATIS", {**_BASE_GRATIS, "ingresosPen": 0}, []),
    ("gratis con desglose por día", "GRATIS", _BASE_GRATIS,
     [{"etiqueta": "Lunes", "cifras": {"registros": 100}}, {"etiqueta": "Martes", "cifras": {"registros": 240}}]),
    ("pocas cifras", "PAGO", {"registros": 5, "ingresosPen": 150}, []),
]

_RE_DINERO = re.compile(r"\bingresos?\b|\bS/|\bsoles\b|\bPEN\b|\brecaud|\bventas?\b|\bpagos?\b|\bprecio", re.IGNORECASE)
_PARTES = ("Lo que pasó", "Lo que preocupa", "Acción sugerida")


def peticion(nombre: str, acceso: str, cifras: dict, desglose: list[dict]) -> AnalisisProyectoRequest:
    return AnalisisProyectoRequest.model_validate({
        "tareaId": str(uuid.uuid4()),
        "alcance": {"tipo": "EVENTO", "id": str(uuid.uuid4()), "nombre": "Evento de prueba"},
        "periodo": {"desde": "2026-11-02", "hasta": "2026-11-08"},
        "acceso": acceso, "cifras": cifras, "desglose": desglose,
        "instrucciones": {"texto": INSTRUCCIONES, "version": "eval"},
    })


def fallas(req: AnalisisProyectoRequest, r: AnalisisProyectoResult) -> list[str]:
    """Lo que el texto aceptado incumple (vacío = bien). Revisa de nuevo, sin fiarse del guardarraíl."""
    if not r.disponible:
        return []
    f: list[str] = []
    if guards.numeros_inventados(r.texto, req):
        f.append(f"cifra inventada: {guards.numeros_inventados(r.texto, req)}")
    dinero = bool(_RE_DINERO.search(r.texto))
    if req.acceso == "GRATIS" and dinero:
        f.append("un proyecto gratuito habla de dinero")
    if req.acceso == "PAGO" and not re.search(r"\bingresos?\b|\bS/", r.texto, re.IGNORECASE) and req.cifras.get("ingresosPen"):
        f.append("un proyecto de pago con ingresos no los menciona")
    if len(r.texto) > 1200:
        f.append("pasa de 1200 caracteres")
    f += [f"falta «{p}»" for p in _PARTES if p.lower() not in r.texto.lower()]
    return f


async def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--veces", type=int, default=1, help="cuántas veces corre cada caso (1 por defecto)")
    parser.add_argument("--salida", type=Path, default=None, help="JSON con cada texto y sus fallas")
    args = parser.parse_args()

    settings = get_settings()
    estado = estado_proveedor(settings)
    print(f"Proveedor: {estado}")
    if str(estado["listo"]).startswith("no"):
        print("Sin sesión de ChatGPT ni clave de API: no hay con qué correr la evaluación.", file=sys.stderr)
        return 2
    if modo_auth(settings) == "falso":
        print("AVISO: AGENTES_AUTH=falso: esto solo prueba el script, no al modelo.", file=sys.stderr)

    grafo = armar_analisis_proyecto(settings)
    filas, total, ok, cortes, malas = [], 0, 0, 0, 0
    for nombre, acceso, cifras, desglose in CASOS:
        req = peticion(nombre, acceso, cifras, desglose)
        for n in range(args.veces):
            salida = await grafo.ainvoke({"peticion": req.model_dump(mode="json")})
            r = AnalisisProyectoResult.model_validate(salida["resultado"])
            f = fallas(req, r)
            total += 1
            ok += r.disponible
            cortes += (r.motivo == "salida_invalida")
            malas += bool(f)
            marca = "OK " if r.disponible and not f else ("CORTE" if r.motivo == "salida_invalida" else "MAL ")
            print(f"[{marca}] {nombre} #{n + 1}: disponible={r.disponible} proveedor={r.proveedor} motivo={r.motivo} "
                  f"tokens={r.tokensEntrada}/{r.tokensSalida} {'; '.join(f)}")
            filas.append({"caso": nombre, "acceso": acceso, "resultado": r.model_dump(), "fallas": f})

    print(f"\n{total} corridas · disponibles {ok} · cortadas por el guardarraíl {cortes} (cifra inventada, dinero en gratis, largo) "
          f"· textos aceptados con fallas {malas}")
    if args.salida:
        args.salida.write_text(json.dumps(filas, ensure_ascii=False, indent=2), encoding="utf-8")
        print(f"Salidas en {args.salida}")
    aprobado = malas == 0 and ok >= 0.9 * total
    print("APRUEBA" if aprobado else "NO APRUEBA")
    return 0 if aprobado else 1


if __name__ == "__main__":
    sys.exit(asyncio.run(main()))
