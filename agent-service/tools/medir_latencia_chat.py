"""Mide la latencia del chat de ventas (spec 041, A-07): llama a POST /agent/conversacion/responder con C peticiones a la vez
(C = 1, 2, 3, 5, 10) y informa p50 / p95 / máximo, % `saturado`, % `timeout` y % con respuesta.

Con el falso (por defecto, sin red ni cuota) simula esperas de 3, 8 y 25 s del modelo. Los tiempos corren comprimidos con
`--escala` (0,02 = 50 veces más rápido) y se informan YA en segundos simulados, así que la admisión y el tope de 18 s se
prueban igual sin esperar. Sale con código 1 si el p95 con C = 3 pasa de 20 s (criterio de encendido: plan.md §6.3).

Con ChatGPT real (`--real --confirmo-costo`) gasta cupo de la suscripción: solo con permiso de Ricardo. Usa la sesión del chat
(AGENTES_CHAT_CODEX_HOME) y las variables AGENTES_CHAT_*; imprime solo números, nunca textos ni datos de la cuenta.

    uv run python tools/medir_latencia_chat.py
    uv run python tools/medir_latencia_chat.py --esperas 3 8 --escala 0.02 --json
"""
from __future__ import annotations

import argparse
import asyncio
import json
import math
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))

from httpx import ASGITransport, AsyncClient  # noqa: E402

from event_agent.api.app import create_app  # noqa: E402
from event_agent.settings import Settings  # noqa: E402

CONCURRENCIAS = (1, 2, 3, 5, 10)
TOKEN = "token-de-medicion"
LIMITE_P95_S = 20.0  # con C = 3
TOPE_S, MARGEN_S, S_INICIAL_S = 18.0, 1.5, 8.0


def percentil(valores: list[float], p: float) -> float:
    """Rango más cercano: el valor bajo el cual queda el p % de las muestras."""
    if not valores:
        return 0.0
    orden = sorted(valores)
    return orden[max(math.ceil(p / 100 * len(orden)) - 1, 0)]


def peticion(espera_s: float | None) -> dict:
    """Una petición típica (contexto neutro de unos cientos de tokens). `espera_s` solo la entiende el falso."""
    texto = f"[[tarda:{espera_s:g}]] hola, quiero saber del taller" if espera_s is not None else "hola, quiero saber del taller"
    return {"version": 1, "turno": "medicion", "instrucciones": "Atiende con calidez. " * 40,
            "hechos": {"evento": {"nombre": "Taller Demo", "fecha": "sábado 15 a las 6 p. m.",
                                  "entrada": {"gratis": False, "monto": "S/ 30.00", "cupos": 12}}},
            "cerebro": [{"id": "faq-1", "tipo": "FAQ", "texto": "El taller dura 2 horas. " * 20}],
            "perfil": {"nombre": "Lucía"}, "historial": [{"autor": "lead", "cuando": "ayer", "texto": "Hola"}] * 6,
            "mensajes_nuevos": [{"texto": texto}], "herramientas": ["calificar", "pasar_a_humano"]}


def ajustes(real: bool, escala: float) -> Settings:
    if real:
        return Settings(AGENTE_TOKEN=TOKEN)
    return Settings(_env_file=None, AGENTES_AUTH="falso", AGENTE_TOKEN=TOKEN, AGENTES_FALSO_ESCALA=escala,
                    AGENTE_CHAT_TIMEOUT_S=TOPE_S * escala, AGENTE_CHAT_MARGEN_S=MARGEN_S * escala,
                    AGENTE_CHAT_S_INICIAL_S=S_INICIAL_S * escala)


async def una_peticion(c: AsyncClient, espera_s: float | None, escala: float) -> dict:
    inicio = time.perf_counter()
    r = await c.post("/agent/conversacion/responder", json=peticion(espera_s), headers={"X-Agente-Token": TOKEN})
    seg = (time.perf_counter() - inicio) / escala
    cuerpo = r.json() if r.status_code == 200 else {"disponible": False, "motivo": f"http_{r.status_code}"}
    return {"s": seg, "ok": bool(cuerpo.get("disponible")), "motivo": cuerpo.get("motivo"),
            "tokens_entrada": cuerpo.get("tokens_entrada")}


