"""Código de vínculo `(r:<token>)` (spec 014 FR-026). Puro: sin base ni red.

Une una persona de una red con su WhatsApp SOLO si ella misma escribe ese código desde su WhatsApp: el
teléfono sale del canal ya verificado por Meta. Nunca por nombre, usuario ni parecido. Un token sirve una
vez y vence.
"""

import hashlib
import re
import secrets
from datetime import datetime, timedelta
from urllib.parse import quote

# Mismo alfabeto que el código de campaña (base32 sin i, l, o, u): ocho caracteres.
ALFABETO = "0123456789abcdefghjkmnpqrstvwxyz"
LARGO = 8
VIGENCIA = timedelta(days=7)
PATRON = re.compile(r"\(r:([0-9a-hjkmnp-tv-z]{8})\)", re.IGNORECASE)


def generar() -> str:
    return "".join(secrets.choice(ALFABETO) for _ in range(LARGO))


def hash_token(token: str) -> str:
    return hashlib.sha256(token.strip().lower().encode()).hexdigest()


def token_en(texto: str | None) -> str | None:
    """El primer código `(r:…)` del texto, en minúsculas; None si no trae ninguno."""
    m = PATRON.search(texto or "")
    return m.group(1).lower() if m else None


def sin_token(texto: str) -> str:
    return (
        re.sub(r"\s*" + PATRON.pattern, "", texto, flags=re.IGNORECASE).strip()
        if PATRON.search(texto)
        else texto
    )


def expira(emitido: datetime) -> datetime:
    return emitido + VIGENCIA


def vigente(expira_en: datetime, usado_en: datetime | None, ahora: datetime) -> bool:
    return usado_en is None and expira_en > ahora


def enlace_whatsapp(numero: str, token: str, saludo: str = "Hola", campana_codigo: str | None = None) -> str:
    """`wa.me/<número>?text=Hola (c:código) (r:token)`. El número va solo con dígitos."""
    digitos = re.sub(r"\D", "", numero)
    if not digitos:
        raise ValueError("Falta el número de WhatsApp")
    partes = [saludo]
    if campana_codigo:
        partes.append(f"(c:{campana_codigo.lower()})")
    partes.append(f"(r:{token.lower()})")
    return f"https://wa.me/{digitos}?text={quote(' '.join(partes))}"
