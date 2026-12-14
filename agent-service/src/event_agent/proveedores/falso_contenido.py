"""Doble determinista y sin red del análisis de contenido (AGENTES_AUTH=falso, spec 050).

Lee las publicaciones del bloque que arma `prompts.py` y devuelve un JSON válido para la ruta: los puntos citan solo cifras y
refs del pedido. Para las pruebas de punta a punta de un NÚMERO INVENTADO: si el texto de alguna publicación contiene
`MARCA_NUMERO_INVENTADO`, la respuesta trae además un número que no está en los datos y el guardarraíl responde
`salida_invalida`. La marca no lleva dígitos, así que no cambia los números permitidos.
"""
from __future__ import annotations

import json
import re
from collections.abc import Sequence

from event_agent.proveedores.base import Proveedor, RespuestaIA
from event_agent.proveedores.imagenes import ImagenIA

MARCA_NUMERO_INVENTADO = "[[falso:numero-inventado]]"
NUMERO_INVENTADO = 7391642  # no está en ninguna cifra de las pruebas

_RE_BLOQUE = re.compile(r"<<DATOS_EXTERNOS_JSON>>\s*(\[.*?\])\s*<<FIN_DATOS_EXTERNOS_JSON>>", re.DOTALL)


def _fmt(v: float) -> str:
    return str(int(v)) if float(v).is_integer() else str(v)


class ProveedorFalsoContenido:
    async def generar(self, sistema: str, usuario: str, *, timeout_s: float,
                      imagenes: Sequence[ImagenIA] | None = None) -> RespuestaIA:
        m = _RE_BLOQUE.search(usuario)
        pubs: list[dict] = json.loads(m.group(1)) if m else []
        refs = [p["ref"] for p in pubs]
        mejores = [p for p in pubs if p.get("grupo") == "MEJOR"]
        peores = [p for p in pubs if p.get("grupo") == "PEOR"]
        refs_mejores = [p["ref"] for p in mejores] or refs[:1]
        refs_peores = [p["ref"] for p in peores] or refs[-1:]
        interes = next((p["cifras"]["interes"] for p in mejores if "interes" in p.get("cifras", {})), None)
        texto_mejores = "Las mejores publicaciones tienen un interés más alto que lo normal de la cuenta"
        if interes is not None:
            texto_mejores += f" (interés {_fmt(interes)} en la primera)"
        if any(MARCA_NUMERO_INVENTADO in p.get("texto", "") for p in pubs):
            texto_mejores += f" y llegaron a {NUMERO_INVENTADO} personas"
        resultado = {
            "mejores": [{"texto": texto_mejores + ".", "refs": refs_mejores}],
            "peores": [{"texto": "Las más flojas tienen un interés más bajo que lo normal de la cuenta.", "refs": refs_peores}],
            "acciones": [{"texto": "Repetir en la próxima publicación lo que tienen en común las mejores.", "refs": refs_mejores[:1]}],
            "suposiciones": ["Podría ser que el tema o el momento de la publicación influyera; las cifras no lo prueban."],
        }
        return RespuestaIA(texto=json.dumps(resultado, ensure_ascii=False), proveedor=Proveedor.FALSO, modelo="falso",
                           esfuerzo=None, tokens_entrada=0, tokens_salida=0, costo_usd=0.0)
