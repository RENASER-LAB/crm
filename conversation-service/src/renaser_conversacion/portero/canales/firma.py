"""Verificación de la firma `X-Hub-Signature-256` de los webhooks de Meta (puro).

Una app con producto Instagram firma con el secreto de la app de Instagram; una con Facebook Login, con el de
Facebook. Aceptamos cualquiera de los secretos configurados (OpenReply `webhook.ts`). Comparación en tiempo
constante. Si no hay ningún secreto configurado, nada es válido (falla cerrado).
"""

from __future__ import annotations

import hashlib
import hmac
from collections.abc import Iterable, Mapping

CABECERA = "x-hub-signature-256"
PREFIJO = "sha256="


def firma_esperada(secreto: str, cuerpo: bytes) -> str:
    return PREFIJO + hmac.new(secreto.encode(), cuerpo, hashlib.sha256).hexdigest()


def cabecera_firma(cabeceras: Mapping[str, str]) -> str:
    for k, v in cabeceras.items():
        if k.lower() == CABECERA:
            return v
    return ""


def firma_valida(cabeceras: Mapping[str, str], cuerpo: bytes, secretos: Iterable[str]) -> bool:
    recibida = cabecera_firma(cabeceras)
    if not recibida.startswith(PREFIJO):
        return False
    valido = False
    for secreto in secretos:
        if not secreto:
            continue
        # sin cortocircuito: el tiempo no revela cuál secreto coincidió
        if hmac.compare_digest(recibida.encode(), firma_esperada(secreto, cuerpo).encode()):
            valido = True
    return valido
