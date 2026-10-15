"""Descifrado en memoria de la credencial del catálogo (AES-GCM con la clave de tránsito).

Formato (contrato del catálogo): base64( nonce de 12 bytes + texto cifrado + etiqueta de 16 bytes ), sin datos
asociados. La clave (`REDES_CLAVE_TRANSITO`) son 16, 24 o 32 bytes en base64. La credencial nunca se registra.
"""

from __future__ import annotations

import base64
import binascii
import os

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

NONCE = 12


class ErrorCifrado(Exception):
    """No se pudo descifrar (clave rota, rotada o dato dañado). El mensaje nunca incluye el dato."""


def _clave(clave_b64: str) -> bytes:
    try:
        clave = base64.b64decode(clave_b64, validate=True)
    except (binascii.Error, ValueError) as exc:
        raise ErrorCifrado("clave de tránsito inválida") from exc
    if len(clave) not in (16, 24, 32):
        raise ErrorCifrado("clave de tránsito con longitud inválida")
    return clave


def cifrar(clave_b64: str, claro: str, nonce: bytes | None = None) -> bytes:
    nonce = nonce or os.urandom(NONCE)
    return nonce + AESGCM(_clave(clave_b64)).encrypt(nonce, claro.encode(), None)


def descifrar(clave_b64: str, cifrado: bytes) -> str:
    if len(cifrado) <= NONCE + 16:
        raise ErrorCifrado("credencial cifrada demasiado corta")
    try:
        return AESGCM(_clave(clave_b64)).decrypt(cifrado[:NONCE], cifrado[NONCE:], None).decode()
    except (InvalidTag, UnicodeDecodeError) as exc:
        raise ErrorCifrado("credencial no descifrable con la clave de tránsito") from exc


def desde_base64(valor: str) -> bytes:
    try:
        return base64.b64decode(valor, validate=True)
    except (binascii.Error, ValueError) as exc:
        raise ErrorCifrado("credencial cifrada no es base64") from exc
