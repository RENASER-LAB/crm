"""Coincidencia de palabras clave en comentarios y mensajes (spec 014, FR-013). Puro: sin base ni red.

Se normalizan AMBOS lados (texto y palabra clave) con las mismas reglas, para que «CATÁLOGO», «catalogo» y
«Catálogo 🙏» sean lo mismo. Idea de OpenReply (MIT), adaptada al español peruano: tildes solo en escritura
latina (quitar marcas a todo rompería otros alfabetos), emojis y signos fuera, y la O por cero solo en
palabras que ya son numéricas («1OO» = «100»).
"""

import unicodedata
from dataclasses import dataclass
from typing import Literal

Modo = Literal["PALABRA_EXACTA", "CONTIENE", "FRASE"]
MODOS: tuple[str, ...] = ("PALABRA_EXACTA", "CONTIENE", "FRASE")


def _plegar_caracter(c: str) -> str:
    """Letras y números se quedan (las latinas sin tilde); todo lo demás (emojis, signos) es un espacio."""
    descompuesto = unicodedata.normalize("NFD", c)
    base = descompuesto[0]
    if unicodedata.category(base)[0] not in ("L", "N"):
        # Una marca suelta (p. ej. un acento combinado huérfano) no separa palabras; el resto sí.
        return "" if unicodedata.category(base)[0] == "M" else " "
    if unicodedata.name(base, "").startswith("LATIN"):
        return base.casefold()
    return unicodedata.normalize("NFC", c).casefold()


def _plegar_o_cero(token: str) -> str:
    # Solo si el token ya es numérico: tiene algún dígito y lo demás son dígitos u «o».
    if any(ch.isdigit() for ch in token) and all(ch.isdigit() or ch == "o" for ch in token):
        return token.replace("o", "0")
    return token


def tokens(texto: str) -> list[str]:
    plano = "".join(_plegar_caracter(c) for c in texto)
    return [_plegar_o_cero(t) for t in plano.split()]


def normalizar(texto: str) -> str:
    return " ".join(tokens(texto))


def _contiguo(texto: list[str], frase: list[str]) -> bool:
    n = len(frase)
    return n > 0 and any(texto[i : i + n] == frase for i in range(len(texto) - n + 1))


def _coincide_una(texto: list[str], palabra: list[str], modo: str) -> bool:
    if modo == "CONTIENE":
        return " ".join(palabra) in " ".join(texto)
    if modo == "FRASE":
        return _contiguo(texto, palabra)
    # PALABRA_EXACTA: cada palabra de la clave aparece completa, en cualquier orden.
    presentes = set(texto)
    return bool(palabra) and all(p in presentes for p in palabra)


@dataclass(frozen=True)
class Coincidencia:
    coincide: bool
    palabra: str | None = None
    excluida_por: str | None = None


def coincidencia(
    texto: str, palabras: list[str], modo: str = "PALABRA_EXACTA", excluir: list[str] | None = None
) -> Coincidencia:
    """Qué palabra coincidió o qué exclusión la anuló (para el simulador y el registro)."""
    if modo not in MODOS:
        raise ValueError(f"Modo desconocido: {modo}")
    t = tokens(texto)
    if not t:
        return Coincidencia(False)
    hallada = None
    for original in palabras:
        p = tokens(original)
        if p and _coincide_una(t, p, modo):
            hallada = original
            break
    if hallada is None:
        return Coincidencia(False)
    for original in excluir or []:
        e = tokens(original)
        if e and _contiguo(t, e):
            return Coincidencia(False, hallada, original)
    return Coincidencia(True, hallada)


def coincide(
    texto: str, palabras: list[str], modo: str = "PALABRA_EXACTA", excluir: list[str] | None = None
) -> bool:
    return coincidencia(texto, palabras, modo, excluir).coincide
