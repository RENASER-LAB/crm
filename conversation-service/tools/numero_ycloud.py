"""Deja un número de WhatsApp conectado por YCloud, listo para contestar (cuenta_canal.via = 'ycloud').

python tools/numero_ycloud.py --ambito renaser --numero +51969485100 --nombre "Kelin Merma"

Idempotente. Usa la base de CONVERSATION_DATABASE_URL (la del bot) y no guarda ninguna clave: la clave de
la API y el secreto del webhook de YCloud van en CONVERSATION_YCLOUD_API_KEY y
CONVERSATION_YCLOUD_WEBHOOK_SECRET.
"""

import argparse

from renaser_conversacion.dominio.numeros import dar_de_alta_ycloud
from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.settings import Settings


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--ambito", required=True)
    parser.add_argument("--numero", required=True, help="E.164, con o sin «+»")
    parser.add_argument("--nombre", help="cómo se llama el número en la consola")
    args = parser.parse_args()
    almacen = Almacen(Settings())
    almacen.abrir()
    try:
        cuenta = dar_de_alta_ycloud(almacen, args.ambito, args.numero, args.nombre)
    finally:
        almacen.cerrar()
    print(f"Número {cuenta['cuenta_externa']} por YCloud en {cuenta['ambito']} (estado {cuenta['estado']})")


if __name__ == "__main__":
    main()
