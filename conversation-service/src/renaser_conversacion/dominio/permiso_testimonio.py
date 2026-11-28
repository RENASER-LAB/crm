"""Reconocer el permiso para usar un testimonio (spec 044, G7, FR-29). Puro y cerrado.

Una tabla de frases, no un modelo: la IA no decide el permiso (D-06). El botón gana al texto. Ante la duda
(«sí» a secas, «ok», un texto largo o con reparos) el resultado es DUDOSO y el bot repregunta con botones;
nunca se otorga un permiso por un texto que no lo dice.
"""

import re

from renaser_conversacion.dominio.grupos import normalizar

CON_NOMBRE = "CON_NOMBRE"
ANONIMO = "ANONIMO"
SIN_PERMISO = "SIN_PERMISO"
DUDOSO = "DUDOSO"

ID_CON_NOMBRE = "permiso:con_nombre"
ID_ANONIMO = "permiso:anonimo"
ID_SIN_PERMISO = "permiso:no"
_POR_BOTON = {ID_CON_NOMBRE: CON_NOMBRE, ID_ANONIMO: ANONIMO, ID_SIN_PERMISO: SIN_PERMISO}

MAXIMO_PALABRAS = 14  # más largo que esto no es una respuesta al permiso: se repregunta
_REPARO = re.compile(
    r"\b(?:pero|aunque|salvo|excepto|primero|depende)\b|\b(?:donde|cuanto|cuando|quien|para que)\b"
)
_ANONIMO = re.compile(
    r"\banonim[oa]s?\b|\bsin (?:poner |usar |mencionar |que salga )?(?:mi )?nombre\b"
    r"|\bno (?:pongan|pongas|usen|uses|mencionen|menciones|salga|publiquen|publiques)\b.{0,12}\bnombre\b"
    r"|\bque no salga\b.{0,12}\bnombre\b"
)
_CON_NOMBRE = re.compile(
    r"\bcon mi nombre\b|\b(?:pueden|puedes|puede) (?:usar|poner|publicar|mencionar) mi nombre\b"
    r"|\b(?:usen|usa|pongan|pon) mi nombre\b"
)
_SIN_PERMISO = re.compile(
    r"^(?:no|nop|nel)(?: gracias| quiero| autorizo| deseo| por favor| mejor no)?$"
    r"|^(?:mejor|prefiero|preferiria) (?:que )?no\b|^no,? (?:gracias|quiero|autorizo|deseo|lo autorizo)\b"
)


def reconocer(texto: str, boton: str | None = None) -> str:
    """CON_NOMBRE, ANONIMO, SIN_PERMISO o DUDOSO. El botón (si es de esta pregunta) gana al texto."""
    if boton in _POR_BOTON:
        return _POR_BOTON[boton]
    limpio = normalizar(texto)
    if not limpio or len(limpio.split()) > MAXIMO_PALABRAS or "?" in texto:
        return DUDOSO
    if _ANONIMO.search(limpio):  # «sí, pero anónimo»: lo más reservado es lo seguro, aunque traiga un «pero»
        return ANONIMO
    if _REPARO.search(limpio):
        return DUDOSO
    if _SIN_PERMISO.search(limpio):
        return SIN_PERMISO
    if _CON_NOMBRE.search(limpio):
        return CON_NOMBRE
    return DUDOSO
