"""Tope mensual de IA (FR presupuesto). Sin un presupuesto vigente el bot no llama al modelo y deriva.

python tools/presupuesto.py --ambito renaser --usd 10            # mes en curso (hora de Lima)
python tools/presupuesto.py --ambito renaser --usd 10 --siguiente
"""

import argparse
from datetime import datetime
from decimal import Decimal
from zoneinfo import ZoneInfo

from renaser_conversacion.dominio.presupuesto import Presupuestos
from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.settings import Settings

LIMA = ZoneInfo("America/Lima")


def mes(siguiente: bool) -> tuple[datetime, datetime]:
    hoy = datetime.now(LIMA)
    inicio = hoy.replace(day=1, hour=0, minute=0, second=0, microsecond=0)
    if siguiente:
        inicio = (inicio.replace(day=28) + (inicio.replace(day=28) - inicio.replace(day=21))).replace(day=1)
    fin = (inicio.replace(day=28) + (inicio.replace(day=28) - inicio.replace(day=21))).replace(day=1)
    return inicio, fin


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--ambito", required=True)
    parser.add_argument("--usd", type=Decimal, required=True)
    parser.add_argument("--recurso", default="modelo")
    parser.add_argument("--siguiente", action="store_true", help="el mes que viene en vez del actual")
    args = parser.parse_args()
    inicio, fin = mes(args.siguiente)
    store = Almacen(Settings())
    store.abrir()
    fila = Presupuestos(store).configurar(
        args.ambito, args.recurso, inicio, fin, args.usd, "tools/presupuesto"
    )
    print(f"{fila['recurso']} {fila['limite_costo']} {fila['moneda']}: {inicio:%Y-%m-%d} → {fin:%Y-%m-%d}")


if __name__ == "__main__":
    main()