async def medir(concurrencia: int, espera_s: float | None, repeticiones: int, escala: float, real: bool) -> dict:
    """Un servicio nuevo por celda (promedio de servicio y cola en cero) y `repeticiones` oleadas de C peticiones a la vez."""
    app = create_app(ajustes(real, escala))
    muestras: list[dict] = []
    transporte = ASGITransport(app=app)
    async with app.router.lifespan_context(app), AsyncClient(transport=transporte, base_url="http://medicion", timeout=None) as c:
        for _ in range(repeticiones):
            muestras += await asyncio.gather(*(una_peticion(c, espera_s, escala) for _ in range(concurrencia)))
    tiempos = [m["s"] for m in muestras]
    n = len(muestras)

    def pct(motivo: str) -> float:
        return round(100 * sum(m["motivo"] == motivo for m in muestras) / n, 1)

    tokens = [m["tokens_entrada"] for m in muestras if m["tokens_entrada"]]
    return {"c": concurrencia, "espera_s": espera_s, "n": n, "p50_s": round(percentil(tiempos, 50), 2),
            "p95_s": round(percentil(tiempos, 95), 2), "max_s": round(max(tiempos), 2),
            "con_respuesta_pct": round(100 * sum(m["ok"] for m in muestras) / n, 1), "saturado_pct": pct("saturado"),
            "timeout_pct": pct("timeout"), "tokens_entrada_prom": round(sum(tokens) / len(tokens)) if tokens else None}


def tabla(filas: list[dict]) -> str:
    cab = f"{'espera':>7} {'C':>3} {'n':>4} {'p50 s':>7} {'p95 s':>7} {'máx s':>7} {'resp %':>7} {'satur %':>8} {'timeout %':>10}"
    lineas = [cab, "-" * len(cab)]
    for f in filas:
        e = "real" if f["espera_s"] is None else f"{f['espera_s']:g} s"
        lineas.append(f"{e:>7} {f['c']:>3} {f['n']:>4} {f['p50_s']:>7} {f['p95_s']:>7} {f['max_s']:>7} "
                      f"{f['con_respuesta_pct']:>7} {f['saturado_pct']:>8} {f['timeout_pct']:>10}")
    return "\n".join(lineas)


async def principal(args: argparse.Namespace) -> int:
    if args.real and not args.confirmo_costo:
        print("--real gasta cupo de la suscripción de ChatGPT: agrega --confirmo-costo solo con permiso de Ricardo.", file=sys.stderr)
        return 2
    esperas: list[float | None] = [None] if args.real else list(args.esperas)
    escala = 1.0 if args.real else args.escala
    filas = [await medir(c, e, args.repeticiones, escala, args.real) for e in esperas for c in args.concurrencias]
    print(json.dumps(filas, ensure_ascii=False, indent=1) if args.json else tabla(filas))
    malas = [f for f in filas if f["c"] == 3 and f["p95_s"] > LIMITE_P95_S]
    for f in malas:
        print(f"FALLA: con C = 3 y espera {f['espera_s']} el p95 es {f['p95_s']} s (> {LIMITE_P95_S:g} s): no se enciende.",
              file=sys.stderr)
    return 1 if malas else 0


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    ap.add_argument("--esperas", type=float, nargs="+", default=[3, 8, 25], help="segundos simulados del modelo (solo el falso)")
    ap.add_argument("--concurrencias", type=int, nargs="+", default=list(CONCURRENCIAS))
    ap.add_argument("--repeticiones", type=int, default=3, help="oleadas de C peticiones por celda")
    ap.add_argument("--escala", type=float, default=0.02, help="compresión del tiempo del falso (0,02 = 50 veces más rápido)")
    ap.add_argument("--real", action="store_true", help="ChatGPT real: gasta cupo")
    ap.add_argument("--confirmo-costo", action="store_true", help="Ricardo autorizó gastar cupo")
    ap.add_argument("--json", action="store_true")
    return asyncio.run(principal(ap.parse_args(argv)))


if __name__ == "__main__":
    sys.exit(main())
