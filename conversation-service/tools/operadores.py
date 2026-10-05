"""Administración local. Contraseñas por getpass; nunca por argumentos o variables del proceso."""

import argparse
from getpass import getpass
from uuid import UUID

from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.settings import Settings


def main():
    parser = argparse.ArgumentParser()
    sub = parser.add_subparsers(dest="accion", required=True)
    alta = sub.add_parser("alta")
    alta.add_argument("login")
    alta.add_argument("--ambito", required=True)
    alta.add_argument("--cuenta", action="append", type=UUID, required=True)
    alta.add_argument("--scope", action="append", required=True)
    revocar = sub.add_parser("revocar")
    revocar.add_argument("operador_id", type=UUID)
    roles = sub.add_parser("roles")
    roles.add_argument("operador_id", type=UUID)
    roles.add_argument("--cuenta", action="append", type=UUID, required=True)
    roles.add_argument("--scope", action="append", required=True)
    args = parser.parse_args()
    store = Almacen(Settings())
    store.abrir()
    try:
        auth = Autenticacion(store)
        if args.accion == "alta":
            result = auth.alta_operador(
                args.ambito, args.login, getpass("Contraseña: "), args.scope, args.cuenta
            )
            print(f"Operador creado: {result['id']}")
        elif args.accion == "roles":
            auth.roles(args.operador_id, args.scope, args.cuenta)
            print("Roles actualizados; sesiones anteriores revocadas")
        else:
            auth.revocar_operador(args.operador_id)
            print("Operador y sesiones revocados")
    finally:
        store.cerrar()


if __name__ == "__main__":
    main()
