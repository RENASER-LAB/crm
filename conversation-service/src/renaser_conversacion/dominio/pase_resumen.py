"""El resumen de 3 líneas de un pase a una persona (spec 042, FR-02 a FR-04). Función pura."""

import re

from renaser_conversacion.dominio.agente_guardas import es_delicado
from renaser_conversacion.dominio.pase_motivos import MOTIVOS

LARGO_LINEA = 140
_CIFRAS = re.compile(r"\+?\d[\d\s().-]{4,}\d")  # teléfono, DNI, tarjeta
_CORREO = re.compile(r"\S+@\S+")
_FRASES = re.compile(r"(?<=[.!?])\s+|\n+")
SIN_MENSAJE = "Sin un mensaje reciente que mostrar."
MENSAJE_DELICADO = "Escribió sobre un tema personal: léelo en la conversación."


def _limpio(texto: str | None) -> str:
    """Una sola línea, sin teléfono, documento, tarjeta ni correo."""
    return " ".join(_CORREO.sub(" ", _CIFRAS.sub(" ", texto or "")).split())


def _recortar(texto: str) -> str:
    return texto if len(texto) <= LARGO_LINEA else texto[: LARGO_LINEA - 1].rstrip() + "…"


def _linea_quien(nombre: str | None, marca: str | None, evento: str | None, etapa: str | None) -> str:
    primero = _limpio(nombre).split(" ")[0] if _limpio(nombre) else "Una persona"
    partes = [primero, *(_limpio(p) for p in (marca, evento, etapa) if _limpio(p))]
    return _recortar(" · ".join(partes))


def _linea_pidio(ultimo: str | None) -> str:
    if es_delicado(ultimo):
        return MENSAJE_DELICADO
    texto = _limpio(ultimo)
    return _recortar(f"Pidió: «{texto}»") if texto else SIN_MENSAJE


def _linea_por_que(motivo: str) -> str:
    dato = MOTIVOS.get(motivo, MOTIVOS["otro"])
    return _recortar(f"Pasa por {dato.texto}. Siguiente paso: {dato.siguiente}.")


def _frases_del_agente(resumen: str | None) -> list[str]:
    if not resumen or es_delicado(resumen):
        return []
    return [f for f in (_limpio(parte) for parte in _FRASES.split(resumen)) if f]


def resumen_de_pase(
    *,
    motivo: str,
    nombre: str | None,
    marca: str | None,
    ultimo: str | None,
    resumen_agente: str | None = None,
    evento: str | None = None,
    etapa: str | None = None,
) -> str:
    """Siempre 3 líneas de a lo más 140 caracteres: quién, qué pidió y por qué pasa. Si el agente trae su
    resumen, sus dos primeras frases reemplazan las líneas 2 y 3 (con una sola, la 3 es la del código)."""
    lineas = [_linea_quien(nombre, marca, evento, etapa), _linea_pidio(ultimo), _linea_por_que(motivo)]
    for lugar, frase in enumerate(_frases_del_agente(resumen_agente)[:2], start=1):
        lineas[lugar] = _recortar(frase)
    return "\n".join(lineas)
