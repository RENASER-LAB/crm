#!/usr/bin/env python3
"""Propone «qué hace» cada cuenta de redes a partir de sus reglas (spec 016). SOLO LEE: no cambia nada.

Una cuenta se propone como EVENTO cuando todas sus reglas activas con campaña comparten la misma. Si no tiene
reglas con campaña, o tiene varias campañas distintas, no se propone nada (queda en NINGUNO) y se dice por qué.
El dueño decide en la consola (Redes > Automatizaciones > Cuentas > «Elegir»).

Uso (el CRM local con la clave del panel, si la usa):
    python scripts/proponer_propositos.py --url http://127.0.0.1:8080
    python scripts/proponer_propositos.py --cuentas cuentas.json --reglas reglas.json   # respuestas ya guardadas

Los JSON son las respuestas de GET /api/admin/redes/automatizaciones/cuentas y /reglas.
"""

from __future__ import annotations

import argparse
import json
import sys
import urllib.request
from collections import defaultdict

BASE = "/api/admin/redes/automatizaciones"


def proponer(cuentas: list[dict], reglas: list[dict]) -> list[dict]:
    """Una fila por cuenta: {cuenta, usuario, propuesta, campana, motivo}. Función pura."""
    por_cuenta: dict[str, set[str]] = defaultdict(set)
    sin_campana: dict[str, int] = defaultdict(int)
    for r in reglas:
        if not r.get("activa"):
            continue
        destino = [r["cuentaId"]] if r.get("cuentaId") else [c["id"] for c in cuentas]
        modo = r.get("campanaModo") or ("EXPLICITA" if r.get("campanaId") else "NINGUNA")
        for cuenta_id in destino:
            if modo == "EXPLICITA" and r.get("campanaId"):
                por_cuenta[cuenta_id].add(r["campanaId"])
            else:
                sin_campana[cuenta_id] += 1
    filas = []
    for c in cuentas:
        if c.get("red") == "TIKTOK":
            continue
        actual = (c.get("proposito") or {}).get("tipo", "NINGUNO")
        campanas = por_cuenta.get(c["id"], set())
        fila = {"cuenta": c["id"], "usuario": c["usuario"], "actual": actual, "propuesta": "NINGUNO", "campana": None}
        if actual != "NINGUNO":
            fila["motivo"] = f"Ya tiene un propósito elegido ({actual}): no se propone nada."
        elif len(campanas) == 1:
            fila |= {"propuesta": "EVENTO", "campana": next(iter(campanas))}
            fila["motivo"] = "Todas sus reglas activas con campaña son de la misma."
        elif len(campanas) > 1:
            fila["motivo"] = f"Sus reglas ofrecen {len(campanas)} campañas distintas: elige tú cuál."
        else:
            fila["motivo"] = "No tiene reglas activas con campaña: elige tú qué hace."
        filas.append(fila)
    return filas


def _leer(url: str):
    with urllib.request.urlopen(url, timeout=10) as r:  # noqa: S310 - es el CRM propio, por --url
        return json.load(r)


def main(argv: list[str] | None = None) -> int:
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--url", help="CRM, por ejemplo http://127.0.0.1:8080")
    p.add_argument("--cuentas", help="JSON de GET /cuentas")
    p.add_argument("--reglas", help="JSON de GET /reglas")
    a = p.parse_args(argv)
    if a.url:
        cuentas, reglas = _leer(a.url.rstrip("/") + BASE + "/cuentas"), _leer(a.url.rstrip("/") + BASE + "/reglas")
    elif a.cuentas and a.reglas:
        cuentas, reglas = json.load(open(a.cuentas)), json.load(open(a.reglas))
    else:
        p.error("Indica --url, o --cuentas y --reglas")
    for f in proponer(cuentas, reglas):
        extra = f" (campaña {f['campana']})" if f["campana"] else ""
        print(f"@{f['usuario']}: {f['propuesta']}{extra}. {f['motivo']}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
