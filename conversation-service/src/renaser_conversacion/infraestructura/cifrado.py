"""Cifrado de los tokens de cada número de WhatsApp (spec 025, R9): AES-GCM con nonce aleatorio.

Formato: nonce de 12 bytes + texto cifrado + etiqueta de 16 bytes, sin datos asociados (el mismo de
`portero/cifrado.py`, pero con una clave propia de 32 bytes: `CONVERSATION_CLAVE_TOKENS`). Lo que se guarda en
`cuenta_canal.token_cifrado` nunca sale por la API y el mensaje de ningún error incluye el dato.
"""

import base64
import binascii
import os

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

NONCE = 12
ETIQUETA = 16


class ErrorCifrado(Exception):
    """No se pudo cifrar o descifrar (clave ausente, rota o rotada; dato dañado)."""


def validar_clave(clave_b64: str) -> bytes:
    """La clave en bytes; solo vale base64 de exactamente 32 bytes."""
    try:
        clave = base64.b64decode(clave_b64, validate=True)
    except (binascii.Error, ValueError) as exc:
        raise ErrorCifrado("clave de tokens inválida") from exc
    if len(clave) != 32:
        raise ErrorCifrado("la clave de tokens debe tener 32 bytes")
    return clave


def cifrar(clave_b64: str, claro: str, nonce: bytes | None = None) -> bytes:
    nonce = nonce or os.urandom(NONCE)
    return nonce + AESGCM(validar_clave(clave_b64)).encrypt(nonce, claro.encode(), None)


def descifrar(clave_b64: str, cifrado: bytes) -> str:
    cifrado = bytes(cifrado)
    if len(cifrado) <= NONCE + ETIQUETA:
        raise ErrorCifrado("token cifrado demasiado corto")
    try:
        return AESGCM(validar_clave(clave_b64)).decrypt(cifrado[:NONCE], cifrado[NONCE:], None).decode()
    except (InvalidTag, UnicodeDecodeError) as exc:
        raise ErrorCifrado("token no descifrable con la clave configurada") from exc


def token_propio(cuenta: dict, settings) -> str | None:
    """El token guardado (descifrado) de la cuenta, o None si usa el global. Lanza ErrorCifrado si no se puede
    leer: nunca se cae en silencio al global, que sería el de OTRO portafolio."""
    cifrado = cuenta.get("token_cifrado")
    if not cifrado:
        return None
    return descifrar(settings.clave_tokens.get_secret_value(), cifrado)


def token_de_cuenta(cuenta: dict, settings) -> str | None:
    """El token con el que se habla con Meta por esta cuenta: el propio y, si no lo tiene, el global del bot
    (`meta_token`). `None` si no hay ninguno."""
    return token_propio(cuenta, settings) or settings.meta_token.get_secret_value() or None
