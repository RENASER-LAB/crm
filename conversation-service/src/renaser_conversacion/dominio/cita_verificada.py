"""La cita que el agente pone entre « » tiene que ser lo que la persona dijo (spec 044, G6, D-07). Puro.

Defensa contra la cita inventada: cada fragmento entre « » debe ser subcadena normalizada del resumen y
no pasar de 15 palabras. El servicio de modelos repite esta guarda (`guards.py`), pero el bot no se fía
y la vuelve a correr.
"""

import re

from renaser_conversacion.dominio.grupos import normalizar

MAXIMO_PALABRAS = 15
_CITA = re.compile(r"«([^«»]*)»")


def verificar_cita(respuesta: str, resumen: str) -> bool:
    """True si todo lo que va entre « » está en el resumen; sin « » no hay nada que verificar."""
    if respuesta.count("«") != respuesta.count("»"):
        return False
    base = f" {normalizar(resumen)} "
    for cita in _CITA.findall(respuesta):
        limpia = normalizar(cita)
        if not limpia or len(limpia.split()) > MAXIMO_PALABRAS or f" {limpia} " not in base:
            return False
    return True
