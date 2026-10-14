"""Conocimiento curado: el vault en Markdown (contracts/vault-schema.md).

El grafo de feedback depende de un puerto pequeño (Protocol), no del disco:
  - `AlmacenResumenes`: escribe vault/resumenes/<slug>/<fecha>.md.

`VaultMarkdown` es el adaptador real. Los tests usan uno en memoria.

La lectura de notas FAQ por intención (`vault/faq/`) era del grafo `chatbot` del bot de Spring y se
quitó con él (docs/limpieza-bot-antiguo.md); los archivos del vault no se tocan.
"""
from __future__ import annotations

from pathlib import Path
from typing import Protocol


class AlmacenResumenes(Protocol):
    def escribir_resumen(self, slug: str, nombre_archivo: str, contenido: str) -> str: ...


class VaultMarkdown:
    """Escribe en el vault: marketing lo lee y lo edita a mano."""

    def __init__(self, ruta: Path) -> None:
        self.ruta = ruta

    # --- AlmacenResumenes ---------------------------------------------------
    def escribir_resumen(self, slug: str, nombre_archivo: str, contenido: str) -> str:
        carpeta = self.ruta / "resumenes" / slug
        carpeta.mkdir(parents=True, exist_ok=True)
        destino = carpeta / nombre_archivo
        destino.write_text(contenido, encoding="utf-8")
        # Ruta relativa al repo, como pide el contrato: "vault/resumenes/<slug>/<fecha>.md"
        return f"vault/resumenes/{slug}/{nombre_archivo}"
