"""Contrato canónico: snapshot implementado más referencias explícitas al diseño previsto."""

from pathlib import Path

import yaml

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.settings import Settings


def main():
    documento = crear_app(Settings(environment="test")).openapi()
    documento["info"]["description"] = (
        "Servicio local con modelo y canal falsos. Las rutas planned son un contrato previsto; "
        "solo las marcadas implemented se encuentran disponibles."
    )
    for path in documento["paths"].values():
        for operation in path.values():
            operation["x-implementation-status"] = "implemented"
    destino = Path(__file__).resolve().parents[2] / "contracts" / "openapi-conversation.yaml"
    design = yaml.safe_load((destino.parent / "openapi-chatbot-integration.yaml").read_text())
    for ruta in design["paths"]:
        if ruta.startswith("/v1/") and ruta not in documento["paths"]:
            pointer = ruta.replace("~", "~0").replace("/", "~1")
            documento["paths"][ruta] = {"$ref": f"./openapi-chatbot-integration.yaml#/paths/{pointer}"}
    destino.write_text(yaml.safe_dump(documento, sort_keys=False, allow_unicode=True))
    print(destino)


if __name__ == "__main__":
    main()
