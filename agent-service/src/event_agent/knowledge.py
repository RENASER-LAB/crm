"""Conocimiento curado: el vault en Markdown (contracts/vault-schema.md).

El grafo depende de dos puertos pequeños (Protocol), no del disco:
  - `Conocimiento`: lee notas FAQ y la ficha del evento (solo lectura).
  - `AlmacenResumenes`: escribe vault/resumenes/<slug>/<fecha>.md.

`VaultMarkdown` es el adaptador real. Los tests usan uno en memoria.
"""
from __future__ import annotations

import logging
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Protocol

import frontmatter

from event_agent.schemas import Contexto, Intencion

log = logging.getLogger(__name__)


@dataclass(frozen=True)
class Nota:
    tema: str
    intencion: str
    texto: str
    origen: str  # ruta del archivo; útil en trazas, nunca va a WhatsApp


# Tipo de dato del CRM → la consulta a la que responde.
_INTENCION_DE_TIPO = {
    "UBICACION": Intencion.CONSULTAR_UBICACION,
    "HORARIO": Intencion.CONSULTAR_HORARIO,
}


def notas_del_contexto(contexto: Contexto, intencion: Intencion) -> list[str]:
    """Lo que el equipo cargó en el CRM para esta consulta, en su orden."""
    return [i.texto for i in contexto.info if _INTENCION_DE_TIPO.get(i.tipo.upper()) is intencion]


class Conocimiento(Protocol):
    def notas(self, slug: str, intencion: Intencion) -> list[Nota]: ...
    def evento(self, slug: str) -> dict[str, Any] | None: ...


class AlmacenResumenes(Protocol):
    def escribir_resumen(self, slug: str, nombre_archivo: str, contenido: str) -> str: ...


class VaultMarkdown:
    """Lee el vault en cada llamada: marketing edita los .md en caliente y no
    queremos servir una versión vieja. Son archivos pequeños; no hace falta caché."""

    def __init__(self, ruta: Path) -> None:
        self.ruta = ruta

    # --- Conocimiento -------------------------------------------------------
    def notas(self, slug: str, intencion: Intencion) -> list[Nota]:
        carpeta = self.ruta / "faq" / slug
        if not carpeta.is_dir():
            return []
        notas: list[Nota] = []
        for archivo in sorted(carpeta.glob("*.md")):
            try:
                post = frontmatter.load(archivo)
            except Exception:  # un .md malformado no debe tumbar la respuesta
                log.warning("vault: no se pudo leer %s", archivo, exc_info=True)
                continue
            if str(post.get("intencion", "")).strip() != intencion.value:
                continue
            texto = post.content.strip()
            if texto:
                notas.append(Nota(str(post.get("tema", archivo.stem)), intencion.value, texto, str(archivo)))
        return notas

    def evento(self, slug: str) -> dict[str, Any] | None:
        archivo = self.ruta / "eventos" / f"{slug}.md"
        if not archivo.is_file():
            return None
        try:
            return dict(frontmatter.load(archivo).metadata)
        except Exception:
            log.warning("vault: no se pudo leer %s", archivo, exc_info=True)
            return None

    # --- AlmacenResumenes ---------------------------------------------------
    def escribir_resumen(self, slug: str, nombre_archivo: str, contenido: str) -> str:
        carpeta = self.ruta / "resumenes" / slug
        carpeta.mkdir(parents=True, exist_ok=True)
        destino = carpeta / nombre_archivo
        destino.write_text(contenido, encoding="utf-8")
        # Ruta relativa al repo, como pide el contrato: "vault/resumenes/<slug>/<fecha>.md"
        return f"vault/resumenes/{slug}/{nombre_archivo}"
