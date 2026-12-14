"""Imágenes que acompañan un pedido a la IA (spec 050). Se validan por sus BYTES, no por lo que diga quien las manda.

JPEG, PNG o WebP, hasta 5 MB cada una y 6 como máximo. Una imagen que no vale se descarta (devuelve `None`):
quien llama decide si sigue sin ella.
"""
from __future__ import annotations

import base64
import binascii
from dataclasses import dataclass

MAX_IMAGENES = 6
MAX_BYTES = 5 * 1024 * 1024

# Tipo → extensión del archivo temporal.
EXTENSIONES = {"image/jpeg": "jpg", "image/png": "png", "image/webp": "webp"}


@dataclass(frozen=True)
class ImagenIA:
    tipo: str
    datos: bytes


def tipo_por_bytes(datos: bytes) -> str | None:
    if datos[:3] == b"\xff\xd8\xff":
        return "image/jpeg"
    if datos[:8] == b"\x89PNG\r\n\x1a\n":
        return "image/png"
    if datos[:4] == b"RIFF" and datos[8:12] == b"WEBP":
        return "image/webp"
    return None


def leer_imagen(tipo: str | None, contenido_base64: str | None) -> ImagenIA | None:
    """La imagen lista para el proveedor, o `None` si falta, está rota, pesa de más o su tipo no cuadra con sus bytes."""
    if not tipo or tipo not in EXTENSIONES or not contenido_base64:
        return None
    if len(contenido_base64) > (MAX_BYTES + 2) // 3 * 4 + 4:  # ni se decodifica lo que ya se ve demasiado grande
        return None
    try:
        datos = base64.b64decode(contenido_base64, validate=True)
    except (binascii.Error, ValueError):
        return None
    if not datos or len(datos) > MAX_BYTES or tipo_por_bytes(datos) != tipo:
        return None
    return ImagenIA(tipo, datos)
