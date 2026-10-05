"""Migración del historial heredado del CRM (T046). Sólo con autorización expresa.

La URL del CRM se lee de CONVERSATION_MIGRACION_ORIGEN_URL para que no quede en el historial de la
shell ni en la exportación. La importación usa la configuración normal del servicio (Settings).

  exportar  --destino historial.jsonl [--esquema crm]   (reanuda tras el último ID del manifiesto)
  importar  --origen historial.jsonl --cuenta <uuid>     (idempotente; repetir no duplica)
  verificar --origen historial.jsonl --cuenta <uuid>     (conteos y hash mensaje por mensaje)
"""

import argparse
import json
import os
import sys
from dataclasses import asdict
from pathlib import Path
from uuid import UUID

from renaser_conversacion.infraestructura import historial
from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.settings import Settings


def main() -> int:
    parser = argparse.ArgumentParser()
    sub = parser.add_subparsers(dest="accion", required=True)
    exp = sub.add_parser("exportar")
    exp.add_argument("--destino", type=Path, required=True)
    exp.add_argument("--esquema", default="crm")
    for nombre in ("importar", "verificar"):
        p = sub.add_parser(nombre)
        p.add_argument("--origen", type=Path, required=True)
        p.add_argument("--cuenta", type=UUID, required=True)
    args = parser.parse_args()
    if args.accion == "exportar":
        url = os.environ.get("CONVERSATION_MIGRACION_ORIGEN_URL", "")
        if not url:
            raise SystemExit("Define CONVERSATION_MIGRACION_ORIGEN_URL (sólo lectura recomendada)")
        manifiesto = historial.exportar(url, args.destino, args.esquema)
        print(json.dumps({"conversaciones": manifiesto.conversaciones, "mensajes": manifiesto.mensajes,
                          "hash_total": manifiesto.hash_total}))  # fmt: skip
        return 0
    store = Almacen(Settings())
    store.abrir()
    try:
        if args.accion == "importar":
            resultado = historial.importar(store, args.cuenta, args.origen)
            print(json.dumps(asdict(resultado), ensure_ascii=False))
            return 1 if resultado.conflictos else 0
        informe = historial.verificar(store, args.cuenta, args.origen)
        print(json.dumps(informe, ensure_ascii=False))
        return 0 if informe["ok"] else 1
    finally:
        store.cerrar()


if __name__ == "__main__":
    sys.exit(main())
